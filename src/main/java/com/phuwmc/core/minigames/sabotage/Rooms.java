package com.phuwmc.core.minigames.sabotage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The rooms of a facility: a box each, from pairs of corner points (1 and 2 are the first room, 3 and 4
 * the second...), named in order by {@code rooms: names} in sabotage.yml. Pure, no server.
 */
public final class Rooms {

    /** One room. */
    public record Room(String name, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public boolean contains(double x, double y, double z) {
            return x >= minX && x < maxX + 1 && y >= minY && y < maxY + 1 && z >= minZ && z < maxZ + 1;
        }

        long volume() {
            return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        }
    }

    private final List<Room> rooms = new ArrayList<>();

    /**
     * @param corners block positions by point number
     * @param names   the rooms' names, in order; a room past the end of the list is "Room n"
     */
    public Rooms(Map<Integer, int[]> corners, List<String> names) {
        TreeMap<Integer, int[]> sorted = new TreeMap<>(corners);
        for (Map.Entry<Integer, int[]> e : sorted.entrySet()) {
            int n = e.getKey();
            int[] a = e.getValue(), b = sorted.get(n + 1);
            if (n % 2 == 0 || b == null) {
                continue;
            }
            int index = (n - 1) / 2;
            String name = index < names.size() && !names.get(index).isBlank() ? names.get(index).trim() : "Room " + (index + 1);
            rooms.add(new Room(name, Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]),
                    Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2])));
        }
    }

    public boolean any() {
        return !rooms.isEmpty();
    }

    public List<Room> all() {
        return List.copyOf(rooms);
    }

    /** The room a place is in ("" = a corridor, or no rooms are marked). Where two overlap, the smaller one. */
    public String at(double x, double y, double z) {
        Room best = null;
        for (Room r : rooms) {
            if (r.contains(x, y, z) && (best == null || r.volume() < best.volume())) {
                best = r;
            }
        }
        return best == null ? "" : best.name();
    }

    /**
     * What a body adds to its report: where it lies, and (while it is still warm) where whoever did it
     * was heading a few seconds later.
     *
     * @param words   "still warm", "a little while ago"...
     * @param fresh   it is still warm
     * @param here    the room the body is in ("" = none)
     * @param towards the room the attacker was in a few seconds after ("" = not known, or a corridor)
     */
    public static String report(String words, boolean fresh, String here, String towards) {
        StringBuilder out = new StringBuilder(words);
        if (!here.isEmpty()) {
            out.append(", in ").append(here);
        }
        if (fresh && !towards.isEmpty() && !towards.equals(here)) {
            out.append(". Someone went towards ").append(towards);
        }
        return out.toString();
    }
}
