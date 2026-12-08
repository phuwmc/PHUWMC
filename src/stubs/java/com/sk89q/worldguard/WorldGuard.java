/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package com.sk89q.worldguard;

public final class WorldGuard {
    public static WorldGuard getInstance() { throw new UnsupportedOperationException(); }
    public com.sk89q.worldguard.internal.platform.WorldGuardPlatform getPlatform() { throw new UnsupportedOperationException(); }
    public com.sk89q.worldguard.protection.flags.registry.FlagRegistry getFlagRegistry() { throw new UnsupportedOperationException(); }
}
