package com.phuwmc.core.minigames;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaSnapshot;
import com.phuwmc.core.minigames.framework.GameInfo;
import com.phuwmc.core.minigames.framework.GameType;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The moving parts of the minigames module: waiting lobbies, running matches, sending
 * players in and out, and putting arenas back. Everything here runs on the server thread.
 */
final class Runtime {

    /** An arena's waiting lobby: who is waiting for a match in it, and the countdown once there are enough. */
    static final class Lobby {
        final String game;
        /** The arena this lobby's match will be played in. */
        final String arena;
        final Set<UUID> players = new LinkedHashSet<>();
        /** Seconds left, or -1 while there aren't enough players. */
        int countdown = -1;
        /** True while the only thing missing is a free arena. */
        boolean waitingForArena;
        /** A test (/game test): starts with one player after a short countdown, and its match counts for nothing. */
        boolean test;

        Lobby(String game, String arena) {
            this.game = game;
            this.arena = arena;
        }
    }

    private final MinigamesModule m;
    private final PHUWMCCore plugin;
    /** arena name (lower case) -> the lobby of players waiting to play in it. */
    private final Map<String, Lobby> lobbies = new LinkedHashMap<>();
    /** arena name (lower case) -> its match, from the start until the arena is restored. */
    private final Map<String, Match> matches = new LinkedHashMap<>();
    // Read by the chat event, which runs off the server thread.
    private final Map<UUID, Lobby> inLobby = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Match> inMatch = new java.util.concurrent.ConcurrentHashMap<>();
    /** So the console is told once, not at every join, that a game has no waiting lobby. */
    private final java.util.Set<String> noWaitingWarned = new java.util.HashSet<>();

    /** Staff watching a match unseen: not players of it. Value: the match, and whether vanish was already on. */
    private final Map<UUID, Object[]> watching = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, BukkitTask> resets = new HashMap<>();
    private final Map<UUID, Object[]> lastHit = new HashMap<>();

    Runtime(MinigamesModule m, PHUWMCCore plugin) {
        this.m = m;
        this.plugin = plugin;
    }

    Lobby lobbyOf(UUID id) {
        return inLobby.get(id);
    }

    Match matchOf(UUID id) {
        return inMatch.get(id);
    }

    /** The fullest waiting lobby of a game (each arena has its own), or null when nobody waits. */
    Lobby lobby(String game) {
        Lobby best = null;
        for (Lobby l : lobbies.values()) {
            if (l.game.equalsIgnoreCase(game) && !l.players.isEmpty() && (best == null || l.players.size() > best.players.size())) {
                best = l;
            }
        }
        return best;
    }

    Lobby lobbyIn(Arena a) {
        return lobbies.get(a.name().toLowerCase(Locale.ROOT));
    }

    /** Every lobby with someone in it. */
    List<Lobby> lobbies() {
        List<Lobby> out = new ArrayList<>();
        for (Lobby l : lobbies.values()) {
            if (!l.players.isEmpty()) {
                out.add(l);
            }
        }
        return out;
    }

    Match matchIn(Arena a) {
        return matches.get(a.name().toLowerCase(Locale.ROOT));
    }

    List<Match> matches() {
        return new ArrayList<>(matches.values());
    }

    /** What hangs and stands in arenas. */
    ArenaDecor decor;

    /** Whether this place is in an arena that has a match, or is being put back after one. */
    boolean inUse(Location at) {
        if (at.getWorld() == null || matches.isEmpty() && resets.isEmpty()) {
            return false;
        }
        for (Arena a : m.arenas().all()) {
            if (busy(a) && a.hasBounds() && a.contains(at.getWorld().getName(), at.getX(), at.getY(), at.getZ())) {
                return true;
            }
        }
        return false;
    }

    boolean busy(Arena a) {
        return matches.containsKey(a.name().toLowerCase(Locale.ROOT)) || resets.containsKey(a.name().toLowerCase(Locale.ROOT));
    }

    int waiting(String game) {
        if (PartyGames.ID.equals(game)) {
            return m.party().queue().size();
        }
        int n = 0;
        for (Lobby l : lobbies.values()) {
            if (l.game.equalsIgnoreCase(game)) {
                n += l.players.size();
            }
        }
        return n;
    }

    /** How many players a match in this arena holds. */
    private int capacity(Arena a, GameType type) {
        return a.capacity(type.requirements(), type.maxPlayers());
    }

    private List<Arena> readyArenas(String game) {
        List<Arena> out = new ArrayList<>();
        for (Arena a : m.arenas().of(game)) {
            if (ready(a)) {
                out.add(a);
            }
        }
        return out;
    }

    /** Quick join: the fullest lobby with a free place whose arena is free; else one whose arena is still in use. */
    private Arena pick(GameType type) {
        Arena best = null;
        int bestScore = -1;
        for (Arena a : readyArenas(type.id())) {
            Lobby l = lobbyIn(a);
            int n = l == null ? 0 : l.players.size();
            if (n >= capacity(a, type)) {
                continue;
            }
            int score = (busy(a) ? 0 : 1000) + n;
            if (score > bestScore) {
                best = a;
                bestScore = score;
            }
        }
        return best;
    }

    /**
     * For the arena menu: every arena of a game that can be played in, as name, state
     * (waiting, starting, full, playing, resetting), players, most players, seconds (the
     * countdown, or the time played) and how many more players are needed.
     */
    List<String[]> arenaStates(String game) {
        List<String[]> out = new ArrayList<>();
        GameType type = m.registry().get(game);
        GameInfo info = m.settings().games().get(game.toLowerCase(Locale.ROOT));
        if (type == null) {
            return out;
        }
        int min = info == null ? type.defaultMinPlayers() : info.minPlayers();
        for (Arena a : readyArenas(type.id())) {
            int cap = capacity(a, type);
            Match match = matchIn(a);
            Lobby l = lobbyIn(a);
            int queued = l == null ? 0 : l.players.size();
            if (match != null && (match.state() == MatchState.STARTING || match.state() == MatchState.RUNNING)) {
                out.add(new String[]{a.name(), "playing", String.valueOf(match.alive().size()), String.valueOf(match.names().size()),
                        String.valueOf(match.playedMs() / 1000), String.valueOf(queued)});
            } else if (busy(a)) {
                out.add(new String[]{a.name(), "resetting", "0", String.valueOf(cap), "0", String.valueOf(queued)});
            } else {
                String state = queued >= cap ? "full" : l != null && l.countdown >= 0 ? "starting" : "waiting";
                out.add(new String[]{a.name(), state, String.valueOf(queued), String.valueOf(cap),
                        String.valueOf(l == null ? -1 : l.countdown), String.valueOf(Math.max(0, min - queued))});
            }
        }
        return out;
    }

