package com.phuwmc.core.minigames.colourrun;

import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Random;
import java.util.UUID;

/** One match of Colour Run: the platform, its speed and its turns. */
public final class ColourRunMatch extends SimpleMatch {

    private final ColourRunGame.Settings settings;
    private final Random random = new Random();
    /** The platform's floor height and where it is; null until it is built. */
    private final int floorY;
    private Platform platform;
    private Material colour;
    private BukkitTask mover;
    /** Ticks since GO, and since the platform started moving (negative before it moves). */
    private int ticksRunning;
    /** Ticks each player has spent with no part of them over the platform. */
    private final java.util.Map<UUID, Integer> offFor = new java.util.HashMap<>();
    /** How long someone can be beside the platform (in the air, falling) before they are out: a second. */
    private static final int OFF_TICKS = 20;
    private double moved, nextTurnAt;

    ColourRunMatch(MinigamesModule minigames, ColourRunGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
        Pos p = arena.points("platform").values().iterator().next();
        this.floorY = p.blockY() - 1;
    }

    /** Puts the platform where the "platform" point is (its middle), the first time it is needed. */
    private void build() {
        if (platform != null) {
            return;
        }
        Pos p = arena.points("platform").values().iterator().next();
        int size = settings.size();
        platform = new Platform(size, p.blockX() - size / 2, p.blockZ() - size / 2,
                arena.minX() + 1, arena.maxX() - 1, arena.minZ() + 1, arena.maxZ() - 1);
        colour = settings.colours().get(0);
        World w = world();
        if (w == null) {
            return;
        }
        for (int x = platform.x; x < platform.x + size; x++) {
            for (int z = platform.z; z < platform.z + size; z++) {
                w.getBlockAt(x, floorY, z).setType(colour, false);
            }
        }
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
        return "Stay on the platform! It moves, speeds up and turns without warning.";
    }

    /** Spread over the platform: a 4 x 4 pattern, each player on their own spot (16 spots). */
    @Override
    public Location startPlace(UUID id) {
        build();
        Integer place = places().get(id);
        World w = world();
        if (place == null || w == null) {
            return null;
        }
        int n = Math.floorMod(place - 1, 16), size = settings.size();
        double step = (size - 1) / 3.0;
        double x = platform.x + 0.5 + (n % 4) * step, z = platform.z + 0.5 + (n / 4) * step;
        Location centre = new Location(w, platform.x + size / 2.0, floorY + 1, platform.z + size / 2.0);
        Location at = new Location(w, x, floorY + 1, z);
        at.setDirection(centre.toVector().subtract(at.toVector()).setY(0).lengthSquared() < 0.01
                ? new org.bukkit.util.Vector(0, 0, 1) : centre.toVector().subtract(at.toVector()).setY(0));
        return at;
    }

    @Override
    protected void setup() {
        build();
    }

    @Override
    protected void begun() {
        mover = Bukkit.getScheduler().runTaskTimer(minigames.plugin(), this::move, 1L, 1L);
    }

    private int moveStartTick() {
        return (settings.stillSeconds() + settings.warnSeconds()) * 20;
    }

