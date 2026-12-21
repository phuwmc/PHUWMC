package com.phuwmc.core.core;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Players' skins, so heads of offline players (moderation menus, leaderboards) show their real
 * skin instead of Steve or Alex. A head item only carries a skin when the server gives it the
 * player's signed "textures" property; for someone online the server has it, for someone
 * offline it doesn't. So PHUWMC keeps that property from each join in data/skins.yml, and for a
 * player it has never seen join, asks Mojang once in the background (the next menu shows it).
 */
public final class Skins implements Listener {

    private static final Map<UUID, ProfileProperty> CACHE = new ConcurrentHashMap<>();
    private static final Set<UUID> FETCHING = ConcurrentHashMap.newKeySet();
    private static volatile Skins instance;

    private final JavaPlugin plugin;
    private final File file;
    private final AtomicBoolean saveQueued = new AtomicBoolean();

    private Skins(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data/skins.yml");
    }

    /** Loads data/skins.yml and starts keeping skins from joins. */
    public static void start(JavaPlugin plugin) {
        Skins s = new Skins(plugin);
        s.load();
        plugin.getServer().getPluginManager().registerEvents(s, plugin);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            s.remember(p);
        }
        instance = s;
    }

    /** Saves what is pending (on disable). */
    public static void stop() {
        Skins s = instance;
        if (s != null) {
            s.save();
        }
        instance = null;
    }

    /**
     * A profile for a head: the online player's own, or the name and UUID with the skin PHUWMC
     * kept. With no kept skin, a background lookup is started for next time.
     */
    public static PlayerProfile profile(UUID id, String name) {
        Player online = id == null ? null : Bukkit.getPlayer(id);
        if (online != null) {
            return online.getPlayerProfile();
        }
        PlayerProfile profile = Bukkit.createProfile(id, name);
        ProfileProperty textures = id == null ? null : CACHE.get(id);
        if (textures != null) {
            profile.setProperty(textures);
        } else if (id != null) {
            Skins s = instance;
            if (s != null) {
                s.fetch(id, name);
            }
        }
        return profile;
    }

    /** Whether a skin is kept for this player (for tests and /phuwmc info). */
    public static boolean known(UUID id) {
        return id != null && CACHE.containsKey(id);
    }

    public static int count() {
        return CACHE.size();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        remember(event.getPlayer());
    }

    private void remember(Player player) {
        for (ProfileProperty p : player.getPlayerProfile().getProperties()) {
            if ("textures".equals(p.getName()) && p.getValue() != null && !p.getValue().isBlank()) {
                ProfileProperty old = CACHE.put(player.getUniqueId(), p);
                if (old == null || !old.getValue().equals(p.getValue())) {
                    queueSave();
                }
                return;
            }
        }
    }

    /** Asks Mojang for a player's skin, once per player per server start, off the main thread. */
    private void fetch(UUID id, String name) {
        if (!FETCHING.add(id)) {
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                PlayerProfile profile = Bukkit.createProfile(id, name);
                if (profile.complete(true)) {
                    for (ProfileProperty p : profile.getProperties()) {
                        if ("textures".equals(p.getName()) && p.getValue() != null && !p.getValue().isBlank()) {
                            CACHE.put(id, p);
                            queueSave();
                            return;
                        }
                    }
                }
            } catch (RuntimeException e) {
                plugin.getLogger().fine("[Skins] Could not look up the skin of " + name + ": " + e.getMessage());
            }
        });
    }

    private void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        for (String key : yml.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                String value = yml.getString(key + ".value");
                if (value != null && !value.isBlank()) {
                    CACHE.put(id, new ProfileProperty("textures", value, yml.getString(key + ".signature")));
                }
            } catch (IllegalArgumentException ignored) {
                // not a player entry
            }
        }
    }

    /** Saves a few seconds later, so a burst of joins writes the file once. */
    private void queueSave() {
        if (saveQueued.compareAndSet(false, true) && plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, this::save, 100L);
        }
    }

    private synchronized void save() {
        saveQueued.set(false);
        YamlConfiguration yml = new YamlConfiguration();
        yml.options().setHeader(java.util.List.of(
                "Players' skins (Minecraft's signed \"textures\" value), so heads of offline players show",
                "their real skin. Kept by PHUWMC from each join; safe to delete (it fills up again)."));
        for (Map.Entry<UUID, ProfileProperty> e : CACHE.entrySet()) {
            yml.set(e.getKey() + ".value", e.getValue().getValue());
            if (e.getValue().getSignature() != null) {
                yml.set(e.getKey() + ".signature", e.getValue().getSignature());
            }
        }
        try {
            file.getParentFile().mkdirs();
            com.phuwmc.core.core.AsyncWriter.atomicWrite(file.toPath(), yml.saveToString());
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("[Skins] Could not save data/skins.yml: " + e.getMessage());
        }
    }
}
