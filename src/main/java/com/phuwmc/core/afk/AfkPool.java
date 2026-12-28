package com.phuwmc.core.afk;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.economy.EconomyModule;
import com.phuwmc.core.integrations.WorldGuardBridge;
import com.phuwmc.core.levels.Progression;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The AFK Pool, part of the AFK module (afk.yml "pool:"). Players who stay genuinely idle inside
 * the pool area earn coins and XP every interval, through the same reward path as every other
 * PHUWMC reward (Progression: coins ledger, levels, milestones), on the database thread.
 *
 * Being inside and being idle are tracked separately ({@link PoolTracker}); the AFK module's
 * listeners report real input here, so there is no second set of movement listeners.
 */
public final class AfkPool {

    public static final String USE = "phuwmc.afkpool";
    public static final String ADMIN = "phuwmc.afkpool.admin";
    /** reward_flags prefix for daily slots: afk-pool:2026-12-08:1, :2, ... */
    static final String SLOT = "afk-pool:";

    public enum Mode { STACK, REPLACE }

    /**
     * What counts as the pool area (afk.yml pool.source). AUTO is how the pool worked before the
     * flag existed: the named WorldGuard region if pool.region is set and WorldGuard runs, otherwise
     * the /setafkpool box (or radius). Regions with the WorldGuard flag phuwmc-afk-pool: allow are
     * added to that in AUTO, and are the only area in FLAG.
     */
    public enum Source { AUTO, BOX, REGION, FLAG }

    /** Which kinds of area a source uses. */
    public record Areas(boolean box, boolean region, boolean flag) {
    }

    /** Pure: which kinds of area count for a source. */
    static Areas areasFor(Source source, boolean regionNamed) {
        return switch (source) {
            case BOX -> new Areas(true, false, false);
            case REGION -> new Areas(false, true, false);
            case FLAG -> new Areas(false, false, true);
            case AUTO -> regionNamed ? new Areas(false, true, true) : new Areas(true, false, true);
        };
    }

    public record Settings(boolean enabled, Source source, String region, int radius, long afkAfterMs, double lookDegrees,
                           long reentryMs, int checkTicks, boolean markAfk, boolean enterMessage,
                           long intervalMs, long coins, long xp, int maxPerSession, int maxPerDay, Mode mode,
                           boolean notifyRewards, int tpSeconds, double tpMaxMove, long autoSendMs) {
        static Settings from(Cfg c) {
            String m = c.string("pool.reward-mode").trim().toLowerCase(Locale.ROOT);
            Mode mode = switch (m) {
                case "stack" -> Mode.STACK;
                case "replace" -> Mode.REPLACE;
                default -> {
                    c.warn("pool.reward-mode should be stack or replace. Using replace (the default).");
                    yield Mode.REPLACE;
                }
            };
            String src = c.string("pool.source").trim().toLowerCase(Locale.ROOT);
            Source source = switch (src) {
                case "auto", "" -> Source.AUTO;
                case "box" -> Source.BOX;
                case "region" -> Source.REGION;
                case "flag" -> Source.FLAG;
                default -> {
                    c.warn("pool.source should be auto, box, region or flag. Using auto.");
                    yield Source.AUTO;
                }
            };
            return new Settings(c.bool("pool.enabled"), source, c.string("pool.region").trim(), c.integer("pool.radius", 1, 64),
                    c.integer("pool.afk-after-seconds", 5, 3600) * 1000L, c.decimal("pool.look-threshold-degrees", 0.5, 180),
                    c.integer("pool.reentry-cooldown-seconds", 0, 3600) * 1000L, c.integer("pool.check-interval-ticks", 5, 200),
                    c.bool("pool.mark-afk"), c.bool("pool.enter-message"),
                    c.integer("pool.reward.interval-seconds", 10, 86_400) * 1000L, c.integer("pool.reward.coins", 0, 1_000_000),
                    c.integer("pool.reward.xp", 0, 1_000_000), c.integer("pool.reward.max-per-session", 0, 100_000),
                    c.integer("pool.reward.max-per-day", 0, 100_000), mode, c.bool("pool.reward.notify"),
                    c.integer("pool.teleport.countdown-seconds", 0, 60), c.decimal("pool.teleport.max-move", 0.1, 16),
                    c.integer("pool.auto-send-after-seconds", 0, 86_400) * 1000L);
        }

        PoolTracker.Rules rules() {
            return new PoolTracker.Rules(afkAfterMs, intervalMs, reentryMs, maxPerSession);
        }
    }

