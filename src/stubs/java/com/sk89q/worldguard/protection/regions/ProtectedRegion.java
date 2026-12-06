/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package com.sk89q.worldguard.protection.regions;

public abstract class ProtectedRegion {
    public String getId() { throw new UnsupportedOperationException(); }
    public int getPriority() { throw new UnsupportedOperationException(); }
}
