/* Compile-time stand-in for a class of an optional plugin (PlaceholderAPI 2.11.6). Only the members PHUWMC
   calls, with the real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package me.clip.placeholderapi;

public final class PlaceholderAPI {
    private PlaceholderAPI() { }
    public static String setPlaceholders(org.bukkit.OfflinePlayer player, String text) { throw new UnsupportedOperationException(); }
    public static String setPlaceholders(org.bukkit.entity.Player player, String text) { throw new UnsupportedOperationException(); }
}
