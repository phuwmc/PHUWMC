/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package com.sk89q.worldguard.protection.flags.registry;

public interface FlagRegistry {
    void register(com.sk89q.worldguard.protection.flags.Flag<?> flag) throws FlagConflictException;
    com.sk89q.worldguard.protection.flags.Flag<?> get(String name);
}
