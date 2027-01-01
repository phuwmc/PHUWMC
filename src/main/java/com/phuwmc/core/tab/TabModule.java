package com.phuwmc.core.tab;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.ranks.PlayerRankChangeEvent;
import com.phuwmc.core.ranks.Rank;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tab list header, footer and player names. Updates when players join or quit,
 * when a rank changes, and (optionally) on a timer for animations and live values
 * such as ping. Only changed text is sent to players.
 */
public final class TabModule extends Module implements Listener {

    /** A header or footer: one or more frames of lines, shown in turn. */
    public record Section(boolean enabled, List<List<String>> frames, int frameIntervalTicks) {

        List<String> currentFrame() {
            if (frames.size() == 1) {
                return frames.getFirst();
            }
            return frames.get((int) ((Bukkit.getCurrentTick() / frameIntervalTicks) % frames.size()));
        }

        static Section from(Cfg cfg, String path) {
            List<List<String>> frames = new ArrayList<>();
            List<?> rawFrames = cfg.user().getList(path + ".frames");
            if (rawFrames != null && !rawFrames.isEmpty()) {
                for (Object frame : rawFrames) {
                    if (frame instanceof List<?> list) {
                        frames.add(list.stream().map(o -> o == null ? "" : String.valueOf(o)).toList());
                    } else if (frame != null) {
                        frames.add(List.of(String.valueOf(frame).split("\n", -1)));
                    }
                }
            }
            if (frames.isEmpty()) {
                frames.add(cfg.lines(path + ".lines"));
            }
            // extra-lines: added under every frame, so a header someone has made their own still gets them.
            boolean hasExtra = cfg.user().contains(path + ".extra-lines") || cfg.bundled() != null && cfg.bundled().contains(path + ".extra-lines");
            List<String> extra = hasExtra ? cfg.lines(path + ".extra-lines") : List.of();
            if (!extra.isEmpty()) {
                List<List<String>> withExtra = new ArrayList<>();
                for (List<String> f : frames) {
                    List<String> all = new ArrayList<>(f);
                    all.addAll(extra);
                    withExtra.add(all);
                }
                frames = withExtra;
            }
            return new Section(cfg.bool(path + ".enabled"), List.copyOf(frames),
                    cfg.integer(path + ".frame-interval-ticks", 1, 72000));
        }
    }

    public record Settings(int updateIntervalTicks, Section header, Section footer,
                           boolean namesEnabled, String nameFormat, boolean sortByRank, String address, Map<String, String> gameLines) {
        static Settings from(Cfg cfg) {
            Map<String, String> games = new HashMap<>();
            var lines = cfg.section("header.game-lines");
            if (lines == null && cfg.bundled() != null) {
                lines = cfg.bundled().getConfigurationSection("header.game-lines");
            }
            if (lines != null) {
                for (String game : lines.getKeys(false)) {
                    games.put(game, lines.getString(game, ""));
                }
            }
            return new Settings(
                    cfg.integer("update-interval-ticks", 0, 72000),
                    Section.from(cfg, "header"),
                    Section.from(cfg, "footer"),
                    cfg.bool("player-names.enabled"),
                    cfg.string("player-names.format"),
                    cfg.bool("player-names.sort-by-rank"), cfg.string("server-address").strip(), Map.copyOf(games));
        }
    }

    private record Shown(Component header, Component footer, Component name) {
    }

    private final ConfigFile file;
    private Settings settings;
    private BukkitTask timer;
    private final Map<UUID, Shown> shown = new HashMap<>();

    public TabModule(PHUWMCCore plugin) {
        super(plugin, "tab");
        this.file = new ConfigFile(plugin, "tab.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        plugin.placeholders().register("server_address", p -> Text.escape(com.phuwmc.core.core.SmallCaps.convert(settings.address())));
        start();
        // The Velocity add-on (phuwmc-velocity.jar) shows this server's players in the other servers' tab lists.
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, PROXY_CHANNEL);
        repeat(this::tellProxy, 40, 40);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        // Clear what was shown first, so a section switched off does not leave old text behind.
        plugin.getServer().getOnlinePlayers().forEach(this::reset);
        settings = loaded.value();
        cancelTask(timer);
        start();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        plugin.getServer().getOnlinePlayers().forEach(this::reset);
        plugin.placeholders().unregister("server_address");
        shown.clear();
    }

    /** What is shown of a header or footer: with the line of the player's game under it, and without an address nobody filled in. */
    static List<String> lines(List<String> frame, String gameLine, String address) {
        List<String> out = new ArrayList<>(frame);
        if (gameLine != null && !gameLine.isBlank()) {
            out.add(gameLine);
        }
        if (address.isEmpty()) {
            out.removeIf(l -> l.contains("%server_address%"));
        }
        return out;
    }

    static final String PROXY_CHANNEL = "phuwmc:tab";
    private String toldProxy = "";
    private int sinceTold;

