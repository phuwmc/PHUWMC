package com.phuwmc.core.playtime;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.economy.EconomyModule;
import com.phuwmc.core.ranks.RankModule;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Playtime: counts the time every player is online (AFK time counts too, and is also
 * tracked separately), saves it every minute and when they leave, and pays the hourly
 * coin reward from it (PlaytimeStore).
 */
public final class PlaytimeModule extends Module implements Listener {

    public static final String USE = "phuwmc.playtime", OTHERS = "phuwmc.playtime.others", TOP = "phuwmc.playtime.top";

    public record Settings(int saveSeconds, boolean rewardsEnabled, long intervalMs, long amount, long afkAmount,
                           double afkShare, boolean notifyPlayer, boolean logRewards, List<Sounds.Entry> rewardSound, int pageSize) {
        static Settings from(Cfg c) {
            return new Settings(c.integer("save-interval-seconds", 10, 600),
                    c.bool("rewards.enabled"), c.integer("rewards.interval-minutes", 1, 1440) * Durations.MINUTE,
                    c.integer("rewards.amount", 0, 1_000_000), c.integer("rewards.afk-amount", 0, 1_000_000),
                    c.decimal("rewards.afk-share", 0, 1), c.bool("rewards.notify"), c.bool("rewards.log-to-console"),
                    Sounds.parse(c, "rewards.sound"), c.integer("top.page-size", 3, 30));
        }
    }

    /** Time not yet written to the database for one online player. */
    private static final class Session {
        long last;
        long active;
        long afk;
        /** AFK time spent earning AFK Pool rewards with pool.reward-mode: replace (no hourly reward for it). */
        long pool;
        /** Saved total, as last read from the database (for placeholders). */
        volatile long saved;
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public PlaytimeModule(PHUWMCCore plugin) {
        super(plugin, "playtime");
        this.file = new ConfigFile(plugin, "playtime.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Playtime needs the database, which isn't available (" + plugin.databaseProblem() + "). The playtime module is OFF.");
            return ReloadResult.FAILED;
        }
        listen(this);
        plugin.getServer().getOnlinePlayers().forEach(this::start);
        repeat(this::sampleAll, 100, 100);
        scheduleSaves();
        plugin.placeholders().register("playtime", p -> p == null ? "" : Durations.format(totalOf(p.getUniqueId())));
        plugin.placeholders().register("playtime_hours", p -> p == null ? "" : String.valueOf(totalOf(p.getUniqueId()) / Durations.HOUR));
        return loaded.result();
    }

    private org.bukkit.scheduler.BukkitTask saveTask;

    private void scheduleSaves() {
        cancelTask(saveTask);
        long ticks = settings.saveSeconds() * 20L;
        saveTask = repeat(this::saveAll, ticks, ticks);
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        saveAll();
        settings = loaded.value();
        scheduleSaves();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        // Queued before the database closes, which waits for them.
        sampleAll();
        saveAll();
        sessions.clear();
        plugin.placeholders().unregister("playtime");
        plugin.placeholders().unregister("playtime_hours");
    }

    public Settings settings() {
        return settings;
    }

    // ---- Counting ---------------------------------------------------------------------

    private void start(Player p) {
        Session s = new Session();
        s.last = System.currentTimeMillis();
        sessions.put(p.getUniqueId(), s);
        UUID id = p.getUniqueId();
        plugin.database().query(c -> PlaytimeStore.totals(c, id).totalMs()).thenAccept(t -> s.saved = t);
    }

    private void sample(UUID id, Session s) {
        long now = System.currentTimeMillis();
        long d = Math.max(0, now - s.last);
        // A stall (server paused, clock change) of over 5 minutes isn't counted as play.
        if (d > 5 * Durations.MINUTE) {
            d = 0;
        }
        synchronized (s) {
            switch (com.phuwmc.core.afk.AfkPool.bucket(plugin.afkPoolReplacesPlaytime(id), plugin.isAfk(id))) {
                case POOL -> s.pool += d;
                case AFK -> s.afk += d;
                case ACTIVE -> s.active += d;
            }
            s.last = now;
        }
    }

    private void sampleAll() {
        sessions.forEach(this::sample);
    }

    /** Saved playtime plus what hasn't been saved yet. */
    public long totalOf(UUID id) {
        Session s = sessions.get(id);
        if (s == null) {
            return 0;
        }
        synchronized (s) {
            return s.saved + s.active + s.afk + s.pool;
        }
    }

    private void saveAll() {
        sessions.forEach(this::save);
    }

