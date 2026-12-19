package com.phuwmc.core.minigames.ctw;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.ctw.WoolRules.State;
import com.phuwmc.core.minigames.ctw.WoolRules.Team;
import com.phuwmc.core.minigames.ctw.WoolRules.Wool;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.TeamBalancer;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * One match of Capture the Wool. The rules of who may take, drop and score a wool are in
 * {@link WoolRules}; this class is what players see of them: the wool as a block at its base,
 * as an item in the carrier's hotbar, or lying where its carrier died, and the monument slots.
 */
public final class CtwMatch extends Match {

    /** The hotbar place of the wool you are carrying. */
    static final int WOOL_SLOT = 8;

    private final CtwGame.Settings settings;
    private final WoolRules rules;
    private final NamespacedKey woolKey, bowKey;
    private final Map<UUID, Team> teams = new HashMap<>();
    private final Map<UUID, Integer> spawnSlot = new HashMap<>();
    /** The dropped wool of each team, while it lies somewhere. */
    private final Map<Team, Item> dropped = new EnumMap<>(Team.class);
    /** The monument slots that hold a captured wool ("x,y,z"). */
    private final Set<String> filled = new HashSet<>();
    /** The server tick until which a player who just respawned can't be hurt. */
    private final Map<UUID, Integer> safeUntil = new HashMap<>();
    /** The last arrow from a bow that hit each player: who shot it, and when. */
    private final Map<UUID, Object[]> lastArrow = new HashMap<>();
    private final Map<UUID, Integer> lastDeath = new HashMap<>();
    /** Players glowing because they carry a wool, and the team colour they glow in. */
    private final Map<UUID, Team> glowing = new HashMap<>();
    private int countdown;
    private Team winningTeam;
    /** Time ran out level: the next capture or kill wins. The second it began, or -1. */
    private long suddenDeathFrom = -1;

    CtwMatch(MinigamesModule minigames, CtwGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
        // A team can't need more captures than the smaller monument has slots.
        // Slots set in the same block count once: a captured wool stays in its slot.
        int slots = Math.min(arena.points("redmonument").size() - arena.sharedBlocks("redmonument").size(),
                arena.points("bluemonument").size() - arena.sharedBlocks("bluemonument").size());
        this.rules = new WoolRules(Math.max(1, Math.min(settings.capturesToWin(), slots)), settings.perfectMinPlayers());
        this.woolKey = new NamespacedKey(minigames.plugin(), "ctw_wool");
        this.bowKey = new NamespacedKey(minigames.plugin(), "ctw_bow");
    }

    // ---- Teams, places --------------------------------------------------------------------------

    /** Party Games bets: the team of the winner, or none for a draw. */
    @Override
    public String betWinner() {
        UUID w = winner();
        Team t = w == null ? null : team(w);
        return t == null ? null : t == Team.RED ? "red" : "blue";
    }

    Team team(UUID id) {
        return teams.get(id);
    }

    private static String key(Team t) {
        return t == Team.RED ? "red" : "blue";
    }

    private static String colour(Team t) {
        return t == Team.RED ? "<#FF5555>" : "<#5599FF>";
    }

    private static String name(Team t) {
        return t == Team.RED ? "Red" : "Blue";
    }

    private static Material woolOf(Team t) {
        return t == Team.RED ? Material.RED_WOOL : Material.BLUE_WOOL;
    }

    private String coloured(Player p) {
        Team t = team(p.getUniqueId());
        return (t == null ? "<white>" : colour(t)) + Text.escape(p.getName());
    }

    private Location spawn(UUID id) {
        List<Pos> points = new ArrayList<>(new TreeMap<>(arena.points(key(team(id)))).values());
        return points.get(spawnSlot.getOrDefault(id, 0) % points.size()).location();
    }

    /** The block a team's wool sits in while it is at its base. */
    private Block home(Team t) {
        Pos p = new TreeMap<>(arena.points(key(t) + "wool")).firstEntry().getValue();
        return world().getBlockAt(p.blockX(), p.blockY(), p.blockZ());
    }

    private List<Block> slots(Team t) {
        List<Block> out = new ArrayList<>();
        for (Pos p : new TreeMap<>(arena.points(key(t) + "monument")).values()) {
            out.add(world().getBlockAt(p.blockX(), p.blockY(), p.blockZ()));
        }
        return out;
    }

    private static boolean same(Block a, Block b) {
        return a.getWorld().equals(b.getWorld()) && a.getX() == b.getX() && a.getY() == b.getY() && a.getZ() == b.getZ();
    }

    private static String at(Block b) {
        return b.getX() + "," + b.getY() + "," + b.getZ();
    }

    /** Whose monument this block is a slot of, or null. */
    private Team slotOf(Block b) {
        for (Team t : Team.values()) {
            for (Block s : slots(t)) {
                if (same(s, b)) {
                    return t;
                }
            }
        }
        return null;
    }

    /** Which team's wool base this block is, or null. */
    private Team homeOf(Block b) {
        for (Team t : Team.values()) {
            if (same(home(t), b)) {
                return t;
            }
        }
        return null;
    }

    // ---- Start ----------------------------------------------------------------------------------

    /** Even teams; players of the same PHUWMC team stay together when that keeps the sides even. */
    @Override
    protected void arrange(List<Player> players) {
        List<UUID> ids = new ArrayList<>();
        for (Player p : players) {
            ids.add(p.getUniqueId());
        }
        var s = minigames.settings();
        Map<UUID, Integer> sides = TeamBalancer.assign(ids, minigames::partyOf, 2, s.keepParties(), s.maxTeamDifference());
        int[] next = new int[2];
        for (UUID id : ids) {
            int side = sides.get(id);
            teams.put(id, side == 0 ? Team.RED : Team.BLUE);
            spawnSlot.put(id, next[side]++);
        }
    }

