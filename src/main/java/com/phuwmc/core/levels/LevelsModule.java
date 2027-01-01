package com.phuwmc.core.levels;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.Pictures;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.economy.EconomyModule;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachment;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Levels 1 to 500: XP from active playtime and rewards, coloured level tags in chat and the
 * tab list, level-up messages and milestone rewards (level-rewards.yml).
 *
 * XP itself is stored by {@link XpLedger}; playtime XP is added by the playtime module in
 * the same transaction that saves the time, and rewards go through {@link Progression}.
 */
public final class LevelsModule extends Module implements Listener {

    public static final String USE = "phuwmc.level", OTHERS = "phuwmc.level.others", TOP = "phuwmc.level.top",
            ADMIN = "phuwmc.level.admin";

    /** A range of levels and how they look. */
    record Tier(int from, int to, String format) {
    }

    public record Settings(long xpPerHour, long afkXpPerHour, LevelCurve curve, boolean backfill,
                           List<Tier> tiers, Map<Integer, String> levelFormats, int animationMs, String chatTag,
                           List<String> levelUpMessage, String maxLevelLine, String title, String subtitle,
                           List<Sounds.Entry> sound, List<Integer> broadcastLevels, String broadcast,
                           String backfillMessage, int barLength, String barFilled, String barEmpty, int pageSize,
                           Map<Integer, Progression.Milestone> milestones, boolean pictures, int titleEvery, String catchUpMessage) {
    }

    private final ConfigFile file;
    private final ConfigFile rewardsFile;
    private volatile Settings settings;
    private final Map<UUID, LevelCurve.Progress> cache = new ConcurrentHashMap<>();
    private final Map<UUID, PermissionAttachment> attachments = new HashMap<>();

    public LevelsModule(PHUWMCCore plugin) {
        super(plugin, "levels");
        this.file = new ConfigFile(plugin, "levels.yml");
        this.rewardsFile = new ConfigFile(plugin, "level-rewards.yml");
    }

    // ---- Settings ---------------------------------------------------------------------

    private ReloadResult load() {
        ConfigFile.Loaded<Map<Integer, Progression.Milestone>> rewards = rewardsFile.load(LevelsModule::milestones);
        Map<Integer, Progression.Milestone> milestones = rewards.value() != null ? rewards.value()
                : settings != null ? settings.milestones() : rewardsFile.loadBundled(LevelsModule::milestones);
        ConfigFile.Loaded<Settings> loaded = file.load(c -> parse(c, milestones));
        if (loaded.value() != null) {
            LevelCurve old = settings == null ? null : settings.curve();
            settings = loaded.value();
            if (old != null && !sameCurve(old, settings.curve())) {
                recalculate();
            }
        } else if (settings == null) {
            settings = file.loadBundled(c -> parse(c, milestones));
        }
        return loaded.result().and(rewards.result());
    }

    /** Every stored level follows the curve of levels.yml: on start (the file may have changed meanwhile) and when it is reloaded. */
    private void recalculate() {
        LevelCurve curve = settings.curve();
        plugin.database().transaction(c -> XpLedger.recalculate(c, curve)).whenComplete((n, e) -> {
            if (e != null) {
                plugin.getLogger().warning("The stored levels could not be worked out again: " + e.getMessage());
                return;
            }
            if (n > 0) {
                plugin.getLogger().info("levels.yml: the XP curve changed, so " + n + " players moved to their new level.");
            }
            plugin.sync(() -> plugin.getServer().getOnlinePlayers().forEach(this::loadPlayer));
        });
    }

    private static boolean sameCurve(LevelCurve a, LevelCurve b) {
        if (a.maxLevel() != b.maxLevel()) {
            return false;
        }
        for (int l = 2; l <= a.maxLevel(); l++) {
            if (a.totalFor(l) != b.totalFor(l)) {
                return false;
            }
        }
        return true;
    }

