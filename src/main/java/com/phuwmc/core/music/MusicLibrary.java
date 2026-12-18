package com.phuwmc.core.music;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The songs in plugins/PHUWMC/music/: every .nbs file there (and in folders inside it), read once
 * at start and on /music reload. A song's id is its file name without .nbs, in small letters, with
 * spaces as _ ("Blue Monday.nbs" is blue_monday).
 */
public final class MusicLibrary {

    /** A file that could not be read, and why. */
    public record Problem(String file, String reason) {
    }

    private volatile Map<String, NbsSong> songs = Map.of();
    private volatile List<Problem> problems = List.of();

    public static String idOf(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT).trim();
        if (name.endsWith(".nbs")) {
            name = name.substring(0, name.length() - 4);
        }
        return name.replaceAll("[\\s-]+", "_").replaceAll("[^a-z0-9_.()']", "").replaceAll("_+", "_");
    }

    /** Reads every .nbs file in the folder. */
    public void load(File folder) {
        Map<String, NbsSong> found = new TreeMap<>();
        List<Problem> bad = new ArrayList<>();
        List<File> files = new ArrayList<>();
        collect(folder, files, 0);
        files.sort((a, b) -> a.getPath().compareToIgnoreCase(b.getPath()));
        for (File f : files) {
            String id = idOf(f.getName());
            if (found.containsKey(id)) {
                bad.add(new Problem(f.getName(), "another file has the same name (" + id + "), so this one is left out. Rename one of them."));
                continue;
            }
            try {
                found.put(id, NbsSong.read(id, Files.readAllBytes(f.toPath())));
            } catch (NbsSong.Bad e) {
                bad.add(new Problem(f.getName(), e.getMessage()));
            } catch (IOException e) {
                bad.add(new Problem(f.getName(), "it could not be read: " + e.getMessage()));
            }
        }
        songs = Collections.unmodifiableMap(found);
        problems = List.copyOf(bad);
    }

    private static void collect(File dir, List<File> out, int depth) {
        File[] list = dir.listFiles();
        if (list == null || depth > 3) {
            return;
        }
        for (File f : list) {
            if (f.isDirectory()) {
                collect(f, out, depth + 1);
            } else if (f.getName().toLowerCase(Locale.ROOT).endsWith(".nbs")) {
                out.add(f);
            }
        }
    }

    /** A song by id, or by what someone typed (any case, spaces, with or without .nbs). */
    public NbsSong get(String name) {
        if (name == null) {
            return null;
        }
        return songs.get(idOf(name));
    }

    public Map<String, NbsSong> songs() {
        return songs;
    }

    public List<Problem> problems() {
        return problems;
    }

    /** For tests: songs added straight in. */
    void put(Map<String, NbsSong> all) {
        songs = Map.copyOf(all);
    }
}
