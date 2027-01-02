package com.phuwmc.core.minigames;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.GameInfo;
import com.phuwmc.core.minigames.framework.GameType;
import com.phuwmc.core.minigames.framework.Pos;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The arena guide: /minigames setup &lt;game&gt; &lt;name&gt;. One step at a time, with a setup stick and a bar at
 * the top of the screen that says what the current step is. It asks only for what the game needs
 * ({@link ArenaSetupPlan}), stores everything exactly as the single commands (setarena, setpoint, setplot)
 * do, and ends by saving the arena's blocks and opening it for matches.
 */
final class ArenaSetup implements Listener {

    /** One admin's guide. */
    private static final class Session {
        final String arena;
        int group;
        /** What was set in this session, newest first, for /minigames setup back: "corner1", "corner2" or "point:group:n". */
        final Deque<String> done = new ArrayDeque<>();
        BossBar bar;
        long lastClick;

        Session(String arena) {
            this.arena = arena;
        }
    }

    private final PHUWMCCore plugin;
    private final MinigamesModule m;
    private final Map<UUID, Session> sessions = new HashMap<>();

    ArenaSetup(PHUWMCCore plugin, MinigamesModule m) {
        this.plugin = plugin;
        this.m = m;
    }

    // ---- The command ------------------------------------------------------------------------

    static final List<String> WORDS = List.of("here", "next", "skip", "back", "cancel", "ring", "stick");

    /** /minigames setup ... (args[0] is "setup"). */
    void command(Player p, String[] args) {
        Session s = sessions.get(p.getUniqueId());
        if (args.length < 2) {
            if (s != null) {
                show(p, s);
            } else {
                say(p, "info", "The arena guide: <white>/minigames setup <game> <name></white> for a new arena, or <white>/minigames setup <arena></white>"
                        + " to carry on with one. It asks for one thing at a time.");
            }
            return;
        }
        String word = args[1].toLowerCase(Locale.ROOT);
        if (word.equals("ring") && s != null) {
            ring(p, s, args);
            return;
        }
        if (args.length == 2 && WORDS.contains(word)) {
            if (s == null) {
                say(p, "error", "You aren't setting up an arena. Start with <white>/minigames setup <game> <name></white>.");
                return;
            }
            switch (word) {
                case "here" -> act(p, s, null, true);
                case "next", "skip" -> next(p, s);
                case "ring" -> say(p, "info", "A ring of points round where you stand: <white>/minigames setup ring <count> <radius> [out]</white>."
                        + " They face you; with <white>out</white> they face away.");
                case "stick" -> {
                    takeStick(p); // (never two of them)
                    giveStick(p);
                    show(p, s);
                }
                case "back" -> back(p, s);
                default -> {
                    end(p);
                    say(p, "info", "Stopped. What you set for <white>" + esc(s.arena) + "</white> is kept; carry on with <white>/minigames setup "
                            + esc(s.arena) + "</white>, or go to one step with <white>/minigames setup " + esc(s.arena) + " <kind></white>.");
                }
            }
            return;
        }
        if (args.length == 2) {
            Arena a = m.arenas().get(args[1]);
            if (a == null) {
                say(p, "error", "There is no arena called <white>" + esc(args[1]) + "</white>. A new one: <white>/minigames setup <game> <name></white>.");
                return;
            }
            if (s != null && s.arena.equals(a.name())) {
                takeStick(p); // they are in the middle of it: the stick back, and on with the same step
                giveStick(p);
                show(p, s);
                return;
            }
            begin(p, a, false);
            return;
        }
        // An arena and one of its steps: straight to that step, whatever has been done.
        Arena known = m.arenas().get(args[1]);
        GameType its = known == null ? null : m.registry().get(known.game());
        int at = its == null ? -1 : ArenaSetupPlan.indexOf(its.requirements(), args[2]);
        if (at >= 0) {
            begin(p, known, false, at);
            return;
        }
        GameType game = m.registry().get(args[1]);
        if (game == null) {
            List<String> ids = new ArrayList<>();
            for (GameType g : m.registry().all()) {
                ids.add(g.id());
            }
            say(p, "error", "<white>" + esc(args[1]) + "</white> isn't a game. Games: " + String.join(", ", ids));
            return;
        }
        if (!Arena.validName(args[2])) {
            say(p, "error", "An arena name is 1-32 letters, digits, _ or -.");
            return;
        }
        Arena a = m.arenas().get(args[2]);
        if (a != null && !a.game().equals(game.id())) {
            say(p, "error", "<white>" + esc(a.name()) + "</white> is already an arena, for " + a.game() + ".");
            return;
        }
        boolean created = a == null;
        if (created) {
            try {
                a = m.arenas().create(args[2], game.id());
            } catch (IOException e) {
                say(p, "error", "Could not save the arena: " + esc(String.valueOf(e.getMessage())));
                return;
            }
        }
        begin(p, a, created);
    }

