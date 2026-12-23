package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.network.Network;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

/**
 * Updates asked for in the Network Studio. This server downloads the version from PHUWMC's own releases (never
 * from an address it is sent), checks the file against the fingerprint the Studio read there, and leaves it in
 * plugins/update. Paper puts it in place the next time the server starts; nothing changes until then.
 */
public final class Updates {

    static final String RELEASES = "https://github.com/phuwmc/PHUWMC/releases/download/";
    private static final Pattern VERSION = Pattern.compile("\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}");
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");
    private static final long MOST_BYTES = 60L * 1024 * 1024;

    /** What the Studio asked for: "version:sha256". */
    public record Wanted(String version, String hash) {
        /** Null when it isn't exactly that. */
        public static Wanted parse(String data) {
            String[] parts = data == null ? new String[0] : data.split(":", -1);
            return parts.length == 2 && VERSION.matcher(parts[0]).matches() && HASH.matcher(parts[1]).matches() ? new Wanted(parts[0], parts[1]) : null;
        }
    }

    private final PHUWMCCore plugin;
    /** "", downloading, ready or failed; and the version or the reason. */
    private volatile String state = "", detail = "";

    public Updates(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    public void start(Network network) {
        network.on("update", e -> {
            Wanted wanted = Wanted.parse(e.data());
            if (wanted == null || !e.origin().equals("studio")) {
                return;
            }
            fetch(wanted);
        });
        network.statusPart("update", () -> Map.of("state", state, "detail", detail));
        String waiting = waiting(folder());
        if (waiting != null) {
            state = "ready";
            detail = waiting;
        }
    }

    private Path folder() {
        return plugin.getServer().getUpdateFolderFile().toPath();
    }

    /** -1, 0 or 1: whether version a is older than, the same as or newer than b. Letters after the numbers don't count. */
    public static int compare(String a, String b) {
        String[] x = a.split("[.-]"), y = b.split("[.-]");
        for (int i = 0; i < 3; i++) {
            int d = Integer.compare(number(x, i), number(y, i));
            if (d != 0) {
                return d;
            }
        }
        return 0;
    }

    private static int number(String[] parts, int i) {
        try {
            return i < parts.length ? Integer.parseInt(parts[i]) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void fetch(Wanted wanted) {
        String mine = plugin.getPluginMeta().getVersion();
        if (compare(wanted.version(), mine) <= 0) {
            state = compare(wanted.version(), mine) == 0 ? "" : "failed";
            detail = state.isEmpty() ? "" : wanted.version() + " is older than " + mine + ", which this server runs";
            return;
        }
        if (state.equals("downloading") || state.equals("ready") && detail.equals(wanted.version())) {
            return;
        }
        state = "downloading";
        detail = wanted.version();
        plugin.getLogger().info("[Update] The Network Studio asked for PHUWMC " + wanted.version() + ". Downloading it...");
        Path folder = folder();
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                download(wanted, folder);
                state = "ready";
                plugin.getLogger().info("[Update] PHUWMC " + wanted.version() + " is downloaded and checked. It is put in place the next time this server starts.");
            } catch (IOException | RuntimeException e) {
                detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                state = "failed";
                plugin.getLogger().warning("[Update] PHUWMC " + wanted.version() + " could not be downloaded: " + detail + ". Nothing was changed.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static void download(Wanted wanted, Path folder) throws IOException, InterruptedException {
        // The address is fixed; only an automatic test, which has no release to download, starts the server with another.
        String base = System.getProperty("phuwmc.releases", RELEASES);
        URI from = URI.create(base + "v" + wanted.version() + "/phuwmc-core-" + wanted.version() + ".jar");
        Files.createDirectories(folder);
        // Not a .jar until it has been checked, so a server stopped half way never loads it.
        Path part = folder.resolve("phuwmc-download.part");
        try (HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build()) {
            HttpResponse<InputStream> r = http.send(HttpRequest.newBuilder(from).timeout(Duration.ofMinutes(3)).build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = r.body()) {
                if (r.statusCode() != 200) {
                    throw new IOException("the download page answered " + r.statusCode());
                }
                try (var out = Files.newOutputStream(part)) {
                    byte[] buffer = new byte[65536];
                    long total = 0;
                    for (int n; (n = in.read(buffer)) > 0; ) {
                        total += n;
                        if (total > MOST_BYTES) {
                            throw new IOException("the file is far too big");
                        }
                        out.write(buffer, 0, n);
                    }
                }
            }
            if (!sha256(part).equals(wanted.hash())) {
                throw new IOException("the file is not the one that was released (its fingerprint is different)");
            }
            String[] is = nameAndVersion(part);
            if (is == null || !is[0].equals("PHUWMC") || !is[1].equals(wanted.version())) {
                throw new IOException("the file is not PHUWMC " + wanted.version());
            }
            // An update that was still waiting is replaced by this one.
            try (DirectoryStream<Path> old = Files.newDirectoryStream(folder, "phuwmc-core-*.jar")) {
                for (Path p : old) {
                    Files.delete(p);
                }
            }
            Files.move(part, folder.resolve("phuwmc-core-" + wanted.version() + ".jar"), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) > 0; ) {
                md.update(buffer, 0, n);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** The name and version a plugin jar gives itself, or null if it is not one. */
    static String[] nameAndVersion(Path jar) {
        try (JarFile f = new JarFile(jar.toFile())) {
            var entry = f.getJarEntry("paper-plugin.yml") != null ? f.getJarEntry("paper-plugin.yml") : f.getJarEntry("plugin.yml");
            if (entry == null) {
                return null;
            }
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(new InputStreamReader(f.getInputStream(entry), StandardCharsets.UTF_8));
            return new String[]{yml.getString("name", ""), yml.getString("version", "")};
        } catch (IOException e) {
            return null;
        }
    }

    /** The version of an update that is waiting in the folder, or null. */
    static String waiting(Path folder) {
        if (!Files.isDirectory(folder)) {
            return null;
        }
        try (DirectoryStream<Path> jars = Files.newDirectoryStream(folder, "phuwmc-core-*.jar")) {
            for (Path p : jars) {
                String[] is = nameAndVersion(p);
                if (is != null && is[0].equals("PHUWMC")) {
                    return is[1];
                }
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }
}
