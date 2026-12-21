package com.phuwmc.core.core;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * New settings arrive in a server's own files by themselves. When a new version of the plugin has a
 * setting that a file in plugins/PHUWMC/ doesn't, the setting is written into that file with its
 * comments, next to its neighbours, at its default. Nothing the owner wrote is changed: the lines are
 * only added, the result is read back and compared before it is saved, and the file as it was is kept
 * in backups/settings/.
 * <p>
 * Only settings that are new are added. data/defaults/ holds the plugin's own files as they were in the
 * version this server last ran; what the new version has and that one did not is new. So an entry the
 * owner took out (a rank, a hat, a hub item) never comes back. The first time, with nothing to compare
 * to, only whole top-level settings that are missing are added.
 */
public final class SettingsUpdater {

    private static final char SEP = '\u001F';
    private static final Pattern KEY = Pattern.compile("^( *)(?:\"((?:[^\"\\\\]|\\\\.)*)\"|'((?:[^']|'')*)'|([^\\s#'\"\\-\\[\\]{},&*!|>%@`][^#]*?|-[^\\s#][^#]*?))\\s*:(?:\\s.*|)$");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private SettingsUpdater() {
    }

    /** What happened to one file. text: the file with the new settings (null: nothing to add, or not safely). */
    public record Result(String text, List<String> added, List<String> skipped) {
    }

    /**
     * Adds to {@code user} the settings {@code bundled} has and it doesn't.
     *
     * @param previous the bundled file of the version this server last ran, or null the first time
     */
    public static Result update(String user, String bundled, String previous) {
        List<String> added = new ArrayList<>(), skipped = new ArrayList<>();
        YamlConfiguration userY = parse(user), bundledY = parse(bundled);
        if (userY == null || bundledY == null) {
            return new Result(null, added, skipped);
        }
        Set<String> fresh = null;
        if (previous != null) {
            YamlConfiguration previousY = parse(previous);
            if (previousY != null) {
                fresh = new LinkedHashSet<>(bundledY.getKeys(true));
                fresh.removeAll(previousY.getKeys(true));
                if (fresh.isEmpty()) {
                    return new Result(null, added, skipped);
                }
            }
        }
        List<String> lines = new ArrayList<>(Arrays.asList(user.replace("\r\n", "\n").split("\n", -1)));
        List<String> source = new ArrayList<>(Arrays.asList(bundled.replace("\r\n", "\n").split("\n", -1)));
        for (String path : bundledY.getKeys(true)) {
            int cut = path.lastIndexOf(SEP);
            String parent = cut < 0 ? "" : path.substring(0, cut);
            if (userY.isSet(path) || (cut >= 0 && !userY.isConfigurationSection(parent)) || has(added, path)) {
                continue;
            }
            if (fresh == null ? cut >= 0 : !fresh.contains(path)) {
                continue;
            }
            if (path.equals("applied-upgrades")) {
                continue; // the file's own record of what was done to it: never a default
            }
            if (insert(lines, source, bundledY, path)) {
                added.add(path);
            } else {
                skipped.add(show(path));
            }
        }
        if (added.isEmpty()) {
            return new Result(null, added, skipped);
        }
        String text = String.join("\n", lines);
        YamlConfiguration after = parse(text);
        if (after == null || !unchanged(userY, after) || !carries(after, bundledY, added)) {
            // Never save a file that doesn't read back exactly as intended.
            List<String> all = new ArrayList<>(skipped);
            added.forEach(p -> all.add(show(p)));
            return new Result(null, List.of(), all);
        }
        List<String> names = new ArrayList<>();
        added.forEach(p -> names.add(show(p)));
        return new Result(text, names, skipped);
    }

    private static boolean has(List<String> added, String path) {
        for (String a : added) {
            if (path.startsWith(a + SEP)) {
                return true;
            }
        }
        return false;
    }

    private static String show(String path) {
        return path.replace(SEP, '.');
    }

    static YamlConfiguration parse(String text) {
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator(SEP);
        try {
            y.loadFromString(text);
            return y;
        } catch (InvalidConfigurationException e) {
            return null;
        }
    }

    /** Everything the owner's file said, it still says. */
    private static boolean unchanged(YamlConfiguration before, YamlConfiguration after) {
        for (String key : before.getKeys(true)) {
            if (before.isConfigurationSection(key)) {
                if (!after.isConfigurationSection(key)) {
                    return false;
                }
            } else if (!Objects.equals(before.get(key), after.get(key))) {
                return false;
            }
        }
        return true;
    }

