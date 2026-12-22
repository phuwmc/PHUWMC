package com.phuwmc.core.minigames.framework;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Keeps what a player had before a minigame touched them, and gives it back afterwards.
 *
 * <p>The state (inventory, armour, off hand, XP bar, health, food, effects, game mode, flight,
 * place) is written to data/minigames/sessions/&lt;uuid&gt;.yml <b>before</b> anything is
 * cleared, and the file is only deleted after it has been given back. So a crash, a restart
 * or a disconnect in the middle of a game never loses items: the file is still there and is
 * restored the next time the player joins.
 */
public final class Sessions {

    private final File folder;
    private final Logger logger;

    public Sessions(File folder, Logger logger) {
        this.folder = folder;
        this.logger = logger;
    }

    /** Run before a state is saved (the wardrobe gives a player their own items back first). */
    private java.util.function.Consumer<Player> beforeBegin = p -> { };

    public void beforeBegin(java.util.function.Consumer<Player> hook) {
        this.beforeBegin = hook == null ? p -> { } : hook;
    }

    private File file(UUID id) {
        return new File(folder, id + ".yml");
    }

    /** Whether something is saved for this player (they are in a game, or were when the server stopped). */
    public boolean has(UUID id) {
        return file(id).isFile();
    }

    /**
     * Saves the player's state and gives them a clean one for a game. If a state is already
     * saved (they are in a game), nothing is saved again, so the first, real state is kept.
     *
     * @return false when the state could not be written; the player is then left untouched
     */
    public boolean begin(Player p) {
        try {
            beforeBegin.accept(p);
        } catch (RuntimeException e) {
            logger.warning("Before saving " + p.getName() + "'s inventory: " + e);
        }
        if (!has(p.getUniqueId())) {
            try {
                write(p);
            } catch (IOException | RuntimeException e) {
                logger.warning("[Minigames] Could not save " + p.getName() + "'s inventory before a game, so they were not moved: " + e);
                return false;
            }
        }
        clean(p);
        return true;
    }