    /** Writes the unsaved time and pays any rewards due. Completes after the write. */
    private CompletableFuture<Void> save(UUID id, Session s) {
        long active, afk, pool;
        synchronized (s) {
            active = s.active;
            afk = s.afk;
            pool = s.pool;
            s.active = 0;
            s.afk = 0;
            s.pool = 0;
        }
        if (active + afk + pool == 0) {
            return CompletableFuture.completedFuture(null);
        }
        Settings set = settings;
        boolean coins = set.rewardsEnabled() && plugin.isModuleEnabled("economy");
        EconomyModule economy = plugin.economy();
        long maxBalance = economy != null ? economy.settings().maxBalance() : Long.MAX_VALUE;
        // The player's rank may earn more (ranks.yml coin-multiplier and xp-multiplier).
        com.phuwmc.core.levels.Progression.Boost boost = plugin.earnBoost();
        double coinBoost = boost.coins(id), xpBoost = boost.xp(id);
        PlaytimeStore.Rules rules = new PlaytimeStore.Rules(coins, set.intervalMs(),
                com.phuwmc.core.levels.Progression.boosted(set.amount(), coinBoost),
                com.phuwmc.core.levels.Progression.boosted(set.afkAmount(), coinBoost), set.afkShare(), maxBalance);
        // Levels: XP for the same time, saved in the same transaction (null when levels are off).
        com.phuwmc.core.levels.Progression.Context levels = plugin.levelsContext();
        return plugin.database().transaction(c -> {
            com.phuwmc.core.levels.XpLedger.Change filled = null;
            if (levels != null && levels.backfill()) {
                // Before this time is added, so it is never counted twice.
                filled = com.phuwmc.core.levels.XpLedger.backfill(c, id, levels.xpPerHour(), levels.curve());
            }
            List<PlaytimeStore.Reward> rewards = PlaytimeStore.add(c, id, active, afk, pool, rules);
            com.phuwmc.core.levels.Progression.Outcome outcome = null;
            if (levels != null) {
                var change = com.phuwmc.core.levels.XpLedger.addPlaytime(c, id, active,
                        com.phuwmc.core.levels.Progression.boosted(levels.xpPerHour(), xpBoost), afk,
                        com.phuwmc.core.levels.Progression.boosted(levels.afkXpPerHour(), xpBoost), levels.curve());
                outcome = com.phuwmc.core.levels.Progression.milestones(c, id,
                        com.phuwmc.core.levels.Progression.combine(filled, change), levels);
            }
            return new Object[]{rewards, PlaytimeStore.totals(c, id).totalMs(), outcome};
        }).handle((result, e) -> {
            if (e != null) {
                // Not saved: keep the time for the next try.
                synchronized (s) {
                    s.active += active;
                    s.afk += afk;
                    s.pool += pool;
                }
                plugin.getLogger().warning("Could not save playtime: " + e.getMessage());
                return null;
            }
            @SuppressWarnings("unchecked")
            List<PlaytimeStore.Reward> rewards = (List<PlaytimeStore.Reward>) result[0];
            synchronized (s) {
                s.saved = (Long) result[1];
            }
            if (!rewards.isEmpty()) {
                plugin.sync(() -> announce(id, rewards));
            }
            if (result[2] != null) {
                var outcome = (com.phuwmc.core.levels.Progression.Outcome) result[2];
                plugin.sync(() -> plugin.deliverLevels(id, outcome));
            }
            return null;
        });
    }

    private void announce(UUID id, List<PlaytimeStore.Reward> rewards) {
        Player p = plugin.getServer().getPlayer(id);
        String name = p != null ? p.getName() : id.toString();
        EconomyModule economy = plugin.economy();
        for (PlaytimeStore.Reward r : rewards) {
            if (r.balance() == -2) {
                plugin.getLogger().info("[Playtime] " + name + " reached the maximum coin balance; no hourly reward paid.");
                continue;
            }
            if (economy == null || r.amount() <= 0) {
                continue;
            }
            economy.cached(id, r.balance());
            if (settings.logRewards()) {
                plugin.getLogger().info("[Playtime] Gave " + name + " " + economy.amount(r.amount()) + " for an hour of playtime"
                        + (r.afk() ? " (mostly AFK)" : "") + ". Total playtime " + Durations.format(r.totalMs())
                        + ", balance " + economy.amount(r.balance()) + ".");
            }
            if (p != null && settings.notifyPlayer()) {
                boolean pack = plugin.packLoaded(p);
                plugin.messages().send(p, r.afk() ? "playtime.reward-afk" : "playtime.reward",
                        com.phuwmc.core.economy.EconomyModule.amountTag("amount", r.amount(), pack),
                        com.phuwmc.core.economy.EconomyModule.amountTag("balance", r.balance(), pack));
                Sounds.play(p, settings.rewardSound());
            }
        }
    }

    /** Saves a player's unsaved time now; the returned future completes once it's written. */
    public CompletableFuture<Void> flush(UUID id) {
        Session s = sessions.get(id);
        if (s == null) {
            return CompletableFuture.completedFuture(null);
        }
        sample(id, s);
        return save(id, s);
    }

    public CompletableFuture<Void> flushAll() {
        sampleAll();
        return CompletableFuture.allOf(sessions.entrySet().stream().map(e -> save(e.getKey(), e.getValue()))
                .toArray(CompletableFuture[]::new));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        start(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Session s = sessions.remove(id);
        if (s != null) {
            sample(id, s);
            save(id, s);
        }
    }

    // ---- Commands ---------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, PlaytimeModule module) {
        return List.of(new PlaytimeCommand(plugin, module), new TopCommand(plugin, module));
    }

