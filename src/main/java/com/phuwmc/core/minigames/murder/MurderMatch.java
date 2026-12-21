package com.phuwmc.core.minigames.murder;

import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;

/** One match of Murder Mystery: the roles, the weapons, the gold, and who is still alive. */
public final class MurderMatch extends SimpleMatch {

    enum Role { MURDERER, DETECTIVE, INNOCENT }

    private final MurderGame.Settings settings;
    private final Random random = new Random();
    private final NamespacedKey mark;
    private final Map<UUID, Role> roles = new HashMap<>();
    private UUID murderer, detective;
    /** Who has the Detective's bow now (the Detective, or an Innocent who picked it up). */
    private UUID bowHolder;
    private Item droppedBow;
    /** Gold point number -> the ingot lying there. */
    private final Map<Integer, UUID> gold = new HashMap<>();
    private final Map<UUID, Integer> goldTaken = new HashMap<>();
    private UUID murdererKiller;
    private boolean innocentsWon;
    private int nextGold;
    private boolean swordGiven;

    MurderMatch(MinigamesModule minigames, MurderGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
        this.mark = new NamespacedKey(minigames.plugin(), "murder_item");
    }

    @Override
    protected int startCountdown() {
        return settings.startCountdown();
    }

    @Override
    protected int maxSeconds() {
        return settings.maxSeconds();
    }

    @Override
    protected String rule() {
        return "One of you is the Murderer. Find out who before it's too late.";
    }

    @Override
    public boolean hidesNames() {
        return true;
    }

    Role role(UUID id) {
        return roles.getOrDefault(id, Role.INNOCENT);
    }

