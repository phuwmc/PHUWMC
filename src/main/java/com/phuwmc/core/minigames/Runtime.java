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

    /** A game's waiting lobby: who is waiting, and the countdown once there are enough. */
    static final class Lobby {
        final String game;
        final Set<UUID> players = new LinkedHashSet<>();
        /** Seconds left, or -1 while there aren't enough players. */
        int countdown = -1;
        /** True while the only thing missing is a free arena. */
        boolean waitingForArena;

        Lobby(String game) {
            this.game = game;
        }
    }

    private final MinigamesModule m;
    private final PHUWMCCore plugin;
    private final Map<String, Lobby> lobbies = new LinkedHashMap<>();
    /** arena name (lower case) -> its match, from the start until the arena is restored. */
    private final Map<String, Match> matches = new LinkedHashMap<>();
    private final Map<UUID, Lobby> inLobby = new HashMap<>();
    private final Map<UUID, Match> inMatch = new HashMap<>();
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

    Lobby lobby(String game) {
        return lobbies.get(game.toLowerCase(Locale.ROOT));
    }

    Match matchIn(Arena a) {
        return matches.get(a.name().toLowerCase(Locale.ROOT));
    }

    List<Match> matches() {
        return new ArrayList<>(matches.values());
    }

    boolean busy(Arena a) {
        return matches.containsKey(a.name().toLowerCase(Locale.ROOT)) || resets.containsKey(a.name().toLowerCase(Locale.ROOT));
    }

    int waiting(String game) {
        Lobby l = lobby(game);
        return l == null ? 0 : l.players.size();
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

    // ---- Hits (for kill credit when someone is knocked into the void) ---------------------------

    void hit(Player victim, Player attacker) {
        lastHit.put(victim.getUniqueId(), new Object[]{attacker.getUniqueId(), System.currentTimeMillis()});
    }

    Player lastAttacker(Player victim) {
        Object[] h = lastHit.get(victim.getUniqueId());
        if (h == null || System.currentTimeMillis() - (long) h[1] > 12_000L) {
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
        return a.enabled() && m.problemsOf(a).isEmpty() && snapshotFile(a).isFile();
    }

    private Arena freeArena(String game, int players) {
        Arena best = null;
        GameType type = m.registry().get(game);
        for (Arena a : m.arenas().of(game)) {
            if (!ready(a) || busy(a)) {
                continue;
            }
            int cap = a.capacity(type.requirements(), type.maxPlayers());
            // The smallest arena that still fits everyone; else the biggest there is.
            if (best == null) {
                best = a;
                continue;
            }
            int bestCap = best.capacity(type.requirements(), type.maxPlayers());
            if (cap >= players && (bestCap < players || cap < bestCap) || bestCap < players && cap > bestCap) {
                best = a;
            }
        }
        return best;
    }

    boolean anyReady(String game) {
        for (Arena a : m.arenas().of(game)) {
            if (ready(a)) {
                return true;
            }
        }
        return false;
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

    /** Puts a player in a game's waiting lobby. Returns false (and tells them why) when they can't join. */
    boolean join(Player p, String gameId) {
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
        if (inLobby.containsKey(p.getUniqueId()) || inMatch.containsKey(p.getUniqueId())) {
            plugin.messages().send(p, "minigames.already-in");
            return false;
        }
        if (!anyReady(type.id())) {
            plugin.messages().send(p, "minigames.no-arena", Placeholder.parsed("game", info.name()));
            return false;
        }
        Lobby lobby = lobbies.computeIfAbsent(type.id(), Lobby::new);
        if (lobby.players.size() >= type.maxPlayers()) {
            plugin.messages().send(p, "minigames.full", Placeholder.parsed("game", info.name()));
            return false;
        }
        if (!m.sessions().begin(p)) {
            plugin.messages().send(p, "minigames.save-failed");
            return false;
        }
        lobby.players.add(p.getUniqueId());
        inLobby.put(p.getUniqueId(), lobby);
        Pos waiting = m.waitingPlace(type.id());
        Location to = waiting == null ? null : waiting.location();
        p.teleportAsync(to != null ? to : m.hubFor(p), PlayerTeleportEvent.TeleportCause.PLUGIN);
        for (UUID id : lobby.players) {
            Player other = Bukkit.getPlayer(id);
            if (other != null) {
                plugin.messages().send(other, "minigames.joined", Placeholder.unparsed("player", p.getName()),
                        Placeholder.parsed("game", info.name()), Placeholder.unparsed("count", String.valueOf(lobby.players.size())),
                        Placeholder.unparsed("max", String.valueOf(type.maxPlayers())),
                        Placeholder.unparsed("min", String.valueOf(info.minPlayers())));
            }
        }
        return true;
    }

    /** Takes a player out of whatever they are in, gives their things back and sends them to the hub. */
    boolean leave(Player p, boolean tell) {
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
                    plugin.messages().send(other, "minigames.left", Placeholder.unparsed("player", p.getName()),
                            Placeholder.unparsed("count", String.valueOf(lobby.players.size())));
                }
            }
        }
        if (match != null) {
            match.remove(p);
        }
        sendHome(p);
        if (tell) {
            plugin.messages().send(p, "minigames.you-left");
        }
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
        lastHit.remove(p.getUniqueId());
    }

    /** Gives back what the player had before the game and takes them to the hub. */
    void sendHome(Player p) {
        if (!p.isOnline()) {
            return;
        }
        m.sessions().end(p);
        p.setFallDistance(0f);
        p.teleportAsync(m.hubFor(p), PlayerTeleportEvent.TeleportCause.PLUGIN).thenRun(() -> {
            if (p.isOnline() && plugin.inventories() != null && plugin.inventories().isEnabled()) {
                plugin.inventories().sync(p);
            }
        });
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
    }

    private void tick(Lobby lobby) {
        GameType type = m.registry().get(lobby.game);
        GameInfo info = m.settings().games().get(lobby.game);
        lobby.players.removeIf(id -> Bukkit.getPlayer(id) == null);
        int n = lobby.players.size();
        int min = info == null ? type.defaultMinPlayers() : info.minPlayers();
        if (n < min) {
            if (lobby.countdown >= 0) {
                lobby.countdown = -1;
                tell(lobby, "minigames.countdown-cancelled", Placeholder.unparsed("min", String.valueOf(min)));
            }
            lobby.waitingForArena = false;
            return;
        }
        if (lobby.countdown < 0) {
            lobby.countdown = m.settings().lobbyCountdown();
            tell(lobby, "minigames.countdown-started", Placeholder.unparsed("seconds", String.valueOf(lobby.countdown)));
        }
        if (n >= type.maxPlayers() && lobby.countdown > m.settings().fullCountdown()) {
            lobby.countdown = m.settings().fullCountdown();
            tell(lobby, "minigames.countdown-full", Placeholder.unparsed("seconds", String.valueOf(lobby.countdown)));
        }
        if (lobby.countdown > 0) {
            lobby.countdown--;
            if (lobby.countdown > 0 && (lobby.countdown <= 5 || lobby.countdown % 10 == 0)) {
                tell(lobby, "minigames.countdown", Placeholder.unparsed("seconds", String.valueOf(lobby.countdown)));
            }
        }
        if (lobby.countdown == 0) {
            start(lobby);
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
        Arena arena = freeArena(lobby.game, lobby.players.size());
        if (arena == null) {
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
        }
        plugin.getLogger().info("[Minigames] " + type.id() + " match started in " + arena.name() + " with " + players.size() + " player(s).");
        match.begin(players);
    }

    /** A match has a result. Statistics and rewards hook in here. */
    void finished(Match match) {
        plugin.getLogger().info("[Minigames] " + match.game().id() + " match in " + match.arena().name() + " ended: "
                + (match.winner() == null ? "no winner" : match.names().get(match.winner()) + " won") + " after "
                + match.playedMs() / 1000 + "s.");
        m.results().record(match);
    }

    /** The end screen is over: players go home and the arena is put back. */
    void close(Match match) {
        for (Player p : match.online()) {
            inMatch.remove(p.getUniqueId());
            sendHome(p);
        }
        inMatch.values().removeIf(x -> x == match);
        match.resetting();
        reset(match.arena(), null);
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
     * smoothly: entities and dropped items in the box go first, then every block that
     * differs from the snapshot is set back (without block updates, so water and sand stay put).
     */
    void reset(Arena arena, Runnable whenDone) {
        String key = arena.name().toLowerCase(Locale.ROOT);
        if (resets.containsKey(key)) {
            return;
        }
        World w = arena.world() == null ? null : Bukkit.getWorld(arena.world());
        ArenaSnapshot snapshot;
        try {
            snapshot = ArenaSnapshot.read(snapshotFile(arena));
        } catch (IOException e) {
            plugin.getLogger().warning("[Minigames] " + arena.name() + " could not be restored (" + e.getMessage()
                    + "). It is switched off until an admin checks it and runs /minigames save " + arena.name() + ".");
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
            plugin.getLogger().warning("[Minigames] " + arena.name() + "'s saved blocks don't fit its box any more; run /minigames save "
                    + arena.name() + ". It is switched off until then.");
            arena.enabled(false);
            matches.remove(key);
            return;
        }
        for (int cx = arena.minX() >> 4; cx <= arena.maxX() >> 4; cx++) {
            for (int cz = arena.minZ() >> 4; cz <= arena.maxZ() >> 4; cz++) {
                w.addPluginChunkTicket(cx, cz, plugin);
                for (Entity e : w.getChunkAt(cx, cz).getEntities()) {
                    Location l = e.getLocation();
                    if (!(e instanceof Player) && arena.contains(w.getName(), l.getX(), l.getY(), l.getZ())) {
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
                            if (!(e instanceof Player) && arena.contains(w.getName(), l.getX(), l.getY(), l.getZ())) {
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
                p.teleport(m.hubFor(p));
            }
        }
        for (BukkitTask t : resets.values()) {
            t.cancel();
        }
        inLobby.clear();
        inMatch.clear();
        lobbies.clear();
        matches.clear();
        resets.clear();
    }
}