    /** The lines of this server's players, as JSON for the Velocity add-on. Vanished players are left out. */
    static String proxyMessage(List<String[]> players) {
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        for (String[] p : players) {
            com.google.gson.JsonObject o = new com.google.gson.JsonObject();
            o.addProperty("u", p[0]);
            o.addProperty("n", p[1]);
            o.addProperty("d", p[2]);
            o.addProperty("o", Integer.parseInt(p[3]));
            array.add(o);
        }
        com.google.gson.JsonObject root = new com.google.gson.JsonObject();
        root.add("players", array);
        return root.toString();
    }

    /**
     * On a network, every two seconds: tells the proxy how each player's line looks here (when it changed,
     * and every ten seconds anyway). Without the add-on on Velocity nothing listens, and nothing happens.
     */
    private void tellProxy() {
        var network = plugin.network();
        if (network == null || !network.active()) {
            return;
        }
        Player carrier = null;
        List<String[]> players = new ArrayList<>();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            carrier = carrier == null ? p : carrier;
            if (plugin.isVanished(p)) {
                continue;
            }
            Component line = p.playerListName();
            players.add(new String[]{p.getUniqueId().toString(), p.getName(),
                    net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(line == null ? Component.text(p.getName()) : line),
                    String.valueOf(p.getPlayerListOrder())});
        }
        if (carrier == null) {
            toldProxy = "";
            return; // nobody here: the proxy knows that by itself
        }
        String message = proxyMessage(players);
        if (message.equals(toldProxy) && ++sinceTold < 5) {
            return;
        }
        toldProxy = message;
        sinceTold = 0;
        carrier.sendPluginMessage(plugin, PROXY_CHANNEL, message.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private void start() {
        shown.clear();
        refreshAll();
        if (settings.updateIntervalTicks() > 0) {
            timer = repeat(this::refreshAll, settings.updateIntervalTicks(), settings.updateIntervalTicks());
        }
    }

    public void refreshAll() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            refresh(player);
        }
    }

    public void refresh(Player player) {
        Shown before = shown.get(player.getUniqueId());
        Component header = render(settings.header(), player, gameLine(player));
        Component footer = render(settings.footer(), player, null);
        if (plugin.coreSettings().testServer()) {
            // Nobody should mistake a test server for the real one.
            footer = footer.appendNewline().append(Text.parse("<red><bold>TEST SERVER</bold></red> <gray>nothing here counts on the network"));
        }
        Component name = null;

        if (settings.header().enabled() || settings.footer().enabled()) {
            if (before == null || !header.equals(before.header()) || !footer.equals(before.footer())) {
                player.sendPlayerListHeaderAndFooter(header, footer);
            }
        }
        if (settings.namesEnabled()) {
            Rank rank = plugin.rankOf(player.getUniqueId());
            String format = rank != null && !rank.tabFormat().isBlank() ? rank.tabFormat() : settings.nameFormat();
            String afkFormat = plugin.afkTabFormat(player);
            if (afkFormat != null) {
                format = afkFormat;
            }
            // In the tab list the tags are icons only (the words for who has no resource pack).
            format = format.replace("%rank_prefix%", plugin.tagRow(player.getUniqueId(), PHUWMCCore.Tags.TAB, true))
                    .replace("%rank_tag%", plugin.tagRow(player.getUniqueId(), PHUWMCCore.Tags.TAB, false));
            name = Text.parse(plugin.placeholders().apply(format, player), true);
            if (before == null || !name.equals(before.name())) {
                player.playerListName(name);
            }
            int order = settings.sortByRank() && rank != null ? rank.weight() : 0;
            if (player.getPlayerListOrder() != order) {
                player.setPlayerListOrder(order);
            }
        }
        shown.put(player.getUniqueId(), new Shown(header, footer, name));
    }

    private String gameLine(Player player) {
        var games = plugin.minigames();
        String game = games == null || !games.isEnabled() ? null : games.gameShown(player.getUniqueId());
        return game == null ? null : settings.gameLines().get(game);
    }

    private Component render(Section section, Player player, String gameLine) {
        if (!section.enabled()) {
            return Component.empty();
        }
        return Text.parse(plugin.placeholders().apply(String.join("\n", lines(section.currentFrame(), gameLine, settings.address())), player),
                plugin.packLoaded(player));
    }

    private void reset(Player player) {
        player.sendPlayerListHeaderAndFooter(Component.empty(), Component.empty());
        player.playerListName(null);
        player.setPlayerListOrder(0);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
        // Everyone else's "online players" count changed too.
        for (Player other : plugin.getServer().getOnlinePlayers()) {
            if (!other.equals(event.getPlayer())) {
                refresh(other);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        shown.remove(event.getPlayer().getUniqueId());
        // The player still counts as online during this event, so update on the next tick.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (isEnabled()) {
                refreshAll();
            }
        });
    }

    @EventHandler
    public void onAfkChange(com.phuwmc.core.afk.PlayerAfkChangeEvent event) {
        refresh(event.getPlayer());
    }

    @EventHandler
    public void onRankChange(PlayerRankChangeEvent event) {
        Player player = plugin.getServer().getPlayer(event.getPlayerId());
        if (player != null) {
            refresh(player);
        }
    }
}
