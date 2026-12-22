package com.phuwmc.core.minigames.trytodeath;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * One match of TryToDeath. Each round: a challenge in a big title, a timer, and whoever hasn't done
 * it by the end is out. Nobody really gets hurt: the damage is only noticed, never dealt.
 */
public final class TryToDeathMatch extends SimpleMatch {

    private enum Phase { GAP, ROUND }

    private final TryToDeathGame.Settings settings;
    private final Random random = new Random();
    private final List<Challenge> playable = new ArrayList<>();
    private final List<String> recent = new ArrayList<>();
    private BukkitTask task;
    private Phase phase = Phase.GAP;
    private int ticks, round, roundTicks;
    private Challenge now;
    private final Set<UUID> done = new HashSet<>();
    private final Map<UUID, Integer> underwater = new HashMap<>();
    private final List<Entity> spawned = new ArrayList<>();

    TryToDeathMatch(MinigamesModule minigames, TryToDeathGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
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
        return "Do what the title says before time runs out, or you're out!";
    }

    /** Which challenges this arena can play: the blocks they need are built here, their points are set. */
    @Override
    protected void setup() {
        Set<Material> built = EnumSet.noneOf(Material.class);
        Set<Material> wanted = EnumSet.noneOf(Material.class);
        for (Challenge c : settings.challenges()) {
            wanted.addAll(c.needsBlocks());
        }
        World w = world();
        if (w != null && !wanted.isEmpty()) {
            for (int x = arena.minX(); x <= arena.maxX(); x++) {
                for (int y = arena.minY(); y <= arena.maxY(); y++) {
                    for (int z = arena.minZ(); z <= arena.maxZ(); z++) {
                        Material m = w.getBlockAt(x, y, z).getType();
                        if (wanted.contains(m)) {
                            built.add(m);
                        }
                    }
                }
            }
        }
        Set<String> groups = new HashSet<>();
        for (String g : List.of("anvil", "bee", "lightning")) {
            if (!arena.points(g).isEmpty()) {
                groups.add(g);
            }
        }
        for (Challenge c : settings.challenges()) {
            if (c.playable(built, groups)) {
                playable.add(c);
            }
        }
        minigames.plugin().getLogger().info("[Minigames] TryToDeath in " + arena.name() + ": " + playable.size() + " challenge(s) built here"
                + (playable.isEmpty() ? "" : " (" + String.join(", ", playable.stream().map(Challenge::id).toList()) + ")") + ".");
    }

    @Override
    protected void begun() {
        if (playable.isEmpty()) {
            tell("minigames.trytodeath.none-built");
            finish(null);
            return;
        }
        ticks = settings.gapTicks() - 20;
        task = Bukkit.getScheduler().runTaskTimer(minigames.plugin(), this::everyTick, 1L, 1L);
    }

