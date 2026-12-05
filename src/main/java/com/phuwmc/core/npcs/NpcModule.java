package com.phuwmc.core.npcs;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * NPCs (/npc, npcs.yml): Minecraft's own Mannequin entity (1.21.9+), a player-shaped figure
 * that can wear any skin, hold items, take a pose and turn to look at players nearby.
 *
 * <p>NPCs are saved in npcs.yml and spawned whenever their chunk loads; the entities themselves
 * are never saved into the world, so there are no duplicates after a crash.
 */
public final class NpcModule extends Module implements Listener {

    public static final String ADMIN = "phuwmc.npc.admin";
    static final List<String> POSES = List.of("standing", "crouching", "swimming", "sleeping", "sitting", "spin");

    private final NamespacedKey key;
    private final File file;
    private final Map<String, Npc> npcs = new LinkedHashMap<>();
    private final Map<UUID, Long> lastClick = new java.util.HashMap<>();

    public NpcModule(PHUWMCCore plugin) {
        super(plugin, "npcs");
        this.key = new NamespacedKey(plugin, "npc");
        this.file = new File(plugin.getDataFolder(), "npcs.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult r = load();
        listen(this);
        repeat(this::lookTick, 20, 2);
        repeat(this::hologramTick, 40, 20);
        spawnLoaded();
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        despawnAll();
        ReloadResult r = load();
        spawnLoaded();
        return r;
    }

    @Override
    protected void onDisable() {
        despawnAll();
    }

    Collection<Npc> all() {
        return npcs.values();
    }

    Npc get(String id) {
        return npcs.get(id.toLowerCase(Locale.ROOT));
    }

    // ---- File -------------------------------------------------------------------------------

    private ReloadResult load() {
        npcs.clear();
        if (!file.exists()) {
            return ReloadResult.SUCCESS;
        }
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(file);
        } catch (Exception e) {
            plugin.getLogger().severe("[NPCs] npcs.yml has an error: " + e.getMessage() + ". No NPCs were loaded; the file was NOT changed.");
            return ReloadResult.FAILED;
        }
        ConfigurationSection all = y.getConfigurationSection("npcs");
        boolean warned = false;
        if (all != null) {
            for (String id : all.getKeys(false)) {
                ConfigurationSection s = all.getConfigurationSection(id);
                Location loc = s == null ? null : s.getLocation("location");
                if (loc == null || loc.getWorld() == null) {
                    plugin.getLogger().warning("[NPCs] " + id + " has no valid location (or its world isn't loaded). Skipped.");
                    warned = true;
                    continue;
                }
                Npc n = new Npc(id.toLowerCase(Locale.ROOT), loc);
                n.name = s.getString("name", "");
                n.skin = s.getString("skin", "");
                n.pose = s.getString("pose", "standing").toLowerCase(Locale.ROOT);
                if (!POSES.contains(n.pose)) {
                    plugin.getLogger().warning("[NPCs] " + id + ": pose '" + n.pose + "' should be one of " + POSES + ". Using standing.");
                    n.pose = "standing";
                    warned = true;
                }
                n.lookAtPlayers = s.getBoolean("look-at-players", true);
                n.lookRange = Math.max(1, Math.min(64, s.getDouble("look-range", 8)));
                n.showName = s.getBoolean("show-name", true);
                ConfigurationSection eq = s.getConfigurationSection("equipment");
                if (eq != null) {
                    for (String slot : eq.getKeys(false)) {
                        try {
                            ItemStack item = eq.getItemStack(slot);
                            if (item != null) {
                                n.equipment.put(EquipmentSlot.valueOf(slot.toUpperCase(Locale.ROOT)), item);
                            }
                        } catch (IllegalArgumentException e) {
                            plugin.getLogger().warning("[NPCs] " + id + ": unknown equipment slot " + slot + ".");
                            warned = true;
                        }
                    }
                }
                for (Map<?, ?> m : s.getMapList("commands")) {
                    Object cmd = m.get("command");
                    if (cmd != null) {
                        Object as = m.get("as");
                        n.commands.add(new Npc.ClickCommand(as == null ? "player" : String.valueOf(as).toLowerCase(Locale.ROOT),
                                String.valueOf(cmd)));
                    }
                }
                n.messages.addAll(s.getStringList("messages"));
                n.hologram.addAll(s.getStringList("hologram"));
                n.hologramHeight = Math.max(-2, Math.min(5, s.getDouble("hologram-height", 0.5)));
                n.greet = s.getBoolean("greet", false);
                n.greeting.addAll(s.getStringList("greeting"));
                n.clickSound = s.getString("click-sound", "");
                n.cooldown = Math.max(0, Math.min(3600, s.getDouble("cooldown", 1)));
                npcs.put(n.id, n);
            }
        }
        plugin.getLogger().info("[NPCs] Loaded " + npcs.size() + " NPC(s).");
        return warned ? ReloadResult.WARNINGS : ReloadResult.SUCCESS;
    }

