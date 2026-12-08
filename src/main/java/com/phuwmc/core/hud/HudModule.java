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

    HudSettings.Sidebar presetFor(Player p) {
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

    /**
     * A sidebar title or line is one line of text: %logo% (sized for the tab list, with empty
     * lines under it) becomes %logo_hud%, the logo sized for the sidebar, and line breaks go.
     */
    static String oneLine(String text) {
        return text.replace("%logo%", "%" + com.phuwmc.core.resourcepack.ResourcePackModule.HUD_LOGO + "%");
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
                if (s.actionBar().enabled() && ticks % 40 == 0 && !hidden(p, "actionbar")
                        && matches(p, s.actionBar().worlds(), s.actionBar().permission())) {
                    p.sendActionBar(render(s.actionBar().text(), p));
                }
            }
        }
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
            // The title is the server logo. It stays the pack character; the lines below follow the player's pack.
            b.objective.displayName(renderLine(frame, p, true));
        }
        if (!fresh && !redraw) {
            return;
        }
        List<String> lines = preset.lines();
        // One score entry per line; the text is the entry's display name (no numbers on the right).
        for (int i = 0; i < lines.size(); i++) {
            var score = b.objective.getScore("line" + i);
            score.setScore(lines.size() - i);
            score.customName(renderLine(lines.get(i), p, plugin.packLoaded(p)));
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
            if (List.of("sidebar", "bossbar", "actionbar", "all").contains(sub)) {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                boolean hide = args.length >= 2 ? args[1].equalsIgnoreCase("off") : !m.hidden(p, sub);
                m.setHidden(p, sub, hide);
                if (sub.equals("all") && !hide) {
                    for (String part : List.of("sidebar", "bossbar", "actionbar")) {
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
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/hud title <player|all> <title> [| subtitle]"));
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
