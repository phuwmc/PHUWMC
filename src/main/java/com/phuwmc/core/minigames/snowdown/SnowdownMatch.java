package com.phuwmc.core.minigames.snowdown;

import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One match of Snowdown: the hits, the snowballs, and who leads. */
public final class SnowdownMatch extends SimpleMatch {

    private final SnowdownGame.Settings settings;
    private final Map<UUID, Integer> hits = new HashMap<>();
    /** When each player reached their hit count: of two players level, the first to get there is ahead. */
    private final Map<UUID, Long> reached = new HashMap<>();
    private int respawns;
    /** With unlimited snowballs: tops everyone's stack up every tick. */
    private org.bukkit.scheduler.BukkitTask topUp;

    SnowdownMatch(MinigamesModule minigames, SnowdownGame game, Arena arena) {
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
        return "Snowballs only: every hit on a player is a point. Most hits when time is up wins.";
    }

    @Override
    protected void equip(Player p) {
        p.getInventory().setItem(0, new ItemStack(Material.SNOWBALL, settings.snowballs()));
    }

    @Override
    protected void begun() {
        if (settings.unlimited()) {
            topUp = org.bukkit.Bukkit.getScheduler().runTaskTimer(minigames.plugin(), () -> {
                if (state() == MatchState.RUNNING) {
                    for (Player p : alivePlayers()) {
                        fill(p, settings.snowballs());
                    }
                }
            }, 1L, 1L);
        }
    }

    @Override
    protected void cleanup() {
        if (topUp != null) {
            topUp.cancel();
            topUp = null;
        }
    }

    /** Once a second (without unlimited snowballs): snowballs back, up to the most a player holds. */
    @Override
    protected void running() {
        if (settings.unlimited() || settings.refill() <= 0) {
            return;
        }
        for (Player p : alivePlayers()) {
            fill(p, settings.refill());
        }
    }

    /** Gives a player up to {@code add} snowballs, never more than the most they hold. */
    private void fill(Player p, int addAtMost) {
        int have = 0;
        for (ItemStack item : p.getInventory().getContents()) {
            if (item != null && item.getType() == Material.SNOWBALL) {
                have += item.getAmount();
            }
        }
        int add = Math.min(addAtMost, settings.snowballs() - have);
        if (add > 0) {
            ItemStack held = p.getInventory().getItem(0);
            if (held != null && held.getType() == Material.SNOWBALL) {
                held.setAmount(held.getAmount() + add);
            } else if (held == null || held.getType().isAir()) {
                p.getInventory().setItem(0, new ItemStack(Material.SNOWBALL, add));
            } else {
                p.getInventory().addItem(new ItemStack(Material.SNOWBALL, add));
            }
        }
    }

