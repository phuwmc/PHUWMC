package com.phuwmc.core.minigames.slimewalls;

import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** One match of Slime Walls: the walls, their holes and the random events. */
public final class SlimeWallsMatch extends SimpleMatch {

    /** What each event is called on screen. */
    private static final Map<String, String> EVENT_NAMES = Map.of("speed", "Speed boost", "slowness", "Slowness", "jump", "Jump boost",
            "blindness", "Blindness", "double", "Double wall", "shrink", "Shrinking platform", "snowballs", "Knockback snowballs",
            "reverse", "Reversed wall");

    private final SlimeWallsGame.Settings settings;
    private final Random random = new Random();
    /** The platform: floor height and its corners (inclusive), from the arena's box. */
    private final int floorY, x0, x1, z0, z1;
    private final List<Wall> walls = new ArrayList<>();
    /** Walls started so far (the one on the platform now is this one), and walls everyone still in has got past. */
    private int wallNo, passed;
    private Wall.Side lastSide;
    private String event;
    /** Rings of the platform's edge that have crumbled away (the shrinking platform event). */
    private int ring;
    private double progress;
    private int waitTicks, ticks;
    private BukkitTask task;
    /** Walls each player got past before they were out. */
    private final Map<UUID, Integer> survived = new HashMap<>();

    SlimeWallsMatch(MinigamesModule minigames, SlimeWallsGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
        Pos p = arena.points("floor").values().iterator().next();
        this.floorY = p.blockY() - 1;
        this.x0 = arena.minX();
        this.x1 = arena.maxX();
        this.z0 = arena.minZ();
        this.z1 = arena.maxZ();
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
        return "Dodge the walls! Stand in a hole as each slime wall slides past.";
    }

    /** Spread over the middle of the platform: a 4 x 4 pattern, each player on their own spot. */
    @Override
    public Location startPlace(UUID id) {
        Integer place = places().get(id);
        World w = world();
        if (place == null || w == null) {
            return null;
        }
        int n = Math.floorMod(place - 1, 16);
        double width = x1 - x0 + 1, depth = z1 - z0 + 1;
        double x = x0 + width * (0.2 + 0.2 * (n % 4)) , z = z0 + depth * (0.2 + 0.2 * (n / 4));
        Location at = new Location(w, Math.floor(x) + 0.5, floorY + 1, Math.floor(z) + 0.5);
        at.setYaw(90); // facing west, where the first walls come from by default
        return at;
    }

    @Override
    protected void begun() {
        waitTicks = 60;
        task = Bukkit.getScheduler().runTaskTimer(minigames.plugin(), this::everyTick, 1L, 1L);
    }

    // ---- The platform's rows --------------------------------------------------------------

    private int rows(Wall.Side side) {
        return side.alongX() ? x1 - x0 + 1 : z1 - z0 + 1;
    }

    private int length(Wall.Side side) {
        return side.alongX() ? z1 - z0 + 1 : x1 - x0 + 1;
    }

    /** The block x of row r (for a wall moving along x) or z (along z). */
    private int rowAt(Wall.Side side, int r) {
        return switch (side) {
            case WEST -> x0 + r;
            case EAST -> x1 - r;
            case NORTH -> z0 + r;
            case SOUTH -> z1 - r;
        };
    }

    private void paint(Wall w, Material m) {
        World world = world();
        if (world == null || w.row < 0 || w.row >= rows(w.side)) {
            return;
        }
        int line = rowAt(w.side, w.row);
        for (int i = 0; i < length(w.side); i++) {
            if (w.holes.contains(i)) {
                continue;
            }
            int x = w.side.alongX() ? line : x0 + i, z = w.side.alongX() ? z0 + i : line;
            for (int y = floorY + 1; y <= floorY + settings.height(); y++) {
                world.getBlockAt(x, y, z).setType(m, false);
            }
        }
    }

    // ---- Every tick -----------------------------------------------------------------------

