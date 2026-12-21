package com.phuwmc.core.minigames.hide;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * One match of Hide and Seek.
 * <p>
 * A Hider's disguise: the player is invisible, and a block display rides on them (the same way the
 * rank tags ride on players, so it moves with them smoothly). Once they have stood still for a few
 * seconds the display goes and the other players are sent a real block where the Hider stands
 * (only to their screens: the world is not changed), snapped to the block grid. Moving again turns
 * it back into the moving block. A Seeker's hit, on the player or on that block, gives the Hider away.
 */
public final class HideMatch extends SimpleMatch {

    private enum Phase { HIDE, SEEK }

    private final HideGame.Settings settings;
    private final Random random = new Random();
    private Phase phase = Phase.HIDE;
    private final Set<UUID> seekers = new HashSet<>();
    private final Set<UUID> startSeekers = new HashSet<>();
    private final Map<UUID, Material> disguise = new HashMap<>();
    private final Map<UUID, BlockDisplay> displays = new HashMap<>();
    /** Hiders who are a solid block right now: where. */
    private final Map<UUID, Block> solid = new HashMap<>();
    private final Map<UUID, Integer> still = new HashMap<>();
    /** Hiders a Seeker has hit: seconds until they hide again. */
    private final Map<UUID, Integer> givenAway = new HashMap<>();
    /** Hiders caught, in order (the first caught first). */
    private final List<UUID> caught = new ArrayList<>();
    private final Map<UUID, Integer> catches = new HashMap<>();
    private boolean hidersWon;

    HideMatch(MinigamesModule minigames, HideGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
    }

    @Override
    protected int startCountdown() {
        return settings.startCountdown();
    }

    @Override
    protected int maxSeconds() {
        return settings.hideSeconds() + settings.maxSeconds();
    }

    @Override
    protected String rule() {
        return "Hiders: you're a block. Hide, and stand still. Seekers: find them all.";
    }

    @Override
    public boolean hidesNames() {
        return true;
    }

    boolean seeker(UUID id) {
        return seekers.contains(id);
    }

    @Override
    protected void arrange(List<Player> players) {
        List<UUID> ids = new ArrayList<>();
        for (Player p : players) {
            ids.add(p.getUniqueId());
        }
        Collections.shuffle(ids, random);
        int count = Math.max(1, Math.min(ids.size() - 1, settings.seekers() + (ids.size() - 1) / settings.perSeeker()));
        seekers.addAll(ids.subList(0, Math.max(1, Math.min(count, ids.size()))));
        startSeekers.addAll(seekers);
    }

    @Override
    protected String spawnGroup(UUID id) {
        return seeker(id) ? "seeker" : "spawn";
    }

