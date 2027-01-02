package com.phuwmc.core.minigames.framework;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.MinigamesModule;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One running match in one arena. The framework part: who is in it, who is alive, who is
 * watching, the state it is in, eliminations and the end. A game extends it with its own
 * rules through the hooks at the bottom.
 */
public abstract class Match {

    protected final MinigamesModule minigames;
    protected final GameType game;
    protected final Arena arena;
    private MatchState state = MatchState.STARTING;
    /** Everyone who started the match, with their place number (pillar 1-8...). */
    private final Map<UUID, Integer> places = new LinkedHashMap<>();
    private final Map<UUID, String> names = new LinkedHashMap<>();
    /** Each player's skin as it was when the match began, for the results area. */
    private final Map<UUID, com.destroystokyo.paper.profile.PlayerProfile> profiles = new java.util.HashMap<>();
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final Set<UUID> spectators = new LinkedHashSet<>();
    private final Map<UUID, Integer> kills = new LinkedHashMap<>();
    /** In the order they went out: the last entry is the runner-up. */
    private final List<UUID> eliminated = new ArrayList<>();
    /** How long each eliminated player lasted in the running game (ms), and who walked out. */
    private final Map<UUID, Long> lasted = new LinkedHashMap<>();
    private final Set<UUID> leavers = new LinkedHashSet<>();
    /**
     * Living players who left (or went offline) while nobody was fighting them: how they were, so they can
     * come back to the same spot with the same things. Only while the match runs; see {@link #rejoin}.
     */
    private final Map<UUID, Away> away = new LinkedHashMap<>();
    /** Time not played (ms): before a late player joined, and while a player was away. Taken off how long they lasted. */
    private final Map<UUID, Long> notPlayed = new java.util.HashMap<>();
    private int seconds;
    private int endCountdown = -1;
    private UUID winner;
    private final long created = System.currentTimeMillis();
    private long startedRunning;
    private long finalMs = -1;

    protected Match(MinigamesModule minigames, GameType game, Arena arena) {
        this.minigames = minigames;
        this.game = game;
        this.arena = arena;
    }

    public GameType game() {
        return game;
    }

    public Arena arena() {
        return arena;
    }

    public MatchState state() {
        return state;
    }

    public Set<UUID> alive() {
        return java.util.Collections.unmodifiableSet(alive);
    }

    public Set<UUID> spectators() {
        return java.util.Collections.unmodifiableSet(spectators);
    }

    public Map<UUID, Integer> places() {
        return java.util.Collections.unmodifiableMap(places);
    }

    public Map<UUID, String> names() {
        return java.util.Collections.unmodifiableMap(names);
    }

    public int kills(UUID id) {
        return kills.getOrDefault(id, 0);
    }

    public List<UUID> eliminated() {
        return java.util.Collections.unmodifiableList(eliminated);
    }

    public UUID winner() {
        return winner;
    }

    /** Seconds since the match was created (start countdown included). */
    public int seconds() {
        return seconds;
    }

    /** How long the game itself has been running, in milliseconds. */
    public long playedMs() {
        return finalMs >= 0 ? finalMs : startedRunning == 0 ? 0 : System.currentTimeMillis() - startedRunning;
    }

    public long created() {
        return created;
    }

    public boolean isAlive(UUID id) {
        return alive.contains(id);
    }

    public boolean isSpectator(UUID id) {
        return spectators.contains(id);
    }

    public boolean has(UUID id) {
        return alive.contains(id) || spectators.contains(id);
    }

    public World world() {
        return Bukkit.getWorld(arena.world());
    }

