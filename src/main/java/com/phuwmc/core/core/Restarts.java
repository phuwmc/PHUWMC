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

    // ---- Getting ready for a restart someone presses themselves (the Network Studio) -------------

    /** How long a server that is ready waits for its restart before it goes back to normal. */
    static final long READY_FOR_MS = 20 * 60_000L;

    /** When the countdown ends (0: nobody asked), and since when everything is ready (0: not yet). */
    private long prepareAt, readySince;
    private final Set<Integer> told = new HashSet<>();

    /** Asked in the Network Studio: "minutes", or "cancel". This never stops the server itself: on most hosts it would stay off. */
    public void listen(com.phuwmc.core.network.Network network) {
        network.on("restart-prepare", e -> {
            if (e.data() == null) {
                return;
            }
            if (e.data().equals("cancel")) {
                if (prepareAt != 0) {
                    endPreparing("The restart is cancelled. Carry on!");
                    plugin.discord().say(true, "", "👍 is not restarting after all.");
                }
            } else if (e.data().matches("\\d{1,3}")) {
                int minutes = Math.min(120, Integer.parseInt(e.data()));
                prepareAt = System.currentTimeMillis() + minutes * 60_000L;
                readySince = 0;
                told.clear();
                plugin.getLogger().info("[Restarts] The Network Studio asked this server to get ready for a restart in " + words(minutes) + ".");
                if (minutes > 0) {
                    told.add(minutes);
                    announce(plugin.coreSettings().restarts(), words(minutes));
                    plugin.discord().say(true, "", "🔄 restarts in " + words(minutes) + ".");
                }
            }
        });
        network.statusPart("restart", () -> java.util.Map.of("state", preparing(), "in", String.valueOf(Math.max(0, (prepareAt - System.currentTimeMillis()) / 1000))));
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::prepareTick, 20L, 20L);
    }

    /** "", counting, waiting (for the session being played) or ready. */
    public String preparing() {
        return prepareAt == 0 ? "" : readySince != 0 ? "ready" : System.currentTimeMillis() < prepareAt ? "counting" : "waiting";
    }

    /** Whether no new Nano Games session may start, because this server is about to be restarted. */
    public boolean holding() {
        return prepareAt != 0 && System.currentTimeMillis() >= prepareAt - 60_000;
    }

    private void prepareTick() {
        if (prepareAt == 0) {
            return;
        }
        long now = System.currentTimeMillis();
        Settings s = plugin.coreSettings().restarts();
        if (now < prepareAt) {
            int minutes = (int) ((prepareAt - now + 59_999) / 60_000);
            if ((minutes == 1 || minutes == 5 || minutes == 15) && prepareAt - now <= minutes * 60_000L && told.add(minutes)) {
                announce(s, words(minutes));
            }
            return;
        }
        if (readySince == 0) {
            if (sessionRunning()) {
                if (told.add(-1)) {
                    for (Player p : plugin.getServer().getOnlinePlayers()) {
                        plugin.messages().sendText(p, "info", "The server restarts as soon as this Nano Games session ends.");
                    }
                }
                return;
            }
            readySince = now;
            var net = plugin.network();
            if (net != null && net.active() && !net.settings().isLobby()) {
                for (Player p : new ArrayList<>(plugin.getServer().getOnlinePlayers())) {
                    p.sendMessage(Text.parse(s.kickMessage()));
                    net.sendToLobby(p);
                }
            }
            plugin.getServer().savePlayers();
            plugin.getServer().getWorlds().forEach(org.bukkit.World::save);
            plugin.discord().say(true, "", "🔄 is restarting now.");
            plugin.getLogger().info("[Restarts] Ready: no game is being played and the worlds are saved. Press Restart in the host's panel.");
        } else if (now - readySince > READY_FOR_MS) {
            endPreparing("The restart is put off. Carry on!");
        }
    }

    private void endPreparing(String text) {
        prepareAt = 0;
        readySince = 0;
        told.clear();
        plugin.getLogger().info("[Restarts] " + text);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            plugin.messages().sendText(p, "info", text);
        }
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
                    if (at == s.warnMinutes().get(0)) {
                        plugin.discord().say(true, "", "🔄 restarts in " + words(minutes) + ".");
                    }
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
        plugin.discord().say(true, "", "🔄 is restarting now.");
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
            plugin.getServer().restart();
        }, toLobby ? 60L : 20L);
    }
}
