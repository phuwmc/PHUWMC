package com.phuwmc.core.motd;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.util.CachedServerIcon;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * The message, player count and icon shown in the multiplayer server list.
 * The ping event can run off the main thread, so it only reads an immutable
 * settings snapshot and thread-safe server values.
 */
public final class MotdModule extends Module implements Listener {

    public record Motd(String line1, String line2, String icon) {
    }

    /** A set of MOTDs used between two dates every year ("12-20" to "12-27"; may wrap past new year). */
    public record Scheduled(String set, java.time.MonthDay from, java.time.MonthDay to) {
        boolean covers(java.time.MonthDay day) {
            return from.isAfter(to) ? !day.isBefore(from) || !day.isAfter(to) : !day.isBefore(from) && !day.isAfter(to);
        }
    }

    /** The list of online players shown when someone hovers over the player count. */
    public record OnlineList(boolean enabled, List<String> header, String line, int max, String more, String empty, List<String> footer) {
        static OnlineList from(Cfg cfg) {
            return new OnlineList(cfg.bool("players.online-list.enabled"), cfg.lines("players.online-list.header"),
                    cfg.string("players.online-list.line"), cfg.integer("players.online-list.max", 0, 50),
                    cfg.string("players.online-list.more"), cfg.string("players.online-list.empty"),
                    cfg.lines("players.online-list.footer"));
        }
    }