    /** Everyone in this game right now: waiting in its lobby, playing, or out but still watching their match. null = every game. */
    int inGame(String game) {
        int n = 0;
        for (Lobby l : inLobby.values()) {
            if (game == null || l.game.equals(game)) {
                n++;
            }
        }
        for (Match match : inMatch.values()) {
            if (game == null || match.game().id().equals(game)) {
                n++;
            }
        }
        return n;
    }

    int playing(String game) {
        int n = 0;
        for (Match match : matches.values()) {
            if (match.game().id().equals(game) && match.state() != MatchState.RESETTING) {
                n += match.alive().size();
            }
        }
        return n;
    }

    /** The ghost's compass: the players still in the match, as heads. A click flies the ghost to that player. */
    void openWatchMenu(Player p) {
        Match match = matchOf(p.getUniqueId());
        if (match == null || !match.isSpectator(p.getUniqueId()) || match.viewingRoom()) {
            return;
        }
        List<Player> playing = new ArrayList<>();
        for (UUID id : match.alive()) {
            Player each = Bukkit.getPlayer(id);
            if (each != null) {
                playing.add(each);
            }
        }
        playing.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        int rows = Math.max(1, Math.min(6, (playing.size() + 8) / 9));
        com.phuwmc.core.core.gui.Menu menu = new com.phuwmc.core.core.gui.Menu(p, rows,
                com.phuwmc.core.core.Text.parse("<dark_gray>Players in the game (" + playing.size() + ")"));
        int slot = 0;
        for (Player each : playing) {
            if (slot >= rows * 9) {
                break;
            }
            UUID id = each.getUniqueId();
            menu.set(slot++, com.phuwmc.core.core.gui.Items.head(id, each.getName(), "<white>" + com.phuwmc.core.core.Text.escape(each.getName()),
                    List.of("<gray>Click to fly to them"), net.kyori.adventure.text.minimessage.tag.resolver.TagResolver.empty()), (who, click) -> {
                who.closeInventory();
                Player to = Bukkit.getPlayer(id);
                Match now = matchOf(who.getUniqueId());
                if (to != null && now == match && match.isAlive(id) && match.isSpectator(who.getUniqueId())) {
                    who.teleportAsync(to.getLocation());
                }
            });
        }
        menu.open(p);
    }

    /** Whether this player is trying a game out on their own (/game test). */
    boolean testing(UUID id) {
        Lobby lobby = inLobby.get(id);
        Match match = inMatch.get(id);
        return lobby != null && lobby.test || match != null && testing.contains(match);
    }

    /** Whether this match was started with /game test. */
    boolean isTest(Match match) {
        return testing.contains(match);
    }

    Match watched(UUID id) {
        Object[] w = watching.get(id);
        return w == null ? null : (Match) w[0];
    }

    /** What this player's lobby or match shows for a scoreboard value. */
    String value(Player p, String key) {
        Lobby lobby = inLobby.get(p.getUniqueId());
        if (key.startsWith("party_") || lobby == m.party().lobby) {
            return m.party().value(p, key);
        }
        if (lobby != null) {
            GameType type = m.registry().get(lobby.game);
            GameInfo info = m.settings().games().get(lobby.game);
            int min = info == null ? type.defaultMinPlayers() : info.minPlayers();
            return switch (key) {
                case "game" -> info == null ? lobby.game : info.name();
                case "state" -> lobby.waitingForArena ? "Waiting for an arena" : lobby.countdown >= 0 ? "Starting" : "Waiting for players";
                case "waiting", "players" -> String.valueOf(lobby.players.size());
                case "arena" -> lobby.arena;
                case "max" -> {
                    Arena a = m.arenas().get(lobby.arena);
                    yield String.valueOf(a == null ? type.maxPlayers() : capacity(a, type));
                }
                case "min" -> String.valueOf(min);
                case "needed" -> String.valueOf(Math.max(0, min - lobby.players.size()));
                case "countdown" -> lobby.countdown >= 0 ? lobby.countdown + "s" : "-";
                default -> "";
            };
        }
        Match match = inMatch.get(p.getUniqueId());
        if (match == null) {
            match = watched(p.getUniqueId());
        }
        if (match == null) {
            return "";
        }
        String own = match.value(key, p);
        if (own != null) {
            return own;
        }
        GameInfo info = m.settings().games().get(match.game().id());
        long secs = match.playedMs() / 1000;
        return switch (key) {
            case "game" -> info == null ? match.game().id() : info.name();
            case "arena" -> match.arena().name();
            case "state" -> switch (match.state()) {
                case STARTING -> "Starting";
                case RUNNING -> "Playing";
                case ENDING -> "Game over";
                default -> "";
            };
            case "alive" -> String.valueOf(match.alive().size());
            case "players" -> String.valueOf(match.names().size());
            case "out" -> String.valueOf(match.names().size() - match.alive().size());
            case "spectators" -> String.valueOf(match.spectators().size());
            case "kills" -> String.valueOf(match.kills(p.getUniqueId()));
            case "time" -> String.format("%d:%02d", secs / 60, secs % 60);
            case "max" -> String.valueOf(match.game().maxPlayers());
            default -> "";
        };
    }

    void refreshBoard(Player p) {
        board(p);
    }

    /** Nano Games: a player waits in its lobby (the queue, or between two games of a session). */
    void hold(Player p, Lobby lobby) {
        lobby.players.add(p.getUniqueId());
        inLobby.put(p.getUniqueId(), lobby);
        board(p);
    }

    void unhold(UUID id, Lobby lobby) {
        lobby.players.remove(id);
        inLobby.remove(id, lobby);
    }

    /** Nano Games: a player of the session who came back watches the game being played until the next one. */
    void attach(Player p, Match match) {
        inMatch.put(p.getUniqueId(), match);
        match.spectate(p);
        board(p);
    }

    /** Nano Games: a session's player arrives while its game is being played: see {@link #enter}. */
    Match.Back enterParty(Player p, Match match, boolean late) {
        return enter(p, match, late);
    }

