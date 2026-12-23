package com.phuwmc.core.minigames.sabotage;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The work of one Sabotage match: where each kind is done, what each player has been given, how each kind
 * is done (two in the world, four in a menu), and how far the Personnel are. A Saboteur is given work too
 * and every console answers them the same, but none of it counts.
 */
final class Tasks {

    /** One marked block: a generator, a terminal or a console, with its number. */
    private record Station(TaskBoard.Kind kind, int number) {
    }

    /** One job of one player, and how far they are with it. */
    static final class Work {
        final TaskBoard.Job job;
        int step;
        boolean done;

        Work(TaskBoard.Job job) {
            this.job = job;
        }
    }

    private static final Material DRIVE = Material.ECHO_SHARD;
    private static final Material[] WIRES = {Material.RED_WOOL, Material.BLUE_WOOL, Material.YELLOW_WOOL, Material.LIME_WOOL};
    private static final Material[] PANELS = {Material.RED_STAINED_GLASS_PANE, Material.BLUE_STAINED_GLASS_PANE,
            Material.YELLOW_STAINED_GLASS_PANE, Material.LIME_STAINED_GLASS_PANE};

    private final SabotageMatch match;
    private final MinigamesModule minigames;

    // ---- Work done in the world, where others can watch: a keypad of real buttons, three valve wheels ----
    static final int KEYS = 9, WHEELS = 3;
    /** A key block -> {which keypad, its digit}; a wheel block -> {which valve console, which wheel (0 to 2)}. */
    private final Map<Block, int[]> keys = new HashMap<>(), wheels = new HashMap<>();
    private java.util.Set<Integer> keypads = java.util.Set.of(), wheelSets = java.util.Set.of();
    /** What a player has in hand at a keypad or the valves. */
    private static final class Hands {
        Work work;
        TaskBoard.Kind kind;
        int number, station, typed;
        int[] digits, at, want;
    }
    private final Map<UUID, Hands> hands = new HashMap<>();
    private final Random random = new Random();
    private final Map<Block, Station> stations = new HashMap<>();
    private final Map<TaskBoard.Kind, Map<Integer, Block>> blocks = new EnumMap<>(TaskBoard.Kind.class);
    private final Map<UUID, List<Work>> work = new HashMap<>();
    /** The Personnel: only their work counts. */
    private final Set<UUID> counted = new HashSet<>();
    /** Each player's open task menu has a number; a step scheduled for an older one does nothing. */
    private final Map<UUID, Integer> turn = new HashMap<>();
    private final BossBar bar = BossBar.bossBar(Text.parse("<white>Facility"), 0f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);

    Tasks(SabotageMatch match, MinigamesModule minigames) {
        this.match = match;
        this.minigames = minigames;
    }

    /** Reads the arena's task points: each is the block that was marked. */
    void load(Arena arena, World world) {
        if (world == null) {
            return;
        }
        for (TaskBoard.Kind kind : TaskBoard.Kind.values()) {
            for (Map.Entry<Integer, Pos> e : arena.points(kind.group).entrySet()) {
                Pos at = e.getValue();
                Block b = world.getBlockAt((int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z()));
                stations.put(b, new Station(kind, e.getKey()));
                blocks.computeIfAbsent(kind, k -> new HashMap<>()).put(e.getKey(), b);
            }
        }
        // A keypad is nine marked buttons (1 to 9 belong to keypad 1, 10 to 18 to keypad 2...); the valves are
        // three wheels a console. A console with its whole set is worked in the world; without, in its menu.
        keypads = TaskBoard.wholeSets(arena.points("code-key").keySet(), KEYS);
        wheelSets = TaskBoard.wholeSets(arena.points("valve-wheel").keySet(), WHEELS);
        arena.points("code-key").forEach((n, at) -> {
            if (keypads.contains((n - 1) / KEYS + 1)) {
                keys.put(world.getBlockAt((int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z())), new int[]{(n - 1) / KEYS + 1, (n - 1) % KEYS + 1});
            }
        });
        arena.points("valve-wheel").forEach((n, at) -> {
            if (wheelSets.contains((n - 1) / WHEELS + 1)) {
                wheels.put(world.getBlockAt((int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z())), new int[]{(n - 1) / WHEELS + 1, (n - 1) % WHEELS});
            }
        });
    }

