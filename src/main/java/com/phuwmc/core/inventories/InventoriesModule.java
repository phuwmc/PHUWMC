package com.phuwmc.core.inventories;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Separate inventories per group of worlds (module "inventories", inventories.yml), in the
 * way Multiverse-Inventories does it: worlds are put into named groups; inside a group a
 * player keeps one inventory, and crossing into another group swaps it for that group's.
 *
 * <p>What a player carries always belongs to one group, remembered on the player. When they
 * arrive in a world of another group, what they carry is written to
 * data/inventories/&lt;group&gt;/&lt;uuid&gt;.yml first, and only then replaced by the other
 * group's file (or an empty start). Files are never deleted, so nothing can be lost by a
 * wrong setting: put the world back in its group and the items are there again.
 *
 * <p>While a minigame holds a player's saved state, this module leaves them alone; the
 * game gives the state back first, then the normal swap happens on the way to the hub.
 *
 * <p>phuwmc.inventories.bypass (Admins) only skips the swap between world groups. It has no
 * effect on games: a game saves and clears every player who joins it.
 */
public final class InventoriesModule extends Module implements Listener {

    public static final String ADMIN = "phuwmc.inventories.admin", BYPASS = "phuwmc.inventories.bypass";

    public record Settings(WorldGroups groups, boolean inventory, boolean enderChest, boolean xp, boolean health,
                           boolean hunger, boolean effects) {
        static Settings from(Cfg c) {
            Map<String, List<String>> groups = new LinkedHashMap<>();
            ConfigurationSection section = c.user().getConfigurationSection("groups");
            if (section != null) {
                for (String name : section.getKeys(false)) {
                    if (!WorldGroups.validName(name)) {
                        c.warn("groups." + name + ": a group name is letters, digits, _ or -. Skipped.");
                        continue;
                    }
                    List<String> worlds = section.isConfigurationSection(name)
                            ? section.getConfigurationSection(name).getStringList("worlds") : section.getStringList(name);
                    groups.put(name, worlds);
                }
            }
            return new Settings(new WorldGroups(groups), c.bool("separate.inventory"), c.bool("separate.ender-chest"),
                    c.bool("separate.xp"), c.bool("separate.health"), c.bool("separate.hunger"), c.bool("separate.effects"));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final NamespacedKey groupKey;
    private final File folder;

    public InventoriesModule(PHUWMCCore plugin) {
        super(plugin, "inventories");
        this.file = new ConfigFile(plugin, "inventories.yml");
        this.groupKey = new NamespacedKey(plugin, "inventory_group");
        this.folder = new File(plugin.getDataFolder(), "data/inventories");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        report();
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        report();
        // A world may have moved to another group: bring everyone online in line.
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            sync(p);
        }
        return loaded.result();
    }

    private void report() {
        Settings s = settings;
        if (s.groups().groups().isEmpty()) {
            plugin.getLogger().info("[Inventories] No world groups set (inventories.yml): every world shares one inventory.");
            return;
        }
        List<String> parts = new ArrayList<>();
        for (World w : plugin.getServer().getWorlds()) {
            parts.add(w.getName() + " -> " + s.groups().of(w.getName()));
        }
        plugin.getLogger().info("[Inventories] " + s.groups().groups().size() + " group(s). Worlds: " + String.join(", ", parts));
    }

    public Settings settings() {
        return settings;
    }

    /** The group whose inventory the player is carrying now. */
    public String carried(Player p) {
        String g = p.getPersistentDataContainer().get(groupKey, PersistentDataType.STRING);
        return g == null ? settings.groups().of(p.getWorld().getName()) : g;
    }

    private File profile(String group, Player p) {
        return new File(new File(folder, group), p.getUniqueId() + ".yml");
    }

    /**
     * Makes what the player carries match the world they are in: if the world's group is not
     * the one their inventory belongs to, that inventory is saved and the right one is loaded.
     * Safe to call at any time; does nothing when nothing needs to change.
     */
    public void sync(Player p) {
        Settings s = settings;
        String target = s.groups().of(p.getWorld().getName());
        String have = p.getPersistentDataContainer().get(groupKey, PersistentDataType.STRING);
        if (have == null) {
            // First time: what they carry is taken to belong to where they are.
            p.getPersistentDataContainer().set(groupKey, PersistentDataType.STRING, target);
            return;
        }
        if (have.equals(target) || p.hasPermission(BYPASS)) {
            return;
        }
        // A minigame has their real state on disk and gives it back itself.
        if (plugin.minigames() != null && plugin.minigames().isEnabled() && plugin.minigames().sessions().has(p.getUniqueId())) {
            return;
        }
        try {
            write(p, profile(have, p), s);
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("[Inventories] Could not save " + p.getName() + "'s '" + have + "' inventory, so it was not swapped: " + e);
            return;
        }
        try {
            read(p, profile(target, p), s);
            p.getPersistentDataContainer().set(groupKey, PersistentDataType.STRING, target);
        } catch (Exception e) {
            // Their old inventory is still on them and on disk; the group stays as it was, so it is tried again later.
            plugin.getLogger().warning("[Inventories] Could not load " + p.getName() + "'s '" + target + "' inventory (file kept): " + e);
        }
    }

    private static void write(Player p, File f, Settings s) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of(p.getName() + "'s inventory in this group of worlds. PHUWMC loads it when they come back."));
        y.set("name", p.getName());
        y.set("saved", System.currentTimeMillis());
        if (s.inventory()) {
            y.set("inventory", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(p.getInventory().getContents())));
            y.set("held-slot", p.getInventory().getHeldItemSlot());
        }
        if (s.enderChest()) {
            y.set("ender-chest", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(p.getEnderChest().getContents())));
        }
        if (s.xp()) {
            y.set("level", p.getLevel());
            y.set("exp", (double) p.getExp());
            y.set("total-experience", p.getTotalExperience());
        }
        if (s.health()) {
            y.set("health", p.getHealth());
        }
        if (s.hunger()) {
            y.set("food", p.getFoodLevel());
            y.set("saturation", (double) p.getSaturation());
        }
        if (s.effects()) {
            int i = 0;
            for (PotionEffect e : p.getActivePotionEffects()) {
                ConfigurationSection es = y.createSection("effects." + i++);
                es.set("type", e.getType().getKey().toString());
                es.set("duration", e.getDuration());
                es.set("amplifier", e.getAmplifier());
                es.set("ambient", e.isAmbient());
                es.set("particles", e.hasParticles());
                es.set("icon", e.hasIcon());
            }
        }
        f.getParentFile().mkdirs();
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        y.save(tmp);
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /** Replaces the separated parts of the player with the file's, or with a fresh start when there is no file. */
    private static void read(Player p, File f, Settings s) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        if (f.isFile()) {
            y.load(f);
        }
        p.closeInventory();
        if (s.inventory()) {
            ItemStack[] contents = new ItemStack[p.getInventory().getSize()];
            if (y.isString("inventory")) {
                ItemStack[] items = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(y.getString("inventory")));
                System.arraycopy(items, 0, contents, 0, Math.min(items.length, contents.length));
            }
            p.setItemOnCursor(null);
            p.getInventory().setContents(contents);
            p.getInventory().setHeldItemSlot(Math.max(0, Math.min(8, y.getInt("held-slot"))));
        }
        if (s.enderChest()) {
            ItemStack[] contents = new ItemStack[p.getEnderChest().getSize()];
            if (y.isString("ender-chest")) {
                ItemStack[] items = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(y.getString("ender-chest")));
                System.arraycopy(items, 0, contents, 0, Math.min(items.length, contents.length));
            }
            p.getEnderChest().setContents(contents);
        }
        if (s.xp()) {
            p.setTotalExperience(y.getInt("total-experience"));
            p.setLevel(y.getInt("level"));
            p.setExp((float) Math.max(0, Math.min(1, y.getDouble("exp"))));
        }
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        double cap = max == null ? 20.0 : max.getValue();
        if (s.health()) {
            p.setHealth(Math.max(1.0, Math.min(cap, y.getDouble("health", cap))));
        }
        if (s.hunger()) {
            p.setFoodLevel(y.getInt("food", 20));
            p.setSaturation((float) y.getDouble("saturation", 5));
        }
        if (s.effects()) {
            for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) {
                p.removePotionEffect(e.getType());
            }
            ConfigurationSection effects = y.getConfigurationSection("effects");
            if (effects != null) {
                for (String key : effects.getKeys(false)) {
                    ConfigurationSection es = effects.getConfigurationSection(key);
                    NamespacedKey type = es == null ? null : NamespacedKey.fromString(es.getString("type", ""));
                    PotionEffectType t = type == null ? null : Registry.POTION_EFFECT_TYPE.get(type);
                    if (t != null) {
                        p.addPotionEffect(new PotionEffect(t, es.getInt("duration"), es.getInt("amplifier"),
                                es.getBoolean("ambient"), es.getBoolean("particles"), es.getBoolean("icon")));
                    }
                }
            }
        }
    }

    // After the minigames module (LOWEST) has given back a saved state.
    @EventHandler(priority = EventPriority.LOW)
    public void onJoin(PlayerJoinEvent event) {
        sync(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorld(PlayerChangedWorldEvent event) {
        sync(event.getPlayer());
    }

    // ---- /inventories ---------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, InventoriesModule module) {
        return List.of(new Command(plugin, module));
    }

    static final class Command extends CoreCommand {
        private final InventoriesModule m;

        Command(PHUWMCCore plugin, InventoriesModule m) {
            super(plugin, "inventories", "Separate inventories per group of worlds", List.of(), "inventories", ADMIN);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("reload")) {
                ReloadResult r = m.reload();
                messages().sendText(sender, r == ReloadResult.FAILED ? "error" : "success", r == ReloadResult.FAILED
                        ? "inventories.yml has an error, so the old settings are still used. See the console."
                        : "Reloaded inventories.yml: " + m.settings.groups().groups().size() + " group(s).");
                return;
            }
            Settings s = m.settings;
            messages().sendText(sender, "plain", "<brand><bold>Inventories</bold></brand> <gray>(inventories.yml)");
            if (s.groups().groups().isEmpty()) {
                messages().sendText(sender, "plain", "<gray>No groups set: every world shares one inventory.");
            }
            for (World w : plugin.getServer().getWorlds()) {
                messages().sendText(sender, "plain", "<gray> • <white>" + w.getName().replace("<", "\\<") + "</white> <dark_gray>→</dark_gray> group <white>"
                        + s.groups().of(w.getName()));
            }
            if (sender instanceof Player p) {
                messages().sendText(sender, "plain", "<gray>You are carrying the <white>" + m.carried(p) + "</white> inventory.");
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? List.of("status", "reload") : List.of();
        }
    }
}
