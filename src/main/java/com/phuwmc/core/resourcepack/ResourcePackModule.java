package com.phuwmc.core.resourcepack;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Glyphs;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The server's resource pack: plugins/PHUWMC/resourcepack/phuwmcpack.zip, and nothing else.
 *
 * <p>On load the pack is checked the way Minecraft reads it ({@link PackCheck}), its glyph names
 * become the glyph registry ({@code <glyph:name>}, {@code :name:}, /glyphs), and it is sent to
 * players with the SHA-1 of exactly the bytes they download:
 * <ul>
 *   <li>self-host: PHUWMC serves it at /&lt;sha1&gt;/phuwmcpack.zip, with the logo and locator faces
 *       added in memory (phuwmcpack.zip itself is never changed or copied to another file);</li>
 *   <li>url: PHUWMC downloads hosting.url itself and uses the checksum and glyphs of what is really
 *       there, so a stale upload can't make players' downloads fail.</li>
 * </ul>
 */
public final class ResourcePackModule extends Module implements Listener {

    /** Stable id, so re-sending replaces the old copy on the client instead of stacking packs. */
    public static final UUID PACK_ID = UUID.nameUUIDFromBytes("phuwmc:resourcepack".getBytes(StandardCharsets.UTF_8));
    /** The faces pack (locator heads) sent next to a pack PHUWMC doesn't host itself. */
    public static final UUID EXTRAS_ID = UUID.nameUUIDFromBytes("phuwmc:faces-pack".getBytes(StandardCharsets.UTF_8));
    public static final String EXTRAS_NAME = "phuwmc-faces.zip";
    private static final Key DEFAULT_FONT = Key.key("phuwmc", "ranks");
    /** The logo's second glyph, sized for the sidebar title. */
    public static final String HUD_LOGO = "logo_hud";

    public record Settings(boolean sendOnJoin, int delayTicks, boolean required, String prompt,
                           boolean kickOnDecline, String declineMessage, String failedMessage, boolean resendOnChange,
                           String mode, String bindAddress, int port, String publicAddress, String url,
                           boolean additions, boolean logo, int logoHeight, int logoAscent, int logoSpace,
                           int hudLogoHeight, int hudLogoAscent, String logoImage, boolean extraPack, String oldFile,
                           boolean betterModel, int betterModelCheckSeconds) {
        /**
         * hosting.public-address. Minehut's panel shows a "TCP" badge right before the address
         * (TCP ext1.minehut.me:10763); copied together that becomes "TCPext1.minehut.me", which
         * doesn't exist. That one mistake is fixed here, with a warning.
         */
        static String publicAddress(Cfg c) {
            String raw = c.string("hosting.public-address").trim();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^tcp\\s*(ext\\d*\\.minehut\\.me(:\\d{1,5})?)$").matcher(raw);
            if (m.matches()) {
                String fixed = m.group(1).toLowerCase(java.util.Locale.ROOT);
                c.warn("hosting.public-address \"" + raw + "\": \"TCP\" is Minehut's label, not part of the address. Using \""
                        + fixed + "\"; change it in resourcepack.yml to stop this warning.");
                return fixed;
            }
            return raw;
        }

        static Settings from(Cfg c) {
            return new Settings(
                    c.bool("send-on-join"), c.integer("delay-ticks", 0, 600),
                    c.bool("required"), c.string("prompt"), c.bool("kick-on-decline"),
                    c.string("decline-kick-message"), c.string("failed-kick-message"), c.bool("resend-on-change"),
                    c.choice("hosting.mode", "auto", "self-host", "url", "external"),
                    c.string("hosting.bind-address"), c.integer("hosting.port", 1, 65535),
                    publicAddress(c), c.string("hosting.url").trim(),
                    c.bool("phuwmc-additions"),
                    c.bool("logo.enabled"), c.integer("logo.height", 4, 256), c.integer("logo.ascent", -256, 256),
                    c.integer("logo.space-lines", 0, 20),
                    c.integer("logo.hud.height", 4, 256), c.integer("logo.hud.ascent", -256, 256),
                    c.string("logo.image").trim(),
                    c.bool("hosting.extra-pack"),
                    c.user().getString("file", "").trim(),
                    c.bool("bettermodel.merge"), c.integer("bettermodel.check-seconds", 1, 300));
        }
    }

    /** What the last load found, for /resourcepack check and info. */
    public record Status(String local, String localSha1, String source, String error, List<PackCheck.Problem> problems) {
    }

    private final ConfigFile file;
    private Settings settings;
    private volatile PackFile pack;
    private volatile Status status = new Status("not loaded", null, null, null, List.of());
    /** BetterModel's generated pack (animated models), merged into the served pack. */
    private BetterModelPack betterModel;
    private org.bukkit.scheduler.BukkitTask betterModelTask;
    private PackServer server;
    private PackCheck.Format serverFormat;
    private final Set<UUID> loaded = new HashSet<>();
    /** Bumped on every load, so a slow URL download can't overwrite a newer load. */
    private final java.util.concurrent.atomic.AtomicInteger generation = new java.util.concurrent.atomic.AtomicInteger();
    /** Other modules' images to add to the served pack (e.g. players' faces for the locator bar). */
    private final Map<String, java.util.function.Supplier<List<PackExtras.Glyph>>> extraSources = new java.util.LinkedHashMap<>();

    // ---- PHUWMC's interface art (menu icons and backgrounds, HUD fonts) ---------------------
    private static final String FACE_FILES = "/locator_bar_dot/";
    private com.phuwmc.core.core.ui.UiAssets ui;
    private volatile boolean uiEnabled = true;
    private volatile boolean guiEnabled = true;
    /** resourcepack.yml menu-icons: menus show PHUWMC icons and glyphs as the items' pictures. */
    private volatile boolean menuIcons;

    public boolean menuIcons() {
        return menuIcons;
    }
    private Map<String, byte[]> gui;
    private volatile boolean uiServed, uiInExtras;
    /** Players who loaded the second pack (it carries the interface when the host sends the main pack). */
    private final Set<UUID> extrasLoaded = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** The bundled interface art, or null if the jar's copy could not be read. */
    public com.phuwmc.core.core.ui.UiAssets ui() {
        return ui;
    }

    /** True when the pack players get now holds this version of PHUWMC's interface art. */
    public boolean uiServed() {
        return uiServed && ui != null;
    }

    /** True when this player has the interface art, so menus and the HUD can use it. */
    public boolean uiLoaded(Player player) {
        return uiServed() && hasLoaded(player) && (!uiInExtras || extrasLoaded.contains(player.getUniqueId()));
    }