    /** The rooms that have somewhere to work in them, for giving players their posts. */
    List<String> roomsWithWork(java.util.function.Function<org.bukkit.Location, String> roomAt) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        blocks.values().forEach(map -> map.values().forEach(b -> {
            String room = roomAt.apply(b.getLocation().add(0.5, 0.5, 0.5));
            if (!room.isEmpty()) {
                out.add(room);
            }
        }));
        return new ArrayList<>(out);
    }

    /** Where a job starts (its first place), or null. */
    org.bukkit.Location place(TaskBoard.Job job) {
        Map<Integer, Block> of = blocks.get(job.kind());
        Block b = of == null || job.places().isEmpty() ? null : of.get(job.places().get(0));
        return b == null ? null : b.getLocation().add(0.5, 0.5, 0.5);
    }

    /** Whether this map has any work at all (without it the match is decided by numbers and time alone). */
    boolean any() {
        return !work.isEmpty() && work.values().stream().anyMatch(l -> !l.isEmpty());
    }

    /** Gives every player their work. */
    void deal(Collection<UUID> players, Set<UUID> saboteurs, int perPlayer, Map<UUID, String> posts, java.util.function.Function<org.bukkit.Location, String> roomAt) {
        Map<TaskBoard.Kind, List<Integer>> places = new EnumMap<>(TaskBoard.Kind.class);
        blocks.forEach((kind, map) -> places.put(kind, new ArrayList<>(map.keySet())));
        for (UUID id : players) {
            // The places of each kind that are in this player's post.
            Map<TaskBoard.Kind, List<Integer>> near = new EnumMap<>(TaskBoard.Kind.class);
            String post = posts.getOrDefault(id, "");
            if (!post.isEmpty()) {
                blocks.forEach((kind, map) -> map.forEach((n, b) -> {
                    if (post.equals(roomAt.apply(b.getLocation().add(0.5, 0.5, 0.5)))) {
                        near.computeIfAbsent(kind, k -> new ArrayList<>()).add(n);
                    }
                }));
            }
            List<Work> list = new ArrayList<>();
            for (TaskBoard.Job job : TaskBoard.deal(places, perPlayer, random, near)) {
                list.add(new Work(job));
            }
            work.put(id, list);
            if (!saboteurs.contains(id)) {
                counted.add(id);
            }
        }
    }

    List<Work> of(UUID id) {
        return work.getOrDefault(id, List.of());
    }

    int done() {
        int n = 0;
        for (UUID id : counted) {
            for (Work w : of(id)) {
                if (w.done) {
                    n++;
                }
            }
        }
        return n;
    }

    int total() {
        int n = 0;
        for (UUID id : counted) {
            n += of(id).size();
        }
        return n;
    }

    /** A player has left the match: their work is no longer waited for. */
    void forget(UUID id) {
        work.remove(id);
        counted.remove(id);
        turn.remove(id);
        refresh();
    }

    /** A meeting began: whatever menu a player had open is shut and has to be started again. */
    void interrupt(Player p) {
        turn.merge(p.getUniqueId(), 1, Integer::sum);
    }

    /** A player was eliminated: what they carried is gone, so a drive has to be fetched again. */
    void dropped(UUID id) {
        for (Work w : of(id)) {
            if (!w.done && w.job.kind() == TaskBoard.Kind.DATA) {
                w.step = 0;
            }
        }
        turn.merge(id, 1, Integer::sum);
    }

    void show(Player p) {
        if (any()) {
            p.showBossBar(bar);
        }
    }

    void refresh() {
        int done = done(), total = total();
        bar.progress(TaskBoard.progress(done, total));
        bar.name(Text.parse("<white>Facility <gray>" + Math.round(TaskBoard.progress(done, total) * 100) + "%"));
    }

    /** The match is over: bars and open menus go. */
    void close(Collection<Player> everyone) {
        for (Player p : everyone) {
            p.hideBossBar(bar);
            if (turn.containsKey(p.getUniqueId())) {
                p.closeInventory();
            }
        }
        turn.clear();
        hands.clear();
    }

    /** Once a second: each player is shown where their next places are, and what is left. */
    void tick(Collection<Player> players) {
        for (Player p : players) {
            List<String> left = new ArrayList<>();
            for (Work w : of(p.getUniqueId())) {
                if (w.done) {
                    continue;
                }
                left.add(w.job.kind().title);
                Block next = next(w);
                if (next != null && next.getWorld() == p.getWorld() && next.getLocation().distanceSquared(p.getLocation()) <= 32 * 32) {
                    p.spawnParticle(Particle.END_ROD, next.getLocation().add(0.5, 1.3, 0.5), 4, 0.15, 0.25, 0.15, 0.0);
                }
            }
            Hands h = hands.get(p.getUniqueId());
            if (h != null && !h.work.done && current(p, h.number)) {
                p.sendActionBar(Text.parse(status(h))); // their hands are on a keypad or the valves: that, not the list
            } else if (!of(p.getUniqueId()).isEmpty()) {
                p.sendActionBar(Text.parse(left.isEmpty() ? "<gray>Your work is done" : "<gray>To do: <white>" + String.join("<gray>, <white>", left)));
            }
        }
    }

    /** The block a job wants next. */
    private Block next(Work w) {
        Map<Integer, Block> of = blocks.get(w.job.kind());
        if (of == null) {
            return null;
        }
        List<Integer> places = w.job.places();
        return of.get(places.get(Math.min(w.step, places.size() - 1)));
    }

    /** A click on a block. True = it was one of the marked places (the click does nothing else). */
    boolean clicked(Player p, Block block) {
        int[] key = keys.get(block);
        if (key != null) {
            pressKey(p, key, block);
            return true;
        }
        int[] wheel = wheels.get(block);
        if (wheel != null) {
            turnWheel(p, wheel, block);
            return true;
        }
        Station st = stations.get(block);
        if (st == null) {
            return false;
        }
        if (match.state() != MatchState.RUNNING || match.inMeeting()) {
            return true;
        }
        Work mine = null;
        boolean wrongOrder = false;
        for (Work w : of(p.getUniqueId())) {
            if (w.done || w.job.kind() != st.kind()) {
                continue;
            }
            int wanted = w.job.places().get(Math.min(w.step, w.job.places().size() - 1));
            if (wanted == st.number()) {
                mine = w;
                break;
            }
            if (w.job.places().contains(st.number())) {
                wrongOrder = true;
                if (st.kind() == TaskBoard.Kind.POWER) {
                    w.step = 0; // a generator out of turn: the route starts again
                }
            }
        }
        if (mine == null) {
            p.sendActionBar(Text.parse(wrongOrder ? "<#FF5555>Not this one yet. Start the route again." : "<gray>Nothing for you to do here."));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.6f);
            return true;
        }
        Work w = mine;
        switch (st.kind()) {
            case POWER -> {
                w.step++;
                block.getWorld().playSound(block.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.8f, 0.8f + 0.25f * w.step);
                block.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, block.getLocation().add(0.5, 1.0, 0.5), 20, 0.3, 0.3, 0.3, 0.02);
                if (w.step >= w.job.places().size()) {
                    finish(p, w);
                } else {
                    p.sendActionBar(Text.parse("<gray>Generator <white>" + w.step + "</white> of <white>" + w.job.places().size() + "</white> running"));
                }
            }
            case DATA -> {
                if (w.step == 0) {
                    w.step = 1;
                    if (match.isAlive(p.getUniqueId())) {       // a ghost has no hands: it carries the drive unseen
                        p.getInventory().setItem(1, Items.item(DRIVE, "<white>Data drive", List.of("<gray>Carry it to terminal " + w.job.places().get(1)), TagResolver.empty()));
                        p.getInventory().setHeldItemSlot(1);
                    }
                    p.playSound(p.getLocation(), Sound.BLOCK_DISPENSER_DISPENSE, 0.8f, 1.2f);
                    p.sendActionBar(Text.parse("<gray>You have the drive. Take it to <white>terminal " + w.job.places().get(1)));
                } else {
                    p.getInventory().remove(DRIVE);
                    finish(p, w);
                }
            }
            case WIRING -> wiring(p, w);
            case CODE -> {
                if (keypads.contains(st.number())) {
                    codeInWorld(p, w, st.number());
                } else {
                    code(p, w);
                }
            }
            case VALVE -> {
                if (wheelSets.contains(st.number())) {
                    valvesInWorld(p, w, st.number());
                } else {
                    valves(p, w);
                }
            }
            case REACTOR -> reactor(p, w);
        }
        return true;
    }

    private void finish(Player p, Work w) {
        if (w.done) {
            return;
        }
        w.done = true;
        match.sound(p, "task-done", 0.9f, 1.3f);
        refresh();
        if (counted.contains(p.getUniqueId())) {
            match.didTask(p.getUniqueId());
            minigames.plugin().messages().send(p, "minigames.sabotage.task-done", Placeholder.unparsed("task", w.job.kind().title),
                    Placeholder.unparsed("done", String.valueOf(done())), Placeholder.unparsed("total", String.valueOf(total())));
        } else {
            p.sendActionBar(Text.parse("<gray>It looked real. It counted for nothing."));
        }
        match.workChanged();
    }

    // ---- The four menu tasks ----------------------------------------------------------------

    private int opening(Player p) {
        return turn.merge(p.getUniqueId(), 1, Integer::sum);
    }

    private boolean current(Player p, int number) {
        return p.isOnline() && turn.getOrDefault(p.getUniqueId(), -1) == number && match.state() == MatchState.RUNNING && !match.inMeeting();
    }

    private static ItemStack named(Material m, String name, String... lore) {
        return Items.item(m, name, List.of(lore), TagResolver.empty());
    }

    private void done(Player p, Work w, int number) {
        if (current(p, number)) {
            turn.merge(p.getUniqueId(), 1, Integer::sum);
            p.closeInventory();
            finish(p, w);
        }
    }

    /** Electrical Repair: four coloured wires on the left, the same four shuffled on the right. Join each pair. */
    private void wiring(Player p, Work w) {
        int number = opening(p);
        Menu menu = new Menu(p, 4, Text.parse("<dark_gray>Electrical Repair")).quick();
        int[] left = {1, 10, 19, 28}, right = {7, 16, 25, 34};
        List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3));
        Collections.shuffle(order, random);
        int[] picked = {-1};
        boolean[] joined = new boolean[4];
        ItemStack ok = named(Material.LIME_STAINED_GLASS_PANE, "<white>Joined");
        for (int i = 0; i < 4; i++) {
            int colour = i;
            menu.set(left[i], named(WIRES[i], "<white>Wire", "<gray>Click, then click its other end"), (who, click) -> {
                if (current(who, number) && !joined[colour]) {
                    picked[0] = colour;
                    who.playSound(who.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                }
            });
            int slot = right[i], rightColour = order.get(i);
            menu.set(slot, named(WIRES[rightColour], "<white>Wire end"), (who, click) -> {
                if (!current(who, number) || joined[rightColour]) {
                    return;
                }
                if (picked[0] != rightColour) {
                    picked[0] = -1;
                    who.playSound(who.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.6f);
                    return;
                }
                joined[rightColour] = true;
                picked[0] = -1;
                menu.set(slot, ok, null);
                menu.set(left[rightColour], ok, null);
                who.playSound(who.getLocation(), Sound.BLOCK_LEVER_CLICK, 0.8f, 1.4f);
                if (joined[0] && joined[1] && joined[2] && joined[3]) {
                    done(who, w, number);
                }
            });
        }
        menu.open(p);
    }

    // ---- In the world ---------------------------------------------------------------------------

    private Hands live(Player p, TaskBoard.Kind kind, int station) {
        Hands h = hands.get(p.getUniqueId());
        return h != null && h.kind == kind && h.station == station && !h.work.done && current(p, h.number) ? h : null;
    }

    /** The console shows the code; the player then presses it on the real buttons, where anyone can watch. */
    private void codeInWorld(Player p, Work w, int station) {
        Hands h = new Hands();
        h.work = w;
        h.kind = TaskBoard.Kind.CODE;
        h.number = opening(p);
        h.station = station;
        h.digits = new int[]{1 + random.nextInt(9), 1 + random.nextInt(9), 1 + random.nextInt(9), 1 + random.nextInt(9)};
        hands.put(p.getUniqueId(), h);
        match.title(p, "<white>" + h.digits[0] + " " + h.digits[1] + " " + h.digits[2] + " " + h.digits[3], "<gray>Remember it, then press it on the keypad", 50);
        p.sendActionBar(Text.parse(status(h)));
    }

    /** A press of one of a keypad's buttons. Anyone's press clicks; only the right one in the right order counts. */
    private void pressKey(Player p, int[] key, Block block) {
        if (match.state() != MatchState.RUNNING || match.inMeeting()) {
            return;
        }
        block.getWorld().playSound(block.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_STONE_BUTTON_CLICK_ON, 0.6f, 1.3f);
        Hands h = live(p, TaskBoard.Kind.CODE, key[0]);
        if (h == null) {
            p.sendActionBar(Text.parse("<gray>Read the code at the console first."));
            return;
        }
        if (h.digits[h.typed] != key[1]) {
            h.typed = 0;
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.6f);
            p.sendActionBar(Text.parse("<#FF5555>Wrong. Press the whole code again."));
            return;
        }
        h.typed++;
        if (h.typed >= h.digits.length) {
            hands.remove(p.getUniqueId());
            done(p, h.work, h.number);
        } else {
            p.sendActionBar(Text.parse(status(h)));
        }
    }

    /** The console sets three gauges wrong; the player turns the three wheels until each reads what it should. */
    private void valvesInWorld(Player p, Work w, int station) {
        Hands h = new Hands();
        h.work = w;
        h.kind = TaskBoard.Kind.VALVE;
        h.number = opening(p);
        h.station = station;
        h.at = new int[WHEELS];
        h.want = new int[WHEELS];
        for (int i = 0; i < WHEELS; i++) {
            h.at[i] = 1 + random.nextInt(4);
            do {
                h.want[i] = 1 + random.nextInt(4);
            } while (h.want[i] == h.at[i]);
        }
        hands.put(p.getUniqueId(), h);
        match.title(p, "<white>Turn the valves", "<gray>Each wheel a notch a click, until its gauge reads right", 50);
        p.sendActionBar(Text.parse(status(h)));
    }

    private void turnWheel(Player p, int[] wheel, Block block) {
        if (match.state() != MatchState.RUNNING || match.inMeeting()) {
            return;
        }
        block.getWorld().playSound(block.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.7f, 0.9f);
        block.getWorld().spawnParticle(Particle.CLOUD, block.getLocation().add(0.5, 0.6, 0.5), 3, 0.15, 0.15, 0.15, 0.01);
        Hands h = live(p, TaskBoard.Kind.VALVE, wheel[0]);
        if (h == null) {
            p.sendActionBar(Text.parse("<gray>Read the gauges at the console first."));
            return;
        }
        h.at[wheel[1]] = h.at[wheel[1]] % 4 + 1;
        if (java.util.Arrays.equals(h.at, h.want)) {
            hands.remove(p.getUniqueId());
            done(p, h.work, h.number);
        } else {
            p.sendActionBar(Text.parse(status(h)));
        }
    }

    /** What the player sees above their hotbar while their hands are on it (one plain line). */
    private static String status(Hands h) {
        if (h.kind == TaskBoard.Kind.CODE) {
            return "<white>Keypad " + "●".repeat(h.typed) + "○".repeat(h.digits.length - h.typed);
        }
        StringBuilder out = new StringBuilder("<white>");
        for (int i = 0; i < WHEELS; i++) {
            out.append(i == 0 ? "" : "   ").append("Valve ").append(i + 1).append(' ').append("■".repeat(h.at[i])).append("□".repeat(4 - h.at[i]))
                    .append(" → ").append("■".repeat(h.want[i])).append("□".repeat(4 - h.want[i]));
        }
        return out.toString();
    }

    /** Security Verification: a four-digit code is shown for a moment, then typed on a keypad from memory. */
    private void code(Player p, Work w) {
        int number = opening(p);
        int[] digits = {1 + random.nextInt(9), 1 + random.nextInt(9), 1 + random.nextInt(9), 1 + random.nextInt(9)};
        match.title(p, "<white>" + digits[0] + " " + digits[1] + " " + digits[2] + " " + digits[3], "<gray>Remember it", 40);
        Bukkit.getScheduler().runTaskLater(minigames.plugin(), () -> {
            if (!current(p, number)) {
                return;
            }
            Menu menu = new Menu(p, 5, Text.parse("<dark_gray>Security Verification")).quick();
            int[] typed = {0};
            int[] keys = {12, 13, 14, 21, 22, 23, 30, 31, 32};
            for (int d = 1; d <= 9; d++) {
                int digit = d;
                ItemStack key = named(Material.PAPER, "<white>" + d);
                key.setAmount(d);
                menu.set(keys[d - 1], key, (who, click) -> {
                    if (!current(who, number)) {
                        return;
                    }
                    if (digits[typed[0]] != digit) {
                        typed[0] = 0;
                        who.playSound(who.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.6f);
                        who.sendActionBar(Text.parse("<#FF5555>Wrong. Type the whole code again."));
                        return;
                    }
                    typed[0]++;
                    who.playSound(who.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1f + 0.15f * typed[0]);
                    if (typed[0] >= digits.length) {
                        done(who, w, number);
                    }
                });
            }
            menu.open(p);
        }, 50L);
    }

    /** Oxygen Regulation: three valves, each turned a notch a click until its gauge reads what it should. */
    private void valves(Player p, Work w) {
        int number = opening(p);
        Menu menu = new Menu(p, 3, Text.parse("<dark_gray>Oxygen Regulation")).quick();
        int[] slots = {11, 13, 15}, at = new int[3], want = new int[3];
        for (int i = 0; i < 3; i++) {
            at[i] = 1 + random.nextInt(4);
            do {
                want[i] = 1 + random.nextInt(4);
            } while (want[i] == at[i]);
        }
        for (int i = 0; i < 3; i++) {
            int v = i;
            menu.set(slots[i], gauge(v, at[v], want[v]), (who, click) -> {
                if (!current(who, number)) {
                    return;
                }
                at[v] = at[v] % 4 + 1;
                menu.item(slots[v], gauge(v, at[v], want[v]));
                who.playSound(who.getLocation(), Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.7f, 0.7f + 0.15f * at[v]);
                if (at[0] == want[0] && at[1] == want[1] && at[2] == want[2]) {
                    done(who, w, number);
                }
            });
        }
        menu.open(p);
    }

    private static ItemStack gauge(int valve, int at, int want) {
        ItemStack item = named(at == want ? Material.LIME_STAINED_GLASS_PANE : Material.IRON_TRAPDOOR, "<white>Valve " + (valve + 1),
                "<gray>Now  <white>" + "■".repeat(at) + "<dark_gray>" + "■".repeat(4 - at),
                "<gray>Need <white>" + "■".repeat(want) + "<dark_gray>" + "■".repeat(4 - want), "<gray>Click to turn it a notch");
        item.setAmount(at);
        return item;
    }

    /** Reactor Calibration: four panels flash in an order that grows by one each round; repeat it, three rounds. */
    private void reactor(Player p, Work w) {
        int number = opening(p);
        Menu menu = new Menu(p, 3, Text.parse("<dark_gray>Reactor Calibration")).quick();
        int[] slots = {10, 12, 14, 16};
        List<Integer> sequence = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            sequence.add(random.nextInt(4));
        }
        int[] round = {3}, typed = {0};
        boolean[] watching = {true};
        Runnable[] play = new Runnable[1];
        play[0] = () -> {
            watching[0] = true;
            typed[0] = 0;
            for (int i = 0; i < round[0]; i++) {
                int panel = sequence.get(i);
                Bukkit.getScheduler().runTaskLater(minigames.plugin(), () -> {
                    if (current(p, number)) {
                        menu.item(slots[panel], named(Material.GLOWSTONE, "<white>Watch"));
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.7f, 0.8f + 0.2f * panel);
                    }
                }, 12L + i * 14L);
                Bukkit.getScheduler().runTaskLater(minigames.plugin(), () -> {
                    if (current(p, number)) {
                        menu.item(slots[panel], named(PANELS[panel], "<white>Panel"));
                    }
                }, 21L + i * 14L);
            }
            Bukkit.getScheduler().runTaskLater(minigames.plugin(), () -> watching[0] = false, 14L + round[0] * 14L);
        };
        for (int i = 0; i < 4; i++) {
            int panel = i;
            menu.set(slots[i], named(PANELS[i], "<white>Panel", "<gray>Watch the order, then repeat it"), (who, click) -> {
                if (!current(who, number) || watching[0]) {
                    return;
                }
                if (sequence.get(typed[0]) != panel) {
                    who.playSound(who.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.6f);
                    play[0].run(); // the same round again
                    return;
                }
                who.playSound(who.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.7f, 0.8f + 0.2f * panel);
                typed[0]++;
                if (typed[0] >= round[0]) {
                    if (round[0] >= sequence.size()) {
                        done(who, w, number);
                    } else {
                        round[0]++;
                        play[0].run();
                    }
                }
            });
        }
        menu.open(p);
        play[0].run();
    }
}