    /** Puts the lobby's or the game's scoreboard on a player, or gives them their normal one back. */
    private void board(Player p) {
        var hud = plugin.hud();
        if (hud == null || !hud.isEnabled()) {
            return;
        }
        Lobby lobby = inLobby.get(p.getUniqueId());
        Match match = lobby != null ? null : inMatch.get(p.getUniqueId());
        if (match == null && lobby == null) {
            match = watched(p.getUniqueId());
        }
        PartyGames party = m.party();
        if (lobby != null && lobby == party.lobby && !party.settings().lobbyLines().isEmpty()) {
            hud.override(p.getUniqueId(), "minigames-party-lobby", party.settings().lobbyTitle(), party.lobbyLines());
        } else if (match != null && party.owns(match) && party.member(p.getUniqueId()) && !party.boardLines(match.game()).isEmpty()) {
            // A session's game: the session's own lines, if party.yml has any, above the game's.
            List<String> title = match.game().scoreboardTitle().isEmpty() ? party.settings().lobbyTitle() : match.game().scoreboardTitle();
            hud.override(p.getUniqueId(), "minigames-party-" + match.game().id(), title, party.boardLines(match.game()));
        } else if (lobby != null && !m.settings().lobbyBoardLines().isEmpty()) {
            hud.override(p.getUniqueId(), "minigames-lobby", m.settings().lobbyBoardTitle(), m.settings().lobbyBoardLines());
        } else if (match != null && !match.game().scoreboardLines().isEmpty()) {
            hud.override(p.getUniqueId(), "minigames-" + match.game().id(), match.game().scoreboardTitle(), match.game().scoreboardLines());
        } else {
            hud.override(p.getUniqueId(), null, List.of(), List.of());
        }
    }

    // ---- Staff watching, unseen -----------------------------------------------------------------

    /** Puts a staff member in a match as a hidden observer: vanished, flying, not part of the game. */
    boolean watch(Player staff, Match match) {
        if (inLobby.containsKey(staff.getUniqueId()) || inMatch.containsKey(staff.getUniqueId())) {
            plugin.messages().send(staff, "minigames.already-in");
            return false;
        }
        if (match.state() == MatchState.RESETTING) {
            return false;
        }
        Object[] before = watching.get(staff.getUniqueId());
        boolean wasVanished = before != null ? (boolean) before[1] : plugin.isVanished(staff);
        if (before == null && !m.sessions().begin(staff)) {
            plugin.messages().send(staff, "minigames.save-failed");
            return false;
        }
        var moderation = plugin.moderation();
        if (!plugin.isVanished(staff) && moderation != null && moderation.isEnabled()) {
            moderation.vanish().set(staff, true);
        }
        watching.put(staff.getUniqueId(), new Object[]{match, wasVanished});
        com.phuwmc.core.minigames.framework.Sessions.clean(staff);
        staff.setGameMode(org.bukkit.GameMode.SPECTATOR);
        m.move(staff, match.centre());
        board(staff);
        plugin.messages().send(staff, "minigames.watching", Placeholder.unparsed("arena", match.arena().name()));
        plugin.getLogger().info("[Minigames] " + staff.getName() + " is watching the match in " + match.arena().name() + " (vanished).");
        return true;
    }

    private boolean unwatch(Player staff) {
        return unwatch(staff, null);
    }

    private boolean unwatch(Player staff, org.bukkit.Location to) {
        Object[] w = watching.remove(staff.getUniqueId());
        if (w == null) {
            return false;
        }
        sendHome(staff, to);
        var moderation = plugin.moderation();
        if (!(boolean) w[1] && moderation != null && moderation.isEnabled() && plugin.isVanished(staff)) {
            moderation.vanish().set(staff, false); // vanish goes back to how it was before watching
        }
        return true;
    }

    // ---- Hits (for kill credit when someone is knocked into the void) ---------------------------

    void hit(Player victim, Player attacker) {
        lastHit.put(victim.getUniqueId(), new Object[]{attacker.getUniqueId(), System.currentTimeMillis()});
    }

    Player lastAttacker(Player victim) {
        return lastAttacker(victim, 12_000L);
    }

    Player lastAttacker(Player victim, long withinMs) {
        Object[] h = lastHit.get(victim.getUniqueId());
        if (h == null || System.currentTimeMillis() - (long) h[1] > withinMs) {
            return null;
        }
        return Bukkit.getPlayer((UUID) h[0]);
    }

    // ---- Arenas ready for a match ---------------------------------------------------------------

    File snapshotFile(Arena a) {
        return new File(m.folder(), "arenas/" + a.name() + ".blocks");
    }

    private File dirtyFile(Arena a) {
        return new File(m.folder(), "arenas/" + a.name() + ".dirty");
    }

    boolean ready(Arena a) {
        // An arena that was changed and not saved is not played in: the match would put the old blocks back.
        return a.enabled() && m.problemsOf(a).isEmpty() && snapshotFits(a) && (m.tools() == null || !m.tools().unsaved(a));
    }

    boolean anyReady(String game) {
        for (Arena a : m.arenas().of(game)) {
            if (ready(a)) {
                return true;
            }
        }
        return false;
    }

    /** arena name -> the saved copy and box last looked at, and whether they fitted (so it isn't read from disk each time). */
    private final Map<String, Object[]> fitChecked = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * True when the arena has a saved copy that is for the box it has now. An arena whose copy doesn't
     * fit (a corner was moved after saving) could be played in but not put back afterwards, so it
     * doesn't count as ready until it is saved again.
     */
    boolean snapshotFits(Arena a) {
        File f = snapshotFile(a);
        if (!f.isFile() || !a.hasBounds()) {
            return false;
        }
        String stamp = f.lastModified() + ":" + f.length() + ":" + a.world() + ":" + a.minX() + "," + a.minY() + "," + a.minZ() + ","
                + a.maxX() + "," + a.maxY() + "," + a.maxZ();
        String key = a.name().toLowerCase(Locale.ROOT);
        Object[] known = fitChecked.get(key);
        if (known != null && known[0].equals(stamp)) {
            return (boolean) known[1];
        }
        boolean fits = ArenaSnapshot.fits(f, a);
        fitChecked.put(key, new Object[]{stamp, fits});
        return fits;
    }