    @Override
    protected void prepare(Player p, int place) {
        UUID id = p.getUniqueId();
        teams.putIfAbsent(id, place % 2 == 1 ? Team.RED : Team.BLUE);
        minigames.move(p, spawn(id));
        kit(p);
    }

    @Override
    protected void prepared() {
        emptyContainers();
        // Both wool at their bases, and every monument slot empty.
        for (Team t : Team.values()) {
            home(t).setType(woolOf(t), false);
            for (Block slot : slots(t)) {
                slot.setType(Material.AIR, false);
            }
        }
        countdown = settings.startCountdown();
        for (Player p : alivePlayers()) {
            Team t = team(p.getUniqueId());
            minigames.plugin().messages().send(p, "minigames.ctw.your-team", Placeholder.parsed("team", colour(t) + name(t)),
                    Placeholder.parsed("other", colour(t.other()) + name(t.other())), Placeholder.unparsed("target", String.valueOf(rules.target())));
        }
        tell("minigames.ctw.starting", Placeholder.unparsed("seconds", String.valueOf(countdown)),
                Placeholder.unparsed("arena", arena.name()), Placeholder.unparsed("players", String.valueOf(alive().size())));
    }

    @Override
    protected void started() {
        for (Player p : alivePlayers()) {
            p.setGameMode(GameMode.SURVIVAL);
            title(p, "<green><bold>GO!", "<gray>Take the " + colour(team(p.getUniqueId()).other()) + name(team(p.getUniqueId()).other()) + " <gray>wool", 40);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.4f, 1.6f);
        }
        tell("minigames.ctw.started", Placeholder.unparsed("target", String.valueOf(rules.target())));
    }

    @Override
    public Location startPlace(UUID id) {
        return teams.containsKey(id) ? spawn(id) : null;
    }

    @Override
    public String roleOf(UUID id) {
        Team t = team(id);
        return t == null ? "" : name(t);
    }

    /** A late player goes on the side with fewer players (an odd place is Red, an even one Blue; see prepare). */
    @Override
    protected int latePlace(Player p) {
        Team side = smallerSide(this::team, Team.RED, Team.BLUE);
        return freePlace(200, side == Team.RED);
    }

    @Override
    protected void joinedRunning(Player p) {
        p.setGameMode(GameMode.SURVIVAL);
        Team t = team(p.getUniqueId());
        minigames.plugin().messages().send(p, "minigames.ctw.your-team", Placeholder.parsed("team", colour(t) + name(t)),
                Placeholder.parsed("other", colour(t.other()) + name(t.other())), Placeholder.unparsed("target", String.valueOf(rules.target())));
    }

    /** Back on their team with their kit as it was (a wool they carried was dropped when they left). */
    @Override
    protected void cameBack(Player p) {
        if (state() == MatchState.RUNNING) {
            p.setGameMode(GameMode.SURVIVAL);
        }
    }

    // ---- The kit --------------------------------------------------------------------------------

    /** The speed boost of ctw.yml (speed-boost), for as long as the match lasts. Given again whenever it is missing. */
    private void boost(Player p) {
        int level = settings.speed();
        if (level <= 0) {
            return;
        }
        PotionEffect now = p.getPotionEffect(PotionEffectType.SPEED);
        if (now == null || now.getAmplifier() < level - 1 || !now.isInfinite()) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, level - 1, true, false, false));
        }
    }

    /** Team-coloured leather armour and the items of ctw.yml. Everything a player had is replaced. */
    private void kit(Player p) {
        boost(p);
        Team t = team(p.getUniqueId());
        PlayerInventory inv = p.getInventory();
        inv.clear();
        p.setItemOnCursor(null);
        Color c = t == Team.RED ? Color.fromRGB(0xC8463F) : Color.fromRGB(0x3D74C9);
        inv.setHelmet(leather(Material.LEATHER_HELMET, c));
        inv.setChestplate(leather(Material.LEATHER_CHESTPLATE, c));
        inv.setLeggings(leather(Material.LEATHER_LEGGINGS, c));
        inv.setBoots(leather(Material.LEATHER_BOOTS, c));
        for (CtwGame.KitItem k : settings.kit()) {
            Material m = k.material();
            if (m == null) {
                continue;
            }
            int left = k.amount(), max = Math.max(1, m.getMaxStackSize());
            while (left > 0) {
                ItemStack stack = new ItemStack(m, Math.min(max, left));
                if (max == 1) {
                    ItemMeta meta = stack.getItemMeta();
                    if (meta != null) {
                        meta.setUnbreakable(true);
                        stack.setItemMeta(meta);
                    }
                }
                inv.addItem(stack);
                left -= Math.min(max, left);
            }
        }
    }

    private static ItemStack leather(Material m, Color c) {
        ItemStack item = new ItemStack(m);
        if (item.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setColor(c);
            meta.setUnbreakable(true);
            item.setItemMeta(meta);
        }
        return item;
    }

    // ---- The wool -------------------------------------------------------------------------------

    /** The wool as an item: it carries its team in its data, so no other wool in the world can be scored. */
    private ItemStack woolItem(Team owner) {
        ItemStack item = Items.item(woolOf(owner), colour(owner) + "<bold>" + name(owner) + " wool",
                List.of("<gray>Place it in a slot of your", "<gray>team's monument to score."), TagResolver.empty());
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(woolKey, PersistentDataType.STRING, owner.name());
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    /** Which team's wool this item is, or null for anything else (ordinary wool included). */
    private Team woolIn(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        String owner = item.getItemMeta().getPersistentDataContainer().get(woolKey, PersistentDataType.STRING);
        try {
            return owner == null ? null : Team.valueOf(owner);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private boolean holds(Player p, Team owner) {
        for (ItemStack i : p.getInventory().getContents()) {
            if (woolIn(i) == owner) {
                return true;
            }
        }
        return woolIn(p.getItemOnCursor()) == owner;
    }

    /** Takes every wool item (of any team) out of a player's inventory. */
    private void strip(Player p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (woolIn(inv.getItem(i)) != null) {
                inv.setItem(i, null);
            }
        }
        if (woolIn(p.getItemOnCursor()) != null) {
            p.setItemOnCursor(null);
        }
    }

    private void removeDropped(Team owner) {
        Item item = dropped.remove(owner);
        if (item != null && item.isValid()) {
            item.remove();
        }
    }

    // ---- The carrier's glow -----------------------------------------------------------------------

    static final String GLOW_TEAM = "phuwmc_ctw_";

    /**
     * The carrier glows in their own team's colour. Minecraft draws an entity's glow in the colour of
     * the scoreboard team it is in, as seen on the viewer's scoreboard, so the carrier is put in a
     * coloured team on every scoreboard players are looking at (each player's sidebar has its own).
     * Names stay hidden the way the nametag module hides them.
     */
    private void glow(Player p, Team t) {
        glowing.put(p.getUniqueId(), t);
        p.removePotionEffect(PotionEffectType.GLOWING);
        p.setGlowing(true);
        for (org.bukkit.scoreboard.Scoreboard board : boards()) {
            org.bukkit.scoreboard.Team team = board.getTeam(GLOW_TEAM + key(t));
            if (team == null) {
                team = board.registerNewTeam(GLOW_TEAM + key(t));
                team.color(t == Team.RED ? NamedTextColor.RED : NamedTextColor.BLUE);
                team.setAllowFriendlyFire(true);
                team.setCanSeeFriendlyInvisibles(false);
            }
            org.bukkit.scoreboard.Team names = board.getTeam(com.phuwmc.core.nametags.NametagModule.TEAM);
            team.setOption(org.bukkit.scoreboard.Team.Option.NAME_TAG_VISIBILITY, names == null
                    ? org.bukkit.scoreboard.Team.OptionStatus.ALWAYS : names.getOption(org.bukkit.scoreboard.Team.Option.NAME_TAG_VISIBILITY));
            if (!team.hasEntry(p.getName())) {
                team.addEntry(p.getName());
            }
        }
    }

    /** The glow stops at once: they dropped, captured, died, left, or the wool went home. */
    private void unglow(UUID id) {
        if (glowing.remove(id) == null) {
            return;
        }
        Player p = Bukkit.getPlayer(id);
        if (p == null) {
            return;
        }
        p.setGlowing(false);
        p.removePotionEffect(PotionEffectType.GLOWING);
        for (org.bukkit.scoreboard.Scoreboard board : boards()) {
            for (Team t : Team.values()) {
                org.bukkit.scoreboard.Team team = board.getTeam(GLOW_TEAM + t.name().toLowerCase(java.util.Locale.ROOT));
                if (team != null && team.hasEntry(p.getName())) {
                    team.removeEntry(p.getName());
                    // Straight back into the team that hides Minecraft's own name, if the board has it.
                    org.bukkit.scoreboard.Team names = board.getTeam(com.phuwmc.core.nametags.NametagModule.TEAM);
                    if (names != null && board.getEntryTeam(p.getName()) == null) {
                        names.addEntry(p.getName());
                    }
                }
            }
        }
    }

    /** Anyone glowing who no longer carries a wool stops glowing. */
    private void syncGlow() {
        for (UUID id : new ArrayList<>(glowing.keySet())) {
            if (rules.carriedBy(id) == null) {
                unglow(id);
            }
        }
    }

    private static Set<org.bukkit.scoreboard.Scoreboard> boards() {
        Set<org.bukkit.scoreboard.Scoreboard> boards = new HashSet<>();
        boards.add(Bukkit.getScoreboardManager().getMainScoreboard());
        for (Player p : Bukkit.getOnlinePlayers()) {
            boards.add(p.getScoreboard());
        }
        return boards;
    }

    /** A player of the other team takes the wool, from its base or from where it lies. */
    private boolean take(Player p, Team owner) {
        UUID id = p.getUniqueId();
        if (state() != MatchState.RUNNING || !isAlive(id) || !rules.take(owner, id, team(id))) {
            return false;
        }
        removeDropped(owner);
        home(owner).setType(Material.AIR, false);
        strip(p);
        PlayerInventory inv = p.getInventory();
        ItemStack there = inv.getItem(WOOL_SLOT);
        inv.setItem(WOOL_SLOT, woolItem(owner));
        if (there != null && !there.getType().isAir()) {
            for (ItemStack rest : inv.addItem(there).values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), rest);
            }
        }
        inv.setHeldItemSlot(WOOL_SLOT);
        glow(p, team(id));
        tell("minigames.ctw.taken", Placeholder.parsed("player", coloured(p)), Placeholder.parsed("team", colour(owner) + name(owner)));
        for (Player other : online()) {
            boolean theirs = team(other.getUniqueId()) == owner;
            other.playSound(other.getLocation(), theirs ? Sound.BLOCK_NOTE_BLOCK_BASS : Sound.BLOCK_NOTE_BLOCK_PLING, 1f, theirs ? 0.6f : 1.4f);
            if (theirs) {
                title(other, "<red><bold>WOOL TAKEN", coloured(p) + " <gray>has your wool", 40);
            }
        }
        title(p, "<gold><bold>YOU HAVE THE WOOL", "<gray>Place it in your monument", 40);
        return true;
    }

    /** The wool goes back to its base (from a carrier, or from where it lies). */
    private void sendHome(Team owner, String message) {
        if (!rules.home(owner)) {
            return;
        }
        removeDropped(owner);
        for (Player p : online()) {
            if (isAlive(p.getUniqueId()) && holds(p, owner)) {
                strip(p);
            }
        }
        syncGlow();
        home(owner).setType(woolOf(owner), false);
        if (message != null) {
            tell(message, Placeholder.parsed("team", colour(owner) + name(owner)));
            for (Player p : online()) {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1f);
            }
        }
    }

    /** The carrier died or left: the wool lies where they were, or goes straight back when that isn't a safe place. */
    private void dropFrom(Player carrier, boolean fell) {
        Wool w = rules.carriedBy(carrier.getUniqueId());
        if (w == null) {
            return;
        }
        Team owner = w.owner();
        strip(carrier);
        unglow(carrier.getUniqueId());
        Location at = carrier.getLocation();
        boolean safe = settings.dropOnDeath() && !fell && at.getWorld() != null
                && arena.contains(at.getWorld().getName(), at.getX(), at.getY(), at.getZ()) && at.getY() > arena.minY() + 1;
        if (!safe) {
            sendHome(owner, "minigames.ctw.returned-lost");
            return;
        }
        rules.drop(owner);
        Item item = at.getWorld().dropItem(at.clone().add(0, 0.4, 0), woolItem(owner), e -> {
            e.setCanPlayerPickup(false);
            e.setCanMobPickup(false);
            e.setUnlimitedLifetime(true);
            e.setInvulnerable(true);
            e.setGlowing(true);
            e.setVelocity(new Vector(0, 0, 0));
            e.customName(Text.parse(colour(owner) + "<bold>" + name(owner) + " wool"));
            e.setCustomNameVisible(true);
        });
        dropped.put(owner, item);
        tell("minigames.ctw.dropped", Placeholder.parsed("player", coloured(carrier)), Placeholder.parsed("team", colour(owner) + name(owner)),
                Placeholder.unparsed("seconds", String.valueOf(settings.returnSeconds())));
    }

    /** A living player is at a dropped wool: its own team sends it home, the other team picks it up. */
    private void touch(Player p, Location at) {
        if (dropped.isEmpty() || state() != MatchState.RUNNING || !isAlive(p.getUniqueId())) {
            return;
        }
        double reach = settings.pickupRadius() * settings.pickupRadius();
        for (Team owner : Team.values()) {
            Item item = dropped.get(owner);
            if (item == null || !item.isValid() || rules.wool(owner).state() != State.DROPPED
                    || !item.getWorld().equals(at.getWorld()) || item.getLocation().distanceSquared(at) > reach) {
                continue;
            }
            if (team(p.getUniqueId()) == owner) {
                tell("minigames.ctw.recovered", Placeholder.parsed("player", coloured(p)), Placeholder.parsed("team", colour(owner) + name(owner)));
                sendHome(owner, null);
                for (Player other : online()) {
                    other.playSound(other.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1f);
                }
            } else {
                take(p, owner);
            }
            return;
        }
    }

    /** The carrier placed the wool in a free slot of their own monument. */
    private void capture(Player p, Block slot, Team owner) {
        UUID id = p.getUniqueId();
        Team t = team(id);
        int score = rules.capture(owner, id, t);
        if (score < 0) {
            return;
        }
        filled.add(at(slot));
        unglow(id);
        home(owner).setType(woolOf(owner), false);
        // The item in their hand becomes the block; anything left over (it never should be) is taken away next tick.
        minigames.plugin().getServer().getScheduler().runTask(minigames.plugin(), () -> {
            if (p.isOnline() && rules.carriedBy(id) == null) {
                strip(p);
            }
            if (state() != MatchState.RESETTING && slot.getType() != woolOf(owner)) {
                slot.setType(woolOf(owner), false);
            }
        });
        tell("minigames.ctw.captured", Placeholder.parsed("player", coloured(p)), Placeholder.parsed("team", colour(t) + name(t)),
                Placeholder.parsed("other", colour(owner) + name(owner)), Placeholder.unparsed("score", String.valueOf(score)),
                Placeholder.unparsed("target", String.valueOf(rules.target())),
                Placeholder.unparsed("red_score", String.valueOf(rules.score(Team.RED))), Placeholder.unparsed("blue_score", String.valueOf(rules.score(Team.BLUE))));
        if (settings.captureXp() > 0 || settings.captureCoins() > 0) {
            minigames.plugin().messages().send(p, "minigames.ctw.capture-bonus",
                    Placeholder.unparsed("bonus", bonusText(Math.max(settings.captureXp(), settings.captureCoins()) * rules.captures(id))));
        }
        slot.getWorld().spawnParticle(Particle.FIREWORK, slot.getLocation().add(0.5, 0.8, 0.5), 40, 0.3, 0.4, 0.3, 0.12);
        for (Player other : online()) {
            boolean mine = team(other.getUniqueId()) == t;
            other.playSound(other.getLocation(), mine ? Sound.ENTITY_PLAYER_LEVELUP : Sound.ENTITY_WITHER_HURT, mine ? 1f : 0.5f, 1.2f);
            title(other, colour(t) + "<bold>" + name(t) + " " + score + "/" + rules.target(), coloured(p) + " <gray>captured the wool", 40);
        }
        if (suddenDeathFrom >= 0 && !rules.won(t)) {
            win(t);
            return;
        }
        if (rules.won(t)) {
            if (settings.perfectCoins() > 0 && rules.perfectRun(id, names().size())) {
                tellCoins("minigames.ctw.perfect-run", settings.perfectCoins(), Placeholder.parsed("player", coloured(p)),
                        Placeholder.unparsed("target", String.valueOf(rules.target())));
            }
            win(t);
        } else if (score == rules.target() - 1) {
            tell("minigames.ctw.one-more", Placeholder.parsed("team", colour(t) + name(t)));
        }
    }

    /** A message with a coin amount in it (<coins_amount>, with the coin symbol each player can see; <coins> is the bare number). */
    private void tellCoins(String key, long coins, TagResolver... tags) {
        for (Player p : online()) {
            List<TagResolver> all = new ArrayList<>(List.of(tags));
            all.add(com.phuwmc.core.economy.EconomyModule.amountTag("coins_amount", coins, minigames.plugin().packLoaded(p)));
            all.add(Placeholder.unparsed("coins", String.valueOf(coins)));
            minigames.plugin().messages().send(p, key, all.toArray(new TagResolver[0]));
        }
    }

    /** 1.0 -> "1", 0.5 -> "0.5". */
    static String bonusText(double share) {
        return share == Math.rint(share) ? String.valueOf((long) share) : String.valueOf(Math.round(share * 100) / 100.0);
    }

    // ---- Building -------------------------------------------------------------------------------

    /** Anywhere in the arena's box, except right at a spawn point (so nobody can be walled in where they appear). */
    @Override
    public boolean mayBuild(Player p, Block block) {
        int r = settings.spawnRadius();
        // A wool's base and the monument slots have their own rules (breaking, placing), spawn or not.
        if (r <= 0 || homeOf(block) != null || slotOf(block) != null) {
            return true;
        }
        for (Team t : Team.values()) {
            for (Pos s : arena.points(key(t)).values()) {
                if (Math.abs(block.getX() - s.blockX()) <= r && Math.abs(block.getZ() - s.blockZ()) <= r
                        && block.getY() >= s.blockY() - 1 && block.getY() <= s.blockY() + 3) {
                    p.sendActionBar(Text.parse("<red>You can't build or dig at a spawn."));
                    return false;
                }
            }
        }
        return true;
    }

    /** A punch or a right-click on the other team's wool at its base takes it at once: there is no need to break it. */
    @Override
    public boolean clicked(Player p, Block block, boolean left) {
        Team home = homeOf(block);
        if (home == null || block.getType() != woolOf(home)) {
            return false;
        }
        if (team(p.getUniqueId()) == home) {
            if (!left) {
                return false; // defenders can still build against their own wool
            }
            p.sendActionBar(Text.parse("<red>That's your own wool. Defend it!"));
        } else if (rules.wool(home).state() == State.BASE) {
            take(p, home);
        }
        return true;
    }

    /** Breaking a wool at its base also takes it (if a click didn't already); monument slots can't be broken at all. */
    @Override
    public boolean breaking(Player p, Block block) {
        Team home = homeOf(block);
        if (home != null) {
            if (team(p.getUniqueId()) == home) {
                p.sendActionBar(Text.parse("<red>That's your own wool. Defend it!"));
            } else if (rules.wool(home).state() == State.BASE) {
                take(p, home);
            }
            return false;
        }
        if (slotOf(block) != null) {
            p.sendActionBar(Text.parse("<red>A monument can't be broken."));
            return false;
        }
        if (onWoolPad(block)) {
            p.sendActionBar(Text.parse("<red>The floor under a wool can't be broken."));
            return false;
        }
        if (byMonument(block)) {
            p.sendActionBar(Text.parse("<red>A monument can't be broken."));
            return false;
        }
        return true;
    }

    /**
     * The floor a team's wool stands on: the blocks below the wool's own height, this many blocks
     * around it (wool.pad-protection-radius), two deep. Building beside and over the wool stays free.
     */
    private boolean onWoolPad(Block block) {
        int r = settings.woolPadRadius();
        if (r <= 0) {
            return false;
        }
        for (Team t : Team.values()) {
            Block home = home(t);
            if (home.getWorld().equals(block.getWorld()) && Math.abs(block.getX() - home.getX()) <= r
                    && Math.abs(block.getZ() - home.getZ()) <= r && block.getY() < home.getY() && block.getY() >= home.getY() - 2) {
                return true;
            }
        }
        return false;
    }

    /**
     * A block of the monument itself: within monument-protection-radius of one of its slots. Without
     * it the other team could dig the monument away, leaving nothing to place a captured wool against.
     */
    private boolean byMonument(Block block) {
        int r = settings.monumentRadius();
        if (r <= 0) {
            return false;
        }
        for (Team t : Team.values()) {
            for (Block s : slots(t)) {
                if (s.getWorld().equals(block.getWorld()) && Math.abs(block.getX() - s.getX()) <= r
                        && Math.abs(block.getY() - s.getY()) <= r && Math.abs(block.getZ() - s.getZ()) <= r) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean fire() {
        return settings.fire();
    }

    /** The spawns, the wool and its pad, and the monuments never burn, and no fire is lit in them. */
    @Override
    public boolean mayBurn(Block block) {
        if (homeOf(block) != null || slotOf(block) != null || onWoolPad(block) || byMonument(block)) {
            return false;
        }
        int r = settings.spawnRadius();
        for (Team t : Team.values()) {
            // A block of fire beside a wool or over its pad would burn the players standing there, not the map: allowed.
            for (Pos s : arena.points(key(t)).values()) {
                if (r > 0 && Math.abs(block.getX() - s.blockX()) <= r && Math.abs(block.getZ() - s.blockZ()) <= r
                        && block.getY() >= s.blockY() - 1 && block.getY() <= s.blockY() + 3) {
                    return false;
                }
            }
        }
        return true;
    }

    /** TNT breaks blocks (ctw.yml explosions), but never the spawns, the wool and its pad, or the monuments. */
    @Override
    public boolean explosions() {
        return settings.explosions();
    }

    @Override
    public boolean mayExplode(Block block) {
        return mayBurn(block);
    }

    /** Crafting tables can be used (ctw.yml crafting-tables), so wood from the map becomes tools. */
    @Override
    public boolean allowsCrafting() {
        return settings.crafting();
    }

    /** The carried wool stays where it is in the inventory: it can't be moved into a crafting grid or anywhere else. */
    @Override
    public boolean locked(ItemStack item) {
        return woolIn(item) != null;
    }

    /** The wool can only be placed in a free slot of your own monument, and nothing else can go in a slot or on a wool's base. */
    @Override
    public boolean placing(Player p, Block block, ItemStack item) {
        UUID id = p.getUniqueId();
        Team t = team(id);
        Team wool = woolIn(item);
        Team slot = slotOf(block);
        if (slot != null) {
            Wool carried = rules.carriedBy(id);
            if (wool == null || carried == null || carried.owner() != wool) {
                p.sendActionBar(Text.parse("<red>Only the other team's wool goes here."));
                return false;
            }
            if (slot != t) {
                p.sendActionBar(Text.parse("<red>That's the other team's monument. Take it to your own!"));
                return false;
            }
            if (filled.contains(at(block))) {
                return false;
            }
            capture(p, block, wool);
            return rules.carriedBy(id) == null;
        }
        if (homeOf(block) != null) {
            return false;
        }
        if (wool != null) {
            p.sendActionBar(Text.parse("<yellow>Place the wool in a slot of your team's monument."));
            return false;
        }
        return true;
    }

    /** Chests, furnaces and every other block with an inventory can be used (ctw.yml containers). */
    @Override
    public boolean allowsItemsOut() {
        return settings.containers();
    }

    /** Items can be dropped, to hand them to a team mate (ctw.yml drop-items). The carried wool never can. */
    @Override
    public boolean allowsDrops() {
        return settings.drops();
    }

    /**
     * Empties every chest, furnace and other container of the map inside the arena's box, so nothing
     * a player stored in one is still there in the next match. (Blocks players placed are taken away
     * when the arena is put back; a container that is part of the map stays, and so would its contents.)
     */
    private void emptyContainers() {
        org.bukkit.World w = Bukkit.getWorld(arena.world());
        if (w == null || !arena.hasBounds()) {
            return;
        }
        for (int cx = arena.minX() >> 4; cx <= arena.maxX() >> 4; cx++) {
            for (int cz = arena.minZ() >> 4; cz <= arena.maxZ() >> 4; cz++) {
                if (!w.isChunkLoaded(cx, cz)) {
                    continue;
                }
                for (org.bukkit.block.BlockState state : w.getChunkAt(cx, cz).getTileEntities()) {
                    if (state instanceof org.bukkit.block.Container box
                            && arena.contains(w.getName(), state.getX(), state.getY(), state.getZ())) {
                        box.getInventory().clear();
                    }
                }
            }
        }
    }

    @Override
    public boolean wild() {
        return false;
    }

    // ---- Fighting -------------------------------------------------------------------------------

    @Override
    public boolean mayHurt(Player victim, Player attacker) {
        return team(victim.getUniqueId()) != team(attacker.getUniqueId());
    }

    /** Arrows from a bow are marked, so a "bow kill" is one from a real bow shot. */
    @Override
    public void shot(Player p, EntityShootBowEvent event) {
        ItemStack bow = event.getBow();
        if (bow != null && (bow.getType() == Material.BOW || bow.getType() == Material.CROSSBOW)) {
            event.getProjectile().getPersistentDataContainer().set(bowKey, PersistentDataType.BYTE, (byte) 1);
        }
    }

    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        int now = Bukkit.getCurrentTick();
        Integer safe = safeUntil.get(victim.getUniqueId());
        if (safe != null && now < safe && event.getCause() != EntityDamageEvent.DamageCause.VOID) {
            event.setCancelled(true);
            return;
        }
        if (attacker != null && attacker != victim) {
            // Fighting ends your own protection.
            safeUntil.remove(attacker.getUniqueId());
            if (event instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof AbstractArrow arrow
                    && arrow.getPersistentDataContainer().has(bowKey, PersistentDataType.BYTE)
                    && arrow.getShooter() instanceof Player shooter && shooter.getUniqueId().equals(attacker.getUniqueId())) {
                lastArrow.put(victim.getUniqueId(), new Object[]{attacker.getUniqueId(), now});
            }
        }
    }

    /** Nobody is ever out: a death costs what you carry (the wool is dropped) and you are back at your spawn with a fresh kit. */
    @Override
    public boolean died(Player p, Player killer, String reason) {
        if (state() != MatchState.RUNNING) {
            return false;
        }
        UUID id = p.getUniqueId();
        // One death is one death, whatever else happens in the same moment.
        int now = Bukkit.getCurrentTick();
        Integer last = lastDeath.put(id, now);
        if (last != null && now - last >= 0 && now - last < 3) {
            return true;
        }
        Team t = team(id);
        dropFrom(p, reason.equals("void"));
        Object[] arrow = lastArrow.remove(id);
        if (killer != null && killer != p && team(killer.getUniqueId()) == t.other()) {
            addKill(killer, p);
            boolean bow = arrow != null && arrow[0].equals(killer.getUniqueId()) && now - (int) arrow[1] <= 1;
            tell(bow ? "minigames.ctw.kill-bow" : "minigames.ctw.kill", Placeholder.parsed("killer", coloured(killer)),
                    Placeholder.parsed("player", coloured(p)));
            killer.playSound(killer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.4f);
            if (bow && settings.firstBowCoins() > 0 && rules.claimFirstBowKill(killer.getUniqueId())) {
                tellCoins("minigames.ctw.first-bow-kill", settings.firstBowCoins(), Placeholder.parsed("player", coloured(killer)));
            }
            if (suddenDeathFrom >= 0) {
                Team winner = team(killer.getUniqueId());
                Bukkit.getScheduler().runTask(minigames.plugin(), () -> {
                    if (state() == MatchState.RUNNING) {
                        win(winner);
                    }
                });
            }
        } else {
            tell(reason.equals("void") ? "minigames.ctw.fell" : "minigames.ctw.died", Placeholder.parsed("player", coloured(p)));
        }
        respawn(p);
        return true;
    }

    private void respawn(Player p) {
        p.setFireTicks(0);
        p.setFallDistance(0f);
        p.setArrowsInBody(0);
        p.setVelocity(new Vector(0, 0, 0));
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20.0 : max.getValue());
        p.setFoodLevel(20);
        p.setSaturation(5f);
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) {
            p.removePotionEffect(e.getType());
        }
        kit(p);
        minigames.move(p, spawn(p.getUniqueId()));
        if (settings.spawnProtection() > 0) {
            safeUntil.put(p.getUniqueId(), Bukkit.getCurrentTick() + settings.spawnProtection() * 20);
        }
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT, 1f, 1f);
    }

    // ---- Every second ---------------------------------------------------------------------------

    @Override
    protected void second() {
        if (state() == MatchState.STARTING) {
            countdown--;
            countdownSound(countdown);
            if (countdown <= 0) {
                run();
                return;
            }
            for (Player p : online()) {
                title(p, "<yellow>" + countdown, "<gray>Capture the Wool", 22);
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
            }
            return;
        }
        if (suddenDeathFrom >= 0) {
            if (playedMs() / 1000 - suddenDeathFrom >= settings.suddenDeathSeconds()) {
                tell("minigames.ctw.sudden-death-over");
                finish(null);
                return;
            }
        } else if (playedMs() / 1000 >= settings.maxSeconds()) {
            timeUp();
            if (state() != MatchState.RUNNING) {
                return;
            }
        }
        for (Team owner : Team.values()) {
            Wool w = rules.wool(owner);
            switch (w.state()) {
                case BASE -> {
                    // It is always there to be taken, whatever happened around it.
                    if (home(owner).getType() != woolOf(owner)) {
                        home(owner).setType(woolOf(owner), false);
                    }
                }
                case CARRIED -> {
                    Player carrier = Bukkit.getPlayer(w.carrier());
                    if (carrier == null || !isAlive(w.carrier()) || !holds(carrier, owner)) {
                        // The item is gone from their inventory: the wool is never lost, it goes back.
                        sendHome(owner, "minigames.ctw.returned-lost");
                    } else {
                        // Again every second: a player's sidebar board can be new since they took it.
                        glow(carrier, team(w.carrier()));
                        carrier.sendActionBar(Text.parse("<gold>You have the " + colour(owner) + name(owner) + " <gold>wool: place it in your monument"));
                        carrier.getWorld().spawnParticle(Particle.DUST, carrier.getLocation().add(0, 2.3, 0), 6, 0.15, 0.1, 0.15, 0,
                                new Particle.DustOptions(owner == Team.RED ? Color.fromRGB(0xFF5555) : Color.fromRGB(0x5599FF), 1.3f));
                    }
                }
                case DROPPED -> {
                    Item item = dropped.get(owner);
                    boolean gone = item == null || !item.isValid() || item.getLocation().getY() < arena.minY()
                            || !arena.contains(item.getWorld().getName(), item.getLocation().getX(), Math.max(arena.minY(), item.getLocation().getY()),
                            item.getLocation().getZ());
                    if (gone) {
                        sendHome(owner, "minigames.ctw.returned-lost");
                    } else if (rules.dropSecond(owner, settings.returnSeconds())) {
                        // rules already has it at its base: put the block back and tell everyone.
                        removeDropped(owner);
                        home(owner).setType(woolOf(owner), false);
                        tell("minigames.ctw.returned", Placeholder.parsed("team", colour(owner) + name(owner)));
                        for (Player p : online()) {
                            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1f);
                        }
                    }
                }
                default -> { }
            }
        }
        syncGlow();
        for (Player p : alivePlayers()) {
            boost(p);
            touch(p, p.getLocation());
            // The next free slot of your monument sparkles, so you can find it.
            if (rules.carriedBy(p.getUniqueId()) != null) {
                for (Block slot : slots(team(p.getUniqueId()))) {
                    if (!filled.contains(at(slot))) {
                        p.spawnParticle(Particle.END_ROD, slot.getLocation().add(0.5, 0.5, 0.5), 6, 0.2, 0.2, 0.2, 0.01);
                        break;
                    }
                }
            }
        }
    }

    @Override
    public void moved(Player p, Location to) {
        touch(p, to);
    }

    // ---- The end --------------------------------------------------------------------------------

    /** Time is up: more captures wins, then more kills, then time-up-tie (sudden death or a draw). */
    private void timeUp() {
        tell("minigames.ctw.time-up");
        int red = rules.score(Team.RED), blue = rules.score(Team.BLUE);
        if (red != blue) {
            win(red > blue ? Team.RED : Team.BLUE);
            return;
        }
        int redKills = teamKills(Team.RED), blueKills = teamKills(Team.BLUE);
        if (redKills != blueKills) {
            Team t = redKills > blueKills ? Team.RED : Team.BLUE;
            tell("minigames.ctw.won-on-kills", Placeholder.parsed("team", colour(t) + name(t)),
                    Placeholder.unparsed("kills", String.valueOf(Math.max(redKills, blueKills))),
                    Placeholder.unparsed("other", String.valueOf(Math.min(redKills, blueKills))));
            win(t);
            return;
        }
        if (!settings.suddenDeath()) {
            finish(null);
            return;
        }
        suddenDeathFrom = playedMs() / 1000;
        tell("minigames.ctw.sudden-death");
        for (Player p : online()) {
            title(p, "<red><bold>SUDDEN DEATH", "<gray>The next capture or kill wins!", 50);
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.2f);
        }
    }

    /** Kills by everyone who played on this team, those who left included. */
    private int teamKills(Team t) {
        int total = 0;
        for (UUID id : names().keySet()) {
            if (team(id) == t) {
                total += kills(id);
            }
        }
        return total;
    }

    private void win(Team t) {
        winningTeam = t;
        List<UUID> order = podiumOrder();
        finish(order.isEmpty() ? null : order.get(0));
    }

    @Override
    public boolean teamGame() {
        return true;
    }

    /** The winning team shares first place and the other team second; a draw is one group. */
    @Override
    public List<List<UUID>> standings() {
        List<UUID> winners = new ArrayList<>(), others = new ArrayList<>();
        for (UUID id : names().keySet()) {
            if (left(id) || team(id) == null) {
                continue;
            }
            (winningTeam == null || team(id) == winningTeam ? winners : others).add(id);
        }
        List<List<UUID>> out = new ArrayList<>();
        if (!winners.isEmpty()) {
            out.add(winners);
        }
        if (!others.isEmpty()) {
            out.add(others);
        }
        return out;
    }

    /** A team game: no second or third place (the whole winning team wins). */
    @Override
    public int place(UUID id) {
        return won(id) ? 1 : 0;
    }

    @Override
    public boolean won(UUID id) {
        return winningTeam != null && winningTeam == team(id);
    }

    /** The winning team, whoever captured most first, then by kills; then the others. */
    @Override
    public List<UUID> podiumOrder() {
        if (winningTeam == null) {
            return null;
        }
        List<UUID> order = new ArrayList<>(names().keySet());
        order.removeIf(this::left);
        order.sort(Comparator.comparing((UUID id) -> team(id) != winningTeam).thenComparing(id -> -rules.captures(id)).thenComparing(id -> -kills(id)));
        return order;
    }

    /** Each wool a player captured is worth this much more of their match XP... */
    @Override
    public double xpBonus(UUID id) {
        return rules.captures(id) * settings.captureXp();
    }

    /** ...and of their match coins. */
    @Override
    public double coinBonus(UUID id) {
        return rules.captures(id) * settings.captureCoins();
    }

    /** A perfect run and the first bow kill: coins on top, each once per match. */
    @Override
    public long bonusCoins(UUID id) {
        return (rules.hadPerfectRun(id) ? settings.perfectCoins() : 0) + (rules.hasFirstBowKill(id) ? settings.firstBowCoins() : 0);
    }

    /** Someone left (or went offline): what they carried is dropped, and a team with nobody left loses. */
    @Override
    protected void out(Player p, Player killer, String reason) {
        Team t = team(p.getUniqueId());
        if (state() == MatchState.RUNNING || state() == MatchState.STARTING) {
            dropFrom(p, false);
        }
        safeUntil.remove(p.getUniqueId());
        if (t != null) {
            tell("minigames.ctw.left", Placeholder.parsed("player", colour(t) + Text.escape(p.getName())));
            boolean anyLeft = alive().stream().anyMatch(id -> team(id) == t);
            if (!anyLeft && state() == MatchState.RUNNING) {
                win(t.other());
            }
        }
    }

    @Override
    protected void ended() {
        for (Team t : Team.values()) {
            removeDropped(t);
        }
        emptyContainers();
        for (UUID id : new ArrayList<>(glowing.keySet())) {
            unglow(id);
        }
        for (Player p : online()) {
            p.removePotionEffect(PotionEffectType.GLOWING);
        }
        if (winningTeam == null) {
            tell("minigames.ctw.draw", Placeholder.unparsed("red_score", String.valueOf(rules.score(Team.RED))),
                    Placeholder.unparsed("blue_score", String.valueOf(rules.score(Team.BLUE))));
            return;
        }
        Team t = winningTeam;
        tell("minigames.ctw.winner", Placeholder.parsed("team", colour(t) + name(t)),
                Placeholder.unparsed("score", String.valueOf(rules.score(t))), Placeholder.unparsed("other", String.valueOf(rules.score(t.other()))),
                Placeholder.unparsed("arena", arena.name()));
        for (Player p : online()) {
            Team theirs = team(p.getUniqueId());
            title(p, theirs == null ? "<gold><bold>GAME OVER" : theirs == t ? "<gold><bold>VICTORY" : "<red><bold>DEFEAT",
                    colour(t) + name(t) + "<gray> team wins " + rules.score(t) + "-" + rules.score(t.other()), 60);
        }
    }

    @Override
    public int captures(UUID id) {
        return rules.captures(id);
    }

    // ---- The scoreboard -------------------------------------------------------------------------

    private String woolText(Team owner) {
        Wool w = rules.wool(owner);
        return switch (w.state()) {
            case BASE -> "Safe";
            case CARRIED -> "Taken by " + names().getOrDefault(w.carrier(), "?");
            case DROPPED -> settings.returnSeconds() > 0 ? "Dropped " + Math.max(0, settings.returnSeconds() - w.droppedFor()) + "s" : "Dropped";
        };
    }

    private static String clock(int secs) {
        secs = Math.max(0, secs);
        return String.format("%d:%02d", secs / 60, secs % 60);
    }

    @Override
    public String value(String key, Player viewer) {
        Team t = viewer == null ? null : team(viewer.getUniqueId());
        return switch (key) {
            case "team" -> t == null ? "" : name(t);
            case "red" -> String.valueOf(rules.score(Team.RED));
            case "blue" -> String.valueOf(rules.score(Team.BLUE));
            case "target" -> String.valueOf(rules.target());
            case "red_wool" -> woolText(Team.RED);
            case "blue_wool" -> woolText(Team.BLUE);
            case "carrying" -> {
                Wool w = viewer == null ? null : rules.carriedBy(viewer.getUniqueId());
                yield w == null ? "Nothing" : name(w.owner()) + " wool";
            }
            case "time_left" -> state() == MatchState.STARTING ? clock(settings.maxSeconds()) : clock(settings.maxSeconds() - (int) (playedMs() / 1000));
            case "countdown" -> state() == MatchState.STARTING ? String.valueOf(Math.max(0, countdown)) : "";
            default -> null;
        };
    }
}
