/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package de.oliver.fancynpcs.api.actions.executor;

public class ActionExecutor {
    public static void execute(de.oliver.fancynpcs.api.actions.ActionTrigger trigger, de.oliver.fancynpcs.api.Npc npc, org.bukkit.entity.Player player) { throw new UnsupportedOperationException(); }
}