    private void everyTick() {
        if (state() != MatchState.RUNNING) {
            return;
        }
        ticks++;
        fallen();
        if (state() != MatchState.RUNNING) {
            return;
        }
        if (walls.isEmpty()) {
            if (--waitTicks <= 0) {
                nextWall();
            }
            return;
        }
        if ("snowballs".equals(event) && ticks % 20 == 0) {
            snowball();
        }
        progress += Wall.speed(wallNo, settings.speedStart(), settings.speedGrowth(), settings.speedTop()) / 20.0;
        while (progress >= 1.0 && !walls.isEmpty() && state() == MatchState.RUNNING) {
            progress -= 1.0;
            step();
        }
    }

    /** A player who has fallen below the platform (the edge crumbled, or a push) is out. */
    private void fallen() {
        for (Player p : alivePlayers()) {
            if (p.getLocation().getY() < floorY + 1 - settings.outBelow()) {
                out(p, "void");
                if (state() != MatchState.RUNNING) {
                    return;
                }
            }
        }
    }

    private void out(Player p, String reason) {
        if (!isAlive(p.getUniqueId())) {
            return;
        }
        survived.put(p.getUniqueId(), passed);
        Player killer = minigames.lastAttacker(p, 5000);
        if (!died(p, killer, reason)) {
            eliminate(p, killer, reason);
        }
        p.sendMessage(com.phuwmc.core.core.Text.parse("<gray>You got past <yellow>" + passed + "</yellow> wall" + (passed == 1 ? "" : "s") + "."));
    }

