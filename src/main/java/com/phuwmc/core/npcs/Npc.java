package com.phuwmc.core.npcs;

import org.bukkit.Location;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One NPC from npcs.yml. Changed on the main thread only. */
final class Npc {

    /** A command run when a player right-clicks the NPC. as = player or console; %player% is the clicker. */
    record ClickCommand(String as, String command) {
    }

    final String id;
    Location location;
    String name = "";
    /** A player name whose skin to wear, or "" for the default skin. */
    String skin = "";
    String pose = "standing";
    boolean lookAtPlayers = true;
    double lookRange = 8;
    boolean showName = true;
    final Map<EquipmentSlot, ItemStack> equipment = new EnumMap<>(EquipmentSlot.class);
    final List<ClickCommand> commands = new ArrayList<>();
    final List<String> messages = new ArrayList<>();

    /** The entity while spawned (its chunk is loaded), else null. */
    UUID entity;

    Npc(String id, Location location) {
        this.id = id;
        this.location = location;
    }

    int chunkX() {
        return location.getBlockX() >> 4;
    }

    int chunkZ() {
        return location.getBlockZ() >> 4;
    }
}