    /** Admins who are online are told in chat as well as the console: a problem with an arena needs one of them. */
    private void tellAdmins(String text) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(MinigamesModule.ADMIN)) {
                plugin.messages().sendText(p, "error", com.phuwmc.core.core.Text.escape(text) + " <dark_gray>(only admins see this)");
            }
        }
    }

    /** Saves the arena's blocks as they are now: what it is restored to after every match. */
    ArenaSnapshot capture(Arena a) throws IOException {
        World w = Bukkit.getWorld(a.world());
        if (w == null || !a.hasBounds()) {
            throw new IOException("the arena's world or box isn't set");
        }
        ArenaSnapshot.Builder b = new ArenaSnapshot.Builder(a.world(), a.minX(), a.minY(), a.minZ(),
                a.maxX() - a.minX() + 1, a.maxY() - a.minY() + 1, a.maxZ() - a.minZ() + 1);
        Map<BlockData, String> text = new HashMap<>();
        int minY = Math.max(a.minY(), w.getMinHeight()), maxY = Math.min(a.maxY(), w.getMaxHeight() - 1);
        for (int cx = a.minX() >> 4; cx <= a.maxX() >> 4; cx++) {
            for (int cz = a.minZ() >> 4; cz <= a.maxZ() >> 4; cz++) {
                ChunkSnapshot chunk = w.getChunkAt(cx, cz).getChunkSnapshot(false, false, false);
                for (int x = Math.max(a.minX(), cx << 4); x <= Math.min(a.maxX(), (cx << 4) + 15); x++) {
                    for (int z = Math.max(a.minZ(), cz << 4); z <= Math.min(a.maxZ(), (cz << 4) + 15); z++) {
                        for (int y = a.minY(); y <= a.maxY(); y++) {
                            String s = "minecraft:air";
                            if (y >= minY && y <= maxY) {
                                BlockData d = chunk.getBlockData(x & 15, y, z & 15);
                                s = text.computeIfAbsent(d, BlockData::getAsString);
                            }
                            b.set(x, y, z, s);
                        }
                    }
                }
            }
        }
        ArenaSnapshot snapshot = b.build();
        snapshot.write(snapshotFile(a));
        return snapshot;
    }

    // ---- Joining and leaving --------------------------------------------------------------------

    /** Joins a game the way an NPC or the games menu does: see {@link #join(Player, String, String, boolean, boolean)}. */
    boolean join(Player p, String gameId) {
        return join(p, gameId, null, false, false);
    }

    /**
     * Puts a player in the waiting lobby of one of a game's arenas. Returns false (and tells
     * them why) when they can't join.
     *
     * @param arenaName the arena they chose, or null: with one arena they go straight in, with
     *                  several they get the arena menu (or, with {@code quick}, the best one)
     * @param quick     no menu: the fullest lobby that still has a place
     * @param queue     for a chosen arena with a game in progress: wait for its next game rather than watch this one
     */
    boolean join(Player p, String gameId, String arenaName, boolean quick, boolean queue) {
        // Games are only played as part of a Nano Games session: every way of joining one leads to its queue.
        if (m.party().funnels(p)) {
            return m.party().join(p);
        }
        return joinSingle(p, gameId, arenaName, quick, queue);
    }

    /** Matches started with /game test: no statistics, coins or rewards are recorded for them. */
    private final Set<Match> testing = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /**
     * /game test: one game in one arena, started after a few seconds with whoever is in its lobby (one
     * player is enough), and nothing it does is recorded: no coins, statistics, stars or bets.
     */
    boolean joinTest(Player p, String gameId, String arenaName) {
        if (!joinSingle(p, gameId, arenaName, true, false)) {
            return false;
        }
        testing.retainAll(matches.values());
        Lobby lobby = inLobby.get(p.getUniqueId());
        if (lobby != null) {
            lobby.test = true;
            plugin.messages().send(p, "minigames.test-lobby", Placeholder.unparsed("seconds", String.valueOf(TEST_COUNTDOWN)));
        }
        return true;
    }

    /** Long enough for an alt to run /game test too and land in the same lobby. */
    private static final int TEST_COUNTDOWN = 10;

    /** One game on its own, in its own lobby: only for an admin trying an arena (/game test), and the automated tests. */
    boolean joinSingle(Player p, String gameId, String arenaName, boolean quick, boolean queue) {
        GameInfo info = m.settings().games().get(gameId.toLowerCase(Locale.ROOT));
        GameType type = m.registry().get(gameId);
        if (info == null && type == null) {
            plugin.messages().send(p, "minigames.unknown-game", Placeholder.unparsed("game", gameId));
            return false;
        }
        if (type == null) {
            plugin.messages().send(p, "minigames.coming-soon", Placeholder.parsed("game", info.name()));
            return false;
        }
        if (info == null || !info.enabled()) {
            plugin.messages().send(p, "minigames.disabled", Placeholder.parsed("game", info == null ? type.id() : info.name()));
            return false;
        }
        if (inLobby.containsKey(p.getUniqueId()) || inMatch.containsKey(p.getUniqueId()) || watching.containsKey(p.getUniqueId())) {
            plugin.messages().send(p, "minigames.already-in");
            return false;
        }
        // A match of this game they played in and left: back to it (as a player, or watching if they were out).
        Match theirs = playedIn(p.getUniqueId(), type.id());
        if (theirs != null) {
            return enterSaved(p, theirs, false);
        }
        List<Arena> ready = readyArenas(type.id());
        if (ready.isEmpty()) {
            plugin.messages().send(p, "minigames.no-arena", Placeholder.parsed("game", info.name()));
            return false;
        }
        Arena arena;
        if (arenaName == null) {
            // Several arenas: the player chooses. One arena (or no menus on this server): straight in.
            if (!quick && ready.size() > 1 && plugin.menus() != null && plugin.menus().isEnabled()
                    && plugin.menus().open(p, "arenas-" + type.id())) {
                return true;
            }
            // A match being played that has room: straight in, rather than waiting for the next one.
            if (!queue && m.settings().rejoin().lateJoin() && m.settings().rejoin().lateJoinPlaysNow()) {
                for (Arena a : ready) {
                    Match running = matchIn(a);
                    if (running != null && (running.state() == MatchState.STARTING || running.state() == MatchState.RUNNING)
                            && !m.party().owns(running) && running.canTakeLate(p)) {
                        return enterSaved(p, running, true);
                    }
                }
            }
            arena = pick(type);
            if (arena == null) {
                plugin.messages().send(p, "minigames.full", Placeholder.parsed("game", info.name()));
                return false;
            }
        } else {
            arena = m.arenas().get(arenaName);
            if (arena == null || !type.id().equalsIgnoreCase(arena.game()) || !ready(arena)) {
                plugin.messages().send(p, "minigames.arena-unavailable", Placeholder.unparsed("arena", arenaName),
                        Placeholder.parsed("game", info.name()));
                return false;
            }
            Match running = matchIn(arena);
            if (!queue && running != null && (running.state() == MatchState.STARTING || running.state() == MatchState.RUNNING)) {
                // Joins it if the game has room for one more now; otherwise watches it.
                return m.settings().rejoin().lateJoin() && m.settings().rejoin().lateJoinPlaysNow() && !m.party().owns(running) && running.canTakeLate(p)
                        ? enterSaved(p, running, true) : spectate(p, running);
            }
            if (!queue && busy(arena)) {
                plugin.messages().send(p, "minigames.arena-resetting", Placeholder.unparsed("arena", arena.name()));
                return false;
            }
        }
        int capacity = capacity(arena, type);
        Lobby lobby = lobbies.computeIfAbsent(arena.name().toLowerCase(Locale.ROOT), k -> new Lobby(type.id(), arena.name()));
        if (lobby.players.size() >= capacity) {
            plugin.messages().send(p, "minigames.full", Placeholder.parsed("game", info.name()));
            return false;
        }
        if (!m.sessions().begin(p)) {
            plugin.messages().send(p, "minigames.save-failed");
            return false;
        }
        lobby.players.add(p.getUniqueId());
        inLobby.put(p.getUniqueId(), lobby);
        m.podium().forget(p.getUniqueId());
        board(p);
        // A game played on its own (an admin trying an arena) waits in its own lobby if one was set,
        // otherwise in the Nano Games lobby.
        Pos own = m.waitingPlace(type.id());
        Pos waiting = own != null ? own : m.waitingPlace(PartyGames.ID);
        Location to = waiting == null ? null : waiting.location();
        // Without a waiting lobby (or with one in a world that isn't loaded) players wait at the hub.
        // That looks like "nothing happened", so say why, to the console and to an admin who joins.
        if (to == null) {
            String why = waiting == null
                    ? "There is no waiting lobby yet. Stand where players should wait and run /minigames setwaiting."
                    : "The waiting lobby of " + type.id() + " is in the world \"" + waiting.world() + "\", which is not loaded.";
            if (noWaitingWarned.add(type.id() + ":" + (waiting == null))) {
                plugin.getLogger().warning("[Minigames] " + why + " Players wait at the hub until then.");
            }
            if (p.hasPermission(MinigamesModule.ADMIN)) {
                plugin.messages().sendText(p, "info", "<gray>" + com.phuwmc.core.core.Text.escape(why) + " <dark_gray>(only admins see this)");
            }
        } else {
            noWaitingWarned.clear();
        }
        m.moveBack(p, to != null ? to : m.hubFor(p));
        for (UUID id : lobby.players) {
            Player other = Bukkit.getPlayer(id);
            if (other != null) {
                plugin.messages().send(other, "minigames.joined", Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("rank", rankName(p)),
                        Placeholder.parsed("game", info.name()), Placeholder.unparsed("count", String.valueOf(lobby.players.size())),
                        Placeholder.unparsed("max", String.valueOf(capacity)),
                        Placeholder.unparsed("arena", arena.name()),
                        Placeholder.unparsed("min", String.valueOf(info.minPlayers())));
            }
        }
        return true;
    }

    /** A match of this game (any, when game is null) that this player played in and that is still being played. */
    Match playedIn(UUID id, String game) {
        for (Match match : matches.values()) {
            if (match.playedIn(id) && (game == null || match.game().id().equalsIgnoreCase(game))) {
                return match;
            }
        }
        return null;
    }

    /** A player has just joined the server: one who dropped out of a match alive goes straight back into it. */
    void returning(Player p) {
        UUID id = p.getUniqueId();
        if (!p.isOnline() || inLobby.containsKey(id) || inMatch.containsKey(id) || watching.containsKey(id)) {
            return;
        }
        Match match = playedIn(id, null);
        if (match != null && !m.party().owns(match) && match.canComeBackAlive(id)) {
            enterSaved(p, match, false);
        }
    }

    /** {@link #enter} for a player whose things haven't been saved yet. */
    private boolean enterSaved(Player p, Match match, boolean late) {
        if (!m.sessions().begin(p)) {
            plugin.messages().send(p, "minigames.save-failed");
            return false;
        }
        if (enter(p, match, late) == Match.Back.NONE) {
            sendHome(p); // it ended just now: their things back
            return false;
        }
        return true;
    }

    /**
     * Puts a player (their own things already saved) into a match being played. One who played in it is put
     * back as they were: playing if they left alive, watching if they were out. Someone new joins it as a
     * player when {@code late} and the game has room now, or watches it. Never two entries for one player.
     */
    Match.Back enter(Player p, Match match, boolean late) {
        UUID id = p.getUniqueId();
        if (inMatch.get(id) == match && match.has(id)) {
            return match.isAlive(id) ? Match.Back.PLAYING : Match.Back.WATCHING;
        }
        if (match.state() != MatchState.STARTING && match.state() != MatchState.RUNNING) {
            return Match.Back.NONE;
        }
        inMatch.put(id, match);
        m.podium().forget(id);
        Match.Back back;
        String arena = match.arena().name();
        if (match.playedIn(id)) {
            back = match.rejoin(p);
            if (back == Match.Back.PLAYING) {
                plugin.messages().send(p, "minigames.rejoined", Placeholder.unparsed("arena", arena));
                tellOthers(match, p, "minigames.player-rejoined");
            } else {
                plugin.messages().send(p, "minigames.rejoined-watching", Placeholder.unparsed("arena", arena));
            }
        } else if (late && m.settings().rejoin().lateJoin() && m.settings().rejoin().lateJoinPlaysNow() && match.joinLate(p)) {
            back = Match.Back.PLAYING;
            plugin.messages().send(p, "minigames.joined-late", Placeholder.unparsed("arena", arena));
            tellOthers(match, p, "minigames.player-joined-late");
        } else {
            match.spectate(p);
            back = Match.Back.WATCHING;
            plugin.messages().send(p, "minigames.spectating", Placeholder.unparsed("arena", arena));
        }
        board(p);
        return back;
    }

    private void tellOthers(Match match, Player p, String key) {
        for (Player other : match.online()) {
            if (other != p) {
                plugin.messages().send(other, key, Placeholder.unparsed("player", p.getName()));
            }
        }
    }

    /**
     * A player watches a match they are not part of (from the arena menu): a spectator like
     * the players who are out, seen by other spectators, unseen by the living, with no
     * statistics or rewards. /leave gives back what they had and takes them to the hub.
     */
    boolean spectate(Player p, Match match) {
        if (inLobby.containsKey(p.getUniqueId()) || inMatch.containsKey(p.getUniqueId()) || watching.containsKey(p.getUniqueId())) {
            plugin.messages().send(p, "minigames.already-in");
            return false;
        }
        if (match.state() != MatchState.STARTING && match.state() != MatchState.RUNNING) {
            plugin.messages().send(p, "minigames.arena-resetting", Placeholder.unparsed("arena", match.arena().name()));
            return false;
        }
        if (match.playedIn(p.getUniqueId())) {
            return enterSaved(p, match, false); // their own match: back in it, as they were
        }
        if (!m.sessions().begin(p)) {
            plugin.messages().send(p, "minigames.save-failed");
            return false;
        }
        inMatch.put(p.getUniqueId(), match);
        m.podium().forget(p.getUniqueId());
        match.spectate(p);
        board(p);
        plugin.messages().send(p, "minigames.spectating", Placeholder.unparsed("arena", match.arena().name()));
        return true;
    }

    /** Takes a player out of whatever they are in, gives their things back and sends them to the hub. */
    boolean leave(Player p, boolean tell) {
        return leave(p, tell, false);
    }

    /**
     * As above. {@code movingOn}: they go to another server right after this, so they are not taken to this server's hub
     * first. Someone in the queue stays where they stand; someone in an arena waits in the waiting lobby, out of the match.
     */
    boolean leave(Player p, boolean tell, boolean movingOn) {
        boolean queued = inLobby.containsKey(p.getUniqueId()) && !watching.containsKey(p.getUniqueId());
        org.bukkit.Location to = !movingOn ? null : queued ? p.getLocation() : m.waitingSpot();
        if (unwatch(p, to)) {
            if (tell) {
                plugin.messages().send(p, "minigames.stopped-watching");
            }
            return true;
        }
        Lobby lobby = inLobby.remove(p.getUniqueId());
        Match match = inMatch.remove(p.getUniqueId());
        if (lobby == null && match == null) {
            return false;
        }
        if (lobby != null) {
            lobby.players.remove(p.getUniqueId());
            for (UUID id : lobby.players) {
                Player other = Bukkit.getPlayer(id);
                if (other != null) {
                    plugin.messages().send(other, "minigames.left", Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("rank", rankName(p)),
                            Placeholder.unparsed("count", String.valueOf(lobby.players.size())));
                }
            }
        }
        if (match != null) {
            match.remove(p);
        }
        if (movingOn && queued) {
            giveBack(p); // no teleport at all
            syncInventory(p);
        } else {
            sendHome(p, to);
        }
        if (tell) {
            plugin.messages().send(p, "minigames.you-left");
        }
        m.party().left(p);
        return true;
    }

    /** The player went offline: out of the lobby or match. Their saved things stay on disk for their next join. */
    void quit(Player p) {
        Lobby lobby = inLobby.remove(p.getUniqueId());
        if (lobby != null) {
            lobby.players.remove(p.getUniqueId());
        }
        Match match = inMatch.remove(p.getUniqueId());
        if (match != null) {
            match.remove(p);
        }
        m.party().left(p);
        lastHit.remove(p.getUniqueId());
        Object[] w = watching.remove(p.getUniqueId());
        var moderation = plugin.moderation();
        if (w != null && !(boolean) w[1] && moderation != null && moderation.isEnabled() && plugin.isVanished(p)) {
            moderation.vanish().set(p, false);
        }
        if (plugin.hud() != null) {
            plugin.hud().override(p.getUniqueId(), null, List.of(), List.of());
        }
    }

    /** Gives back what the player had before the game and takes them to the hub. */
    void sendHome(Player p) {
        sendHome(p, null);
    }

    /** As above, but to this place (a game's results area) when there is one. */
    void sendHome(Player p, org.bukkit.Location to) {
        if (!p.isOnline()) {
            return;
        }
        giveBack(p);
        m.moveBack(p, to != null ? to : m.hubFor(p)).thenRun(() -> syncInventory(p));
    }

    private void syncInventory(Player p) {
        if (p.isOnline() && plugin.inventories() != null && plugin.inventories().isEnabled()) {
            plugin.inventories().sync(p);
        }
    }

    /** What the player had before the game, without moving them. */
    private void giveBack(Player p) {
        m.sessions().end(p);
        if (plugin.hud() != null) {
            plugin.hud().override(p.getUniqueId(), null, List.of(), List.of());
        }
        p.resetPlayerTime(); // back to the world's time of day after a night game
        com.phuwmc.core.minigames.framework.Locator.show(p);
        com.phuwmc.core.minigames.framework.Sessions.unghost(p); // no longer watching as a ghost
        p.setFallDistance(0f);
    }

    // ---- Once a second --------------------------------------------------------------------------

    void tick() {
        for (Lobby lobby : lobbies.values()) {
            tick(lobby);
        }
        for (Match match : new ArrayList<>(matches.values())) {
            if (match.state() != MatchState.RESETTING) {
                match.tick();
            }
        }
        // Staff who are watching stay in spectator mode too (a world change on the way in can reset it).
        for (UUID id : watching.keySet()) {
            Player staff = Bukkit.getPlayer(id);
            Match match = watched(id);
            if (staff != null && match != null && match.state() != MatchState.RESETTING
                    && staff.getGameMode() != org.bukkit.GameMode.SPECTATOR) {
                staff.setGameMode(org.bukkit.GameMode.SPECTATOR);
            }
        }
        m.party().tick();
    }

    private void tick(Lobby lobby) {
        GameType type = m.registry().get(lobby.game);
        GameInfo info = m.settings().games().get(lobby.game);
        lobby.players.removeIf(id -> Bukkit.getPlayer(id) == null);
        if (lobby.players.isEmpty()) {
            lobby.countdown = -1;
            lobby.waitingForArena = false;
            return;
        }
        Arena arena = m.arenas().get(lobby.arena);
        if (type == null || arena == null || !ready(arena)) {
            // The arena was switched off or deleted while they waited: everyone goes back with what they had.
            for (UUID id : new ArrayList<>(lobby.players)) {
                Player p = Bukkit.getPlayer(id);
                lobby.players.remove(id);
                inLobby.remove(id);
                if (p != null) {
                    sendHome(p);
                    plugin.messages().send(p, "minigames.arena-unavailable", Placeholder.unparsed("arena", lobby.arena),
                            Placeholder.parsed("game", info == null ? lobby.game : info.name()));
                }
            }
            lobby.countdown = -1;
            return;
        }
        int capacity = capacity(arena, type);
        int n = lobby.players.size();
        int min = lobby.test ? 1 : info == null ? type.defaultMinPlayers() : info.minPlayers();
        if (n < min) {
            if (lobby.countdown >= 0) {
                lobby.countdown = -1;
                tell(lobby, "minigames.countdown-cancelled", Placeholder.unparsed("min", String.valueOf(min)));
            }
            lobby.waitingForArena = false;
            return;
        }
        if (lobby.countdown < 0) {
            lobby.countdown = lobby.test ? Math.min(TEST_COUNTDOWN, m.settings().lobbyCountdown()) : m.settings().lobbyCountdown();
            tell(lobby, "minigames.countdown-started", Placeholder.unparsed("seconds", String.valueOf(lobby.countdown)));
            tick(lobby, lobby.countdown);
        }
        if (n >= capacity && lobby.countdown > m.settings().fullCountdown()) {
            lobby.countdown = m.settings().fullCountdown();
            tell(lobby, "minigames.countdown-full", Placeholder.unparsed("seconds", String.valueOf(lobby.countdown)));
            tick(lobby, lobby.countdown);
        }
        if (lobby.countdown > 0) {
            lobby.countdown--;
            tick(lobby, lobby.countdown);
            if (lobby.countdown > 0 && (lobby.countdown <= 5 || lobby.countdown % 10 == 0)) {
                tell(lobby, "minigames.countdown", Placeholder.unparsed("seconds", String.valueOf(lobby.countdown)));
            }
        }
        if (lobby.countdown == 0) {
            start(lobby);
        }
    }

    /** The countdown sound for everyone waiting, when this many seconds is one of minigames.yml's sounds.countdown-at. */
    private void tick(Lobby lobby, int seconds) {
        GameInfo info = m.settings().games().get(lobby.game);
        for (UUID id : lobby.players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                com.phuwmc.core.core.Moments.timer(p, "session.starting", seconds, com.phuwmc.core.core.Moments.raw("game", info == null ? lobby.game : info.name()));
            }
        }
        GameSounds sounds = m.sounds();
        if (!sounds.ticksAt(seconds)) {
            return;
        }
        for (UUID id : lobby.players) {
            sounds.countdown(Bukkit.getPlayer(id), seconds);
        }
    }

    private void tell(Lobby lobby, String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... tags) {
        for (UUID id : lobby.players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                plugin.messages().send(p, key, tags);
            }
        }
    }

    /** The countdown is over: take a free arena and move the lobby's players into a match. */
    void start(Lobby lobby) {
        GameType type = m.registry().get(lobby.game);
        Arena arena = m.arenas().get(lobby.arena);
        if (type == null || arena == null || !ready(arena)) {
            return; // the lobby's own tick sends its players home
        }
        if (busy(arena)) {
            if (!lobby.waitingForArena) {
                lobby.waitingForArena = true;
                tell(lobby, "minigames.waiting-for-arena");
            }
            return; // tried again next second
        }
        lobby.waitingForArena = false;
        lobby.countdown = -1;
        int capacity = arena.capacity(type.requirements(), type.maxPlayers());
        List<Player> players = new ArrayList<>();
        for (UUID id : new ArrayList<>(lobby.players)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && players.size() < capacity) {
                players.add(p);
                lobby.players.remove(id);
                inLobby.remove(id);
            }
        }
        if (players.isEmpty()) {
            return;
        }
        boolean test = lobby.test;
        lobby.test = false;
        Match match = startMatch(type, arena, players);
        if (test && match != null) {
            testing.add(match);
        }
    }

    /** A match of this game in this arena (ready and not in use) with these players, who are in no lobby or match. */
    Match startMatch(GameType type, Arena arena, List<Player> players) {
        World w = Bukkit.getWorld(arena.world());
        for (int cx = arena.minX() >> 4; cx <= arena.maxX() >> 4; cx++) {
            for (int cz = arena.minZ() >> 4; cz <= arena.maxZ() >> 4; cz++) {
                w.addPluginChunkTicket(cx, cz, plugin);
            }
        }
        try {
            dirtyFile(arena).createNewFile();
        } catch (IOException e) {
            plugin.getLogger().warning("[Minigames] Could not mark " + arena.name() + " as in use: " + e.getMessage());
        }
        Match match = type.createMatch(m, arena);
        matches.put(arena.name().toLowerCase(Locale.ROOT), match);
        for (Player p : players) {
            inMatch.put(p.getUniqueId(), match);
            board(p);
        }
        plugin.getLogger().info("[Minigames] " + type.id() + " match started in " + arena.name() + " with " + players.size() + " player(s).");
        match.begin(players);
        return match;
    }

    private void show(Match match) {
        var piece = match.winningBuild();
        if (piece != null && plugin.showcase() != null) {
            plugin.showcase().won(piece);
        }
    }

    /** A match has a result. Statistics and rewards hook in here. */
    void finished(Match match) {
        plugin.getLogger().info("[Minigames] " + match.game().id() + " match in " + match.arena().name() + " ended: "
                + (match.winner() == null ? "no winner" : match.names().get(match.winner()) + " won") + " after "
                + match.playedMs() / 1000 + "s.");
        PartyGames party = m.party();
        if (party.discards(match)) {
            return; // an admin skipped or stopped a session's game: it never counted
        }
        if (testing.remove(match)) {
            // A test: played like the real thing, recorded nowhere.
            plugin.getLogger().info("[Minigames] That was a test game (/game test): nothing was recorded.");
            for (Player p : match.online()) {
                plugin.messages().send(p, "minigames.test-ended");
            }
            show(match); // the build that won does go to the lobby, so an admin can see that work
            return;
        }
        // A session pays once, at its end; its games still count in everyone's statistics.
        m.results().record(match, !party.owns(match) || party.paysPerGame());
        party.finished(match);
        // A build that won goes to the showcase in the lobby.
        show(match);
        // The winners' win effects (cosmetics), where they stand, before the podium.
        var cosmetics = plugin.cosmetics();
        if (cosmetics != null && cosmetics.isEnabled()) {
            for (Player p : match.online()) {
                if (match.won(p.getUniqueId())) {
                    cosmetics.celebrate(p);
                }
            }
        }
    }

    /** The end screen is over: players go home and the arena is put back. */
    void close(Match match) {
        if (m.party().owns(match)) {
            closeForParty(match);
            return;
        }
        // With a results area the players still here go there, and the first three are stood on its pedestals.
        org.bukkit.Location results = match.winner() == null ? null : m.podium().arrival(match.game().id());
        if (results != null) {
            m.podium().show(match);
        }
        List<UUID> brought = new ArrayList<>(), winners = new ArrayList<>();
        for (Player p : match.online()) {
            inMatch.remove(p.getUniqueId());
            sendHome(p, results);
            brought.add(p.getUniqueId());
            if (match.won(p.getUniqueId())) {
                winners.add(p.getUniqueId());
            }
        }
        if (results != null) {
            m.podium().returnLater(brought, results);
            // The winners' win effects play again here, where everyone now is.
            m.podium().celebrateLater(winners, results);
        }
        inMatch.values().removeIf(x -> x == match);
        for (UUID id : new ArrayList<>(watching.keySet())) {
            Player staff = Bukkit.getPlayer(id);
            if (watched(id) == match && staff != null) {
                unwatch(staff);
                plugin.messages().send(staff, "minigames.stopped-watching");
            }
        }
        match.resetting();
        reset(match.arena(), null);
    }

    /**
     * A Nano Games session's match is over: no podium and no trip to the hub. The session's
     * players stay together and are handed back to it (it moves them into the next game, or to
     * its lobby); anyone else who was watching goes home. The arena is put back in the background.
     */
    private void closeForParty(Match match) {
        List<Player> carried = new ArrayList<>();
        for (Player p : match.online()) {
            inMatch.remove(p.getUniqueId());
            if (m.party().member(p.getUniqueId())) {
                com.phuwmc.core.minigames.framework.Sessions.unghost(p); // out in this game: themselves again for the next
                carried.add(p);
            } else {
                sendHome(p);
            }
        }
        inMatch.values().removeIf(x -> x == match);
        for (UUID id : new ArrayList<>(watching.keySet())) {
            Player staff = Bukkit.getPlayer(id);
            if (watched(id) == match && staff != null) {
                unwatch(staff);
                plugin.messages().send(staff, "minigames.stopped-watching");
            }
        }
        match.resetting();
        reset(match.arena(), null);
        m.party().closed(match, carried);
    }

    /** An admin stops a match: no winner, everyone home. */
    void stop(Match match) {
        if (match.state() == MatchState.STARTING || match.state() == MatchState.RUNNING) {
            match.finish(null);
        }
    }

    // ---- Putting an arena back ------------------------------------------------------------------

    /**
     * Restores the arena to its saved blocks, a slice per tick so the server keeps running
     * smoothly: entities and dropped items in the box go first (but not what an admin hung up, ArenaDecor), then every block that
     * differs from the snapshot is set back (without block updates, so water and sand stay put).
     */
    void reset(Arena arena, Runnable whenDone) {
        if (m.tools() != null) {
            m.tools().saved(arena); // the world is about to be the saved blocks again
        }
        String key = arena.name().toLowerCase(Locale.ROOT);
        if (resets.containsKey(key)) {
            return;
        }
        World w = arena.world() == null ? null : Bukkit.getWorld(arena.world());
        ArenaSnapshot snapshot;
        try {
            snapshot = ArenaSnapshot.read(snapshotFile(arena));
        } catch (IOException e) {
            String why = arena.name() + " could not be restored (" + e.getMessage()
                    + "). It is switched off until an admin checks it and runs /minigames save " + arena.name() + ".";
            plugin.getLogger().warning("[Minigames] " + why);
            tellAdmins(why);
            arena.enabled(false);
            try {
                m.arenas().save(arena);
            } catch (IOException ignored) {
                // it stays busy-free but disabled in memory
            }
            matches.remove(key);
            return;
        }
        if (w == null || !snapshot.matches(arena)) {
            String why = arena.name() + "'s saved blocks don't fit its box any more; run /minigames save "
                    + arena.name() + ". It is switched off until then.";
            plugin.getLogger().warning("[Minigames] " + why);
            tellAdmins(why);
            arena.enabled(false);
            matches.remove(key);
            return;
        }
        for (int cx = arena.minX() >> 4; cx <= arena.maxX() >> 4; cx++) {
            for (int cz = arena.minZ() >> 4; cz <= arena.maxZ() >> 4; cz++) {
                w.addPluginChunkTicket(cx, cz, plugin);
                for (Entity e : w.getChunkAt(cx, cz).getEntities()) {
                    Location l = e.getLocation();
                    if (!(e instanceof Player) && !decor.stays(e) && arena.contains(w.getName(), l.getX(), l.getY(), l.getZ())) {
                        e.remove();
                    }
                }
            }
        }
        BlockData[] palette = new BlockData[snapshot.palette().size()];
        long began = System.currentTimeMillis();
        int[] cursor = {arena.minX(), arena.minZ(), 0, 0}; // x, z, changed, passes
        int minY = Math.max(arena.minY(), w.getMinHeight()), maxY = Math.min(arena.maxY(), w.getMaxHeight() - 1);
        BukkitTask[] task = new BukkitTask[1];
        task[0] = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            int budget = m.settings().resetBlocksPerTick();
            while (budget > 0 && cursor[0] <= arena.maxX()) {
                int x = cursor[0], z = cursor[1];
                for (int y = minY; y <= maxY; y++) {
                    int id = snapshot.idAt(x, y, z);
                    BlockData want = palette[id];
                    if (want == null) {
                        want = palette[id] = Bukkit.createBlockData(snapshot.palette().get(id));
                    }
                    Block b = w.getBlockAt(x, y, z);
                    if (!b.getBlockData().equals(want)) {
                        b.setBlockData(want, false);
                        cursor[2]++;
                    }
                }
                budget -= maxY - minY + 1;
                if (++cursor[1] > arena.maxZ()) {
                    cursor[1] = arena.minZ();
                    cursor[0]++;
                }
            }
            if (cursor[0] > arena.maxX()) {
                // Items that popped off while blocks were being set back.
                for (int cx = arena.minX() >> 4; cx <= arena.maxX() >> 4; cx++) {
                    for (int cz = arena.minZ() >> 4; cz <= arena.maxZ() >> 4; cz++) {
                        for (Entity e : w.getChunkAt(cx, cz).getEntities()) {
                            Location l = e.getLocation();
                            if (!(e instanceof Player) && !decor.stays(e) && arena.contains(w.getName(), l.getX(), l.getY(), l.getZ())) {
                                e.remove();
                            }
                        }
                        w.removePluginChunkTicket(cx, cz, plugin);
                    }
                }
                task[0].cancel();
                resets.remove(key);
                matches.remove(key);
                dirtyFile(arena).delete();
                plugin.getLogger().info("[Minigames] " + arena.name() + " restored: " + cursor[2] + " block(s) put back in "
                        + (System.currentTimeMillis() - began) + " ms.");
                if (whenDone != null) {
                    whenDone.run();
                }
            }
        }, 1L, 1L);
        resets.put(key, task[0]);
    }

    /** At start: arenas a crash or restart left mid-match are put back before anyone can join them. */
    void restoreInterrupted() {
        for (Arena a : m.arenas().all()) {
            if (dirtyFile(a).isFile() && snapshotFile(a).isFile() && a.hasBounds() && Bukkit.getWorld(a.world()) != null) {
                plugin.getLogger().info("[Minigames] " + a.name() + " was in use when the server stopped; restoring it.");
                reset(a, null);
            }
        }
    }

    /** The module is switched off or the server stops: everyone gets their things back now. */
    void shutdown() {
        for (UUID id : new ArrayList<>(inLobby.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                m.sessions().end(p);
            }
        }
        for (UUID id : new ArrayList<>(inMatch.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                m.sessions().end(p);
                p.eject();
                p.teleport(m.hubFor(p));
            }
        }
        for (UUID id : new ArrayList<>(watching.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                m.sessions().end(p);
                p.eject();
                p.teleport(m.hubFor(p));
            }
        }
        watching.clear();
        for (BukkitTask t : resets.values()) {
            t.cancel();
        }
        inLobby.clear();
        inMatch.clear();
        lobbies.clear();
        matches.clear();
        resets.clear();
    }

    /** The player's rank name, as plain text (for "[Admin] Phuw joined the game."). */
    private String rankName(Player p) {
        var ranks = plugin.ranks();
        var r = ranks == null ? null : ranks.rankOf(p.getUniqueId());
        return r == null ? "" : com.phuwmc.core.core.Text.plain(com.phuwmc.core.core.Text.parse(r.displayName()));
    }
}
