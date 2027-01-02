package com.phuwmc.core.minigames.sabotage;

import com.phuwmc.core.core.Moments;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** One match of Sabotage: who the Saboteurs are, and which side has won. */
public final class SabotageMatch extends SimpleMatch {

    private final SabotageGame.Settings settings;
    private final Random random = new Random();
    private final Set<UUID> saboteurs = new HashSet<>();
    /** Everyone who started, so the result can count both sides even after people are out. */
    private final Set<UUID> started = new HashSet<>();
    private Roles.Side won;
    private final Tasks tasks;
    private final Meetings meetings;
    private final Systems systems;
    private final Lights lights;
    private Rooms rooms = new Rooms(java.util.Map.of(), List.of());
    /** Each player's post: the room most of their work is in. */
    private final java.util.Map<UUID, String> posts = new java.util.HashMap<>();

    /** The room a place is in ("" = a corridor, or the map has no rooms marked). */
    String roomAt(Location at) {
        return at == null ? "" : rooms.at(at.getX(), at.getY(), at.getZ());
    }
    private org.bukkit.block.Block button;
    /** When each Saboteur's Shiv is ready again (ms). */
    private final java.util.Map<UUID, Long> shivReady = new java.util.HashMap<>();
    private static final org.bukkit.Material SHIV = org.bukkit.Material.IRON_SWORD;

    SabotageMatch(MinigamesModule minigames, SabotageGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
        this.tasks = new Tasks(this, minigames);
        this.meetings = new Meetings(this, minigames, settings.meeting());
        this.systems = new Systems(this, minigames, settings.facility());
        this.lights = new Lights(this, minigames, settings.lights());
    }

    /** An event's sound from sabotage.yml (a Minecraft sound name, or one from a resource pack; "" = none), for one player. */
    void sound(Player p, String event, float volume, float pitch) {
        String s = settings.sounds().getOrDefault(event, "");
        if (!s.isEmpty()) {
            p.playSound(p.getLocation(), s.contains(":") ? s : "minecraft:" + s, org.bukkit.SoundCategory.PLAYERS, volume, pitch);
        }
    }

    /** The same, at a place, for whoever is near. */
    void soundAt(Location at, String event, float volume, float pitch) {
        String s = settings.sounds().getOrDefault(event, "");
        if (!s.isEmpty() && at.getWorld() != null) {
            at.getWorld().playSound(at, s.contains(":") ? s : "minecraft:" + s, org.bukkit.SoundCategory.PLAYERS, volume, pitch);
        }
    }

    // ---- What each player did, for their coins --------------------------------------------------
    private final java.util.Map<UUID, Integer> tasksDone = new java.util.HashMap<>(), rightVotes = new java.util.HashMap<>(), shivs = new java.util.HashMap<>();

    /** One of the Personnel finished a job (a Saboteur's doesn't count). */
    void didTask(UUID id) {
        if (!saboteur(id)) {
            tasksDone.merge(id, 1, Integer::sum);
        }
    }

    /** One of the Personnel voted for someone who was a Saboteur. */
    void votedRight(UUID id) {
        rightVotes.merge(id, 1, Integer::sum);
    }

    @Override
    public long bonusCoins(UUID id) {
        return (long) tasksDone.getOrDefault(id, 0) * settings.coinsPerTask() + (long) rightVotes.getOrDefault(id, 0) * settings.coinsPerRightVote()
                + (long) shivs.getOrDefault(id, 0) * settings.coinsPerElimination();
    }

    /** Work and the Shiv stop during a meeting. */
    boolean inMeeting() {
        return meetings.on();
    }

    /** A power failure is running. */
    boolean powerOut() {
        return systems.powerOut();
    }

    int secondsPlayed() {
        return played();
    }

    /** Where the nth living player stands in a meeting: the meeting points, or the spawn when the map has none. */
    Location seat(int n) {
        Location l = point("meeting", n);
        return l != null ? l : point("spawn", n);
    }

    void freeze(Player p, int seconds) {
        hold(p, seconds);
    }

    void thaw(Player p) {
        release(p);
    }

