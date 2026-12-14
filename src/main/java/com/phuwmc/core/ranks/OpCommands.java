package com.phuwmc.core.ranks;

import java.util.Locale;

/** Reads /op and /deop command lines (any of /op, op, /minecraft:op), for ranks.yml op-rank. */
final class OpCommands {

    private OpCommands() {
    }

    /** @return {"op"|"deop", target} or null when the line isn't /op or /deop with a target */
    static String[] parse(String line) {
        if (line == null) {
            return null;
        }
        String[] words = line.trim().split("\\s+");
        if (words.length < 2) {
            return null;
        }
        String label = words[0].toLowerCase(Locale.ROOT);
        if (label.startsWith("/")) {
            label = label.substring(1);
        }
        if (label.startsWith("minecraft:")) {
            label = label.substring("minecraft:".length());
        }
        if (!label.equals("op") && !label.equals("deop")) {
            return null;
        }
        return new String[]{label, words[1]};
    }
}
