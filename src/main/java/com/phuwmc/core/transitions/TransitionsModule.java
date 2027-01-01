package com.phuwmc.core.transitions;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.Pictures;
import com.phuwmc.core.core.ReloadResult;
import io.papermc.paper.event.player.PlayerClientLoadedWorldEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * teleport-fade.yml: the screen goes black when a player is teleported and fades back in at the
 * other end. The black is one huge picture of the resource pack shown as a title; players without
 * the pack see nothing of it. Chat and the hotbar stay visible.
 *
 * Two ways in: any teleport by a command or a plugin cuts to black as it happens and fades in
 * ({@link #onTeleport}); a command that can wait a moment fades to black first and teleports once
 * the screen is dark ({@link #fadeThen}), which is what /spawn does.
 */
public final class TransitionsModule extends Module implements Listener {

    /** The settings, see teleport-fade.yml. Times are ticks. */
    public record Settings(boolean enabled, int fadeOut, int hold, int fadeIn, double minDistance, Set<String> causes,
                           boolean inMinigames, boolean onJoin) {

        /** Whether a teleport of this cause over this distance (negative = another world) gets a fade. */
        public boolean applies(String cause, double distance) {
            return enabled && causes.contains(cause) && (distance < 0 || distance >= minDistance);
        }
    }

    private final ConfigFile file;
    private Settings settings = parse(new YamlConfiguration());
    /** Players whose screen is already going dark for a teleport that is about to happen, and until which tick. */
    private final Map<UUID, Integer> fading = new HashMap<>();

    public TransitionsModule(PHUWMCCore plugin) {
        super(plugin, "transitions");
        this.file = new ConfigFile(plugin, "teleport-fade.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult r = load();
        listen(this);
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        return load();
    }

    @Override
    protected void onDisable() {
        fading.clear();
        arriving.clear();
    }

    private ReloadResult load() {
        try {
            settings = parse(file.loadUser());
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("teleport-fade.yml could not be read: " + e.getMessage());
            return ReloadResult.WARNINGS;
        }
        return ReloadResult.SUCCESS;
    }

    static Settings parse(YamlConfiguration y) {
        List<String> causes = y.isList("causes") ? y.getStringList("causes") : List.of("COMMAND", "PLUGIN");
        return new Settings(y.getBoolean("enabled", true), clamp(y.getInt("fade-out-ticks", 6), 0, 40), clamp(y.getInt("hold-ticks", 8), 0, 60),
                clamp(y.getInt("fade-in-ticks", 12), 0, 60), Math.max(0, y.getDouble("min-distance", 24)),
                causes.stream().map(c -> c.toUpperCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet()),
                y.getBoolean("in-minigames", true), y.getBoolean("on-join", true));
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public Settings settings() {
        return settings;
    }

    private boolean canSee(Player p) {
        return isEnabled() && settings.enabled() && p.isOnline();
    }

    private void show(Player p, int fadeOut, int hold, int fadeIn) {
        p.showTitle(Title.title(Pictures.picture("fade", ""), Component.empty(),
                Title.Times.times(Duration.ofMillis(fadeOut * 50L), Duration.ofMillis(hold * 50L), Duration.ofMillis(fadeIn * 50L))));
    }

    /**
     * Fades the player's screen to black, runs the teleport once it is dark, and lets it fade back in.
     * With the fade off the teleport runs at once.
     */
    public void fadeThen(Player p, Runnable teleport) {
        Settings s = settings;
        if (!canSee(p) || s.fadeOut() <= 0) {
            teleport.run();
            return;
        }
        int now = plugin.getServer().getCurrentTick();
        fading.put(p.getUniqueId(), now + s.fadeOut() + 2);
        show(p, s.fadeOut(), s.hold(), s.fadeIn());
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                teleport.run();
            }
        }, s.fadeOut());
    }

    /** On the way to another server: the screen goes dark first, and stays so until the game's own loading screen. */
    public void leave(Player p, Runnable go) {
        if (!canSee(p) || settings.fadeOut() <= 0) {
            go.run();
            return;
        }
        show(p, settings.fadeOut(), 60, settings.fadeIn());
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                go.run();
            }
        }, settings.fadeOut());
    }

    /** Longest a screen stays dark for somebody whose game never says that it is done loading, in ticks. */
    private static final int LONGEST = 160;
    /** Players who just came from another server: dark until they can see the world, and until when at least. */
    private final Map<UUID, Integer> arriving = new HashMap<>();

    /** From another server of the network: still dark when the loading screen goes, so the world fades in. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onArrive(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        var net = plugin.network();
        if (net == null || !net.active() || !canSee(p)
                || !net.seenElsewhere(p.getName()) && !net.arrivedElsewhere(p.getUniqueId(), 30_000)) {
            return;
        }
        // They are put in their game a moment after they join; the dark covers that too.
        arriving.put(p.getUniqueId(), plugin.getServer().getCurrentTick() + 25);
        show(p, 0, LONGEST, settings.fadeIn());
    }

    @EventHandler
    public void onLoaded(PlayerClientLoadedWorldEvent event) {
        Player p = event.getPlayer();
        Integer least = arriving.get(p.getUniqueId());
        if (least == null) {
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (arriving.remove(p.getUniqueId()) != null && canSee(p)) {
                show(p, 0, settings.hold(), settings.fadeIn());
            }
        }, Math.max(4, least - plugin.getServer().getCurrentTick()));
    }

    /** A teleport by a command or a plugin: straight to black, then fading in at the new place. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player p = event.getPlayer();
        Settings s = settings;
        Location from = event.getFrom(), to = event.getTo();
        if (to == null || !canSee(p)) {
            return;
        }
        if (arriving.containsKey(p.getUniqueId())) {
            return; // dark already, and it fades in when they have arrived
        }
        Integer until = fading.get(p.getUniqueId());
        if (until != null) {
            if (plugin.getServer().getCurrentTick() <= until) {
                return; // already dark for this teleport (fadeThen)
            }
            fading.remove(p.getUniqueId());
        }
        double distance = from.getWorld() == null || !from.getWorld().equals(to.getWorld()) ? -1 : from.distance(to);
        if (!s.applies(event.getCause().name(), distance)) {
            return;
        }
        if (!s.inMinigames() && plugin.minigames() != null && plugin.minigames().inSession(p.getUniqueId())) {
            return;
        }
        if (!s.onJoin() && p.getTicksLived() < 60) {
            return;
        }
        show(p, 0, s.hold(), s.fadeIn());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        fading.remove(event.getPlayer().getUniqueId());
        arriving.remove(event.getPlayer().getUniqueId());
    }
}
