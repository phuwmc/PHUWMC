package com.phuwmc.core.hud;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The HUD (hud.yml): a sidebar per player (presets by world or permission, animated title),
 * boss bars, an optional always-on action bar, and /hud for titles and switching it off.
 * Everything is drawn per player, so placeholders show each player their own values.
 */
public final class HudModule extends Module implements Listener {

    public static final String USE = "phuwmc.hud", ADMIN = "phuwmc.hud.admin";

    private final ConfigFile file;
    private volatile HudSettings settings;
    private final NamespacedKey hiddenKey;
    private final Map<UUID, Board> boards = new HashMap<>();
    private final Map<UUID, Map<String, BossBar>> bars = new HashMap<>();
    private long ticks;
    private static final List<String> PARTS = List.of("sidebar", "bossbar", "actionbar");

    /** On the right of a line that has nothing to show there now. */
    private static final Component NOTHING = Component.text("-", net.kyori.adventure.text.format.NamedTextColor.GRAY);

    /** One player's sidebar. */
    private static final class Board {
        Scoreboard scoreboard;
        Objective objective;
        String preset;
        int lines;
    }

    public HudModule(PHUWMCCore plugin) {
        super(plugin, "hud");
        this.file = new ConfigFile(plugin, "hud.yml");
        this.hiddenKey = new NamespacedKey(plugin, "hud_hidden");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<HudSettings> loaded = file.load(HudSettings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(HudSettings::from);
        listen(this);
        repeat(this::tick, 10, 1);
        // For menus and messages: whether each part of this player's HUD is on.
        for (String part : PARTS) {
            plugin.placeholders().register("hud_" + part, p -> p == null ? "" : hidden(p, part) ? "off" : "on");
            plugin.toggles().register(part, p -> !hidden(p, part), (p, on) -> {
                // "all" hid everything at once: switching one part back on keeps the others hidden.
                if (hidden(p, "all")) {
                    setHidden(p, "all", false);
                    PARTS.forEach(other -> setHidden(p, other, true));
                }
                setHidden(p, part, !on);
            });
        }
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<HudSettings> loaded = file.load(HudSettings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        clearAll();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        PARTS.forEach(part -> plugin.placeholders().unregister("hud_" + part));
        PARTS.forEach(part -> plugin.toggles().unregister(part));
        clearAll();
    }

    private void clearAll() {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            clear(p);
        }
        boards.clear();
        bars.clear();
    }

    private void clear(Player p) {
        Board b = boards.remove(p.getUniqueId());
        if (b != null && p.getScoreboard() == b.scoreboard) {
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
        Map<String, BossBar> mine = bars.remove(p.getUniqueId());
        if (mine != null) {
            mine.values().forEach(p::hideBossBar);
        }
    }

    // ---- Who sees what ----------------------------------------------------------------------

    private static boolean matches(Player p, List<String> worlds, String permission) {
        return (worlds.isEmpty() || worlds.contains(p.getWorld().getName().toLowerCase(Locale.ROOT)))
                && (permission == null || permission.isBlank() || p.hasPermission(permission));
    }

    public boolean hidden(Player p, String part) {
        String v = p.getPersistentDataContainer().get(hiddenKey, PersistentDataType.STRING);
        return v != null && (v.contains("all") || v.contains(part));
    }

    private void setHidden(Player p, String part, boolean hide) {
        String v = p.getPersistentDataContainer().getOrDefault(hiddenKey, PersistentDataType.STRING, "");
        List<String> parts = new ArrayList<>(List.of(v.isEmpty() ? new String[0] : v.split(",")));
        parts.remove(part);
        if (hide) {
            parts.add(part);
        }
        p.getPersistentDataContainer().set(hiddenKey, PersistentDataType.STRING, String.join(",", parts));
    }

    /** Sidebars other modules put in place of the normal one (a minigame's scoreboard). */
    private final Map<UUID, HudSettings.Sidebar> overrides = new HashMap<>();

    /**
     * Shows this sidebar to the player instead of their hud.yml one, until it is cleared with
     * null. Lines are MiniMessage with placeholders, redrawn at the HUD's normal interval.
     */
    public void override(UUID id, String key, List<String> title, List<String> lines) {
        if (key == null) {
            overrides.remove(id);
            return;
        }
        HudSettings.Sidebar now = overrides.get(id);
        if (now == null || !now.id().equals(key) || !now.lines().equals(lines) || !now.titleFrames().equals(title)) {
            overrides.put(id, new HudSettings.Sidebar(key, List.copyOf(title), 20,
                    lines.size() > 15 ? List.copyOf(lines.subList(0, 15)) : List.copyOf(lines), List.of(), ""));
        }
    }

    HudSettings.Sidebar presetFor(Player p) {
        HudSettings.Sidebar forced = overrides.get(p.getUniqueId());
        if (forced != null) {
            return forced;
        }
        for (HudSettings.Sidebar s : settings.sidebars().values()) {
            if (matches(p, s.worlds(), s.permission())) {
                return s;
            }
        }
        return null;
    }

    private Component render(String text, Player p) {
        return Text.parse(plugin.placeholders().apply(text, p), plugin.packLoaded(p));
    }

    /** A sidebar title or line is one line of text: line breaks go. */
    static String oneLine(String text) {
        return text;
    }

    private Component renderLine(String text, Player p, boolean packLoaded) {
        return Text.parse(plugin.placeholders().apply(oneLine(text), p).replace("\n", "").replace("<newline>", "").replace("<br>", ""),
                packLoaded);
    }

    // ---- Drawing ----------------------------------------------------------------------------

    private void tick() {
        ticks++;
        HudSettings s = settings;
        boolean redraw = ticks % s.updateTicks() == 0;
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            drawSidebar(p, s, redraw);
            if (redraw) {
                drawBars(p, s);
            }
            if (redraw && wantsActionBar(p, s) && ticks % 40 == 0) {
                p.sendActionBar(render(s.actionBar().text(), p));
            }
        }
    }

    private boolean wantsActionBar(Player p, HudSettings s) {
        return s.actionBar().enabled() && !hidden(p, "actionbar") && matches(p, s.actionBar().worlds(), s.actionBar().permission());
    }

    private void drawSidebar(Player p, HudSettings s, boolean redraw) {
        HudSettings.Sidebar preset = hidden(p, "sidebar") ? null : presetFor(p);
        Board b = boards.get(p.getUniqueId());
        if (preset == null) {
            if (b != null) {
                boards.remove(p.getUniqueId());
                if (p.getScoreboard() == b.scoreboard) {
                    p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
                }
            }
            return;
        }
        boolean fresh = false;
        if (b == null || !preset.id().equals(b.preset) || p.getScoreboard() != b.scoreboard) {
            b = new Board();
            b.scoreboard = Bukkit.getScoreboardManager().getNewScoreboard();
            b.objective = b.scoreboard.registerNewObjective("phuwmc_hud", Criteria.DUMMY, Component.empty());
            b.objective.setDisplaySlot(DisplaySlot.SIDEBAR);
            b.objective.numberFormat(NumberFormat.blank());
            b.preset = preset.id();
            boards.put(p.getUniqueId(), b);
            p.setScoreboard(b.scoreboard);
            fresh = true;
        }
        if (fresh || ticks % preset.frameTicks() == 0) {
            List<String> frames = preset.titleFrames();
            String frame = frames.isEmpty() ? "" : frames.get((int) ((ticks / preset.frameTicks()) % frames.size()));
            b.objective.displayName(renderLine(frame, p, plugin.packLoaded(p)));
        }
        if (!fresh && !redraw) {
            return;
        }
        List<String> lines = preset.lines();
        // One score entry per line; the text is the entry's display name (nothing on the right unless the line says so).
        for (int i = 0; i < lines.size(); i++) {
            var score = b.objective.getScore("line" + i);
            score.setScore(lines.size() - i);
            // What stands after <right> is on the right, where Minecraft has the score.
            String line = lines.get(i);
            int cut = line.indexOf(HudSettings.RIGHT);
            score.customName(renderLine(cut < 0 ? line : line.substring(0, cut), p, plugin.packLoaded(p)));
            Component value = cut < 0 ? null : renderLine(line.substring(cut + HudSettings.RIGHT.length()), p, plugin.packLoaded(p));
            score.numberFormat(value == null ? null : NumberFormat.fixed(Text.plain(value).isBlank() ? NOTHING : value));
        }
        for (int i = lines.size(); i < b.lines; i++) {
            b.scoreboard.resetScores("line" + i);
        }
        b.lines = lines.size();
    }

    private void drawBars(Player p, HudSettings s) {
        Map<String, BossBar> mine = bars.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        List<String> wanted = new ArrayList<>();
        if (!hidden(p, "bossbar")) {
            for (HudSettings.Bar bar : s.bars()) {
                if (!matches(p, bar.worlds(), bar.permission())) {
                    continue;
                }
                wanted.add(bar.id());
                Component text = render(bar.text(), p);
                float progress = HudSettings.progress(plugin.placeholders().apply(bar.progress(), p));
                BossBar b = mine.get(bar.id());
                if (b == null) {
                    b = BossBar.bossBar(text, progress, bar.color(), bar.overlay());
                    mine.put(bar.id(), b);
                    p.showBossBar(b);
                } else {
                    b.name(text);
                    b.progress(progress);
                    b.color(bar.color());
                    b.overlay(bar.overlay());
                }
            }
        }
        mine.entrySet().removeIf(e -> {
            if (!wanted.contains(e.getKey())) {
                p.hideBossBar(e.getValue());
                return true;
            }
            return false;
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        boards.remove(event.getPlayer().getUniqueId());
        bars.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        boards.remove(event.getPlayer().getUniqueId());
        bars.remove(event.getPlayer().getUniqueId());
    }

    // ---- /hud -------------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, HudModule module) {
        return List.of(new HudCommand(plugin, module));
    }

    static final class HudCommand extends CoreCommand {
        private final HudModule m;

        HudCommand(PHUWMCCore plugin, HudModule module) {
            super(plugin, "hud", "Turn parts of your HUD on or off", List.of(), "hud", USE);
            this.m = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("title")) {
                title(sender, args);
                return;
            }
            if (PARTS.contains(sub) || sub.equals("all")) {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                boolean hide = args.length >= 2 ? args[1].equalsIgnoreCase("off") : !m.hidden(p, sub);
                m.setHidden(p, sub, hide);
                if (sub.equals("all") && !hide) {
                    for (String part : PARTS) {
                        m.setHidden(p, part, false);
                    }
                }
                messages().send(p, hide ? "hud.hidden" : "hud.shown", Placeholder.unparsed("part", sub));
                return;
            }
            messages().sendList(sender, "hud.help");
        }

        /** /hud title <player|all> <title> [| subtitle] (Admins) */
        private void title(CommandSender sender, String[] args) {
            if (!require(sender, ADMIN)) {
                return;
            }
            if (args.length < 3) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/phuwmc hud title <player|all> <title> [| subtitle]"));
                return;
            }
            String text = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
            String[] parts = text.split("\\|", 2);
            List<Player> to = new ArrayList<>();
            if (args[1].equalsIgnoreCase("all")) {
                to.addAll(plugin.getServer().getOnlinePlayers());
            } else {
                Player p = plugin.findVisiblePlayer(sender, args[1]);
                if (p == null) {
                    messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[1]));
                    return;
                }
                to.add(p);
            }
            for (Player p : to) {
                p.showTitle(Title.title(m.render(parts[0].trim(), p), parts.length > 1 ? m.render(parts[1].trim(), p) : Component.empty(),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(600))));
            }
            messages().send(sender, "hud.title-sent", Placeholder.unparsed("count", String.valueOf(to.size())));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                List<String> o = new ArrayList<>(List.of("sidebar", "bossbar", "actionbar", "all"));
                if (sender.hasPermission(ADMIN)) {
                    o.add("title");
                }
                return o;
            }
            if (args.length == 2) {
                if (args[0].equalsIgnoreCase("title")) {
                    List<String> o = new ArrayList<>(visiblePlayers(sender));
                    o.add("all");
                    return o;
                }
                return List.of("on", "off");
            }
            return List.of();
        }
    }
}
