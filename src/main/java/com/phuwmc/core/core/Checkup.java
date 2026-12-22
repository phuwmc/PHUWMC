package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.network.Network;
import com.phuwmc.core.network.NetworkSettings;
import com.phuwmc.core.network.SharedSettings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * /phuwmc check: reads the whole setup and says, in plain words, what is wrong and how to fix it,
 * and what is still to be set up. Nothing is changed.
 */
public final class Checkup {

    public enum Level { PROBLEM, TODO, FINE }

    /** One thing found. fix: what to do about it ("" for a line that needs nothing). */
    public record Finding(Level level, String what, String fix, String command) {

        /** A finding with nothing to click. */
        public Finding(Level level, String what, String fix) {
            this(level, what, fix, "");
        }
    }

    private Checkup() {
    }

    /** Why the database could not be opened, in words an owner can act on. */
    public static String explain(String failure, boolean mysql) {
        if (failure == null || failure.isBlank()) {
            return mysql ? "the MySQL database could not be reached" : "data/phuwmc.db could not be opened";
        }
        String f = failure.toLowerCase(Locale.ROOT);
        if (!mysql) {
            return "data/phuwmc.db could not be opened (" + failure + ")";
        }
        if (f.contains("access denied") && f.contains("to database")) {
            return "the MySQL user may not use that database. In config.yml storage, 'database' must be the full name your host's panel shows"
                    + " (it often has a prefix, like s12_name)";
        }
        if (f.contains("access denied")) {
            return "MySQL refused the user or password in config.yml storage";
        }
        if (f.contains("unknown database")) {
            return "there is no MySQL database with the name in config.yml storage: 'database'. Copy the full name from your host's panel";
        }
        if (f.contains("unknownhost") || f.contains("unknown host") || f.contains("connection refused") || f.contains("timed out")
                || f.contains("socket fail") || f.contains("could not connect") || f.contains("connect timed")) {
            return "the MySQL server could not be reached. Check 'host' and 'port' in config.yml storage";
        }
        return "the MySQL database could not be opened (" + failure + ")";
    }

    public static List<Finding> run(PHUWMCCore plugin) {
        List<Finding> out = new ArrayList<>();
        part(out, "the settings files", () -> files(plugin, out));
        part(out, "the storage", () -> storage(plugin, out));
        part(out, "the modules", () -> modules(plugin, out));
        part(out, "the network", () -> network(plugin, out));
        part(out, "the spawn", () -> spawn(plugin, out));
        part(out, "the games", () -> games(plugin, out));
        return out;
    }

    private static void part(List<Finding> out, String name, Runnable check) {
        try {
            check.run();
        } catch (RuntimeException e) {
            out.add(new Finding(Level.TODO, "Could not check " + name + ": " + e, ""));
        }
    }

