package com.phuwmc.core.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Small repairs to the files in plugins/PHUWMC that were made by an older version, done at
 * start before anything reads them. Each one only changes a file that still has the old
 * thing in it, so running them at every start costs nothing and changes nothing twice.
 */
public final class ConfigCleanup {

    private static final Pattern OLD_COIN = Pattern.compile("(?<![A-Za-z0-9_])icon_coin_gold(?![A-Za-z0-9_])");

    private ConfigCleanup() {
    }

    public static void run(Path folder, Logger log) {
        if (!Files.isDirectory(folder)) {
            return;
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> top = Files.list(folder)) {
            top.filter(p -> p.getFileName().toString().endsWith(".yml")).forEach(files::add);
        } catch (IOException e) {
            return;
        }
        for (Path file : files) {
            String name = file.getFileName().toString();
            try {
                String before = Files.readString(file, StandardCharsets.UTF_8);
                String after = before;
                // glyphs.yml lists the symbol each name falls back to: both names stay defined there.
                if (!name.equals("glyphs.yml")) {
                    after = coinGlyph(after);
                }
                if (name.equals("hud.yml")) {
                    after = withoutHotbarHud(after);
                }
                if (name.equals("menus.yml")) {
                    after = withoutHotbarButton(after);
                }
                if (!after.equals(before)) {
                    AsyncWriter.atomicWrite(file, after);
                    log.info(name + ": updated for this version (the coin is :coin_gold: everywhere; the hotbar HUD is gone).");
                }
            } catch (Exception e) {
                log.warning("Could not update " + name + " for this version (" + e.getMessage() + "). It is used as it is.");
            }
        }
    }

    /** Every icon_coin_gold becomes coin_gold; names that only contain it (my_icon_coin_gold_2) are left alone. */
    static String coinGlyph(String text) {
        return OLD_COIN.matcher(text).replaceAll("coin_gold");
    }

    /** hud.yml without its hotbar-hud section and the comment block above it. */
    static String withoutHotbarHud(String text) {
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        int key = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith("hotbar-hud:")) {
                key = i;
                break;
            }
        }
        if (key < 0) {
            return text;
        }
        int from = key;
        while (from > 0 && lines.get(from - 1).startsWith("#")) {
            from--;
        }
        int to = key + 1;
        while (to < lines.size() && !topLevelKey(lines.get(to))) {
            to++;
        }
        // Comments right above the next key belong to that key.
        while (to > key + 1 && to < lines.size() && lines.get(to - 1).startsWith("#")) {
            to--;
        }
        List<String> out = new ArrayList<>(lines.subList(0, from));
        while (!out.isEmpty() && out.get(out.size() - 1).isBlank()) {
            out.remove(out.size() - 1);
        }
        if (to < lines.size()) {
            out.add("");
            out.addAll(lines.subList(to, lines.size()));
        } else {
            out.add("");
        }
        return String.join("\n", out);
    }

    private static boolean topLevelKey(String line) {
        return !line.isEmpty() && !Character.isWhitespace(line.charAt(0)) && line.charAt(0) != '#' && line.contains(":");
    }

    /** menus.yml without the Settings button that switched the hotbar HUD. */
    static String withoutHotbarButton(String text) {
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!line.strip().endsWith(":") || line.isBlank()) {
                continue;
            }
            int indent = indent(line);
            int end = i + 1;
            boolean hotbar = false;
            while (end < lines.size() && (lines.get(end).isBlank() || indent(lines.get(end)) > indent)) {
                String l = lines.get(end);
                // Only the button itself: its click line is a direct child of it.
                if (l.contains("run hud hotbar") && indent(l) == indent + 2) {
                    hotbar = true;
                }
                end++;
            }
            if (hotbar && indent > 0) {
                while (end > i + 1 && lines.get(end - 1).isBlank()) {
                    end--;
                }
                lines.subList(i, end).clear();
                return String.join("\n", lines);
            }
        }
        return text;
    }

    private static int indent(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') {
            n++;
        }
        return n;
    }
}
