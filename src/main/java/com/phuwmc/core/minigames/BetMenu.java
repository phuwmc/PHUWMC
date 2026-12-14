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
 * Party Games' BET menu. The first page shows the head of every player in the session: click
 * one to bet on them winning the next game. The second page asks how many coins. Nothing in
 * it can be taken; a click only ever runs {@link PartyGames#bet}.
 */
final class BetMenu implements Listener {

    /** Where the heads go: the middle seven slots of three rows. */
    private static final int[] HEAD_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};

    /** One open menu: what a click on each slot does ("player name" on the first page, "name amount" on the second). */
    private static final class Holder implements InventoryHolder {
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

    /** The first page: who to bet on. Tells the player why when there is nothing to bet on. */
    void open(Player p) {
        PartyGames party = m.party();
        String game = party.betGame();
        Map<UUID, String> targets = party.betTargets(p);
        if (game == null || targets.isEmpty()) {
            plugin.messages().send(p, party.session() == null || !party.member(p.getUniqueId()) ? "minigames.party.no-bets" : "minigames.party.bets-closed");
            return;
        }
        int budget = party.betBudget(p.getUniqueId());
        if (budget <= 0) {
            plugin.messages().send(p, "minigames.party.bet-broke");
            return;
        }
        Holder holder = new Holder();
        int rows = targets.size() <= 7 ? 3 : targets.size() <= 14 ? 4 : 5;
        Inventory inv = Bukkit.createInventory(holder, rows * 9, Text.parse("<dark_gray><bold>BET</bold> <dark_gray>· who wins next?"));
        holder.inventory = inv;
        String mine = party.betOf(p.getUniqueId());
        inv.setItem(4, item(Material.GOLD_INGOT, "<gold><bold>Your coins: " + budget, List.of(
                "<gray>Next game: " + game,
                mine == null ? "<gray>You haven't bet yet." : "<gray>Your bet: <white>" + Text.escape(mine),
                "",
                "<gray>Pick the player you think will win.",
                "<gray>Right, and your stake comes back multiplied.",
                "<gray>Wrong, and it is gone.")));
        int i = 0;
        for (Map.Entry<UUID, String> e : targets.entrySet()) {
            if (i >= HEAD_SLOTS.length || HEAD_SLOTS[i] >= rows * 9) {
                break;
            }
            int slot = HEAD_SLOTS[i++];
            inv.setItem(slot, head(e.getKey(), e.getValue(), List.of("<gray>to win " + game, "", "<highlight>» Click to bet on them")));
            holder.actions.put(slot, new String[]{e.getValue()});
        }
        p.openInventory(inv);
    }

    /** The second page: how many coins on this player. */
    void openAmounts(Player p, UUID target, String name) {
        PartyGames party = m.party();
        String game = party.betGame();
        int budget = party.betBudget(p.getUniqueId());
        if (game == null || budget <= 0) {
            plugin.messages().send(p, game == null ? "minigames.party.bets-closed" : "minigames.party.bet-broke");
            return;
        }
        Holder holder = new Holder();
        Inventory inv = Bukkit.createInventory(holder, 27, Text.parse("<dark_gray><bold>BET</bold> <dark_gray>· on " + Text.escape(name)));
        holder.inventory = inv;
        inv.setItem(4, head(target, name, List.of("<gray>to win " + game, "<gray>You have <white>" + budget + "</white> coins.")));
        // A quarter, a half, everything: without the same amount twice when there are only a few coins.
        Set<Integer> stakes = new LinkedHashSet<>(List.of(Math.max(1, budget / 4), Math.max(1, budget / 2), budget));
        int[] slots = stakes.size() == 3 ? new int[]{11, 13, 15} : stakes.size() == 2 ? new int[]{12, 14} : new int[]{13};
        Material[] icons = {Material.GOLD_NUGGET, Material.GOLD_INGOT, Material.GOLD_BLOCK};
        int i = 0;
        for (int stake : stakes) {
            boolean all = stake == budget;
            inv.setItem(slots[i], item(icons[all ? 2 : Math.min(i, 1)], "<gold><bold>" + (all ? "All in: " : "") + stake + " coins",
                    List.of("<gray>on <white>" + Text.escape(name), "", "<highlight>» Click to bet")));
            holder.actions.put(slots[i], new String[]{name, String.valueOf(stake)});
            i++;
        }
        inv.setItem(22, item(Material.ARROW, "<gray>Back", List.of("<gray>Pick another player.")));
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
