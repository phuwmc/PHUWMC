package com.phuwmc.core.minigames.sabotage;

import com.phuwmc.core.core.Moments;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.hunters.MovingWalls;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The facility's systems, which the Saboteurs turn against it: a power failure, a reactor meltdown, a
 * door lockdown, and the vents only they can use. One sabotage at a time ({@link SabotageDeck}); each
 * is started from the panel a Saboteur carries.
 */
final class Systems {

    static final Material PANEL = Material.REDSTONE_TORCH;
    static final int PANEL_SLOT = 8;

    private final SabotageMatch match;
    private final MinigamesModule minigames;
    private final SabotageGame.Facility cfg;
    private final SabotageDeck deck;
    private final Set<Block> fixPower = new HashSet<>();
    private final Map<Block, Integer> fixReactor = new HashMap<>();
    private final List<MovingWalls.Box> doors = new ArrayList<>();
    private final Map<Block, Block> vents = new HashMap<>();
    /** The way the admin looked at a vent when they marked it. */
    private final Map<Block, Float> ventYaw = new HashMap<>();
    /** Who has a hand on the reactor -> {which panel, when in ms}. */
    private final Map<Long, long[]> held = new HashMap<>();
    private final List<Block> shut = new ArrayList<>();
    private final Map<UUID, Long> ventReady = new HashMap<>();
    private final BossBar alarm = BossBar.bossBar(Text.parse("<#FF5555><bold>REACTOR MELTDOWN"), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
    private World world;
    private boolean failed;

    Systems(SabotageMatch match, MinigamesModule minigames, SabotageGame.Facility cfg) {
        this.match = match;
        this.minigames = minigames;
        this.cfg = cfg;
        Map<SabotageDeck.Kind, Integer> lasts = new EnumMap<>(SabotageDeck.Kind.class);
        lasts.put(SabotageDeck.Kind.POWER, cfg.powerSeconds());
        lasts.put(SabotageDeck.Kind.MELTDOWN, cfg.meltdownSeconds());
        lasts.put(SabotageDeck.Kind.DOORS, cfg.doorSeconds());
        this.deck = new SabotageDeck(cfg.firstAfter(), cfg.pause(), lasts);
    }

    private static Block block(World w, Pos at) {
        return w.getBlockAt((int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z()));
    }

    void load(Arena arena, World w) {
        world = w;
        if (w == null) {
            return;
        }
        arena.points("fix-power").values().forEach(at -> fixPower.add(block(w, at)));
        arena.points("fix-reactor").forEach((n, at) -> fixReactor.put(block(w, at), n));
        Map<Integer, int[]> corners = new HashMap<>();
        arena.points("door").forEach((n, at) -> corners.put(n, new int[]{(int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z())}));
        String problem = MovingWalls.problem(corners, MovingWalls.DOOR);
        if (!problem.isEmpty()) {
            minigames.plugin().getLogger().warning("[Sabotage] " + arena.name() + ": " + problem.replace("wall", "door") + ". That door is left out.");
        }
        doors.addAll(MovingWalls.boxes(corners, MovingWalls.DOOR));
        // Vents come in pairs: 1 leads to 2 and back, 3 to 4...
        TreeMap<Integer, Pos> v = new TreeMap<>(arena.points("vent"));
        for (Map.Entry<Integer, Pos> e : v.entrySet()) {
            int n = e.getKey();
            Pos other = v.get(n % 2 == 1 ? n + 1 : n - 1);
            if (other != null) {
                vents.put(block(w, e.getValue()), block(w, other));
                ventYaw.put(block(w, other), other.yaw());
            }
        }
    }

    /** A critical sabotage ran out: the Saboteurs have won. */
    boolean failed() {
        return failed;
    }

    /** The emergency button doesn't work while the reactor is going. */
    boolean critical() {
        return deck.active() != null && deck.active().critical;
    }

    private boolean available(SabotageDeck.Kind kind) {
        return switch (kind) {
            case POWER -> true;
            case MELTDOWN -> !fixReactor.isEmpty();
            case DOORS -> !doors.isEmpty();
        };
    }

    // ---- The Saboteur's panel ---------------------------------------------------------------------

    static ItemStack panelItem() {
        return Items.item(PANEL, "<#FFAA00>Sabotage", List.of("<gray>Right-click: turn the facility", "<gray>against the Personnel."), TagResolver.empty());
    }

    /** A right click with the panel in hand opens it. True = that was the panel. */
    boolean used(Player p) {
        if (p.getInventory().getItemInMainHand().getType() != PANEL || !match.saboteur(p.getUniqueId())) {
            return false;
        }
        if (!cfg.enabled() || !match.isAlive(p.getUniqueId()) || match.state() != MatchState.RUNNING || match.inMeeting()) {
            return true;
        }
        open(p);
        return true;
    }

    private void open(Player p) {
        int now = match.secondsPlayed();
        Menu menu = new Menu(p, 3, Text.parse("<dark_gray>Sabotage"));
        int[] slots = {11, 13, 15};
        Material[] icons = {Material.REDSTONE_LAMP, Material.TNT, Material.IRON_DOOR};
        String[][] what = {
                {"<gray>The Personnel can't see far for", "<gray>" + cfg.powerSeconds() + " seconds, or until someone", "<gray>resets the Electrical panel."},
                {"<gray>" + cfg.meltdownSeconds() + " seconds to hold the reactor", "<gray>panels. If nobody does,", "<#FFAA00>the Saboteurs win."},
                {"<gray>The doors near you shut", "<gray>for " + cfg.doorSeconds() + " seconds."}};
        SabotageDeck.Kind[] kinds = SabotageDeck.Kind.values();
        for (int i = 0; i < kinds.length; i++) {
            SabotageDeck.Kind kind = kinds[i];
            List<String> lore = new ArrayList<>(List.of(what[i]));
            lore.add("");
            int wait = deck.readyIn(now);
            lore.add(!available(kind) ? "<#FF5555>This map has nothing marked for it"
                    : deck.active() == kind ? "<#FFAA00>Running: " + deck.left(now) + "s left"
                    : wait < 0 ? "<gray>Another one is running"
                    : wait > 0 ? "<gray>Ready in <white>" + wait + "s" : "<white>» Click to start");
            menu.set(slots[i], Items.item(icons[i], "<#FFAA00>" + kind.title, lore, TagResolver.empty()), (who, click) -> {
                who.closeInventory();
                start(kind, who);
            });
        }
        menu.open(p);
    }

    boolean powerOut() {
        return deck.active() == SabotageDeck.Kind.POWER;
    }

    private void start(SabotageDeck.Kind kind, Player by) {
        int now = match.secondsPlayed();
        if (!cfg.enabled() || !match.isAlive(by.getUniqueId()) || !match.saboteur(by.getUniqueId()) || match.state() != MatchState.RUNNING
                || match.inMeeting() || !available(kind)) {
            return;
        }
        if (!deck.start(kind, now)) {
            int wait = deck.readyIn(now);
            by.sendActionBar(Text.parse(wait < 0 ? "<gray>Another sabotage is running." : "<gray>Ready in <white>" + wait + "s"));
            return;
        }
        switch (kind) {
            case POWER -> {
                dark();
                for (Player p : match.alivePlayers()) {
                    if (!match.saboteur(p.getUniqueId())) {
                        Moments.play(p, "sabotage.power-failure", Moments.tag("do", fixPower.isEmpty() ? "The lights are out" : "Reset the Electrical panel"));
                    }
                    match.sound(p, "power-failure", 0.9f, 0.7f);
                }
            }
            case MELTDOWN -> {
                held.clear();
                for (Player p : match.online()) {
                    p.showBossBar(alarm);
                    Moments.play(p, "sabotage.meltdown", Moments.tag("do", fixReactor.size() > 1 ? "Two of you: press both panels at the same time" : "Two of you: press the panel at the same time"));
                }
                bar(now);
            }
            case DOORS -> {
                Location at = by.getLocation();
                List<MovingWalls.Box> near = new ArrayList<>();
                MovingWalls.Box nearest = null;
                double best = Double.MAX_VALUE;
                for (MovingWalls.Box b : doors) {
                    double d = Math.sqrt(Math.pow((b.minX() + b.maxX()) / 2.0 - at.getX(), 2) + Math.pow((b.minY() + b.maxY()) / 2.0 - at.getY(), 2)
                            + Math.pow((b.minZ() + b.maxZ()) / 2.0 - at.getZ(), 2));
                    if (d <= cfg.doorRadius()) {
                        near.add(b);
                    }
                    if (d < best) {
                        best = d;
                        nearest = b;
                    }
                }
                if (near.isEmpty() && nearest != null) {
                    near.add(nearest);
                }
                for (MovingWalls.Box b : near) {
                    for (int x = b.minX(); x <= b.maxX(); x++) {
                        for (int y = b.minY(); y <= b.maxY(); y++) {
                            for (int z = b.minZ(); z <= b.maxZ(); z++) {
                                Block block = world.getBlockAt(x, y, z);
                                if (block.getType().isAir()) {
                                    block.setType(cfg.doorBlock(), false);
                                    shut.add(block);
                                }
                            }
                        }
                    }
                    match.soundAt(new Location(world, (b.minX() + b.maxX()) / 2.0 + 0.5, b.minY(), (b.minZ() + b.maxZ()) / 2.0 + 0.5), "doors-shut", 1.2f, 0.6f);
                }
                join();
            }
        }
        for (UUID id : match.saboteurs()) {
            Player s = org.bukkit.Bukkit.getPlayer(id);
            if (s != null) {
                minigames.plugin().messages().send(s, "minigames.sabotage.sabotage-started", Placeholder.unparsed("sabotage", kind.title),
                        Placeholder.unparsed("player", by.getName()));
            }
        }
    }

    /** Bars, panes and fences are joined to each other and to the wall beside them: on their own they are posts to walk between. */
    private void join() {
        for (Block b : shut) {
            if (!(b.getBlockData() instanceof org.bukkit.block.data.MultipleFacing bars)) {
                continue;
            }
            for (org.bukkit.block.BlockFace face : List.of(org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.EAST,
                    org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.WEST)) {
                if (bars.getAllowedFaces().contains(face)) {
                    Block beside = b.getRelative(face);
                    bars.setFace(face, beside.getType() == b.getType()
                            || beside.getBlockData().isFaceSturdy(face.getOppositeFace(), org.bukkit.block.BlockSupport.FULL));
                }
            }
            b.setBlockData(bars, false);
        }
    }

    /** Keeps the Personnel in the dark while the power is out (short effects, renewed, so they end by themselves). */
    private void dark() {
        for (Player p : match.alivePlayers()) {
            if (!match.saboteur(p.getUniqueId())) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 70, 0, false, false, false));
            }
        }
    }

    private void bar(int now) {
        int left = deck.left(now);
        alarm.progress(Math.max(0f, Math.min(1f, left / (float) Math.max(1, cfg.meltdownSeconds()))));
        alarm.name(Text.parse("<#FF5555><bold>REACTOR MELTDOWN</bold> <white>" + left + "s"));
    }

    // ---- Each second ------------------------------------------------------------------------------

    void tick() {
        int now = match.secondsPlayed();
        SabotageDeck.Kind was = deck.active();
        if (was == null) {
            return;
        }
        SabotageDeck.Tick tick = deck.tick(now);
        if (tick == SabotageDeck.Tick.FAILED) {
            clear(was);
            failed = true;
            return;
        }
        if (tick == SabotageDeck.Tick.OVER) {
            clear(was);
            if (was == SabotageDeck.Kind.POWER) {
                match.tell("minigames.sabotage.power-back");
            }
            return;
        }
        if (was == SabotageDeck.Kind.POWER) {
            dark();
        } else if (was == SabotageDeck.Kind.MELTDOWN) {
            bar(now);
            for (Player p : match.online()) {
                match.sound(p, "meltdown-alarm", 0.8f, deck.left(now) <= 10 ? 1.6f : 0.9f);
            }
        }
    }

    /** Undoes what a sabotage did to the world and the players. */
    private void clear(SabotageDeck.Kind kind) {
        switch (kind) {
            case POWER -> {
                for (Player p : match.online()) {
                    p.removePotionEffect(PotionEffectType.BLINDNESS);
                }
            }
            case MELTDOWN -> {
                held.clear();
                for (Player p : match.online()) {
                    p.hideBossBar(alarm);
                }
            }
            case DOORS -> {
                for (Block b : shut) {
                    if (b.getType() == cfg.doorBlock()) {
                        b.setType(Material.AIR, false);
                    }
                }
                if (!shut.isEmpty()) {
                    match.soundAt(shut.get(0).getLocation(), "doors-open", 1.2f, 0.6f);
                }
                shut.clear();
            }
        }
    }

    // ---- Clicks -----------------------------------------------------------------------------------

    /** A click on a repair panel or a vent. True = it was one of them. */
    boolean clicked(Player p, Block block) {
        boolean alive = match.isAlive(p.getUniqueId()) && match.state() == MatchState.RUNNING && !match.inMeeting();
        int now = match.secondsPlayed();
        if (fixPower.contains(block)) {
            if (alive && deck.active() == SabotageDeck.Kind.POWER) {
                deck.stop(now);
                clear(SabotageDeck.Kind.POWER);
                match.tell("minigames.sabotage.power-back");
                match.soundAt(block.getLocation(), "power-back", 1f, 1.1f);
            } else if (alive) {
                p.sendActionBar(Text.parse("<gray>The power is fine."));
            }
            return true;
        }
        Integer panel = fixReactor.get(block);
        if (panel != null) {
            if (alive && deck.active() == SabotageDeck.Kind.MELTDOWN) {
                long ms = System.currentTimeMillis();
                held.put(p.getUniqueId().getLeastSignificantBits(), new long[]{panel, ms});
                if (SabotageDeck.reactorHeld(fixReactor.size(), match.practice() ? 1 : Math.min(2, match.alivePlayers().size()), held, ms, cfg.holdSeconds() * 1000L)) {
                    deck.stop(now);
                    clear(SabotageDeck.Kind.MELTDOWN);
                    match.tell("minigames.sabotage.reactor-safe");
                    for (Player o : match.online()) {
                        match.sound(o, "reactor-safe", 0.8f, 1.2f);
                    }
                } else {
                    p.sendActionBar(Text.parse(fixReactor.size() > 1
                            ? "<#FFAA00>Holding. <white>Someone else must press the other panel at the same time!"
                            : "<#FFAA00>Holding. <white>Someone else must press it with you at the same time!"));
                    Moments.play(p, "sabotage.holding");
                }
            } else if (alive) {
                p.sendActionBar(Text.parse("<gray>The reactor is stable."));
            }
            return true;
        }
        Block to = vents.get(block);
        if (to != null) {
            // Only a Saboteur gets anywhere; to anyone else it is a grate in the floor.
            if (alive && cfg.enabled() && match.saboteur(p.getUniqueId())) {
                long ms = System.currentTimeMillis();
                if (ms >= ventReady.getOrDefault(p.getUniqueId(), 0L)) {
                    ventReady.put(p.getUniqueId(), ms + cfg.ventSeconds() * 1000L);
                    minigames.move(p, out(to, p));
                    match.sound(p, "vent", 0.6f, 0.8f);
                }
            }
            return true;
        }
        return false;
    }

    /** Where a player comes out of a vent: on a floor, never inside the wall it is in. */
    private Location out(Block vent, Player p) {
        World w = vent.getWorld();
        Vents.Exit e = Vents.exit(new Vents.Blocks() {
            @Override
            public boolean free(int x, int y, int z) {
                Block b = w.getBlockAt(x, y, z);
                return b.isPassable() && !b.isLiquid() || b.getBoundingBox().getHeight() <= 0.2;
            }

            @Override
            public boolean open(int x, int y, int z) {
                Block b = w.getBlockAt(x, y, z);
                return b.isPassable() && !b.isLiquid();
            }

            @Override
            public boolean ground(int x, int y, int z) {
                Block b = w.getBlockAt(x, y, z);
                return !b.isPassable() && b.getBoundingBox().getHeight() > 0.2 && b.getBoundingBox().getWidthX() > 0.9 && b.getBoundingBox().getWidthZ() > 0.9;
            }
        }, vent.getX(), vent.getY(), vent.getZ(), ventYaw.getOrDefault(vent, 0f));
        Block feet = w.getBlockAt(e.x(), e.y(), e.z());
        return new Location(w, e.x() + 0.5, e.y() + (feet.isPassable() ? 0 : Math.min(0.2, feet.getBoundingBox().getHeight())), e.z() + 0.5,
                e.yaw() == null ? p.getLocation().getYaw() : e.yaw(), e.yaw() == null ? p.getLocation().getPitch() : 0f);
    }

    // ---- Meetings and the end ---------------------------------------------------------------------

    /** A meeting stops whatever is running. */
    void meetingBegan() {
        SabotageDeck.Kind was = deck.active();
        if (was != null) {
            deck.stop(match.secondsPlayed());
            clear(was);
        }
    }

    void meetingEnded() {
        deck.rest(match.secondsPlayed());
    }

    void close() {
        for (SabotageDeck.Kind kind : SabotageDeck.Kind.values()) {
            clear(kind);
        }
    }

    /** For the sidebar: what is running, or "". */
    String running() {
        return deck.active() == null ? "" : deck.active().title;
    }
}