    /** A snowball that hits another player of this match: a point for the thrower, every time. */
    @Override
    public void projectileHit(Player shooter, ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Snowball) || !(event.getHitEntity() instanceof Player victim) || victim.equals(shooter)
                || state() != MatchState.RUNNING || !isAlive(victim.getUniqueId()) || !isAlive(shooter.getUniqueId())) {
            return;
        }
        UUID id = shooter.getUniqueId();
        int n = hits.merge(id, 1, Integer::sum);
        reached.put(id, playedMs());
        hit(victim, shooter);
        shooter.playSound(shooter.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.2f + Math.min(0.8f, (n % 10) * 0.08f));
        shooter.sendActionBar(com.phuwmc.core.core.Text.parse("<white>❄ Hit <yellow>" + com.phuwmc.core.core.Text.escape(victim.getName())
                + "</yellow>! <gray>Hits: <white>" + n + (settings.coinsPerHit() > 0 ? " <gold>+" + settings.coinsPerHit() + "⛃" : "")));
    }

    /** Only snowballs touch anyone: fists, falls and everything else do nothing. Snowballs push but never hurt. */
    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
            return;
        }
        if (event instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Snowball) {
            if (settings.knockback()) {
                event.setDamage(0.0);
            } else {
                event.setCancelled(true);
            }
            return;
        }
        event.setCancelled(true);
    }

    /** Nobody is ever out: a fall into the void puts the player back on the pad. */
    @Override
    public boolean died(Player p, Player killer, String reason) {
        if (reason.equals("left")) {
            return false;
        }
        respawn(p);
        return true;
    }

    @Override
    public boolean eliminatesOutside() {
        return false;
    }

    @Override
    public void strayed(Player p) {
        respawn(p);
    }

    private void respawn(Player p) {
        Location at = point("spawn", ++respawns);
        minigames.move(p, at != null ? at : centre());
        p.setFallDistance(0f);
        p.setFireTicks(0);
    }

    /** Snowballs lying around aren't picked up (everyone gets their own back each second). */
    @Override
    public boolean pickingUp(Player p, org.bukkit.entity.Item item) {
        return false;
    }

    public int hits(UUID id) {
        return hits.getOrDefault(id, 0);
    }

    /** Everyone who played and didn't leave, most hits first; level players by who got there first. */
    private List<UUID> ranking() {
        List<UUID> all = new ArrayList<>();
        for (UUID id : names().keySet()) {
            if (!left(id) && (isAlive(id) || hits(id) > 0)) {
                all.add(id);
            }
        }
        all.sort(Comparator.comparingInt((UUID id) -> -hits(id)).thenComparingLong(id -> reached.getOrDefault(id, Long.MAX_VALUE))
                .thenComparing(UUID::toString));
        return all;
    }

    /** Time is up: the most hits wins (no hits at all: nobody does). */
    @Override
    protected void timeUp() {
        List<UUID> order = ranking();
        finish(order.isEmpty() || hits(order.getFirst()) == 0 ? null : order.getFirst());
    }

    @Override
    public List<UUID> podiumOrder() {
        return ranking();
    }

    /** The winner, then everyone by hits (players with as many hits share a place). */
    @Override
    public List<List<UUID>> standings() {
        List<List<UUID>> out = new ArrayList<>();
        UUID w = winner();
        if (w != null && !left(w)) {
            out.add(List.of(w));
        }
        List<UUID> group = new ArrayList<>();
        int last = -1;
        for (UUID id : ranking()) {
            if (id.equals(w)) {
                continue;
            }
            if (hits(id) != last && !group.isEmpty()) {
                out.add(group);
                group = new ArrayList<>();
            }
            group.add(id);
            last = hits(id);
        }
        if (!group.isEmpty()) {
            out.add(group);
        }
        return out;
    }

    @Override
    public double score(UUID id) {
        return hits(id);
    }

    /** Coins for every hit (snowdown.yml coins-per-hit), paid with the place coins. */
    @Override
    public long bonusCoins(UUID id) {
        int paid = settings.maxPaidHits() > 0 ? Math.min(hits(id), settings.maxPaidHits()) : hits(id);
        return (long) paid * settings.coinsPerHit();
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "hits" -> viewer == null ? "0" : String.valueOf(hits(viewer.getUniqueId()));
            case "leader" -> {
                List<UUID> order = ranking();
                yield order.isEmpty() || hits(order.getFirst()) == 0 ? "-" : names().getOrDefault(order.getFirst(), "?");
            }
            case "most_hits" -> {
                List<UUID> order = ranking();
                yield String.valueOf(order.isEmpty() ? 0 : hits(order.getFirst()));
            }
            case "rank" -> {
                if (viewer == null) {
                    yield "-";
                }
                int i = ranking().indexOf(viewer.getUniqueId());
                yield i < 0 ? "-" : "#" + (i + 1);
            }
            default -> super.value(key, viewer);
        };
    }

    @Override
    protected void announce() {
        UUID w = winner();
        if (w != null) {
            tell("minigames.snowdown.most-hits", Placeholder.unparsed("player", names().getOrDefault(w, "?")),
                    Placeholder.unparsed("hits", String.valueOf(hits(w))));
        }
        super.announce();
    }
}
