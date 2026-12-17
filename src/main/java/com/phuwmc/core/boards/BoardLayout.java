package com.phuwmc.core.boards;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The text of an interactive leaderboard, worked out without the server: which rows a viewer sees
 * (Top Ten or Near You, Global or their team) and how each row is padded with dots so every row is
 * the same width in Minecraft's font. Then the board, drawn centred, has its numbers in a straight
 * column on the right, as on the reference board.
 */
final class BoardLayout {

    /** One player on a board: their place counts from 1. */
    record Entry(UUID id, String name, long value) {
    }

    /** A row as drawn: its place (1 = first), who (null = an empty place) and whether it's the viewer. */
    record Row(int place, Entry entry, boolean you) {
    }

    static final int ROWS = 10;

    private BoardLayout() {
    }

    /**
     * The ten rows a viewer sees. {@code near}: the ten round the viewer's own place (Top Ten when
     * they have no place). Places past the end of the list are empty rows.
     */
    static List<Row> rows(List<Entry> ranked, UUID viewer, boolean near) {
        int mine = -1;
        for (int i = 0; i < ranked.size(); i++) {
            if (ranked.get(i).id().equals(viewer)) {
                mine = i;
                break;
            }
        }
        int start = 0;
        if (near && mine >= 0) {
            start = Math.max(0, Math.min(mine - ROWS / 2 + 1, ranked.size() - ROWS));
        }
        List<Row> out = new ArrayList<>(ROWS);
        for (int i = start; i < start + ROWS; i++) {
            Entry e = i < ranked.size() ? ranked.get(i) : null;
            out.add(new Row(i + 1, e, e != null && e.id().equals(viewer)));
        }
        return out;
    }

    /** Where the viewer is (1 = first), or 0 when they aren't on the list. */
    static int placeOf(List<Entry> ranked, UUID viewer) {
        for (int i = 0; i < ranked.size(); i++) {
            if (ranked.get(i).id().equals(viewer)) {
                return i + 1;
            }
        }
        return 0;
    }

    /** The width of a head drawn in text (8 pixels and the gap after it). */
    static final int HEAD = 9;

    /** How many pixels one character takes in Minecraft's default font (with the gap after it). */
    static int width(char c, boolean bold) {
        int w = switch (c) {
            case ' ' -> 4;
            case '!', '\'', ',', '.', ':', ';', '|', 'i' -> 2;
            case '`', 'l' -> 3;
            case '"', '(', ')', '*', 'I', '[', ']', 't', '{', '}' -> 4;
            case '<', '>', 'f', 'k' -> 5;
            case '@', '~' -> 7;
            default -> 6;
        };
        return bold && c != ' ' ? w + 1 : w;
    }

    static int width(String text, boolean bold) {
        int w = 0;
        for (int i = 0; i < text.length(); i++) {
            w += width(text.charAt(i), bold);
        }
        return w;
    }

    /** Dots that fill {@code pixels} (each dot is 2 pixels wide), at least one. */
    static String dots(int pixels) {
        return ".".repeat(Math.max(1, pixels / 2));
    }
}