    private static Settings parse(Cfg c, Map<Integer, Progression.Milestone> milestones) {
        int max = c.integer("max-level", 1, 1000);
        Map<Integer, Long> overrides = new HashMap<>();
        ConfigurationSection ov = c.section("curve.overrides");
        if (ov != null) {
            for (String key : ov.getKeys(false)) {
                Integer level = parseInt(key);
                if (level == null || level < 2 || level > max || !ov.isInt(key) && !ov.isLong(key) || ov.getLong(key) < 1) {
                    c.warn("curve.overrides." + key + ": use a level from 2 to " + max + " and a positive amount of XP. Skipped.");
                } else {
                    overrides.put(level, ov.getLong(key));
                }
            }
        }
        LevelCurve curve = new LevelCurve(max, c.decimal("curve.base", 1, 1_000_000), c.decimal("curve.factor", 0, 1_000_000),
                c.decimal("curve.exponent", 0, 5), c.integer("curve.round-to", 1, 10_000), overrides);

        List<Tier> tiers = new ArrayList<>();
        ConfigurationSection ts = c.section("tiers");
        if (ts == null) {
            ts = c.bundled().getConfigurationSection("tiers");
        }
        for (String key : ts.getKeys(false)) {
            int[] range = range(key);
            if (range == null || !ts.isString(key)) {
                c.warn("tiers." + key + ": use a level (\"50\") or a range (\"1-5\") with a text format. Skipped.");
            } else {
                tiers.add(new Tier(range[0], range[1], ts.getString(key)));
            }
        }
        Map<Integer, String> single = new HashMap<>();
        ConfigurationSection ls = c.section("levels");
        if (ls != null) {
            for (String key : ls.getKeys(false)) {
                Integer level = parseInt(key);
                if (level == null || !ls.isString(key)) {
                    c.warn("levels." + key + ": use a level number with a text format. Skipped.");
                } else {
                    single.put(level, ls.getString(key));
                }
            }
        }
        List<Integer> broadcastLevels = new ArrayList<>();
        for (Object o : c.user().getList("level-up.broadcast-levels", c.bundled().getList("level-up.broadcast-levels", List.of()))) {
            Integer level = o instanceof Number n ? Integer.valueOf(n.intValue()) : parseInt(String.valueOf(o));
            if (level != null) {
                broadcastLevels.add(level);
            }
        }
        return new Settings(c.integer("xp-per-active-hour", 0, 100_000), c.integer("xp-per-afk-hour", 0, 100_000), curve,
                c.bool("backfill-existing-playtime"), List.copyOf(tiers), Map.copyOf(single),
                (int) (c.decimal("animation-seconds", 0.2, 60) * 1000), c.string("chat-tag"),
                c.lines("level-up.message"), c.string("level-up.max-level-line"), c.string("level-up.title"),
                c.string("level-up.subtitle"), Sounds.parse(c, "level-up.sound"), List.copyOf(broadcastLevels),
                c.string("level-up.broadcast"), c.string("backfill-message"), c.integer("bar.length", 1, 100),
                c.string("bar.filled"), c.string("bar.empty"), c.integer("top.page-size", 3, 30), milestones,
                c.bool("pictures"), c.integer("level-up.title-every", 0, 1000), c.string("catch-up-message"));
    }

    /** level-rewards.yml */
    static Map<Integer, Progression.Milestone> milestones(Cfg c) {
        Map<Integer, Progression.Milestone> out = new TreeMap<>();
        ConfigurationSection rs = c.user().getConfigurationSection("rewards");
        if (rs == null) {
            return out;
        }
        for (String key : rs.getKeys(false)) {
            Integer level = parseInt(key);
            ConfigurationSection r = rs.getConfigurationSection(key);
            if (level == null || level < 2 || r == null) {
                c.warn("rewards." + key + ": use a level from 2 up, with coins, xp, permissions, commands or message. Skipped.");
                continue;
            }
            long coins = r.getLong("coins", 0), xp = r.getLong("xp", 0);
            if (coins < 0 || xp < 0) {
                c.warn("rewards." + key + ": coins and xp can't be negative. Skipped.");
                continue;
            }
            out.put(level, new Progression.Milestone(level, coins, xp, List.copyOf(r.getStringList("permissions")),
                    List.copyOf(r.getStringList("commands")), Cfg.linesFrom(r, "message") == null ? List.of()
                    : Cfg.linesFrom(r, "message")));
        }
        return Map.copyOf(out);
    }

    private static Integer parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int[] range(String key) {
        String k = key.trim();
        int dash = k.indexOf('-');
        Integer a = parseInt(dash < 0 ? k : k.substring(0, dash));
        Integer b = parseInt(dash < 0 ? k : k.substring(dash + 1));
        return a == null || b == null || a > b ? null : new int[]{a, b};
    }