    private void write(Player p) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("What " + p.getName() + " had before joining a minigame. PHUWMC gives it back and deletes this file.",
                "Do not delete it by hand: it is the only copy while they play."));
        y.set("name", p.getName());
        y.set("saved", System.currentTimeMillis());
        y.set("inventory", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(p.getInventory().getContents())));
        y.set("held-slot", p.getInventory().getHeldItemSlot());
        y.set("gamemode", p.getGameMode().name());
        y.set("health", p.getHealth());
        y.set("food", p.getFoodLevel());
        y.set("saturation", (double) p.getSaturation());
        y.set("exhaustion", (double) p.getExhaustion());
        y.set("level", p.getLevel());
        y.set("exp", (double) p.getExp());
        y.set("total-experience", p.getTotalExperience());
        y.set("fire-ticks", p.getFireTicks());
        y.set("allow-flight", p.getAllowFlight());
        y.set("flying", p.isFlying());
        Pos.of(p.getLocation()).write(y.createSection("location"));
        int i = 0;
        for (PotionEffect e : p.getActivePotionEffects()) {
            ConfigurationSection s = y.createSection("effects." + i++);
            s.set("type", e.getType().getKey().toString());
            s.set("duration", e.getDuration());
            s.set("amplifier", e.getAmplifier());
            s.set("ambient", e.isAmbient());
            s.set("particles", e.hasParticles());
            s.set("icon", e.hasIcon());
        }
        folder.mkdirs();
        File tmp = new File(folder, p.getUniqueId() + ".yml.tmp");
        y.save(tmp);
        Files.move(tmp.toPath(), file(p.getUniqueId()).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /** An empty, healthy player: what every game starts from, and what a spectator or a lobby player is. */
    /** Undoes ghost spectating, if this player was a ghost. A vanished staff member stays unseen. */
    public static void unghost(Player p) {
        if (Ghosts.is(p)) {
            org.bukkit.plugin.Plugin plugin = org.bukkit.Bukkit.getPluginManager().getPlugin("PHUWMC");
            boolean vanished = plugin instanceof com.phuwmc.core.PHUWMCCore core && core.isVanished(p);
            Ghosts.restore(plugin, p, vanished);
        }
    }

    public static void clean(Player p) {
        unghost(p); // someone who was watching as a ghost is themselves again
        p.closeInventory();
        p.getInventory().clear();
        p.setItemOnCursor(null);
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) {
            p.removePotionEffect(e.getType());
        }
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20.0 : max.getValue());
        p.setFoodLevel(20);
        p.setSaturation(5f);
        p.setExhaustion(0f);
        p.setLevel(0);
        p.setExp(0f);
        p.setTotalExperience(0);
        p.setFireTicks(0);
        p.setFallDistance(0f);
        p.setArrowsInBody(0);
        p.setFlying(false);
        p.setAllowFlight(false);
        p.setGameMode(GameMode.ADVENTURE);
        p.resetPlayerTime(); // a game's own time of day (night in Murder Mystery) ends with it
        Locator.show(p); // and back on the locator bar
    }

    /**
     * Gives back what was saved and deletes the file. The player is not teleported: the saved
     * place is returned for the caller to use, or ignore (players normally go back to the hub).
     *
     * @return the place they were when it was saved, or null when nothing was saved or it failed
     */
    public Pos end(Player p) {
        File f = file(p.getUniqueId());
        if (!f.isFile()) {
            return null;
        }
        try {
            YamlConfiguration y = new YamlConfiguration();
            y.load(f);
            clean(p);
            ItemStack[] items = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(y.getString("inventory", "")));
            ItemStack[] contents = new ItemStack[p.getInventory().getSize()];
            System.arraycopy(items, 0, contents, 0, Math.min(items.length, contents.length));
            p.getInventory().setContents(contents);
            p.getInventory().setHeldItemSlot(Math.max(0, Math.min(8, y.getInt("held-slot"))));
            try {
                p.setGameMode(GameMode.valueOf(y.getString("gamemode", "SURVIVAL")));
            } catch (IllegalArgumentException e) {
                p.setGameMode(GameMode.SURVIVAL);
            }
            AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
            double cap = max == null ? 20.0 : max.getValue();
            p.setHealth(Math.max(1.0, Math.min(cap, y.getDouble("health", cap))));
            p.setFoodLevel(y.getInt("food", 20));
            p.setSaturation((float) y.getDouble("saturation", 5));
            p.setExhaustion((float) y.getDouble("exhaustion", 0));
            p.setTotalExperience(y.getInt("total-experience"));
            p.setLevel(y.getInt("level"));
            p.setExp((float) Math.max(0, Math.min(1, y.getDouble("exp"))));
            p.setFireTicks(y.getInt("fire-ticks"));
            p.setAllowFlight(y.getBoolean("allow-flight"));
            p.setFlying(y.getBoolean("allow-flight") && y.getBoolean("flying"));
            ConfigurationSection effects = y.getConfigurationSection("effects");
            if (effects != null) {
                for (String key : effects.getKeys(false)) {
                    ConfigurationSection s = effects.getConfigurationSection(key);
                    NamespacedKey type = s == null ? null : NamespacedKey.fromString(s.getString("type", ""));
                    PotionEffectType t = type == null ? null : Registry.POTION_EFFECT_TYPE.get(type);
                    if (t != null) {
                        p.addPotionEffect(new PotionEffect(t, s.getInt("duration"), s.getInt("amplifier"),
                                s.getBoolean("ambient"), s.getBoolean("particles"), s.getBoolean("icon")));
                    }
                }
            }
            Pos where = Pos.read(y.getConfigurationSection("location"));
            Files.delete(f.toPath());
            return where;
        } catch (Exception e) {
            // The file stays, so nothing is lost; an admin can look at it and it is tried again at the next join.
            logger.warning("[Minigames] Could not give " + p.getName() + " their saved inventory back (kept in "
                    + f.getPath() + "): " + e);
            return null;
        }
    }

    /** For tests and /minigames status: who has a saved state. */
    public List<UUID> saved() {
        List<UUID> out = new ArrayList<>();
        File[] files = folder.listFiles((d, n) -> n.endsWith(".yml"));
        if (files != null) {
            for (File f : files) {
                try {
                    out.add(UUID.fromString(f.getName().substring(0, f.getName().length() - 4)));
                } catch (IllegalArgumentException ignored) {
                    // not a session file
                }
            }
        }
        return out;
    }
}
