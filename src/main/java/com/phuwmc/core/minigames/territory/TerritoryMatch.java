package com.phuwmc.core.minigames.territory;

import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One match of Territory: the floor, who painted what, and who is locked in. */
public final class TerritoryMatch extends SimpleMatch {

    private final TerritoryGame.Settings settings;
    private final int floorY, minX, minZ;
    private Floor floor;
    private BukkitTask painter;
    private int ticks;
    /** Each player's number on the floor (their place - 1), and back. */
    private final Map<UUID, Integer> index = new HashMap<>();
    private final Map<Integer, UUID> byIndex = new HashMap<>();
    /** Who locked a player in, for the message that says so. */
    private String lockedBy = "";

    TerritoryMatch(MinigamesModule minigames, TerritoryGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
        Pos p = arena.points("spawn").values().iterator().next();
        this.floorY = p.blockY() - 1;
        this.minX = arena.minX();
        this.minZ = arena.minZ();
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
        return "Paint the white floor! Lock others in to knock them out. Most blocks wins.";
    }

    private Material colourOf(int i) {
        return settings.colours().get(i % settings.colours().size());
    }

    /** The white floor at the spawn points' height, inside the box: what can be painted. */
    @Override
    protected void setup() {
        World w = world();
        int width = arena.maxX() - minX + 1, depth = arena.maxZ() - minZ + 1;
        floor = new Floor(width, depth, Math.max(64, places().size() + 1));
        if (w == null) {
            return;
        }
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                if (w.getBlockAt(minX + x, floorY, minZ + z).getType() == settings.floor()) {
                    floor.setWhite(x, z);
                }
            }
        }
        for (Map.Entry<UUID, Integer> e : places().entrySet()) {
            index.put(e.getKey(), e.getValue() - 1);
            byIndex.put(e.getValue() - 1, e.getKey());
        }
    }

    @Override
    protected void begun() {
        for (Player p : alivePlayers()) {
            if (settings.speed() > 0) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, settings.speed() - 1, false, false, true));
            }
            Integer i = index.get(p.getUniqueId());
            if (i != null) {
                p.sendMessage(net.kyori.adventure.text.Component.text("Your colour: ", net.kyori.adventure.text.format.NamedTextColor.GRAY)
                        .append(net.kyori.adventure.text.Component.translatable(colourOf(i).translationKey())));
            }
        }
        painter = Bukkit.getScheduler().runTaskTimer(minigames.plugin(), this::everyTick, 1L, 2L);
    }

    /** Every 2 ticks: paint under everyone still in; every so often, who is locked in; every second, each one's count. */
    private void everyTick() {
        if (state() != MatchState.RUNNING || floor == null) {
            return;
        }
        ticks += 2;
        World w = world();
        for (Player p : alivePlayers()) {
            Integer i = index.get(p.getUniqueId());
            Location l = p.getLocation();
            if (i == null || w == null || l.getY() < floorY + 0.9 || l.getY() > floorY + 2.6) {
                continue;
            }
            int x = l.getBlockX() - minX, z = l.getBlockZ() - minZ;
            if (floor.paint(x, z, i)) {
                w.getBlockAt(l.getBlockX(), floorY, l.getBlockZ()).setType(colourOf(i), false);
            }
        }
        if (settings.lockIn() && ticks % settings.lockCheckTicks() < 2) {
            lockIns();
        }
        if (ticks % 20 == 0) {
            for (Player p : online()) {
                Integer i = index.get(p.getUniqueId());
                if (i != null && isAlive(p.getUniqueId())) {
                    p.sendActionBar(com.phuwmc.core.core.Text.parse("<green>Your territory: <white>" + floor.count(i) + "</white> blocks"));
                }
            }
        }
    }

    private void lockIns() {
        Set<Integer> in = new HashSet<>();
        for (UUID id : alive()) {
            Integer i = index.get(id);
            if (i != null) {
                in.add(i);
            }
        }
        // One at a time: each lock changes the floor, so the next is worked out again.
        for (int guard = 0; guard < 16 && state() == MatchState.RUNNING; guard++) {
            List<Floor.Lock> locks = floor.lockedIn(in, settings.minOpen());
            if (locks.isEmpty()) {
                return;
            }
            Floor.Lock l = locks.get(0);
            floor.apply(l);
            World w = world();
            if (w != null) {
                for (int c : l.cells()) {
                    w.getBlockAt(minX + c % floor.width, floorY, minZ + c / floor.width).setType(colourOf(l.by()), false);
                }
            }
            in.remove(l.victim());
            UUID victim = byIndex.get(l.victim()), by = byIndex.get(l.by());
            Player p = victim == null ? null : Bukkit.getPlayer(victim);
            lockedBy = by == null ? "someone" : names().getOrDefault(by, "someone");
            Player encloser = by == null ? null : Bukkit.getPlayer(by);
            if (encloser != null) {
                encloser.playSound(encloser.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.3f);
            }
            if (p != null && isAlive(victim)) {
                eliminate(p, null, "locked");
            }
        }
    }

    @Override
    protected void out(Player p, Player killer, String reason) {
        if (!reason.equals("locked")) {
            super.out(p, killer, reason);
            return;
        }
        tell("minigames.territory.locked", Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("by", lockedBy),
                Placeholder.unparsed("left", String.valueOf(alive().size())));
        if (p.isOnline()) {
            title(p, "<red><bold>LOCKED IN!", "<gray>" + lockedBy + " surrounded your territory", 50);
            p.playSound(p.getLocation(), Sound.BLOCK_IRON_DOOR_CLOSE, 1f, 0.7f);
        }
        gone(p, reason);
    }

    /** Time is up: the most blocks wins (a tie at the top is shared). */
    @Override
    protected void timeUp() {
        List<UUID> order = byBlocks();
        UUID best = order.isEmpty() ? null : order.get(0);
        if (best != null && order.size() > 1 && blocks(order.get(1)) == blocks(best)) {
            best = null;
        }
        finish(best);
    }

    private int blocks(UUID id) {
        Integer i = index.get(id);
        return floor == null || i == null ? 0 : floor.count(i);
    }

    private List<UUID> byBlocks() {
        List<UUID> ids = new ArrayList<>(names().keySet());
        ids.removeIf(this::left);
        ids.sort(Comparator.comparingInt((UUID id) -> -blocks(id)).thenComparing(id -> !isAlive(id)));
        return ids;
    }

    /** By blocks, the most first; players level on blocks share a place. Those who left come last. */
    @Override
    public List<List<UUID>> standings() {
        List<List<UUID>> out = new ArrayList<>();
        UUID w = winner();
        if (w != null) {
            out.add(List.of(w));
        }
        List<UUID> group = new ArrayList<>();
        int last = Integer.MIN_VALUE;
        for (UUID id : byBlocks()) {
            if (id.equals(w)) {
                continue;
            }
            if (!group.isEmpty() && blocks(id) != last) {
                out.add(group);
                group = new ArrayList<>();
            }
            group.add(id);
            last = blocks(id);
        }
        if (!group.isEmpty()) {
            out.add(group);
        }
        return out;
    }

    /** The blocks each player holds, kept as their score and added to their Top Territories total. */
    @Override
    public double score(UUID id) {
        return blocks(id);
    }

    @Override
    public int captures(UUID id) {
        return blocks(id);
    }

    @Override
    protected void announce() {
        super.announce();
        List<UUID> order = byBlocks();
        StringBuilder sb = new StringBuilder();
        for (int n = 0; n < Math.min(5, order.size()); n++) {
            UUID id = order.get(n);
            sb.append(n == 0 ? "" : "<dark_gray>, ").append("<gray>").append(n + 1).append(". <white>")
                    .append(com.phuwmc.core.core.Text.escape(names().getOrDefault(id, "?"))).append(" <gray>").append(blocks(id));
        }
        tell("minigames.territory.standings", Placeholder.parsed("list", sb.toString()));
    }

    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        switch (event.getCause()) {
            case VOID -> { }
            case ENTITY_ATTACK, ENTITY_SWEEP_ATTACK -> {
                if (settings.pvp() && attacker != null) {
                    event.setDamage(0.0);
                } else {
                    event.setCancelled(true);
                }
            }
            default -> event.setCancelled(true);
        }
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "blocks" -> viewer == null ? "0" : String.valueOf(blocks(viewer.getUniqueId()));
            case "rank" -> {
                if (viewer == null) {
                    yield "-";
                }
                List<UUID> order = byBlocks();
                int at = order.indexOf(viewer.getUniqueId());
                yield at < 0 ? "-" : "#" + (at + 1);
            }
            case "leader" -> {
                List<UUID> order = byBlocks();
                yield order.isEmpty() || blocks(order.get(0)) == 0 ? "-" : names().getOrDefault(order.get(0), "-");
            }
            default -> super.value(key, viewer);
        };
    }

    @Override
    protected void cleanup() {
        if (painter != null) {
            painter.cancel();
            painter = null;
        }
        for (Player p : online()) {
            p.removePotionEffect(PotionEffectType.SPEED);
        }
    }
}