    private final PHUWMCCore plugin;
    private final AfkModule afk;
    private final Path dataFile;
    private volatile Settings settings;
    private volatile PoolArea area = PoolArea.none();
    private final Map<UUID, PoolTracker> trackers = new HashMap<>();
    /** When players left the pool, kept across a relog so logging out and in doesn't skip the cooldown. */
    private final Map<UUID, Long> leftAt = new HashMap<>();
    /** Where each player was last looking while still (for the look threshold). */
    private final Map<UUID, float[]> look = new HashMap<>();
    private LocalDate day = LocalDate.now(ZoneId.systemDefault());
    private boolean regionWarned;

    AfkPool(PHUWMCCore plugin, AfkModule afk) {
        this.plugin = plugin;
        this.afk = afk;
        this.dataFile = plugin.getDataFolder().toPath().resolve("data").resolve("afk-pool.yml");
    }

    void load(Settings s) {
        settings = s;
        regionWarned = false;
        if (Files.exists(dataFile)) {
            try {
                YamlConfiguration y = new YamlConfiguration();
                y.load(dataFile.toFile());
                area = PoolArea.read(y);
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Could not read data/afk-pool.yml. The AFK Pool has no location until it is fixed"
                        + " (the file has NOT been changed).", e);
                area = PoolArea.none();
            }
        }
        Areas use = areasFor(s.source(), !s.region().isEmpty());
        if (s.enabled() && use.region() && !s.region().isEmpty() && !WorldGuardBridge.active()) {
            plugin.getLogger().warning("afk.yml pool.region is '" + s.region() + "' but WorldGuard isn't running;"
                    + (s.source() == Source.REGION ? " with pool.source: region the AFK Pool has no area."
                    : " the AFK Pool uses its /setafkpool area instead."));
        }
        if (s.enabled() && s.source() == Source.REGION && s.region().isEmpty()) {
            plugin.getLogger().warning("afk.yml pool.source is region but pool.region is empty, so the AFK Pool has no area."
                    + " Name a WorldGuard region in pool.region, or use pool.source: auto.");
        }
        if (s.enabled() && s.source() == Source.FLAG && !WorldGuardBridge.poolFlagAvailable()) {
            plugin.getLogger().warning("afk.yml pool.source is flag but the WorldGuard flag phuwmc-afk-pool isn't available"
                    + " (WorldGuard missing or the flag couldn't be registered), so the AFK Pool has no area.");
        }
        // Daily slots older than a week are only history.
        if (plugin.database().isOpen()) {
            long cutoff = System.currentTimeMillis() - 7 * Durations.DAY;
            plugin.database().transaction(c -> prune(c, cutoff));
        }
    }

    void clear() {
        saveScores(null);
        unsaved.clear();
        lastTick = 0;
        trackers.clear();
        look.clear();
    }

    /** Switched on in afk.yml. */
    boolean isOn() {
        return settings != null && settings.enabled();
    }

    Settings settings() {
        return settings;
    }

    PoolArea area() {
        return area;
    }

    private void save() {
        plugin.writer().write(dataFile, area.toYaml());
    }

    /** Whether rewards can work at all (on, and a place to be). */
    boolean active() {
        Settings s = settings;
        return s != null && s.enabled() && (area.hasPoint() || usesRegion() || usesFlag());
    }

    /** The kinds of area the configured source uses. */
    private Areas areas() {
        Settings s = settings;
        if (s == null) {
            return new Areas(true, false, false);
        }
        return areasFor(s.source(), !s.region().isEmpty() && WorldGuardBridge.active());
    }

    /** Whether the named WorldGuard region (pool.region) is one of the pool areas and can be read. */
    private boolean usesRegion() {
        Settings s = settings;
        return s != null && areas().region() && !s.region().isEmpty() && WorldGuardBridge.active();
    }

    /** Whether regions flagged phuwmc-afk-pool: allow are pool areas and the flag is registered. */
    private boolean usesFlag() {
        return areas().flag() && WorldGuardBridge.poolFlagAvailable();
    }

    /**
     * Whether a location is in the pool: any of the areas the source uses (pool.source):
     * the /setafkpool box (or radius), the named WorldGuard region (pool.region), and any
     * WorldGuard region with phuwmc-afk-pool: allow.
     */
    public boolean contains(Location loc) {
        if (loc == null || loc.getWorld() == null) {
            return false;
        }
        Settings s = settings;
        PoolArea a = area;
        Areas use = areas();
        if (use.region() && usesRegion()) {
            // The named region only counts in the /setafkpool world, when a point is set (as before).
            if (!(a.hasPoint() && !a.world().equalsIgnoreCase(loc.getWorld().getName()))
                    && WorldGuardBridge.inRegion(loc, s.region())) {
                return true;
            }
        }
        if (use.flag() && WorldGuardBridge.inPoolFlagRegion(loc)) {
            return true;
        }
        return use.box() && a.contains(loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), s.radius());
    }

    // ---- Input from the AFK module's listeners -----------------------------------------

    /** Real input from a player (keys, clicks, chat, commands, walking on land...). */
    void input(Player p) {
        PoolTracker t = trackers.get(p.getUniqueId());
        if (t == null) {
            return;
        }
        long now = System.currentTimeMillis();
        look.put(p.getUniqueId(), new float[]{p.getLocation().getYaw(), p.getLocation().getPitch()});
        if (t.input(now)) {
            plugin.messages().send(p, "afk-pool.paused");
        }
    }

    /** A look change: real input only past the threshold, counted from where they were last looking while still. */
    void looked(Player p, Location to) {
        if (!trackers.containsKey(p.getUniqueId())) {
            return;
        }
        float[] from = look.get(p.getUniqueId());
        if (from == null) {
            look.put(p.getUniqueId(), new float[]{to.getYaw(), to.getPitch()});
            return;
        }
        if (PoolTracker.lookCounts(from[0], from[1], to.getYaw(), to.getPitch(), settings.lookDegrees())) {
            input(p);
        }
    }

    void join(Player p) {
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        trackers.put(id, new PoolTracker(now, leftAt.getOrDefault(id, Long.MIN_VALUE)));
        look.put(id, new float[]{p.getLocation().getYaw(), p.getLocation().getPitch()});
    }

    void quit(Player p) {
        UUID id = p.getUniqueId();
        PoolTracker t = trackers.remove(id);
        look.remove(id);
        saveScores(id);
        scores.remove(id);
        if (t != null) {
            t.leave(System.currentTimeMillis());
            if (t.leftAt() != Long.MIN_VALUE) {
                leftAt.put(id, t.leftAt());
            }
        }
    }

    /**
     * For playtime: in replace mode, AFK time while the player is in the pool doesn't also count
     * towards the hourly AFK reward or AFK XP. This is about being in the pool area, not about
     * earning: it also applies during the idle wait, the re-entry cooldown and after a cap, and
     * stops as soon as the player leaves the pool.
     */
    public boolean replacesPlaytime(UUID id) {
        Settings s = settings;
        if (s == null || !s.enabled() || s.mode() != Mode.REPLACE) {
            return false;
        }
        Player p = plugin.getServer().getPlayer(id);
        return p != null && contains(p.getLocation());
    }

    /**
     * Pure: which playtime bucket a slice of time goes to.
     *
     * @param replaceInPool whether pool.reward-mode is replace and the player is inside the pool area
     * @param afk           whether the player is AFK
     */
    public static Bucket bucket(boolean replaceInPool, boolean afk) {
        if (!afk) {
            return Bucket.ACTIVE;
        }
        return replaceInPool ? Bucket.POOL : Bucket.AFK;
    }

    /** Where a slice of playtime is counted (see {@link #bucket}). */
    public enum Bucket { ACTIVE, AFK, POOL }

    /** Whether the pool is switched on and the player is standing in it. */
    public boolean isInside(Player p) {
        Settings s = settings;
        return s != null && s.enabled() && contains(p.getLocation());
    }

    public boolean inPool(UUID id) {
        PoolTracker t = trackers.get(id);
        return t != null && t.inside();
    }

    // ---- The check -----------------------------------------------------------------------

    void tick() {
        Settings s = settings;
        if (!active()) {
            return;
        }
        long now = System.currentTimeMillis();
        LocalDate today = LocalDate.now(ZoneId.systemDefault());
        boolean newDay = !today.equals(day);
        day = today;
        PoolTracker.Rules rules = s.rules();
        // Time since the last check, for the AFK score. Never more than three checks' worth.
        long elapsed = lastTick == 0 ? 0 : Math.max(0, Math.min(now - lastTick, s.checkTicks() * 150L));
        lastTick = now;
        if (now - lastSave >= 60_000) {
            lastSave = now;
            saveScores(null);
        }
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            PoolTracker t = trackers.get(p.getUniqueId());
            if (t == null) {
                join(p);
                t = trackers.get(p.getUniqueId());
            }
            if (newDay) {
                t.newDay();
            }
            boolean inside = contains(p.getLocation());
            boolean blockedNow = blocked(p);
            PoolTracker.Step step = t.update(now, inside, blockedNow, rules);
            if (t.inside() && !blockedNow) {
                count(p.getUniqueId(), elapsed);
            }
            switch (step) {
                case ENTERED -> {
                    leftAt.remove(p.getUniqueId());
                    if (s.enterMessage()) {
                        plugin.messages().send(p, "afk-pool.entered", times(s));
                    }
                }
                case COOLDOWN -> plugin.messages().send(p, "afk-pool.cooldown",
                        Placeholder.unparsed("seconds", String.valueOf(Math.max(1, (s.reentryMs() - (now - t.leftAt()) + 999) / 1000))));
                case LEFT -> {
                    leftAt.put(p.getUniqueId(), now);
                    plugin.messages().send(p, "afk-pool.left");
                    if (s.markAfk() && afk.isAfk(p.getUniqueId()) && afk.markedByPool(p.getUniqueId())) {
                        afk.setAfk(p, false, false);
                    }
                }
                case IDLE -> {
                    plugin.messages().send(p, "afk-pool.idle", times(s));
                    if (s.markAfk() && !afk.isAfk(p.getUniqueId())) {
                        afk.markAfkForPool(p);
                    }
                }
                case BLOCKED -> plugin.messages().send(p, inMinigame(p) ? "afk-pool.in-game" : p.isInsideVehicle() ? "afk-pool.vehicle" : "afk-pool.paused");
                case SESSION_CAP -> plugin.messages().send(p, "afk-pool.session-cap",
                        Placeholder.unparsed("max", String.valueOf(s.maxPerSession())));
                case REWARD -> pay(p, t, s);
                default -> {
                }
            }
        }
    }

    private TagResolver times(Settings s) {
        return TagResolver.resolver(Placeholder.unparsed("afk_after", Durations.format(s.afkAfterMs())),
                Placeholder.unparsed("interval", Durations.format(s.intervalMs())),
                Placeholder.unparsed("coins", String.valueOf(s.coins())),
                EconomyModule.amountTag("coins_amount", s.coins()),
                Placeholder.unparsed("xp", String.valueOf(s.xp())));
    }

    /**
     * Reasons rewards pause even inside the pool: dead, riding, no permission, creative,
     * spectator, or frozen. Survival and adventure, alive and on foot, are not blocked.
     */
    static boolean rewardsBlocked(boolean dead, boolean inVehicle, boolean canUse, GameMode mode, boolean frozen) {
        if (dead || inVehicle || !canUse) {
            return true;
        }
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return true;
        }
        return frozen;
    }

    /** Reasons rewards pause even inside the pool. */
    /** In a minigame's waiting lobby, a game or a Nano Games session: the pool isn't for them until they /leave. */
    private boolean inMinigame(Player p) {
        var games = plugin.minigames();
        return games != null && games.isEnabled() && games.musicPlace(p) != null;
    }

    private boolean blocked(Player p) {
        var mod = plugin.moderation();
        boolean frozen = mod != null && mod.isEnabled() && mod.isFrozen(p);
        return inMinigame(p) || rewardsBlocked(p.isDead(), p.isInsideVehicle(), p.hasPermission(USE), p.getGameMode(), frozen);
    }

    // ---- The AFK score: time spent in the pool -------------------------------------------

    /** AFK scores (seconds in the pool) of players seen since the start, so %afk_score% needs no database read each time. */
    private final Map<UUID, Long> scores = new java.util.concurrent.ConcurrentHashMap<>();
    /** Time in the pool not yet saved, in milliseconds. Saved as whole seconds once a minute and when the player leaves. */
    private final Map<UUID, Long> unsaved = new HashMap<>();
    private long lastTick, lastSave;

    /**
     * Counts this check's time for a player who is in the pool. The time between two checks is
     * counted once, by the clock, and never more than a few checks' worth, so a lag spike, a
     * paused server or a second check in the same moment can't add time that wasn't spent.
     */
    private void count(UUID id, long elapsedMs) {
        if (elapsedMs > 0) {
            unsaved.merge(id, elapsedMs, Long::sum);
        }
    }

    /** Writes the whole seconds counted so far to the database, for one player or (null) for everyone. */
    void saveScores(UUID only) {
        if (!plugin.database().isOpen()) {
            return;
        }
        Map<UUID, Long> seconds = new HashMap<>();
        for (var it = unsaved.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (only != null && !only.equals(e.getKey())) {
                continue;
            }
            long whole = e.getValue() / 1000;
            if (whole > 0) {
                seconds.put(e.getKey(), whole);
            }
            long rest = e.getValue() % 1000;
            if (only != null || rest == 0) {
                it.remove();
            } else {
                e.setValue(rest);
            }
        }
        if (seconds.isEmpty()) {
            return;
        }
        // Shown at once; the database follows.
        seconds.forEach((id, add) -> scores.computeIfPresent(id, (k, v) -> v + add));
        plugin.database().transaction(c -> {
            for (var e : seconds.entrySet()) {
                scores.put(e.getKey(), AfkScores.add(c, e.getKey(), e.getValue()));
            }
            return null;
        }).exceptionally(e -> {
            plugin.getLogger().warning("[AFK Pool] Could not save AFK scores: " + e.getMessage());
            return null;
        });
    }

    private final java.util.Set<UUID> scoresLoading = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** A player's AFK score: seconds spent in the pool, including what is not saved yet. The first time it is asked for it is read in the background and shows as 0 until then. */
    public long score(UUID id) {
        Long known = scores.get(id);
        if (known != null) {
            return known + unsaved.getOrDefault(id, 0L) / 1000;
        }
        if (plugin.database().isOpen() && scoresLoading.add(id)) {
            plugin.database().query(c -> AfkScores.of(c, id)).whenComplete((v, e) -> {
                if (e == null && v != null) {
                    scores.putIfAbsent(id, v);
                }
                scoresLoading.remove(id);
            });
        }
        return 0;
    }

    private void pay(Player p, PoolTracker t, Settings s) {
        UUID id = p.getUniqueId();
        String name = p.getName();
        if (s.coins() <= 0 && s.xp() <= 0) {
            t.rewarded(true);
            return;
        }
        Progression.Context ctx = plugin.rewardContext();
        String today = day.toString();
        int maxDay = s.maxPerDay();
        plugin.database().transaction(c -> {
            if (!claimDaily(c, id, today, maxDay)) {
                return null;
            }
            return Progression.earn(c, id, s.coins(), s.xp(), "afk-pool", "AFK Pool", ctx);
        }).whenComplete((paid, e) -> plugin.sync(() -> {
            PoolTracker now = trackers.get(id);
            if (e != null) {
                plugin.getLogger().warning("[AFK Pool] Could not pay " + name + ": " + e.getMessage());
                if (now == t) {
                    t.rewarded(true); // let the next interval try again; nothing was saved
                }
                return;
            }
            if (paid == null) {
                t.rewarded(false);
                if (p.isOnline()) {
                    plugin.messages().send(p, "afk-pool.day-cap", Placeholder.unparsed("max", String.valueOf(maxDay)));
                }
                return;
            }
            t.rewarded(true);
            plugin.getLogger().info("[AFK Pool] Gave " + name + " " + paid.coins() + " coins and " + paid.xp() + " XP.");
            EconomyModule eco = plugin.economy();
            if (eco != null && paid.balance() >= 0) {
                eco.cached(id, paid.balance());
            }
            plugin.deliverLevels(id, paid.levels());
            if (s.notifyRewards() && p.isOnline()) {
                plugin.messages().send(p, "afk-pool.reward", TagResolver.resolver(
                        Placeholder.unparsed("coins", eco != null ? eco.number(paid.coins()) : String.valueOf(paid.coins())),
                        EconomyModule.amountTag("coins_amount", paid.coins()),
                        Placeholder.unparsed("xp", String.valueOf(paid.xp())),
                        Placeholder.unparsed("count", String.valueOf(t.sessionRewards())),
                        Placeholder.unparsed("max", s.maxPerSession() > 0 ? String.valueOf(s.maxPerSession()) : "∞")));
            }
        }));
    }

    /**
     * Takes the next daily reward slot for this player, in the payout's own transaction.
     * @return false when the daily cap is reached (nothing may be paid). maxPerDay 0 = no limit.
     */
    static boolean claimDaily(Connection c, UUID id, String day, int maxPerDay) throws SQLException {
        if (maxPerDay <= 0) {
            return true;
        }
        int used;
        try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM reward_flags WHERE uuid=? AND reward LIKE ?")) {
            s.setString(1, id.toString());
            s.setString(2, SLOT + day + ":%");
            try (ResultSet rs = s.executeQuery()) {
                used = rs.next() ? rs.getInt(1) : 0;
            }
        }
        for (int n = used + 1; n <= maxPerDay; n++) {
            if (RewardFlags.claim(c, id, SLOT + day + ":" + n)) {
                return true;
            }
        }
        return false;
    }

    static int prune(Connection c, long before) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("DELETE FROM reward_flags WHERE reward LIKE ? AND time < ?")) {
            s.setString(1, SLOT + "%");
            s.setLong(2, before);
            return s.executeUpdate();
        }
    }

    // ---- Commands --------------------------------------------------------------------------

    void teleport(Player p) {
        Settings s = settings;
        PoolArea a = area;
        if (!s.enabled()) {
            plugin.messages().send(p, "afk-pool.disabled");
            return;
        }
        World w = a.hasPoint() ? plugin.getServer().getWorld(a.world()) : null;
        if (w == null) {
            plugin.messages().send(p, a.hasPoint() ? "afk-pool.world-missing" : "afk-pool.not-set",
                    Placeholder.unparsed("world", a.world()));
            return;
        }
        var mod = plugin.moderation();
        if (mod != null && mod.isEnabled() && mod.isFrozen(p)) {
            plugin.messages().send(p, "afk-pool.frozen");
            return;
        }
        // Not from a waiting lobby or a game, admins included: /leave first.
        if (inMinigame(p)) {
            plugin.messages().send(p, "afk-pool.in-game");
            return;
        }
        if (s.tpSeconds() > 0) {
            plugin.messages().send(p, "afk-pool.teleport-started", Placeholder.unparsed("seconds", String.valueOf(s.tpSeconds())));
        }
        plugin.teleports().countdown(p, s.tpSeconds(), s.tpMaxMove(),
                sec -> plugin.messages().send(p, "afk-pool.teleport-countdown", Placeholder.unparsed("seconds", String.valueOf(sec))),
                () -> plugin.getServer().getWorld(a.world()) != null,
                () -> plugin.messages().send(p, "afk-pool.world-missing", Placeholder.unparsed("world", a.world())),
                () -> plugin.messages().send(p, "afk-pool.teleport-moved"),
                () -> {
                    World world = plugin.getServer().getWorld(a.world());
                    if (world == null) {
                        plugin.messages().send(p, "afk-pool.world-missing", Placeholder.unparsed("world", a.world()));
                        return;
                    }
                    Location to = new Location(world, a.x(), a.y(), a.z(), a.yaw(), a.pitch());
                    p.teleportAsync(to, PlayerTeleportEvent.TeleportCause.COMMAND).thenAccept(ok -> plugin.sync(() -> {
                        // WorldGuard (entry deny) or Extra Flags Plus (entry-permission, player-count-limit...) can refuse it.
                        plugin.messages().send(p, Boolean.TRUE.equals(ok) ? "afk-pool.teleported" : "afk-pool.teleport-blocked");
                    }));
                });
    }

    /** pool.auto-send-after-seconds, in ms (0 = off). */
    long autoSendMs() {
        Settings s = settings;
        return s == null || !s.enabled() ? 0 : s.autoSendMs();
    }

    /**
     * Sends an idle player to the pool point straight away (pool.auto-send-after-seconds): no
     * countdown, as they are away. Not when already in the pool, the pool has no point, or they
     * couldn't earn pool rewards anyway (no permission, dead, in a vehicle, creative/spectator,
     * frozen). /back still returns them to where they were.
     * @return true if a teleport was started
     */
    boolean autoSend(Player p) {
        PoolArea a = area;
        if (!active() || !a.hasPoint() || contains(p.getLocation()) || blocked(p) || plugin.teleports().counting(p)) {
            return false;
        }
        World world = plugin.getServer().getWorld(a.world());
        if (world == null) {
            return false;
        }
        Location to = new Location(world, a.x(), a.y(), a.z(), a.yaw(), a.pitch());
        long seconds = settings.autoSendMs() / 1000;
        p.teleportAsync(to, PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(ok -> plugin.sync(() -> {
            if (Boolean.TRUE.equals(ok) && p.isOnline()) {
                plugin.messages().send(p, "afk-pool.auto-sent", Placeholder.unparsed("seconds", String.valueOf(seconds)));
                plugin.getLogger().info("[AFK Pool] " + p.getName() + " was idle for " + seconds + "s and was moved to the AFK Pool.");
            }
        }));
        return true;
    }

    void set(CommandSender sender, Player p, String sub) {
        Location l = p.getLocation();
        String w = l.getWorld().getName();
        switch (sub) {
            case "", "here", "point" -> {
                area = area.withPoint(w, l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
                save();
                plugin.messages().send(sender, "afk-pool.set-point", coords(w, l.getBlockX(), l.getBlockY(), l.getBlockZ()));
            }
            case "pos1", "pos2" -> {
                area = area.withCorner(sub.equals("pos1") ? 1 : 2, w, l.getBlockX(), l.getBlockY(), l.getBlockZ());
                save();
                plugin.messages().send(sender, "afk-pool.set-corner", coords(w, l.getBlockX(), l.getBlockY(), l.getBlockZ()),
                        Placeholder.unparsed("corner", sub));
            }
            case "clearbox" -> {
                area = area.withoutBox();
                save();
                plugin.messages().send(sender, "afk-pool.box-cleared", Placeholder.unparsed("radius", String.valueOf(settings.radius())));
            }
            default -> {
                plugin.messages().send(sender, "usage", Placeholder.unparsed("usage", "/setafkpool [pos1|pos2|clearbox|info]"));
                return;
            }
        }
        if (area.hasPoint()) {
            World world = plugin.getServer().getWorld(area.world());
            if (world != null && !contains(new Location(world, area.x(), area.y(), area.z()))) {
                plugin.messages().send(sender, "afk-pool.point-outside");
            }
        }
    }

    void info(CommandSender sender) {
        Settings s = settings;
        PoolArea a = area;
        Areas use = areas();
        List<String> parts = new ArrayList<>();
        if (use.region()) {
            if (s.region().isEmpty()) {
                parts.add("WorldGuard region (pool.region is empty)");
            } else if (!WorldGuardBridge.active()) {
                parts.add("WorldGuard region " + s.region() + " (WorldGuard isn't running)");
            } else {
                parts.add("WorldGuard region " + s.region());
            }
        }
        if (use.box()) {
            if (a.hasBox()) {
                parts.add("box " + a.corner1()[0] + " " + a.corner1()[1] + " " + a.corner1()[2] + " to "
                        + a.corner2()[0] + " " + a.corner2()[1] + " " + a.corner2()[2]);
            } else if (a.hasPoint()) {
                parts.add(s.radius() + " blocks around the point");
            }
        }
        if (use.flag()) {
            parts.add(WorldGuardBridge.poolFlagAvailable() ? "regions with the WorldGuard flag phuwmc-afk-pool: allow"
                    : "the WorldGuard flag phuwmc-afk-pool (not available)");
        }
        String how = parts.isEmpty() ? "not set" : String.join(", or ", parts);
        List<String> in = new ArrayList<>();
        trackers.forEach((id, t) -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null && t.inside()) {
                in.add(p.getName() + (t.eligible() ? " (earning, " + t.sessionRewards() + " paid)" : " (not idle yet)"));
            }
        });
        plugin.messages().sendList(sender, "afk-pool.info", TagResolver.resolver(
                Placeholder.unparsed("state", s.enabled() ? "on" : "off"),
                Placeholder.unparsed("point", a.hasPoint() ? a.world() + " " + (int) Math.floor(a.x()) + " " + (int) Math.floor(a.y())
                        + " " + (int) Math.floor(a.z()) : "not set"),
                Placeholder.unparsed("area", how),
                Placeholder.unparsed("mode", s.mode().name().toLowerCase(Locale.ROOT)),
                Placeholder.unparsed("players", in.isEmpty() ? "nobody" : String.join(", ", in)),
                times(s)));
    }

    private static TagResolver coords(String world, int x, int y, int z) {
        return TagResolver.resolver(Placeholder.unparsed("world", world), Placeholder.unparsed("x", String.valueOf(x)),
                Placeholder.unparsed("y", String.valueOf(y)), Placeholder.unparsed("z", String.valueOf(z)));
    }

    static final class AfkPoolCommand extends CoreCommand {
        private final AfkModule afk;

        AfkPoolCommand(PHUWMCCore plugin, AfkModule afk) {
            super(plugin, "afkpool", "Teleport to the AFK Pool", List.of(), "afk", USE);
            this.afk = afk;
        }

        /** With the pool off (afk.yml) there is no such command. */
        @Override
        public boolean canUse(CommandSender sender) {
            return super.canUse(sender) && afk.pool().isOn();
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p != null) {
                afk.pool().teleport(p);
            }
        }
    }

    static final class SetAfkPoolCommand extends CoreCommand {
        private final AfkModule afk;

        SetAfkPoolCommand(PHUWMCCore plugin, AfkModule afk) {
            super(plugin, "setafkpool", "Set the AFK Pool location and area", List.of(), "afk", ADMIN);
            this.afk = afk;
        }

        @Override
        public boolean canUse(CommandSender sender) {
            return super.canUse(sender) && afk.pool().isOn();
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (!require(sender, ADMIN)) {
                return;
            }
            String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("info")) {
                afk.pool().info(sender);
                return;
            }
            Player p = requirePlayer(sender);
            if (p != null) {
                afk.pool().set(sender, p, sub);
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? List.of("pos1", "pos2", "clearbox", "info") : List.of();
        }
    }
}
