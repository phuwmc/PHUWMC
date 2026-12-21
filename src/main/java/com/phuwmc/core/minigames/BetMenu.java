package com.phuwmc.core.minigames;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Nano Games' BET menu. The first page shows the head of every player in the session: click
 * one to bet on them winning the next game. The second page asks how many coins. Nothing in
 * it can be taken; a click only ever runs {@link PartyGames#bet}.
 */
final class BetMenu implements Listener {

    /** Where the heads go: the middle seven slots of three rows. */
    private static final int[] HEAD_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};

    /** One open menu: what a click on each slot does ("player name" on the first page, "name amount" on the second). */
    static final class Holder implements InventoryHolder {
        private final Map<Integer, String[]> actions = new HashMap<>();
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final PHUWMCCore plugin;
    private final MinigamesModule m;

    BetMenu(PHUWMCCore plugin, MinigamesModule m) {
        this.plugin = plugin;
        this.m = m;
    }

    // ---- The bet item: a gold ingot in the hotbar while bets are open -----------------------------

    /** The middle of the hotbar. */
    private static final int BET_SLOT = 4;
    private final Set<UUID> holding = new java.util.HashSet<>();

    private org.bukkit.NamespacedKey betKey() {
        return new org.bukkit.NamespacedKey(plugin, "bet_item");
    }

    private boolean isBetItem(ItemStack stack) {
        return stack != null && stack.getType() == Material.GOLD_INGOT && stack.hasItemMeta()
                && stack.getItemMeta().getPersistentDataContainer().has(betKey(), org.bukkit.persistence.PersistentDataType.BYTE);
    }

    private ItemStack betItem() {
        ItemStack stack = item(Material.GOLD_INGOT, plugin.messages().raw("minigames.party.bet-item"),
                List.of(plugin.messages().raw("minigames.party.bet-item-lore")));
        ItemMeta meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(betKey(), org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        stack.setItemMeta(meta);
        return stack;
    }

    private void strip(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (isBetItem(inv.getItem(i))) {
                inv.setItem(i, null);
            }
        }
        if (isBetItem(p.getItemOnCursor())) {
            p.setItemOnCursor(null);
        }
    }

    /** Called once a second: exactly these players hold the bet item; everyone else who had it loses it. */
    void syncItems(java.util.Collection<Player> shouldHold) {
        Set<UUID> want = new java.util.HashSet<>();
        for (Player p : shouldHold) {
            want.add(p.getUniqueId());
        }
        for (UUID id : new ArrayList<>(holding)) {
            if (!want.contains(id)) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    strip(p);
                }
                holding.remove(id);
            }
        }
        for (Player p : shouldHold) {
            var inv = p.getInventory();
            boolean has = false;
            for (int i = 0; i < 9 && !has; i++) {
                has = isBetItem(inv.getItem(i));
            }
            if (!has) {
                int slot = empty(inv.getItem(BET_SLOT)) ? BET_SLOT : -1;
                for (int i = 0; i < 9 && slot < 0; i++) {
                    slot = empty(inv.getItem(i)) ? i : -1;
                }
                if (slot >= 0) {
                    inv.setItem(slot, betItem());
                    if (holding.add(p.getUniqueId())) {
                        inv.setHeldItemSlot(slot); // in hand straight away, the first time
                    }
                }
            }
            holding.add(p.getUniqueId());
        }
    }

    private static boolean empty(ItemStack stack) {
        return stack == null || stack.getType().isAir();
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(org.bukkit.event.player.PlayerInteractEvent event) {
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND || !isBetItem(event.getItem())) {
            return;
        }
        event.setCancelled(true);
        if (event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                || event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            open(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrop(org.bukkit.event.player.PlayerDropItemEvent event) {
        if (isBetItem(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    /** The bet item stays where it is: it can't be moved, stored or swapped to the other hand. */
    @EventHandler(priority = EventPriority.LOW)
    public void onMove(InventoryClickEvent event) {
        ItemStack hotbar = event.getHotbarButton() >= 0 ? event.getWhoClicked().getInventory().getItem(event.getHotbarButton()) : null;
        if (isBetItem(event.getCurrentItem()) || isBetItem(event.getCursor()) || isBetItem(hotbar)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onSwap(org.bukkit.event.player.PlayerSwapHandItemsEvent event) {
        if (isBetItem(event.getMainHandItem()) || isBetItem(event.getOffHandItem())) {
            event.setCancelled(true);
        }
    }

    /** One left over from a crash or a restart mid-session never stays. */
    @EventHandler
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        strip(event.getPlayer());
        holding.remove(event.getPlayer().getUniqueId());
    }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        name(meta, name, lore);
        stack.setItemMeta(meta);
        return stack;
    }

    private static void name(ItemMeta meta, String name, List<String> lore) {
        meta.displayName(Text.parse(name).decoration(TextDecoration.ITALIC, false));
        List<Component> lines = new ArrayList<>();
        for (String line : lore) {
            lines.add(Text.parse(line).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lines);
    }

    private ItemStack head(UUID id, String name, List<String> lore) {
        ItemStack stack = new ItemStack(Material.PLAYER_HEAD);
        if (stack.getItemMeta() instanceof SkullMeta meta) {
            Player online = Bukkit.getPlayer(id);
            PlayerProfile profile = online != null ? online.getPlayerProfile() : m.party().profileOf(id);
            if (profile != null) {
                meta.setPlayerProfile(profile);
            }
            name(meta, "<white><bold>" + Text.escape(name), lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** The first page: who (or which team or side) to bet on. Tells the player why when there is nothing to bet on. */
    void open(Player p) {
        PartyGames party = m.party();
        String game = party.betGame();
        List<com.phuwmc.core.minigames.framework.BetSide> sides = party.betSides();
        Map<UUID, String> targets = sides.isEmpty() ? party.betTargets(p) : Map.of();
        if (game == null || sides.isEmpty() && targets.isEmpty()) {
            plugin.messages().send(p, party.session() == null || !party.member(p.getUniqueId()) ? "minigames.party.no-bets" : "minigames.party.bets-closed");
            return;
        }
        int budget = party.betBudget(p.getUniqueId());
        if (budget <= 0) {
            plugin.messages().send(p, "minigames.party.bet-broke");
            return;
        }
        Holder holder = new Holder();
        int count = sides.isEmpty() ? targets.size() : sides.size();
        int rows = count <= 7 ? 3 : count <= 14 ? 4 : 5;
        String what = sides.isEmpty() ? "who wins next?" : "which side wins?";
        Inventory inv = Bukkit.createInventory(holder, rows * 9, Text.parse("<dark_gray><bold>BET</bold> <dark_gray>· " + what));
        holder.inventory = inv;
        String mine = party.betOf(p.getUniqueId());
        inv.setItem(4, item(Material.GOLD_INGOT, "<gold><bold>Your coins: " + budget, List.of(
                "<gray>Next game: " + game,
                mine == null ? "<gray>You haven't bet yet." : "<gray>Your bet: <white>" + Text.escape(mine),
                "",
                sides.isEmpty() ? "<gray>Pick the player you think will win." : "<gray>Pick the side you think will win.",
                "<gray>Right, and your stake comes back doubled.",
                "<gray>Wrong, and it is gone.")));
        if (!sides.isEmpty()) {
            // The sides, spread out in the middle row.
            int n = sides.size();
            int start = 13 - (n - 1);
            for (int i = 0; i < n && i < 5; i++) {
                var side = sides.get(i);
                int slot = start + i * 2;
                inv.setItem(slot, item(side.icon(), "<bold>" + side.name(), List.of("<gray>to win " + game, "", "<highlight>» Click to bet on them")));
                holder.actions.put(slot, new String[]{side.key()});
            }
        } else {
            int i = 0;
            for (Map.Entry<UUID, String> e : targets.entrySet()) {
                if (i >= HEAD_SLOTS.length || HEAD_SLOTS[i] >= rows * 9) {
                    break;
                }
                int slot = HEAD_SLOTS[i++];
                inv.setItem(slot, head(e.getKey(), e.getValue(), List.of("<gray>to win " + game, "", "<highlight>» Click to bet on them")));
                holder.actions.put(slot, new String[]{e.getValue()});
            }
        }
        p.openInventory(inv);
    }

    /** The second page: how many coins on this player or side (on = null for a side). */
    void openAmounts(Player p, UUID on, String side, String label) {
        PartyGames party = m.party();
        String game = party.betGame();
        int budget = party.betBudget(p.getUniqueId());
        if (game == null || budget <= 0) {
            plugin.messages().send(p, game == null ? "minigames.party.bets-closed" : "minigames.party.bet-broke");
            return;
        }
        String target = side != null ? side : label;
        Holder holder = new Holder();
        Inventory inv = Bukkit.createInventory(holder, 27, Text.parse("<dark_gray><bold>BET</bold> <dark_gray>· on " + Text.escape(label)));
        holder.inventory = inv;
        List<String> about = List.of("<gray>to win " + game, "<gray>You have <white>" + budget + "</white> coins.");
        if (on != null) {
            inv.setItem(4, head(on, label, about));
        } else {
            Material icon = Material.WHITE_WOOL;
            String name = label;
            for (var s : party.betSides()) {
                if (s.key().equals(side)) {
                    icon = s.icon();
                    name = s.name();
                }
            }
            inv.setItem(4, item(icon, "<bold>" + name, about));
        }
        // The set amounts (party.yml betting.amounts), then All in. One they can't afford is greyed out.
        List<Integer> amounts = party.betAmounts();
        Material[] icons = {Material.GOLD_NUGGET, Material.GOLD_INGOT, Material.RAW_GOLD, Material.GOLD_INGOT, Material.RAW_GOLD, Material.RAW_GOLD};
        int n = amounts.size() + 1;
        int start = 13 - (n - 1);
        if (n > 5) {
            start = 9 + (9 - n) / 2;
        }
        for (int i = 0; i < n; i++) {
            int slot = n > 5 ? start + i : start + i * 2;
            boolean all = i == amounts.size();
            int stake = all ? budget : amounts.get(i);
            if (!all && stake > budget) {
                inv.setItem(slot, item(Material.GRAY_DYE, "<dark_gray>" + stake + " coins", List.of("<gray>You only have " + budget + ".")));
                continue;
            }
            int pays = PartyScoring.winnings(stake, party.payoutFor(side));
            inv.setItem(slot, item(all ? Material.GOLD_BLOCK : icons[Math.min(i, icons.length - 1)],
                    "<gold><bold>" + (all ? "All in: " : "") + stake + " coins",
                    List.of("<gray>on <white>" + Text.escape(label), "<gray>Pays <gold>" + pays + "</gold> if they win.", "", "<highlight>» Click to bet")));
            holder.actions.put(slot, new String[]{target, String.valueOf(stake)});
        }
        inv.setItem(22, item(Material.ARROW, "<gray>Back", List.of(on != null ? "<gray>Pick another player." : "<gray>Pick another side.")));
        holder.actions.put(22, new String[0]);
        p.openInventory(inv);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player p) || event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        String[] action = holder.actions.get(event.getSlot());
        if (action == null) {
            return;
        }
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
        // A tick later: a menu must not be closed or swapped from inside its own click.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            if (action.length == 0) {
                open(p);
            } else if (action.length == 1) {
                m.party().bet(p, action[0], null);
            } else {
                p.closeInventory();
                m.party().bet(p, action[0], action[1]);
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }
}
