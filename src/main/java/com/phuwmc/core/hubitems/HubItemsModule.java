package com.phuwmc.core.hubitems;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.spawn.SpawnStore;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * hub-items.yml: items that sit in fixed hotbar slots while a player is in the hub (Vote, Join a
 * game, Cosmetics). Clicking with one in hand runs its command. They can't be moved, dropped or
 * placed, and are taken away in other worlds, in minigames and in Creative.
 */
public final class HubItemsModule extends Module implements Listener {

    /** One item. slot is 0-8 here (1-9 in the file). */
    public record Entry(String id, int slot, String icon, Material material, String name, List<String> lore, String command, boolean awayOnly) {
    }

    /** The settings, see hub-items.yml. */
    public record Settings(boolean enabled, Set<String> worlds, boolean inCreative, List<Entry> items) {
    }

    private final ConfigFile file;
    private final NamespacedKey key, look;
    private Settings settings = new Settings(false, Set.of(), false, List.of());
    private final Map<UUID, Long> lastUse = new HashMap<>();

    public HubItemsModule(PHUWMCCore plugin) {
        super(plugin, "hubitems");
        this.file = new ConfigFile(plugin, "hub-items.yml");
        this.key = new NamespacedKey(plugin, "hub_item");
        this.look = new NamespacedKey(plugin, "hub_item_look");
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult r = load();
        listen(this);
        // Every second: whoever should have the items has them, whoever shouldn't doesn't.
        repeat(() -> plugin.getServer().getOnlinePlayers().forEach(this::sync), 20, 20);
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult r = load();
        plugin.getServer().getOnlinePlayers().forEach(this::sync);
        return r;
    }

    @Override
    protected void onDisable() {
        plugin.getServer().getOnlinePlayers().forEach(this::strip);
    }

    private ReloadResult load() {
        try {
            List<String> warnings = new ArrayList<>();
            settings = parse(file.loadUser(), warnings);
            warnings.forEach(w -> plugin.getLogger().warning("hub-items.yml: " + w));
            return warnings.isEmpty() ? ReloadResult.SUCCESS : ReloadResult.WARNINGS;
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("hub-items.yml could not be read: " + e.getMessage());
            return ReloadResult.WARNINGS;
        }
    }

    static Settings parse(YamlConfiguration y, List<String> warnings) {
        List<Entry> items = new ArrayList<>();
        Set<Integer> used = new java.util.HashSet<>();
        ConfigurationSection sec = y.getConfigurationSection("items");
        if (sec != null) {
            for (String id : sec.getKeys(false)) {
                ConfigurationSection c = sec.getConfigurationSection(id);
                if (c == null) {
                    continue;
                }
                int slot = c.getInt("slot", 0);
                if (slot < 1 || slot > 9 || !used.add(slot)) {
                    warnings.add("items." + id + ".slot must be 1 to 9 and used once. Item skipped.");
                    continue;
                }
                Material m = c.getString("material", "").equalsIgnoreCase("HEAD") ? Material.PLAYER_HEAD : Material.matchMaterial(c.getString("material", "PAPER"));
                if (m == null) {
                    warnings.add("items." + id + ".material '" + c.getString("material") + "' isn't an item. Using PAPER.");
                    m = Material.PAPER;
                }
                String command = c.getString("command", "").trim();
                items.add(new Entry(id.toLowerCase(Locale.ROOT), slot - 1, c.getString("icon", "").trim(), m, c.getString("name", id),
                        c.getStringList("lore"), command.startsWith("/") ? command.substring(1) : command, c.getBoolean("only-away-from-lobby", false)));
            }
        }
        return new Settings(y.getBoolean("enabled", true),
                y.getStringList("worlds").stream().map(w -> w.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet()),
                y.getBoolean("in-creative", false), List.copyOf(items));
    }

    public Settings settings() {
        return settings;
    }

    // ---- Who has them ---------------------------------------------------------------------------

    private boolean hubWorld(Player p) {
        Settings s = settings;
        String world = p.getWorld().getName().toLowerCase(Locale.ROOT);
        if (!s.worlds().isEmpty()) {
            return s.worlds().contains(world);
        }
        // No list: the world of the main spawn (the hub), or the server's first world when no spawn is set.
        String hub = null;
        if (plugin.spawn() != null && plugin.isModuleEnabled("spawn") && plugin.spawn().store() != null) {
            SpawnStore.Point main = plugin.spawn().store().get(SpawnStore.MAIN);
            hub = main == null ? null : main.world();
        }
        if (hub == null) {
            hub = plugin.getServer().getWorlds().get(0).getName();
        }
        return hub.equalsIgnoreCase(world);
    }

    /** Whether this player holds the hub items right now (so Nano Games leaves its own Play item out). */
    public boolean has(Player p) {
        return isEnabled() && shouldHave(p);
    }

    boolean shouldHave(Player p) {
        Settings s = settings;
        if (!s.enabled() || s.items().isEmpty() || p.isDead() || !hubWorld(p)) {
            return false;
        }
        if (p.getGameMode() == GameMode.SPECTATOR || com.phuwmc.core.minigames.framework.Ghosts.is(p) || (p.getGameMode() == GameMode.CREATIVE && !s.inCreative())) {
            return false;
        }
        if (plugin.cosmetics() != null && plugin.cosmetics().inWardrobe(p.getUniqueId())) {
            return false; // the wardrobe's own buttons are on the hotbar
        }
        return plugin.minigames() == null || !plugin.minigames().inSession(p.getUniqueId());
    }