    private void begin(Player p, Arena a, boolean created) {
        begin(p, a, created, -1);
    }

    /** @param at the step to start at (an index among the kinds of point), or -1: where the arena had got to */
    private void begin(Player p, Arena a, boolean created, int at) {
        GameType game = m.registry().get(a.game());
        if (game == null) {
            say(p, "error", "<white>" + esc(a.name()) + "</white>'s game isn't one this version has.");
            return;
        }
        if (m.runtime().busy(a)) {
            say(p, "error", "<white>" + esc(a.name()) + "</white> has a match or is being restored. Try again in a moment.");
            return;
        }
        end(p);
        Session s = new Session(a.name());
        s.group = at >= 0 ? at : created ? 0 : ArenaSetupPlan.resumeAt(a.game(), game.requirements(), a.enabled(), g -> a.points(g).keySet());
        sessions.put(p.getUniqueId(), s);
        giveStick(p);
        say(p, "success", (created ? "Setting up <white>" : "Carrying on with <white>") + esc(a.name()) + "</white> for " + esc(gameName(a.game()))
                + ". You have the setup stick. <gray>Undo: <white>/minigames setup back</white>, stop: <white>/minigames setup cancel</white>.");
        show(p, s);
    }

    // ---- Steps ------------------------------------------------------------------------------

    private ArenaSetupPlan.Step step(Arena a, Session s) {
        GameType game = m.registry().get(a.game());
        return ArenaSetupPlan.step(a.game(), game.requirements(), game.maxPlayers(), a.corner1() != null, a.corner2() != null, s.group,
                g -> a.points(g).keySet());
    }

