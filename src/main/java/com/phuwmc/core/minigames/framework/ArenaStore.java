package com.phuwmc.core.minigames.framework;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Arenas on disk: one file each in plugins/PHUWMC/minigames/arenas/, written by the setup commands. */
public final class ArenaStore {

    private final File folder;
    private final Map<String, Arena> arenas = new TreeMap<>();

    public ArenaStore(File folder) {
        this.folder = folder;
    }

    /** Reads every arena file. Returns what couldn't be read, as messages. */
    public synchronized List<String> load() {
        arenas.clear();
        List<String> problems = new ArrayList<>();
        File[] files = folder.listFiles((dir, n) -> n.endsWith(".yml"));
        if (files == null) {
            return problems;
        }
        for (File f : files) {
            String name = f.getName().substring(0, f.getName().length() - 4);
            try {
                YamlConfiguration y = new YamlConfiguration();
                y.load(f);
                String game = y.getString("game", "");
                if (!Arena.validName(name) || game.isBlank()) {
                    problems.add("minigames/arenas/" + f.getName() + " has no game or a bad name; skipped.");
                    continue;
                }
                Arena a = new Arena(name, game);
                a.enabled(y.getBoolean("enabled", false));
                a.corner1(Pos.read(y.getConfigurationSection("corner1")));
                a.corner2(Pos.read(y.getConfigurationSection("corner2")));
                ConfigurationSection points = y.getConfigurationSection("points");
                if (points != null) {
                    for (String group : points.getKeys(false)) {
                        ConfigurationSection g = points.getConfigurationSection(group);
                        if (g == null) {
                            continue;
                        }
                        for (String number : g.getKeys(false)) {
                            Pos p = Pos.read(g.getConfigurationSection(number));
                            try {
                                if (p != null) {
                                    a.point(group, Integer.parseInt(number), p);
                                }
                            } catch (NumberFormatException e) {
                                problems.add("minigames/arenas/" + f.getName() + ": point " + group + "." + number + " isn't a number; skipped.");
                            }
                        }
                    }
                }
                arenas.put(name.toLowerCase(Locale.ROOT), a);
            } catch (Exception e) {
                problems.add("minigames/arenas/" + f.getName() + " could not be read (" + e.getMessage() + "); skipped.");
            }
        }
        return problems;
    }

    public synchronized Arena get(String name) {
        return name == null ? null : arenas.get(name.toLowerCase(Locale.ROOT));
    }

    public synchronized Collection<Arena> all() {
        return Collections.unmodifiableList(new ArrayList<>(arenas.values()));
    }

    public synchronized List<Arena> of(String game) {
        List<Arena> out = new ArrayList<>();
        for (Arena a : arenas.values()) {
            if (a.game().equalsIgnoreCase(game)) {
                out.add(a);
            }
        }
        return out;
    }

    public synchronized Arena create(String name, String game) throws IOException {
        Arena a = new Arena(name, game);
        arenas.put(name.toLowerCase(Locale.ROOT), a);
        save(a);
        return a;
    }

    public synchronized boolean delete(String name) {
        Arena a = arenas.remove(name.toLowerCase(Locale.ROOT));
        return a != null && (!file(a).exists() || file(a).delete());
    }

    private File file(Arena a) {
        return new File(folder, a.name() + ".yml");
    }

    /** Writes the arena's file (to a temporary file first, so a crash can't leave half a file). */
    public synchronized void save(Arena a) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("A PHUWMC minigames arena. Written by the /minigames setup commands; edit with care."));
        y.set("game", a.game());
        y.set("enabled", a.enabled());
        if (a.corner1() != null) {
            a.corner1().write(y.createSection("corner1"));
        }
        if (a.corner2() != null) {
            a.corner2().write(y.createSection("corner2"));
        }
        for (Map.Entry<String, Map<Integer, Pos>> group : a.allPoints().entrySet()) {
            for (Map.Entry<Integer, Pos> p : group.getValue().entrySet()) {
                p.getValue().write(y.createSection("points." + group.getKey() + "." + p.getKey()));
            }
        }
        folder.mkdirs();
        File tmp = new File(folder, a.name() + ".yml.tmp");
        y.save(tmp);
        java.nio.file.Files.move(tmp.toPath(), file(a).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }
}
