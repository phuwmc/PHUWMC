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
 * Sends the PHUWMC resource pack to players and makes its textures available to
 * every other module as {@code <glyph:name>} / {@code :name:}.
 *
 * The pack is the ZIP made by the HTML generator, placed in plugins/PHUWMC/resourcepack/.
 * The plugin reads the glyph names from it, works out its SHA-1 checksum, and either
 * serves it itself (self-host) or points players at a URL where you uploaded the same file.
 */
public final class ResourcePackModule extends Module implements Listener {

    /** Stable id, so re-sending replaces the old copy on the client instead of stacking packs. */
    public static final UUID PACK_ID = UUID.nameUUIDFromBytes("phuwmc:resourcepack".getBytes(StandardCharsets.UTF_8));

    public record Settings(String file, boolean sendOnJoin, int delayTicks, boolean required, String prompt,
                           boolean kickOnDecline, String declineMessage, String failedMessage, boolean resendOnChange,
                           String mode, String bindAddress, int port, String publicAddress, String url,
                           boolean logo, int logoHeight, int logoAscent, int logoSpace) {
        static Settings from(Cfg c) {
            return new Settings(
                    c.string("file"), c.bool("send-on-join"), c.integer("delay-ticks", 0, 600),
                    c.bool("required"), c.string("prompt"), c.bool("kick-on-decline"),
                    c.string("decline-kick-message"), c.string("failed-kick-message"), c.bool("resend-on-change"),
                    c.choice("hosting.mode", "self-host", "url"),
                    c.string("hosting.bind-address"), c.integer("hosting.port", 1, 65535),
                    c.string("hosting.public-address").trim(), c.string("hosting.url").trim(),
                    c.bool("logo.enabled"), c.integer("logo.height", 4, 256), c.integer("logo.ascent", -256, 256),
                    c.integer("logo.space-lines", 0, 20));
        }
    }

    private final ConfigFile file;
    private Settings settings;
    private PackFile pack;
    private PackServer server;
    private final Set<UUID> loaded = new HashSet<>();
    /** Other modules' images to add to the served pack (e.g. players' faces for the locator bar). */
    private final Map<String, java.util.function.Supplier<List<PackExtras.Glyph>>> extraSources = new java.util.LinkedHashMap<>();

