/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package kr.toxicity.model.api.bukkit.platform;

public final class BukkitAdapter {
    public static kr.toxicity.model.api.platform.PlatformPlayer adapt(org.bukkit.entity.Player player) { throw new UnsupportedOperationException(); }
    public static kr.toxicity.model.api.platform.PlatformLocation adapt(org.bukkit.Location location) { throw new UnsupportedOperationException(); }
}