    private static void files(PHUWMCCore plugin, List<Finding> out) {
        Path folder = plugin.getDataFolder().toPath();
        int read = 0, bad = 0;
        for (Path dir : List.of(folder, folder.resolve("games"))) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            List<Path> files;
            try (Stream<Path> s = Files.list(dir)) {
                files = s.filter(p -> p.getFileName().toString().endsWith(".yml")).sorted().toList();
            } catch (IOException e) {
                continue;
            }
            for (Path file : files) {
                try {
                    String mistake = SharedSettings.mistake(Files.readAllBytes(file));
                    read++;
                    if (mistake != null) {
                        bad++;
                        out.add(new Finding(Level.PROBLEM, folder.relativize(file).toString().replace('\\', '/') + " can't be read: " + mistake,
                                "Fix that line (often a missing quote, a tab, or wrong spaces at the start), then /phuwmc reload."
                                        + " Until then the plugin uses the last version it could read, or its defaults."));
                    }
                } catch (IOException e) {
                    out.add(new Finding(Level.PROBLEM, file.getFileName() + " could not be opened: " + e.getMessage(), ""));
                }
            }
        }
        if (bad == 0) {
            out.add(new Finding(Level.FINE, read + " settings files read without mistakes", ""));
        }
    }

    private static void storage(PHUWMCCore plugin, List<Finding> out) {
        Database db = plugin.database();
        CoreSettings.Storage wanted = plugin.coreSettings().storage();
        if (db == null || !db.isOpen()) {
            out.add(new Finding(Level.PROBLEM, "The database is not open: " + explain(db == null ? null : db.failure(), wanted.mysql()),
                    "Coins, levels, ranks and moderation are off until it opens. Fix it, then restart the server."));
            return;
        }
        out.add(new Finding(Level.FINE, "Storage: " + wanted + (plugin.coreSettings().testServer()
                ? " (a TEST server: its data stays here and never reaches the network)" : ""), ""));
    }

    private static void modules(PHUWMCCore plugin, List<Finding> out) {
        List<String> failed = new ArrayList<>();
        for (Module m : plugin.modules().values()) {
            if (plugin.coreSettings().moduleEnabled(m.id()) && !m.isEnabled()) {
                failed.add(m.id());
            }
        }
        if (!failed.isEmpty()) {
            out.add(new Finding(Level.PROBLEM, "Switched on in config.yml but not running: " + String.join(", ", failed),
                    "The console said why when the server started (look for \"is OFF\"). Fix it and run /phuwmc reload."));
        }
    }

    private static void network(PHUWMCCore plugin, List<Finding> out) {
        NetworkSettings s = plugin.coreSettings().network();
        Network net = plugin.network();
        if (!s.enabled()) {
            return;
        }
        if (net == null || !net.active()) {
            out.add(new Finding(Level.PROBLEM, "The network is switched on in config.yml but is not running",
                    "It needs storage: type: mysql and an open database on every server. Fix that, then restart."));
            return;
        }
        String seen = net.velocityName();
        if (seen != null && !seen.equalsIgnoreCase(s.thisServer())) {
            out.add(new Finding(Level.TODO, "Velocity calls this server \"" + seen + "\"; config.yml network: this-server says \"" + s.thisServer()
                    + "\". Velocity's name is the one used",
                    "Nothing to set. If the server hasn't been restarted since the console first said so, restart it once."));
        } else if (seen == null) {
            out.add(new Finding(Level.TODO, "This server's name in Velocity has not been checked yet (it is read when a player joins through Velocity)", ""));
        }
        for (String other : List.of(s.lobby(), s.games())) {
            if (other.equals(s.thisServer())) {
                continue;
            }
            Network.Status st = net.status(other);
            if (st == null || !st.online()) {
                out.add(new Finding(Level.TODO, "The " + (other.equals(s.lobby()) ? "lobby" : "game") + " server (" + other + ") is not answering",
                        "Fine if it is switched off. If it is running: its config.yml needs the same storage block, network: enabled: true"
                                + " and this-server: " + other + ", then a restart."));
            }
        }
        if (s.lobby().equals(s.games())) {
            out.add(new Finding(Level.PROBLEM, "config.yml network: lobby and games are the same server (" + s.lobby() + ")", "Give each its own name from velocity.toml."));
        }
        SharedSettings shared = plugin.sharedSettings();
        out.add(new Finding(Level.FINE, "Network: this is " + s.thisServer() + (s.isLobby() ? " (the lobby)" : "") + "; shared settings "
                + (shared != null && shared.on() ? "on" : "off"), ""));
    }

    private static void spawn(PHUWMCCore plugin, List<Finding> out) {
        var spawn = plugin.spawn();
        if (spawn == null || !spawn.isEnabled()) {
            return;
        }
        var main = spawn.store().get(com.phuwmc.core.spawn.SpawnStore.MAIN);
        if (main == null) {
            out.add(new Finding(Level.TODO, "No spawn point is set on this server", "Stand where players should arrive and use /setspawn.", "/setspawn"));
        } else if (main.toLocation() == null) {
            out.add(new Finding(Level.PROBLEM, "The spawn point is in a world that isn't loaded here (" + main.world() + ")",
                    "Stand where players should arrive on this server and use /setspawn again."));
        }
    }

    private static void games(PHUWMCCore plugin, List<Finding> out) {
        var games = plugin.minigames();
        NetworkSettings s = plugin.coreSettings().network();
        if (games == null || !games.isEnabled() || !s.runsGames()) {
            return;
        }
        // What a new game server still needs: the hub, the waiting lobby, the podium, an arena for every game.
        for (String[] todo : games.setupTodo()) {
            out.add(new Finding(Level.TODO, todo[0], todo[1], todo[2]));
        }
        int ready = 0;
        List<String[]> unfinished = new ArrayList<>();
        for (var arena : games.arenas().all()) {
            List<String> problems = games.problemsOf(arena);
            if (!arena.enabled()) {
                unfinished.add(new String[]{arena.name() + " (" + arena.game() + ") is switched off", "/minigames enable " + arena.name(),
                        "/minigames enable " + arena.name()});
            } else if (problems.isEmpty()) {
                ready++;
            } else {
                unfinished.add(new String[]{arena.name() + " (" + arena.game() + ") isn't finished: " + problems.get(0)
                        + (problems.size() > 1 ? " (and " + (problems.size() - 1) + " more: /minigames validate " + arena.name() + ")" : ""),
                        "Carry on with the arena guide: /minigames setup " + arena.name(), "/minigames setup " + arena.name()});
            }
        }
        int total = ready + unfinished.size();
        if (total == 0) {
            out.add(new Finding(Level.TODO, "No arenas on this server yet", "Games need at least one arena each: /minigames createarena <game> <name>."));
            return;
        }
        for (int i = 0; i < Math.min(8, unfinished.size()); i++) {
            out.add(new Finding(Level.TODO, "Arena " + unfinished.get(i)[0], unfinished.get(i)[1], unfinished.get(i)[2]));
        }
        if (unfinished.size() > 8) {
            out.add(new Finding(Level.TODO, (unfinished.size() - 8) + " more arenas aren't ready", "/minigames arenas shows them all."));
        }
        out.add(new Finding(ready == 0 ? Level.PROBLEM : Level.FINE, ready + " of " + total + " arenas are ready to play",
                ready == 0 ? "Nano Games can't start until at least one arena is ready." : ""));
    }
}