    public ResourcePackModule(PHUWMCCore plugin) {
        super(plugin, "resourcepack");
        this.file = new ConfigFile(plugin, "resourcepack.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loadedSettings = file.load(Settings::from);
        settings = loadedSettings.value() != null ? loadedSettings.value() : file.loadBundled(Settings::from);
        ReloadResult result = loadedSettings.result().and(loadPack());
        result = result.and(startHosting());
        listen(this);
        // %logo%: the server logo glyph and the blank lines under it, or nothing without a pack.
        plugin.placeholders().register("logo", p -> {
            Settings s = settings;
            if (pack == null || !s.logo() || !pack.glyphs().containsKey("logo")) {
                return "";
            }
            return "<white><glyph:logo></white>" + "\n".repeat(s.logoSpace());
        });
        return result;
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
        if (!resend) {
            loadPack();
            if (server != null) {
                server.setPack(pack);
            }
            return;
        }
        String oldSha = pack == null ? null : pack.sha1();
        loadPack();
        if (server != null) {
            server.setPack(pack);
        }
        String newSha = pack == null ? null : pack.sha1();
        if (settings.resendOnChange() && newSha != null && !newSha.equals(oldSha)) {
            plugin.getServer().getOnlinePlayers().forEach(this::send);
        }
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loadedSettings = file.load(Settings::from);
        if (loadedSettings.value() == null) {
            return ReloadResult.FAILED;
        }
        Settings old = settings;
        settings = loadedSettings.value();
        String oldSha = pack == null ? null : pack.sha1();
        ReloadResult result = loadedSettings.result().and(loadPack());
        if (server == null || !old.mode().equals(settings.mode()) || old.port() != settings.port()
                || !old.bindAddress().equals(settings.bindAddress())) {
            stopHosting();
            result = result.and(startHosting());
        } else {
            server.setPack(pack);
        }
        String newSha = pack == null ? null : pack.sha1();
        if (settings.resendOnChange() && newSha != null && !newSha.equals(oldSha)) {
            plugin.getServer().getOnlinePlayers().forEach(this::send);
        }
        return result;
    }

    @Override
    protected void onDisable() {
        stopHosting();
        plugin.placeholders().unregister("logo");
        Glyphs.update(Map.of(), Key.key("phuwmc", "ranks"));
        loaded.clear();
    }

    // ---- Loading ----------------------------------------------------------------------

    /** The owner's pack plus PHUWMC's own images (the logo, ...). The owner's file is never changed. */
    private PackFile withExtras(PackFile original) throws IOException {
        List<PackExtras.Glyph> extras = new java.util.ArrayList<>();
        Settings s = settings;
        if (s.logo()) {
            Path logo = folder().resolve("logo.png");
            if (Files.notExists(logo)) {
                try (var in = plugin.getResource("pack-extras/logo.png")) {
                    if (in != null) {
                        Files.copy(in, logo);
                    }
                }
            }
            if (Files.exists(logo)) {
                extras.add(new PackExtras.Glyph("logo", Files.readAllBytes(logo), s.logoHeight(), s.logoAscent()));
            }
        }
        for (var source : extraSources.values()) {
            try {
                extras.addAll(source.get());
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[resource pack] Could not add generated images: " + e);
            }
        }
        Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        for (var source : fileSources.values()) {
            try {
                files.putAll(source.get());
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[resource pack] Could not add generated files: " + e);
            }
        }
        servedFiles = Set.copyOf(files.keySet());
        if (extras.isEmpty() && files.isEmpty()) {
            return original;
        }
        PackExtras.Result merged = PackExtras.merge(original.bytes(), original.font(), original.glyphs(), extras, files);
        if (merged.chars().isEmpty() && files.isEmpty()) {
            return original;
        }
        Map<String, String> glyphs = new java.util.LinkedHashMap<>(original.glyphs());
        glyphs.putAll(merged.chars());
        // For hosting.mode: url, this is the file to upload (it includes the logo and other extras).
        try {
            Files.write(folder().resolve("served-pack.zip"), merged.bytes());
        } catch (IOException e) {
            plugin.getLogger().warning("Could not write resourcepack/served-pack.zip: " + e.getMessage());
        }
        return new PackFile(merged.bytes(), PackFile.sha1(merged.bytes()), Map.copyOf(glyphs), original.font(),
                original.warnings());
    }

    public Path folder() {
        return plugin.getDataFolder().toPath().resolve("resourcepack");
    }

    private ReloadResult loadPack() {
        Path path = folder().resolve(settings.file());
        try {
            Files.createDirectories(folder());
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not create the resourcepack folder", e);
        }
        if (!path.normalize().startsWith(folder().normalize())) {
            plugin.getLogger().warning("[resourcepack.yml] 'file' must be inside plugins/PHUWMC/resourcepack/.");
            return ReloadResult.WARNINGS;
        }
        if (Files.notExists(path)) {
            pack = null;
            Glyphs.update(Map.of(), Key.key("phuwmc", "ranks"));
            plugin.getLogger().info("No resource pack yet. Make one with the PHUWMC Resource Pack Generator and save it as "
                    + "plugins/PHUWMC/resourcepack/" + settings.file() + ", then run /resourcepack reload.");
            return ReloadResult.SUCCESS;
        }
        try {
            PackFile read = withExtras(PackFile.read(path));
            pack = read;
            Glyphs.update(read.glyphs(), Key.key(read.font()));
            read.warnings().forEach(w -> plugin.getLogger().warning("[resource pack] " + w));
            plugin.getLogger().info("Resource pack loaded: " + read.glyphs().size() + " glyphs, "
                    + (read.bytes().length / 1024) + " KB, SHA-1 " + read.sha1());
            return read.warnings().isEmpty() ? ReloadResult.SUCCESS : ReloadResult.WARNINGS;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().severe("Could not read the resource pack " + path.getFileName() + ": " + e.getMessage()
                    + (pack != null ? " The previous pack is still in use." : ""));
            return ReloadResult.FAILED;
        }
    }

    private ReloadResult startHosting() {
        if (!settings.mode().equals("self-host")) {
            if (settings.url().isBlank()) {
                plugin.getLogger().warning("[resourcepack.yml] hosting.mode is url but hosting.url is empty, so the pack is not sent.");
                return ReloadResult.WARNINGS;
            }
            return ReloadResult.SUCCESS;
        }
        try {
            server = new PackServer(settings.bindAddress(), settings.port());
            server.setPack(pack);
            plugin.getLogger().info("Serving the resource pack on port " + server.port() + ".");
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

    /** The download address for this player, or null if the pack cannot be sent. */
    public String urlFor(Player player) {
        if (pack == null) {
            return null;
        }
        if (settings.mode().equals("url")) {
            return settings.url().isBlank() ? null : settings.url();
        }
        if (server == null) {
            return null;
        }
        String host = settings.publicAddress();
        if (host.isBlank() && player != null) {
            // The address the player typed to join is the one that reaches this machine.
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
            host = "[" + host + "]"; // IPv6
        }
        return "http://" + host + ":" + server.port() + "/" + pack.sha1() + ".zip";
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

    public boolean hasLoaded(Player player) {
        return loaded.contains(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (!settings.sendOnJoin() || pack == null) {
            return;
        }
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (isEnabled() && player.isOnline()) {
                send(player);
            }
        }, Math.max(1, settings.delayTicks()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        loaded.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStatus(PlayerResourcePackStatusEvent event) {
        if (!PACK_ID.equals(event.getID())) {
            return;
        }
        Player player = event.getPlayer();
        Settings s = settings;
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> loaded.add(player.getUniqueId());
            case DECLINED -> {
                plugin.getLogger().info(player.getName() + " declined the resource pack.");
                if (s.required() && s.kickOnDecline() && !player.hasPermission("phuwmc.resourcepack.bypass")) {
                    kickLater(player, s.declineMessage());
                }
            }
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD -> {
                plugin.getLogger().warning(player.getName() + " could not load the resource pack (" + event.getStatus()
                        + "). URL: " + urlFor(player));
                if (s.required() && !player.hasPermission("phuwmc.resourcepack.bypass")) {
                    kickLater(player, s.failedMessage());
                }
            }
            default -> {
            }
        }
    }

    private void kickLater(Player player, String message) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                player.kick(Text.parse(plugin.placeholders().apply(message, player)));
            }
        });
    }
}
