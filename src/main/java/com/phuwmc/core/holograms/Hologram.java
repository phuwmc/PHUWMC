package com.phuwmc.core.holograms;

import com.phuwmc.core.core.Placeholders;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.List;

/**
 * One hologram: where it is, its lines and optional style overrides.
 * Lives on the main thread only. Its display entities exist only while
 * the chunk it sits in is loaded.
 */
public final class Hologram {

    final String name;
    String world;
    double x;
    double y;
    double z;
    final List<String> lines = new ArrayList<>();

    // Optional overrides; null means "use the defaults in holograms.yml".
    Double spacing;
    String billboard;
    String background;
    Boolean shadow;
    Boolean seeThrough;
    Double scale;
    /** Direction (degrees, 0 = text readable from the south) and tilt, used when billboard is FIXED. */
    Float yaw;
    Float pitch;

    /** One entry per line; null for blank lines, which only take up space. */
    final List<TextDisplay> entities = new ArrayList<>();

    Hologram(String name, Location location) {
        this.name = name;
        setLocation(location);
    }

    Hologram(String name, String world, double x, double y, double z) {
        this.name = name;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public String name() {
        return name;
    }

    public List<String> lines() {
        return lines;
    }

    void setLocation(Location location) {
        this.world = location.getWorld().getName();
        this.x = location.getX();
        this.y = location.getY();
        this.z = location.getZ();
    }

    /** Null if the world is not loaded. */
    Location location() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z);
    }

    int chunkX() {
        return (int) Math.floor(x) >> 4;
    }

    int chunkZ() {
        return (int) Math.floor(z) >> 4;
    }

    boolean isSpawned() {
        return !entities.isEmpty();
    }

    boolean isDynamic() {
        return lines.stream().anyMatch(Placeholders::isDynamic);
    }
}
