/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package com.sk89q.worldguard.protection.flags.registry;

public class FlagConflictException extends RuntimeException {
    public FlagConflictException(String message) { super(message); }
}
