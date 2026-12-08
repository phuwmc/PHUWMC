/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package com.sk89q.worldguard.protection.flags;

public class StateFlag extends Flag<StateFlag.State> {
    public StateFlag(String name, boolean defaultValue) { throw new UnsupportedOperationException(); }

    public enum State { ALLOW, DENY }
}
