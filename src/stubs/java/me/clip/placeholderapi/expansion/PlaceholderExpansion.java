/* Compile-time stand-in for a class of an optional plugin (PlaceholderAPI 2.11.6). Only the members PHUWMC
   calls, with the real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package me.clip.placeholderapi.expansion;

public abstract class PlaceholderExpansion extends me.clip.placeholderapi.PlaceholderHook {
    public abstract String getIdentifier();
    public abstract String getAuthor();
    public abstract String getVersion();
    public boolean persist() { return false; }
    public boolean register() { throw new UnsupportedOperationException(); }
    public final boolean unregister() { throw new UnsupportedOperationException(); }
}