    /** The middle of the arena's box: where spectators arrive. */
    /**
     * Where watchers are put (players who are out, come back to watch, or join to watch): the arena's
     * first spawn point when it has spawn points, so nobody lands on a roof in the middle of the box;
     * otherwise the middle of the arena.
     */
    public Location watchPlace() {
        if (viewingRoom()) {
            java.util.List<Pos> views = java.util.List.copyOf(arena.points(Arena.VIEW).values());
            Location at = views.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(views.size())).location();
            if (at != null) {
                return at;
            }
        }
        java.util.Map<Integer, Pos> spawns = arena.points("spawn");
        if (!spawns.isEmpty()) {
            Location at = spawns.get(java.util.Collections.min(spawns.keySet())).location();
            if (at != null && at.getWorld() != null && at.getWorld().getName().equals(arena.world())) {
                return at;
            }
        }
        return centre();
    }

    /**
     * Whether those who are out (or only watch) stand in a viewing room of this arena instead of flying through the match: it
     * has "view" points (/minigames setpoint &lt;arena&gt; view &lt;n&gt;).
     */
    public final boolean viewingRoom() {
        return !alwaysGhosts() && arena.points(Arena.VIEW).values().stream().anyMatch(v -> v.world().equals(arena.world()));
    }

    /** Out of the viewing room: fallen or broken out into the match, or gone from the arena. */
    private boolean outOfRoom(Location l) {
        return !near(l, 12) || l.getY() < arena.points(Arena.VIEW).values().stream().mapToDouble(Pos::y).min().orElse(l.getY()) - 4;
    }

    public Location centre() {
        return new Location(world(), (arena.minX() + arena.maxX() + 1) / 2.0, Math.min(arena.maxY(), (arena.minY() + arena.maxY()) / 2.0 + 8),
                (arena.minZ() + arena.maxZ() + 1) / 2.0);
    }

    /** Online players in the match, alive and watching. */
    public List<Player> online() {
        List<Player> out = new ArrayList<>();
        for (UUID id : alive) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        for (UUID id : spectators) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    public List<Player> alivePlayers() {
        List<Player> out = new ArrayList<>();
        for (UUID id : alive) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    public void tell(String key, TagResolver... tags) {
        for (Player p : online()) {
            minigames.plugin().messages().send(p, key, tags);
        }
    }

    public void title(Player p, String title, String subtitle, int stayTicks) {
        p.showTitle(Title.title(Text.parse(title), Text.parse(subtitle),
                Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(stayTicks * 50L), Duration.ofMillis(300))));
    }

    // ---- Life of the match ------------------------------------------------------------------

    /** Puts the players in: each gets a place number and is handed to the game to position. */
    public final void begin(List<Player> players) {
        arrange(players);
        int place = 1;
        for (Player p : players) {
            places.put(p.getUniqueId(), place);
            names.put(p.getUniqueId(), p.getName());
            profiles.put(p.getUniqueId(), p.getPlayerProfile());
            alive.add(p.getUniqueId());
            Sessions.clean(p);
            prepare(p, place);
            place++;
        }
        prepared();
    }

    /** Called by the game when its start countdown is over. */
    protected final void run() {
        if (state == MatchState.STARTING) {
            state = MatchState.RUNNING;
            startedRunning = System.currentTimeMillis();
            // A world with PvP switched off (Multiverse's "pvp", a server setting): arrows fly straight
            // through players and punches do nothing. Games decide themselves who can hurt whom.
            org.bukkit.World world = org.bukkit.Bukkit.getWorld(arena.world());
            if (world != null && !world.getPVP()) {
                world.setPVP(true);
                org.bukkit.Bukkit.getLogger().warning("[PHUWMC] [Minigames] PvP was off in the world '" + world.getName() + "' (arena "
                        + arena.name() + "): switched on, or players couldn't hit each other. With Multiverse: /mv modify " + world.getName() + " set pvp true");
            }
            started();
        }
    }

    /** Once a second. */
    public final void tick() {
        seconds++;
        if (state == MatchState.ENDING) {
            if (--endCountdown <= 0) {
                minigames.close(this);
            }
            return;
        }
        if (state == MatchState.STARTING || state == MatchState.RUNNING) {
            // Spectators stay near the arena.
            for (UUID id : spectators) {
                Player p = Bukkit.getPlayer(id);
                if (p == null) {
                    continue;
                }
                // A world's own game mode (Multiverse, another plugin) may have been put on them when they
                // arrived from another world: a spectator is always a ghost, or in spectator mode.
                watchMode(p);
                if (viewingRoom() ? outOfRoom(p.getLocation()) : !near(p.getLocation(), 12)) {
                    minigames.move(p, watchPlace());
                }
            }
            second();
        }
    }

    public boolean near(Location l, int margin) {
        return l.getWorld() != null && l.getWorld().getName().equals(arena.world())
                && l.getX() >= arena.minX() - margin && l.getX() < arena.maxX() + 1 + margin
                && l.getY() >= arena.minY() - margin && l.getY() < arena.maxY() + 1 + margin + 64
                && l.getZ() >= arena.minZ() - margin && l.getZ() < arena.maxZ() + 1 + margin;
    }

    /**
     * A living player is out: they become a spectator, the killer (if any) gets the kill, and
     * the match ends when one player is left.
     *
     * @param reason a short word for the summary and the message: "void", "killed", "left"...
     */
    public final void eliminate(Player p, Player killer, String reason) {
        UUID id = p.getUniqueId();
        if (!alive.remove(id) || state == MatchState.ENDING || state == MatchState.RESETTING) {
            return;
        }
        eliminated.add(id);
        lasted.put(id, playedMs());
        if (reason.equals("left")) {
            leavers.add(id);
        }
        if (killer != null && !killer.getUniqueId().equals(id) && alive.contains(killer.getUniqueId())) {
            kills.merge(killer.getUniqueId(), 1, Integer::sum);
            killEffect(killer, p.getLocation());
        } else {
            killer = null;
        }
        boolean gone = reason.equals("left") || !p.isOnline();
        if (!gone) {
            spectate(p);
        }
        out(p, killer, reason);
        if (alive.size() <= (lastOneWins() ? 1 : 0)) {
            finish(alive.isEmpty() ? null : alive.iterator().next());
        }
    }

    /**
     * True (every last-one-standing game) = the match ends when one player is left, and that player wins.
     * False = the players are on one side against the game itself, so the last one plays on alone and the
     * match ends when nobody is left.
     */
    protected boolean lastOneWins() {
        return true;
    }

    private boolean spawningOwn;

    /** Spawns something of the game's own inside the arena, where mobs otherwise can't appear. */
    protected final <T> T own(java.util.function.Supplier<T> spawn) {
        spawningOwn = true;
        try {
            return spawn.get();
        } finally {
            spawningOwn = false;
        }
    }

    /** Someone who is out of this match clicked a block. True = the game used the click (Sabotage: they still do their work). */
    public boolean ghostClicked(Player p, org.bukkit.block.Block block) {
        return false;
    }

    /** True = what is said in this match stays in it, whatever the server's separate-chat setting. */
    public boolean ownChat() {
        return false;
    }

    /** With {@link #ownChat}: whether this listener of the match hears this speaker of it (the living may not hear those who are out). */
    public boolean hears(UUID listener, UUID speaker) {
        return true;
    }

    /** Whether the game itself is spawning something right now (see {@link #own}). */
    public final boolean spawningOwn() {
        return spawningOwn;
    }

    /** Makes a player a spectator of this match: flying, unseen by the living, unable to touch anything. */
    public final void spectate(Player p) {
        spectators.add(p.getUniqueId());
        Sessions.clean(p);
        watchMode(p);
        if (viewingRoom() || !near(p.getLocation(), 0)) {
            UUID id = p.getUniqueId();
            // Again once they have arrived: coming from another world, that world change can reset the game mode.
            minigames.move(p, watchPlace()).thenRun(() -> spectatorMode(id));
            Bukkit.getScheduler().runTaskLater(minigames.plugin(), () -> spectatorMode(id), 5L);
        }
    }

    /**
     * True = those who are out of this game are ghosts whatever minigames.yml says, because they still have
     * something to do in it (Sabotage: their work), and Minecraft's spectator mode can't click a menu.
     */
    protected boolean alwaysGhosts() {
        return false;
    }

    /**
     * How someone watches (minigames.yml rejoin: ghosts): as a ghost, flying as themselves with a hotbar
     * of real items, or in Minecraft's spectator mode.
     */
    private void watchMode(Player p) {
        if (viewingRoom()) {
            boolean vanished = minigames.plugin().isVanished(p);
            Ghosts.apply(minigames.plugin(), p, other -> !vanished && spectators.contains(other.getUniqueId()));
        } else if (alwaysGhosts() || minigames.settings().rejoin().ghosts()) {
            Ghosts.apply(minigames.plugin(), p);
        } else if (p.getGameMode() != GameMode.SPECTATOR) {
            p.setGameMode(GameMode.SPECTATOR);
        }
        // Who watches stays in everyone's tab list; a vanished staff member never shows.
        if (Ghosts.is(p)) {
            if (minigames.plugin().isVanished(p)) {
                TabGhosts.gone(p);
            } else {
                TabGhosts.keep(minigames.plugin(), p, showsWhoIsOut());
            }
        }
        watching(p);
    }

    /** False = the tab list doesn't show that someone is out: in this game nobody may know it yet. */
    protected boolean showsWhoIsOut() {
        return true;
    }

    /** Once a second for everyone who is out or only watches: what the game wants them to have. */
    protected void watching(Player p) {
    }

    private void spectatorMode(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null && spectators.contains(id) && (state == MatchState.STARTING || state == MatchState.RUNNING)) {
            watchMode(p);
        }
    }

    /**
     * A player leaves the arena (their own choice, or they went offline). A living player who wasn't in a
     * fight keeps their place: they are out of the game for now (the others play on, and it can end without
     * them), and {@link #rejoin} puts them back where they were, with what they had, while it still runs.
     * Someone who was hit in the last few seconds (minigames.yml, rejoin.combat-seconds) is out for good, and
     * whoever hit them gets the kill: leaving never saves a life.
     */
    public final void remove(Player p) {
        UUID id = p.getUniqueId();
        if (alive.contains(id)) {
            Player attacker = minigames.lastAttacker(p, minigames.settings().rejoin().combatSeconds() * 1000L);
            boolean keep = attacker == null && minigames.settings().rejoin().enabled() && keepsPlace()
                    && (state == MatchState.STARTING || state == MatchState.RUNNING);
            Location where = p.getLocation().clone();
            eliminate(p, keep ? null : minigames.lastAttacker(p), "left");
            // Taken after the game has had its say (a carried wool is dropped first), so nothing is copied.
            if (keep && (state == MatchState.STARTING || state == MatchState.RUNNING)) {
                away.put(id, Away.of(p, where));
            }
        }
        spectators.remove(id);
    }

    /** What happened when a player came back to this match. */
    public enum Back {
        /** Alive again, where they left, with what they had. */
        PLAYING,
        /** They were out (or away too long): they watch. */
        WATCHING,
        /** Not theirs to come back to (never in it, or it is over). */
        NONE
    }

    /** True when this player played in this match and it is still being played: {@link #rejoin} has something for them. */
    public boolean playedIn(UUID id) {
        return names.containsKey(id) && (state == MatchState.STARTING || state == MatchState.RUNNING);
    }

    /** True when this player left alive and can still come back as a player (not away too long). */
    public boolean canComeBackAlive(UUID id) {
        Away a = away.get(id);
        return a != null && keepsPlace() && (state == MatchState.STARTING || state == MatchState.RUNNING)
                && System.currentTimeMillis() - a.leftAt() <= minigames.settings().rejoin().keepSeconds() * 1000L;
    }

    /**
     * A player of this match is back (the caller has saved their own things and counts them in it). A player
     * who left alive is put back exactly as they were: same place, inventory, health, effects; their kills,
     * team and the game's own record of them were never touched. A player who was out watches: nobody comes
     * back to life by leaving.
     */
    public final Back rejoin(Player p) {
        UUID id = p.getUniqueId();
        if (!playedIn(id) || alive.contains(id)) {
            return alive.contains(id) ? Back.PLAYING : Back.NONE;
        }
        if (canComeBackAlive(id)) {
            Away a = away.remove(id);
            eliminated.remove(id);
            lasted.remove(id);
            leavers.remove(id);
            spectators.remove(id);
            alive.add(id);
            notPlayed.merge(id, System.currentTimeMillis() - a.leftAt(), Long::sum);
            a.restore(p, minigames);
            cameBack(p);
            return Back.PLAYING;
        }
        away.remove(id);
        spectate(p);
        return Back.WATCHING;
    }

    /**
     * Someone new joins while the match is starting or being played: the game gives them a free place (a
     * spawn, a plot, the smaller team) and gets them going. Nobody else is moved or changed. False when the
     * game can't take anyone now (no free place, a phase that can't be joined, or it never takes late players).
     */
    public final boolean joinLate(Player p) {
        UUID id = p.getUniqueId();
        if (names.containsKey(id) || (state != MatchState.STARTING && state != MatchState.RUNNING)) {
            return false;
        }
        int place = roomForOneMore() ? latePlace(p) : 0;
        if (place <= 0) {
            return false;
        }
        places.put(id, place);
        names.put(id, p.getName());
        profiles.put(id, p.getPlayerProfile());
        notPlayed.put(id, playedMs());
        alive.add(id);
        spectators.remove(id);
        Sessions.clean(p);
        prepare(p, place);
        if (state == MatchState.RUNNING) {
            joinedRunning(p);
        }
        return true;
    }

    /** How a player stands in this match: playing, away (can come back), out, watching, or "" when they aren't in it. */
    public String statusOf(UUID id) {
        if (alive.contains(id)) {
            return "playing";
        }
        if (away.containsKey(id)) {
            return canComeBackAlive(id) ? "away (can come back)" : "away too long (comes back to watch)";
        }
        if (spectators.contains(id)) {
            return names.containsKey(id) ? "out, watching" : "watching";
        }
        return names.containsKey(id) ? (leavers.contains(id) ? "left" : "out") : "";
    }

    /** Where a player who left alive was when they left, as "x y z", or null. */
    public String awayAt(UUID id) {
        Away a = away.get(id);
        return a == null ? null : String.format(java.util.Locale.ROOT, "%.1f %.1f %.1f", a.where().getX(), a.where().getY(), a.where().getZ());
    }

    /** A player's team or role in this match, for staff ("" when the game has none or doesn't show it). */
    public String roleOf(UUID id) {
        return "";
    }

    /** Whether {@link #joinLate} would take this player now (it changes nothing). */
    public final boolean canTakeLate(Player p) {
        return !names.containsKey(p.getUniqueId()) && (state == MatchState.STARTING || state == MatchState.RUNNING)
                && roomForOneMore() && latePlace(p) > 0;
    }

    /** Fewer players in it (playing, or away and able to come back) than the arena holds. */
    private boolean roomForOneMore() {
        return alive.size() + away.size() < arena.capacity(game.requirements(), game.maxPlayers());
    }

    /** The lowest place number in 1..count that nobody in this match has (players who left keep theirs). 0 = none. */
    protected final int freePlace(int count) {
        java.util.Set<Integer> taken = new java.util.HashSet<>(places.values());
        for (int i = 1; i <= count; i++) {
            if (!taken.contains(i)) {
                return i;
            }
        }
        return 0;
    }

    /** The lowest place number that is a point of this kind in the arena (pillar, spawn, plot) and nobody has. 0 = none. */
    protected final int freePoint(String kind) {
        java.util.Set<Integer> taken = new java.util.HashSet<>(places.values());
        for (Integer n : new java.util.TreeSet<>(arena.points(kind).keySet())) {
            if (n > 0 && !taken.contains(n)) {
                return n;
            }
        }
        return 0;
    }

    /** The lowest place number in 1..count that nobody has and that is odd (first) or even (second). 0 = none. */
    protected final int freePlace(int count, boolean odd) {
        java.util.Set<Integer> taken = new java.util.HashSet<>(places.values());
        for (int i = odd ? 1 : 2; i <= count; i += 2) {
            if (!taken.contains(i)) {
                return i;
            }
        }
        return 0;
    }

    /** Living players of this match who are not away, per team key ({@code teamOf}); for putting a late player on the smaller side. */
    protected final <T> T smallerSide(java.util.function.Function<UUID, T> teamOf, T a, T b) {
        long na = 0, nb = 0;
        for (UUID id : alive) {
            T t = teamOf.apply(id);
            if (a.equals(t)) {
                na++;
            } else if (b.equals(t)) {
                nb++;
            }
        }
        return nb < na ? b : a;
    }

    /** How a living player was when they left: put back as it was when they return. */
    public record Away(Location where, org.bukkit.inventory.ItemStack[] items, org.bukkit.inventory.ItemStack[] armour,
                       org.bukkit.inventory.ItemStack offHand, int heldSlot, GameMode mode, double health, int food,
                       float saturation, java.util.Collection<org.bukkit.potion.PotionEffect> effects, float fall,
                       int fire, int level, float exp, boolean allowFlight, boolean flying, long leftAt) {

        static Away of(Player p, Location where) {
            var inv = p.getInventory();
            return new Away(where, clone(inv.getStorageContents()), clone(inv.getArmorContents()),
                    inv.getItemInOffHand().clone(), inv.getHeldItemSlot(), p.getGameMode(), p.getHealth(), p.getFoodLevel(),
                    p.getSaturation(), List.copyOf(p.getActivePotionEffects()), p.getFallDistance(), p.getFireTicks(),
                    p.getLevel(), p.getExp(), p.getAllowFlight(), p.isFlying(), System.currentTimeMillis());
        }

        private static org.bukkit.inventory.ItemStack[] clone(org.bukkit.inventory.ItemStack[] items) {
            org.bukkit.inventory.ItemStack[] out = new org.bukkit.inventory.ItemStack[items.length];
            for (int i = 0; i < items.length; i++) {
                out[i] = items[i] == null ? null : items[i].clone();
            }
            return out;
        }

        void restore(Player p, MinigamesModule minigames) {
            Sessions.clean(p);
            var inv = p.getInventory();
            inv.setStorageContents(clone(items));
            inv.setArmorContents(clone(armour));
            inv.setItemInOffHand(offHand.clone());
            inv.setHeldItemSlot(Math.max(0, Math.min(8, heldSlot)));
            var max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
            p.setHealth(Math.max(0.5, Math.min(max == null ? 20.0 : max.getValue(), health)));
            p.setFoodLevel(food);
            p.setSaturation(saturation);
            for (org.bukkit.potion.PotionEffect e : effects) {
                p.addPotionEffect(e);
            }
            p.setFireTicks(fire);
            p.setLevel(level);
            p.setExp(exp);
            p.setGameMode(mode);
            minigames.move(p, where).thenRun(() -> {
                if (p.isOnline()) {
                    // A world change can reset the game mode; and falling carries on as it was.
                    p.setGameMode(mode);
                    p.setAllowFlight(allowFlight);
                    p.setFlying(allowFlight && flying);
                    p.setFallDistance(fall);
                }
            });
        }
    }

    /** Ends the match with a winner, or with none (everyone left, time ran out, an admin stopped it). */
    public final void finish(UUID winnerId) {
        if (state == MatchState.ENDING || state == MatchState.RESETTING) {
            return;
        }
        winner = winnerId;
        finalMs = playedMs();
        away.clear(); // a match that is over can't be come back to
        state = MatchState.ENDING;
        endCountdown = Math.max(1, minigames.endSeconds(this));
        ended();
        minigames.finished(this);
    }

    /** Called by the framework when players have been sent back and the arena is being restored. */
    public final void resetting() {
        state = MatchState.RESETTING;
        alive.clear();
        spectators.clear();
        away.clear();
    }

    /** The players who are out, in the order they went out (the first out first). */
    public List<UUID> eliminatedInOrder() {
        return new java.util.ArrayList<>(lasted.keySet());
    }

    /** A player's skin as it was when the match began, or null. */
    public com.destroystokyo.paper.profile.PlayerProfile profile(UUID id) {
        return profiles.get(id);
    }

    /** How long a player was alive in the running game. */
    public long lastedMs(UUID id) {
        return Math.max(0, lasted.getOrDefault(id, playedMs()) - notPlayed.getOrDefault(id, 0L));
    }

    public boolean left(UUID id) {
        return leavers.contains(id);
    }

    public Component nameOf(UUID id) {
        return Component.text(names.getOrDefault(id, "?"));
    }

    // ---- Coming back and joining late ----------------------------------------------------------

    /**
     * False for a game where leaving and coming back would be a way round its rules (a round you sat out,
     * a role that changed hands): players who leave it are out, and come back to watch.
     */
    public boolean keepsPlace() {
        return true;
    }

    /** A player who left alive is back where they were, with what they had: a game puts back what it shows them (a bar, a mode). */
    protected void cameBack(Player p) {
    }

    /**
     * A new player wants to join now: the place number to give them (a free spawn, pillar or plot; the
     * framework then calls {@link #prepare}), or 0 when they can't join now. It must not change anything
     * (it is also asked just to check). By default no game takes late players.
     */
    protected int latePlace(Player p) {
        return 0;
    }

    /** A late player has been prepared and the match is already running: give them what everyone got at the start. */
    protected void joinedRunning(Player p) {
    }

    // ---- What a game defines ----------------------------------------------------------------

    /** Everyone who is about to play, before anyone is placed: a team game decides its teams here. */
    protected void arrange(List<Player> players) {
    }

    /** Put one player in their starting place (the match is STARTING). */
    protected abstract void prepare(Player p, int place);

    /** Everyone is in place: start the game's own countdown, then call {@link #run()}. */
    protected abstract void prepared();

    /** The match is now RUNNING. */
    protected abstract void started();

    /** Once a second while STARTING or RUNNING. */
    protected abstract void second();

    /** A player went out (already a spectator unless they left). Announce it. */
    protected abstract void out(Player p, Player killer, String reason);

    /** The match has a result ({@link #winner()} may be null). Announce it; players go home in a few seconds. */
    protected abstract void ended();

    /** A game's own value for the scoreboard (%mg_<key>%), e.g. "next_item"; null when it has none. */
    public String value(String key, Player viewer) {
        return null;
    }

    /** What the winner built, for the showcase in the lobby. Null in a game where nothing is built to be looked at. */
    public com.phuwmc.core.showcase.ShowcaseModule.Piece winningBuild() {
        return null;
    }

    /** Whether living players may place and break blocks inside the arena right now. */
    public boolean canBuild() {
        return state == MatchState.RUNNING;
    }

    /** Whether living players can be hurt right now. */
    public boolean canBeHurt() {
        return state == MatchState.RUNNING;
    }

    /**
     * A game where nothing takes health away (Sumo): a bare-handed punch from another living
     * player still pushes, every other kind of damage is ignored, and nobody gets hungry.
     * Falling out of the arena's box is still how a player goes out.
     */
    public boolean harmless() {
        return false;
    }

    /** Where a player is put back if they leave the arena before the start; null = left where they are. */
    public Location startPlace(UUID id) {
        return null;
    }

    /** One living player hit another (the hit counts). For a game that changes what a hit does. */
    public void hit(Player victim, Player attacker) {
    }

    // ---- For games that are not about knocking each other out (Build Battle) ---------------------

    /** False for a game where leaving the arena's box doesn't put you out: {@link #strayed} is called for it. */
    public boolean eliminatesOutside() {
        return true;
    }

    /** A living player left the arena's box in a game where that doesn't put them out. */
    public void strayed(Player p) {
    }

    /** Beyond {@link #canBuild()} and the arena's box: may this player change this block (their own plot, no banned blocks)? */
    public boolean mayBuild(Player p, org.bukkit.block.Block block) {
        return true;
    }

    /**
     * A living player clicked a block in the running match (left = a punch, the start of digging;
     * otherwise a right-click). True = the game dealt with it, and nothing else happens (no digging,
     * no placing against it).
     */
    public boolean clicked(Player p, org.bukkit.block.Block block, boolean left) {
        return false;
    }

    /**
     * A living player is about to break this block, and {@link #mayBuild} allows it. False = the block
     * stays (the game may have done something else with it, like handing over a flag).
     */
    public boolean breaking(Player p, org.bukkit.block.Block block) {
        return true;
    }

    /**
     * A living player is about to place this item as this block, and {@link #mayBuild} allows it.
     * False = nothing is placed.
     */
    public boolean placing(Player p, org.bukkit.block.Block block, org.bukkit.inventory.ItemStack item) {
        return true;
    }

    /** Beyond {@link #mayBuild}: may this player put an entity here (armour stand, item frame, painting, boat, minecart)? */
    public boolean mayPlaceEntity(Player p, org.bukkit.block.Block at) {
        return true;
    }

    /** A living player in the running match ate or drank this (TryToDeath: the poisonous potato). */
    public void ate(Player p, org.bukkit.inventory.ItemStack item) {
    }

    /** May this player use (right-click with) this kind of item right now? */
    public boolean mayUse(Player p, org.bukkit.Material item) {
        return true;
    }

    /** May water, lava or a piston carry something from one block to the other (both inside the arena)? */
    public boolean mayFlow(org.bukkit.block.Block from, org.bukkit.block.Block to) {
        return true;
    }

    /** Whether fire can be lit, spreads and burns blocks in the arena during the match. A game that isn't {@link #wild()} can still allow it. */
    public boolean fire() {
        return wild();
    }

    /** Whether explosions (TNT, creepers, beds) break blocks in the arena during the match. A game that isn't {@link #wild()} can still allow it. */
    public boolean explosions() {
        return wild();
    }

    /** Whether an explosion may break this block (only asked when {@link #explosions()} is true). */
    public boolean mayExplode(org.bukkit.block.Block block) {
        return true;
    }

    /** Whether fire may burn this block away or be lit on/in it (only asked when {@link #fire()} is true). */
    public boolean mayBurn(org.bukkit.block.Block block) {
        return true;
    }

    /** True = a crafting table can be opened even though other containers can't ({@link #allowsItemsOut()} false). */
    public boolean allowsCrafting() {
        return false;
    }

    /** True = this item can't be moved in a player's inventory during the match (a game's own marked item). */
    public boolean locked(org.bukkit.inventory.ItemStack item) {
        return false;
    }

    /** Whether players of this match can drop items. The same as {@link #allowsItemsOut()} unless a game says otherwise. */
    public boolean allowsDrops() {
        return allowsItemsOut();
    }

    /** False = players of this match can't drop items, open chests or other containers. */
    public boolean allowsItemsOut() {
        return true;
    }

    /** False = no fire spread, no burning, no explosions breaking blocks and no mobs appearing in the arena during the match. */
    public boolean wild() {
        return true;
    }

    /** A living player right-clicked holding this hotbar slot (0-8). True = the game used it. */
    public boolean use(Player p, int slot) {
        return false;
    }

    /** /minigames pick <n> from someone in this match. False = this game has nothing to vote on right now. */
    public boolean vote(Player p, int n) {
        return false;
    }

    // ---- For team games with respawning (Turf Wars) ------------------------------------------

    /**
     * A living player took a fatal hit or fell out of the arena. True = the game dealt with it
     * (they respawn) and they stay in; false = they are out, as in every last-one-standing game.
     */
    public boolean died(Player p, Player killer, String reason) {
        return false;
    }

    /** Gives a player a kill (for games where a kill doesn't put anyone out). */
    protected final void addKill(UUID killer) {
        if (alive.contains(killer)) {
            kills.merge(killer, 1, Integer::sum);
        }
    }

    /** Gives a player a kill and plays their kill effect where the victim was. */
    protected final void addKill(Player killer, Player victim) {
        if (alive.contains(killer.getUniqueId())) {
            kills.merge(killer.getUniqueId(), 1, Integer::sum);
            killEffect(killer, victim.getLocation());
        }
    }

    /** The killer's kill effect (cosmetics), where the player they knocked out was. */
    private void killEffect(Player killer, org.bukkit.Location where) {
        try {
            var cosmetics = minigames.plugin().cosmetics();
            if (cosmetics != null) {
                cosmetics.killed(killer, where.clone());
            }
        } catch (RuntimeException e) {
            minigames.plugin().getLogger().warning("[Cosmetics] Kill effect failed: " + e);
        }
    }

    /** Whether this player won: the winner, or in a team game everyone on the winning team. */
    public boolean won(UUID id) {
        return id.equals(winner);
    }

    /**
     * A player's place in the match (1 = the winner, 2, 3...), for second and third place rewards
     * and the top-three statistic; 0 = no place (left, or a team game). By default: the winner,
     * then whoever went out last (in Build Battle that is the ranking by score).
     */
    public int place(UUID id) {
        if (leavers.contains(id)) {
            return 0;
        }
        List<UUID> order = podiumOrder();
        if (order == null) {
            order = new ArrayList<>();
            if (winner != null) {
                order.add(winner);
            }
            List<UUID> out = eliminatedInOrder();
            for (int i = out.size() - 1; i >= 0; i--) {
                if (!order.contains(out.get(i)) && !leavers.contains(out.get(i))) {
                    order.add(out.get(i));
                }
            }
        }
        int i = order.indexOf(id);
        return i < 0 ? 0 : i + 1;
    }

    /**
     * How everyone finished, for a Nano Games session's score: groups of players, the best group
     * first; players in one group are tied. Players who walked out or disconnected are in none.
     * By default: the winner, then everyone still in when it ended (tied), then whoever went out,
     * the last one out first. Without a winner everyone still in shares first place. Read when
     * the match has its result (before the arena is put back).
     */
    public List<List<UUID>> standings() {
        List<List<UUID>> out = new ArrayList<>();
        if (winner != null && !leavers.contains(winner)) {
            out.add(List.of(winner));
        }
        List<UUID> still = new ArrayList<>();
        for (UUID id : alive) {
            if (!id.equals(winner) && !leavers.contains(id)) {
                still.add(id);
            }
        }
        if (!still.isEmpty()) {
            out.add(still);
        }
        List<UUID> gone = eliminatedInOrder();
        for (int i = gone.size() - 1; i >= 0; i--) {
            UUID id = gone.get(i);
            if (!id.equals(winner) && !leavers.contains(id) && !still.contains(id)) {
                out.add(List.of(id));
            }
        }
        return out;
    }

    /**
     * For a game with {@link GameType#betSides()}: the key of the side that won this match, or null
     * when no side won (a draw), which gives the bets on it back.
     */
    public String betWinner() {
        return null;
    }

    /** True for a game of two sides (its {@link #standings()} are the winning side, then the other). */
    public boolean teamGame() {
        return false;
    }

    /** True for a game where nobody should see who is who: the rank tags above players' heads are hidden. */
    public boolean hidesNames() {
        return false;
    }

    /** A living player swung their arm (a punch at the air or at a block) while the match runs. */
    public void swung(Player p) {
    }

    /** A living player is about to pick this item up. False = they can't. */
    public boolean pickingUp(Player p, org.bukkit.entity.Item item) {
        return true;
    }

    /** A game's score for a player in this match (Build Battle: the rating), NaN when the game has none. */
    public double score(UUID id) {
        return Double.NaN;
    }

    /** The most kills in a row a player got without dying, in this match (0 when the game doesn't count them). */
    public int bestKillstreak(UUID id) {
        return 0;
    }

    /** Longest bow hits measured for every game (see {@link #bowHit}); a game may keep its own instead. */
    private final java.util.Map<UUID, Double> bowHits = new java.util.HashMap<>();

    /** A player's arrow hit another player of this match from this far away (blocks). */
    public final void bowHit(UUID shooter, double distance) {
        if (distance > 0 && !Double.isNaN(distance)) {
            bowHits.merge(shooter, distance, Math::max);
        }
    }

    /** A player's longest bow hit in this match, in blocks (0 = none). */
    public double longestHit(UUID id) {
        return bowHits.getOrDefault(id, 0.0);
    }

    /**
     * A game's own start countdown shows this many seconds: the countdown sound for everyone in the
     * match, when it is one of minigames.yml's sounds.countdown-at.
     */
    protected final void countdownSound(int seconds) {
        com.phuwmc.core.minigames.GameSounds sounds = minigames.sounds();
        if (seconds > 0 && sounds.ticksAt(seconds)) {
            for (Player p : online()) {
                sounds.countdown(p, seconds);
            }
        }
    }

    /** For /minigames debug: what the game knows about this player's hits (their kit and its damage, say). Empty = nothing to add. */
    public String debugOf(Player p) {
        return "";
    }

    /** Wool a player captured in this match (Capture the Wool; 0 in other games). */
    public int captures(UUID id) {
        return 0;
    }

    /** Extra match XP a player earned, as a share of what the match pays them (0.25 = a quarter more). */
    public double xpBonus(UUID id) {
        return 0;
    }

    /** Extra match coins a player earned, as a share of what the match pays them (1.0 = as much again). */
    public double coinBonus(UUID id) {
        return 0;
    }

    /** Coins on top for something a player did in this match (a flat amount, paid with the match's rewards). */
    public long bonusCoins(UUID id) {
        return 0;
    }

    /** Who stands on the podium, first place first; null = the winner, then whoever lasted longest. */
    public List<UUID> podiumOrder() {
        return null;
    }

    /** False = this player can't hurt that one (team mates). */
    public boolean mayHurt(Player victim, Player attacker) {
        return true;
    }

    /** A living player is about to take this damage (attacker may be null): a game can change it. */
    public void damaged(Player victim, Player attacker, org.bukkit.event.entity.EntityDamageEvent event) {
    }

    /** A living player moved to another block inside the arena while the match is running. */
    public void moved(Player p, Location to) {
    }

    /** A living player shot a bow. */
    public void shot(Player p, org.bukkit.event.entity.EntityShootBowEvent event) {
    }

    /** Something a living player shot hit a block or an entity. */
    public void projectileHit(Player shooter, org.bukkit.event.entity.ProjectileHitEvent event) {
    }
}
