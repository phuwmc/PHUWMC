/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package de.oliver.fancynpcs.api;

import de.oliver.fancynpcs.api.actions.ActionTrigger;
import de.oliver.fancynpcs.api.actions.NpcAction;

public class NpcData {
    public String getId() { throw new UnsupportedOperationException(); }
    public String getName() { throw new UnsupportedOperationException(); }
    public org.bukkit.Location getLocation() { throw new UnsupportedOperationException(); }
    public de.oliver.fancynpcs.api.skins.SkinData getSkinData() { throw new UnsupportedOperationException(); }
    public org.bukkit.entity.EntityType getType() { throw new UnsupportedOperationException(); }
    public float getScale() { throw new UnsupportedOperationException(); }
    public boolean isMirrorSkin() { throw new UnsupportedOperationException(); }
    public java.util.Map<NpcAttribute, String> getAttributes() { throw new UnsupportedOperationException(); }
    public java.util.Map<ActionTrigger, java.util.List<NpcAction.NpcActionData>> getActions() { throw new UnsupportedOperationException(); }
    public java.util.List<NpcAction.NpcActionData> getActions(ActionTrigger trigger) { throw new UnsupportedOperationException(); }
}