    /** Every added setting is there, with the plugin's default. */
    private static boolean carries(YamlConfiguration after, YamlConfiguration bundled, List<String> added) {
        for (String path : added) {
            if (!after.isSet(path)) {
                return false;
            }
            if (bundled.isConfigurationSection(path)) {
                ConfigurationSection s = bundled.getConfigurationSection(path);
                for (String key : s.getKeys(true)) {
                    String full = path + SEP + key;
                    if (!bundled.isConfigurationSection(full) && !Objects.equals(bundled.get(full), after.get(full))) {
                        return false;
                    }
                }
            } else if (!Objects.equals(bundled.get(path), after.get(path))) {
                return false;
            }
        }
        return true;
    }

    // ---- The text ---------------------------------------------------------------------------

    /** A stretch of lines holding the direct settings of one section: [from, to), each at {@code indent} spaces. */
    private record Block(int from, int to, int indent) {
    }

    private static boolean insert(List<String> lines, List<String> source, YamlConfiguration bundledY, String path) {
        String[] parts = path.split(String.valueOf(SEP));
        String name = parts[parts.length - 1];
        String[] parentParts = Arrays.copyOf(parts, parts.length - 1);
        Block from = section(source, parentParts);
        Block into = section(lines, parentParts);
        if (from == null || into == null) {
            return false;
        }
        int key = find(source, from, name);
        if (key < 0) {
            return false;
        }
        int start = key;
        while (start > from.from() && comment(source.get(start - 1)) && indent(source.get(start - 1)) == from.indent()) {
            start--;
        }
        int end = end(source, key, from.to());
        List<String> block = new ArrayList<>();
        int shift = into.indent() - from.indent();
        for (String line : source.subList(start, end)) {
            block.add(line.isBlank() ? "" : shift >= 0 ? " ".repeat(shift) + line : line.substring(Math.min(-shift, indent(line))));
        }
        // Where: after the nearest setting above it that this file has, else before the nearest one below.
        String parentPath = String.join(String.valueOf(SEP), parentParts);
        ConfigurationSection siblings = parentParts.length == 0 ? bundledY : bundledY.getConfigurationSection(parentPath);
        List<String> order = siblings == null ? List.of() : new ArrayList<>(siblings.getKeys(false));
        int me = order.indexOf(name);
        int at = -1;
        for (int i = me - 1; i >= 0 && at < 0; i--) {
            int there = find(lines, into, order.get(i));
            if (there >= 0) {
                at = end(lines, there, into.to());
            }
        }
        for (int i = me + 1; i < order.size() && at < 0 && me >= 0; i++) {
            int there = find(lines, into, order.get(i));
            if (there >= 0) {
                at = there;
                while (at > into.from() && comment(lines.get(at - 1)) && indent(lines.get(at - 1)) == into.indent()) {
                    at--;
                }
            }
        }
        if (at < 0) {
            at = into.to();
            while (at > into.from() && lines.get(at - 1).isBlank()) {
                at--;
            }
        }
        if (into.indent() == 0) {
            // Top-level settings stand apart from their neighbours.
            if (at < lines.size() && !lines.get(at).isBlank()) {
                block.add("");
            }
            if (at > 0 && !lines.get(at - 1).isBlank()) {
                block.add(0, "");
            }
        }
        lines.addAll(at, block);
        return true;
    }

    /** The lines of a section's own settings, or null when it isn't written in the plain block style. */
    private static Block section(List<String> lines, String[] path) {
        Block block = top(lines);
        for (String part : path) {
            if (block == null) {
                return null;
            }
            int key = find(lines, block, part);
            if (key < 0) {
                return null;
            }
            if (lines.get(key).trim().endsWith(": {}")) {
                // An empty section, as Bukkit writes one: it becomes a plain "name:" that lines can go under.
                String line = lines.get(key);
                lines.set(key, line.substring(0, line.lastIndexOf(": {}") + 1));
            }
            if (!valueless(lines.get(key))) {
                return null; // {a: 1} on one line: there is no line to add to
            }
            int to = end(lines, key, block.to());
            int child = -1;
            for (int i = key + 1; i < to; i++) {
                if (!lines.get(i).isBlank() && !comment(lines.get(i))) {
                    child = indent(lines.get(i));
                    break;
                }
            }
            int own = indent(lines.get(key));
            if (child >= 0 && child <= own) {
                return null;
            }
            block = new Block(key + 1, to, child < 0 ? own + 2 : child);
        }
        return block;
    }

