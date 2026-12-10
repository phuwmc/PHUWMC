package com.phuwmc.core.afk;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.Input;
import org.bukkit.event.inventory.InventoryClickEvent;
import io.papermc.paper.event.player.PlayerArmSwingEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AFK status: /afk, automatic AFK after a period of inactivity, a grey tab
 * name with [AFK], optional broadcasts, and leaving the sleep vote.
 *
 * Activity is recorded as a timestamp only (no work per movement), and one
 * timer every 5 seconds checks who has been idle too long.
 *
 * Also runs the AFK Pool ({@link AfkPool}, afk.yml "pool:"): the same listeners report real
 * input to it, so there is one set of activity listeners for both.
 */
public final class AfkModule extends Module implements Listener {

    public static final String USE = "phuwmc.afk";
    public static final String EXEMPT = "phuwmc.afk.exempt";

    /** Movement right after typing /afk should not cancel it straight away. */
    private static final long GRACE_MILLIS = 3000;

    public record Settings(int autoMinutes, boolean broadcast, String tabFormat, String tag,
                           boolean ignoreSleep, boolean returnOnMove) {
        static Settings from(Cfg cfg) {
            return new Settings(
                    cfg.integer("auto-afk-minutes", 0, 1440),
                    cfg.bool("broadcast"),
                    cfg.string("tab-format"),
                    cfg.string("tag"),
                    cfg.bool("skip-sleep-vote"),
                    cfg.bool("return-on-move"));
        }
    }

