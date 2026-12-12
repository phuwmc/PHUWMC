package com.phuwmc.core.resourcepack;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * BetterModel's generated resource pack, read so PHUWMC can put its files into the pack it
 * serves (phuwmcpack.zip): players then get one pack with the animated models in it.
 *
 * <p>BetterModel (free, MIT) writes its pack to plugins/&lt;build-folder-location&gt;.zip, or to that
 * folder with pack-type: folder (its config.yml; the default is plugins/BetterModel/build.zip).
 * It never sends a pack to players itself. This class only reads files: no BetterModel code or
 * API is used, so a BetterModel update can't break PHUWMC. It is found again whenever it changes
 * (BetterModel rebuilds it on start and on /bettermodel reload).
 *
 * <p>Only files under assets/ are taken. Its pack.mcmeta and pack.png are left out (the owner's
 * pack has its own). Files that already exist in the owner's pack or in PHUWMC's own additions are
 * kept as they are, and reported, so nothing that works today is replaced.
 */
final class BetterModelPack {

    /** What was found, for logs and /resourcepack check. */
    record State(String summary, boolean ok, Path source, int files) {
    }

    private final Path pluginsFolder;
    private volatile Map<String, byte[]> files = Map.of();
    private volatile State state = new State("not installed", false, null, 0);
    /** The pack's size and time when it was last read, and the one seen on the last check. */
    private String readStamp = null;
    private String seenStamp = null;
    /** Files left out on the last merge because the owner's pack or PHUWMC already has them. */
    private volatile List<String> skipped = List.of();

    BetterModelPack(Path pluginsFolder) {
        this.pluginsFolder = pluginsFolder;
    }

    /** BetterModel's files for the served pack (path inside the pack, bytes). */
    Map<String, byte[]> files() {
        return files;
    }

    State state() {
        return state;
    }

    List<String> skipped() {
        return skipped;
    }

    void skipped(List<String> paths) {
        skipped = List.copyOf(paths);
    }

    /** Where BetterModel writes its pack now, from its config.yml (null: pack-type none). */
    Path location() {
        Path config = pluginsFolder.resolve("BetterModel").resolve("config.yml");
        String type = "zip";
        String folder = "BetterModel/build";
        if (Files.isRegularFile(config)) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(config.toFile());
            type = yaml.getString("pack-type", type).trim().toLowerCase(java.util.Locale.ROOT);
            folder = yaml.getString("build-folder-location", folder).trim();
        }
        if (type.equals("none") || folder.isEmpty()) {
            return null;
        }
        // BetterModel resolves it against the plugins folder (its data folder's parent).
        Path base = pluginsFolder.resolve(folder).normalize();
        return type.equals("folder") ? base : base.resolveSibling(base.getFileName() + ".zip");
    }

    /**
     * Checks BetterModel's pack and reads it when it changed. A new file is read only once it
     * looks the same on two checks in a row, so a pack BetterModel is still writing isn't taken half
     * done.
     *
     * @param installed whether the BetterModel plugin is on the server
     * @param now read a changed pack straight away (at start, when nothing is merged yet)
     * @return true when the files to merge changed
     */
    boolean refresh(boolean installed, boolean now) {
        if (!installed) {
            boolean had = !files.isEmpty();
            files = Map.of();
            readStamp = seenStamp = null;
            state = new State("not installed", false, null, 0);
            return had;
        }
        Path at = location();
        if (at == null) {
            boolean had = !files.isEmpty();
            files = Map.of();
            readStamp = seenStamp = null;
            state = new State("BetterModel's pack-type is none, so it makes no pack to add (set pack-type: zip in plugins/BetterModel/config.yml)", false, null, 0);
            return had;
        }
        String stamp = stamp(at);
        if (stamp == null) {
            boolean had = !files.isEmpty();
            files = Map.of();
            readStamp = seenStamp = null;
            state = new State("installed, but it hasn't made its pack yet (" + shown(at) + ")", false, at, 0);
            return had;
        }
        if (stamp.equals(readStamp)) {
            return false;
        }
        if (!now && !stamp.equals(seenStamp)) {
            seenStamp = stamp; // changed since the last look: wait one more check
            return false;
        }
        try {
            Map<String, byte[]> next = new LinkedHashMap<>();
            int[] outside = {0};
            if (Files.isDirectory(at)) {
                readFolder(at, next, outside);
            } else {
                readZip(Files.readAllBytes(at), next, outside);
            }
            readStamp = seenStamp = stamp;
            boolean changed = !sameFiles(files, next);
            files = Map.copyOf(next);
            state = new State(next.size() + " file(s) from " + shown(at)
                    + (outside[0] > 0 ? " (" + outside[0] + " outside assets/ left out, e.g. version overlays)" : ""), true, at, next.size());
            return changed;
        } catch (IOException | RuntimeException e) {
            // Usually BetterModel is still writing it; the next check tries again.
            seenStamp = null;
            state = new State("could not read " + shown(at) + " yet (" + e.getMessage() + "); trying again", false, at, files.size());
            return false;
        }
    }

    private String shown(Path at) {
        return "plugins/" + pluginsFolder.relativize(at).toString().replace('\\', '/');
    }

    private static String stamp(Path at) {
        try {
            if (Files.isRegularFile(at)) {
                return Files.size(at) + "@" + Files.getLastModifiedTime(at).toMillis();
            }
            if (Files.isDirectory(at)) {
                long[] acc = {0, 0, 0};
                try (Stream<Path> walk = Files.walk(at)) {
                    walk.filter(Files::isRegularFile).forEach(p -> {
                        try {
                            acc[0]++;
                            acc[1] += Files.size(p);
                            acc[2] = Math.max(acc[2], Files.getLastModifiedTime(p).toMillis());
                        } catch (IOException ignored) {
                            // counted next time
                        }
                    });
                }
                return acc[0] == 0 ? null : acc[0] + "/" + acc[1] + "@" + acc[2];
            }
        } catch (IOException ignored) {
            // treated as missing
        }
        return null;
    }

    /** Keeps entries under assets/ with safe names. */
    private static boolean take(String name, int[] outside) {
        if (name.isEmpty() || name.endsWith("/") || name.contains("..") || name.startsWith("/") || name.contains("\\")) {
            return false;
        }
        if (name.equals("pack.mcmeta") || name.equals("pack.png")) {
            return false;
        }
        if (!name.startsWith("assets/")) {
            outside[0]++;
            return false;
        }
        return true;
    }

    static void readZip(byte[] zip, Map<String, byte[]> out, int[] outside) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            int count = 0;
            while ((e = in.getNextEntry()) != null) {
                if (++count > 50_000) {
                    throw new IOException("more than 50,000 files");
                }
                if (!e.isDirectory() && take(e.getName(), outside)) {
                    out.put(e.getName(), in.readAllBytes());
                }
            }
            if (count == 0) {
                throw new IOException("empty or not a ZIP");
            }
        }
    }

    private static void readFolder(Path root, Map<String, byte[]> out, int[] outside) throws IOException {
        List<Path> all = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile).forEach(all::add);
        }
        for (Path p : all) {
            String name = root.relativize(p).toString().replace('\\', '/');
            if (take(name, outside)) {
                out.put(name, Files.readAllBytes(p));
            }
        }
    }

    private static boolean sameFiles(Map<String, byte[]> a, Map<String, byte[]> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (var e : a.entrySet()) {
            byte[] other = b.get(e.getKey());
            if (other == null || !java.util.Arrays.equals(e.getValue(), other)) {
                return false;
            }
        }
        return true;
    }
}