    @Override
    protected void setup() {
        List<UUID> ids = new ArrayList<>(alive());
        Collections.shuffle(ids, random);
        murderer = ids.get(0);
        detective = ids.size() > 1 ? ids.get(1) : null;
        for (UUID id : ids) {
            roles.put(id, id.equals(murderer) ? Role.MURDERER : id.equals(detective) ? Role.DETECTIVE : Role.INNOCENT);
        }
        bowHolder = detective;
        minigames.plugin().getLogger().info("Murder Mystery (" + arena.name() + "): Murderer " + plainName(murderer)
                + (detective == null ? ", no Detective" : ", Detective " + plainName(detective)) + ", " + ids.size() + " players.");
        // Each player is told only their own role, privately.
        for (Player p : alivePlayers()) {
            Role r = role(p.getUniqueId());
            String key = switch (r) {
                case MURDERER -> "minigames.murder.you-murderer";
                case DETECTIVE -> "minigames.murder.you-detective";
                case INNOCENT -> "minigames.murder.you-innocent";
            };
            minigames.plugin().messages().send(p, key, Placeholder.unparsed("seconds", String.valueOf(settings.swordDelay())),
                    Placeholder.unparsed("gold", String.valueOf(settings.goldNeeded())));
            title(p, switch (r) {
                case MURDERER -> "<red><bold>MURDERER";
                case DETECTIVE -> "<aqua><bold>DETECTIVE";
                case INNOCENT -> "<green><bold>INNOCENT";
            }, switch (r) {
                case MURDERER -> "<gray>Kill everyone. Don't get caught.";
                case DETECTIVE -> "<gray>Find the Murderer and shoot them.";
                case INNOCENT -> "<gray>Survive. Collect gold.";
            }, 60);
        }
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "role" -> viewer == null || !roles.containsKey(viewer.getUniqueId()) ? "-" : switch (role(viewer.getUniqueId())) {
                case MURDERER -> "Murderer";
                case DETECTIVE -> "Detective";
                case INNOCENT -> "Innocent";
            };
            case "gold" -> viewer == null ? "0" : String.valueOf(count(viewer, Material.GOLD_INGOT));
            case "detective" -> detective == null ? "-" : bowHolder != null ? "Has the bow" : droppedBow != null ? "Bow dropped!" : "Dead";
            default -> super.value(key, viewer);
        };
    }

    private ItemStack marked(Material m, String name, String kind) {
        ItemStack item = new ItemStack(m);
        item.editMeta(meta -> {
            meta.displayName(com.phuwmc.core.core.Text.parse(name).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            meta.setUnbreakable(true);
            meta.getPersistentDataContainer().set(mark, PersistentDataType.STRING, kind);
        });
        return item;
    }

    private String kind(ItemStack item) {
        return item == null || !item.hasItemMeta() ? null : item.getItemMeta().getPersistentDataContainer().get(mark, PersistentDataType.STRING);
    }

    private ItemStack detectiveBow() {
        ItemStack bow = marked(Material.BOW, "<aqua><bold>Detective's Bow", "bow");
        bow.addUnsafeEnchantment(Enchantment.INFINITY, 1);
        return bow;
    }

    @Override
    protected void equip(Player p) {
        if (!settings.locatorBar()) {
            com.phuwmc.core.minigames.framework.Locator.hide(p); // nobody is pointed at on the locator bar
        }
        if (settings.nightTime() >= 0) {
            p.setPlayerTime(settings.nightTime(), false); // night for the players of this game only
        }
        if (p.getUniqueId().equals(detective)) {
            giveBow(p);
        }
        if (p.getUniqueId().equals(murderer) && settings.swordDelay() <= 0) {
            giveSword(p);
        }
    }

    private void giveBow(Player p) {
        p.getInventory().setItem(1, detectiveBow());
        p.getInventory().setItem(9, new ItemStack(Material.ARROW));
    }

    private void giveSword(Player p) {
        p.getInventory().setItem(1, marked(Material.DIAMOND_SWORD, "<red><bold>Murderer's Sword", "sword"));
        minigames.plugin().messages().send(p, "minigames.murder.sword");
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 0.8f);
    }

    @Override
    protected void running() {
        // ">=" and a flag: a busy server can skip a second, and the sword must still come.
        if (!swordGiven && played() >= settings.swordDelay() && settings.swordDelay() > 0) {
            swordGiven = true;
            Player m = murderer == null ? null : Bukkit.getPlayer(murderer);
            if (m != null && isAlive(murderer)) {
                giveSword(m);
            }
        } else if (played() >= settings.swordDelay() && murderer != null && isAlive(murderer)) {
            // A round must always have an armed Murderer: if the sword went missing (another plugin
            // cleared the inventory, a kit was given over it...), it comes back, and the console says so.
            Player m = Bukkit.getPlayer(murderer);
            if (m != null && !hasKind(m, "sword") && !"sword".equals(kind(m.getItemOnCursor()))) {
                minigames.plugin().getLogger().warning("Murder Mystery (" + arena.name() + "): " + m.getName()
                        + "'s Murderer sword was missing from their inventory, so it was given again. Another plugin may be changing inventories in this arena.");
                giveSword(m);
            }
        }
        // Creepy sounds for everyone near the Murderer once they have the sword (murder.yml creepy-sounds).
        if (played() >= settings.swordDelay() && murderer != null && isAlive(murderer)) {
            Player m = Bukkit.getPlayer(murderer);
            if (m != null) {
                List<Player> others = new ArrayList<>(alivePlayers());
                others.remove(m);
                com.phuwmc.core.minigames.framework.Dread.tick(minigames.plugin(), settings.dread(), List.of(m), others, random);
            }
        }
        if (--nextGold <= 0) {
            nextGold = settings.goldEvery();
            spawnGold();
        }
        if (droppedBow != null && !droppedBow.isValid()) {
            // The dropped bow fell out of the world or was taken away: back at a spawn.
            droppedBow = null;
            dropBow(point("spawn", 1 + random.nextInt(Math.max(1, arena.points("spawn").size()))));
        }
    }

    /** A gold ingot at a gold point that has none, while there are fewer than the most allowed. */
    private void spawnGold() {
        Map<Integer, Pos> points = new TreeMap<>(arena.points("gold"));
        gold.values().removeIf(id -> {
            Entity e = Bukkit.getEntity(id);
            return e == null || !e.isValid();
        });
        gold.keySet().removeIf(n -> !points.containsKey(n));
        if (points.isEmpty() || gold.size() >= settings.goldMax()) {
            return;
        }
        List<Integer> free = new ArrayList<>(points.keySet());
        free.removeAll(gold.keySet());
        if (free.isEmpty()) {
            return;
        }
        int n = free.get(random.nextInt(free.size()));
        Location at = points.get(n).location();
        if (at == null) {
            return;
        }
        Item item = at.getWorld().dropItem(at, marked(Material.GOLD_INGOT, "<gold>Gold", "gold"), i -> {
            i.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
            i.setPersistent(false);
            i.setUnlimitedLifetime(true);
            i.setCanMobPickup(false);
        });
        gold.put(n, item.getUniqueId());
    }

    private static String plainName(UUID id) {
        String n = id == null ? null : Bukkit.getOfflinePlayer(id).getName();
        return n == null ? String.valueOf(id) : n;
    }

    /** Gold: anyone but the Murderer. The dropped bow: an Innocent. Nothing else. */
    @Override
    public boolean pickingUp(Player p, Item item) {
        String kind = kind(item.getItemStack());
        UUID id = p.getUniqueId();
        if ("gold".equals(kind)) {
            if (id.equals(murderer)) {
                return false;
            }
            gold.values().remove(item.getUniqueId());
            goldTaken.merge(id, item.getItemStack().getAmount(), Integer::sum);
            Bukkit.getScheduler().runTask(minigames.plugin(), () -> checkGold(p));
            return true;
        }
        if ("bow".equals(kind)) {
            if (role(id) == Role.MURDERER || bowHolder != null || p.getInventory().contains(Material.BOW)) {
                return false;
            }
            item.remove();
            droppedBow = null;
            bowHolder = id;
            giveBow(p);
            tell("minigames.murder.bow-taken");
            p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_CHAIN, 1f, 1.2f);
            return false; // given by hand, so it lands in the right slot with its arrow
        }
        return false;
    }

    /** Enough gold buys the wooden sword (once; more gold is kept). */
    private void checkGold(Player p) {
        if (!p.isOnline() || !isAlive(p.getUniqueId()) || state() != MatchState.RUNNING) {
            return;
        }
        if (count(p, Material.GOLD_INGOT) >= settings.goldNeeded() && !hasKind(p, "knock")) {
            take(p, Material.GOLD_INGOT, settings.goldNeeded());
            ItemStack sword = marked(Material.WOODEN_SWORD, "<yellow><bold>Knockback Sword", "knock");
            if (settings.knockback() > 0) {
                sword.addUnsafeEnchantment(Enchantment.KNOCKBACK, settings.knockback());
            }
            p.getInventory().setItem(2, sword);
            minigames.plugin().messages().send(p, "minigames.murder.knock-sword", Placeholder.unparsed("gold", String.valueOf(settings.goldNeeded())));
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);
        }
    }

    private static int count(Player p, Material m) {
        int n = 0;
        for (ItemStack i : p.getInventory().getContents()) {
            if (i != null && i.getType() == m) {
                n += i.getAmount();
            }
        }
        return n;
    }

    private static void take(Player p, Material m, int n) {
        ItemStack[] items = p.getInventory().getContents();
        for (int i = 0; i < items.length && n > 0; i++) {
            if (items[i] != null && items[i].getType() == m) {
                int used = Math.min(n, items[i].getAmount());
                items[i].setAmount(items[i].getAmount() - used);
                n -= used;
                p.getInventory().setItem(i, items[i].getAmount() <= 0 ? null : items[i]);
            }
        }
    }

    private boolean hasKind(Player p, String kind) {
        for (ItemStack i : p.getInventory().getContents()) {
            if (kind.equals(kind(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The Murderer's sword kills in one hit. The Knockback Sword pushes but never hurts. Nothing else
     * hurts (arrows are dealt with when they hit, below); falling into the void is still out.
     */
    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
            return;
        }
        if (attacker != null && attacker != victim && event instanceof EntityDamageByEntityEvent by && by.getDamager() == attacker) {
            String held = kind(attacker.getInventory().getItemInMainHand());
            if ("sword".equals(held) && attacker.getUniqueId().equals(murderer)) {
                event.setDamage(1000.0);
                return;
            }
            if ("knock".equals(held)) {
                event.setDamage(0.0);
                return;
            }
        }
        event.setCancelled(true);
    }

    /**
     * The bow's arrow kills the Murderer in one hit. An arrow that hits an Innocent does nothing to
     * them; with murder.yml's detective.shooting-an-innocent-kills-you, whoever shot it dies instead.
     */
    @Override
    public void projectileHit(Player shooter, ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof AbstractArrow arrow)) {
            return;
        }
        if (event.getHitEntity() instanceof Player victim && victim.getUniqueId().equals(murderer)) {
            if (arrowKill(shooter, event)) {
                return;
            }
        }
        event.setCancelled(true);
        arrow.remove();
        if (settings.misfireKills() && event.getHitEntity() instanceof Player victim && victim != shooter
                && isAlive(victim.getUniqueId()) && isAlive(shooter.getUniqueId()) && state() == MatchState.RUNNING
                && !shooter.getUniqueId().equals(murderer)) {
            misfired = shooter.getUniqueId();
            eliminate(shooter, null, "misfire");
        }
    }

    /** Whoever just shot an Innocent (and died for it). */
    private UUID misfired;

    @Override
    public void shot(Player p, org.bukkit.event.entity.EntityShootBowEvent event) {
        if (settings.reloadTicks() > 0) {
            p.setCooldown(Material.BOW, settings.reloadTicks());
        }
    }

    @Override
    protected void out(Player p, Player killer, String reason) {
        UUID id = p.getUniqueId();
        // Who killed whom stays a secret: the Murderer's name is never in it.
        if (id.equals(murderer)) {
            murdererKiller = killer == null ? null : killer.getUniqueId();
            if (!reason.equals("left")) {
                innocentsWon = true;
            }
            tell(reason.equals("left") ? "minigames.murder.murderer-left" : "minigames.murder.murderer-killed",
                    Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("killer", killer == null ? "someone" : killer.getName()));
        } else if (reason.equals("misfire") && id.equals(misfired)) {
            tell("minigames.murder.misfire", Placeholder.unparsed("player", p.getName()),
                    Placeholder.unparsed("left", String.valueOf(alive().size())));
        } else {
            tell(reason.equals("left") ? "minigames.round.out-left" : "minigames.murder.killed", Placeholder.unparsed("player", p.getName()),
                    Placeholder.unparsed("left", String.valueOf(alive().size())));
        }
        if (p.isOnline() && !reason.equals("left")) {
            title(p, "<red><bold>YOU DIED", "<gray>You're back in the next game", 50);
        }
        if (id.equals(bowHolder)) {
            bowHolder = null;
            dropBow(p.getLocation());
        }
        // Everyone else left alive: the game ends now.
        if (state() == MatchState.RUNNING && id.equals(murderer)) {
            endInnocents();
        }
    }

    private void dropBow(Location at) {
        if (at == null || at.getWorld() == null || state() != MatchState.RUNNING) {
            return;
        }
        droppedBow = at.getWorld().dropItem(at, detectiveBow(), i -> {
            i.setPersistent(false);
            i.setUnlimitedLifetime(true);
            i.setGlowing(true);
            i.setCanMobPickup(false);
            i.setPickupDelay(20);
        });
        tell("minigames.murder.bow-dropped");
    }

    private void endInnocents() {
        innocentsWon = true;
        UUID w = murdererKiller != null && isAlive(murdererKiller) ? murdererKiller : null;
        if (w == null) {
            for (UUID id : alive()) {
                w = id;
                break;
            }
        }
        finish(w);
    }

    /** The time is up and the Murderer is still alive: the Murderer wins. */
    @Override
    protected void timeUp() {
        if (murderer != null && isAlive(murderer)) {
            finish(murderer);
        } else {
            endInnocents();
        }
    }

    /** Nano Games bets: the Murderer; the Detective if they stopped the Murderer; else the Innocents. */
    @Override
    public String betWinner() {
        if (!innocentsWon) {
            return murderer != null && murderer.equals(winner()) ? "murderer" : null;
        }
        return detective != null && detective.equals(murdererKiller) ? "detective" : "innocents";
    }

    @Override
    public boolean won(UUID id) {
        return innocentsWon ? !id.equals(murderer) && isAlive(id) : id.equals(murderer) && murderer.equals(winner());
    }

    /**
     * The Innocents won: everyone still alive shares first place, then whoever died last. The
     * Murderer won: the Murderer, then everyone still alive (time ran out), then whoever died last.
     */
    @Override
    public List<List<UUID>> standings() {
        List<List<UUID>> out = new ArrayList<>();
        List<UUID> still = new ArrayList<>();
        for (UUID id : alive()) {
            if (!id.equals(murderer) && !left(id)) {
                still.add(id);
            }
        }
        if (!innocentsWon && murderer != null && !left(murderer) && isAlive(murderer)) {
            out.add(List.of(murderer));
        }
        if (!still.isEmpty()) {
            out.add(still);
        }
        List<UUID> gone = eliminatedInOrder();
        for (int i = gone.size() - 1; i >= 0; i--) {
            UUID id = gone.get(i);
            if (!left(id) && !still.contains(id) && !(out.size() > 0 && out.get(0).contains(id))) {
                out.add(List.of(id));
            }
        }
        return out;
    }

    @Override
    public long bonusCoins(UUID id) {
        return (id.equals(murdererKiller) ? settings.murdererBonus() : 0)
                + (won(id) ? innocentsWon ? settings.innocentsWin() : settings.murdererWins() : 0);
    }

    @Override
    protected void cleanup() {
        if (droppedBow != null) {
            droppedBow.remove();
        }
        for (UUID id : gold.values()) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) {
                e.remove();
            }
        }
        gold.clear();
    }

    @Override
    protected void announce() {
        String m = murderer == null ? "?" : names().getOrDefault(murderer, "?");
        String d = detective == null ? "nobody" : names().getOrDefault(detective, "?");
        tell(innocentsWon ? "minigames.murder.innocents-win" : "minigames.murder.murderer-wins", Placeholder.unparsed("murderer", m),
                Placeholder.unparsed("detective", d));
        for (Player p : online()) {
            boolean won = won(p.getUniqueId());
            title(p, won ? "<gold><bold>VICTORY" : "<red><bold>GAME OVER", innocentsWon ? "<green>The Innocents win" : "<red>The Murderer wins", 60);
            p.playSound(p.getLocation(), won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1f);
        }
    }

    UUID murderer() {
        return murderer;
    }

    UUID detective() {
        return detective;
    }
}
