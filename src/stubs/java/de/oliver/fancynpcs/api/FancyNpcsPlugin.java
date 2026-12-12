/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package de.oliver.fancynpcs.api;

public interface FancyNpcsPlugin {
    static FancyNpcsPlugin get() { throw new UnsupportedOperationException(); }
    NpcManager getNpcManager();
    AttributeManager getAttributeManager();
    de.oliver.fancynpcs.api.actions.ActionManager getActionManager();
}