    private void everyTick() {
        if (state() != MatchState.RUNNING) {
            return;
        }
        ticks++;
        if (phase == Phase.GAP) {
            if (ticks >= settings.gapTicks()) {
                startRound();
            }
            return;
        }
        if (ticks % 2 == 0) {
            for (Player p : alivePlayers()) {
                if (!done.contains(p.getUniqueId())) {
                    check(p);
                }
            }
        }
        if (now.anvils() && ticks % settings.anvilEveryTicks() == 0) {
            dropAnvils();
        }
        if (now.lightning() && ticks % 60 == 40) {
            strikePoints();
        }
        int left = roundTicks - ticks;
        if (left > 0 && left % 20 == 0) {
            for (Player p : alivePlayers()) {
                if (!done.contains(p.getUniqueId())) {
                    p.sendActionBar(Text.parse("<red><bold>" + Text.escape(now.title()) + "</bold></red> <gray>· <white>" + left / 20 + "s"));
                    if (left <= 60) {
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.5f);
                    }
                }
            }
        }
        if (ticks >= roundTicks || alive().stream().allMatch(done::contains)) {
            endRound();
        }
    }

    private void startRound() {
        List<Challenge> pick = new ArrayList<>(playable);
        if (pick.size() > 2) {
            pick.removeIf(c -> recent.contains(c.id()));
        }
        Collections.shuffle(pick, random);
        now = pick.isEmpty() ? playable.get(random.nextInt(playable.size())) : pick.get(0);
        recent.add(now.id());
        while (recent.size() > Math.min(2, playable.size() - 1)) {
            recent.remove(0);
        }
        round++;
        int seconds = now.secondsIn(round, settings.perRound(), settings.shortest());
        roundTicks = seconds * 20;
        ticks = 0;
        phase = Phase.ROUND;
        done.clear();
        underwater.clear();
        tell("minigames.trytodeath.challenge", Placeholder.unparsed("round", String.valueOf(round)), Placeholder.unparsed("title", now.title()),
                Placeholder.unparsed("subtitle", now.subtitle()), Placeholder.unparsed("seconds", String.valueOf(seconds)));
        for (Player p : online()) {
            title(p, "<red><bold>" + Text.escape(now.title()), "<gray>" + Text.escape(now.subtitle()), 60);
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.4f, 1.6f);
        }
        for (Player p : alivePlayers()) {
            p.getInventory().clear();
            List<Material> give = new ArrayList<>(now.give());
            Collections.shuffle(give, random);
            for (int i = 0; i < give.size() && i < 9; i++) {
                p.getInventory().setItem(i, new ItemStack(give.get(i)));
            }
            if (!now.eat().isEmpty()) {
                p.setFoodLevel(16); // hungry enough to eat
            }
        }
        if (now.bees()) {
            releaseBees();
        }
    }

    /** Touching a block, or holding their breath long enough: checked every other tick. */
    private void check(Player p) {
        if (!now.touch().isEmpty()) {
            BoundingBox box = p.getBoundingBox().expand(0.05, 0.1, 0.05);
            World w = p.getWorld();
            for (int x = (int) Math.floor(box.getMinX()); x <= (int) Math.floor(box.getMaxX()); x++) {
                for (int y = (int) Math.floor(box.getMinY()); y <= (int) Math.floor(box.getMaxY()); y++) {
                    for (int z = (int) Math.floor(box.getMinZ()); z <= (int) Math.floor(box.getMaxZ()); z++) {
                        if (now.touch().contains(w.getBlockAt(x, y, z).getType())) {
                            complete(p);
                            return;
                        }
                    }
                }
            }
        }
        if (now.underwaterTicks() > 0) {
            Block head = p.getEyeLocation().getBlock();
            boolean wet = head.getType() == Material.WATER || head.getType() == Material.BUBBLE_COLUMN;
            int held = wet ? underwater.merge(p.getUniqueId(), 2, Integer::sum) : 0;
            if (!wet) {
                underwater.remove(p.getUniqueId());
            } else if (held >= now.underwaterTicks()) {
                complete(p);
            }
        }
    }

    private void complete(Player p) {
        if (!done.add(p.getUniqueId())) {
            return;
        }
        tell("minigames.trytodeath.done", Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("count", String.valueOf(done.size())),
                Placeholder.unparsed("of", String.valueOf(alive().size())));
        title(p, "<green><bold>✔ DONE", "<gray>You survive this round", 30);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.6f);
        safe(p);
        Bukkit.getScheduler().runTaskLater(minigames.plugin(), () -> {
            if (p.isOnline() && isAlive(p.getUniqueId()) && state() == MatchState.RUNNING) {
                Location back = startPlace(p.getUniqueId());
                if (back != null) {
                    p.teleport(back);
                }
                safe(p);
            }
        }, 10L);
    }

    /** No fire, poison, wither or freezing left over, full health and food. */
    private void safe(Player p) {
        p.setFireTicks(0);
        p.setFreezeTicks(0);
        p.setFallDistance(0f);
        p.setRemainingAir(p.getMaximumAir());
        for (PotionEffect e : p.getActivePotionEffects()) {
            p.removePotionEffect(e.getType());
        }
        var max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20.0 : max.getValue());
        p.setFoodLevel(20);
    }

    /** Damage is noticed, never dealt: the right kind finishes the challenge. */
    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        event.setCancelled(true);
        if (phase != Phase.ROUND || now == null || done.contains(victim.getUniqueId())) {
            return;
        }
        String type = ((Keyed) event.getDamageSource().getDamageType()).getKey().getKey().toLowerCase(Locale.ROOT);
        if (now.damage().contains(type)) {
            victim.playHurtAnimation(0f);
            complete(victim);
        }
    }

    @Override
    public void ate(Player p, ItemStack item) {
        if (phase == Phase.ROUND && now != null && now.eat().contains(item.getType())) {
            complete(p);
        }
    }

    /** Out of the bottom of the arena: the void challenge done, or just back to the start. Never out for it. */
    @Override
    public boolean died(Player p, Player killer, String reason) {
        if (!reason.equals("void")) {
            return super.died(p, killer, reason);
        }
        if (phase == Phase.ROUND && now != null && now.fallOut() && !done.contains(p.getUniqueId())) {
            complete(p);
        } else {
            Location back = startPlace(p.getUniqueId());
            if (back != null) {
                p.teleport(back);
            }
            safe(p);
        }
        return true;
    }

    private void dropAnvils() {
        World w = world();
        if (w == null) {
            return;
        }
        for (Pos pos : arena.points("anvil").values()) {
            Location at = pos.location().clone().add(random.nextDouble() * 2 - 1, 0, random.nextDouble() * 2 - 1);
            FallingBlock f = w.spawn(at, FallingBlock.class, fb -> {
                fb.setBlockData(Material.ANVIL.createBlockData());
                fb.setDropItem(false);
                fb.setHurtEntities(true);
                fb.setCancelDrop(true);
            });
            spawned.add(f);
        }
    }

    private void releaseBees() {
        World w = world();
        if (w == null) {
            return;
        }
        for (Pos pos : arena.points("bee").values()) {
            for (int i = 0; i < settings.beesPerPoint(); i++) {
                Bee bee = own(() -> w.spawn(pos.location(), Bee.class, b -> {
                    b.setAnger(Integer.MAX_VALUE);
                    b.setRemoveWhenFarAway(false);
                    b.setPersistent(false);
                }));
                Player target = nearest(pos.location());
                if (target != null) {
                    bee.setTarget(target);
                }
                spawned.add(bee);
            }
        }
    }

    private Player nearest(Location at) {
        Player best = null;
        double d = Double.MAX_VALUE;
        for (Player p : alivePlayers()) {
            if (!done.contains(p.getUniqueId()) && p.getWorld().equals(at.getWorld()) && p.getLocation().distanceSquared(at) < d) {
                d = p.getLocation().distanceSquared(at);
                best = p;
            }
        }
        return best;
    }

    /** Lightning on every "lightning" point: whoever stands on one is done (only the flash and the sound, never fire). */
    private void strikePoints() {
        World w = world();
        if (w == null) {
            return;
        }
        for (Pos pos : arena.points("lightning").values()) {
            Location at = pos.location();
            w.strikeLightningEffect(at);
            for (Player p : alivePlayers()) {
                if (!done.contains(p.getUniqueId()) && p.getWorld().equals(w) && p.getLocation().distanceSquared(at) <= 2.25) {
                    complete(p);
                }
            }
        }
    }

    /** The timer is up: who didn't do it is out. If that would be everyone, nobody is. */
    private void endRound() {
        phase = Phase.GAP;
        ticks = 0;
        List<Player> failed = new ArrayList<>();
        for (Player p : alivePlayers()) {
            if (!done.contains(p.getUniqueId())) {
                failed.add(p);
            }
        }
        clearRound();
        if (failed.size() >= alive().size()) {
            tell("minigames.trytodeath.nobody-did-it");
        } else {
            for (Player p : failed) {
                if (settings.lightningOnOut()) {
                    p.getWorld().strikeLightningEffect(p.getLocation());
                }
                eliminate(p, null, "failed");
            }
        }
        // Everyone still in goes back to the start for the next one.
        for (Player p : alivePlayers()) {
            Location back = startPlace(p.getUniqueId());
            if (back != null) {
                p.teleport(back);
            }
            safe(p);
            p.getInventory().clear();
        }
    }

    /** Bees, falling anvils and landed anvils go; the challenge's blocks stay as the owner built them. */
    private void clearRound() {
        for (Entity e : spawned) {
            if (e.isValid()) {
                e.remove();
            }
        }
        spawned.clear();
        World w = world();
        if (w != null && now != null && now.anvils()) {
            for (Pos pos : arena.points("anvil").values()) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        for (int y = pos.blockY(); y >= arena.minY(); y--) {
                            Block b = w.getBlockAt(pos.blockX() + dx, y, pos.blockZ() + dz);
                            Material m = b.getType();
                            if (m == Material.ANVIL || m == Material.CHIPPED_ANVIL || m == Material.DAMAGED_ANVIL) {
                                b.setType(Material.AIR, false);
                            }
                        }
                    }
                }
            }
        }
    }

    @Override
    protected void out(Player p, Player killer, String reason) {
        if (!reason.equals("failed")) {
            super.out(p, killer, reason);
            return;
        }
        tell("minigames.trytodeath.out", Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("left", String.valueOf(alive().size())));
        if (p.isOnline()) {
            title(p, "<red><bold>OUT!", "<gray>You didn't do it in time", 50);
        }
        gone(p, reason);
    }

    @Override
    protected void gone(Player p, String reason) {
        if (p.isOnline()) {
            p.getInventory().clear();
            safe(p);
        }
    }

    @Override
    public boolean breaking(Player p, Block block) {
        return false;
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "round" -> String.valueOf(round);
            case "challenge" -> now == null || phase != Phase.ROUND ? "-" : now.title();
            case "round_time" -> phase == Phase.ROUND ? String.valueOf(Math.max(0, (roundTicks - ticks) / 20)) : "-";
            default -> super.value(key, viewer);
        };
    }

    @Override
    protected void cleanup() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        clearRound();
        for (Player p : online()) {
            p.getInventory().clear();
            safe(p);
        }
    }
}
