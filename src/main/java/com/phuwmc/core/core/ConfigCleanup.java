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
                // glyphs.yml (gone since 3.0) is left as it was; nothing reads it any more.
                if (!name.equals("glyphs.yml")) {
                    after = noPack(coinGlyph(after));
                }
                if (name.equals("hud.yml")) {
                    after = withoutHotbarHud(after);
                }
                if (name.equals("menus.yml")) {
                    after = withoutHotbarButton(after);
                }
                if (!after.equals(before)) {
                    AsyncWriter.atomicWrite(file, after);
                    log.info(name + ": updated for this version (resource pack symbols became plain ones; the hotbar HUD is gone).");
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

    /** Old forms that only existed to colour a pack texture, checked before the single names. */
    private static final String[][] NO_PACK_FORMS = {
            {"<white>:check:</white>", "<green>✔</green>"},
            {"<white>:coin_gold:</white>", "<gold>⛃</gold>"},
            {"<white>:bt:</white>", "Build Team"},
            {"<white>:beta:</white>", "Beta Tester"},
            {":lightbulb:<bold></bold>", ":lightbulb:"},
            {"%logo_hud%", "<primary><bold>Nano Games"},
            {"%logo%", ""},
            {"phuwmc_music:levelup", "minecraft:entity.player.levelup"},
    };

    /** Resource pack glyph names (before 3.0) and the plain symbol each one became. */
    private static final java.util.Map<String, String> NO_PACK_SYMBOLS = java.util.Map.ofEntries(
            java.util.Map.entry("check", "<green>✔</green>"), java.util.Map.entry("coin_gold", "<gold>⛃</gold>"),
            java.util.Map.entry("star_gold", "<gold>⭐</gold>"), java.util.Map.entry("info", "<aqua>ℹ</aqua>"),
            java.util.Map.entry("dot_green", "<green>+</green>"), java.util.Map.entry("dot_red", "<red>-</red>"),
            java.util.Map.entry("icon_grave", "☠"), java.util.Map.entry("skull", "☠"), java.util.Map.entry("icon_sword", "⚔"),
            java.util.Map.entry("icon_pool", "<aqua>≈</aqua>"), java.util.Map.entry("icon_home", "⌂"),
            java.util.Map.entry("lightbulb", "<yellow>✦</yellow>"), java.util.Map.entry("globe", "<green>●</green>"),
            java.util.Map.entry("contract", "<yellow>✎</yellow>"), java.util.Map.entry("at_sign", "<gray>@</gray>"),
            java.util.Map.entry("crown_gold", "<gold>♔</gold>"), java.util.Map.entry("clock", "<yellow>⌚</yellow>"),
            java.util.Map.entry("users", "<green>☺</green>"), java.util.Map.entry("star", "★"),
            java.util.Map.entry("admin", "Admin"), java.util.Map.entry("mod", "Mod"), java.util.Map.entry("patron", "Patron"),
            java.util.Map.entry("bt", "Build Team"), java.util.Map.entry("beta", "Beta Tester"));
    private static final Pattern SHORTCODE = Pattern.compile(":([a-z_]+):");

    /**
     * Since 3.0 there is no resource pack: the glyph names PHUWMC used (:check:, :coin_gold:, the rank
     * tags...) become plain symbols. Comment lines are left alone, and so are names it doesn't know.
     */
    static String noPack(String text) {
        if (text.indexOf(':') < 0 && !text.contains("%logo")) {
            return text;
        }
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.stripLeading().startsWith("#")) {
                continue;
            }
            for (String[] form : NO_PACK_FORMS) {
                line = line.replace(form[0], form[1]);
            }
            java.util.regex.Matcher m = SHORTCODE.matcher(line);
            StringBuilder out = new StringBuilder();
            while (m.find()) {
                String symbol = NO_PACK_SYMBOLS.get(m.group(1));
                m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(symbol == null ? m.group() : symbol));
            }
            m.appendTail(out);
            lines[i] = out.toString();
        }
        return String.join("\n", lines);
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
