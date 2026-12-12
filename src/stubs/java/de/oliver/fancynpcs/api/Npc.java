/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package de.oliver.fancynpcs.api;

public abstract class Npc {
    public NpcData getData() { throw new UnsupportedOperationException(); }
    public void update(org.bukkit.entity.Player player) { throw new UnsupportedOperationException(); }
    public void updateForAll() { throw new UnsupportedOperationException(); }
}