    /** Says what the current step is (chat and the bar), or finishes when nothing is left. */
    private void show(Player p, Session s) {
        Arena a = m.arenas().get(s.arena);
        if (a == null) {
            end(p);
            say(p, "error", "The arena <white>" + esc(s.arena) + "</white> is gone.");
            return;
        }
        ArenaSetupPlan.Step step = step(a, s);
        if (step.kind() == ArenaSetupPlan.Kind.FINISH) {
            finish(p, s, a);
            return;
        }
        String line;
        if (step.kind() == ArenaSetupPlan.Kind.POINT) {
            boolean plot = a.game().equals("buildbattle") && step.group().equals("plot");
            String count = "<dark_gray>(" + step.have() + " set" + (step.need() > step.have() ? ", needs " + step.need() : "")
                    + (step.most() < 64 ? ", up to " + step.most() : "") + ")";
            line = step.text() + (plot ? ", then right-click with the setup stick. "
                    : ", then right-click with the stick. <gray>Or right-click a block: the point goes on it, facing the way you look. A whole ring:"
                    + " <white>/minigames setup ring <count> <radius></white>.</gray> ") + count;
            if (step.mayGoOn()) {
                line += " <click:run_command:'/minigames setup next'><highlight>[" + (step.have() == 0 ? "Skip" : "Next step") + "]</highlight></click>";
            }
        } else {
            line = step.text() + ".";
        }
        say(p, "info", "<white>Step " + step.index() + " of " + step.of() + ":</white> " + line);
        String title = "<white>" + esc(a.name()) + "</white> <dark_gray>·</dark_gray> <yellow>step " + step.index() + " of " + step.of() + "</yellow> <dark_gray>·</dark_gray> "
                + (step.kind() == ArenaSetupPlan.Kind.POINT ? "<white>" + step.group() + " " + step.number() : step.kind() == ArenaSetupPlan.Kind.CORNER1
                ? "<white>first corner (left-click a block)" : "<white>opposite corner (left-click a block)");
        float progress = Math.max(0f, Math.min(1f, (step.index() - 1) / (float) step.of()));
        if (s.bar == null) {
            s.bar = BossBar.bossBar(Text.parse(title), progress, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
            p.showBossBar(s.bar);
        } else {
            s.bar.name(Text.parse(title));
            s.bar.progress(progress);
        }
    }

    /**
     * The stick was used (or /minigames setup here): sets what the current step asks for.
     *
     * @param clicked the block that was clicked, or null (then where the admin stands)
     * @param right   a right click (points) or the "here" command, which does for every step
     */
    private void act(Player p, Session s, Block clicked, boolean right) {
        Arena a = m.arenas().get(s.arena);
        if (a == null) {
            end(p);
            return;
        }
        ArenaSetupPlan.Step step = step(a, s);
        switch (step.kind()) {
            case CORNER1, CORNER2 -> {
                Location l = clicked != null ? clicked.getLocation() : p.getLocation();
                Pos corner = new Pos(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ(), 0f, 0f);
                if (step.kind() == ArenaSetupPlan.Kind.CORNER2 && !corner.world().equals(a.corner1().world())) {
                    say(p, "error", "The second corner has to be in the same world as the first (" + esc(a.corner1().world()) + ").");
                    return;
                }
                if (step.kind() == ArenaSetupPlan.Kind.CORNER1) {
                    a.corner1(corner);
                    s.done.push("corner1");
                } else {
                    a.corner2(corner);
                    s.done.push("corner2");
                }
                if (!save(p, a)) {
                    return;
                }
                say(p, "success", step.kind() == ArenaSetupPlan.Kind.CORNER1 ? "Corner 1 set at " + esc(corner.describe()) + "."
                        : "Box set: " + (a.maxX() - a.minX() + 1) + " x " + (a.maxY() - a.minY() + 1) + " x " + (a.maxZ() - a.minZ() + 1) + " blocks.");
                if (step.kind() == ArenaSetupPlan.Kind.CORNER2 && a.maxY() - a.minY() < 2) {
                    say(p, "info", "<yellow>That box is only " + (a.maxY() - a.minY() + 1) + " block(s) high. If players need room above the floor,"
                            + " use <white>/minigames setup back</white> and click a block higher up.");
                }
            }
            case POINT -> {
                if (!right) {
                    say(p, "info", "For this step, stand in the spot and <white>right-click</white> with the stick.");
                    return;
                }
                if (a.game().equals("buildbattle") && step.group().equals("plot")) {
                    // The plot is the WorldEdit selection: the same as /minigames setplot, with its own messages.
                    p.performCommand("minigames setplot " + a.name() + " " + step.number());
                    // A moment later, once the command has done its work: on to the next plot if this one is set.
                    int number = step.number();
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                        Arena now = m.arenas().get(s.arena);
                        if (p.isOnline() && sessions.get(p.getUniqueId()) == s && now != null && now.points("plot").containsKey(number)
                                && !s.done.contains("point:plot:" + number)) {
                            s.done.push("point:plot:" + number);
                            show(p, s);
                        }
                    }, 5L);
                    return;
                } else {
                    // On a clicked block: on top of that block, like placing something there. Otherwise where the
                    // admin stands. Either way the point faces the way the admin is looking.
                    Location l = p.getLocation();
                    float facing = Math.round(l.getYaw() / 45f) * 45f;
                    // (A moving wall's corner is the clicked block itself, not the space on top of it.)
                    boolean itself = clicked != null && (step.group().equals("wall") || step.group().startsWith("task-") || step.group().equals("button")
                            || step.group().startsWith("fix-") || step.group().equals("vent") || step.group().equals("door") || step.group().equals("room")
                            || step.group().equals("code-key") || step.group().equals("valve-wheel"));
                    Pos here = clicked != null
                            ? new Pos(clicked.getWorld().getName(), clicked.getX() + 0.5, clicked.getY() + (itself ? 0.0 : 1.0), clicked.getZ() + 0.5, facing, 0f)
                            : new Pos(l.getWorld().getName(), l.getBlockX() + 0.5, l.getBlockY(), l.getBlockZ() + 0.5, facing, 0f);
                    a.point(step.group(), step.number(), here);
                    if (!save(p, a)) {
                        return;
                    }
                    String warn = a.hasBounds() && !a.contains(here) ? " <yellow>It is outside the arena's box.</yellow>" : "";
                    if (step.group().equals("door") && step.number() % 2 == 0) {
                        java.util.Map<Integer, int[]> pair = new java.util.HashMap<>();
                        for (int n : List.of(step.number() - 1, step.number())) {
                            Pos at = a.points("door").get(n);
                            if (at != null) {
                                pair.put(n, new int[]{at.blockX(), at.blockY(), at.blockZ()});
                            }
                        }
                        String wrong = com.phuwmc.core.minigames.hunters.MovingWalls.problem(pair, com.phuwmc.core.minigames.hunters.MovingWalls.DOOR);
                        warn += wrong.isEmpty() ? " That makes doorway " + step.number() / 2 + "."
                                : " <yellow>That doorway won't work: " + esc(wrong.replace("wall", "door")) + ". <white>/minigames setup back</white> and try again.</yellow>";
                    }
                    say(p, "success", itself && !step.group().equals("wall") ? step.group() + " " + step.number() + " is that block." + warn
                            : itself ? "Wall corner " + step.number() + " is that block."
                            + (step.number() % 2 == 0 ? " That makes wall " + step.number() / 2 + "." : " Now right-click the opposite corner block.") + warn
                            : step.group() + " " + step.number() + " set" + (clicked != null ? " on that block" : "") + ", facing the way you look." + warn);
                }
                s.done.push("point:" + step.group() + ":" + step.number());
            }
            default -> {
            }
        }
        show(p, s);
    }

    /** /minigames setup ring <count> <radius> [out]: the whole of the current step in one go. */
    private void ring(Player p, Session s, String[] args) {
        Arena a = m.arenas().get(s.arena);
        ArenaSetupPlan.Step step = a == null ? null : step(a, s);
        if (step == null || step.kind() != ArenaSetupPlan.Kind.POINT || (a.game().equals("buildbattle") && step.group().equals("plot"))) {
            say(p, "error", "A ring is for a step that asks for points (spawns, pillars, cages), not this one.");
            return;
        }
        int count;
        double radius;
        try {
            count = Integer.parseInt(args[2]);
            radius = Double.parseDouble(args[3]);
        } catch (RuntimeException e) {
            say(p, "error", "Usage: <white>/minigames setup ring <count> <radius> [out]</white>, standing in the middle. For example: /minigames setup ring 8 6");
            return;
        }
        if (count > step.most()) {
            say(p, "error", "This game takes " + step.most() + " " + step.group() + " point(s) at most.");
            return;
        }
        boolean inward = args.length < 5 || !args[4].equalsIgnoreCase("out");
        String problem = m.tools().placeRing(p, a, step.group(), count, radius, inward);
        if (problem != null) {
            say(p, "error", esc(problem));
            return;
        }
        if (!save(p, a)) {
            return;
        }
        s.done.push("ring:" + step.group());
        say(p, "success", count + " " + step.group() + " points placed in a ring of radius " + ArenaTools.trim(radius) + ", facing "
                + (inward ? "you" : "away from you") + ". <gray>The short lines show which way each one looks. Wrong? <white>/minigames setup back</white>.");
        show(p, s);
    }

    private void next(Player p, Session s) {
        Arena a = m.arenas().get(s.arena);
        if (a == null) {
            end(p);
            return;
        }
        ArenaSetupPlan.Step step = step(a, s);
        if (step.kind() != ArenaSetupPlan.Kind.POINT) {
            say(p, "error", "The arena needs both corners first.");
            return;
        }
        if (!step.mayGoOn()) {
            say(p, "error", "This game needs " + step.need() + " " + step.group() + " point(s); " + step.have() + " set so far.");
            return;
        }
        s.group = ArenaSetupPlan.indexOf(m.registry().get(a.game()).requirements(), step.group()) + 1;
        show(p, s);
    }

    private void back(Player p, Session s) {
        Arena a = m.arenas().get(s.arena);
        if (a == null) {
            end(p);
            return;
        }
        String last = s.done.poll();
        if (last == null) {
            say(p, "error", "Nothing was set in this go. To change an older point, set it again: <white>/minigames setpoint " + esc(a.name()) + " <kind> <number></white>.");
            return;
        }
        if (last.startsWith("ring:")) {
            String group = last.substring(5);
            m.tools().undoRing(a, group);
            s.group = Math.max(0, ArenaSetupPlan.indexOf(m.registry().get(a.game()).requirements(), group));
        } else if (last.equals("corner1")) {
            a.corner1(null);
        } else if (last.equals("corner2")) {
            a.corner2(null);
        } else {
            String[] parts = last.split(":");
            int n = Integer.parseInt(parts[2]);
            a.removePoint(parts[1], n);
            if (a.game().equals("buildbattle") && parts[1].equals("plot")) {
                a.removePoint(com.phuwmc.core.minigames.buildbattle.BuildBattleGame.FLOOR_FROM, n);
                a.removePoint(com.phuwmc.core.minigames.buildbattle.BuildBattleGame.FLOOR_TO, n);
            }
            s.group = Math.max(0, ArenaSetupPlan.indexOf(m.registry().get(a.game()).requirements(), parts[1]));
        }
        if (save(p, a)) {
            say(p, "info", "Undone: " + (last.startsWith("point:") ? last.substring(6).replace(':', ' ')
                    : last.startsWith("ring:") ? "the ring of " + last.substring(5) + " points" : last.replace("corner", "corner ")) + ".");
            show(p, s);
        }
    }

    /** Every step is done: the blocks are saved and the arena opened, as /minigames enable does. */
    private void finish(Player p, Session s, Arena a) {
        List<String> problems = m.problemsOf(a);
        if (!problems.isEmpty()) {
            say(p, "error", "<white>" + esc(a.name()) + "</white> isn't ready yet:");
            for (String problem : problems) {
                say(p, "plain", "<red>✘ " + esc(problem));
            }
            say(p, "info", "Fix it with <white>/minigames setup back</white> or the single commands, then <white>/minigames setup " + esc(a.name()) + "</white>.");
            end(p);
            return;
        }
        end(p);
        say(p, "info", "<white>Last step:</white> saving the arena's blocks...");
        if (!a.enabled()) {
            p.performCommand("minigames enable " + a.name());
        } else {
            p.performCommand("minigames save " + a.name());
        }
        // A moment later, once the command has done its work and said its own lines.
        String name = a.name(), game = a.game();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Arena now = m.arenas().get(name);
            if (p.isOnline() && now != null && now.enabled()) {
                say(p, "success", "<white>" + esc(name) + "</white> is ready to play. Try it now: <click:run_command:'/game test " + game + " " + name
                        + "'><highlight>[Test it]</highlight></click>");
            }
        }, 5L);
    }

    // ---- Ending, and what shows while it runs -------------------------------------------------

    /** Ends this admin's guide: the bar and the stick go, what was set stays. */
    void end(Player p) {
        Session s = sessions.remove(p.getUniqueId());
        if (s != null && s.bar != null) {
            p.hideBossBar(s.bar);
        }
        takeStick(p);
    }

    void endAll() {
        for (UUID id : new ArrayList<>(sessions.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                end(p);
            }
        }
        sessions.clear();
    }

    /** Twice a second: the corners and points of the arena being set up glow for the admin setting it. */
    void tick() {
        for (Map.Entry<UUID, Session> e : sessions.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            Arena a = m.arenas().get(e.getValue().arena);
            if (p == null || a == null) {
                continue;
            }
            for (Pos corner : new Pos[]{a.corner1(), a.corner2()}) {
                mark(p, corner, Particle.HAPPY_VILLAGER, 0.5);
            }
            ArenaTools.drawPoints(p, a); // each point, and the way a player there looks
            if (m.tools() != null) {
                m.tools().drawBox(p, a);
            }
        }
    }

    private static void mark(Player p, Pos at, Particle particle, double offset) {
        if (at == null || !p.getWorld().getName().equals(at.world())) {
            return;
        }
        Location l = new Location(p.getWorld(), at.x() + offset, at.y() + 0.6, at.z() + offset);
        if (l.distanceSquared(p.getLocation()) < 64 * 64) {
            p.spawnParticle(particle, l, 4, 0.05, 0.5, 0.05, 0.0);
        }
    }

    // ---- The setup stick ----------------------------------------------------------------------

    private NamespacedKey key() {
        return new NamespacedKey(plugin, "arena_setup_stick");
    }

    private boolean isStick(ItemStack stack) {
        return stack != null && stack.getType() == Material.BLAZE_ROD && stack.hasItemMeta()
                && stack.getItemMeta().getPersistentDataContainer().has(key(), PersistentDataType.BYTE);
    }

    private void giveStick(Player p) {
        ItemStack stick = new ItemStack(Material.BLAZE_ROD);
        ItemMeta meta = stick.getItemMeta();
        meta.displayName(Text.parse("<gold><bold>Arena setup stick").decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Text.parse("<gray>Left-click a block: a corner of the arena").decoration(TextDecoration.ITALIC, false),
                Text.parse("<gray>Right-click a block: a point on it, facing your way").decoration(TextDecoration.ITALIC, false),
                Text.parse("<gray>Right-click the air: a point where you stand").decoration(TextDecoration.ITALIC, false)));
        meta.getPersistentDataContainer().set(key(), PersistentDataType.BYTE, (byte) 1);
        stick.setItemMeta(meta);
        var inv = p.getInventory();
        int held = inv.getHeldItemSlot();
        ItemStack in = inv.getItem(held);
        if (in == null || in.getType().isAir()) {
            inv.setItem(held, stick);
            return;
        }
        for (int i = 0; i < 9; i++) {
            ItemStack each = inv.getItem(i);
            if (each == null || each.getType().isAir()) {
                inv.setItem(i, stick);
                inv.setHeldItemSlot(i);
                return;
            }
        }
        if (!inv.addItem(stick).isEmpty()) {
            say(p, "info", "<yellow>Your inventory is full, so there is no setup stick. Use <white>/minigames setup here</white> for each step instead.");
        }
    }

    private void takeStick(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (isStick(inv.getItem(i))) {
                inv.setItem(i, null);
            }
        }
        if (isStick(p.getItemOnCursor())) {
            p.setItemOnCursor(null);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !isStick(event.getItem())) {
            return;
        }
        event.setCancelled(true);
        Player p = event.getPlayer();
        Session s = sessions.get(p.getUniqueId());
        if (s == null) {
            takeStick(p); // a stick left over from a guide that has ended
            return;
        }
        if (event.getAction() == Action.PHYSICAL) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - s.lastClick < 250) {
            return; // one click can arrive twice
        }
        s.lastClick = now;
        boolean right = event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK;
        if (!right && event.getAction() != Action.LEFT_CLICK_BLOCK) {
            return; // a swing at the air
        }
        Arena a = m.arenas().get(s.arena);
        boolean corners = a != null && (a.corner1() == null || a.corner2() == null);
        // Corners take the clicked block (either button). A point goes on top of a right-clicked block, or
        // where the admin stands when they click the air.
        act(p, s, corners || event.getAction() == Action.RIGHT_CLICK_BLOCK ? event.getClickedBlock() : null, right);
    }

    /** A right click on a picture is one on the block it hangs on. */
    @EventHandler(priority = EventPriority.LOW)
    public void onPicture(org.bukkit.event.player.PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof org.bukkit.entity.ItemFrame frame) || !isStick(event.getPlayer().getInventory().getItemInMainHand())) {
            return;
        }
        event.setCancelled(true);
        Session s = sessions.get(event.getPlayer().getUniqueId());
        long now = System.currentTimeMillis();
        if (s == null || event.getHand() != EquipmentSlot.HAND || now - s.lastClick < 250) {
            return;
        }
        s.lastClick = now;
        act(event.getPlayer(), s, ArenaDecor.targets(frame).getFirst(), true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (isStick(event.getPlayer().getInventory().getItemInMainHand())) {
            event.setCancelled(true); // in Creative a left click would break the corner block
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrop(PlayerDropItemEvent event) {
        if (isStick(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onMove(InventoryClickEvent event) {
        // It may be moved around the admin's own inventory, but not put in a chest.
        if ((isStick(event.getCurrentItem()) || isStick(event.getCursor()))
                && event.getView().getTopInventory().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING
                && event.getView().getTopInventory().getType() != org.bukkit.event.inventory.InventoryType.CREATIVE) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        end(event.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        takeStick(event.getPlayer());
    }

    // ---- Small things -------------------------------------------------------------------------

    private boolean save(Player p, Arena a) {
        try {
            m.arenas().save(a);
            return true;
        } catch (IOException e) {
            say(p, "error", "Could not save the arena: " + esc(String.valueOf(e.getMessage())));
            return false;
        }
    }

    private String gameName(String id) {
        GameInfo info = m.settings().games().get(id);
        return info == null ? id : PartyGames.plain(info.name());
    }

    private void say(Player to, String style, String text) {
        plugin.messages().sendText(to, style, text);
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("<", "\\<");
    }

    /** For tab completion and tests: whether this player has a guide open. */
    boolean active(UUID id) {
        return sessions.containsKey(id);
    }

    Set<UUID> admins() {
        return sessions.keySet();
    }
}
