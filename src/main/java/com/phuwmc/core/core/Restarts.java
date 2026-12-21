package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Scheduled restarts (config.yml restarts): at set times of day the server warns everyone, waits for
 * a running Nano Games session to end (up to a limit), sends the game server's players to the lobby,
 * and restarts. Each step is also posted to Discord when a webhook is set.
 */
public final class Restarts {

    /** config.yml restarts. */
    public record Settings(boolean enabled, List<LocalTime> times, ZoneId zone, List<Integer> warnMinutes, String message, boolean waitForSession,
                           int waitMaxMinutes, String kickMessage) {
        public static Settings from(Cfg cfg) {
            List<LocalTime> times = new ArrayList<>();
            for (String t : cfg.lines("restarts.times")) {
                try {
                    String[] parts = t.trim().split(":");
                    times.add(LocalTime.of(Integer.parseInt(parts[0]), parts.length > 1 ? Integer.parseInt(parts[1]) : 0));
                } catch (RuntimeException e) {
                    cfg.warn("restarts.times: \"" + t + "\" is not a time of day like 05:00. Skipped.");
                }
            }
            ZoneId zone = ZoneId.systemDefault();
            String z = cfg.string("restarts.timezone").trim();
            if (!z.isEmpty()) {
                try {
                    zone = ZoneId.of(z);
                } catch (DateTimeException e) {
                    cfg.warn("restarts.timezone: \"" + z + "\" is not a time zone like Australia/Darwin. Using the server's own (" + zone + ").");
                }
            }
            Set<Integer> warn = new TreeSet<>(java.util.Comparator.reverseOrder());
            for (String m : cfg.lines("restarts.warn-minutes")) {
                try {
                    int n = Integer.parseInt(m.trim());
                    if (n > 0 && n <= 180) {
                        warn.add(n);
                    }
                } catch (NumberFormatException e) {
                    cfg.warn("restarts.warn-minutes: \"" + m + "\" is not a number of minutes. Skipped.");
                }
            }
            boolean on = cfg.bool("restarts.enabled");
            if (on && times.isEmpty()) {
                cfg.warn("restarts.enabled is true, but restarts.times has no time. Scheduled restarts are off.");
                on = false;
            }
            return new Settings(on, List.copyOf(times), zone, List.copyOf(warn), cfg.string("restarts.message"), cfg.bool("restarts.wait-for-session"),
                    cfg.integer("restarts.wait-max-minutes", 0, 240), cfg.string("restarts.kick-message"));
        }
    }

    /** The next restart at or after {@code now}. */
    public static ZonedDateTime next(List<LocalTime> times, ZonedDateTime now) {
        ZonedDateTime best = null;
        for (LocalTime t : times) {
            ZonedDateTime at = now.with(t).withSecond(0).withNano(0);
            if (at.isBefore(now)) {
                at = at.plusDays(1);
            }
            if (best == null || at.isBefore(best)) {
                best = at;
            }
        }
        return best;
    }

    public static String words(long minutes) {
        return minutes >= 60 && minutes % 60 == 0 ? (minutes / 60) + (minutes == 60 ? " hour" : " hours") : minutes + (minutes == 1 ? " minute" : " minutes");
    }

    private final PHUWMCCore plugin;
    private ZonedDateTime target;
    private final Set<Integer> warned = new HashSet<>();
    private boolean waiting, restarting;

    public Restarts(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    public void start() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 200L, 200L);
        Settings s = plugin.coreSettings().restarts();
        if (s.enabled()) {
            plugin.getLogger().info("[Restarts] Scheduled restarts are on: " + s.times() + " (" + s.zone() + "). Next: " + next(s.times(), ZonedDateTime.now(s.zone())).toLocalDateTime() + ".");
        }
    }

    /** When the next restart is (null: none scheduled). */
    public ZonedDateTime target() {
        Settings s = plugin.coreSettings().restarts();
        return !s.enabled() ? null : target != null ? target : next(s.times(), ZonedDateTime.now(s.zone()));
    }

    private boolean sessionRunning() {
        try {
            return "Playing".equalsIgnoreCase(plugin.placeholders().apply("%minigame_party_status%", null).trim())
                    && plugin.coreSettings().network().runsGames();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void tick() {
        Settings s = plugin.coreSettings().restarts();
        if (!s.enabled() || restarting) {
            return;
        }
        ZonedDateTime now = ZonedDateTime.now(s.zone());
        if (target == null) {
            target = next(s.times(), now);
            warned.clear();
            waiting = false;
        }
        long seconds = Duration.between(now, target).getSeconds();
        if (seconds > 0) {
            long minutes = (seconds + 59) / 60;
            for (int at : s.warnMinutes()) {
                if (minutes <= at && warned.add(at)) {
                    // One warning a look: the nearest one that is due.
                    warned.addAll(s.warnMinutes().stream().filter(m -> m >= minutes).toList());
                    announce(s, words(minutes));
                    if (plugin.coreSettings().discord().restarts() && at == s.warnMinutes().get(0)) {
                        plugin.discord().post(":arrows_counterclockwise: restarts in " + words(minutes) + ".");
                    }
                    break;
                }
            }
            return;
        }
        if (s.waitForSession() && sessionRunning() && -seconds < s.waitMaxMinutes() * 60L) {
            if (!waiting) {
                waiting = true;
                plugin.getLogger().info("[Restarts] A Nano Games session is being played: the restart waits for it to end (at most " + s.waitMaxMinutes() + " minutes).");
                for (Player p : plugin.getServer().getOnlinePlayers()) {
                    plugin.messages().sendText(p, "info", "The server restarts as soon as this Nano Games session ends.");
                }
            }
            return;
        }
        restart(s);
    }

    private void announce(Settings s, String time) {
        plugin.getLogger().info("[Restarts] Restarting in " + time + ".");
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            p.sendMessage(Text.parse(s.message(), Placeholder.unparsed("time", time)));
        }
    }

    /** The restart itself: also /phuwmc restart now. */
    public void restart(Settings s) {
        if (restarting) {
            return;
        }
        restarting = true;
        plugin.getLogger().warning("[Restarts] Restarting now.");
        if (plugin.coreSettings().discord().restarts()) {
            plugin.discord().post(":arrows_counterclockwise: is restarting now.");
        }
        var net = plugin.network();
        boolean toLobby = net != null && net.active() && !net.settings().isLobby();
        for (Player p : new ArrayList<>(plugin.getServer().getOnlinePlayers())) {
            if (toLobby) {
                p.sendMessage(Text.parse(s.kickMessage()));
                net.sendToLobby(p);
            }
        }
        // A moment for the players to arrive on the lobby; whoever is left is told why they are leaving.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (Player p : new ArrayList<>(plugin.getServer().getOnlinePlayers())) {
                p.kick(Text.parse(s.kickMessage()));
            }
            plugin.getServer().spigot().restart();
        }, toLobby ? 60L : 20L);
    }
}
