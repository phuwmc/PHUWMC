/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package de.oliver.fancynpcs.api.events;

public class NpcSpawnEvent extends org.bukkit.event.Event {
    public static org.bukkit.event.HandlerList getHandlerList() { throw new UnsupportedOperationException(); }
    public org.bukkit.event.HandlerList getHandlers() { throw new UnsupportedOperationException(); }
    public de.oliver.fancynpcs.api.Npc getNpc() { throw new UnsupportedOperationException(); }
    public org.bukkit.entity.Player getPlayer() { throw new UnsupportedOperationException(); }
}