    private String idOf(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private Integer lookOf(ItemStack item) {
        return item.getItemMeta().getPersistentDataContainer().getOrDefault(look, PersistentDataType.INTEGER, 0);
    }

    private ItemStack build(Entry e, Player viewer) {
        boolean pack = plugin.packLoaded(viewer);
        String name = plugin.placeholders().apply(e.name(), viewer);
        List<String> lore = e.lore().stream().map(l -> plugin.placeholders().apply(l, viewer)).toList();
        ItemStack item = e.material() == Material.PLAYER_HEAD ? Items.head(viewer.getUniqueId(), viewer.getName(), name, lore, pack, TagResolver.empty())
                : Items.item(e.material(), name, lore, pack, TagResolver.empty());
        ItemMeta meta = item.getItemMeta();
        // The id, and how it looks for this viewer (pack or not), so a changed item is replaced.
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, e.id());
        meta.getPersistentDataContainer().set(look, PersistentDataType.INTEGER, java.util.Objects.hash(name, lore, pack, e.material()));
        item.setItemMeta(meta);
        return item;
    }

    /** Gives, repairs or takes away the items, whichever this player should have right now. */
    public void sync(Player p) {
        if (!isEnabled()) {
            return;
        }
        if (!shouldHave(p)) {
            strip(p);
            return;
        }
        PlayerInventory inv = p.getInventory();
        // (An item marked only-away-from-lobby is left out on the lobby itself, where it would go nowhere.)
        boolean away = plugin.awayFromLobby();
        List<Entry> mine = settings.items().stream().filter(e -> away || !e.awayOnly()).toList();
        Map<Integer, Entry> bySlot = new HashMap<>();
        for (Entry e : mine) {
            bySlot.put(e.slot(), e);
        }
        // Ours anywhere they don't belong (another slot, an item that was removed from the file) go.
        for (int i = 0; i < inv.getSize(); i++) {
            String id = idOf(inv.getItem(i));
            if (id != null && (bySlot.get(i) == null || !bySlot.get(i).id().equals(id))) {
                inv.setItem(i, null);
            }
        }
        if (idOf(p.getItemOnCursor()) != null) {
            p.setItemOnCursor(null);
        }
        for (Entry e : mine) {
            ItemStack want = build(e, p);
            ItemStack there = inv.getItem(e.slot());
            // (A head is compared by what it was made from: its skin is filled in later, and it would be replaced every second.)
            if (want.equals(there) || e.material() == Material.PLAYER_HEAD && e.id().equals(idOf(there)) && lookOf(want).equals(lookOf(there))) {
                continue;
            }
            if (there != null && !there.getType().isAir() && idOf(there) == null) {
                // Something of the player's own is in the slot: it moves to a free one, or stays if there is none.
                int free = freeSlot(inv, bySlot.keySet());
                if (free < 0) {
                    continue;
                }
                inv.setItem(free, there);
            }
            inv.setItem(e.slot(), want);
        }
    }

    private static int freeSlot(PlayerInventory inv, Set<Integer> reserved) {
        for (int i = 0; i < 36; i++) {
            ItemStack item = inv.getItem(i);
            if (!reserved.contains(i) && (item == null || item.getType().isAir())) {
                return i;
            }
        }
        return -1;
    }

    private void strip(Player p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (idOf(inv.getItem(i)) != null) {
                inv.setItem(i, null);
            }
        }
        if (idOf(p.getItemOnCursor()) != null) {
            p.setItemOnCursor(null);
        }
    }

    private void later(Player p) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                sync(p);
            }
        }, 2L);
    }

    // ---- Events ---------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        later(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        later(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        later(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastUse.remove(event.getPlayer().getUniqueId());
    }

    /** A click with one in hand (left or right, on a block or in the air) runs its command. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() == Action.PHYSICAL || event.getHand() != EquipmentSlot.HAND) {
            // The off hand never holds one; a block the main hand's item clicked is handled by the main hand's event.
            if (event.getHand() == EquipmentSlot.OFF_HAND && idOf(event.getPlayer().getInventory().getItemInMainHand()) != null) {
                event.setCancelled(true);
            }
            return;
        }
        String id = idOf(event.getItem());
        if (id == null) {
            return;
        }
        event.setCancelled(true);
        Player p = event.getPlayer();
        Entry entry = settings.items().stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
        long now = System.currentTimeMillis();
        Long last = lastUse.get(p.getUniqueId());
        if (entry == null || entry.command().isBlank() || !shouldHave(p) || (last != null && now - last < 400)) {
            return;
        }
        lastUse.put(p.getUniqueId(), now);
        p.performCommand(entry.command());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        boolean ours = idOf(event.getCurrentItem()) != null || idOf(event.getCursor()) != null;
        if (!ours && event.getHotbarButton() >= 0 && event.getWhoClicked() instanceof Player p) {
            ours = idOf(p.getInventory().getItem(event.getHotbarButton())) != null;
        }
        if (!ours && event.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND && event.getWhoClicked() instanceof Player p) {
            ours = idOf(p.getInventory().getItemInOffHand()) != null;
        }
        if (ours) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (idOf(event.getOldCursor()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (idOf(event.getItemDrop().getItemStack()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (idOf(event.getMainHandItem()) != null || idOf(event.getOffHandItem()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(item -> idOf(item) != null);
    }
}
