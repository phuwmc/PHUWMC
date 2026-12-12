/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package de.oliver.fancynpcs.api.actions;

public interface ActionManager {
    void registerAction(NpcAction action);
    void unregisterAction(NpcAction action);
}