    @Override
    protected void setup() {
        for (Player p : alivePlayers()) {
            boolean s = seeker(p.getUniqueId());
            minigames.plugin().messages().send(p, s ? "minigames.hide.you-seeker" : "minigames.hide.you-hider",
                    Placeholder.unparsed("seconds", String.valueOf(settings.hideSeconds())));
            title(p, s ? "<red><bold>SEEKER" : "<green><bold>HIDER", s ? "<gray>Find every Hider" : "<gray>Pick a block and hide", 60);
        }
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "role" -> viewer == null ? "-" : seeker(viewer.getUniqueId()) ? "Seeker" : "Hider";
            case "hiders" -> String.valueOf(alive().stream().filter(id -> !seeker(id)).count());
            case "block" -> viewer == null || !disguise.containsKey(viewer.getUniqueId()) ? "-"
                    : com.phuwmc.core.minigames.blockparty.BlockPartyMatch.nameOf(disguise.get(viewer.getUniqueId()));
            case "phase" -> state() != MatchState.RUNNING ? "Starting" : phase == Phase.HIDE ? "Hiding" : "Seeking";
            case "phase_time" -> state() != MatchState.RUNNING ? "-" : phase == Phase.HIDE ? clock(settings.hideSeconds() - played())
                    : clock(maxSeconds() - played());
            default -> super.value(key, viewer);
        };
    }

    // ---- The start ------------------------------------------------------------------------------

    @Override
    protected void equip(Player p) {
        if (!settings.locatorBar()) {
            com.phuwmc.core.minigames.framework.Locator.hide(p); // nobody is pointed at on the locator bar
        }
        if (seeker(p.getUniqueId())) {
            seekerKit(p);
            return;
        }
        // The blocks to choose from, in the hotbar: right-click one to become it.
        List<Material> blocks = settings.blocks();
        for (int i = 0; i < blocks.size(); i++) {
            p.getInventory().setItem(i, new ItemStack(blocks.get(i)));
        }
        disguise(p, blocks.get(random.nextInt(blocks.size())));
        emptyHand(p);
    }

    /**
     * An invisible player still shows what they hold, which would float in the air (and stick out of
     * their solid block): Hiders hold the empty last slot of the hotbar unless they are picking a block.
     */
    private void emptyHand(Player p) {
        int free = 8;
        while (free > 0 && p.getInventory().getItem(free) != null) {
            free--;
        }
        if (p.getInventory().getItem(free) == null) {
            p.getInventory().setHeldItemSlot(free);
        }
    }

    private void seekerKit(Player p) {
        p.getInventory().clear();
        p.getInventory().setItem(0, unbreakable(Material.DIAMOND_SWORD));
        p.getInventory().setHelmet(unbreakable(Material.CHAINMAIL_HELMET));
        p.getInventory().setChestplate(unbreakable(Material.CHAINMAIL_CHESTPLATE));
        p.getInventory().setLeggings(unbreakable(Material.CHAINMAIL_LEGGINGS));
        p.getInventory().setBoots(unbreakable(Material.CHAINMAIL_BOOTS));
    }

    private static ItemStack unbreakable(Material m) {
        ItemStack i = new ItemStack(m);
        i.editMeta(meta -> meta.setUnbreakable(true));
        return i;
    }

    @Override
    protected void begun() {
        for (Player p : alivePlayers()) {
            if (seeker(p.getUniqueId())) {
                hold(p, settings.hideSeconds());
                p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, settings.hideSeconds() * 20, 0, true, false, false));
            }
        }
        tell("minigames.hide.hiding", Placeholder.unparsed("seconds", String.valueOf(settings.hideSeconds())));
    }

    /** A Hider picks another block from their hotbar. */
    @Override
    public boolean use(Player p, int slot) {
        if (seeker(p.getUniqueId())) {
            return false;
        }
        ItemStack item = p.getInventory().getItem(slot);
        if (item == null || !settings.blocks().contains(item.getType())) {
            return false;
        }
        unsolid(p.getUniqueId());
        disguise(p, item.getType());
        Bukkit.getScheduler().runTask(minigames.plugin(), () -> {
            if (p.isOnline() && !seeker(p.getUniqueId())) {
                emptyHand(p);
            }
        });
        minigames.plugin().messages().send(p, "minigames.hide.picked", Placeholder.unparsed("block",
                com.phuwmc.core.minigames.blockparty.BlockPartyMatch.nameOf(item.getType())));
        return true;
    }

    // ---- The disguise ---------------------------------------------------------------------------

    private void disguise(Player p, Material block) {
        UUID id = p.getUniqueId();
        disguise.put(id, block);
        p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, PotionEffect.INFINITE_DURATION, 0, true, false, false));
        BlockDisplay old = displays.remove(id);
        if (old != null) {
            old.remove();
        }
        BlockData data = block.createBlockData();
        BlockDisplay d = p.getWorld().spawn(p.getLocation(), BlockDisplay.class, e -> {
            e.setBlock(data);
            e.setPersistent(false);
            e.setTransformation(new Transformation(new Vector3f(-0.5f, (float) settings.offsetY(), -0.5f), new AxisAngle4f(),
                    new Vector3f(1f, 1f, 1f), new AxisAngle4f()));
            e.setTeleportDuration(1);
        });
        // The Hider doesn't see their own block (it would be in the way of their view).
        p.hideEntity(minigames.plugin(), d);
        p.addPassenger(d);
        displays.put(id, d);
        still.put(id, 0);
    }

    private void undisguise(Player p) {
        UUID id = p.getUniqueId();
        unsolid(id);
        BlockDisplay d = displays.remove(id);
        if (d != null) {
            d.remove();
        }
        p.removePotionEffect(PotionEffectType.INVISIBILITY);
    }

    /** Standing still long enough: a solid block where they stand, for everyone else's eyes only. */
    private void solidify(Player p) {
        UUID id = p.getUniqueId();
        Block at = p.getLocation().getBlock();
        if (solid.containsKey(id) || !at.isPassable() || at.isLiquid() || solid.containsValue(at) || !disguise.containsKey(id)) {
            return;
        }
        solid.put(id, at);
        Location centre = at.getLocation().add(0.5, 0, 0.5);
        centre.setYaw(p.getLocation().getYaw());
        centre.setPitch(p.getLocation().getPitch());
        p.teleport(centre);
        BlockDisplay d = displays.get(id);
        BlockData data = disguise.get(id).createBlockData();
        for (Player o : online()) {
            if (o != p) {
                if (d != null) {
                    o.hideEntity(minigames.plugin(), d);
                }
                o.sendBlockChange(at.getLocation(), data);
            }
        }
        p.sendActionBar(Text.parse("<green>You're a solid block now. <gray>Moving turns you back."));
        p.playSound(p.getLocation(), Sound.BLOCK_STONE_PLACE, 0.6f, 1.2f);
    }

    private void unsolid(UUID id) {
        Block at = solid.remove(id);
        if (at == null) {
            return;
        }
        BlockDisplay d = displays.get(id);
        for (Player o : online()) {
            o.sendBlockChange(at.getLocation(), at.getBlockData());
            if (d != null && !o.getUniqueId().equals(id)) {
                o.showEntity(minigames.plugin(), d);
            }
        }
        still.put(id, 0);
    }

    @Override
    public void moved(Player p, Location to) {
        UUID id = p.getUniqueId();
        if (solid.containsKey(id) && !to.getBlock().equals(solid.get(id))) {
            unsolid(id);
        }
        still.put(id, 0);
    }

    // ---- Each second ----------------------------------------------------------------------------

    @Override
    protected void running() {
        int t = played();
        if (phase == Phase.HIDE && t >= settings.hideSeconds()) {
            phase = Phase.SEEK;
            for (Player p : alivePlayers()) {
                if (seeker(p.getUniqueId())) {
                    release(p);
                    p.removePotionEffect(PotionEffectType.BLINDNESS);
                }
                p.playSound(p.getLocation(), Sound.EVENT_RAID_HORN, 0.8f, 1f);
            }
            tell("minigames.hide.seek");
        }
        for (Player p : alivePlayers()) {
            UUID id = p.getUniqueId();
            if (seeker(id)) {
                continue;
            }
            Integer away = givenAway.get(id);
            if (away != null) {
                if (away <= 1) {
                    givenAway.remove(id);
                    p.setGlowing(false);
                    disguise(p, disguise.getOrDefault(id, settings.blocks().get(0)));
                    minigames.plugin().messages().send(p, "minigames.hide.hidden-again");
                } else {
                    givenAway.put(id, away - 1);
                }
                continue;
            }
            // The block rides on them again after anything that took it off (a teleport).
            BlockDisplay d = displays.get(id);
            if (d != null && d.isValid() && !p.getPassengers().contains(d) && !solid.containsKey(id)) {
                p.addPassenger(d);
            }
            int s = still.merge(id, 1, Integer::sum);
            if ((s >= settings.solidAfter() || p.isSneaking() && s >= 1) && p.getLocation().getBlock().getRelative(org.bukkit.block.BlockFace.DOWN).isSolid()) {
                solidify(p);
            }
        }
        if (phase == Phase.SEEK) {
            for (Player p : online()) {
                p.sendActionBar(Text.parse("<gray>Hiders left <white>" + value("hiders", p) + "</white> <dark_gray>·</dark_gray> <white>"
                        + clock(maxSeconds() - t)));
            }
        }
    }

    // ---- Seeking --------------------------------------------------------------------------------

    /** When each Seeker last hit a solid block, so one click (a swing and a click both arrive) counts once. */
    private final Map<UUID, Integer> lastStrike = new HashMap<>();

    private boolean fresh(Player p) {
        int now = Bukkit.getCurrentTick();
        Integer before = lastStrike.put(p.getUniqueId(), now);
        return before == null || now - before > 4;
    }

    /** A Seeker clicks a solid Hider's block (on their screen it is a real block). */
    @Override
    public boolean clicked(Player p, Block block, boolean left) {
        if (!seeker(p.getUniqueId()) || phase != Phase.SEEK) {
            return false;
        }
        for (Map.Entry<UUID, Block> e : new ArrayList<>(solid.entrySet())) {
            if (e.getValue().equals(block)) {
                Player hider = Bukkit.getPlayer(e.getKey());
                if (hider != null && fresh(p)) {
                    struck(hider, p);
                }
                return true;
            }
        }
        return false;
    }

    /** A Seeker swings at a solid Hider's block (the server sees air there, so it is worked out here): that counts as hitting them. */
    @Override
    public void swung(Player p) {
        if (!seeker(p.getUniqueId()) || phase != Phase.SEEK || solid.isEmpty()) {
            return;
        }
        Location eye = p.getEyeLocation();
        for (Map.Entry<UUID, Block> e : new ArrayList<>(solid.entrySet())) {
            Block b = e.getValue();
            if (!b.getWorld().equals(eye.getWorld())) {
                continue;
            }
            RayTraceResult hit = BoundingBox.of(b).rayTrace(eye.toVector(), eye.getDirection(), 4.5);
            if (hit != null) {
                Player hider = Bukkit.getPlayer(e.getKey());
                if (hider != null && fresh(p)) {
                    struck(hider, p);
                }
                return;
            }
        }
    }

    /** A Seeker's first hit gives a Hider away; later hits hurt. */
    private void struck(Player hider, Player seeker) {
        UUID id = hider.getUniqueId();
        if (!givenAway.containsKey(id)) {
            undisguise(hider);
            givenAway.put(id, settings.revealed());
            hider.setGlowing(true);
            hider.playSound(hider.getLocation(), Sound.ENTITY_VILLAGER_HURT, 1f, 1.2f);
            seeker.playSound(seeker.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.4f);
            tell("minigames.hide.given-away", Placeholder.unparsed("player", hider.getName()));
            title(hider, "<red><bold>FOUND!", "<gray>Run! You hide again in " + settings.revealed() + "s", 30);
            return;
        }
        double health = hider.getHealth() - settings.damage();
        if (health <= 0) {
            died(hider, seeker, "caught");
        } else {
            hider.setHealth(health);
            hider.playHurtAnimation(0f);
        }
    }

    @Override
    public boolean mayHurt(Player victim, Player attacker) {
        return seeker(attacker.getUniqueId()) && !seeker(victim.getUniqueId());
    }

    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
            return;
        }
        event.setCancelled(true);
        if (phase == Phase.SEEK && attacker != null && seeker(attacker.getUniqueId()) && !seeker(victim.getUniqueId())
                && event instanceof EntityDamageByEntityEvent by && by.getDamager() == attacker) {
            struck(victim, attacker);
        }
    }

    /** A caught Hider joins the Seekers. */
    @Override
    public boolean died(Player p, Player killer, String reason) {
        UUID id = p.getUniqueId();
        if (seeker(id)) {
            Location back = startPlace(id);
            if (back != null) {
                minigames.move(p, back);
            }
            return true;
        }
        undisguise(p);
        givenAway.remove(id);
        p.setGlowing(false);
        seekers.add(id);
        caught.add(id);
        if (killer != null && killer != p) {
            addKill(killer, p);
            catches.merge(killer.getUniqueId(), 1, Integer::sum);
        }
        p.setHealth(20.0);
        Location back = point("seeker", 1);
        if (back != null) {
            minigames.move(p, back);
        }
        seekerKit(p);
        tell("minigames.hide.caught", Placeholder.unparsed("player", p.getName()),
                Placeholder.unparsed("seeker", killer == null ? "the void" : killer.getName()), Placeholder.unparsed("left", value("hiders", p)));
        title(p, "<red><bold>CAUGHT", "<gray>You're a Seeker now", 40);
        if (alive().stream().noneMatch(x -> !seeker(x)) && state() == MatchState.RUNNING) {
            hidersWon = false;
            UUID w = startSeekers.stream().filter(this::isAlive).findFirst().orElse(killer == null ? null : killer.getUniqueId());
            finish(w);
        }
        return true;
    }

    @Override
    public boolean eliminatesOutside() {
        return false;
    }

    @Override
    public void strayed(Player p) {
        Location back = startPlace(p.getUniqueId());
        minigames.move(p, back != null ? back : centre());
    }

    @Override
    protected void gone(Player p, String reason) {
        undisguise(p);
        p.setGlowing(false);
        if (state() != MatchState.RUNNING) {
            return;
        }
        if (alive().stream().noneMatch(this::seeker)) {
            hidersWon = true;
            finish(alive().size() == 1 ? alive().iterator().next() : null);
        } else if (alive().stream().noneMatch(x -> !seeker(x))) {
            hidersWon = false;
            finish(startSeekers.stream().filter(this::isAlive).findFirst().orElse(null));
        }
    }

    /** The time is up and somebody is still hidden: the Hiders win. */
    @Override
    protected void timeUp() {
        hidersWon = true;
        List<UUID> left = new ArrayList<>();
        for (UUID id : alive()) {
            if (!seeker(id)) {
                left.add(id);
            }
        }
        finish(left.size() == 1 ? left.get(0) : null);
    }

    /** Nano Games bets: the Hiders or the Seekers. */
    @Override
    public String betWinner() {
        return hidersWon ? "hiders" : "seekers";
    }

    @Override
    public boolean won(UUID id) {
        return hidersWon ? isAlive(id) && !seeker(id) : startSeekers.contains(id);
    }

    /**
     * The Hiders won: the Hiders still hidden share first place, then the Hiders caught (the last
     * caught first), then the Seekers who started (most catches first). The Seekers won: the Seekers
     * who started share first place, then the Hiders, the last caught first.
     */
    @Override
    public List<List<UUID>> standings() {
        List<List<UUID>> out = new ArrayList<>();
        List<UUID> hidden = new ArrayList<>();
        for (UUID id : alive()) {
            if (!seeker(id) && !left(id)) {
                hidden.add(id);
            }
        }
        List<UUID> starters = new ArrayList<>();
        for (UUID id : startSeekers) {
            if (!left(id)) {
                starters.add(id);
            }
        }
        starters.sort((a, b) -> catches.getOrDefault(b, 0) - catches.getOrDefault(a, 0));
        if (!hidersWon && !starters.isEmpty()) {
            out.add(starters);
        }
        if (!hidden.isEmpty()) {
            out.add(hidden);
        }
        List<UUID> found = new ArrayList<>(caught);
        Collections.reverse(found);
        for (UUID id : found) {
            if (!left(id)) {
                out.add(List.of(id));
            }
        }
        if (hidersWon) {
            for (UUID id : starters) {
                out.add(List.of(id));
            }
        }
        return out;
    }

    /** Coins on top for each Hider a Seeker catches (hide.yml). */
    @Override
    public long bonusCoins(UUID id) {
        return catches.getOrDefault(id, 0) * settings.foundCoins()
                + (won(id) ? hidersWon ? settings.hidersWin() : settings.seekersWin() : 0);
    }

    @Override
    protected void cleanup() {
        for (UUID id : new ArrayList<>(displays.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                undisguise(p);
            }
        }
        for (UUID id : new ArrayList<>(solid.keySet())) {
            unsolid(id);
        }
        for (BlockDisplay d : displays.values()) {
            d.remove();
        }
        displays.clear();
        for (Player p : online()) {
            p.setGlowing(false);
            p.removePotionEffect(PotionEffectType.INVISIBILITY);
            p.removePotionEffect(PotionEffectType.BLINDNESS);
        }
    }

    @Override
    protected void announce() {
        tell(hidersWon ? "minigames.hide.hiders-win" : "minigames.hide.seekers-win", Placeholder.unparsed("left", value("hiders", null)));
        for (Player p : online()) {
            boolean won = won(p.getUniqueId());
            title(p, won ? "<gold><bold>VICTORY" : "<red><bold>GAME OVER", hidersWon ? "<green>The Hiders win" : "<red>The Seekers win", 60);
            p.playSound(p.getLocation(), won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1f);
        }
    }

    Set<UUID> seekers() {
        return seekers;
    }

    Map<UUID, Block> solid() {
        return solid;
    }
}