    // ---- Lifecycle --------------------------------------------------------------------

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Levels need the database, which isn't available (" + plugin.databaseProblem() + "). The levels module is OFF.");
            return ReloadResult.FAILED;
        }
        ReloadResult result = load();
        listen(this);
        recalculate();
        plugin.placeholders().register("level", p -> p == null ? "" : String.valueOf(levelOf(p.getUniqueId())));
        plugin.placeholders().register("level_tag", p -> p == null ? "" : tagFor(levelOf(p.getUniqueId())));
        plugin.placeholders().register("level_small", p -> p == null ? "" : tagFor(levelOf(p.getUniqueId()), true));
        plugin.placeholders().register("level_gap", p -> p == null ? " " : gap(p.getUniqueId()));
        plugin.placeholders().register("xp", p -> p == null ? "" : String.valueOf(progressOf(p.getUniqueId()).xp()));
        plugin.placeholders().register("xp_next", p -> p == null ? "" : String.valueOf(progressOf(p.getUniqueId()).remaining()));
        plugin.placeholders().register("xp_progress", p -> p == null ? ""
                : String.valueOf((int) Math.floor(progressOf(p.getUniqueId()).fraction() * 100)));
        plugin.placeholders().register("level_bar", p -> p == null ? "" : bar(progressOf(p.getUniqueId())));
        return result;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult r = load();
        plugin.getServer().getOnlinePlayers().forEach(this::applyPermissions);
        return r;
    }

    @Override
    protected void onDisable() {
        // Save everyone's playtime XP while levels are still on (the playtime module stops after this one).
        plugin.flushAllPlaytime();
        for (String key : List.of("level", "level_tag", "level_small", "level_gap", "xp", "xp_next", "xp_progress", "level_bar")) {
            plugin.placeholders().unregister(key);
        }
        attachments.values().forEach(a -> {
            try {
                a.remove();
            } catch (IllegalArgumentException ignored) {
                // already gone
            }
        });
        attachments.clear();
        cache.clear();
    }

    public Settings settings() {
        return settings;
    }

    /** Settings for a reward transaction. Called on the main thread. */
    public Progression.Context context() {
        Settings s = settings;
        EconomyModule economy = plugin.economy();
        return new Progression.Context(economy != null, economy != null ? economy.settings().maxBalance() : Long.MAX_VALUE,
                true, s.curve(), s.xpPerHour(), s.afkXpPerHour(), s.backfill(), s.milestones(), plugin.earnBoost());
    }

    // ---- Players ----------------------------------------------------------------------

    public int levelOf(UUID id) {
        LevelCurve.Progress p = cache.get(id);
        return p == null ? 1 : p.level();
    }

    public LevelCurve.Progress progressOf(UUID id) {
        LevelCurve.Progress p = cache.get(id);
        return p != null ? p : settings.curve().progress(0);
    }

    private void loadPlayer(Player player) {
        UUID id = player.getUniqueId();
        Progression.Context ctx = context();
        plugin.database().transaction(c -> {
            XpLedger.Change filled = ctx.backfill() ? XpLedger.backfill(c, id, ctx.xpPerHour(), ctx.curve()) : null;
            Progression.Outcome outcome = filled == null ? Progression.Outcome.none() : Progression.milestones(c, id, filled, ctx);
            Progression.Outcome missed = Progression.missed(c, id, ctx);
            return new Object[]{XpLedger.get(c, id).xp(), outcome, missed};
        }).whenComplete((r, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("Could not load " + player.getName() + "'s level: " + e.getMessage());
                return;
            }
            cache.put(id, settings.curve().progress((Long) r[0]));
            applyPermissions(player);
            refreshDisplays(player);
            Progression.Outcome outcome = (Progression.Outcome) r[1];
            if (outcome.change() != null && outcome.change().gained() > 0) {
                plugin.getLogger().info("[Levels] " + player.getName() + " got " + outcome.change().gained()
                        + " XP for their earlier playtime (level " + outcome.change().levelAfter() + ").");
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline() && !settings.backfillMessage().isEmpty()) {
                        player.sendMessage(Text.parse(settings.backfillMessage(), plugin.packLoaded(player), tags(outcome.change().levelAfter(),
                                Placeholder.unparsed("xp", String.valueOf(outcome.change().gained())))));
                    }
                }, 60);
                deliverMilestones(id, outcome, true);
            }
            Progression.Outcome missed = (Progression.Outcome) r[2];
            if (!missed.milestones().isEmpty()) {
                // One line for all of them, not one for each.
                deliverMilestones(id, missed, false);
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline() && !settings.catchUpMessage().isEmpty()) {
                        boolean pack = plugin.packLoaded(player);
                        player.sendMessage(Text.parse(settings.catchUpMessage(), pack, tags(levelOf(id),
                                Placeholder.unparsed("count", String.valueOf(missed.milestones().size())),
                                EconomyModule.amountTag("coins_amount", missed.milestoneCoins(), pack))));
                    }
                }, 80);
            }
        }));
    }

    /**
     * Call on the main thread after a transaction gave XP: updates the cache and sends the
     * level-up messages, milestone rewards, permissions and display updates.
     */
    public void deliver(UUID id, Progression.Outcome outcome) {
        if (outcome == null || outcome.change() == null || !isEnabled()) {
            return;
        }
        Player player = plugin.getServer().getPlayer(id);
        if (player != null) {
            cache.put(id, settings.curve().progress(outcome.change().xpAfter()));
        }
        if (outcome.levelledUp()) {
            int level = outcome.change().levelAfter();
            if (player != null) {
                announce(player, level, big(outcome.change().levelBefore(), level, settings.titleEvery(), settings.curve().maxLevel()));
                applyPermissions(player);
                refreshDisplays(player);
            }
            String name = player != null ? player.getName() : id.toString();
            plugin.getLogger().info("[Levels] " + name + " reached level " + level + ".");
            for (int l = outcome.change().levelBefore() + 1; l <= level; l++) {
                if (settings.broadcastLevels().contains(l) && player != null && !settings.broadcast().isEmpty()
                        && !plugin.isVanished(player)) {
                    String broadcast = settings.broadcast();
                    TagResolver broadcastTags = tags(l, Placeholder.unparsed("player", name));
                    for (Player online : plugin.getServer().getOnlinePlayers()) {
                        online.sendMessage(Text.parse(broadcast, plugin.packLoaded(online), broadcastTags));
                    }
                    plugin.getServer().getConsoleSender().sendMessage(Text.parse(broadcast, false, broadcastTags));
                }
            }
        }
        deliverMilestones(id, outcome, true);
    }

    /** Whether going from one level to another gets the title: it passes a multiple of every, or reaches the highest level. 0: never. */
    static boolean big(int before, int after, int every, int max) {
        return every > 0 && after > before && (after / every > before / every || after >= max);
    }

    /** tell: each reward's own message. */
    private void deliverMilestones(UUID id, Progression.Outcome outcome, boolean tell) {
        if (outcome.milestones().isEmpty()) {
            return;
        }
        Player player = plugin.getServer().getPlayer(id);
        String name = player != null ? player.getName() : plugin.resolveName(id);
        EconomyModule economy = plugin.economy();
        if (economy != null && outcome.balance() >= 0) {
            economy.cached(id, outcome.balance());
        }
        for (Progression.Milestone m : outcome.milestones()) {
            plugin.getLogger().info("[Levels] Gave " + name + " the level " + m.level() + " reward"
                    + (m.coins() > 0 ? " (" + m.coins() + " coins)" : "") + ".");
            for (String command : m.commands()) {
                String cmd = command.replace("<player>", name).replace("<uuid>", id.toString());
                cmd = cmd.startsWith("/") ? cmd.substring(1) : cmd;
                try {
                    plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), cmd);
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("level-rewards.yml: level " + m.level() + " command failed: " + cmd + " (" + e + ")");
                }
            }
            if (player != null && tell) {
                for (String line : m.message()) {
                    boolean pack = plugin.packLoaded(player);
                    player.sendMessage(Text.parse(line, pack, tags(m.level(),
                            Placeholder.unparsed("coins", economy != null ? economy.number(m.coins()) : String.valueOf(m.coins())),
                            com.phuwmc.core.economy.EconomyModule.amountTag("coins_amount", m.coins(), pack),
                            Placeholder.unparsed("xp", String.valueOf(m.xp())))));
                }
            }
        }
        if (player != null) {
            applyPermissions(player);
        }
    }

    private void announce(Player player, int level, boolean big) {
        Settings s = settings;
        LevelCurve.Progress p = progressOf(player.getUniqueId());
        boolean max = level >= s.curve().maxLevel();
        TagResolver tags = tags(level,
                Placeholder.unparsed("next", max ? "" : String.valueOf(level + 1)),
                Placeholder.unparsed("xp_next", max ? "" : String.valueOf(p.remaining())),
                Placeholder.unparsed("hours_next", max || s.xpPerHour() <= 0 ? ""
                        : Durations.format(p.remaining() * Durations.HOUR / s.xpPerHour())));
        for (String line : s.levelUpMessage()) {
            if (max && (line.contains("<next>") || line.contains("<xp_next>") || line.contains("<hours_next>"))) {
                if (!s.maxLevelLine().isEmpty()) {
                    player.sendMessage(Text.parse(s.maxLevelLine(), plugin.packLoaded(player), tags));
                }
                continue;
            }
            player.sendMessage(Text.parse(line, plugin.packLoaded(player), tags));
        }
        if (big && (!s.title().isEmpty() || !s.subtitle().isEmpty())) {
            boolean pack = plugin.packLoaded(player);
            player.showTitle(Title.title(Text.parse(s.title(), pack, tags), Text.parse(s.subtitle(), pack, tags),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(2500), Duration.ofMillis(700))));
        }
        Sounds.play(player, s.sound());
    }

    /** <level> and <tag> for messages. */
    private TagResolver tags(int level, TagResolver... more) {
        return TagResolver.resolver(TagResolver.resolver(more),
                Placeholder.unparsed("level", String.valueOf(level)),
                Placeholder.component("tag", Text.parse(tagFor(level))));
    }

    /** The level as MiniMessage: its picture, and the coloured text of levels.yml for who has no resource pack. */
    public String tagFor(int level) {
        return tagFor(level, false);
    }

    /** small: the picture for the scoreboard, as high as its letters. */
    private String tagFor(int level, boolean small) {
        Settings s = settings;
        // A picture's words don't move, so they are always the same words.
        return s.pictures() ? Pictures.level(level, words(level, s, 0), small)
                : words(level, s, (System.currentTimeMillis() % Math.max(200, s.animationMs())) / (double) Math.max(200, s.animationMs()) * 2 - 1);
    }

    /** The coloured level as text, e.g. "<#5BE37D>[7]</#5BE37D>". phase (-1 to 1): where an animated one is now. */
    private static String words(int level, Settings s, double phase) {
        String format = s.levelFormats().get(level);
        if (format == null) {
            for (Tier t : s.tiers()) {
                if (level >= t.from() && level <= t.to()) {
                    format = t.format();
                    break;
                }
            }
        }
        if (format == null) {
            format = "<gray>[<level>]";
        }
        String out = format.replace("<level>", String.valueOf(level));
        if (out.contains("{phase}")) {
            out = out.replace("{phase}", String.format(Locale.ROOT, "%.2f", phase));
        }
        return out;
    }

    /** Between a player's level and their rank. Any thread. */
    private String gap(UUID id) {
        var rank = plugin.rankOf(id);
        var part = rank == null ? null : rank.part(false);
        return Pictures.gap(settings.pictures() && part != null && part.picture() != null);
    }

    /** The chat tag for a player (chat.yml's <level>), or empty. Safe from the async chat thread. */
    public Component chatTag(UUID id) {
        Settings s = settings;
        if (s.chatTag().isEmpty()) {
            return Component.empty();
        }
        return Text.parse(s.chatTag(), Placeholder.component("tag", Text.parse(tagFor(levelOf(id)))), Placeholder.component("gap", Text.parse(gap(id))));
    }

    public String bar(LevelCurve.Progress p) {
        Settings s = settings;
        int filled = (int) Math.round(p.fraction() * s.barLength());
        return s.barFilled().repeat(filled) + s.barEmpty().repeat(s.barLength() - filled);
    }

    // ---- Permissions from milestones --------------------------------------------------

    private void applyPermissions(Player player) {
        PermissionAttachment old = attachments.remove(player.getUniqueId());
        if (old != null) {
            try {
                player.removeAttachment(old);
            } catch (IllegalArgumentException ignored) {
                // already removed
            }
        }
        if (!isEnabled() && settings == null) {
            return;
        }
        int level = levelOf(player.getUniqueId());
        Map<String, Boolean> perms = new LinkedHashMap<>();
        for (Progression.Milestone m : settings.milestones().values()) {
            if (m.level() <= level) {
                for (String node : m.permissions()) {
                    if (node.startsWith("-")) {
                        perms.put(node.substring(1), false);
                    } else {
                        perms.put(node, true);
                    }
                }
            }
        }
        if (perms.isEmpty()) {
            return;
        }
        PermissionAttachment a = player.addAttachment(plugin);
        perms.forEach(a::setPermission);
        attachments.put(player.getUniqueId(), a);
        player.updateCommands();
    }

    private void refreshDisplays(Player player) {
        if (plugin.tab() != null && plugin.tab().isEnabled()) {
            plugin.tab().refresh(player);
        }
        plugin.refreshNametag(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        loadPlayer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        cache.remove(id);
        PermissionAttachment a = attachments.remove(id);
        if (a != null) {
            try {
                event.getPlayer().removeAttachment(a);
            } catch (IllegalArgumentException ignored) {
                // already removed
            }
        }
    }
}
