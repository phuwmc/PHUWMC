package com.phuwmc.studio;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** The rules for publishing a settings file, kept free of the database and the web so they can be tested alone. */
public final class Publishing {

    /** Larger than any settings file the Core ships; a bigger upload is a mistake or an attack. */
    public static final int MAX_BYTES = 1024 * 1024;

    /** How long a server may stay silent before the Studio stops calling it online. Servers write every 3 seconds. */
    public static final long ONLINE_WITHIN_MS = 15_000L;

    private Publishing() {
    }

    /** The same fingerprint the Core uses for a settings file (SharedSettings.hash). */
    public static String hash(byte[] content) {
        try {
            StringBuilder sb = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(content)) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A settings file's path inside plugins/PHUWMC, as the Core stores it: forward slashes, .yml, nothing clever. */
    public static boolean validPath(String path) {
        return path != null && path.length() <= 200 && path.matches("[a-z0-9][a-z0-9._-]*(/[a-z0-9][a-z0-9._-]*)*\\.yml")
                && !path.contains("..") && !path.equals("config.yml");
    }

    /** What is wrong with the file, in one line, or null when it can be published. */
    public static String mistake(String content) {
        if (content == null || content.isBlank()) {
            return "the file is empty";
        }
        if (content.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return "the file is larger than 1 MB";
        }
        try {
            Object root = new Yaml(new SafeConstructor(new LoaderOptions())).load(content);
            if (root != null && !(root instanceof java.util.Map)) {
                return "the file must be a list of settings (name: value), not a single value";
            }
            return null;
        } catch (RuntimeException e) {
            String m = e.getMessage() == null ? "not valid YAML" : e.getMessage().strip();
            return m.lines().findFirst().orElse(m);
        }
    }

    /** Whether a server's "settings-hash" event (path=hash;path=hash) says it now runs this version of this file. */
    public static boolean reports(String data, String path, String hash) {
        if (data == null || path == null || hash == null) {
            return false;
        }
        for (String part : data.split(";")) {
            int eq = part.lastIndexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(path) && part.substring(eq + 1).equals(hash)) {
                return true;
            }
        }
        return false;
    }

    /** What the Studio shows for one server after a publish. It never says applied on its own say-so. */
    public static String state(boolean applied, long lastSeenAgoMs) {
        if (applied) {
            return "applied";
        }
        return lastSeenAgoMs <= ONLINE_WITHIN_MS ? "waiting" : "pending-offline";
    }
}