    static final class PlaytimeCommand extends CoreCommand {
        private final PlaytimeModule m;

        PlaytimeCommand(PHUWMCCore plugin, PlaytimeModule m) {
            super(plugin, "playtime", "Show how long you have played", List.of(), "playtime", USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            RankModule.Target target;
            boolean self;
            if (args.length == 0) {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                target = new RankModule.Target(p.getUniqueId(), p.getName());
                self = true;
            } else {
                if (!require(sender, OTHERS)) {
                    return;
                }
                target = plugin.resolveKnown(args[0]);
                if (target == null) {
                    messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                    return;
                }
                self = sender instanceof Player p && p.getUniqueId().equals(target.uuid());
            }
            UUID id = target.uuid();
            plugin.settle(sender, m.flush(id).thenCompose(v -> plugin.database().query(c -> new Object[]{
                    PlaytimeStore.totals(c, id), PlaytimeStore.position(c, id)}))).whenComplete((r, e) -> plugin.sync(() -> {
                if (e != null) {
                    messages().send(sender, "storage-error");
                    return;
                }
                PlaytimeStore.Totals t = (PlaytimeStore.Totals) r[0];
                Settings s = m.settings();
                long toNext = Math.max(0, s.intervalMs() - t.windowMs());
                messages().send(sender, self ? "playtime.self" : "playtime.other",
                        Placeholder.unparsed("player", target.name()),
                        Placeholder.unparsed("time", Durations.format(t.totalMs())),
                        Placeholder.unparsed("afk", Durations.format(t.afkMs())),
                        Placeholder.unparsed("position", String.valueOf(r[1])),
                        Placeholder.unparsed("next", Durations.format(toNext)));
                if (self && s.rewardsEnabled() && plugin.isModuleEnabled("economy")) {
                    messages().send(sender, "playtime.next-reward", Placeholder.unparsed("next", Durations.format(toNext)),
                            com.phuwmc.core.economy.EconomyModule.amountTag("amount", s.amount()));
                }
            }));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 && sender.hasPermission(OTHERS) ? plugin.knownNames(sender, true) : List.of();
        }
    }

    static final class TopCommand extends CoreCommand {
        private final PlaytimeModule m;

        TopCommand(PHUWMCCore plugin, PlaytimeModule m) {
            super(plugin, "topplaytime", "The players who have played the longest", List.of(), "playtime", TOP);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            // Players get the leaderboard as a menu; the console (and a page number) still gets the text.
            if (args.length == 0 && sender instanceof Player viewer && plugin.menus() != null && plugin.menus().isEnabled()
                    && plugin.menus().open(viewer, "top-playtime")) {
                return;
            }
            int page = 1;
            if (args.length > 0) {
                try {
                    page = Math.max(1, Integer.parseInt(args[0]));
                } catch (NumberFormatException e) {
                    messages().send(sender, "usage", Placeholder.unparsed("usage", "/topplaytime [page]"));
                    return;
                }
            }
            int size = m.settings().pageSize();
            int offset = (page - 1) * size;
            int shownPage = page;
            UUID self = sender instanceof Player p ? p.getUniqueId() : null;
            plugin.settle(sender, m.flushAll().thenCompose(v -> plugin.database().query(c -> new Object[]{
                    PlaytimeStore.top(c, offset, size), PlaytimeStore.count(c),
                    self == null ? 0 : PlaytimeStore.position(c, self)}))).whenComplete((r, e) -> plugin.sync(() -> {
                if (e != null) {
                    messages().send(sender, "storage-error");
                    return;
                }
                @SuppressWarnings("unchecked")
                List<PlaytimeStore.Entry> top = (List<PlaytimeStore.Entry>) r[0];
                int count = (Integer) r[1];
                int pages = Math.max(1, (count + size - 1) / size);
                messages().send(sender, "playtime.top-header", Placeholder.unparsed("page", String.valueOf(shownPage)),
                        Placeholder.unparsed("pages", String.valueOf(pages)));
                if (top.isEmpty()) {
                    messages().send(sender, "playtime.top-empty");
                    return;
                }
                for (PlaytimeStore.Entry entry : top) {
                    sender.sendMessage(com.phuwmc.core.core.Text.parse(messages().raw(
                                    entry.uuid().equals(self) ? "playtime.top-line-you" : "playtime.top-line"),
                            Placeholder.unparsed("position", String.valueOf(entry.rank())),
                            Placeholder.unparsed("player", entry.name()),
                            Placeholder.unparsed("time", Durations.format(entry.totalMs()))));
                }
                int pos = (Integer) r[2];
                if (pos > 0 && (pos <= offset || pos > offset + size)) {
                    messages().send(sender, "playtime.top-you", Placeholder.unparsed("position", String.valueOf(pos)));
                }
                if (shownPage < pages) {
                    messages().send(sender, "playtime.top-more", Placeholder.unparsed("next", String.valueOf(shownPage + 1)));
                }
            }));
        }
    }
}