    /** Both parts of afk.yml: the AFK settings and the AFK Pool's. */
    private record All(Settings afk, AfkPool.Settings pool) {
        static All from(Cfg cfg) {
            return new All(Settings.from(cfg), AfkPool.Settings.from(cfg));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final AfkPool pool;
    private org.bukkit.scheduler.BukkitTask poolTask;
    /** Players the AFK Pool marked AFK (so leaving the pool can undo just that). */
    private final java.util.Set<UUID> poolMarked = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastActivity = new ConcurrentHashMap<>();
    /** AFK players and when they became AFK. */
    private final Map<UUID, Long> afkSince = new ConcurrentHashMap<>();

    public AfkModule(PHUWMCCore plugin) {
        super(plugin, "afk");
        this.file = new ConfigFile(plugin, "afk.yml");
        this.pool = new AfkPool(plugin, this);
    }

    @Override
    protected ReloadResult onEnable() {
        AfkPoolUpgrade.addPoolSection(plugin, file);
        ConfigFile.Loaded<All> loaded = file.load(All::from);
        All all = loaded.value() != null ? loaded.value() : file.loadBundled(All::from);
        settings = all.afk();
        long now = System.currentTimeMillis();
        plugin.getServer().getOnlinePlayers().forEach(p -> lastActivity.put(p.getUniqueId(), now));
        listen(this);
        repeat(this::checkIdle, 100, 100);
        repeat(this::autoSendToPool, 20, 20);
        pool.load(all.pool());
        plugin.getServer().getOnlinePlayers().forEach(pool::join);
        plugin.placeholders().register("afk_score", p -> p == null ? "" : com.phuwmc.core.core.Durations.format(pool.score(p.getUniqueId()) * 1000L));
        schedulePool();
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<All> loaded = file.load(All::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value().afk();
        pool.load(loaded.value().pool());
        schedulePool();
        return loaded.result();
    }

    /** One AFK Pool check task, only while the pool is switched on. */
    private void schedulePool() {
        cancelTask(poolTask);
        poolTask = null;
        AfkPool.Settings s = pool.settings();
        if (s != null && s.enabled()) {
            poolTask = repeat(pool::tick, s.checkTicks(), s.checkTicks());
        }
    }

    public AfkPool pool() {
        return pool;
    }

    /** Marks a player AFK quietly because they are idle in the AFK Pool. */
    void markAfkForPool(Player player) {
        poolMarked.add(player.getUniqueId());
        setAfk(player, true, false);
    }

    boolean markedByPool(UUID id) {
        return poolMarked.contains(id);
    }

    @Override
    protected void onDisable() {
        plugin.placeholders().unregister("afk_score");
        for (UUID id : List.copyOf(afkSince.keySet())) {
            Player player = plugin.getServer().getPlayer(id);
            if (player != null) {
                setAfk(player, false, false);
            }
        }
        afkSince.clear();
        lastActivity.clear();
        poolMarked.clear();
        pool.clear();
    }

    public Settings settings() {
        return settings;
    }

    public boolean isAfk(UUID id) {
        return afkSince.containsKey(id);
    }

    /** Sets AFK status, updating the tab list, nametag and sleep vote through PlayerAfkChangeEvent. */
    public void setAfk(Player player, boolean afk, boolean announce) {
        UUID id = player.getUniqueId();
        boolean changed = afk ? afkSince.putIfAbsent(id, System.currentTimeMillis()) == null : afkSince.remove(id) != null;
        if (!changed) {
            return;
        }
        if (!afk) {
            lastActivity.put(id, System.currentTimeMillis());
            poolMarked.remove(id);
        }
        if (settings.ignoreSleep()) {
            player.setSleepingIgnored(afk);
        }
        if (announce) {
            String key = afk ? "afk.now-afk" : "afk.no-longer-afk";
            if (settings.broadcast() && !plugin.isVanished(player)) {
                for (Player online : plugin.getServer().getOnlinePlayers()) {
                    plugin.messages().send(online, key + "-broadcast", Placeholder.unparsed("player", player.getName()));
                }
                plugin.messages().send(plugin.getServer().getConsoleSender(), key + "-broadcast",
                        Placeholder.unparsed("player", player.getName()));
            } else {
                plugin.messages().send(player, key);
            }
        }
        plugin.getServer().getPluginManager().callEvent(new PlayerAfkChangeEvent(player, afk));
    }

    // ---- Activity ---------------------------------------------------------------------

    private void activity(Player player) {
        pool.input(player);
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        lastActivity.put(id, now);
        Long since = afkSince.get(id);
        if (since != null && now - since > GRACE_MILLIS) {
            // Marked quietly by the AFK Pool: come back quietly too.
            setAfk(player, false, !poolMarked.contains(id));
        }
    }

    /** When each player was last sent to the pool automatically (so a blocked teleport isn't retried every second). */
    private final Map<UUID, Long> autoSent = new ConcurrentHashMap<>();

    /** pool.auto-send-after-seconds: idle players go to the AFK Pool by themselves. */
    private void autoSendToPool() {
        long after = pool.autoSendMs();
        if (after <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (player.hasPermission(EXEMPT)) {
                continue;
            }
            long last = lastActivity.computeIfAbsent(id, k -> now);
            Long sent = autoSent.get(id);
            if (now - last < after || (sent != null && sent >= last)) {
                continue; // not idle long enough, or already sent since their last activity
            }
            if (pool.autoSend(player)) {
                autoSent.put(id, now);
            }
        }
    }

    private void checkIdle() {
        Settings s = settings;
        if (s.autoMinutes() <= 0) {
            return;
        }
        long limit = s.autoMinutes() * 60_000L;
        long now = System.currentTimeMillis();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (afkSince.containsKey(id) || player.hasPermission(EXEMPT)) {
                continue;
            }
            long last = lastActivity.computeIfAbsent(id, k -> now);
            if (now - last >= limit) {
                setAfk(player, true, true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        lastActivity.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
        pool.join(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        pool.quit(event.getPlayer());
        poolMarked.remove(id);
        lastActivity.remove(id);
        autoSent.remove(id);
        if (afkSince.remove(id) != null && settings.ignoreSleep()) {
            event.getPlayer().setSleepingIgnored(false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        // Walking to another block counts; being carried there (water currents, bubble columns, a
        // vehicle, no movement key held) does not, and nor does drifting inside one block.
        if (settings.returnOnMove() && event.hasChangedBlock() && walked(player)) {
            activity(player);
        } else if (event.hasChangedOrientation()) {
            // Looking around ends AFK; the AFK Pool only counts a turn past its look threshold.
            lookActivity(player);
            pool.looked(player, event.getTo());
        }
    }

    /**
     * A movement, jump, sneak or sprint key. True while the key is held, including against a wall
     * where the player never changes block. Swimming holds one of these, so it counts.
     */
    static boolean keyActivity(boolean forward, boolean backward, boolean left, boolean right,
                               boolean jump, boolean sneak, boolean sprint) {
        return forward || backward || left || right || jump || sneak || sprint;
    }

    /**
     * A block change is the player's own walking when a movement or jump key is held, or they are
     * on land and not riding. Water, a bubble column or lava with no key held is drift, not walking.
     */
    static boolean walked(boolean inVehicle, boolean movementOrJump, boolean inWater, boolean bubbleColumn, boolean inLava) {
        if (inVehicle) {
            return false;
        }
        if (movementOrJump) {
            return true;
        }
        return !inWater && !bubbleColumn && !inLava;
    }

    /** True when a block change came from the player: a movement key held, or on land and not riding. */
    static boolean walked(Player player) {
        Input in = player.getCurrentInput();
        boolean key = in != null && (in.isForward() || in.isBackward() || in.isLeft() || in.isRight() || in.isJump());
        return walked(player.isInsideVehicle(), key, player.isInWater(),
                player.getLocation().getBlock().getType() == org.bukkit.Material.BUBBLE_COLUMN, player.isInLava());
    }

    /** Looking around: AFK status only (the pool decides with its threshold). */
    private void lookActivity(Player player) {
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        lastActivity.put(id, now);
        Long since = afkSince.get(id);
        if (since != null && now - since > GRACE_MILLIS && !(poolMarked.contains(id) && pool.inPool(id))) {
            setAfk(player, false, true);
        }
    }

    /** Pressing a movement, jump, sneak or sprint key is real input, even without moving (e.g. jumping in place). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInput(PlayerInputEvent event) {
        Input in = event.getInput();
        if (keyActivity(in.isForward(), in.isBackward(), in.isLeft(), in.isRight(), in.isJump(), in.isSneak(), in.isSprint())) {
            activity(event.getPlayer());
        }
    }

    // Clicks count even when another plugin (WorldGuard in a protected area) cancelled them,
    // and clicking air (cancelled by default); so an autoclicker always counts as activity.
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        activity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(PlayerArmSwingEvent event) {
        activity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            activity(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDrop(PlayerDropItemEvent event) {
        activity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String command = event.getMessage().toLowerCase(Locale.ROOT);
        if (!command.equals("/afk") && !command.startsWith("/afk ") && !command.startsWith("/phuwmc:afk")) {
            activity(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
        if (afkSince.containsKey(player.getUniqueId())) {
            // Chat runs off the main thread; status changes happen on the main thread.
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (isEnabled() && player.isOnline()) {
                    activity(player);
                }
            });
        }
    }

    // ---- /afk -------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, AfkModule afk) {
        return List.of(new AfkCommand(plugin, afk), new AfkPool.AfkPoolCommand(plugin, afk), new AfkPool.SetAfkPoolCommand(plugin, afk));
    }

    public static final class AfkCommand extends CoreCommand {
        private final AfkModule afk;

        public AfkCommand(PHUWMCCore plugin, AfkModule afk) {
            super(plugin, "afk", "Mark yourself as away from keyboard", List.of("away"), "afk", USE);
            this.afk = afk;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player player = requirePlayer(sender);
            if (player != null) {
                afk.setAfk(player, !afk.isAfk(player.getUniqueId()), true);
            }
        }
    }

    /** Used by %afk%: the configured tag while the player is AFK, otherwise nothing. */
    public String tagFor(Player player) {
        return isAfk(player.getUniqueId()) ? settings.tag() : "";
    }

    /** Tab list name format while AFK, or null when the normal format applies. */
    public String tabFormatFor(Player player) {
        Settings s = settings;
        return isAfk(player.getUniqueId()) && !s.tabFormat().isBlank() ? s.tabFormat() : null;
    }
}