    void meetingBegan() {
        for (Player p : online()) {
            tasks.interrupt(p);
        }
        for (Player p : alivePlayers()) {
            if (saboteur(p.getUniqueId())) { // nothing to give them away while everyone looks at each other
                p.getInventory().setItem(0, null);
                p.getInventory().setItem(Systems.PANEL_SLOT, null);
            }
            p.getInventory().setHeldItemSlot(EMPTY);
        }
        systems.meetingBegan(); // whatever was sabotaged is put right for the meeting
    }

    /** After a meeting every Shiv takes its full time to be ready again. */
    void meetingEnded() {
        systems.meetingEnded();
        long now = System.currentTimeMillis();
        for (Player p : alivePlayers()) {
            if (saboteur(p.getUniqueId())) {
                tools(p);
                shivReady.put(p.getUniqueId(), now + settings.shivCooldown() * 1000L);
                p.setCooldown(SHIV, settings.shivCooldown() * 20);
            }
        }
    }

    /** The meeting voted this player out. */
    void eject(Player p) {
        tasks.dropped(p.getUniqueId());
        eliminate(p, null, "ejected");
    }

    /** Some work was finished (or is no longer waited for): the Personnel may have won. */
    void workChanged() {
        if (state() == MatchState.RUNNING) {
            check(false);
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
        return "Do your work. Trust nobody.";
    }

    /** A body tells that someone is out, not the tab list. */
    @Override
    protected boolean showsWhoIsOut() {
        return false;
    }

    @Override
    public boolean hidesNames() {
        return true;
    }

    /** The two sides play until one has won: the last player is not the winner by being last. */
    @Override
    protected boolean lastOneWins() {
        return false;
    }

    /** What is said in a match stays in it, whatever the server's chat setting. */
    @Override
    public boolean ownChat() {
        return true;
    }

    /** The living don't hear those who are out. Those who are out hear everyone. */
    @Override
    public boolean hears(UUID listener, UUID speaker) {
        return isAlive(speaker) || !isAlive(listener);
    }

    boolean saboteur(UUID id) {
        return saboteurs.contains(id);
    }

    /** The roles are dealt while everyone is held for the countdown, and each player is told theirs alone. */
    @Override
    protected void setup() {
        List<UUID> ids = new ArrayList<>(alive());
        started.addAll(ids);
        saboteurs.addAll(Roles.pick(ids, Roles.saboteurs(ids.size(), settings.oneUpTo(), settings.twoUpTo()), random));
        for (Player p : alivePlayers()) {
            if (saboteur(p.getUniqueId())) {
                String others = saboteurs.stream().filter(id -> !id.equals(p.getUniqueId())).map(id -> names().get(id)).collect(Collectors.joining(", "));
                minigames.plugin().messages().send(p, others.isEmpty() ? "minigames.sabotage.you-saboteur-alone" : "minigames.sabotage.you-saboteur",
                        Placeholder.unparsed("others", others));
                Moments.play(p, others.isEmpty() ? "sabotage.saboteur-alone" : "sabotage.saboteur", Moments.tag("others", others));
            } else {
                minigames.plugin().messages().send(p, "minigames.sabotage.you-personnel", Placeholder.unparsed("saboteurs", String.valueOf(saboteurs.size())));
                Moments.play(p, "sabotage.personnel", Moments.tag("saboteurs", saboteurs.size() + (saboteurs.size() == 1 ? " Saboteur is" : " Saboteurs are")));
            }
        }
        // The work: everyone is given some. A Saboteur's looks the same and counts for nothing.
        Location b = point("button", 1);
        button = b == null ? null : b.getBlock();
        tasks.load(arena, world());
        systems.load(arena, world());
        lights.load(arena, world());
        java.util.Map<Integer, int[]> corners = new java.util.HashMap<>();
        arena.points("room").forEach((n, at) -> corners.put(n, new int[]{(int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z())}));
        rooms = new Rooms(corners, settings.roomNames());
        // Posts: each player is given one of the rooms that has work in it, spread evenly, and their work starts there.
        List<String> withWork = settings.posts() && !settings.sharedTasks() ? tasks.roomsWithWork(this::roomAt) : List.of();
        if (!withWork.isEmpty()) {
            java.util.Collections.shuffle(withWork, random);
            List<UUID> order = new ArrayList<>(ids);
            java.util.Collections.shuffle(order, random);
            for (int i = 0; i < order.size(); i++) {
                posts.put(order.get(i), withWork.get(i % withWork.size()));
            }
        }
        if (settings.sharedTasks()) {
            tasks.dealTeam(ids, saboteurs, settings.tasksEach());
        } else {
            tasks.deal(ids, saboteurs, settings.tasksEach(), posts, this::roomAt);
        }
        tasks.refresh();
        for (Player p : alivePlayers()) {
            List<Tasks.Work> mine = tasks.of(p.getUniqueId());
            if (posts.containsKey(p.getUniqueId()) && !mine.isEmpty()) {
                minigames.plugin().messages().send(p, "minigames.sabotage.post", Placeholder.unparsed("room", posts.get(p.getUniqueId())));
            }
            if (!mine.isEmpty() && settings.sharedTasks()) {
                // A short list in full; a long one by kind (the lights show the places).
                String list = mine.size() > 6 ? String.join(", ", TaskBoard.titles(mine.stream().map(w -> w.job.kind()).toList()))
                        : mine.stream().map(w -> TaskBoard.describe(w.job)).collect(Collectors.joining("; "));
                minigames.plugin().messages().send(p, "minigames.sabotage.team-work", Placeholder.unparsed("work", list));
            } else if (!mine.isEmpty()) {
                minigames.plugin().messages().send(p, "minigames.sabotage.work", Placeholder.unparsed("work",
                        mine.stream().map(w -> {
                            String room = roomAt(tasks.place(w.job));
                            return TaskBoard.describe(w.job) + (room.isEmpty() ? "" : " in " + room);
                        }).collect(Collectors.joining("; "))));
            }
        }
    }

    /** A Saboteur starts with the Shiv, which is not ready straight away. */
    @Override
    protected void begun() {
        long now = System.currentTimeMillis();
        meetings.start();
        boolean practice = practice();
        for (Player p : alivePlayers()) {
            tasks.show(p);
            if (practice) {
                minigames.plugin().messages().send(p, "minigames.sabotage.practice");
            }
            if (saboteur(p.getUniqueId())) {
                minigames.plugin().messages().send(p, "minigames.sabotage.tools",
                        Placeholder.unparsed("seconds", String.valueOf(settings.shivFirst())));
                shivReady.put(p.getUniqueId(), now + settings.shivFirst() * 1000L);
            }
        }
    }

    /** A click on a marked block does that place's work, for the living and for those who are out alike. */
    @Override
    public boolean clicked(Player p, org.bukkit.block.Block block, boolean left) {
        if (block.equals(button)) {
            if (systems.critical() && isAlive(p.getUniqueId())) {
                p.sendActionBar(com.phuwmc.core.core.Text.parse("<#FF5555>Not now: the reactor comes first."));
                return true;
            }
            return meetings.button(p, played());
        }
        return systems.clicked(p, block) || tasks.clicked(p, block);
    }

    /** The ballot item reopens the vote; a Saboteur's panel opens the sabotages. */
    @Override
    public boolean use(Player p, int slot) {
        return meetings.used(p) || systems.used(p);
    }

    @Override
    public boolean ghostClicked(Player p, org.bukkit.block.Block block) {
        return started.contains(p.getUniqueId()) && !left(p.getUniqueId()) && tasks.clicked(p, block);
    }

    /** Those who are out still have their work to do, so they are always ghosts (spectator mode can't use a console). */
    @Override
    protected boolean alwaysGhosts() {
        return true;
    }

    /** Nothing is said to the match when someone is out: nobody knows until a body is found. */
    @Override
    protected void out(Player p, Player killer, String reason) {
        gone(p, reason);
    }

    @Override
    protected void cleanup() {
        tasks.close(online());
        meetings.close();
        systems.close();
        lights.close();
        for (Player p : online()) {
            p.setCooldown(SHIV, 0);
        }
    }

    @Override
    protected void equip(Player p) {
        if (!settings.locatorBar()) {
            com.phuwmc.core.minigames.framework.Locator.hide(p);
        }
        if (settings.nightTime() >= 0) {
            p.setPlayerTime(settings.nightTime(), false);
        }
        if (saboteur(p.getUniqueId())) {
            tools(p);
        }
        p.getInventory().setHeldItemSlot(EMPTY); // everyone starts with an empty hand: a sword in it would say who the Saboteur is
    }

    /** A slot nothing is in, until the ballot of a vote. */
    private static final int EMPTY = 4;

    /** Who has been given their Shiv: nobody has one in the first minute (shiv: first-after-seconds). */
    private final Set<UUID> armed = new HashSet<>();

    /** What only a Saboteur has: the Shiv in the first slot once it is time for it, the Sabotage panel in the last. */
    private void tools(Player p) {
        if (armed.contains(p.getUniqueId())) {
            org.bukkit.inventory.ItemStack shiv = com.phuwmc.core.core.gui.Items.item(SHIV, "<#FFAA00>Shiv",
                    List.of("<gray>Hit one of the Personnel to eliminate them.", "<gray>Nobody is told. It takes a while to be ready again."),
                    net.kyori.adventure.text.minimessage.tag.resolver.TagResolver.empty());
            shiv.editMeta(meta -> meta.setUnbreakable(true));
            p.getInventory().setItem(0, shiv);
        }
        if (settings.facility().enabled()) {
            p.getInventory().setItem(Systems.PANEL_SLOT, Systems.panelItem());
        }
    }

    /** The Saboteurs get their Shiv when it is time, in the first slot and never in the hand: only they are told. */
    private void arm() {
        if (played() < settings.shivFirst()) {
            return;
        }
        for (Player p : alivePlayers()) {
            if (saboteur(p.getUniqueId()) && armed.add(p.getUniqueId())) {
                if (p.getInventory().getHeldItemSlot() == 0) {
                    p.getInventory().setHeldItemSlot(EMPTY);
                }
                tools(p);
                minigames.plugin().messages().send(p, "minigames.sabotage.armed");
            }
        }
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "role" -> viewer == null ? "-" : saboteur(viewer.getUniqueId()) ? "Saboteur" : "Personnel";
            case "personnel" -> String.valueOf(count(false));
            case "alive" -> String.valueOf(alive().size());
            case "tasks" -> tasks.done() + "/" + tasks.total();
            case "sabotage" -> systems.running().isEmpty() ? "None" : systems.running();
            case "post" -> viewer == null ? "" : posts.getOrDefault(viewer.getUniqueId(), "");
            case "room" -> viewer == null ? "" : roomAt(viewer.getLocation());
            case "progress" -> Math.round(TaskBoard.progress(tasks.done(), tasks.total()) * 100) + "%";
            default -> super.value(key, viewer);
        };
    }