    private void nextWall() {
        wallNo++;
        progress = 0;
        event = null;
        if (settings.eventEvery() > 0 && wallNo % settings.eventEvery() == 0 && !settings.events().isEmpty()) {
            List<String> on = new ArrayList<>(settings.events());
            if (Math.min(x1 - x0, z1 - z0) + 1 - 2 * (ring + 1) < 4) {
                on.remove("shrink"); // too small to crumble any more
            }
            if (!on.isEmpty()) {
                event = on.get(random.nextInt(on.size()));
            }
        }
        Wall.Side side = wallNo < settings.anySideFrom() ? settings.firstSide() : Wall.Side.values()[random.nextInt(4)];
        if ("reverse".equals(event)) {
            side = (lastSide == null ? settings.firstSide() : lastSide).opposite();
        }
        lastSide = side;
        if ("shrink".equals(event)) {
            crumble();
        }
        int count = Wall.holeCount(wallNo, settings.holesStart(), settings.holesFewerEvery(), settings.holesMin());
        int width = Wall.holeWidth(wallNo, settings.holeWidthStart(), settings.holeNarrowerEvery());
        walls.add(new Wall(side, Wall.holes(random, length(side), ring, count, width), -1));
        if ("double".equals(event)) {
            walls.add(new Wall(side, Wall.holes(random, length(side), ring, count, width), -4));
        }
        double speed = Wall.speed(wallNo, settings.speedStart(), settings.speedGrowth(), settings.speedTop());
        int effectTicks = (int) Math.ceil((rows(side) + 6) / speed * 20);
        String name = event == null ? null : EVENT_NAMES.get(event);
        for (Player p : online()) {
            if (name != null) {
                title(p, "<gold><bold>⚡ " + name + "!", "<gray>Wall " + wallNo + " comes from the " + side.name().toLowerCase(java.util.Locale.ROOT), 50);
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.6f);
            } else {
                p.sendActionBar(com.phuwmc.core.core.Text.parse("<green>Wall " + wallNo + " <gray>from the <white>"
                        + side.name().toLowerCase(java.util.Locale.ROOT)));
                p.playSound(p.getLocation(), Sound.BLOCK_PISTON_EXTEND, 0.7f, 1.2f);
            }
            if (!isAlive(p.getUniqueId()) || event == null) {
                continue;
            }
            switch (event) {
                case "speed" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, effectTicks, 1, false, false, true));
                case "slowness" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, effectTicks, 0, false, false, true));
                case "jump" -> p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, effectTicks, 1, false, false, true));
                case "blindness" -> p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 0, false, false, true));
                default -> { }
            }
        }
    }

    /** One block on for every wall: it leaves its row, takes the next, and pushes off anyone it touches. */
    private void step() {
        for (Iterator<Wall> it = walls.iterator(); it.hasNext(); ) {
            Wall w = it.next();
            paint(w, Material.AIR);
            w.row++;
            if (w.row >= rows(w.side)) {
                it.remove();
                continue;
            }
            paint(w, settings.block());
            if (w.row >= 0) {
                hit(w);
            }
            if (state() != MatchState.RUNNING) {
                return;
            }
        }
        if (walls.isEmpty()) {
            passed++;
            for (Player p : alivePlayers()) {
                survived.put(p.getUniqueId(), passed);
                p.removePotionEffect(PotionEffectType.SPEED);
                p.removePotionEffect(PotionEffectType.SLOWNESS);
                p.removePotionEffect(PotionEffectType.JUMP_BOOST);
            }
            event = null;
            waitTicks = (int) Math.round(settings.pauseSeconds() * 20);
        }
    }

    /** Anyone on the wall's row, not in a hole, is pushed off and out. */
    private void hit(Wall w) {
        int line = rowAt(w.side, w.row);
        for (Player p : alivePlayers()) {
            Location l = p.getLocation();
            int bx = l.getBlockX(), bz = l.getBlockZ();
            int on = w.side.alongX() ? bx : bz, across = w.side.alongX() ? bz - z0 : bx - x0;
            if (on != line || w.holes.contains(across) || l.getY() > floorY + 1 + settings.height()) {
                continue;
            }
            p.setVelocity(new Vector(w.side.dx * 1.6, 0.6, w.side.dz * 1.6));
            p.playSound(l, Sound.BLOCK_SLIME_BLOCK_HIT, 1f, 0.8f);
            World world = world();
            if (world != null) {
                world.spawnParticle(Particle.ITEM_SLIME, l.clone().add(0, 1, 0), 20, 0.3, 0.5, 0.3, 0.05);
            }
            out(p, "void");
            if (state() != MatchState.RUNNING) {
                return;
            }
        }
    }

    /** The shrinking platform: its outer ring of floor falls away. */
    private void crumble() {
        World world = world();
        if (world == null) {
            return;
        }
        int r = ring++;
        for (int x = x0 + r; x <= x1 - r; x++) {
            for (int z = z0 + r; z <= z1 - r; z++) {
                if (x == x0 + r || x == x1 - r || z == z0 + r || z == z1 - r) {
                    world.getBlockAt(x, floorY, z).setType(Material.AIR, false);
                }
            }
        }
        for (Player p : online()) {
            p.playSound(p.getLocation(), Sound.BLOCK_GRAVEL_BREAK, 1f, 0.7f);
        }
    }

    /** Knockback snowballs: someone gets knocked a block or two sideways. */
    private void snowball() {
        List<Player> alive = alivePlayers();
        if (alive.isEmpty()) {
            return;
        }
        Player p = alive.get(random.nextInt(alive.size()));
        double a = random.nextDouble() * Math.PI * 2;
        p.setVelocity(p.getVelocity().add(new Vector(Math.cos(a) * 0.7, 0.3, Math.sin(a) * 0.7)));
        World world = world();
        if (world != null) {
            world.spawnParticle(Particle.ITEM_SNOWBALL, p.getLocation().add(0, 1.2, 0), 12, 0.2, 0.2, 0.2, 0.05);
        }
        p.playSound(p.getLocation(), Sound.ENTITY_SNOWBALL_THROW, 1f, 1f);
        p.sendActionBar(com.phuwmc.core.core.Text.parse("<aqua>❄ A snowball hits you!"));
    }

    // ---- Framework hooks ------------------------------------------------------------------

    /** Nothing hurts. */
    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.VOID) {
            event.setCancelled(true);
        }
    }

    /** The walls a player got past: their score, and their record is the best one. */
    @Override
    public double score(UUID id) {
        return isAlive(id) ? passed : survived.getOrDefault(id, 0);
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "wall" -> String.valueOf(Math.max(1, wallNo));
            case "walls" -> String.valueOf(viewer == null ? passed : (int) score(viewer.getUniqueId()));
            case "speed" -> String.format(java.util.Locale.ROOT, "%.1f",
                    Wall.speed(Math.max(1, wallNo), settings.speedStart(), settings.speedGrowth(), settings.speedTop()));
            case "event" -> event == null ? "-" : EVENT_NAMES.get(event);
            default -> super.value(key, viewer);
        };
    }

    @Override
    protected void cleanup() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Wall w : walls) {
            paint(w, Material.AIR);
        }
        walls.clear();
    }
}