    private static byte[] entryOf(byte[] zip, String path) {
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            java.util.zip.ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (e.getName().equals(path)) {
                    return in.readAllBytes();
                }
            }
        } catch (IOException ignored) {
            // treated as not there
        }
        return null;
    }

    public ResourcePackModule(PHUWMCCore plugin) {
        super(plugin, "resourcepack");
        this.file = new ConfigFile(plugin, "resourcepack.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loadedSettings = file.load(Settings::from);
        settings = loadedSettings.value() != null ? loadedSettings.value() : file.loadBundled(Settings::from);
        readUiSwitch();
        if (ui == null) {
            try {
                ui = com.phuwmc.core.core.ui.UiAssets.load(plugin::getResource);
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().warning("[resource pack] PHUWMC's menu and HUD art could not be read from the jar ("
                        + e.getMessage() + "); menus use plain items.");
            }
        }
        // Whole files in PHUWMC's own names (font phuwmc:ui, phuwmc:hud0-3, item models), so the owner's fonts are untouched.
        registerFiles("interface", () -> ui != null && uiEnabled ? ui.files() : Map.of());
        // Item pictures of the pack's own glyphs (icon: coin_gold in a menu shows :coin_gold:).
        registerFiles("glyph-items", () -> uiEnabled ? glyphItems().files() : Map.of());
        if (gui == null) {
            try {
                gui = com.phuwmc.core.core.ui.GuiOverhaul.load(plugin::getResource);
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().warning("[resource pack] The interface overhaul could not be read from the jar ("
                        + e.getMessage() + "); Minecraft's own windows and buttons are used.");
            }
        }
        // Minecraft's own windows, buttons, tooltips and hotbar in PHUWMC's style. These replace Minecraft's files.
        registerFiles("gui-overhaul", () -> gui != null && guiEnabled ? gui : Map.of());
        betterModel = new BetterModelPack(plugin.getDataFolder().getParentFile().toPath());
        refreshBetterModel(true);
        scheduleBetterModel();
        serverFormat = ServerPackFormat.detect();
        plugin.getLogger().info("This server's Minecraft uses resource pack format "
                + (serverFormat == null ? "(unknown: version.json not found)" : serverFormat) + ".");
        migrate();
        ReloadResult result = loadedSettings.result().and(startHosting());
        result = result.and(loadPack(false));
        listen(this);
        // %logo%: the server logo glyph and the blank lines under it, or nothing without a pack.
        plugin.placeholders().register("logo", p -> {
            Settings s = settings;
            if (pack == null || !s.logo() || !pack.glyphs().containsKey("logo")) {
                return "";
            }
            return "<white><glyph:logo></white>" + "\n".repeat(s.logoSpace());
        });
        // %logo_hud%: the same logo sized for one-line places (the sidebar title), with no lines under it.
        plugin.placeholders().register(HUD_LOGO, p -> {
            Settings s = settings;
            if (pack == null || !s.logo() || !pack.glyphs().containsKey(HUD_LOGO)) {
                return "";
            }
            return "<white><glyph:" + HUD_LOGO + "></white>";
        });
        return result;
    }

    /** resourcepack.yml phuwmc-interface: false keeps the menu and HUD art out of the pack. */
    private void readUiSwitch() {
        try {
            var user = file.loadUser();
            uiEnabled = user.getBoolean("phuwmc-interface", true);
            guiEnabled = user.getBoolean("gui-overhaul", true);
            menuIcons = user.getBoolean("menu-icons", false);
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException | RuntimeException e) {
            uiEnabled = true; // the broken file is reported by the normal load
            guiEnabled = true;
        }
    }

    /** Other modules' whole files for the served pack (path inside the pack -> bytes). */
    private final Map<String, java.util.function.Supplier<Map<String, byte[]>>> fileSources = new java.util.LinkedHashMap<>();

    public void registerFiles(String id, java.util.function.Supplier<Map<String, byte[]>> source) {
        fileSources.put(id, source);
    }

    /** Whether the pack players are getting now contains this file. */
    public boolean served(String path) {
        return servedFiles.contains(path);
    }

    private volatile Set<String> servedFiles = Set.of();

    /** Lets another module add images to the served pack; call {@link #rebuild()} when they change. */
    public void registerExtras(String id, java.util.function.Supplier<List<PackExtras.Glyph>> source) {
        extraSources.put(id, source);
    }

    /** Builds the served pack again (new extras) and sends it to players if it changed. */
    public void rebuild() {
        rebuild(true);
    }

    /**
     * Builds the served pack again. With resend false, players online keep the pack they have and
     * get the new one next time they join (no loading screen in the middle of playing).
     */
    public void rebuild(boolean resend) {
        loadPack(resend);
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loadedSettings = file.load(Settings::from);
        if (loadedSettings.value() == null) {
            return ReloadResult.FAILED;
        }
        Settings old = settings;
        settings = loadedSettings.value();
        readUiSwitch();
        ReloadResult result = loadedSettings.result();
        if (server == null || !mode().equals(hostingMode) || old.port() != settings.port()
                || !old.bindAddress().equals(settings.bindAddress())) {
            stopHosting();
            result = result.and(startHosting());
        }
        migrate();
        refreshBetterModel(true);
        scheduleBetterModel();
        return result.and(loadPack(true));
    }

    @Override
    protected void onDisable() {
        generation.incrementAndGet();
        stopHosting();
        plugin.placeholders().unregister("logo");
        plugin.placeholders().unregister(HUD_LOGO);
        Glyphs.update(Map.of());
        loaded.clear();
    }

    // ---- Loading ----------------------------------------------------------------------

    public Path folder() {
        return plugin.getDataFolder().toPath().resolve("resourcepack");
    }

    /** The one pack file: plugins/PHUWMC/resourcepack/phuwmcpack.zip */
    public Path packPath() {
        return folder().resolve(PackFile.NAME);
    }

    public PackCheck.Format serverFormat() {
        return serverFormat;
    }

    /**
     * Makes phuwmcpack.zip the only pack file: an older pack.zip (or the file named by the old
     * "file:" setting) is renamed once, and the served-pack.zip older versions wrote is removed.
     */
    private void migrate() {
        Path target = packPath();
        try {
            Files.createDirectories(folder());
            if (Files.notExists(target)) {
                for (String old : new String[]{settings.oldFile(), "pack.zip"}) {
                    if (old.isEmpty() || old.equals(PackFile.NAME)) {
                        continue;
                    }
                    Path from = folder().resolve(old).normalize();
                    if (from.startsWith(folder().normalize()) && Files.isRegularFile(from)) {
                        Files.move(from, target);
                        plugin.getLogger().info("[resource pack] Renamed resourcepack/" + old + " to " + PackFile.NAME
                                + ": PHUWMC now only uses resourcepack/" + PackFile.NAME + ".");
                        break;
                    }
                }
            }
            if (Files.deleteIfExists(folder().resolve("served-pack.zip"))) {
                plugin.getLogger().info("[resource pack] Removed resourcepack/served-pack.zip (an extra copy older versions wrote;"
                        + " the pack is now only ever " + PackFile.NAME + ").");
            }
            if (!settings.oldFile().isEmpty() && !settings.oldFile().equals(PackFile.NAME)) {
                plugin.getLogger().info("[resourcepack.yml] 'file: " + settings.oldFile() + "' is no longer used: the pack is always "
                        + "resourcepack/" + PackFile.NAME + ". You can delete that line.");
            }
            try (var list = Files.list(folder())) {
                List<String> others = list.map(f -> f.getFileName().toString())
                        .filter(n -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".zip") && !n.equals(PackFile.NAME)).sorted().toList();
                if (!others.isEmpty()) {
                    plugin.getLogger().warning("[resource pack] Ignoring " + String.join(", ", others) + " in resourcepack/: only "
                            + PackFile.NAME + " is used. Rename the right one to " + PackFile.NAME + " or delete the others.");
                }
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "[resource pack] Could not prepare the resourcepack folder", e);
        }
    }

    /** The owner's pack plus PHUWMC's own images (the logo, faces). The owner's file is never changed. */
    private byte[] withAdditions(PackFile original) throws IOException {
        return withAdditions(original, true);
    }

    /** The owner's pack being served, for {@link #glyphItems()}. */
    private volatile PackFile glyphSource;
    private volatile String glyphItemsSha1;
    private volatile GlyphItems.Result glyphItemsResult = new GlyphItems.Result(Map.of(), Set.of());

    /** Item pictures made from the owner's glyphs (worked out once per pack). */
    private GlyphItems.Result glyphItems() {
        PackFile src = glyphSource != null ? glyphSource : pack;
        if (src == null) {
            return glyphItemsResult;
        }
        if (!src.sha1().equals(glyphItemsSha1)) {
            glyphItemsResult = GlyphItems.of(src.bytes(), src.glyphs());
            glyphItemsSha1 = src.sha1();
        }
        return glyphItemsResult;
    }

    /** Whether the served pack has an item picture of this glyph (model phuwmc:glyph/&lt;name&gt;). */
    public boolean hasGlyphItem(String name) {
        return name != null && glyphItems().names().contains(name);
    }

    /**
     * The item model for a menu icon name, for this viewer, or null (the Minecraft item is shown).
     * A PHUWMC Icon by its own name (icon_home) first, then a glyph of the pack (coin_gold =
     * :coin_gold: as the pack draws it), then a PHUWMC Icon named without "icon_".
     */
    public net.kyori.adventure.key.Key iconModel(String icon, org.bukkit.entity.Player viewer) {
        if (!menuIcons || icon == null || icon.isBlank() || viewer == null || !plugin.uiLoaded(viewer)) {
            return null;
        }
        var assets = ui();
        if (assets != null && assets.hasIcon(icon)) {
            return com.phuwmc.core.core.ui.UiAssets.itemModel(icon);
        }
        if (hasGlyphItem(icon)) {
            return glyphItemModel(icon);
        }
        if (assets != null && assets.hasIcon("icon_" + icon)) {
            return com.phuwmc.core.core.ui.UiAssets.itemModel("icon_" + icon);
        }
        return null;
    }

    /** The item model of a glyph's picture. */
    public static net.kyori.adventure.key.Key glyphItemModel(String name) {
        return net.kyori.adventure.key.Key.key("phuwmc", "glyph/" + name);
    }

    /** @param generated also the other modules' images and files (locator faces), which change as players join */
    private byte[] withAdditions(PackFile original, boolean generated) throws IOException {
        glyphSource = original;
        Settings s = settings;
        List<PackExtras.Glyph> extras = new java.util.ArrayList<>();
        if (s.logo()) {
            Path logo = logoImage(s);
            if (logo != null) {
                byte[] image = Files.readAllBytes(logo);
                extras.add(new PackExtras.Glyph("logo", image, s.logoHeight(), s.logoAscent()));
                extras.add(new PackExtras.Glyph(HUD_LOGO, image, s.hudLogoHeight(), s.hudLogoAscent()));
            }
        }
        for (var source : generated ? extraSources.values() : List.<java.util.function.Supplier<List<PackExtras.Glyph>>>of()) {
            try {
                extras.addAll(source.get());
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[resource pack] Could not add generated images: " + e);
            }
        }
        Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        for (var source : generated ? fileSources.values() : List.<java.util.function.Supplier<Map<String, byte[]>>>of()) {
            try {
                files.putAll(source.get());
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[resource pack] Could not add generated files: " + e);
            }
        }
        addBetterModel(original, files);
        if (extras.isEmpty() && files.isEmpty()) {
            return original.bytes();
        }
        return PackExtras.merge(original.bytes(), original.font(), original.glyphs().keySet(), extras, files).bytes();
    }

    /** Files PHUWMC added (so other modules know what players have). */
    private static Set<String> addedFiles(PackFile original, PackFile served) throws IOException {
        if (original.sha1().equals(served.sha1())) {
            return Set.of();
        }
        Set<String> before = names(original.bytes());
        Set<String> added = new HashSet<>(names(served.bytes()));
        added.removeAll(before);
        return Set.copyOf(added);
    }

    private static Set<String> names(byte[] zip) throws IOException {
        Set<String> out = new HashSet<>();
        try (var in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            java.util.zip.ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                out.add(e.getName());
            }
        }
        return out;
    }

    /**
     * Reads, checks and (with resend) sends the pack. In url mode the download runs in the
     * background and the result is applied on the main thread.
     */
    private ReloadResult loadPack(boolean resend) {
        int gen = generation.incrementAndGet();
        Settings s = settings;
        Path path = packPath();
        PackFile local = null;
        String localError = null;
        if (Files.exists(path)) {
            try {
                local = PackFile.read(path, serverFormat);
            } catch (IOException | RuntimeException e) {
                localError = e.getMessage();
            }
        }
        if (mode().equals("external")) {
            String from = externalUrl();
            if (from == null) {
                // Nothing to download: what players get is taken to be the local file.
                if (local == null) {
                    plugin.getLogger().warning("[resource pack] hosting.mode is external, but there is no resourcepack/" + PackFile.NAME
                            + " and no link to read it from, so PHUWMC knows no glyph names.");
                    apply(null, Set.of(), new Status("missing", null, null, "no " + PackFile.NAME, List.of()), false);
                    return ReloadResult.WARNINGS;
                }
                fromExternal(s, local, "resourcepack/" + PackFile.NAME + " (taken to be what your host sends)");
                return ReloadResult.SUCCESS;
            }
            PackFile localCopy = local;
            fetch(from).whenComplete((bytes, err) -> plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (gen != generation.get() || !isEnabled()) {
                    return;
                }
                String why = null;
                PackFile got = null;
                if (err != null) {
                    why = err.getCause() != null ? err.getCause().getMessage() : err.getMessage();
                } else {
                    try {
                        got = PackFile.of(bytes, serverFormat);
                    } catch (IOException e) {
                        why = "it is not a usable resource pack (" + e.getMessage() + ")";
                    }
                }
                if (got != null) {
                    keepCopy(got);
                    fromExternal(s, got, from);
                    return;
                }
                if (localCopy != null) {
                    plugin.getLogger().warning("[resource pack] Could not download the pack your host sends (" + from + "): " + why
                            + ". Using resourcepack/" + PackFile.NAME + " instead; make sure it's the same file you uploaded to your host."
                            + " If your host's Resource Packs page has a \"copy link\" button, put that link in hosting.url.");
                    fromExternal(s, localCopy, "resourcepack/" + PackFile.NAME + ", as " + from + " couldn't be downloaded");
                    return;
                }
                plugin.getLogger().severe("[resource pack] Could not download the pack your host sends (" + from + "): " + why
                        + ". PHUWMC doesn't know the glyph names (:coin_gold: and so on) until it can read the pack: put a copy of the"
                        + " phuwmcpack.zip you uploaded to your host in plugins/PHUWMC/resourcepack/, or put your host's \"copy link\""
                        + " link in hosting.url, then /resourcepack reload.");
                status = new Status("missing", null, from, why, List.of());
            }));
            return ReloadResult.SUCCESS;
        }
        if (mode().equals("url")) {
            if (s.url().isBlank()) {
                plugin.getLogger().warning("[resourcepack.yml] hosting.mode is url but hosting.url is empty, so no pack is sent.");
                apply(null, Set.of(), new Status(local == null ? "missing" : "found", local == null ? null : local.sha1(), null,
                        "hosting.url is empty", List.of()), false);
                return ReloadResult.WARNINGS;
            }
            PackFile localPack = local;
            String localErr = localError;
            fetch(s.url()).whenComplete((bytes, err) -> plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (gen != generation.get() || !isEnabled()) {
                    return;
                }
                fromUrl(s, bytes, err, localPack, localErr, resend);
            }));
            return ReloadResult.SUCCESS;
        }
        if (local == null) {
            if (localError != null) {
                plugin.getLogger().severe("[resource pack] resourcepack/" + PackFile.NAME + " can't be used: " + localError
                        + (pack != null ? " Players keep getting the previous pack." : " No pack is sent."));
                status = new Status("unusable", null, null, localError, List.of());
                return ReloadResult.FAILED;
            }
            plugin.getLogger().warning("[resource pack] There is no resourcepack/" + PackFile.NAME + ", so no pack is sent and"
                    + " :name: glyphs show as plain symbols. Export the pack from Rank Studio (it is called " + PackFile.NAME
                    + "), put it in plugins/PHUWMC/resourcepack/ and run /resourcepack reload.");
            apply(null, Set.of(), new Status("missing", null, null, "no " + PackFile.NAME, List.of()), false);
            return ReloadResult.WARNINGS;
        }
        try {
            Files.deleteIfExists(folder().resolve(UPLOAD)); // only url hosting needs a copy to upload
        } catch (IOException ignored) {
            // harmless: nothing reads it in self-host mode
        }
        PackFile served = local;
        Set<String> added = Set.of();
        if (s.additions()) {
            try {
                served = PackFile.of(withAdditions(local), serverFormat);
                added = addedFiles(local, served);
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().severe("[resource pack] Adding the logo and locator faces failed (" + e.getMessage()
                        + "); sending " + PackFile.NAME + " exactly as it is.");
                served = local;
            }
        }
        List<PackCheck.Problem> problems = new java.util.ArrayList<>(local.check().problems());
        for (PackCheck.Problem p : served.check().problems()) {
            if (!problems.contains(p)) {
                problems.add(new PackCheck.Problem(p.level(), "(in what PHUWMC added) " + p.message()));
            }
        }
        String source = "self-host" + (served == local ? "" : ", with PHUWMC's additions: " + additionsText(served, local));
        apply(served, added, new Status("ok", local.sha1(), source, null, List.copyOf(problems)), resend);
        return problems.stream().anyMatch(p -> p.level() == PackCheck.Level.ERROR) ? ReloadResult.WARNINGS
                : problems.isEmpty() ? ReloadResult.SUCCESS : ReloadResult.WARNINGS;
    }

    // ---- BetterModel ---------------------------------------------------------------------
    // BetterModel (free, MIT) animates 3D models and writes its own resource pack, but never sends
    // it. PHUWMC adds that pack's files to the pack it serves, so players get one pack. Files the
    // owner's pack or PHUWMC already have are kept (and listed in /resourcepack check).

    private boolean betterModelInstalled() {
        return plugin.getServer().getPluginManager().getPlugin("BetterModel") != null;
    }

    /** Reads BetterModel's pack again if it changed. @return true when the merged files changed */
    private boolean refreshBetterModel(boolean now) {
        if (betterModel == null) {
            return false;
        }
        boolean on = settings != null && settings.betterModel();
        BetterModelPack.State before = betterModel.state();
        boolean changed = betterModel.refresh(on && betterModelInstalled(), now);
        BetterModelPack.State after = betterModel.state();
        if (on && betterModelInstalled() && (changed || !after.summary().equals(before.summary()))) {
            if (after.ok()) {
                plugin.getLogger().info("[resource pack] BetterModel's pack: " + after.summary() + ", added to " + PackFile.NAME + ".");
            } else {
                plugin.getLogger().warning("[resource pack] BetterModel: " + after.summary() + ".");
            }
        }
        return changed;
    }

    /** Checks for a new BetterModel pack every few seconds; when it changes, rebuilds and resends. */
    private void scheduleBetterModel() {
        cancelTask(betterModelTask);
        betterModelTask = null;
        Settings s = settings;
        if (s == null || !s.betterModel() || !betterModelInstalled()) {
            return;
        }
        long every = s.betterModelCheckSeconds() * 20L;
        betterModelTask = repeat(() -> {
            if (refreshBetterModel(false)) {
                plugin.getLogger().info("[resource pack] BetterModel's pack changed: building " + PackFile.NAME + " again.");
                rebuild(true);
            }
        }, every, every);
    }

    private void addBetterModel(PackFile original, Map<String, byte[]> files) throws IOException {
        if (betterModel == null || settings == null || !settings.betterModel() || betterModel.files().isEmpty()) {
            return;
        }
        Set<String> owners = names(original.bytes());
        List<String> kept = new java.util.ArrayList<>();
        for (var f : betterModel.files().entrySet()) {
            if (owners.contains(f.getKey()) || files.containsKey(f.getKey())) {
                kept.add(f.getKey());
            } else {
                files.put(f.getKey(), f.getValue());
            }
        }
        if (!kept.equals(betterModel.skipped()) && !kept.isEmpty()) {
            plugin.getLogger().warning("[resource pack] BetterModel's pack has " + kept.size() + " file(s) your pack or PHUWMC already has;"
                    + " those are kept as they are, e.g. " + String.join(", ", kept.subList(0, Math.min(3, kept.size())))
                    + ". If a model looks wrong, that file is why.");
        }
        betterModel.skipped(kept);
    }

    /** For /resourcepack check: one line about BetterModel, or null when it isn't installed. */
    public String betterModelLine() {
        if (betterModel == null || !betterModelInstalled()) {
            return null;
        }
        if (!settings.betterModel()) {
            return "BetterModel: installed, but bettermodel.merge is false in resourcepack.yml, so its models aren't in the pack";
        }
        BetterModelPack.State st = betterModel.state();
        String line = "BetterModel: " + st.summary();
        if (st.ok() && !betterModel.skipped().isEmpty()) {
            line += "; " + betterModel.skipped().size() + " file(s) kept from your pack or PHUWMC instead";
        }
        if (st.ok() && mode().equals("external")) {
            line += "; your host sends the pack, so upload resourcepack/" + UPLOAD + " there to get the models";
        }
        return line;
    }

    private static String additionsText(PackFile served, PackFile local) {
        List<String> parts = new java.util.ArrayList<>();
        if (served.glyphs().containsKey("logo") && !local.glyphs().containsKey("logo")) {
            parts.add("logo");
        }
        parts.add("locator faces if any");
        parts.add("BetterModel's models if installed");
        return String.join(", ", parts);
    }

    /**
     * external mode: the pack players get (downloaded from the host's link, or the local file).
     * PHUWMC reads its glyph names; if it has no logo, it writes resourcepack/upload/phuwmcpack.zip
     * (that pack plus the logo) for the owner to upload instead.
     */
    private void fromExternal(Settings s, PackFile sent, String source) {
        List<PackCheck.Problem> problems = new java.util.ArrayList<>(sent.check().problems());
        if (s.logo() && !sent.glyphs().containsKey("logo")) {
            String upload = writeUploadCopy(s, sent);
            problems.add(new PackCheck.Problem(PackCheck.Level.WARNING, "The pack your host sends has no logo, so %logo% and %logo_hud% are empty. "
                    + (upload != null ? "Upload resourcepack/" + UPLOAD + " (the same pack with the logo added) on your host's Resource Packs"
                    + " page in place of the old one, then restart." : "")));
        } else {
            try {
                Files.deleteIfExists(folder().resolve(UPLOAD));
            } catch (IOException ignored) {
                // harmless
            }
        }
        apply(sent, Set.of(), new Status("found", sent.sha1(), "your host (" + source + ")", null, List.copyOf(problems)), false);
    }

    /** external mode: keeps resourcepack/phuwmcpack.zip the same as the pack the host sends, for when its link can't be read. */
    private void keepCopy(PackFile sent) {
        Path path = packPath();
        try {
            if (Files.exists(path) && PackFile.sha1(Files.readAllBytes(path)).equals(sent.sha1())) {
                return;
            }
            Files.createDirectories(path.getParent());
            Files.write(path, sent.bytes());
            plugin.getLogger().info("[resource pack] Saved a copy of the pack your host sends as resourcepack/" + PackFile.NAME
                    + " (used if your host's link can't be read later).");
        } catch (IOException e) {
            plugin.getLogger().warning("[resource pack] Could not save a copy of the pack your host sends: " + e.getMessage());
        }
    }

    /** url mode: what is really at the URL is what players get. */
    private void fromUrl(Settings s, byte[] bytes, Throwable err, PackFile local, String localError, boolean resend) {
        if (err != null) {
            String why = err instanceof java.util.concurrent.CompletionException && err.getCause() != null ? err.getCause().getMessage() : err.getMessage();
            plugin.getLogger().severe("[resource pack] Could not download hosting.url (" + s.url() + "): " + why
                    + ". Players' games download from that link too, so check it opens the ZIP directly (a download link, not a web page)."
                    + (pack != null ? " Players keep getting the previous pack." : " No pack is sent."));
            status = new Status(local == null ? "missing" : "found", local == null ? null : local.sha1(), s.url(), why, List.of());
            return;
        }
        PackFile remote;
        try {
            remote = PackFile.of(bytes, serverFormat);
        } catch (IOException e) {
            plugin.getLogger().severe("[resource pack] The file at hosting.url (" + s.url() + ") is not a usable resource pack: "
                    + e.getMessage() + (bytes.length > 0 && (bytes[0] == '<') ? " (it is a web page; use the direct download link)" : ""));
            status = new Status(local == null ? "missing" : "found", local == null ? null : local.sha1(), s.url(), e.getMessage(), List.of());
            return;
        }
        List<PackCheck.Problem> problems = new java.util.ArrayList<>(remote.check().problems());
        // PHUWMC can't change a file someone else hosts, so it prepares the copy to upload: the
        // owner's pack plus the logo (and locator faces), in resourcepack/upload/phuwmcpack.zip.
        String uploadSha = local == null ? null : writeUploadCopy(s, local);
        boolean isUploadCopy = uploadSha != null && uploadSha.equals(remote.sha1());
        if (local != null && !local.sha1().equals(remote.sha1()) && !isUploadCopy) {
            problems.add(new PackCheck.Problem(PackCheck.Level.WARNING, "The file at hosting.url is not the same as resourcepack/"
                    + PackFile.NAME + " (SHA-1 " + remote.sha1() + " there, " + local.sha1() + " here). Players get the one at the URL;"
                    + " upload the new " + PackFile.NAME + " if that's the one you want."));
        } else if (local == null && localError != null) {
            problems.add(new PackCheck.Problem(PackCheck.Level.WARNING, "resourcepack/" + PackFile.NAME + " can't be read (" + localError
                    + "); players get the file at hosting.url."));
        }
        if (!s.url().toLowerCase(java.util.Locale.ROOT).contains(PackFile.NAME)) {
            problems.add(new PackCheck.Problem(PackCheck.Level.WARNING, "hosting.url doesn't mention " + PackFile.NAME
                    + "; make sure it is the link to that file."));
        }
        if (s.logo() && !remote.glyphs().containsKey("logo")) {
            problems.add(new PackCheck.Problem(PackCheck.Level.WARNING, "The pack at hosting.url has no logo, so %logo% (tab list) and"
                    + " %logo_hud% (sidebar) are empty: with hosting.mode: url players get your uploaded file exactly. "
                    + (uploadSha != null ? "Upload resourcepack/" + UPLOAD + " instead (your " + PackFile.NAME
                            + " with the logo added), then /resourcepack reload. Or use self-host."
                            : "Use self-host, or put resourcepack/" + PackFile.NAME + " here so PHUWMC can prepare a copy with the logo.")));
        }
        apply(remote, Set.of(), new Status(local == null ? "missing" : "found", local == null ? null : local.sha1(), s.url(), null,
                List.copyOf(problems)), resend);
    }

    /**
     * The image the logo is made from: logo.image (server-icon.png by default) looked for in
     * plugins/PHUWMC/icons/ (the icon motd.yml shows), the server folder (Minecraft's own
     * server-icon.png), then plugins/PHUWMC/resourcepack/. Falls back to resourcepack/logo.png,
     * created from the PHUWMC logo if missing. Null only if even that can't be written.
     */
    Path logoImage(Settings s) throws IOException {
        String name = s.logoImage().isEmpty() ? "server-icon.png" : s.logoImage();
        if (!name.contains("..") && !name.contains("/") && !name.contains("\\")) {
            for (Path dir : new Path[]{plugin.getDataFolder().toPath().resolve("icons"),
                    plugin.getServer().getWorldContainer().toPath(), folder()}) {
                Path candidate = dir.resolve(name);
                if (Files.isRegularFile(candidate) && isPng(candidate)) {
                    return candidate;
                }
            }
        }
        Path logo = folder().resolve("logo.png");
        if (Files.notExists(logo)) {
            try (var in = plugin.getResource("pack-extras/logo.png")) {
                if (in != null) {
                    Files.copy(in, logo);
                }
            }
        }
        return Files.exists(logo) ? logo : null;
    }

    private static boolean isPng(Path p) {
        try (var in = Files.newInputStream(p)) {
            byte[] head = in.readNBytes(8);
            return head.length == 8 && (head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G';
        } catch (IOException e) {
            return false;
        }
    }

    /** The logo image in use, for /resourcepack check (relative to the server folder). */
    public String logoSource() {
        try {
            Path p = logoImage(settings);
            if (p == null) {
                return null;
            }
            Path root = plugin.getServer().getWorldContainer().toPath().toAbsolutePath().normalize();
            Path abs = p.toAbsolutePath().normalize();
            return abs.startsWith(root) ? root.relativize(abs).toString().replace('\\', '/') : abs.toString();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Why %logo% is empty right now, or null when the pack players get has the logo. Used by the
     * load log and /resourcepack check, so an empty %logo% always has a reason in the console.
     */
    public String logoProblem() {
        Settings s = settings;
        PackFile p = pack;
        if (!s.logo()) {
            return "logo.enabled is false in resourcepack.yml.";
        }
        if (p == null) {
            return mode().equals("external") ? "PHUWMC couldn't read the pack your host sends (see the line above, or the console)."
                    : "no resource pack is being sent.";
        }
        if (p.glyphs().containsKey("logo")) {
            return null;
        }
        if (mode().equals("external")) {
            return "the pack your host sends has no logo. Upload resourcepack/" + UPLOAD + " (the same pack with the logo added) on your"
                    + " host's Resource Packs page in place of the old one, then restart.";
        }
        if (mode().equals("url")) {
            return "hosting.mode is url and the file at hosting.url has no logo. Upload resourcepack/" + UPLOAD
                    + " (your pack with the logo) to that link and run /resourcepack reload, or use self-host.";
        }
        if (!s.additions()) {
            return "phuwmc-additions is false in resourcepack.yml, so PHUWMC sends your pack without the logo.";
        }
        return "the logo couldn't be added to the pack (see the console when the pack loaded).";
    }

    /**
     * The hosting mode in use. "auto" (the default) is "external" when the server already sends
     * a pack by itself (server.properties resource-pack=, which is what a host's Resource Packs
     * page such as Minehut's sets), and "self-host" otherwise.
     */
    public String mode() {
        Settings s = settings;
        if (s.mode().equals("auto")) {
            return vanillaPackUrl() != null ? "external" : "self-host";
        }
        return s.mode();
    }

    /** external mode: where the pack players get can be downloaded from, or null if PHUWMC can't see it. */
    public String externalUrl() {
        // hosting.url first: the link a host's panel gives (Minehut's "copy link") is the current one.
        if (!settings.url().isBlank()) {
            return settings.url();
        }
        return vanillaPackUrl();
    }

    /** server.properties' own resource-pack= link, if set (Minecraft then sends that pack too). */
    public String vanillaPackUrl() {
        Path props = plugin.getServer().getWorldContainer().toPath().resolve("server.properties");
        try {
            for (String line : Files.readAllLines(props)) {
                if (line.startsWith("resource-pack=")) {
                    String v = line.substring("resource-pack=".length()).trim().replace("\\:", ":");
                    return v.isEmpty() ? null : v;
                }
            }
        } catch (IOException | RuntimeException e) {
            // no server.properties where expected: nothing to compare
        }
        return null;
    }

    /** What each online player's game last said about PHUWMC's pack (loaded, declined, failed...). */
    private final Map<UUID, String> answers = new java.util.concurrent.ConcurrentHashMap<>();

    public String answerOf(Player player) {
        return answers.get(player.getUniqueId());
    }

    /** Where the copy to upload goes in url mode (inside resourcepack/). */
    static final String UPLOAD = "upload/" + PackFile.NAME;

    /**
     * url mode: writes resourcepack/upload/phuwmcpack.zip (the owner's file with PHUWMC's additions),
     * only when it changed. @return its SHA-1, or null when there is nothing to add or it failed
     */
    private String writeUploadCopy(Settings s, PackFile local) {
        Path out = folder().resolve(UPLOAD);
        try {
            if (!s.additions()) {
                Files.deleteIfExists(out);
                return null;
            }
            byte[] merged = withAdditions(local, false); // the logo only: faces change too often to re-upload
            if (java.util.Arrays.equals(merged, local.bytes())) {
                Files.deleteIfExists(out);
                return null;
            }
            String sha = PackFile.sha1(merged);
            if (Files.notExists(out) || !sha.equals(PackFile.sha1(Files.readAllBytes(out)))) {
                Files.createDirectories(out.getParent());
                Files.write(out, merged);
                plugin.getLogger().info("[resource pack] Wrote resourcepack/" + UPLOAD + ": your " + PackFile.NAME
                        + " with the logo added, ready to upload to hosting.url (SHA-1 " + sha + ").");
            }
            return sha;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("[resource pack] Could not prepare resourcepack/" + UPLOAD + ": " + e.getMessage());
            return null;
        }
    }

    /** Puts a checked pack in place: registry, web server, log, and (if it changed) players. */
    private void apply(PackFile next, Set<String> added, Status newStatus, boolean resend) {
        String oldSha = pack == null ? null : pack.sha1();
        status = newStatus;
        pack = next;
        updateExtras(resend);
        Set<String> all = new java.util.HashSet<>(added);
        PackFile ex = extras;
        if (ex != null) {
            // With a combined host pack, only the faces that pack really has.
            all.addAll(extrasCovered() ? facesInMain : extrasFiles);
        }
        servedFiles = Set.copyOf(all);
        // The interface art counts only when players get exactly this version of it: its font is
        // either in the main pack (added here, or uploaded with /resourcepack combine) or in the second pack.
        boolean inMain = false;
        byte[] want = ui == null || !uiEnabled ? null : ui.files().get(com.phuwmc.core.core.ui.Ui.FONT_FILE);
        if (want != null && next != null) {
            byte[] has = entryOf(next.bytes(), com.phuwmc.core.core.ui.Ui.FONT_FILE);
            inMain = has != null && java.util.Arrays.equals(has, want);
            if (has != null && !inMain) {
                plugin.getLogger().warning("[resource pack] The main pack holds PHUWMC's menu and HUD art from another version of"
                        + " the plugin, so menus use plain items. Run /resourcepack combine and upload"
                        + " the new phuwmc-combined.zip (or remove assets/phuwmc/font/ui.json from your pack).");
            }
        }
        boolean inExtras = want != null && ex != null && !extrasCovered() && extrasFiles.contains(com.phuwmc.core.core.ui.Ui.FONT_FILE);
        uiServed = inMain || inExtras;
        uiInExtras = !inMain && inExtras;
        Map<String, Glyphs.Glyph> registry = new java.util.LinkedHashMap<>();
        if (uiServed) {
            registry.putAll(ui.glyphs()); // :icon_home: and the rest; a glyph of the owner's with the same name wins
        }
        if (next != null) {
            registry.putAll(next.glyphs());
        }
        Glyphs.update(registry);
        if (server != null) {
            // In url/external modes the web server only exists for the faces pack: the main pack comes from elsewhere.
            server.setPack(mode().equals("self-host") ? next : null);
        }
        if (next != null) {
            log(next, newStatus);
        }
        String newSha = next == null ? null : next.sha1();
        if (resend && settings.resendOnChange() && newSha != null && !newSha.equals(oldSha)) {
            plugin.getServer().getOnlinePlayers().forEach(this::send);
        }
    }

    private void log(PackFile p, Status st) {
        long errors = st.problems().stream().filter(x -> x.level() == PackCheck.Level.ERROR).count();
        long warnings = st.problems().size() - errors;
        plugin.getLogger().info("Resource pack " + PackFile.NAME + " loaded: " + p.glyphs().size() + " glyphs (from "
                + p.check().glyphSource() + "), format " + p.check().formats() + (serverFormat == null ? "" : " (server " + serverFormat + ")")
                + ", " + Math.max(1, p.bytes().length / 1024) + " KB, SHA-1 " + p.sha1() + ", sent by " + st.source()
                + (errors + warnings == 0 ? ". Check: no problems." : ". Check: " + errors + " error(s), " + warnings + " warning(s):"));
        int shown = 0;
        for (PackCheck.Problem prob : st.problems()) {
            if (shown++ == 15) {
                plugin.getLogger().warning("[resource pack] ... and " + (st.problems().size() - 15) + " more: /resourcepack check lists them all.");
                break;
            }
            if (prob.level() == PackCheck.Level.ERROR) {
                plugin.getLogger().severe("[resource pack] " + prob.message());
            } else {
                plugin.getLogger().warning("[resource pack] " + prob.message());
            }
        }
        String logoWhy = logoProblem();
        if (logoWhy == null) {
            plugin.getLogger().info("[resource pack] Logo: " + logoSource() + " is in the pack as %logo% (tab list) and %logo_hud% (sidebar).");
        } else {
            plugin.getLogger().warning("[resource pack] %logo% and %logo_hud% are empty: " + logoWhy);
        }
        String vanilla = vanillaPackUrl();
        if (vanilla != null && !mode().equals("external")) {
            plugin.getLogger().warning("[resource pack] server.properties also sends a resource pack (resource-pack=" + vanilla
                    + "). Players then get that one as well, and it doesn't have the logo. Clear resource-pack= (and"
                    + " require-resource-pack) in server.properties so only PHUWMC sends " + PackFile.NAME + ".");
        }
    }

    /** Downloads a URL (off the main thread), up to Minecraft's 250 MB limit. */
    static java.util.concurrent.CompletableFuture<byte[]> fetch(String url) {
        java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(8))
                .followRedirects(java.net.http.HttpClient.Redirect.NORMAL).build();
        java.net.http.HttpRequest request;
        try {
            request = java.net.http.HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(60))
                    .header("User-Agent", "Minecraft Java/26.3 (PHUWMC resource pack check)").GET().build();
        } catch (IllegalArgumentException e) {
            return java.util.concurrent.CompletableFuture.failedFuture(new IOException("not a valid link: " + e.getMessage()));
        }
        return client.sendAsync(request, java.net.http.HttpResponse.BodyHandlers.ofInputStream()).thenApply(r -> {
            try (InputStream in = r.body()) {
                if (r.statusCode() != 200) {
                    throw new java.util.concurrent.CompletionException(new IOException("the server answered HTTP " + r.statusCode()));
                }
                byte[] body = in.readNBytes((int) PackCheck.MAX_BYTES + 1);
                if (body.length > PackCheck.MAX_BYTES) {
                    throw new java.util.concurrent.CompletionException(new IOException("the file is over 250 MB"));
                }
                return body;
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
    }

    // ---- The faces pack ------------------------------------------------------------------
    // PHUWMC adds the locator faces to the pack it serves. When another service sends the main
    // pack (Minehut's Resource Packs page, hosting.url), PHUWMC can't change that pack, so it
    // serves a small second pack with only the faces on its own port and sends it as well
    // (Minecraft stacks server packs). hosting.extra-pack: false turns this off.

    private volatile PackFile extras;
    private volatile Set<String> extrasFiles = Set.of();

    /** The faces pack PHUWMC sends next to the main pack, or null. */
    public PackFile extrasPack() {
        return extras;
    }

    /** Builds the faces pack for url/external modes, starts or stops its web server, and sends it if it changed. */
    private void updateExtras(boolean resend) {
        Settings s = settings;
        PackFile before = extras;
        PackFile next = null;
        Map<String, byte[]> files = new java.util.TreeMap<>();
        if (!mode().equals("self-host") && s.extraPack()) {
            for (var source : fileSources.values()) {
                try {
                    Map<String, byte[]> got = source.get();
                    if (got != null) {
                        files.putAll(got);
                    }
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("[resource pack] Could not add files to the faces pack: " + e.getMessage());
                }
            }
            if (!files.isEmpty()) {
                try {
                    next = PackFile.of(extrasZip(files), serverFormat);
                } catch (IOException | RuntimeException e) {
                    plugin.getLogger().warning("[resource pack] Could not build the faces pack: " + e.getMessage());
                }
            }
        }
        extras = next;
        extrasFiles = next == null ? Set.of() : Set.copyOf(files.keySet());
        facesInMain = next == null ? Set.of() : mainPackHas(files);
        if (next != null && server == null) {
            try {
                server = new PackServer(s.bindAddress(), s.port());
                plugin.getLogger().info("[resource pack] Serving the faces pack (" + EXTRAS_NAME + ", locator heads) on port "
                        + server.port() + "; players get it as well as the main pack. Link: " + extrasUrl(null));
            } catch (IOException | RuntimeException | LinkageError e) {
                plugin.getLogger().warning("[resource pack] Could not start the web server for the faces pack on port " + s.port()
                        + ": " + e.getMessage() + ". Locator heads stay dots.");
                extras = null;
                extrasFiles = Set.of();
                return;
            }
        }
        if (server != null) {
            server.setExtras(extras);
            if (extras == null && !mode().equals("self-host")) {
                stopHosting();
            }
        }
        if (extras != null && (before == null || !before.sha1().equals(extras.sha1()))) {
            plugin.getLogger().info("[resource pack] Faces pack: " + files.keySet().stream().filter(k -> k.contains(FACE_FILES)).count() + " face(s), " + Math.max(1, extras.bytes().length / 1024)
                    + " KB, SHA-1 " + extras.sha1() + ".");
            if (resend && settings.resendOnChange()) {
                plugin.getServer().getOnlinePlayers().forEach(this::sendExtras);
            }
        }
    }

    /** What /resourcepack combine made. */
    public record Combined(String path, long bytes, int faces) {
    }

    /**
     * The main pack (the one players get now) with the faces pack's files added, as one zip in
     * plugins/PHUWMC/resourcepack/upload/phuwmc-combined.zip. Face files replace older copies of
     * themselves (a re-uploaded combined pack gets updated skins); everything else, pack.mcmeta
     * included, is the main pack's. Written to resourcepack/upload/phuwmc-combined.zip.
     */
    public Combined exportCombined() throws IOException {
        PackFile main = pack;
        if (main == null) {
            throw new IOException("there is no main pack yet (see /resourcepack check)");
        }
        Map<String, byte[]> faces = new java.util.TreeMap<>();
        for (var source : fileSources.values()) {
            Map<String, byte[]> got = source.get();
            if (got != null) {
                faces.putAll(got);
            }
        }
        Map<String, byte[]> all = new java.util.LinkedHashMap<>();
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(main.bytes()))) {
            java.util.zip.ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (!e.isDirectory()) {
                    all.put(e.getName(), in.readAllBytes());
                }
            }
        }
        all.putAll(faces);
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes)) {
            for (var e : all.entrySet()) {
                java.util.zip.ZipEntry entry = new java.util.zip.ZipEntry(e.getKey());
                entry.setTime(315532800000L);
                zip.putNextEntry(entry);
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        byte[] out = bytes.toByteArray();
        PackFile.of(out, serverFormat); // the same checks as any pack; throws if it is broken
        java.io.File dir = new java.io.File(plugin.getDataFolder(), "resourcepack/upload");
        dir.mkdirs();
        java.io.File file = new java.io.File(dir, "phuwmc-combined.zip");
        java.nio.file.Files.write(file.toPath(), out);
        int faceCount = (int) faces.keySet().stream().filter(k -> k.contains(FACE_FILES)).count();
        plugin.getLogger().info("[resource pack] Wrote " + file.getPath() + " (" + out.length / 1024 + " KB, main pack + "
                + faceCount + " face(s)) for uploading to your host.");
        return new Combined("plugins/PHUWMC/resourcepack/upload/phuwmc-combined.zip", out.length, faceCount);
    }

    /** A pack.mcmeta for the server's format plus the files, with fixed times so the SHA-1 only changes with the files. */
    private byte[] extrasZip(Map<String, byte[]> files) throws IOException {
        int major = serverFormat == null ? 97 : serverFormat.major();
        String meta = "{\"pack\":{\"description\":\"PHUWMC menus, HUD and player faces\",\"pack_format\":" + major
                + ",\"min_format\":" + major + ",\"max_format\":" + major + "}}";
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes)) {
            Map<String, byte[]> all = new java.util.TreeMap<>(files);
            all.put("pack.mcmeta", meta.getBytes(StandardCharsets.UTF_8));
            for (var e : all.entrySet()) {
                java.util.zip.ZipEntry entry = new java.util.zip.ZipEntry(e.getKey());
                entry.setTime(315532800000L);
                zip.putNextEntry(entry);
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    /** The host and port players download from: hosting.public-address ("host" or "host:port"), else the address they joined with. */
    private String[] publicHostPort(Player player) {
        String host = settings.publicAddress();
        String port = server == null ? String.valueOf(settings.port()) : String.valueOf(server.port());
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([^:\\[\\]/]+):(\\d{1,5})$").matcher(host);
        if (m.matches()) {
            host = m.group(1);
            port = m.group(2);
        }
        if (host.isBlank() && player != null) {
            InetSocketAddress virtualHost = player.getVirtualHost();
            if (virtualHost != null) {
                host = virtualHost.getHostString();
            }
        }
        if (host.isBlank()) {
            host = plugin.getServer().getIp();
        }
        if (host.isBlank()) {
            host = "localhost";
        }
        if (host.contains(":") && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        return new String[]{host, port};
    }

    /** The faces pack's link, or null when there is none. */
    public String extrasUrl(Player player) {
        PackFile ex = extras;
        if (ex == null || server == null) {
            return null;
        }
        String[] hp = publicHostPort(player);
        return "http://" + hp[0] + ":" + hp[1] + PackServer.path(ex, EXTRAS_NAME);
    }

    /**
     * Face files the main pack already has: the host's pack is a /resourcepack combine pack. Then
     * no second pack is sent, and only those faces are used (a face added later needs another
     * combine and upload).
     */
    private volatile Set<String> facesInMain = Set.of();

    /** True when the host's pack has the faces itself (from /resourcepack combine). */
    public boolean extrasCovered() {
        return !facesInMain.isEmpty();
    }

    /** How many faces (pictures) the main pack has, and how many PHUWMC has that it doesn't. */
    public int[] facesCoverage() {
        Set<String> all = extrasFiles;
        Set<String> in = facesInMain;
        long have = in.stream().filter(p -> p.contains(FACE_FILES)).count();
        long total = all.stream().filter(p -> p.contains(FACE_FILES)).count();
        return new int[]{(int) have, (int) (total - have)};
    }

    private Set<String> mainPackHas(Map<String, byte[]> files) {
        PackFile main = pack;
        if (main == null || files.isEmpty()) {
            return Set.of();
        }
        Set<String> found = new java.util.HashSet<>();
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(main.bytes()))) {
            java.util.zip.ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (files.containsKey(e.getName())) {
                    found.add(e.getName());
                }
            }
        } catch (IOException ex) {
            return Set.of();
        }
        return Set.copyOf(found);
    }

    /** Sends the faces pack (not required; it only adds the locator faces). */
    public boolean sendExtras(Player player) {
        PackFile ex = extras;
        String url = extrasUrl(player);
        if (ex == null || url == null || extrasCovered()) {
            return false;
        }
        ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(EXTRAS_ID, URI.create(url), ex.sha1());
        player.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                .packs(info)
                .required(false)
                .replace(false)
                .prompt(Text.parse(uiEnabled && ui != null ? "<gray>PHUWMC's menus and HUD, and players' faces on the locator bar"
                        : "<gray>Players' faces on the locator bar")));
        return true;
    }

    /** The mode hosting was last started for, so a reload restarts it when that changes. */
    private String hostingMode;

    private ReloadResult startHosting() {
        hostingMode = mode();
        if (!hostingMode.equals("self-host")) {
            if (hostingMode.equals("external")) {
                plugin.getLogger().info("[resource pack] " + (vanillaPackUrl() != null
                        ? "Your host sends the resource pack (server.properties resource-pack=, e.g. Minehut's Resource Packs page),"
                        + " so PHUWMC doesn't send one itself or open a port. It reads that pack for glyph names and the logo."
                        : "hosting.mode is external: another service sends the resource pack, so PHUWMC doesn't send one itself."));
            }
            return ReloadResult.SUCCESS;
        }
        try {
            server = new PackServer(settings.bindAddress(), settings.port());
            server.setPack(pack);
            plugin.getLogger().info("Serving the resource pack (" + PackFile.NAME + ") on port " + server.port() + ".");
            return ReloadResult.SUCCESS;
        } catch (IOException | RuntimeException | LinkageError e) {
            server = null;
            plugin.getLogger().severe("Could not start the resource pack web server on port " + settings.port() + ": "
                    + e.getMessage() + ". Is the port free and allowed by your host? You can also switch to"
                    + " hosting.mode: url in resourcepack.yml.");
            return ReloadResult.WARNINGS;
        }
    }

    private void stopHosting() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    // ---- Sending ----------------------------------------------------------------------

    public PackFile pack() {
        return pack;
    }

    public Settings settings() {
        return settings;
    }

    public boolean isServing() {
        return server != null;
    }

    public Status status() {
        return status;
    }

    /** The port the pack web server really listens on, or -1. */
    public int servingPort() {
        PackServer srv = server;
        return srv == null ? -1 : srv.port();
    }

    /** The download address for this player, or null if the pack cannot be sent. */
    public String urlFor(Player player) {
        if (pack == null) {
            return null;
        }
        if (mode().equals("external")) {
            return externalUrl();
        }
        if (mode().equals("url")) {
            return settings.url().isBlank() ? null : settings.url();
        }
        if (server == null) {
            return null;
        }
        String[] hp = publicHostPort(player);
        return "http://" + hp[0] + ":" + hp[1] + PackServer.path(pack);
    }

    /** @return false if there is no pack to send */
    public boolean send(Player player) {
        String url = urlFor(player);
        if (url == null) {
            return false;
        }
        Settings s = settings;
        ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(PACK_ID, URI.create(url), pack.sha1());
        player.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                .packs(info)
                .required(s.required())
                .replace(false)
                .prompt(Text.parse(plugin.placeholders().apply(s.prompt(), player))));
        return true;
    }

    /**
     * Whether this player's game shows pack glyphs, so text can use them (otherwise the plain
     * glyphs.yml symbols are used). Any pack that loaded counts, including one your host or
     * server.properties sends. Plain symbols are used only when PHUWMC knows the player has no
     * pack: they declined or failed it, or PHUWMC sent its own and is still waiting for it.
     */
    public boolean hasLoaded(Player player) {
        UUID id = player.getUniqueId();
        if (loaded.contains(id)) {
            return true;
        }
        String answer = answers.get(id);
        if (answer != null && !answer.equals("ACCEPTED") && !answer.equals("DOWNLOADED")) {
            return false; // declined or failed
        }
        // PHUWMC doesn't send a pack itself (your host does, or there's nothing to send):
        // it can't always see that pack's answer, so it doesn't hide glyphs on a guess.
        return mode().equals("external") || pack == null || !settings.sendOnJoin();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (settings.sendOnJoin() && extras != null) {
            // After the main pack (the host's or PHUWMC's), so it stacks on top of it.
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (isEnabled() && player.isOnline()) {
                    sendExtras(player);
                }
            }, Math.max(1, settings.delayTicks()) + 20);
        }
        // external: the host already sends it on join (a second copy would be downloaded twice)
        if (!settings.sendOnJoin() || pack == null || mode().equals("external")) {
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (isEnabled() && player.isOnline()) {
                send(player);
            }
        }, Math.max(1, settings.delayTicks()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        loaded.remove(event.getPlayer().getUniqueId());
        extrasLoaded.remove(event.getPlayer().getUniqueId());
        answers.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStatus(PlayerResourcePackStatusEvent event) {
        boolean external = mode().equals("external");
        if (EXTRAS_ID.equals(event.getID())) {
            switch (event.getStatus()) {
                case SUCCESSFULLY_LOADED -> {
                    extrasLoaded.add(event.getPlayer().getUniqueId());
                    plugin.getLogger().info(event.getPlayer().getName() + " loaded the faces pack (locator heads).");
                }
                case DECLINED -> plugin.getLogger().info(event.getPlayer().getName() + " declined the faces pack (locator heads stay dots for them).");
                case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD -> plugin.getLogger().warning(event.getPlayer().getName()
                        + " could not load the faces pack (" + event.getStatus() + "). URL: " + extrasUrl(event.getPlayer())
                        + ". Is that port open (on Minehut: a TCP port with internal port " + settings.port()
                        + ") and is hosting.public-address its address, e.g. host:port?");
                default -> {
                }
            }
            return;
        }
        if (event.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) {
            // Any pack that loaded (PHUWMC's, the host's, server.properties') shows the glyphs.
            loaded.add(event.getPlayer().getUniqueId());
        }
        if (!PACK_ID.equals(event.getID()) && !external) {
            return;
        }
        Player player = event.getPlayer();
        Settings s = settings;
        answers.put(player.getUniqueId(), event.getStatus().name());
        if (external && !PACK_ID.equals(event.getID())) {
            // The host's own pack: its required/kick settings are the host's; just note what happened.
            switch (event.getStatus()) {
                case SUCCESSFULLY_LOADED -> {
                    loaded.add(player.getUniqueId());
                    plugin.getLogger().info(player.getName() + " loaded the resource pack (sent by your host).");
                }
                case DECLINED, FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD -> plugin.getLogger().warning(player.getName()
                        + " could not load the resource pack your host sends (" + event.getStatus() + ").");
                default -> {
                }
            }
            return;
        }
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                loaded.add(player.getUniqueId());
                plugin.getLogger().info(player.getName() + " loaded the resource pack.");
            }
            case DECLINED -> {
                plugin.getLogger().info(player.getName() + " declined the resource pack.");
                if (s.required() && s.kickOnDecline() && !player.hasPermission("phuwmc.resourcepack.bypass")) {
                    kickLater(player, s.declineMessage());
                }
            }
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD -> {
                plugin.getLogger().warning(player.getName() + " could not load the resource pack (" + event.getStatus()
                        + "). URL: " + urlFor(player) + hint(event.getStatus()));
                if (s.required() && !player.hasPermission("phuwmc.resourcepack.bypass")) {
                    kickLater(player, s.failedMessage());
                }
            }
            default -> {
            }
        }
    }

    /** What usually causes each failure, once per session in the log. */
    private String hint(PlayerResourcePackStatusEvent.Status st) {
        Settings s = settings;
        return switch (st) {
            case FAILED_DOWNLOAD -> mode().equals("self-host")
                    ? ". Their game couldn't download it: is port " + s.port() + " open on your host, and does the address reach this"
                      + " machine? (A domain with an SRV record or a proxy needs hosting.public-address.) /resourcepack check tests it."
                    : ". Their game couldn't download hosting.url, or the file there changed since PHUWMC read it (run /resourcepack reload).";
            case INVALID_URL -> ". The link isn't valid; check hosting.public-address or hosting.url.";
            case FAILED_RELOAD -> ". The pack downloaded but their game couldn't apply it; /resourcepack check lists problems in the pack.";
            default -> "";
        };
    }

    private void kickLater(Player player, String message) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                player.kick(Text.parse(plugin.placeholders().apply(message, player)));
            }
        });
    }
}