    /** A test game (/game test) with too few players to be a real one. */
    boolean practice() {
        return started.size() < 3 && minigames.isTest(this);
    }

    private int count(boolean saboteursWanted) {
        int n = 0;
        for (UUID id : alive()) {
            if (saboteur(id) == saboteursWanted) {
                n++;
            }
        }
        return n;
    }

    /** Only a Saboteur's hit on one of the Personnel reaches the game; everything else is refused before it. */
    @Override
    public boolean mayHurt(Player victim, Player attacker) {
        return saboteur(attacker.getUniqueId()) && !saboteur(victim.getUniqueId());
    }

    /** Nothing takes health here. A Saboteur's hit with a ready Shiv eliminates, quietly. */
    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
            return;
        }
        event.setCancelled(true);
        if (attacker == null || state() != MatchState.RUNNING || inMeeting() || !saboteur(attacker.getUniqueId()) || saboteur(victim.getUniqueId())
                || !(event instanceof org.bukkit.event.entity.EntityDamageByEntityEvent by) || by.getDamager() != attacker
                || attacker.getInventory().getItemInMainHand().getType() != SHIV) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now < shivReady.getOrDefault(attacker.getUniqueId(), 0L)) {
            return;
        }
        shivReady.put(attacker.getUniqueId(), now + settings.shivCooldown() * 1000L);
        attacker.setCooldown(SHIV, settings.shivCooldown() * 20);
        shivs.merge(attacker.getUniqueId(), 1, Integer::sum);
        addKill(attacker.getUniqueId());
        tasks.dropped(victim.getUniqueId());
        meetings.fell(victim, attacker);
        victim.closeInventory();
        minigames.plugin().messages().send(victim, "minigames.sabotage.eliminated");
        sound(victim, "eliminated", 0.8f, 0.7f);
        eliminate(victim, null, "killed");
    }

    @Override
    protected void running() {
        if (meetings.on()) {
            meetings.tick();
            return;
        }
        arm();
        tasks.tick(online());
        meetings.dust();
        systems.tick();
        check(false);
    }

    @Override
    protected void gone(Player p, String reason) {
        if (reason.equals("left")) {
            tasks.forget(p.getUniqueId()); // nobody waits for the work of someone who has gone
        }
        if (state() == MatchState.RUNNING) {
            check(false);
        }
    }

    @Override
    protected void timeUp() {
        check(true);
    }

    /** Ends the match when a side has won. */
    private void check(boolean timeUp) {
        if (won != null || meetings.on()) {
            return; // nothing is decided in the middle of a meeting
        }
        // A test by one or two: the numbers would end it at once, so they don't count and the map can be tried.
        int personnel = practice() ? Math.max(count(false), count(true) + 1) : count(false);
        Roles.Side side = Roles.winner(personnel, count(true), TaskBoard.allDone(tasks.done(), tasks.total()), systems.failed(), timeUp);
        if (side == null) {
            return;
        }
        won = side;
        UUID one = null;
        for (UUID id : alive()) {
            if (saboteur(id) == (side == Roles.Side.SABOTEURS)) {
                one = id;
                break;
            }
        }
        finish(one);
    }

    @Override
    public String betWinner() {
        return won == null ? null : won == Roles.Side.PERSONNEL ? "personnel" : "saboteurs";
    }

    /** Everyone on the winning side has won, in or out. */
    @Override
    public boolean won(UUID id) {
        return won != null && started.contains(id) && saboteur(id) == (won == Roles.Side.SABOTEURS);
    }

    /** The winning side shares first place, the other side second. */
    @Override
    public List<List<UUID>> standings() {
        List<UUID> first = new ArrayList<>(), second = new ArrayList<>();
        for (UUID id : names().keySet()) {
            if (!left(id) && started.contains(id)) {
                (won(id) ? first : second).add(id);
            }
        }
        List<List<UUID>> out = new ArrayList<>();
        if (!first.isEmpty()) {
            out.add(first);
        }
        if (!second.isEmpty()) {
            out.add(second);
        }
        return out;
    }

    @Override
    public boolean teamGame() {
        return true;
    }

    @Override
    protected void announce() {
        boolean personnel = won == Roles.Side.PERSONNEL;
        if (won != null) {
            tell(personnel ? "minigames.sabotage.personnel-win" : systems.failed() ? "minigames.sabotage.meltdown-win" : "minigames.sabotage.saboteurs-win");
        }
        if (settings.revealOnEnd() && !saboteurs.isEmpty()) {
            tell("minigames.sabotage.saboteurs-were", Placeholder.unparsed("names",
                    saboteurs.stream().map(id -> names().getOrDefault(id, "?")).sorted().collect(Collectors.joining(", "))));
        }
        for (Player p : online()) {
            Moments.play(p, won(p.getUniqueId()) ? "sabotage.win" : "sabotage.lose", Moments.tag("winners", won == null ? "Nobody won" : personnel ? "The Personnel win" : "The Saboteurs win"));
        }
    }

    Set<UUID> saboteurs() {
        return saboteurs;
    }
}
