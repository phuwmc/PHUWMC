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
        /** Set in the menu to vote for the next game. */
        private PartyGames.Vote vote;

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

    // ---- One slot, the next thing to do: Play at the hub, the bet ingot while bets are open; Leave while waiting ----

    /** The middle of the hotbar, and its last slot (Leave). */
    private static final int MAIN_SLOT = 4, LEAVE_SLOT = 8;
    private static final List<String> KINDS = List.of("bet", "play", "leave", "watch", "next");
    private final Map<String, Set<UUID>> holding = new HashMap<>();

    private org.bukkit.NamespacedKey slotKey() {
        return new org.bukkit.NamespacedKey(plugin, "bet_item");
    }

    /** Which of our items this is ("bet", "play", "leave"), or null. */
    private String kindOf(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) {
            return null;
        }
        var data = stack.getItemMeta().getPersistentDataContainer();
        if (data.has(slotKey(), org.bukkit.persistence.PersistentDataType.STRING)) {
            return data.get(slotKey(), org.bukkit.persistence.PersistentDataType.STRING);
        }
        // 3.42 to 3.46 marked the bet ingot with a byte.
        return data.has(slotKey(), org.bukkit.persistence.PersistentDataType.BYTE) ? "bet" : null;
    }

    private ItemStack slotItem(String kind) {
        Material material = switch (kind) {
            case "play" -> Material.EMERALD;
            case "watch" -> Material.COMPASS;
            case "leave" -> Material.RED_BED;
            case "next" -> Material.PAPER;
            default -> Material.GOLD_INGOT;
        };
        ItemStack stack = item(material, plugin.messages().raw("minigames.party." + kind + "-item"),
                List.of(plugin.messages().raw("minigames.party." + kind + "-item-lore")));
        ItemMeta meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(slotKey(), org.bukkit.persistence.PersistentDataType.STRING, kind);
        if (kind.equals("bet")) {
            meta.setEnchantmentGlintOverride(true); // it shines, as it is only there for a moment
        }
        stack.setItemMeta(meta);
        return stack;
    }

    private void strip(Player p, String kind) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            String is = kindOf(inv.getItem(i));
            if (is != null && (kind == null || kind.equals(is))) {
                inv.setItem(i, null);
            }
        }
        String cursor = kindOf(p.getItemOnCursor());
        if (cursor != null && (kind == null || kind.equals(cursor))) {
            p.setItemOnCursor(null);
        }
    }

    /** Called once a second: exactly these players hold the bet item; everyone else who had it loses it. */
    void syncItems(java.util.Collection<Player> shouldHold) {
        sync("bet", shouldHold, MAIN_SLOT, true);
    }

    /** The same for the vote on the next game, in the pause between two games. */
    void syncVote(java.util.Collection<Player> shouldHold) {
        sync("next", shouldHold, MAIN_SLOT, true);
    }

    /** The Play item (at the hub, not in a game) and the Leave item (waiting for a session to start). */
    void syncPlay(java.util.Collection<Player> idle, java.util.Collection<Player> waiting, java.util.Collection<Player> ghosts) {
        sync("play", idle, MAIN_SLOT, false);
        List<Player> leave = new ArrayList<>(waiting);
        leave.addAll(ghosts);
        sync("leave", leave, LEAVE_SLOT, false);
        // Ghosts (watching a match as themselves): the list of players to fly to, in the first slot.
        // Not in a viewing room: it would put them in the middle of the match.
        sync("watch", ghosts.stream().filter(p -> m.runtime().matchOf(p.getUniqueId()) instanceof com.phuwmc.core.minigames.framework.Match in && !in.viewingRoom()).toList(), 0, false);
    }

    private void sync(String kind, java.util.Collection<Player> shouldHold, int preferred, boolean toHand) {
        Set<UUID> has = holding.computeIfAbsent(kind, k -> new java.util.HashSet<>());
        Set<UUID> want = new java.util.HashSet<>();
        for (Player p : shouldHold) {
            want.add(p.getUniqueId());
        }
        for (UUID id : new ArrayList<>(has)) {
            if (!want.contains(id)) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    strip(p, kind);
                }
                has.remove(id);
            }
        }
        for (Player p : shouldHold) {
            var inv = p.getInventory();
            boolean there = false;
            for (int i = 0; i < 9 && !there; i++) {
                there = kind.equals(kindOf(inv.getItem(i)));
            }
            if (!there) {
                int slot = empty(inv.getItem(preferred)) ? preferred : -1;
                for (int i = 0; i < 9 && slot < 0 && toHand; i++) {
                    slot = empty(inv.getItem(i)) ? i : -1;
                }
                if (slot >= 0) {
                    inv.setItem(slot, slotItem(kind));
                    if (toHand && has.add(p.getUniqueId())) {
                        inv.setHeldItemSlot(slot); // in hand straight away, the first time
                        if (kind.equals("bet")) {
                            p.playSound(p.getLocation(), org.bukkit.Sound.BLOCK_NOTE_BLOCK_BELL, 0.6f, 1.6f);
                        }
                    }
                }
            }
            has.add(p.getUniqueId());
        }
    }

    private static boolean empty(ItemStack stack) {
        return stack == null || stack.getType().isAir();
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(org.bukkit.event.player.PlayerInteractEvent event) {
        String kind = event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND ? kindOf(event.getItem()) : null;
        if (kind == null) {
            return;
        }
        event.setCancelled(true);
        if (m.wasClickUsed(event.getPlayer().getUniqueId())) {
            return; // the game used this click (someone who is out, working at a console)
        }
        if (event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                || event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            switch (kind) {
                case "play" -> event.getPlayer().performCommand("game");
                case "leave" -> event.getPlayer().performCommand("leave");
                case "next" -> m.party().vote(event.getPlayer(), null);
                case "watch" -> m.runtime().openWatchMenu(event.getPlayer());
                default -> open(event.getPlayer());
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrop(org.bukkit.event.player.PlayerDropItemEvent event) {
        if (kindOf(event.getItemDrop().getItemStack()) != null) {
            event.setCancelled(true);
        }
    }

    /** These items stay where they are: they can't be moved, stored or swapped to the other hand. */
    @EventHandler(priority = EventPriority.LOW)
    public void onMove(InventoryClickEvent event) {
        ItemStack hotbar = event.getHotbarButton() >= 0 ? event.getWhoClicked().getInventory().getItem(event.getHotbarButton()) : null;
        if (kindOf(event.getCurrentItem()) != null || kindOf(event.getCursor()) != null || kindOf(hotbar) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onSwap(org.bukkit.event.player.PlayerSwapHandItemsEvent event) {
        if (kindOf(event.getMainHandItem()) != null || kindOf(event.getOffHandItem()) != null) {
            event.setCancelled(true);
        }
    }

    /** One left over from a crash or a restart mid-session never stays. */
    @EventHandler
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        strip(event.getPlayer(), null);
        for (Set<UUID> each : holding.values()) {
            each.remove(event.getPlayer().getUniqueId());
        }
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
            plugin.messages().send(p, party.session() == null || !party.member(p.getUniqueId()) ? "minigames.party.no-bets" : party.betsClosed());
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
        boolean whole = party.betsOnWinner();
        String what = whole ? "who wins it all?" : sides.isEmpty() ? "who wins next?" : "which side wins?";
        Inventory inv = Bukkit.createInventory(holder, rows * 9, Text.parse("<dark_gray><bold>BET</bold> <dark_gray>· " + what));
        holder.inventory = inv;
        String mine = party.betOf(p.getUniqueId());
        inv.setItem(4, whole ? item(Material.GOLD_INGOT, "<gold><bold>Who wins the session?", List.of(
                mine == null ? "<gray>You haven't bet yet." : "<gray>Your bet: <white>" + Text.escape(mine),
                "",
                "<gray>One bet, for all the games together.",
                "<gray>Whoever wins less often pays more.",
                "<gray>You can back yourself.",
                "",
                "<gray>You can bet up to <gold>" + budget + "</gold> of your coins.")) : item(Material.GOLD_INGOT, "<gold><bold>Your coins: " + budget, List.of(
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
                int[] record = party.record(e.getKey());
                inv.setItem(slot, head(e.getKey(), e.getValue(), whole ? List.of("<gray>Pays <gold><bold>x" + times(party.payoutFor(e.getKey(), null)),
                        record[1] == 0 ? "<gray>New here" : "<gray>Won <white>" + record[0] + "</white> of " + record[1] + (record[1] == 1 ? " session" : " sessions"), "",
                        e.getKey().equals(p.getUniqueId()) ? "<highlight>» Click to back yourself" : "<highlight>» Click to bet on them") : List.of("<gray>to win " + game, "", "<highlight>» Click to bet on them")));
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
            plugin.messages().send(p, game == null ? party.betsClosed() : "minigames.party.bet-broke");
            return;
        }
        String target = side != null ? side : label;
        Holder holder = new Holder();
        Inventory inv = Bukkit.createInventory(holder, 27, Text.parse("<dark_gray><bold>BET</bold> <dark_gray>· on " + Text.escape(label)));
        holder.inventory = inv;
        List<String> about = party.betsOnWinner() ? List.of("<gray>to win " + game, "<gray>Pays <gold>x" + times(party.payoutFor(on, side)), "<gray>You can bet up to <white>" + budget + "</white> coins.")
                : List.of("<gray>to win " + game, "<gray>You have <white>" + budget + "</white> coins.");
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
                inv.setItem(slot, item(Material.GRAY_DYE, "<dark_gray>" + stake + " coins", List.of("<gray>You can bet up to " + budget + ".")));
                continue;
            }
            int pays = PartyScoring.winnings(stake, party.payoutFor(on, side));
            inv.setItem(slot, item(all ? Material.GOLD_BLOCK : icons[Math.min(i, icons.length - 1)],
                    "<gold><bold>" + (all ? party.betsOnWinner() ? "The most: " : "All in: " : "") + stake + " coins",
                    List.of("<gray>on <white>" + Text.escape(label), "<gray>Pays <gold>" + pays + "</gold> if they win.", "", "<highlight>» Click to bet")));
            holder.actions.put(slot, new String[]{target, String.valueOf(stake)});
        }
        inv.setItem(22, item(Material.ARROW, "<gray>Back", List.of(on != null ? "<gray>Pick another player." : "<gray>Pick another side.")));
        holder.actions.put(22, new String[0]);
        p.openInventory(inv);
    }

    /** 2.5, but 6 and not 6.0. */
    static String times(double pays) {
        return pays == Math.rint(pays) ? String.valueOf((long) pays) : String.valueOf(pays);
    }

    // ---- The vote for the next game ---------------------------------------------------------------

    void openVote(Player p) {
        PartyGames.Vote vote = m.party().vote();
        if (vote == null || !m.party().member(p.getUniqueId())) {
            plugin.messages().send(p, "minigames.party.no-vote");
            return;
        }
        Holder holder = new Holder();
        holder.vote = vote;
        holder.inventory = Bukkit.createInventory(holder, 27, Text.parse("<dark_gray><bold>VOTE</bold> <dark_gray>· the next game"));
        fillVote(p, holder);
        p.openInventory(holder.inventory);
    }

    /** Someone voted: whoever has the menu open sees the new numbers. */
    void redrawVote(Player p) {
        if (p.getOpenInventory().getTopInventory().getHolder() instanceof Holder holder && holder.vote != null && holder.vote == m.party().vote()) {
            fillVote(p, holder);
        }
    }

    void closeVote(Player p) {
        if (p.getOpenInventory().getTopInventory().getHolder() instanceof Holder holder && holder.vote != null) {
            p.closeInventory();
        }
    }

    private void fillVote(Player p, Holder holder) {
        PartyGames.Vote vote = holder.vote;
        Integer mine = vote.by.get(p.getUniqueId());
        int n = vote.choices.size();
        for (int i = 0; i < n; i++) {
            String game = vote.choices.get(i)[0];
            var info = m.party().info(game);
            int votes = vote.votes(i), slot = 13 - (n - 1) + i * 2;
            List<String> lore = new ArrayList<>();
            info.description().forEach(line -> lore.add("<gray>" + line));
            lore.add("");
            if (game.equals(plugin.gameWeek().game())) {
                lore.add("<gold>★ Game of the week");
            }
            lore.add("<white>" + votes + "<gray>" + (votes == 1 ? " vote" : " votes"));
            lore.add(mine != null && mine == i ? "<green>✔ Your vote" : "<highlight>» Click to vote");
            ItemStack stack = item(com.phuwmc.core.core.gui.Items.material(info.material(), Material.PAPER), info.name(), lore);
            stack.setAmount(Math.max(1, Math.min(votes, stack.getMaxStackSize())));
            stack.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, mine != null && mine == i);
            holder.inventory.setItem(slot, stack);
            holder.actions.put(slot, new String[]{String.valueOf(i + 1)});
        }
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
            if (holder.vote != null) {
                m.party().vote(p, holder.vote == m.party().vote() ? action[0] : null);
            } else if (action.length == 0) {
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
