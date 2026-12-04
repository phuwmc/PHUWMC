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
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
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

    private final ConfigFile file;
    private volatile Settings settings;
    private final Map<UUID, Long> lastActivity = new ConcurrentHashMap<>();
    /** AFK players and when they became AFK. */
    private final Map<UUID, Long> afkSince = new ConcurrentHashMap<>();

    public AfkModule(PHUWMCCore plugin) {
        super(plugin, "afk");
        this.file = new ConfigFile(plugin, "afk.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        long now = System.currentTimeMillis();
        plugin.getServer().getOnlinePlayers().forEach(p -> lastActivity.put(p.getUniqueId(), now));
        listen(this);
        repeat(this::checkIdle, 100, 100);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        for (UUID id : List.copyOf(afkSince.keySet())) {
            Player player = plugin.getServer().getPlayer(id);
            if (player != null) {
                setAfk(player, false, false);
            }
        }
        afkSince.clear();
        lastActivity.clear();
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
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        lastActivity.put(id, now);
        Long since = afkSince.get(id);
        if (since != null && now - since > GRACE_MILLIS) {
            setAfk(player, false, true);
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
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        lastActivity.remove(id);
        if (afkSince.remove(id) != null && settings.ignoreSleep()) {
            event.getPlayer().setSleepingIgnored(false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        // Looking around or walking to another block counts; being pushed by water inside one block does not.
        if (event.hasChangedOrientation() || (settings.returnOnMove() && event.hasChangedBlock())) {
            activity(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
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