    void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("PHUWMC NPCs. Made and changed with /npc; you can also edit this file and run /npc reload.",
                "Each NPC: location, name (MiniMessage), skin (a player name), pose (" + String.join(", ", POSES) + "),",
                "look-at-players, look-range, show-name, equipment, commands (as: player|console, %player% = who clicked), messages,",
                "hologram (lines above it), hologram-height, greet + greeting (wave and say hello when someone walks up),",
                "click-sound, cooldown (seconds between one player's clicks)."));
        for (Npc n : npcs.values()) {
            String p = "npcs." + n.id + ".";
            y.set(p + "location", n.location);
            y.set(p + "name", n.name);
            y.set(p + "skin", n.skin);
            y.set(p + "pose", n.pose);
            y.set(p + "look-at-players", n.lookAtPlayers);
            y.set(p + "look-range", n.lookRange);
            y.set(p + "show-name", n.showName);
            n.equipment.forEach((slot, item) -> y.set(p + "equipment." + slot.name().toLowerCase(Locale.ROOT), item));
            List<Map<String, String>> cmds = new ArrayList<>();
            for (Npc.ClickCommand c : n.commands) {
                cmds.add(Map.of("as", c.as(), "command", c.command()));
            }
            y.set(p + "commands", cmds);
            y.set(p + "messages", n.messages);
            y.set(p + "hologram", n.hologram);
            y.set(p + "hologram-height", n.hologramHeight);
            y.set(p + "greet", n.greet);
            y.set(p + "greeting", n.greeting);
            y.set(p + "click-sound", n.clickSound);
            y.set(p + "cooldown", n.cooldown);
        }
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("[NPCs] Could not save npcs.yml: " + e.getMessage());
        }
    }

    // ---- Entities ---------------------------------------------------------------------------

    private void spawnLoaded() {
        for (Npc n : npcs.values()) {
            World w = n.location.getWorld();
            if (w != null && w.isChunkLoaded(n.chunkX(), n.chunkZ())) {
                spawn(n);
            }
        }
    }

    Mannequin entity(Npc n) {
        if (n.entity == null) {
            return null;
        }
        Entity e = Bukkit.getEntity(n.entity);
        return e instanceof Mannequin m && m.isValid() ? m : null;
    }

    /** Spawns (or re-spawns, after a change) the NPC's mannequin. */
    void spawn(Npc n) {
        despawn(n);
        World w = n.location.getWorld();
        if (w == null) {
            return;
        }
        Mannequin m = w.spawn(n.location, Mannequin.class, e -> {
            e.setPersistent(false);
            e.getPersistentDataContainer().set(key, PersistentDataType.STRING, n.id);
            e.setImmovable(true);
            e.setInvulnerable(true);
            e.setGravity(false);
            e.setSilent(true);
            e.setCollidable(false);
            if (!n.skin.isBlank()) {
                e.setProfile(ResolvableProfile.resolvableProfile(Bukkit.createProfile(n.skin)));
            }
            if (n.showName && !n.name.isBlank()) {
                e.customName(Text.parse(n.name));
                e.setCustomNameVisible(true);
            } else {
                e.setCustomNameVisible(false);
            }
            // No "NPC" line under the name.
            e.setDescription(null);
            n.equipment.forEach((slot, item) -> e.getEquipment().setItem(slot, item));
            switch (n.pose) {
                case "crouching" -> e.setPose(Pose.SNEAKING, true);
                case "swimming" -> e.setPose(Pose.SWIMMING, true);
                case "sleeping" -> e.setPose(Pose.SLEEPING, true);
                case "sitting" -> e.setPose(Pose.SITTING, true);
                case "spin" -> e.setPose(Pose.SPIN_ATTACK, true);
                default -> {
                }
            }
        });
        n.entity = m.getUniqueId();
        if (!n.hologram.isEmpty()) {
            org.bukkit.entity.TextDisplay d = w.spawn(n.location.clone().add(0, 2, 0), org.bukkit.entity.TextDisplay.class, e -> {
                e.setPersistent(false);
                e.getPersistentDataContainer().set(key, PersistentDataType.STRING, n.id);
                e.addScoreboardTag("phuwmc_npc_holo");
                e.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
                e.setDefaultBackground(false);
                e.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
                e.setShadowed(true);
                // Above the name (and above the head when the name is hidden).
                e.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(0, (float) n.hologramHeight + (n.showName ? 0.3f : 0f), 0),
                        new org.joml.AxisAngle4f(), new org.joml.Vector3f(1, 1, 1), new org.joml.AxisAngle4f()));
                e.text(hologramText(n, null));
            });
            m.addPassenger(d);
            n.hologramEntity = d.getUniqueId();
        }
    }

    private net.kyori.adventure.text.Component hologramText(Npc n, Player viewer) {
        return Text.parse(plugin.placeholders().apply(String.join("\n", n.hologram), viewer));
    }

    /** Redraws holograms with placeholders (shared by everyone, so server-wide placeholders). */
    private void hologramTick() {
        for (Npc n : npcs.values()) {
            if (n.hologramEntity == null || n.hologram.stream().noneMatch(com.phuwmc.core.core.Placeholders::isDynamic)) {
                continue;
            }
            Entity e = Bukkit.getEntity(n.hologramEntity);
            if (e instanceof org.bukkit.entity.TextDisplay d && d.isValid()) {
                d.text(hologramText(n, null));
            }
        }
    }

    void despawn(Npc n) {
        if (n.hologramEntity != null) {
            Entity h = Bukkit.getEntity(n.hologramEntity);
            if (h != null) {
                h.remove();
            }
            n.hologramEntity = null;
        }
        Mannequin m = entity(n);
        if (m != null) {
            m.remove();
        }
        n.entity = null;
    }

    private void despawnAll() {
        npcs.values().forEach(this::despawn);
    }

    /** Turns NPCs to the nearest player within their look range (each player sees the same). */
    private void lookTick() {
        for (Npc n : npcs.values()) {
            if (!n.lookAtPlayers && !n.greet) {
                continue;
            }
            Mannequin m = entity(n);
            if (m == null) {
                continue;
            }
            Player nearest = null;
            double best = n.lookRange * n.lookRange;
            java.util.Set<UUID> nowNear = new java.util.HashSet<>();
            for (Player p : m.getWorld().getPlayers()) {
                double d = p.getLocation().distanceSquared(n.location);
                if (d <= n.lookRange * n.lookRange && !p.getGameMode().name().equals("SPECTATOR")) {
                    nowNear.add(p.getUniqueId());
                    if (n.greet && !n.near.contains(p.getUniqueId())) {
                        greet(n, m, p);
                    }
                }
                if (d <= best && !p.getGameMode().name().equals("SPECTATOR")) {
                    best = d;
                    nearest = p;
                }
            }
            n.near.clear();
            n.near.addAll(nowNear);
            if (!n.lookAtPlayers) {
                continue;
            }
            Location base = n.location;
            if (nearest == null) {
                if (m.getLocation().getYaw() != base.getYaw() || m.getLocation().getPitch() != base.getPitch()) {
                    m.setRotation(base.getYaw(), base.getPitch());
                }
                continue;
            }
            Location eye = m.getEyeLocation();
            var to = nearest.getEyeLocation().toVector().subtract(eye.toVector());
            float yaw = (float) Math.toDegrees(Math.atan2(-to.getX(), to.getZ()));
            float pitch = (float) Math.toDegrees(-Math.atan2(to.getY(), Math.sqrt(to.getX() * to.getX() + to.getZ() * to.getZ())));
            m.setRotation(yaw, pitch);
        }
    }

    /** A player walked up: wave, and say the greeting (to them only). */
    private void greet(Npc n, Mannequin m, Player p) {
        m.swingMainHand();
        for (String line : n.greeting) {
            p.sendMessage(Text.parse(plugin.placeholders().apply(line, p)));
        }
    }

    // ---- Events -----------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        for (Npc n : npcs.values()) {
            if (n.location.getWorld() == event.getWorld() && n.chunkX() == event.getChunk().getX() && n.chunkZ() == event.getChunk().getZ()) {
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (isEnabled() && entity(n) == null && event.getWorld().isChunkLoaded(n.chunkX(), n.chunkZ())) {
                        spawn(n);
                    }
                });
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        for (Npc n : npcs.values()) {
            if (n.location.getWorld() == event.getWorld() && n.chunkX() == event.getChunk().getX() && n.chunkZ() == event.getChunk().getZ()) {
                despawn(n);
            }
        }
    }

    /** Leftover NPC entities from an older crash (they're never saved, but just in case). */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity e : event.getEntities()) {
            String id = e.getPersistentDataContainer().get(key, PersistentDataType.STRING);
            if (id != null) {
                Npc n = npcs.get(id);
                if (n == null || !e.getUniqueId().equals(n.entity)) {
                    e.remove();
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(PlayerInteractEntityEvent event) {
        String id = event.getRightClicked().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Npc n = npcs.get(id);
        Player p = event.getPlayer();
        long now = System.currentTimeMillis();
        Long last = lastClick.put(p.getUniqueId(), now);
        if (n == null || (last != null && now - last < Math.max(250, (long) (n.cooldown * 1000)))) {
            if (last != null) {
                lastClick.put(p.getUniqueId(), last); // a click during the cooldown doesn't restart it
            }
            return;
        }
        Mannequin clicked = entity(n);
        if (clicked != null) {
            clicked.swingMainHand();
        }
        if (!n.clickSound.isBlank()) {
            try {
                String k = n.clickSound.trim().toLowerCase(Locale.ROOT);
                p.playSound(net.kyori.adventure.sound.Sound.sound(net.kyori.adventure.key.Key.key(k.contains(":") ? k : "minecraft:" + k),
                        net.kyori.adventure.sound.Sound.Source.NEUTRAL, 1f, 1f), net.kyori.adventure.sound.Sound.Emitter.self());
            } catch (RuntimeException ignored) {
                // not a valid sound name: ignored
            }
        }
        for (String line : n.messages) {
            p.sendMessage(Text.parse(plugin.placeholders().apply(line, p)));
        }
        for (Npc.ClickCommand c : n.commands) {
            String cmd = c.command().replace("%player%", p.getName());
            if (cmd.startsWith("/")) {
                cmd = cmd.substring(1);
            }
            if (c.as().equals("console")) {
                plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), cmd);
            } else {
                p.performCommand(cmd);
            }
        }
    }

    // ---- Changes (from /npc) --------------------------------------------------------------

    Npc create(String id, Location at) {
        Npc n = new Npc(id.toLowerCase(Locale.ROOT), at.clone());
        n.name = "<white>" + id;
        npcs.put(n.id, n);
        spawn(n);
        save();
        return n;
    }

    void remove(Npc n) {
        despawn(n);
        npcs.remove(n.id);
        save();
    }

    /** Saves and shows a change. */
    void changed(Npc n) {
        save();
        if (n.location.getWorld() != null && n.location.getWorld().isChunkLoaded(n.chunkX(), n.chunkZ())) {
            spawn(n);
        } else {
            despawn(n);
        }
    }
}