    public record Settings(
            String rotation,
            long intervalMs,
            Map<String, List<Motd>> sets,
            List<Scheduled> scheduled,
            boolean maintenanceEnabled,
            boolean fullEnabled,
            boolean hidePlayerCount,
            int maxPlayers,
            boolean maxIsOnlinePlusOne,
            List<String> hoverLines,
            String countText,
            String defaultIcon,
            OnlineList onlineList
    ) {
        static Settings from(Cfg cfg) {
            Map<String, List<Motd>> sets = new HashMap<>();
            List<String> setNames = new ArrayList<>(List.of("default", "maintenance", "full"));
            var motdSection = cfg.user().getConfigurationSection("motds");
            if (motdSection != null) {
                for (String key : motdSection.getKeys(false)) {
                    if (!setNames.contains(key)) {
                        setNames.add(key);
                    }
                }
            }
            for (String set : setNames) {
                List<Motd> motds = new ArrayList<>();
                List<?> raw = cfg.user().getList("motds." + set);
                if (raw != null) {
                    int index = 0;
                    for (Object item : raw) {
                        index++;
                        if (item instanceof Map<?, ?> map) {
                            Object l1 = map.get("line1");
                            Object l2 = map.get("line2");
                            Object icon = map.get("icon");
                            motds.add(new Motd(l1 == null ? "" : String.valueOf(l1), l2 == null ? "" : String.valueOf(l2),
                                    icon == null ? "" : String.valueOf(icon)));
                        } else {
                            cfg.warn("motds." + set + " entry " + index + " needs line1 and line2. Skipping it.");
                        }
                    }
                }
                sets.put(set, List.copyOf(motds));
            }
            if (sets.get("default").isEmpty()) {
                cfg.warn("motds.default has no MOTDs. Using a plain fallback.");
                sets.put("default", List.of(new Motd("<primary>" + "%server_name%", "", "")));
            }
            List<Scheduled> scheduled = new ArrayList<>();
            List<?> rawScheduled = cfg.user().getList("scheduled", List.of());
            int n = 0;
            for (Object item : rawScheduled) {
                n++;
                if (item instanceof Map<?, ?> map) {
                    String set = String.valueOf(map.get("set"));
                    try {
                        java.time.MonthDay from = java.time.MonthDay.parse("--" + String.valueOf(map.get("from")).trim());
                        java.time.MonthDay to = java.time.MonthDay.parse("--" + String.valueOf(map.get("to")).trim());
                        if (sets.getOrDefault(set, List.of()).isEmpty()) {
                            cfg.warn("scheduled entry " + n + ": there is no MOTD set called '" + set + "' under motds. Skipping it.");
                        } else {
                            scheduled.add(new Scheduled(set, from, to));
                        }
                    } catch (java.time.format.DateTimeParseException e) {
                        cfg.warn("scheduled entry " + n + ": from and to are month-day, like \"12-20\". Skipping it.");
                    }
                } else {
                    cfg.warn("scheduled entry " + n + " needs set, from and to. Skipping it.");
                }
            }
            String max = cfg.string("players.max-players").trim();
            int maxPlayers = -1;
            boolean plusOne = false;
            if (max.equalsIgnoreCase("online+1")) {
                plusOne = true;
            } else {
                try {
                    maxPlayers = Integer.parseInt(max);
                } catch (NumberFormatException e) {
                    cfg.warn("players.max-players must be a number, -1, or online+1. Using the server's real value.");
                }
            }
            return new Settings(
                    cfg.choice("rotation", "random", "sequential", "timed"),
                    (long) (cfg.decimal("rotation-seconds", 1, 86400) * 1000),
                    Map.copyOf(sets),
                    List.copyOf(scheduled),
                    cfg.bool("conditions.maintenance-when-whitelisted"),
                    cfg.bool("conditions.full-when-full"),
                    cfg.bool("players.hide-count"),
                    maxPlayers,
                    plusOne,
                    cfg.lines("players.hover"),
                    cfg.string("players.count-text"),
                    cfg.string("icon"),
                    OnlineList.from(cfg));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private volatile Map<String, CachedServerIcon> icons = Map.of();
    private final AtomicInteger sequence = new AtomicInteger();
    /** The hover lines for the online list, rebuilt every second on the main thread (the ping can run off it). */
    private volatile List<String> onlineLines = List.of();

    public MotdModule(PHUWMCCore plugin) {
        super(plugin, "motd");
        this.file = new ConfigFile(plugin, "motd.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        saveDefaultIcon();
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        loadIcons();
        listen(this);
        repeat(this::buildOnlineList, 1L, 20L);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        buildOnlineList();
        return loadIcons() ? loaded.result() : ReloadResult.WARNINGS.and(loaded.result());
    }

    /** Picks the MOTD that applies right now. */
    public Motd current(int online, int max) {
        Settings s = settings;
        String set = "default";
        if ((plugin.maintenance().on() || s.maintenanceEnabled() && Bukkit.hasWhitelist()) && !s.sets().get("maintenance").isEmpty()) {
            set = "maintenance";
        } else if (s.fullEnabled() && online >= max && !s.sets().get("full").isEmpty()) {
            set = "full";
        } else {
            java.time.MonthDay today = java.time.MonthDay.now();
            for (Scheduled sc : s.scheduled()) {
                if (sc.covers(today)) {
                    set = sc.set();
                    break;
                }
            }
        }
        List<Motd> options = s.sets().get(set);
        int index = switch (s.rotation()) {
            case "sequential" -> Math.floorMod(sequence.getAndIncrement(), options.size());
            // Everyone sees the same one, changing every rotation-seconds.
            case "timed" -> (int) Math.floorMod(System.currentTimeMillis() / s.intervalMs(), (long) options.size());
            default -> ThreadLocalRandom.current().nextInt(options.size());
        };
        return options.get(index);
    }

    public Component render(Motd motd) {
        return Text.parse(plugin.placeholders().apply(motd.line1() + "\n" + motd.line2(), null));
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPing(PaperServerListPingEvent event) {
        Settings s = settings;
        var net = plugin.network();
        if (net != null && net.active()) {
            // The server list shows everyone on the network, not only this server's players.
            event.setNumPlayers(event.getNumPlayers() + net.onlineElsewhere());
        }
        Motd motd = current(event.getNumPlayers(), event.getMaxPlayers());
        event.motd(render(motd));

        String iconName = motd.icon().isBlank() ? s.defaultIcon() : motd.icon();
        CachedServerIcon icon = icons.get(iconName);
        if (icon != null) {
            event.setServerIcon(icon);
        }

        if (s.hidePlayerCount()) {
            event.setHidePlayers(true);
            return;
        }
        if (s.maxIsOnlinePlusOne()) {
            event.setMaxPlayers(event.getNumPlayers() + 1);
        } else if (s.maxPlayers() >= 0) {
            event.setMaxPlayers(s.maxPlayers());
        }
        if (s.hoverLines().isEmpty() && s.onlineList().enabled()) {
            List<PaperServerListPingEvent.ListedPlayerInfo> listed = event.getListedPlayers();
            listed.clear();
            for (String text : onlineLines) {
                listed.add(new PaperServerListPingEvent.ListedPlayerInfo(text, new UUID(0, 0)));
            }
        } else if (!s.hoverLines().isEmpty()) {
            List<PaperServerListPingEvent.ListedPlayerInfo> listed = event.getListedPlayers();
            listed.clear();
            for (String line : s.hoverLines()) {
                // The hover list only supports legacy colour codes, so gradients become their nearest colours.
                String text = LegacyComponentSerializer.legacySection()
                        .serialize(Text.parse(plugin.placeholders().apply(line, null)));
                listed.add(new PaperServerListPingEvent.ListedPlayerInfo(text, new UUID(0, 0)));
            }
        }
        if (!s.countText().isBlank()) {
            // A protocol the client cannot match makes it show this text instead of the player count.
            event.setVersion(LegacyComponentSerializer.legacySection()
                    .serialize(Text.parse(plugin.placeholders().apply(s.countText(), null))));
            event.setProtocolVersion(-1);
        }
    }

    /** Someone in the online list. {@code here} is null while they are on another server of the network. */
    record Listed(UUID uuid, String name, int weight, org.bukkit.entity.Player here) {
    }

    /** Everyone on the network but vanished staff, highest rank first, then by name. */
    private List<Listed> listedPlayers() {
        List<Listed> players = new ArrayList<>();
        for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
            if (!plugin.isVanished(p)) {
                players.add(new Listed(p.getUniqueId(), p.getName(), weight(p.getUniqueId()), p));
            }
        }
        var net = plugin.network();
        if (net != null && net.active()) {
            net.playersElsewhere().forEach(r -> players.add(new Listed(r.uuid(), r.name(), weight(r.uuid()), null)));
        }
        return inOrder(players);
    }

    private int weight(UUID id) {
        var rank = plugin.rankOf(id);
        return rank == null ? 0 : rank.weight();
    }

    /** Sorted, and each player once: who is just moving may still be known on the other server too. */
    static List<Listed> inOrder(List<Listed> players) {
        Map<UUID, Listed> once = new java.util.LinkedHashMap<>();
        for (Listed p : players) {
            once.merge(p.uuid(), p, (a, b) -> a.here() != null ? a : b);
        }
        List<Listed> out = new ArrayList<>(once.values());
        out.sort(java.util.Comparator.comparingInt((Listed p) -> -p.weight())
                .thenComparing(p -> p.name().toLowerCase(java.util.Locale.ROOT)));
        return out;
    }

    /** The line of someone on another server: name and rank are known there, the rest (ping, world...) is left out. */
    private String remoteLine(String line, Listed p) {
        var rank = plugin.rankOf(p.uuid());
        String text = line.replace("%player_name_colored%", plugin.nameColor(rank).wrap(p.name()))
                .replace("%player_name%", p.name())
                .replace("%player_displayname%", p.name())
                .replace("%rank_prefix%", plugin.tagRow(p.uuid(), PHUWMCCore.Tags.TEXT, true))
                .replace("%rank_tag%", plugin.tagRow(p.uuid(), PHUWMCCore.Tags.TEXT, false))
                .replace("%rank_tags%", plugin.rankTags(p.uuid()))
                .replace("%rank_name%", rank == null ? "" : rank.styledName())
                .replace("%rank%", rank == null ? "" : rank.displayMiniMessage())
                .replace("%rank_color%", rank == null ? "<white>" : Text.colorTag(plugin.nameColor(rank).primary()));
        return legacy(text.replaceAll("%(player_ping|player_world|rank_id|rank_prefix_only|rank_tag_only|rank_icon|afk)%", ""), null);
    }

    private void buildOnlineList() {
        OnlineList o = settings.onlineList();
        if (!o.enabled()) {
            onlineLines = List.of();
            return;
        }
        List<Listed> players = listedPlayers();
        String count = String.valueOf(players.size());
        List<String> lines = new ArrayList<>();
        for (String h : o.header()) {
            lines.add(legacy(h.replace("%count%", count), null));
        }
        if (players.isEmpty()) {
            if (!o.empty().isBlank()) {
                lines.add(legacy(o.empty(), null));
            }
        } else {
            int shown = Math.min(players.size(), o.max());
            for (int i = 0; i < shown; i++) {
                Listed p = players.get(i);
                String line = o.line().replace("%count%", count);
                lines.add(p.here() != null ? legacy(line, p.here()) : remoteLine(line, p));
            }
            int more = players.size() - shown;
            if (more > 0 && !o.more().isBlank()) {
                lines.add(legacy(o.more().replace("%more%", String.valueOf(more)).replace("%count%", count), null));
            }
        }
        for (String f : o.footer()) {
            lines.add(legacy(f.replace("%count%", count), null));
        }
        onlineLines = List.copyOf(lines);
    }

    /** The hover list only supports legacy colour codes, so gradients become their nearest colours. */
    private String legacy(String line, org.bukkit.entity.Player player) {
        return LegacyComponentSerializer.legacySection().serialize(Text.parse(plugin.placeholders().apply(line, player)));
    }

    // ---- Icons ------------------------------------------------------------------------

    private File iconFolder() {
        return new File(plugin.getDataFolder(), "icons");
    }

    /** A new server gets the Nano Games cube as its icon (the owner's own picture, 22 Dec 2026). */
    private void saveDefaultIcon() {
        File folder = iconFolder();
        if (!folder.exists()) {
            plugin.saveResource("icons/server-icon.png", false);
        }
    }

    /** The PHUWMC logos that earlier versions wrote into the icons folder. Wherever one still is, the cube takes its place. */
    private static final List<String> OWN_LOGOS = List.of("upgrades/phuwmc-logo/server-icon.png", "upgrades/branding/server-icon.png",
            "upgrades/round-logo/server-icon.png");
    private boolean toldOwnLogo;

    private boolean ownLogo(File iconFile) {
        try {
            byte[] have = Files.readAllBytes(iconFile.toPath());
            for (String name : OWN_LOGOS) {
                try (InputStream in = plugin.getResource(name)) {
                    if (in != null && java.util.Arrays.equals(have, in.readAllBytes())) {
                        return true;
                    }
                }
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    /** Loads every icon the settings mention. Images of any size are scaled to 64x64. */
    private boolean loadIcons() {
        Settings s = settings;
        List<String> names = new ArrayList<>();
        if (!s.defaultIcon().isBlank()) {
            names.add(s.defaultIcon());
        }
        s.sets().values().forEach(list -> list.forEach(m -> {
            if (!m.icon().isBlank()) {
                names.add(m.icon());
            }
        }));
        boolean ok = true;
        Map<String, CachedServerIcon> loaded = new HashMap<>();
        for (String name : names) {
            if (loaded.containsKey(name)) {
                continue;
            }
            File iconFile = new File(iconFolder(), name);
            if (!iconFile.toPath().normalize().startsWith(iconFolder().toPath().normalize())) {
                plugin.getLogger().warning("[motd.yml] Icon '" + name + "' must be inside plugins/PHUWMC/icons/.");
                ok = false;
                continue;
            }
            if (!iconFile.exists()) {
                continue; // no picture of that name: the server's own server-icon.png is shown
            }
            if (ownLogo(iconFile)) {
                // An old PHUWMC logo: the Nano Games cube goes where it was. A picture the owner put there is never touched.
                try (InputStream cube = plugin.getResource("icons/server-icon.png")) {
                    if (cube != null) {
                        Files.write(iconFile.toPath(), cube.readAllBytes());
                        if (!toldOwnLogo) {
                            toldOwnLogo = true;
                            plugin.getLogger().info("[motd.yml] icons/" + name + " was the old PHUWMC logo: the Nano Games cube is there now.");
                        }
                    }
                } catch (IOException e) {
                    plugin.getLogger().warning("[motd.yml] Could not replace the old logo icons/" + name + ": " + e.getMessage());
                }
            }
            try (InputStream in = Files.newInputStream(iconFile.toPath())) {
                BufferedImage image = ImageIO.read(in);
                if (image == null) {
                    throw new IOException("not a PNG or JPEG image");
                }
                loaded.put(name, Bukkit.loadServerIcon(scale(image)));
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "[motd.yml] Could not load icon icons/" + name + ": " + e.getMessage());
                ok = false;
            }
        }
        icons = Map.copyOf(loaded);
        return ok;
    }

    private static BufferedImage scale(BufferedImage source) {
        if (source.getWidth() == 64 && source.getHeight() == 64) {
            return source;
        }
        BufferedImage scaled = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scaled.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(source, 0, 0, 64, 64, null);
        g.dispose();
        return scaled;
    }
}
