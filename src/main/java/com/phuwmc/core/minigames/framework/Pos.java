package com.phuwmc.core.minigames.framework;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

/** A saved place: world name, position and facing. Kept by name so it survives a world not being loaded. */
public record Pos(String world, double x, double y, double z, float yaw, float pitch) {

    public static Pos of(Location l) {
        return new Pos(l.getWorld().getName(), round(l.getX()), round(l.getY()), round(l.getZ()),
                Math.round(l.getYaw() * 10f) / 10f, Math.round(l.getPitch() * 10f) / 10f);
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /** The place as a Bukkit location, or null while its world isn't loaded. */
    public Location location() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z, yaw, pitch);
    }

    public int blockX() {
        return (int) Math.floor(x);
    }

    public int blockY() {
        return (int) Math.floor(y);
    }

    public int blockZ() {
        return (int) Math.floor(z);
    }

    public void write(ConfigurationSection s) {
        s.set("world", world);
        s.set("x", x);
        s.set("y", y);
        s.set("z", z);
        s.set("yaw", (double) yaw);
        s.set("pitch", (double) pitch);
    }

    /** Reads a place written by {@link #write}; null when the section is missing or has no world. */
    public static Pos read(ConfigurationSection s) {
        if (s == null || s.getString("world", "").isBlank()) {
            return null;
        }
        return new Pos(s.getString("world"), s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
    }

    public String describe() {
        return world + " " + blockX() + ", " + blockY() + ", " + blockZ();
    }
}