    /** Every tick while the match runs: the warning, then the platform slides on. */
    private void move() {
        if (state() != MatchState.RUNNING || platform == null) {
            return;
        }
        ticksRunning++;
        leftBehind();
        if (state() != MatchState.RUNNING) {
            return;
        }
        if (ticksRunning == settings.stillSeconds() * 20) {
            for (Player p : online()) {
                title(p, "<red><bold>⚠ GET READY", "<gray>The platform is about to move!", Math.max(20, settings.warnSeconds() * 20 + 10));
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 0.6f);
            }
        }
        int t = ticksRunning - moveStartTick();
        if (t < 0) {
            return;
        }
        double seconds = t / 20.0;
        if (t == 0) {
            platform.dir = platform.pickTurn(random);
            nextTurnAt = turnGap();
            for (Player p : online()) {
                p.sendActionBar(net.kyori.adventure.text.Component.text("The platform is moving!", net.kyori.adventure.text.format.NamedTextColor.GOLD));
                p.playSound(p.getLocation(), Sound.BLOCK_PISTON_EXTEND, 0.8f, 1f);
            }
        }
        if (seconds >= nextTurnAt) {
            platform.dir = platform.pickTurn(random);
            nextTurnAt = seconds + turnGap();
        }
        double speed = Platform.speed(settings.startSpeed(), settings.topSpeed(), settings.rampSeconds(), seconds);
        Material now = settings.colours().get(Platform.stage(settings.startSpeed(), settings.topSpeed(), speed, settings.colours().size()));
        if (now != colour) {
            colour = now;
            repaint();
            for (Player p : online()) {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.6f, 1.4f);
            }
        }
        moved += speed / 20.0;
        while (moved >= 1.0) {
            moved -= 1.0;
            slide();
        }
    }

    /**
     * Anyone not over the platform for a second is out, wherever they are: a fall is usually caught
     * sooner by its height ({@link #moved}), and this also catches a player held up in the air.
     */
    private void leftBehind() {
        for (Player p : alivePlayers()) {
            Location l = p.getLocation();
            if (Platform.over(platform, l.getX(), l.getZ(), 0.3)) {
                offFor.remove(p.getUniqueId());
                continue;
            }
            if (offFor.merge(p.getUniqueId(), 1, Integer::sum) >= OFF_TICKS && isAlive(p.getUniqueId())) {
                offFor.remove(p.getUniqueId());
                Player killer = minigames.lastAttacker(p, 5000);
                if (!died(p, killer, "void")) {
                    eliminate(p, killer, "void");
                }
                if (state() != MatchState.RUNNING) {
                    return;
                }
            }
        }
    }

    private double turnGap() {
        return settings.turnMin() + random.nextDouble() * (settings.turnMax() - settings.turnMin());
    }

    private void repaint() {
        World w = world();
        if (w == null) {
            return;
        }
        for (int x = platform.x; x < platform.x + platform.size; x++) {
            for (int z = platform.z; z < platform.z + platform.size; z++) {
                w.getBlockAt(x, floorY, z).setType(colour, false);
            }
        }
    }

    /** One block on: the row it leaves goes, the row it reaches appears. */
    private void slide() {
        World w = world();
        int ox = platform.x, oz = platform.z;
        if (w == null || !platform.step(random)) {
            return;
        }
        int size = platform.size;
        for (int x = ox; x < ox + size; x++) {
            for (int z = oz; z < oz + size; z++) {
                if (!platform.covers(x, z)) {
                    w.getBlockAt(x, floorY, z).setType(Material.AIR, false);
                }
            }
        }
        for (int x = platform.x; x < platform.x + size; x++) {
            for (int z = platform.z; z < platform.z + size; z++) {
                if (x < ox || x >= ox + size || z < oz || z >= oz + size) {
                    w.getBlockAt(x, floorY, z).setType(colour, false);
                }
            }
        }
    }

    /** Off the platform and falling: out once a few blocks below it, without waiting for the bottom of the box. */
    @Override
    public void moved(Player p, Location to) {
        if (to.getY() < floorY + 1 - settings.fallBlocks() && isAlive(p.getUniqueId())) {
            Player killer = minigames.lastAttacker(p, 5000);
            if (!died(p, killer, "void")) {
                eliminate(p, killer, "void");
            }
        }
    }

    /** Nothing hurts; a punch only pushes (colourrun.yml pvp). */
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
            case "speed" -> {
                int t = ticksRunning - moveStartTick();
                yield state() != MatchState.RUNNING || t < 0 ? "0"
                        : String.format(java.util.Locale.ROOT, "%.1f", Platform.speed(settings.startSpeed(), settings.topSpeed(), settings.rampSeconds(), t / 20.0));
            }
            case "heading" -> platform == null || platform.dir < 0 ? "-" : Platform.NAMES[platform.dir];
            default -> super.value(key, viewer);
        };
    }

    @Override
    protected void cleanup() {
        if (mover != null) {
            mover.cancel();
            mover = null;
        }
    }
}
