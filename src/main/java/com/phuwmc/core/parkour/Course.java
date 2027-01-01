package com.phuwmc.core.parkour;

import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The plates of the parkour in the order they are run: the first is the start, the last the finish, the rest checkpoints. */
record Course(String world, List<Plate> plates) {

    /** A block with a pressure plate. */
    record Plate(int x, int y, int z) {

        boolean is(Block b) {
            return b.getX() == x && b.getY() == y && b.getZ() == z;
        }

        @Override
        public String toString() {
            return x + " " + y + " " + z;
        }
    }

    Course {
        plates = List.copyOf(plates);
    }

    int last() {
        return plates.size() - 1;
    }

    /** Which plate is at this block; -1 = none. */
    int at(Block b) {
        if (b.getWorld().getName().equals(world)) {
            for (int i = 0; i < plates.size(); i++) {
                if (plates.get(i).is(b)) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** What a plate is called: "Start", "Checkpoint 2", "Finish". */
    String name(int i) {
        return i == 0 ? "Start" : i == last() ? "Finish" : "Checkpoint " + i;
    }

    /** Below this height a runner between plate {@code next - 1} and {@code next} has fallen. */
    double floor(int next, int blocks) {
        return Math.min(plates.get(next - 1).y(), plates.get(Math.min(next, last())).y()) - blocks;
    }

    /** Whether this place is within so many blocks of any plate. */
    boolean near(String in, double x, double y, double z, double blocks) {
        return in.equals(world) && plates.stream().anyMatch(p -> (p.x() + 0.5 - x) * (p.x() + 0.5 - x) + (p.y() - y) * (p.y() - y) + (p.z() + 0.5 - z) * (p.z() + 0.5 - z) <= blocks * blocks);
    }

    // ---- data/parkour.yml ---------------------------------------------------------------

    static Course read(YamlConfiguration y) {
        String world = y.getString("world", "");
        List<Plate> plates = new ArrayList<>();
        for (String s : y.getStringList("plates")) {
            String[] p = s.trim().split(" ");
            try {
                plates.add(new Plate(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])));
            } catch (RuntimeException e) {
                return null; // half a course is no course
            }
        }
        return world.isEmpty() || plates.size() < 2 ? null : new Course(world, plates);
    }

    void write(YamlConfiguration y) {
        y.set("world", world);
        y.set("plates", plates.stream().map(Plate::toString).toList());
    }

    // ---- Times --------------------------------------------------------------------------

    /** 72345 -> "1:12.34". Hundredths are cut off, never rounded up. */
    static String time(long ms) {
        return String.format(Locale.ROOT, "%d:%02d.%02d", ms / 60_000, ms / 1000 % 60, ms / 10 % 100);
    }

    /** How a time compares to an earlier one: "-0.51" (faster) or "+1.20". */
    static String difference(long ms) {
        return String.format(Locale.ROOT, "%s%d.%02d", ms < 0 ? "-" : "+", Math.abs(ms) / 1000, Math.abs(ms) / 10 % 100);
    }
}
