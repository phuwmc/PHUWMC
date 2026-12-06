/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package com.sk89q.worldedit.bukkit;

public final class BukkitAdapter {
    public static com.sk89q.worldedit.util.Location adapt(org.bukkit.Location location) { throw new UnsupportedOperationException(); }
}
