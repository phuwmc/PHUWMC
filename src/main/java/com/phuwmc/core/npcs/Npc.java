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
    /** Lines floating above the NPC (MiniMessage + placeholders, redrawn every second). */
    final List<String> hologram = new ArrayList<>();
    double hologramHeight = 0.5;
    /** Wave and say these when a player comes within look range (once per visit). */
    boolean greet = false;
    final List<String> greeting = new ArrayList<>();
    /** Played to the clicker, e.g. minecraft:entity.villager.yes ("" = none). */
    String clickSound = "";
    /** Seconds between one player's clicks. */
    double cooldown = 1;

    /** The hologram display riding the NPC, while spawned. */
    UUID hologramEntity;
    /** Players near the NPC right now (for greeting once per visit). */
    final java.util.Set<UUID> near = new java.util.HashSet<>();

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
