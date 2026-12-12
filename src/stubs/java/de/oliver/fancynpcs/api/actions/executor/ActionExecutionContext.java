/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package de.oliver.fancynpcs.api.actions.executor;

public class ActionExecutionContext {
    public de.oliver.fancynpcs.api.Npc getNpc() { throw new UnsupportedOperationException(); }
    public org.bukkit.entity.Player getPlayer() { throw new UnsupportedOperationException(); }
}