    private static boolean valueless(String line) {
        Matcher m = KEY.matcher(line);
        if (!m.matches()) {
            return false;
        }
        String rest = line.substring(line.indexOf(':', m.end(1)) + 1).trim();
        return rest.isEmpty() || rest.startsWith("#");
    }

    private static Block top(List<String> lines) {
        // A file with no settings at all, as Bukkit writes one.
        lines.removeIf(line -> line.trim().equals("{}"));
        for (String line : lines) {
            if (!line.isBlank() && !comment(line)) {
                return indent(line) == 0 ? new Block(0, lines.size(), 0) : null;
            }
        }
        return new Block(0, lines.size(), 0);
    }

    /** The line of a setting among a section's own settings, or -1. */
    private static int find(List<String> lines, Block block, String name) {
        for (int i = block.from(); i < block.to(); i++) {
            String line = lines.get(i);
            if (line.isBlank() || comment(line) || indent(line) != block.indent()) {
                continue;
            }
            Matcher m = KEY.matcher(line);
            if (!m.matches()) {
                continue;
            }
            String key = m.group(2) != null ? m.group(2).replace("\\\"", "\"").replace("\\\\", "\\")
                    : m.group(3) != null ? m.group(3).replace("''", "'") : m.group(4).trim();
            if (key.equals(name)) {
                return i;
            }
        }
        return -1;
    }

    /** One past the last line of the setting that starts at {@code key}: its value, without the next setting's comments. */
    private static int end(List<String> lines, int key, int limit) {
        int own = indent(lines.get(key));
        boolean list = valueless(lines.get(key));
        int j = key + 1;
        while (j < limit) {
            String line = lines.get(j);
            if (!line.isBlank() && !comment(line)) {
                int in = indent(line);
                if (in < own || (in == own && !(list && line.trim().startsWith("-")))) {
                    break;
                }
            }
            j++;
        }
        while (j > key + 1 && (lines.get(j - 1).isBlank() || (comment(lines.get(j - 1)) && indent(lines.get(j - 1)) <= own))) {
            j--;
        }
        return j;
    }

    private static boolean comment(String line) {
        return line.trim().startsWith("#");
    }

    private static int indent(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') {
            n++;
        }
        return n;
    }

    // ---- The files --------------------------------------------------------------------------

    /**
     * At startup, before anything reads the files: adds what's new to each of the server's files.
     *
     * @param bundled gives the plugin's own copy of a file ("chat.yml", "games/sumo.yml"), or null
     */
    public static void run(Path folder, Function<String, String> bundled, Logger log) {
        Path defaults = folder.resolve("data").resolve("defaults");
        for (String name : BundledConfigs.FILES) {
            String path = GameFiles.path(name);
            String now = bundled.apply(path);
            if (now == null) {
                continue;
            }
            Path file = folder.resolve(path), kept = defaults.resolve(path);
            try {
                String previous = Files.isRegularFile(kept) ? Files.readString(kept, StandardCharsets.UTF_8) : null;
                if (now.equals(previous)) {
                    continue;
                }
                if (Files.isRegularFile(file)) {
                    String user = Files.readString(file, StandardCharsets.UTF_8);
                    Result r = update(user, now, previous);
                    if (r.text() != null) {
                        Path backups = folder.resolve("backups").resolve("settings");
                        Files.createDirectories(backups);
                        Files.writeString(backups.resolve(path.replace('/', '_') + "." + LocalDateTime.now().format(STAMP)), user, StandardCharsets.UTF_8);
                        AsyncWriter.atomicWrite(file, r.text());
                        log.info("[Settings] " + path + ": added " + r.added().size() + " new setting(s) with their defaults: " + String.join(", ", r.added())
                                + ". Your own lines are untouched; the file as it was is in backups/settings/.");
                    }
                    if (!r.skipped().isEmpty()) {
                        log.info("[Settings] " + path + ": new setting(s) not written into the file (they work at their defaults): " + String.join(", ", r.skipped()));
                    }
                }
                Files.createDirectories(kept.getParent());
                AsyncWriter.atomicWrite(kept, now);
            } catch (IOException | RuntimeException e) {
                log.warning("[Settings] Could not look for new settings in " + path + ": " + e);
            }
        }
    }
}
