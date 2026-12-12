/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package de.oliver.fancynpcs.api.actions;

public enum ActionTrigger { ANY_CLICK, LEFT_CLICK, RIGHT_CLICK, CUSTOM }
