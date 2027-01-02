package com.phuwmc.core.minigames;

import com.phuwmc.core.core.Moments;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.GameInfo;
import com.phuwmc.core.minigames.framework.GameType;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.Results;
import com.phuwmc.core.minigames.framework.Sessions;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Nano Games (party.yml): one queue and one session that plays every minigame back to back.
 * <p>
 * The games themselves are untouched. A session starts each one through the same code a
 * waiting lobby uses, reads its result when it ends ({@link Match#standings()}), adds the
 * points to each player's Total Score and moves everyone straight into the next game while
 * the arena they left is put back. After the last game there is one leaderboard, one podium
 * and one payout. Everything here runs on the server thread.
 */
final class PartyGames {

    /** The id Nano Games has where a game's id is used: its waiting lobby, results area and statistics. */
    static final String ID = "party";

    /**
     * Chips staked on a game: on a player winning it ({@code side} null), or on a team or role
     * ({@code side} = its key, {@code on} null). {@code label} is what players read: the name.
     */
    record Bet(UUID on, String side, String label, int chips, double pays) {
        Bet(UUID on, String side, String label, int chips) {
            this(on, side, label, chips, 0);
        }
    }

    /** The vote for the next game: what there is to choose ({game, arena or null}), and who chose which. */
    static final class Vote {
        final List<String[]> choices;
        final Map<UUID, Integer> by = new HashMap<>();

        Vote(List<String[]> choices) {
            this.choices = choices;
        }

        int votes(int choice) {
            return (int) by.values().stream().filter(v -> v == choice).count();
        }
    }

    /** One session: its games, its players and their scores. */
    static final class Session {
        final List<String> order;
        /** The game being played (or the last one played); -1 before the first. */
        int index = -1;
        /** A game of it really began (one that is skipped for want of an arena doesn't count). */
        boolean anyStarted;
        /** Everyone who started the session, by name. They stay in it when they leave, so they can come back. */
        final Map<UUID, String> names = new LinkedHashMap<>();
        final Map<UUID, PlayerProfile> profiles = new HashMap<>();
        final Map<UUID, Integer> totals = new HashMap<>();
        /** Each player's place in each game played so far (0 = none). */
        final Map<UUID, List<Integer>> places = new HashMap<>();
        /** Players who left or went offline; their score is kept. */
        final Set<UUID> away = new HashSet<>();
        /** Stars won in this session: one for each game a player won outright. */
        final Map<UUID, Integer> stars = new HashMap<>();
        /** Kills in this session, every game together. */
        final Map<UUID, Integer> kills = new HashMap<>();
        /** Games won and bets won, for the bonus stars. */
        final Map<UUID, Integer> wins = new HashMap<>(), betsWon = new HashMap<>();
        /** Bets on the next game (still open) and on the game being played (locked). The chips are already taken. */
        final Map<UUID, Bet> bets = new HashMap<>(), live = new HashMap<>();
        /** Out of coins at the last result: they watch the next game ({@code sitNext}), then play on ({@code sitting}). */
        final Set<UUID> sitNext = new HashSet<>(), sitting = new HashSet<>();
        /** Left the session and took their coins: they start again with betting.rejoin-coins if they come back. */
        final Set<UUID> cashedOut = new HashSet<>();
        /** Bets on the session's winner: what a bet on each player pays (null until it is worked out), and {won, played} of each. */
        Map<UUID, Double> pays;
        Map<UUID, int[]> records = Map.of();
        /** The vote for the next game while it is open, and the rounds that are not planned but can be voted in. */
        Vote vote;
        final List<String[]> pool = new ArrayList<>();
        /** Seconds of betting left before the first game; -1 = none. */
        int preGame = -1;
        /** The games whose points have been given: each game counts once. */
        final Set<Integer> scored = new LinkedHashSet<>();
        final List<String> skipped = new ArrayList<>();
        Match match;
        boolean playing;
        /** Seconds waited for players to come back, and for the next game's arena. */
        int waitedPlayers, waitedArena;
        /** The game being played was skipped by an admin: no points for it. */
        boolean noPoints;
        /** An admin asked for the game being played to be played again. */
        boolean replay;
        /** An admin stopped the session: no results, no rewards. */
        boolean cancelled, restart;
        /** One player is left: the session ends as soon as the game being played is closed. */
        boolean endNow;
        final long started = System.currentTimeMillis();

        /** The arena each game of the order is played in (party.yml games.every-arena); null = any free one. */
        final List<String> arenas;

        Session(List<String> order) {
            this(order, null);
        }

        Session(List<String> order, List<String> arenas) {
            this.order = new ArrayList<>(order);
            this.arenas = new ArrayList<>(arenas == null ? java.util.Collections.nCopies(order.size(), (String) null) : arenas);
        }

        /** The arena planned for game i, or null. */
        String arenaAt(int i) {
            return i >= 0 && i < arenas.size() ? arenas.get(i) : null;
        }

        /** Every game that can still come up, the played ones included. */
        List<String> every() {
            Set<String> out = new LinkedHashSet<>(order);
            pool.forEach(r -> out.add(r[0]));
            return new ArrayList<>(out);
        }

        /** Makes this round the next one; the round that was planned there goes where it came from. */
        void next(String[] round) {
            int at = index + 1;
            for (int i = at; i < order.size(); i++) {
                if (order.get(i).equals(round[0]) && java.util.Objects.equals(arenas.get(i), round[1])) {
                    Collections.swap(order, at, i);
                    Collections.swap(arenas, at, i);
                    return;
                }
            }
            if (pool.remove(round)) {
                pool.add(new String[]{order.get(at), arenas.get(at)});
                order.set(at, round[0]);
                arenas.set(at, round[1]);
            }
        }
    }

    private final MinigamesModule m;
    private final PHUWMCCore plugin;
    private final Runtime rt;
    private ConfigFile file;
    private volatile PartySettings settings;
    /** The queue for the next session, and where a session's players are held between two games. */
    final Runtime.Lobby lobby = new Runtime.Lobby(ID, "");
    private Session session;
    private boolean leftoversChecked;
    private final java.util.Random random = new java.util.Random();
    /** What the last sessions played; read once, on first use. */
    private RecentGames recent;

    PartyGames(MinigamesModule m, PHUWMCCore plugin, Runtime rt) {
        this.m = m;
        this.plugin = plugin;
        this.rt = rt;
    }

    ReloadResult reload() {
        if (file == null) {
            file = new ConfigFile(plugin, "party.yml");
        }
        if (!leftoversChecked && session == null && plugin.database() != null) {
            leftoversChecked = true;
            // Real-coin bets of a session the server stopped in the middle of go back. Only on the server that runs
            // the sessions: the others share the table, and starting one must not refund a session being played.
            if (plugin.coreSettings().network().runsGames()) plugin.database().transaction(PartyBets::refundAll).whenComplete((n, e) -> {
                if (e != null) {
                    plugin.getLogger().warning("[Minigames] Could not refund unfinished Nano Games bets: " + e.getMessage());
                } else if (n > 0) {
                    plugin.getLogger().info("[Minigames] Refunded " + n + " Nano Games bet(s) from a session that didn't finish.");
                }
            });
        }
        ConfigFile.Loaded<PartySettings> loaded = file.load(PartySettings::from);
        if (loaded.value() != null) {
            settings = loaded.value();
        } else if (settings == null) {
            settings = file.loadBundled(PartySettings::from);
        }
        return loaded.result();
    }

    PartySettings settings() {
        return settings;
    }

    Session session() {
        return session;
    }

    // ---- What the rest of the module asks -------------------------------------------------------

    /**
     * True when joining one game leads to Nano Games: always, on a server. Games are only played as
     * part of a session. (The automated tests switch this off to play one game at a time.)
     */
    boolean funnels(Player p) {
        PartySettings s = settings;
        return s != null && !s.singleGames();
    }

    /** True for the match a session is playing right now. */
    boolean owns(Match match) {
        Session se = session;
        return se != null && match != null && se.match == match;
    }

    /** A session's match that gives no points and is not saved: skipped or stopped by an admin. */
    boolean discards(Match match) {
        Session se = session;
        return se != null && se.match == match && (se.noPoints || se.cancelled);
    }

    /** In the session being played and still here (not left, not offline). */
    boolean member(UUID id) {
        Session se = session;
        return se != null && se.names.containsKey(id) && !se.away.contains(id);
    }

    /** How long a session's match shows its result: the pause before the next game. */
    int transitionSeconds() {
        return settings.transition();
    }

    boolean paysPerGame() {
        return settings.perGameRewards();
    }

    private String name() {
        return settings.name();
    }

    private String gameName(String id) {
        GameInfo info = m.settings().games().get(id);
        return info == null ? id : info.name();
    }

    /** The games a session can play now: on in party.yml and minigames.yml, in this build, with an arena that is ready. */
    List<String> games() {
        List<String> out = new ArrayList<>();
        for (String id : settings.playable()) {
            if (problem(id) == null) {
                out.add(id);
            }
        }
        return out;
    }

    /** Why a game can't be part of a session, or null when it can. */
    String problem(String id) {
        GameInfo info = m.settings().games().get(id);
        if (m.registry().get(id) == null || info == null) {
            return "there is no such game";
        }
        if (settings.disabled().contains(id)) {
            return "switched off for Nano Games (/game enable " + id + ")";
        }
        if (!info.enabled()) {
            return "switched off in minigames.yml";
        }
        if (!rt.anyReady(id)) {
            return "no arena ready (/minigames arenas)";
        }
        return null;
    }

    /** Most players a session of these games holds: every game must have an arena for all of them. */
    int capacity(List<String> games) {
        int cap = settings.maxPlayers();
        for (String id : games) {
            GameType type = m.registry().get(id);
            int best = 0;
            for (Arena a : m.arenas().of(id)) {
                if (rt.ready(a)) {
                    best = Math.max(best, a.capacity(type.requirements(), type.maxPlayers()));
                }
            }
            if (best > 0) {
                cap = Math.min(cap, best);
            }
        }
        return Math.max(1, cap);
    }

    /** Players waiting for the next session (a running session's own players are held in the same lobby). */
    List<UUID> queue() {
        List<UUID> out = new ArrayList<>();
        Session se = session;
        for (UUID id : lobby.players) {
            if (se == null || !se.names.containsKey(id)) {
                out.add(id);
            }
        }
        return out;
    }

    /** The session's players who are here now. */
    private List<Player> present(Session se) {
        List<Player> out = new ArrayList<>();
        for (UUID id : se.names.keySet()) {
            Player p = se.away.contains(id) ? null : Bukkit.getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    private void tell(Session se, String key, TagResolver... tags) {
        for (Player p : present(se)) {
            plugin.messages().send(p, key, tags);
        }
    }

    private void tellQueue(String key, TagResolver... tags) {
        for (UUID id : queue()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                plugin.messages().send(p, key, tags);
            }
        }
    }

    private Location waitingPlace(Player p) {
        Pos waiting = m.waitingPlace(ID);
        Location to = waiting == null ? null : waiting.location();
        return to != null ? to : m.hubFor(p);
    }

    // ---- Joining, leaving, coming back ----------------------------------------------------------

    /** Puts a player in the Nano Games queue (or back in the session they left). */
    boolean join(Player p) {
        // A network whose Nano Games runs on another server: go there and join it.
        var net = plugin.network();
        if (net != null && net.routesGames()) {
            net.sendToGames(p, "party");
            return true;
        }
        PartySettings s = settings;
        UUID id = p.getUniqueId();
        Session se = session;
        if (se != null && se.names.containsKey(id) && se.away.contains(id)) {
            return comeBack(p);
        }
        if (s == null || !s.enabled()) {
            plugin.messages().send(p, "minigames.party.closed", Placeholder.parsed("party", s == null ? "Nano Games" : s.name()));
            return false;
        }
        if (rt.lobbyOf(id) != null || rt.matchOf(id) != null || rt.watched(id) != null) {
            plugin.messages().send(p, "minigames.already-in");
            return false;
        }
        List<String> games = games();
        if (games.isEmpty()) {
            plugin.messages().send(p, "minigames.party.no-games", Placeholder.parsed("party", name()));
            return false;
        }
        // A session is being played and has room: in it now, rather than waiting for the next one.
        if (se != null && !se.cancelled && m.settings().rejoin().lateJoin() && se.names.size() < capacity(se.every())) {
            return joinSession(p, se);
        }
        if (!m.sessions().begin(p)) {
            plugin.messages().send(p, "minigames.save-failed");
            return false;
        }
        rt.hold(p, lobby);
        m.podium().forget(id);
        m.moveBack(p, waitingPlace(p));
        int waiting = queue().size();
        for (UUID other : queue()) {
            Player o = Bukkit.getPlayer(other);
            if (o != null) {
                plugin.messages().send(o, "minigames.joined", Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("rank", rankName(p)),
                        Placeholder.parsed("game", name()), Placeholder.unparsed("count", String.valueOf(waiting)),
                        Placeholder.unparsed("max", String.valueOf(capacity(games))), Placeholder.unparsed("arena", ""),
                        Placeholder.unparsed("min", String.valueOf(s.minPlayers())));
            }
        }
        if (se != null) {
            plugin.messages().send(p, "minigames.party.in-progress", Placeholder.parsed("party", name()),
                    Placeholder.unparsed("round", String.valueOf(Math.min(se.order.size(), se.index + 1))),
                    Placeholder.unparsed("rounds", String.valueOf(se.order.size())));
        }
        return true;
    }

    /**
     * Someone new joins the session being played: they start with the session's starting coins and no
     * places in the games already played, and play the game going on now if it has room (else watch it
     * and play the next). Nobody else's score changes.
     */
    private boolean joinSession(Player p, Session se) {
        UUID id = p.getUniqueId();
        if (!m.sessions().begin(p)) {
            plugin.messages().send(p, "minigames.save-failed");
            return false;
        }
        int played = 0;
        for (List<Integer> l : se.places.values()) {
            played = Math.max(played, l.size());
        }
        se.names.put(id, p.getName());
        se.profiles.put(id, p.getPlayerProfile());
        se.totals.put(id, settings.stars().startCoins());
        se.places.put(id, new ArrayList<>(Collections.nCopies(played, 0)));
        m.podium().forget(id);
        tell(se, "minigames.party.joined-session", Placeholder.unparsed("player", p.getName()), Placeholder.parsed("party", name()));
        Match match = se.match;
        if (se.playing && match != null && (match.state() == MatchState.STARTING || match.state() == MatchState.RUNNING)) {
            rt.enterParty(p, match, true);
            if (!match.isAlive(id)) {
                // minigames.yml rejoin.late-join-plays-now: false (or no room): they watch this game and play the next.
                plugin.messages().send(p, "minigames.party.watch-until-next");
            }
        } else {
            rt.hold(p, lobby);
            m.moveBack(p, waitingPlace(p));
        }
        rt.refreshBoard(p);
        plugin.getLogger().info("[Minigames] " + p.getName() + " joined the Nano Games session in progress.");
        return true;
    }

    /** A player of the session who left or went offline is back: their score is as they left it. */
    boolean comeBack(Player p) {
        Session se = session;
        UUID id = p.getUniqueId();
        if (se == null || !se.names.containsKey(id) || !se.away.contains(id)) {
            return false;
        }
        if (rt.lobbyOf(id) != null || rt.matchOf(id) != null || rt.watched(id) != null) {
            plugin.messages().send(p, "minigames.already-in");
            return false;
        }
        if (!m.sessions().begin(p)) {
            plugin.messages().send(p, "minigames.save-failed");
            return false;
        }
        se.away.remove(id);
        se.names.put(id, p.getName());
        if (se.cashedOut.remove(id)) {
            se.totals.put(id, settings.stars().rejoinCoins());
        }
        m.podium().forget(id);
        Match match = se.match;
        if (match != null && (match.state() == MatchState.STARTING || match.state() == MatchState.RUNNING)) {
            // Back as they were in this game: playing if they left alive, watching if they were out; a game
            // they never played in, they join if it has room (else watch it and play the next).
            rt.enterParty(p, match, true);
        } else {
            rt.hold(p, lobby);
            m.move(p, waitingPlace(p));
        }
        plugin.messages().send(p, "minigames.party.back", Placeholder.parsed("party", name()),
                Placeholder.unparsed("score", String.valueOf(se.totals.getOrDefault(id, 0))),
                Placeholder.unparsed("position", String.valueOf(position(se, id))));
        return true;
    }

    /** A player has just joined the server: someone who dropped out of the session is put back in it. */
    void returning(Player p) {
        Session se = session;
        PartySettings s = settings;
        if (se != null && s != null && s.autoRejoin() && p.isOnline() && se.names.containsKey(p.getUniqueId())
                && se.away.contains(p.getUniqueId())) {
            comeBack(p);
        }
    }

    /** A player left their lobby or match, or went offline. A session's player keeps their score. */
    void left(Player p) {
        Session se = session;
        UUID id = p.getUniqueId();
        if (se == null || !se.names.containsKey(id) || !se.away.add(id)) {
            return;
        }
        // They take the coins they have now: a bet on the next game comes back first, a bet on the
        // game being played is lost. Paid into their balance at once.
        // (A bet on the session's winner stays once the first game has begun: it is settled with the others.)
        Bet open = settings.stars().betsOnWinner() && se.index >= 0 ? null : se.bets.remove(id);
        if (open != null && !settings.stars().betsRealCoins()) {
            se.totals.merge(id, open.chips(), Integer::sum);
        } else if (open != null) {
            Map<UUID, Bet> back = new HashMap<>();
            back.put(id, open);
            refund(se, back);
        }
        if (se.vote != null) {
            se.vote.by.remove(id);
        }
        se.live.remove(id);
        int chips = Math.max(0, se.totals.getOrDefault(id, 0));
        // Nothing for someone who leaves before playing a game: joining and leaving can't farm the starting coins.
        long coins = settings.stars().realCoins() || !playedAny(se, id) ? 0 : settings.stars().paid(chips);
        se.totals.put(id, 0);
        se.cashedOut.add(id);
        se.sitNext.remove(id);
        var eco = plugin.economy();
        if (coins > 0 && eco != null && eco.isEnabled()) {
            String who = p.getName();
            eco.deposit(id, coins, "minigame", "CONSOLE", "Nano Games: left with " + chips + " session coins").whenComplete((bal, e) -> {
                if (e != null) {
                    plugin.getLogger().warning("[Minigames] Could not pay " + who + " their " + coins + " Nano Games coins: " + e.getMessage());
                }
            });
        }
        if (p.isOnline()) {
            plugin.messages().send(p, "minigames.party.you-left", Placeholder.parsed("party", name()),
                    Placeholder.unparsed("score", String.valueOf(chips)), Placeholder.unparsed("paid", String.valueOf(coins)),
                    Placeholder.unparsed("rejoin", String.valueOf(settings.stars().rejoinCoins())));
        }
        tell(se, "minigames.party.left", Placeholder.unparsed("player", se.names.get(id)));
        // One player left (or none): there is nobody to play against. The session ends now, with the
        // results as they are, instead of a game played out alone or a wait for someone to come back.
        if (settings.endWhenAlone() && session == se && !se.cancelled && !se.endNow && present(se).size() <= 1) {
            endNow(se);
        }
    }

    private void endNow(Session se) {
        se.endNow = true;
        List<Player> here = present(se);
        Match match = se.match;
        if (match != null && se.playing) {
            if (match.state() == MatchState.STARTING || match.state() == MatchState.RUNNING) {
                // Whoever is still in it has won this game (a team or role game just ends).
                match.finish(here.size() == 1 && !match.teamGame() ? here.get(0).getUniqueId() : null);
            }
            if (match.state() == MatchState.ENDING) {
                rt.close(match); // comes back through closed(), which goes to the results
            }
            if (session == se) {
                se.match = null;
                se.playing = false;
                finale();
            }
        } else {
            finale();
        }
    }

    // ---- Once a second --------------------------------------------------------------------------

    void tick() {
        tickSession();
        syncPlayItems(); // first: it clears the slot the bet item goes in
        m.betMenu().syncItems(betItemHolders());
        m.betMenu().syncVote(vote() == null ? List.of() : present(session));
        // The line with a player's bet comes when bets open and goes when the game starts.
        boolean bets = showsBets();
        if (bets != betLineUp) {
            betLineUp = bets;
            if (session != null) {
                present(session).forEach(rt::refreshBoard);
            }
        }
    }

    private boolean betLineUp;

    /** True while the session's players are about to go into a game: bets are open, or the game's own countdown runs. */
    private boolean showsBets() {
        Session se = session;
        if (se != null && settings != null && settings.stars().betsOnWinner()) {
            return se.pays != null; // the bet runs until the last game is over
        }
        return se != null && settings != null && settings.stars().betting()
                && (betsOpen(se) || se.match != null && se.match.state() == MatchState.STARTING);
    }

    /** The sidebar in the Nano Games lobby, with the player's bet under the countdown. */
    List<String> lobbyLines() {
        PartySettings s = settings;
        int under = 0;
        for (int i = 0; i < s.lobbyLines().size(); i++) {
            if (s.lobbyLines().get(i).contains("%mg_countdown%")) {
                under = i + 1;
            }
        }
        return s.stars().betting() ? withBet(s.lobbyLines(), s.betLine(), under > 0 ? under : s.lobbyLines().size()) : s.lobbyLines();
    }

    /** These lines with the bet's line at that place, unless it is switched off or they show the bet already. */
    static List<String> withBet(List<String> lines, String bet, int at) {
        if (bet.isBlank() || lines.stream().anyMatch(l -> l.contains("%mg_party_bet"))) {
            return lines;
        }
        List<String> out = new ArrayList<>(lines);
        out.add(at, bet);
        return out;
    }

    /**
     * The Play item for everyone at the hub who isn't in a game, and the Leave item for everyone waiting
     * for a session to start (party.yml play-item). Not on the lobby server of a network, which has its own
     * hub items, and never for someone in Creative or Spectator.
     */
    private void syncPlayItems() {
        PartySettings s = settings;
        var network = plugin.network();
        boolean here = s != null && s.enabled() && s.stars().playItem()
                && (network == null || !network.active() || network.settings().runsGames() && !network.settings().isLobby());
        List<Player> idle = new ArrayList<>(), waiting = new ArrayList<>();
        var hubItems = plugin.hubItems();
        if (here) {
            Session se = session;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getGameMode() == org.bukkit.GameMode.CREATIVE || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
                    continue;
                }
                UUID id = p.getUniqueId();
                if (lobby.players.contains(id) && (se == null || !se.names.containsKey(id))) {
                    waiting.add(p);
                } else if (!m.inSession(id) && (hubItems == null || !hubItems.has(p))) {
                    idle.add(p); // (someone holding the hub items has the compass for this already)
                }
            }
        }
        // Whatever the settings above say, a ghost always has their two items.
        List<Player> ghosts = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Match in = com.phuwmc.core.minigames.framework.Ghosts.is(p) ? rt.matchOf(p.getUniqueId()) : null;
            if (in != null && in.isSpectator(p.getUniqueId())) {
                ghosts.add(p);
                idle.remove(p);
                waiting.remove(p);
            }
        }
        m.betMenu().syncPlay(idle, waiting, ghosts);
    }

    /** Who should be holding the bet item right now: everyone who can place a bet, while bets are open. */
    private List<Player> betItemHolders() {
        Session se = session;
        PartySettings s = settings;
        if (se == null || s == null || !s.stars().betItem() || !betsOpen(se)) {
            return List.of();
        }
        List<Player> here = present(se);
        if (here.size() < 2 && !selfBets()) {
            return List.of();
        }
        List<Player> out = new ArrayList<>();
        for (Player p : here) {
            if (p.getGameMode() != org.bukkit.GameMode.SPECTATOR && (betBudget(p.getUniqueId()) > 0 || se.bets.containsKey(p.getUniqueId()))) {
                out.add(p);
            }
        }
        return out;
    }

    private void tickSession() {
        PartySettings s = settings;
        if (s == null) {
            return;
        }
        Session se = session;
        if (se != null) {
            if (!se.playing) {
                advance();
            }
            return;
        }
        int n = queue().size();
        if (n == 0) {
            lobby.countdown = -1;
            return;
        }
        if (plugin.restarts().holding()) {
            lobby.countdown = -1; // starts again by itself if the restart is called off
            return;
        }
        if (n < s.minPlayers() || !s.enabled()) {
            if (lobby.countdown >= 0) {
                lobby.countdown = -1;
                tellQueue("minigames.countdown-cancelled", Placeholder.unparsed("min", String.valueOf(s.minPlayers())));
            }
            return;
        }
        if (lobby.countdown < 0) {
            lobby.countdown = s.countdown();
            tellQueue("minigames.countdown-started", Placeholder.unparsed("seconds", String.valueOf(lobby.countdown)));
            sound(lobby.countdown);
        }
        if (n >= capacity(games()) && lobby.countdown > s.fullCountdown()) {
            lobby.countdown = s.fullCountdown();
            tellQueue("minigames.countdown-full", Placeholder.unparsed("seconds", String.valueOf(lobby.countdown)));
            sound(lobby.countdown);
        }
        if (lobby.countdown > 0) {
            lobby.countdown--;
            sound(lobby.countdown);
            if (lobby.countdown > 0 && (lobby.countdown <= 5 || lobby.countdown % 10 == 0)) {
                tellQueue("minigames.countdown", Placeholder.unparsed("seconds", String.valueOf(lobby.countdown)));
            }
        }
        if (lobby.countdown == 0) {
            begin();
        }
    }

    private void sound(int seconds) {
        for (UUID id : queue()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                Moments.timer(p, "session.starting", seconds, Moments.raw("game", name()));
            }
        }
        GameSounds sounds = m.sounds();
        if (sounds.ticksAt(seconds)) {
            for (UUID id : queue()) {
                sounds.countdown(Bukkit.getPlayer(id), seconds);
            }
        }
    }

    // ---- A session ------------------------------------------------------------------------------

    private java.nio.file.Path recentFile() {
        return plugin.getDataFolder().toPath().resolve("data/recent-games.yml");
    }

    private RecentGames recent() {
        if (recent == null) {
            recent = RecentGames.load(recentFile());
        }
        return recent;
    }

    /** How likely a game is to come up: less when it was played lately (games.avoid-repeats). */
    private double chance(String game) {
        return settings.avoidRepeats() ? recent().weight(game) : 1;
    }

    /** Starts a session with the players in the queue. Returns null, or why it couldn't. */
    String begin() {
        PartySettings s = settings;
        if (session != null) {
            return "A session is already being played.";
        }
        if (plugin.restarts().holding()) {
            return "The server is about to restart, so no new session starts.";
        }
        List<String> order = games();
        lobby.countdown = -1;
        if (order.isEmpty()) {
            tellQueue("minigames.party.no-games", Placeholder.parsed("party", name()));
            return "No game can be played: see /game status.";
        }
        List<String> planned = null;
        if (s.everyArena()) {
            // Every ready arena once: a game with two ready arenas is played twice, once in each.
            List<String[]> rounds = new ArrayList<>();
            for (String game : order) {
                for (Arena a : m.arenas().of(game)) {
                    if (rt.ready(a)) {
                        rounds.add(new String[] {game, a.name()});
                    }
                }
            }
            if (s.randomise()) {
                RecentGames.shuffle(rounds, r -> chance(r[0]), random);
                if (s.avoidRepeats() && s.perSession() > 0) {
                    RecentGames.differentFirst(rounds);
                }
                spreadOut(rounds);
            }
            order = new ArrayList<>();
            planned = new ArrayList<>();
            for (String[] r : rounds) {
                order.add(r[0]);
                planned.add(r[1]);
            }
        } else if (s.randomise()) {
            RecentGames.shuffle(order, this::chance, random);
        }
        List<String[]> spare = new ArrayList<>();
        if (s.perSession() > 0 && order.size() > s.perSession()) {
            // A shorter session: the first so many of the order (of the shuffled order, a different set each time).
            int week = order.indexOf(gameOfTheWeek());
            if (s.randomise() && week >= s.perSession()) {
                // The game of the week is not the one that is left out (unless the last session had it).
                int place = random.nextInt(s.perSession());
                Collections.swap(order, week, place);
                if (planned != null) {
                    Collections.swap(planned, week, place);
                }
            }
            for (int i = s.perSession(); s.voting().enabled() && i < order.size(); i++) {
                spare.add(new String[]{order.get(i), planned == null ? null : planned.get(i)});
            }
            order = new ArrayList<>(order.subList(0, s.perSession()));
            if (planned != null) {
                planned = new ArrayList<>(planned.subList(0, s.perSession()));
            }
        }
        Session se = new Session(order, planned);
        se.pool.addAll(spare);
        int cap = capacity(se.every());
        for (UUID id : queue()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            if (se.names.size() >= cap) {
                plugin.messages().send(p, "minigames.party.next-session", Placeholder.parsed("party", name()));
                continue;
            }
            se.names.put(id, p.getName());
            se.profiles.put(id, p.getPlayerProfile());
            se.totals.put(id, s.stars().startCoins());
            se.places.put(id, new ArrayList<>());
        }
        if (se.names.isEmpty()) {
            return "Nobody is waiting in the Nano Games lobby.";
        }
        session = se;
        List<String> names = new ArrayList<>();
        for (String id : order) {
            names.add(gameName(id));
        }
        tell(se, s.voting().enabled() && order.size() > 1 ? "minigames.party.starting-vote" : "minigames.party.starting", Placeholder.parsed("party", name()),
                Placeholder.unparsed("count", String.valueOf(order.size())),
                Placeholder.parsed("games", String.join("<reset><gray>, ", names)),
                Placeholder.unparsed("players", String.valueOf(se.names.size())));
        plugin.getLogger().info("[Minigames] Nano Games session started with " + se.names.size() + " player(s): " + String.join(", ", order) + ".");
        if (s.stars().betting() && s.stars().betSeconds() > 0 && se.names.size() > 1) {
            // The first game's bets are placed in the lobby; later ones in the pause between two games.
            se.preGame = s.stars().betSeconds();
            if (s.stars().betsOnWinner()) {
                workOutPayouts(se);
            } else {
                openBets(se);
            }
        }
        advance();
        return null;
    }

    /** Between two games: starts the next one as soon as it can, skips one that can't be played, or ends the session. */
    private void advance() {
        Session se = session;
        PartySettings s = settings;
        if (se == null || se.playing) {
            return;
        }
        if (se.preGame > 0) {
            se.preGame--;
            return;
        }
        closeVote(se);
        List<Player> here = present(se);
        if (here.size() < Math.max(1, s.keepGoingWith())) {
            if (here.isEmpty() || se.waitedPlayers >= s.rejoinWait()) {
                finale();
                return;
            }
            if (se.waitedPlayers == 0) {
                hold(here);
                tell(se, "minigames.party.waiting-for-players", Placeholder.unparsed("seconds", String.valueOf(s.rejoinWait())),
                        Placeholder.unparsed("needed", String.valueOf(s.keepGoingWith())));
            }
            se.waitedPlayers++;
            return;
        }
        while (true) {
            int next = se.index + 1;
            if (next >= se.order.size()) {
                finale();
                return;
            }
            String game = se.order.get(next);
            GameType type = m.registry().get(game);
            GameInfo info = m.settings().games().get(game);
            String why;
            if (problem(game) != null) {
                why = "it can't be played right now";
            } else if (here.size() < info.minPlayers()) {
                why = "it needs " + info.minPlayers() + " players";
            } else {
                Arena arena = plannedArena(se.arenaAt(next), type, here.size());
                if (arena == null) {
                    arena = freeArena(type, here.size());
                }
                if (arena != null) {
                    start(se, type, arena, here);
                    return;
                }
                if (se.waitedArena < s.arenaWait()) {
                    // Its arena is still in use (a single game an admin is testing) or being put back: never play in it like that.
                    if (se.waitedArena == 0) {
                        hold(here);
                        tell(se, "minigames.party.waiting-for-arena", Placeholder.parsed("game", info.name()));
                    }
                    se.waitedArena++;
                    return;
                }
                why = "its arena isn't free";
            }
            se.index = next;
            se.waitedArena = 0;
            se.skipped.add(game);
            refundOpen(se);
            tell(se, "minigames.party.skipped", Placeholder.parsed("game", gameName(game)), Placeholder.unparsed("reason", why));
            plugin.getLogger().info("[Minigames] Nano Games skipped " + game + ": " + why + ".");
        }
    }

    /**
     * party.yml games.every-arena: the arena this round was planned for, when it is ready, free and holds
     * everyone here; else null (and the usual choice is made).
     */
    private Arena plannedArena(String name, GameType type, int players) {
        Arena a = name == null ? null : m.arenas().get(name);
        if (a == null || !type.id().equalsIgnoreCase(a.game()) || !rt.ready(a) || rt.busy(a)
                || a.capacity(type.requirements(), type.maxPlayers()) < players) {
            return null;
        }
        return a;
    }

    /** After shuffling: the same game twice in a row is moved apart when another game can go between. */
    static void spreadOut(List<String[]> rounds) {
        for (int i = 1; i < rounds.size(); i++) {
            if (!rounds.get(i)[0].equals(rounds.get(i - 1)[0])) {
                continue;
            }
            for (int j = i + 1; j < rounds.size(); j++) {
                if (!rounds.get(j)[0].equals(rounds.get(i - 1)[0])) {
                    java.util.Collections.swap(rounds, i, j);
                    break;
                }
            }
        }
    }

    /** A ready arena of this game that nothing is using: the smallest that holds everyone, else the biggest. */
    private Arena freeArena(GameType type, int players) {
        Arena fits = null, biggest = null;
        int fitsCap = Integer.MAX_VALUE, biggestCap = -1;
        for (Arena a : m.arenas().of(type.id())) {
            if (!rt.ready(a) || rt.busy(a)) {
                continue;
            }
            int cap = a.capacity(type.requirements(), type.maxPlayers());
            if (cap >= players && cap < fitsCap) {
                fits = a;
                fitsCap = cap;
            }
            if (cap > biggestCap) {
                biggest = a;
                biggestCap = cap;
            }
        }
        return fits != null ? fits : biggest;
    }

    private void start(Session se, GameType type, Arena arena, List<Player> here) {
        se.index++;
        recent().started(type.id(), !se.anyStarted);
        se.anyStarted = true;
        plugin.writer().write(recentFile(), recent().write());
        se.waitedPlayers = 0;
        se.waitedArena = 0;
        se.noPoints = false;
        se.playing = true;
        se.preGame = -1;
        se.live.clear();
        if (!settings.stars().betsOnWinner()) {
            se.live.putAll(se.bets);
            se.bets.clear();
        }
        int capacity = arena.capacity(type.requirements(), type.maxPlayers());
        // Players who ran out of coins watch this game (unless that would leave too few to play it).
        se.sitting.clear();
        List<Player> order = new ArrayList<>(here);
        long sitters = here.stream().filter(pl -> se.sitNext.contains(pl.getUniqueId())).count();
        if (sitters > 0 && here.size() - sitters >= Math.max(2, type.defaultMinPlayers())) {
            order.sort(java.util.Comparator.comparing(pl -> se.sitNext.contains(pl.getUniqueId())));
            for (Player pl : here) {
                if (se.sitNext.contains(pl.getUniqueId())) {
                    se.sitting.add(pl.getUniqueId());
                }
            }
        }
        se.sitNext.clear();
        here = order;
        int playing = (int) Math.min(capacity, here.size() - se.sitting.size());
        List<Player> players = new ArrayList<>(here.subList(0, Math.max(0, playing)));
        for (Player p : here) {
            rt.unhold(p.getUniqueId(), lobby);
        }
        String game = gameName(type.id());
        tell(se, "minigames.party.game", Placeholder.parsed("game", game), Placeholder.unparsed("round", String.valueOf(se.index + 1)),
                Placeholder.unparsed("rounds", String.valueOf(se.order.size())));
        double times = plugin.gameWeek().times(type.id());
        if (times > 1) {
            tell(se, "minigames.party.game-of-the-week", Placeholder.unparsed("times", times == Math.rint(times) ? String.valueOf((int) times) : String.valueOf(times)));
        }
        Match match = rt.startMatch(type, arena, players);
        se.match = match;
        // More players than this arena holds (a bigger one was busy): the rest watch this game.
        for (Player p : here.subList(players.size(), here.size())) {
            rt.attach(p, match);
        }
        for (Player p : here) {
            rt.refreshBoard(p);
        }
    }

    /** Players who can't go straight into a game wait in the Nano Games lobby, out of the arena that is being put back. */
    private void hold(List<Player> players) {
        for (Player p : players) {
            if (rt.lobbyOf(p.getUniqueId()) != lobby) {
                rt.hold(p, lobby);
            }
            Sessions.clean(p);
            m.move(p, waitingPlace(p));
        }
    }

    private List<UUID> ranking(Session se) {
        return PartyScoring.ranking(se.stars, se.totals, se.places, se.names);
    }

    /** The session's match has a result: the points (or chips), once, the bets on it, and what comes next. */
    void finished(Match match) {
        Session se = session;
        PartySettings s = settings;
        if (se == null || se.match != match || se.noPoints || se.cancelled || !se.scored.add(se.index)) {
            return;
        }
        boolean shared = match.teamGame() && s.teamShared();
        List<List<UUID>> groups = match.standings();
        if (match.teamGame() && !s.teamShared() && match.podiumOrder() != null) {
            groups = new ArrayList<>();
            for (UUID id : match.podiumOrder()) {
                groups.add(List.of(id));
            }
        }
        Map<UUID, Integer> placed = PartyScoring.places(groups, shared);
        // Only someone who played it has a place in it: not a player who came back half-way and watched.
        placed.keySet().removeIf(id -> !match.names().containsKey(id));
        Map<UUID, Integer> earned = new HashMap<>(), bonus = new HashMap<>();
        for (UUID id : se.names.keySet()) {
            int place = placed.getOrDefault(id, 0);
            int points = PartyScoring.points(s.points(), s.otherPoints(), place);
            // A game with place coins of its own (minigames.yml party-coins) pays those instead.
            var info = m.settings().games().get(match.game().id());
            int own = info == null ? -1 : info.partyCoins(place);
            if (own >= 0) {
                points = place > 0 ? own : 0;
            }
            points = (int) Math.round(points * plugin.gameWeek().times(match.game().id()));
            se.places.computeIfAbsent(id, k -> new ArrayList<>()).add(place);
            // What the game itself pays on top (a kill's coins, Capture the Wool's bonuses) joins the session's coins.
            int extra = 0;
            if (place > 0 && !s.perGameRewards()) {
                Results.Rewards pay = m.settings().games().get(match.game().id()).rewards();
                extra = (int) Math.min(100_000, pay.killCoins() * Math.min(match.kills(id), pay.maxKillsPaid()) + Math.max(0, match.bonusCoins(id)));
            }
            if (!se.cashedOut.contains(id)) {
                se.totals.merge(id, points + extra, Integer::sum);
            }
            if (match.names().containsKey(id) && match.kills(id) > 0) {
                se.kills.merge(id, match.kills(id), Integer::sum);
            }
            earned.put(id, points);
            bonus.put(id, extra);
            if (place == 1) {
                se.wins.merge(id, 1, Integer::sum);
            }
        }
        // A star for winning a game outright: one winner, and not a team game (nobody wins those alone).
        UUID starred = null;
        if (s.stars().enabled() && !match.teamGame()) {
            List<UUID> firsts = new ArrayList<>();
            for (Map.Entry<UUID, Integer> e : placed.entrySet()) {
                if (e.getValue() == 1 && se.names.containsKey(e.getKey())) {
                    firsts.add(e.getKey());
                }
            }
            if (firsts.size() == 1) {
                starred = firsts.get(0);
                se.stars.merge(starred, 1, Integer::sum);
            }
        }
        UUID star = starred;
        // The bets on this game: a bet on a winner comes back multiplied, the others are lost.
        double payout = match.teamGame() ? s.stars().teamPayout() : s.stars().payout();
        Map<UUID, Integer> won = new HashMap<>();
        boolean real = s.stars().betsRealCoins();
        // Bets on a team or role: the side that won (none, a draw: those bets come back).
        String side = match.betWinner();
        Map<UUID, Bet> drawn = new HashMap<>();
        for (Map.Entry<UUID, Bet> e : se.live.entrySet()) {
            Bet b = e.getValue();
            if (b.side() != null && side == null) {
                drawn.put(e.getKey(), b);
            }
        }
        se.live.keySet().removeAll(drawn.keySet());
        refund(se, drawn);
        for (Map.Entry<UUID, Bet> e : se.live.entrySet()) {
            Bet b = e.getValue();
            boolean right = b.side() != null ? b.side().equals(side) : placed.getOrDefault(b.on(), 0) == 1;
            if (right) {
                int back = PartyScoring.winnings(b.chips(), b.side() != null ? s.stars().teamPayout() : payout);
                if (!real) {
                    se.totals.merge(e.getKey(), back, Integer::sum);
                }
                se.betsWon.merge(e.getKey(), 1, Integer::sum);
                won.put(e.getKey(), back);
            }
        }
        Map<UUID, Bet> settled = new HashMap<>(se.live);
        se.live.clear();
        if (real) {
            settleReal(se, settled, won, gameName(match.game().id()));
        }
        List<UUID> ranking = ranking(se);
        Map<UUID, Integer> positions = PartyScoring.positions(ranking, se.stars, se.totals, se.places);
        boolean last = se.index + 1 >= se.order.size();
        if (!last && s.voting().enabled() && !se.endNow && !se.replay) {
            openVote(se);
        }
        Vote vote = se.vote;
        String next = last ? "" : gameName(se.order.get(se.index + 1));
        for (Player p : present(se)) {
            UUID id = p.getUniqueId();
            int place = placed.getOrDefault(id, 0);
            plugin.messages().send(p, "minigames.party.points", Placeholder.unparsed("points", String.valueOf(earned.getOrDefault(id, 0))),
                    Placeholder.unparsed("place", place == 0 ? "no place" : PartyScoring.ordinal(place) + " place"),
                    Placeholder.parsed("game", gameName(match.game().id())),
                    Placeholder.unparsed("bonus", bonus.getOrDefault(id, 0) > 0 ? " +" + bonus.get(id) + " bonus" : ""),
                    Placeholder.unparsed("score", String.valueOf(se.totals.getOrDefault(id, 0))),
                    Placeholder.unparsed("position", PartyScoring.ordinal(positions.getOrDefault(id, ranking.size()))),
                    Placeholder.unparsed("players", String.valueOf(ranking.size())));
            if (id.equals(star)) {
                plugin.messages().send(p, "minigames.party.star", Placeholder.parsed("game", gameName(match.game().id())),
                        Placeholder.unparsed("stars", String.valueOf(se.stars.getOrDefault(id, 0))));
            }
            Bet bet = real ? null : settled.get(id);
            if (bet != null) {
                plugin.messages().send(p, won.containsKey(id) ? "minigames.party.bet-won" : "minigames.party.bet-lost",
                        Placeholder.unparsed("player", bet.label()), Placeholder.unparsed("chips", String.valueOf(bet.chips())),
                        Placeholder.unparsed("won", String.valueOf(won.getOrDefault(id, 0))),
                        Placeholder.unparsed("score", String.valueOf(se.totals.getOrDefault(id, 0))));
            }
            if (vote != null) {
                plugin.messages().send(p, "minigames.party.vote", Placeholder.component("games", voteLine(vote)));
                continue;
            }
            plugin.messages().send(p, last ? "minigames.party.next-final" : "minigames.party.next", Placeholder.parsed("game", next),
                    Placeholder.unparsed("seconds", String.valueOf(s.transition())));
        }
        if (!last) {
            broke(se, s);
        }
        boolean eachGame = s.stars().betting() && !s.stars().betsOnWinner();
        if (!last && (eachGame || vote != null)) {
            // Someone in spectator mode can't click in a menu: the players who are out fly as themselves for the pause.
            for (Player p : present(se)) {
                if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
                    p.setGameMode(org.bukkit.GameMode.ADVENTURE);
                    p.setAllowFlight(true);
                    p.setFlying(true);
                }
            }
            if (eachGame) {
                openBets(se);
            }
        }
        if (vote != null && s.voting().openMenu()) {
            // After the game's own result has been on screen for a moment.
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (session == se && se.vote == vote) {
                    present(se).stream().filter(p -> !vote.by.containsKey(p.getUniqueId())).forEach(m.betMenu()::openVote);
                }
            }, 50L);
        }
        // The game's own "VICTORY" title first, then what is next.
        Match shown = match;
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Session now = session;
            if (now != se || se.match != shown || shown.state() != MatchState.ENDING) {
                return;
            }
            closeVote(se);
            String then = last ? "" : gameName(se.order.get(se.index + 1));
            for (Player p : present(se)) {
                Moments.play(p, last ? "session.last-game" : "session.next-game", Moments.raw("game", then));
            }
        }, vote != null ? Math.max(1L, (s.transition() - 3) * 20L) : Math.max(1L, Math.min(60L, (s.transition() - 3) * 20L)));
    }

    // ---- Chips, bets and stars ------------------------------------------------------------------

    /** True while bets on the next game can be placed: before the first game, and from a game's result until the next starts. */
    private boolean betsOpen(Session se) {
        if (!settings.stars().betting() || se.index + 1 >= se.order.size()) {
            return false;
        }
        if (settings.stars().onWinner()) {
            return se.preGame > 0 && se.pays != null;
        }
        return !se.playing || se.match != null && se.match.state() == MatchState.ENDING && se.scored.contains(se.index);
    }

    /**
     * After a game's result: whoever sat it out plays on with betting.broke-coins, and whoever is
     * now out of coins watches the next game.
     */
    private void broke(Session se, PartySettings s) {
        int back = s.stars().brokeCoins();
        if (back <= 0 || s.stars().betsRealCoins()) {
            se.sitting.clear();
            return;
        }
        Set<UUID> returning = new HashSet<>(se.sitting);
        se.sitting.clear();
        for (UUID id : returning) {
            if (se.totals.getOrDefault(id, 0) < back) {
                se.totals.put(id, back);
            }
            Player p = Bukkit.getPlayer(id);
            if (p != null && member(id)) {
                plugin.messages().send(p, "minigames.party.back-in", Placeholder.unparsed("coins", String.valueOf(se.totals.get(id))));
            }
        }
        String next = gameName(se.order.get(se.index + 1));
        for (Player p : present(se)) {
            UUID id = p.getUniqueId();
            if (!returning.contains(id) && se.totals.getOrDefault(id, 0) <= 0) {
                se.sitNext.add(id);
                plugin.messages().send(p, "minigames.party.broke", Placeholder.parsed("game", next),
                        Placeholder.unparsed("coins", String.valueOf(back)));
            }
        }
    }

    /** True once a player has had a place in at least one game of the session. */
    private static boolean playedAny(Session se, UUID id) {
        for (int place : se.places.getOrDefault(id, List.of())) {
            if (place > 0) {
                return true;
            }
        }
        return false;
    }

    /** The stakes the BET menu offers, besides All in. */
    List<Integer> betAmounts() {
        return settings.stars().amounts();
    }

    /** What a winning bet returns per coin: on a player, or on a team or side. */
    double payoutFor(UUID on, String side) {
        Session se = session;
        if (settings.stars().onWinner()) {
            return se == null || se.pays == null ? 1 : se.pays.getOrDefault(on, 1.1);
        }
        return side != null ? settings.stars().teamPayout() : settings.stars().payout();
    }

    /** The teams or roles players bet on before the next game; empty = they bet on a player. */
    List<com.phuwmc.core.minigames.framework.BetSide> betSides() {
        Session se = session;
        if (se == null || settings.stars().onWinner() || se.index + 1 >= se.order.size()) {
            return List.of();
        }
        GameType type = m.registry().get(se.order.get(se.index + 1));
        return type == null ? List.of() : type.betSides();
    }

    static String plain(String miniMessage) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(Text.parse(miniMessage));
    }

    /** Tells everyone that bets on the next game are open, and a moment later opens the BET menu for them. */
    private void openBets(Session se) {
        PartySettings.Stars st = settings.stars();
        if (!st.betting() || se.index + 1 >= se.order.size()) {
            return;
        }
        String game = betOn(se);
        List<Player> here = present(se);
        if (here.size() < 2 && !selfBets()) {
            return;
        }
        for (Player p : here) {
            plugin.messages().send(p, st.onWinner() ? "minigames.party.bets-open-session" : "minigames.party.bets-open", Placeholder.parsed("game", game),
                    Placeholder.unparsed("coins", String.valueOf(betBudget(p.getUniqueId()))));
        }
        if (st.openMenu()) {
            // After the game's own result has been on screen for a moment (sooner in the lobby, before the first game).
            int round = se.index;
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (session != se || se.index != round || !betsOpen(se)) {
                    return;
                }
                for (Player p : present(se)) {
                    if (betBudget(p.getUniqueId()) > 0 && !se.bets.containsKey(p.getUniqueId())) {
                        m.betMenu().open(p);
                    }
                }
            }, se.index < 0 ? 20L : 50L);
        }
    }

    /** For the BET menu: the next game's name, or null while no bet can be placed. */
    String betGame() {
        Session se = session;
        return se != null && betsOpen(se) ? betOn(se) : null;
    }

    /** What the open bets are about: the session as a whole, or its next game. */
    private String betOn(Session se) {
        return settings.stars().onWinner() ? name() : gameName(se.order.get(se.index + 1));
    }

    /** One bet on who wins the session: then everyone may back themselves, for what their record pays. */
    boolean betsOnWinner() {
        return settings.stars().betsOnWinner();
    }

    private boolean selfBets() {
        return settings.stars().onWinner() || settings.stars().betOnSelf();
    }

    /** {sessions won, sessions played} of a player, for the BET menu. */
    int[] record(UUID id) {
        Session se = session;
        return se == null ? new int[2] : se.records.getOrDefault(id, new int[2]);
    }

    /** Before the first game: everyone's record gives what a bet on them pays. Then the bets open. */
    private void workOutPayouts(Session se) {
        if (plugin.database() == null) {
            return; // no real coins without it, so no bets
        }
        List<UUID> ids = new ArrayList<>(se.names.keySet());
        plugin.database().query(c -> {
            Map<UUID, int[]> out = new LinkedHashMap<>();
            try (var st = c.prepareStatement("SELECT wins, played FROM minigame_stats WHERE uuid = ? AND game = ?")) {
                for (UUID id : ids) {
                    st.setString(1, id.toString());
                    st.setString(2, ID);
                    try (var rs = st.executeQuery()) {
                        out.put(id, rs.next() ? new int[]{rs.getInt(1), rs.getInt(2)} : new int[2]);
                    }
                }
            }
            return out;
        }).whenComplete((records, e) -> plugin.sync(() -> {
            if (session != se || !settings.stars().betsOnWinner()) {
                return;
            }
            if (e != null) {
                plugin.getLogger().warning("[Minigames] Could not read who has won before, so every bet pays the same: " + e.getMessage());
            }
            Map<UUID, int[]> known = new LinkedHashMap<>();
            ids.forEach(id -> known.put(id, e != null ? new int[2] : records.get(id)));
            se.records = known;
            se.pays = PartyScoring.payouts(known, settings.stars().payoutShare(), settings.stars().mostPayout());
            if (betsOpen(se)) {
                openBets(se);
            }
        }));
    }

    /**
     * After the last game: the bets on who won. A session that ended early gives them all back, and so does a player who
     * left without winning (to everyone but themselves: leaving must not save a bet on yourself).
     */
    private void settleWinner(Session se, List<UUID> winners) {
        boolean early = se.index + 1 < se.order.size();
        Map<UUID, Bet> back = new HashMap<>(), settled = new HashMap<>();
        Map<UUID, Integer> won = new HashMap<>();
        for (Map.Entry<UUID, Bet> e : se.bets.entrySet()) {
            Bet b = e.getValue();
            if (early || se.away.contains(b.on()) && !winners.contains(b.on()) && !b.on().equals(e.getKey())) {
                back.put(e.getKey(), b);
                continue;
            }
            settled.put(e.getKey(), b);
            if (winners.contains(b.on())) {
                won.put(e.getKey(), PartyScoring.winnings(b.chips(), b.pays()));
            }
        }
        se.bets.clear();
        refund(se, back);
        settleReal(se, settled, won, "the session");
    }

    /** Bets on a game that is passed over come back; a bet on the session's winner stays. */
    private void refundOpen(Session se) {
        if (!settings.stars().betsOnWinner()) {
            refund(se, se.bets);
        }
    }

    // ---- The vote for the next game ---------------------------------------------------------------

    /** The game of the week, or null when it need not come up now: the last session had it already (games.avoid-repeats). */
    private String gameOfTheWeek() {
        String week = plugin.gameWeek().game();
        Session se = session;
        // During a session the newest entry is the session itself: one of the sessions before it, or it, had the game already.
        return week != null && settings.avoidRepeats() && (se != null ? recent().weight(week) < 1 : recent().justPlayed(week)) ? null : week;
    }

    /** The vote that is open, or null. */
    Vote vote() {
        Session se = session;
        return se == null ? null : se.vote;
    }

    private void openVote(Session se) {
        int here = present(se).size();
        List<String[]> left = new ArrayList<>(se.pool);
        for (int i = se.index + 1; i < se.order.size(); i++) {
            left.add(new String[]{se.order.get(i), se.arenas.get(i)});
        }
        left.removeIf(r -> problem(r[0]) != null || m.settings().games().get(r[0]).minPlayers() > here);
        List<String[]> choices = choices(left, new java.util.HashSet<>(se.order.subList(0, se.index + 1)), gameOfTheWeek(), settings.voting().choices(), this::chance, random);
        se.vote = choices.size() < 2 ? null : new Vote(choices);
    }

    /**
     * Which games come up: each once, never one that was played already while there are others, and the game of the week
     * always until it has been played.
     */
    static List<String[]> choices(List<String[]> left, Set<String> played, String week, int most, java.util.function.ToDoubleFunction<String> chance,
                                  java.util.Random random) {
        List<String[]> mixed = new ArrayList<>(left);
        RecentGames.shuffle(mixed, r -> chance.applyAsDouble(r[0]), random);
        Map<String, String[]> fresh = new LinkedHashMap<>(), all = new LinkedHashMap<>();
        for (String[] r : mixed) {
            all.putIfAbsent(r[0], r);
            if (!played.contains(r[0])) {
                fresh.putIfAbsent(r[0], r);
            }
        }
        List<String[]> out = new ArrayList<>((fresh.isEmpty() ? all : fresh).values());
        for (int i = most; i < out.size(); i++) {
            if (out.get(i)[0].equals(week)) {
                Collections.swap(out, i, random.nextInt(most));
            }
        }
        return new ArrayList<>(out.subList(0, Math.min(most, out.size())));
    }

    /** The most votes wins; level (or nobody voted), one of the best at random. */
    static int winner(int[] votes, java.util.Random random) {
        int best = java.util.Arrays.stream(votes).max().orElse(0);
        int[] top = java.util.stream.IntStream.range(0, votes.length).filter(i -> votes[i] == best).toArray();
        return top[random.nextInt(top.length)];
    }

    private void closeVote(Session se) {
        Vote vote = se.vote;
        if (vote == null) {
            return;
        }
        se.vote = null;
        m.betMenu().syncVote(List.of());
        if (se.index + 1 >= se.order.size()) {
            return;
        }
        int[] votes = java.util.stream.IntStream.range(0, vote.choices.size()).map(vote::votes).toArray();
        int won = winner(votes, random);
        se.next(vote.choices.get(won));
        tell(se, "minigames.party.vote-won", Placeholder.parsed("game", gameName(vote.choices.get(won)[0])),
                Placeholder.unparsed("votes", votes[won] + (votes[won] == 1 ? " vote" : " votes")));
        for (Player p : present(se)) {
            m.betMenu().closeVote(p);
        }
    }

    private net.kyori.adventure.text.Component voteLine(Vote vote) {
        List<net.kyori.adventure.text.Component> out = new ArrayList<>();
        for (int i = 0; i < vote.choices.size(); i++) {
            // The name on its own: a colour it leaves open must not reach what stands around it.
            out.add(net.kyori.adventure.text.Component.text().append(Text.parse("<dark_gray>[")).append(Text.parse(gameName(vote.choices.get(i)[0]))).append(Text.parse("<dark_gray>]"))
                    .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/game next " + (i + 1)))
                    .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(Text.parse("<gray>Click to vote"))).build());
        }
        return net.kyori.adventure.text.Component.join(net.kyori.adventure.text.JoinConfiguration.separator(net.kyori.adventure.text.Component.text(" ")), out);
    }

    /** /game next [number]: without a number the menu opens. A second vote replaces the first. */
    void vote(Player p, String number) {
        Session se = session;
        Vote vote = vote();
        if (vote == null || !member(p.getUniqueId())) {
            plugin.messages().send(p, "minigames.party.no-vote");
            return;
        }
        int choice = number != null && number.matches("\\d") ? Integer.parseInt(number) - 1 : -1;
        if (choice < 0 || choice >= vote.choices.size()) {
            m.betMenu().openVote(p);
            return;
        }
        Integer before = vote.by.put(p.getUniqueId(), choice);
        if (before == null || before != choice) {
            plugin.messages().send(p, "minigames.party.voted", Placeholder.parsed("game", gameName(vote.choices.get(choice)[0])));
        }
        present(se).forEach(m.betMenu()::redrawVote);
    }

    /** For the vote menu: the game's name, icon and description. */
    GameInfo info(String game) {
        return m.settings().games().get(game);
    }

    /** For the BET menu: who this player can bet on (the session's players who are here), by name. */
    Map<UUID, String> betTargets(Player p) {
        Map<UUID, String> out = new LinkedHashMap<>();
        Session se = session;
        if (se != null && member(p.getUniqueId())) {
            for (Player other : present(se)) {
                if (settings.stars().onWinner() ? se.pays != null && se.pays.containsKey(other.getUniqueId()) : other != p || settings.stars().betOnSelf()) {
                    out.put(other.getUniqueId(), other.getName());
                }
            }
        }
        return out;
    }

    /** A player's coins in the session, counting what they have staked on the next game (a new bet replaces it). */
    int betBudget(UUID id) {
        Session se = session;
        if (se == null) {
            return 0;
        }
        Bet old = se.bets.get(id);
        int staked = old == null ? 0 : old.chips();
        PartySettings.Stars st = settings.stars();
        if (!st.betsRealCoins()) {
            return se.totals.getOrDefault(id, 0) + staked;
        }
        com.phuwmc.core.economy.EconomyModule eco = plugin.economy();
        Long balance = eco == null ? null : eco.cachedBalance(id);
        long have = (balance == null ? 0 : balance) + staked;
        if (st.betLimit() > 0) {
            have = Math.min(have, st.betLimit());
        }
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, have));
    }

    /** A player's bet on the next game as "5 on Ace", or null. */
    String betOf(UUID id) {
        Session se = session;
        Bet bet = se == null ? null : se.bets.get(id);
        return bet == null ? null : bet.chips() + " on " + bet.label();
    }

    PlayerProfile profileOf(UUID id) {
        Session se = session;
        return se == null ? null : se.profiles.get(id);
    }

    /** Real-coin bets on a game that has a result: winners are paid, the rest lose their stake. */
    private void settleReal(Session se, Map<UUID, Bet> settled, Map<UUID, Integer> won, String game) {
        if (settled.isEmpty() || plugin.database() == null) {
            return;
        }
        Map<UUID, Bet> bets = new HashMap<>(settled);
        Map<UUID, String> names = new HashMap<>(se.names);
        plugin.database().transaction(c -> {
            Map<UUID, long[]> out = new HashMap<>();
            for (Map.Entry<UUID, Bet> e : bets.entrySet()) {
                long payout = won.getOrDefault(e.getKey(), 0);
                long balance = PartyBets.settle(c, e.getKey(), payout, "Nano Games bet on " + e.getValue().label() + " won");
                if (balance >= 0) {
                    out.put(e.getKey(), new long[]{e.getValue().chips(), balance});
                }
            }
            return out;
        }).whenComplete((out, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Minigames] Could not settle Nano Games bets on " + game + ": " + e.getMessage());
                return;
            }
            for (Map.Entry<UUID, long[]> r : out.entrySet()) {
                UUID id = r.getKey();
                com.phuwmc.core.economy.EconomyModule eco = plugin.economy();
                if (eco != null) {
                    eco.cached(id, r.getValue()[1]);
                }
                Player p = Bukkit.getPlayer(id);
                Bet bet = bets.get(id);
                if (p == null || bet == null) {
                    continue;
                }
                plugin.messages().send(p, won.containsKey(id) ? "minigames.party.bet-won" : "minigames.party.bet-lost",
                        Placeholder.unparsed("player", bet.label()), Placeholder.unparsed("chips", String.valueOf(bet.chips())),
                        Placeholder.unparsed("won", String.valueOf(won.getOrDefault(id, 0))),
                        Placeholder.unparsed("score", String.valueOf(r.getValue()[1])));
                rt.refreshBoard(p);
            }
        }));
    }

    /** Updates the cached balances and tells each player (refunds: {coins, balance}). */
    private void tellBalances(Map<UUID, long[]> back, String key) {
        com.phuwmc.core.economy.EconomyModule eco = plugin.economy();
        for (Map.Entry<UUID, long[]> r : back.entrySet()) {
            if (eco != null) {
                eco.cached(r.getKey(), r.getValue()[1]);
            }
            Player p = Bukkit.getPlayer(r.getKey());
            if (p != null) {
                plugin.messages().send(p, key, Placeholder.unparsed("chips", String.valueOf(r.getValue()[0])));
            }
        }
    }

    private void refund(Session se, Map<UUID, Bet> bets) {
        if (settings.stars().betsRealCoins()) {
            List<UUID> ids = new ArrayList<>(bets.keySet());
            bets.clear();
            if (ids.isEmpty() || plugin.database() == null) {
                return;
            }
            plugin.database().transaction(c -> {
                Map<UUID, long[]> back = new HashMap<>();
                for (UUID id : ids) {
                    long coins = PartyBets.refund(c, id);
                    if (coins > 0) {
                        back.put(id, new long[]{coins, com.phuwmc.core.economy.CoinLedger.balance(c, id)});
                    }
                }
                return back;
            }).whenComplete((back, e) -> plugin.sync(() -> {
                if (e != null) {
                    plugin.getLogger().warning("[Minigames] Could not refund Nano Games bets: " + e.getMessage());
                    return;
                }
                tellBalances(back, "minigames.party.bet-refunded");
            }));
            return;
        }
        for (Map.Entry<UUID, Bet> e : bets.entrySet()) {
            se.totals.merge(e.getKey(), e.getValue().chips(), Integer::sum);
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) {
                plugin.messages().send(p, "minigames.party.bet-refunded", Placeholder.unparsed("chips", String.valueOf(e.getValue().chips())));
            }
        }
        bets.clear();
    }

    /**
     * /game bet [player] [coins|all]: stakes coins on that player winning the next game. Without a player
     * the BET menu opens; without an amount, its page of amounts. A new bet replaces the one before (its
     * coins come back first).
     */
    void bet(Player p, String targetName, String amount) {
        Session se = session;
        PartySettings.Stars st = settings.stars();
        UUID id = p.getUniqueId();
        if (se == null || !member(id) || !st.betting()) {
            plugin.messages().send(p, "minigames.party.no-bets");
            return;
        }
        if (!betsOpen(se)) {
            plugin.messages().send(p, betsClosed());
            return;
        }
        if (targetName == null) {
            m.betMenu().open(p);
            return;
        }
        // A team or role game: bets are on a side, by its key or its name.
        List<com.phuwmc.core.minigames.framework.BetSide> sides = betSides();
        com.phuwmc.core.minigames.framework.BetSide pick = null;
        Player target = null;
        if (!sides.isEmpty()) {
            for (com.phuwmc.core.minigames.framework.BetSide b : sides) {
                if (b.key().equalsIgnoreCase(targetName) || plain(b.name()).equalsIgnoreCase(targetName)) {
                    pick = b;
                }
            }
            if (pick == null) {
                List<String> keys = new ArrayList<>();
                for (com.phuwmc.core.minigames.framework.BetSide b : sides) {
                    keys.add(b.key());
                }
                plugin.messages().send(p, "minigames.party.bet-side", Placeholder.unparsed("sides", String.join(", ", keys)));
                return;
            }
        } else {
            target = Bukkit.getPlayerExact(targetName);
            if (target == null || !member(target.getUniqueId()) || target == p && !selfBets()
                    || st.onWinner() && !se.pays.containsKey(target.getUniqueId())) {
                plugin.messages().send(p, target == p && !selfBets() ? "minigames.party.bet-self" : "minigames.party.bet-who");
                return;
            }
        }
        UUID on = target == null ? null : target.getUniqueId();
        String sideKey = pick == null ? null : pick.key();
        String label = pick == null ? target.getName() : plain(pick.name());
        int have = betBudget(id);
        if (have <= 0) {
            plugin.messages().send(p, "minigames.party.bet-broke");
            return;
        }
        if (amount == null) {
            m.betMenu().openAmounts(p, on, sideKey, label);
            return;
        }
        int stake;
        try {
            stake = amount.equalsIgnoreCase("all") ? have : Integer.parseInt(amount);
        } catch (NumberFormatException e) {
            stake = 0;
        }
        if (stake < 1 || stake > have) {
            plugin.messages().send(p, "minigames.party.bet-range", Placeholder.unparsed("chips", String.valueOf(have)));
            return;
        }
        if (st.betsRealCoins()) {
            placeReal(p, se, new Bet(on, sideKey, label, stake, payoutFor(on, sideKey)));
            return;
        }
        se.totals.put(id, have - stake);
        se.bets.put(id, new Bet(on, sideKey, label, stake));
        plugin.messages().send(p, "minigames.party.bet-placed", Placeholder.unparsed("player", label),
                Placeholder.unparsed("chips", String.valueOf(stake)), Placeholder.parsed("game", betOn(se)),
                Placeholder.unparsed("score", String.valueOf(have - stake)));
        rt.refreshBoard(p);
    }

    String betsClosed() {
        return settings.stars().onWinner() ? "minigames.party.bets-closed-session" : "minigames.party.bets-closed";
    }

    /** A bet with real coins: the stake leaves the balance first, then the bet counts. */
    private void placeReal(Player p, Session se, Bet bet) {
        int stake = bet.chips();
        UUID id = p.getUniqueId();
        com.phuwmc.core.economy.EconomyModule eco = plugin.economy();
        if (eco == null || plugin.database() == null) {
            plugin.messages().send(p, "minigames.party.no-bets");
            return;
        }
        if (pending.contains(id)) {
            return; // the last click is still being saved
        }
        pending.add(id);
        long max = eco.settings().maxBalance();
        plugin.database().transaction(c -> PartyBets.stake(c, id, stake, max)).whenComplete((balance, e) -> plugin.sync(() -> {
            pending.remove(id);
            if (e != null) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof com.phuwmc.core.economy.CoinLedger.CoinException) {
                    plugin.messages().send(p, "minigames.party.bet-broke");
                } else {
                    plugin.getLogger().warning("[Minigames] Could not place " + p.getName() + "'s Nano Games bet: " + cause.getMessage());
                }
                return;
            }
            eco.cached(id, balance);
            if (session != se || !betsOpen(se) || !member(id)) {
                // Bets closed while it was being saved: the coins go straight back.
                Map<UUID, Bet> back = new HashMap<>();
                back.put(id, bet);
                refund(se, back);
                plugin.messages().send(p, betsClosed());
                return;
            }
            se.bets.put(id, bet);
            if (p.isOnline()) {
                plugin.messages().send(p, "minigames.party.bet-placed", Placeholder.unparsed("player", bet.label()),
                        Placeholder.unparsed("chips", String.valueOf(stake)), Placeholder.parsed("game", betOn(se)),
                        Placeholder.unparsed("score", String.valueOf(balance)));
                rt.refreshBoard(p);
            }
        }));
    }

    private final Set<UUID> pending = new java.util.HashSet<>();

    /** The session's match is over and its arena is being put back: on to the next game. */
    void closed(Match match, List<Player> carried) {
        Session se = session;
        if (se == null || se.match != match) {
            for (Player p : carried) {
                rt.sendHome(p);
            }
            return;
        }
        se.match = null;
        se.playing = false;
        for (Player p : carried) {
            rt.hold(p, lobby);
        }
        if (se.cancelled) {
            endCancelled(se);
            return;
        }
        if (se.endNow) {
            finale();
            return;
        }
        if (se.replay) {
            se.replay = false;
            se.index--; // the same game is next again (in another arena of it, or this one once it has been put back)
        }
        advance();
    }

    /** After the last game: the leaderboard, the podium and the rewards, once. */
    private void finale() {
        Session se = session;
        PartySettings s = settings;
        session = null;
        List<Player> here = present(se);
        if (se.scored.isEmpty()) {
            refund(se, se.bets);
            for (Player p : here) {
                plugin.messages().send(p, "minigames.party.cancelled", Placeholder.parsed("party", name()));
                rt.unhold(p.getUniqueId(), lobby);
                rt.sendHome(p);
            }
            backToLobbyLater(here.stream().map(Player::getUniqueId).toList(), 3);
            plugin.getLogger().info("[Minigames] Nano Games session ended before a game was played.");
            return;
        }
        PartySettings.Stars st = s.stars();
        // Bets that were never played come back (one on the session's winner is settled below).
        refundOpen(se);
        refund(se, se.live);
        List<UUID> ranking = PartyScoring.ranking(se.stars, se.totals, se.places, se.names);
        Map<UUID, Integer> positions = PartyScoring.positions(ranking, se.stars, se.totals, se.places);
        List<UUID> winners = new ArrayList<>();
        List<String> winnerNames = new ArrayList<>();
        for (UUID id : ranking) {
            if (positions.get(id) == 1) {
                winners.add(id);
                winnerNames.add(se.names.get(id));
            }
        }
        if (st.betsOnWinner()) {
            settleWinner(se, winners);
        }
        Location results = m.podium().arrival(ID);
        if (results != null) {
            m.podium().show(ID, ranking, se.names::get, se.profiles::get);
        }
        List<UUID> brought = new ArrayList<>();
        for (Player p : here) {
            UUID id = p.getUniqueId();
            plugin.messages().send(p, "minigames.party.results", Placeholder.parsed("party", name()));
            for (int i = 0; i < ranking.size() && i < s.stars().resultLines(); i++) {
                UUID each = ranking.get(i);
                plugin.messages().send(p, "minigames.party.results-line", Placeholder.unparsed("position", String.valueOf(positions.get(each))),
                        Placeholder.unparsed("player", se.names.get(each)),
                        Placeholder.unparsed("score", score(se, each)),
                        Placeholder.unparsed("gone", se.away.contains(each) ? " (left)" : ""));
            }
            plugin.messages().send(p, "minigames.party.results-you", Placeholder.unparsed("position", PartyScoring.ordinal(positions.get(id))),
                    Placeholder.unparsed("score", score(se, id)),
                    Placeholder.unparsed("players", String.valueOf(ranking.size())));
            boolean won = positions.get(id) == 1;
            Moments.play(p, won ? "session.win" : "session.place", Moments.tag("place", PartyScoring.ordinal(positions.get(id))),
                    Moments.tag("winner", String.join(", ", winnerNames)), Moments.raw("score", score(se, winners.get(0))));
            rt.unhold(id, lobby);
            rt.sendHome(p, results);
            brought.add(id);
        }
        List<UUID> celebrating = new ArrayList<>(winners);
        celebrating.retainAll(brought);
        backToLobbyLater(brought, results != null ? Math.max(3, m.settings().results().returnSeconds()) : 6);
        if (results != null) {
            m.podium().returnLater(brought, results);
            m.podium().celebrateLater(celebrating, results);
        } else {
            var cosmetics = plugin.cosmetics();
            if (cosmetics != null && cosmetics.isEnabled()) {
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    for (UUID id : celebrating) {
                        Player p = Bukkit.getPlayer(id);
                        if (p != null && !m.inAnyGame(id)) {
                            cosmetics.celebrate(p);
                        }
                    }
                }, 30L);
            }
        }
        // One payout for the whole session, saved like a match of its own so it can never be paid twice.
        long now = System.currentTimeMillis();
        List<Results.PlayerResult> players = new ArrayList<>();
        List<com.phuwmc.core.core.MatchTops.Entry> tops = new ArrayList<>();
        for (UUID id : ranking) {
            int position = positions.get(id);
            // The coins a player ends the session with are what they take home (someone who left takes nothing), and
            // their best in the statistics. Their stars are added to the stars they have (kept in the statistics'
            // "captures" of the game "party": a count that only ever adds up, which is what stars are).
            int coins = Math.max(0, se.totals.getOrDefault(id, 0));
            players.add(new Results.PlayerResult(id, se.names.get(id), position == 1, se.kills.getOrDefault(id, 0), !brought.contains(id),
                    now - se.started, position, coins, 0, 0, 0, 0, brought.contains(id) && playedAny(se, id) ? st.paid(coins) : 0, se.stars.getOrDefault(id, 0)));
            tops.add(new com.phuwmc.core.core.MatchTops.Entry(se.names.get(id), se.stars.getOrDefault(id, 0),
                    se.kills.getOrDefault(id, 0), coins));
        }
        // The holograms of this session's best: %top_stars_match_1_name% and the rest.
        if (plugin.matchTops() != null) {
            plugin.matchTops().record(tops);
        }
        m.results().recordParty(new Results.MatchResult(ID, "", se.started, now, now - se.started, winners.get(0), players), s.rewards());
        // The winner (or winners, level at the top) unlock a coin party.
        var party = plugin.coinParty();
        if (party != null && party.isEnabled()) {
            for (UUID w : winners) {
                party.sessionWon(w);
            }
        }
        if (s.winnerOnDiscord() && ranking.size() > 1) {
            plugin.discord().say(true, "Nano Games", sessionWon(winnerNames, score(se, winners.get(0)), se.scored.size(), ranking.size()));
        }
        plugin.getLogger().info("[Minigames] Nano Games session ended after " + se.scored.size() + " game(s): "
                + String.join(", ", winnerNames) + " won with " + score(se, winners.get(0)) + ".");
    }

    /**
     * On the game server of a network (network.return-after-session): players go back to the lobby
     * server after the podium, unless they joined again (/game) meanwhile.
     */
    private void backToLobbyLater(List<UUID> players, int seconds) {
        var net = plugin.network();
        if (net == null || !net.returnsToLobby() || players.isEmpty()) {
            return;
        }
        List<UUID> ids = List.copyOf(players);
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                plugin.messages().send(p, "network.returning", Placeholder.unparsed("seconds", String.valueOf(seconds)),
                        Placeholder.unparsed("server", net.settings().display(net.settings().lobby())));
            }
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (UUID id : ids) {
                Player p = Bukkit.getPlayer(id);
                if (p != null && !m.inAnyGame(id) && queue().stream().noneMatch(id::equals)) {
                    net.sendToLobby(p);
                }
            }
        }, seconds * 20L);
    }

    /** For the lobby server of a network: this session's state, in the game server's status. */
    java.util.Map<String, String> networkStatus() {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        Session se = session;
        PartySettings s = settings;
        out.put("name", s == null ? "Nano Games" : s.name());
        out.put("status", s == null || !s.enabled() ? "Closed" : games().isEmpty() ? "No arena" : se != null ? "Playing"
                : lobby.countdown >= 0 ? "Starting" : "Open");
        out.put("waiting", String.valueOf(queue().size()));
        out.put("players", String.valueOf(rt.inGame(ID) + (se == null ? 0 : (int) se.names.keySet().stream().filter(id -> rt.matchOf(id) != null).count())));
        out.put("games", String.valueOf(games().size()));
        out.put("starts-in", String.valueOf(lobby.countdown));
        out.put("runs", String.valueOf(plugin.coreSettings().network().runsGames()));
        out.put("list", m.settings().games().keySet().stream().filter(id -> m.registry().get(id) != null)
                .map(id -> id + ":" + readiness(id)).collect(java.util.stream.Collectors.joining(",")));
        if (se != null) {
            out.put("round", String.valueOf(Math.max(1, Math.min(se.order.size(), se.index + 1))));
            out.put("rounds", String.valueOf(se.order.size()));
            out.put("game", se.index >= 0 && se.index < se.order.size() ? gameName(se.order.get(se.index)) : "");
            out.put("next", se.vote != null ? "Players are voting" : se.index + 1 < se.order.size() ? gameName(se.order.get(se.index + 1)) : "Final results");
        }
        return out;
    }

    /** Why a game can or can't be played, in one word (for the Network Studio): see {@link #problem}. */
    private String readiness(String id) {
        if (problem(id) == null) {
            return "ready";
        }
        return settings.disabled().contains(id) ? "left-out" : !m.settings().games().get(id).enabled() ? "off" : "no-arena";
    }

    /** The Network Studio asks for something ("number:action"); the answer is "number:yes or no:what happened". */
    void fromStudio(com.phuwmc.core.network.Network.Event e) {
        String[] parts = e.data() == null ? new String[0] : e.data().split(":", 2);
        if (parts.length != 2 || !plugin.coreSettings().network().runsGames()) {
            return;
        }
        String no = null, yes = "";
        switch (parts[1]) {
            case "start" -> {
                no = begin();
                yes = "The session started with the players who were waiting.";
            }
            case "stop" -> {
                no = stop(false) ? null : "There is no session to stop.";
                yes = "The session stopped. Everyone is back at the hub, with no results or rewards.";
            }
            case "restart" -> {
                no = stop(true) ? null : "There is no session to restart.";
                yes = "The session starts again from the first game, with the scores wiped.";
            }
            case "skip" -> {
                String game = skip();
                no = game == null ? "There is no session being played." : game.isEmpty() ? "There is no game left to skip." : null;
                yes = "Skipped " + (game == null || game.isEmpty() ? "" : com.phuwmc.core.core.Text.plain(com.phuwmc.core.core.Text.parse(gameName(game)))) + ". Nobody gets coins for it.";
            }
            case "restart-game" -> {
                no = replay() ? null : "No game is being played right now.";
                yes = "The game being played starts again. Nobody gets coins for the first try.";
            }
            default -> no = "This server does not know how to do that.";
        }
        plugin.getLogger().info("[Minigames] The Network Studio asked for: " + parts[1] + ". " + (no == null ? yes : no));
        plugin.network().publish("session-done", null, parts[0] + ":" + (no == null ? "yes:" + yes : "no:" + no));
    }

    private void endCancelled(Session se) {
        session = null;
        refund(se, se.bets);
        refund(se, se.live);
        for (Player p : present(se)) {
            plugin.messages().send(p, se.restart ? "minigames.party.restarted" : "minigames.party.stopped", Placeholder.parsed("party", name()));
            if (se.restart) {
                if (rt.lobbyOf(p.getUniqueId()) != lobby) {
                    rt.hold(p, lobby);
                }
                Sessions.clean(p);
                m.move(p, waitingPlace(p));
            } else {
                rt.unhold(p.getUniqueId(), lobby);
                rt.sendHome(p);
            }
        }
        plugin.getLogger().info("[Minigames] Nano Games session " + (se.restart ? "restarted" : "stopped") + " by an admin.");
        if (se.restart) {
            begin();
        }
    }

    // ---- Admin ----------------------------------------------------------------------------------

    /** Stops the session now: no results, no rewards. With restart, the same players start a new one. */
    boolean stop(boolean restart) {
        Session se = session;
        if (se == null) {
            return false;
        }
        se.cancelled = true;
        se.restart = restart;
        Match match = se.match;
        if (match != null && se.playing) {
            if (match.state() == MatchState.STARTING || match.state() == MatchState.RUNNING) {
                match.finish(null);
            }
            if (match.state() == MatchState.ENDING) {
                rt.close(match);
            }
            if (session == se) {
                endCancelled(se); // the match was already gone
            }
        } else {
            endCancelled(se);
        }
        return true;
    }

    /** Ends the game being played without points and moves on; between games, passes over the next one. */
    String skip() {
        Session se = session;
        if (se == null) {
            return null;
        }
        Match match = se.match;
        if (match != null && se.playing) {
            String game = match.game().id();
            if (match.state() == MatchState.STARTING || match.state() == MatchState.RUNNING) {
                se.noPoints = true;
                refund(se, se.live);
                tell(se, "minigames.party.skipped", Placeholder.parsed("game", gameName(game)), Placeholder.unparsed("reason", "an admin skipped it"));
                match.finish(null);
            }
            if (match.state() == MatchState.ENDING) {
                rt.close(match);
            }
            return game;
        }
        if (se.index + 1 < se.order.size()) {
            se.index++;
            se.waitedArena = 0;
            String game = se.order.get(se.index);
            se.skipped.add(game);
            refundOpen(se);
            tell(se, "minigames.party.skipped", Placeholder.parsed("game", gameName(game)), Placeholder.unparsed("reason", "an admin skipped it"));
            return game;
        }
        return "";
    }

    /** Ends the game being played without coins for it and plays the same game again. False when no game is being played. */
    boolean replay() {
        Session se = session;
        Match match = se == null ? null : se.match;
        if (match == null || !se.playing || match.state() != MatchState.STARTING && match.state() != MatchState.RUNNING) {
            return false;
        }
        se.noPoints = true;
        se.replay = true;
        refund(se, se.live);
        tell(se, "minigames.party.replay", Placeholder.parsed("game", gameName(match.game().id())));
        match.finish(null);
        if (match.state() == MatchState.ENDING) {
            rt.close(match);
        }
        return true;
    }

    /** Clears everything: the session is stopped and everyone in the Nano Games lobby goes home. */
    int reset() {
        stop(false);
        session = null;
        int n = 0;
        for (UUID id : new ArrayList<>(lobby.players)) {
            Player p = Bukkit.getPlayer(id);
            rt.unhold(id, lobby);
            if (p != null) {
                rt.sendHome(p);
                n++;
            }
        }
        lobby.players.clear();
        lobby.countdown = -1;
        return n;
    }

    /** The server is stopping or the module is switched off: players get their things back in Runtime.shutdown. */
    void shutdown() {
        session = null;
        lobby.players.clear();
        lobby.countdown = -1;
    }

    /** Switches a game on or off for sessions: party.yml's games.disabled, kept as the owner wrote the rest. */
    String setGame(String id, boolean on) throws IOException {
        Set<String> disabled = new LinkedHashSet<>(settings.disabled());
        if (on ? !disabled.remove(id) : !disabled.add(id)) {
            return null; // already so
        }
        java.nio.file.Path path = file.file().toPath();
        String text = Files.isRegularFile(path) ? Files.readString(path, StandardCharsets.UTF_8) : "";
        String line = "  disabled: [" + String.join(", ", disabled) + "]";
        String replaced = replaceDisabled(text, line);
        com.phuwmc.core.core.AsyncWriter.atomicWrite(path, replaced);
        reload();
        return line.trim();
    }

    /** party.yml with its "disabled:" line under "games:" replaced (a list written over several lines too), or added. */
    static String replaceDisabled(String text, String line) {
        String[] lines = text.split("\n", -1);
        StringBuilder out = new StringBuilder();
        boolean inGames = false, done = false, dropping = false;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            boolean top = !l.isBlank() && !l.startsWith(" ") && !l.startsWith("#");
            if (dropping) {
                // The rest of a multi-line list: "    - sumo"
                if (l.trim().startsWith("- ")) {
                    continue;
                }
                dropping = false;
            }
            if (top) {
                if (inGames && !done) {
                    out.append(line).append('\n');
                    done = true;
                }
                inGames = l.startsWith("games:");
            }
            if (inGames && !done && l.matches("^\\s+disabled:.*")) {
                out.append(line);
                done = true;
                dropping = l.trim().equals("disabled:");
            } else {
                out.append(l);
            }
            if (i < lines.length - 1) {
                out.append('\n');
            }
        }
        if (!done) {
            if (!inGames) {
                out.append(out.length() == 0 || out.charAt(out.length() - 1) == '\n' ? "" : "\n").append("games:\n");
            } else if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
                out.append('\n');
            }
            out.append(line).append('\n');
        }
        return out.toString();
    }

    // ---- The sidebar and placeholders -----------------------------------------------------------

    /** A player's score as text: "24 coins, 2 stars" (the stars only in a session that gives them). */
    /** The line for the Discord chat channel. A name keeps its underscores: to Discord they mean slanted words. */
    static String sessionWon(List<String> winners, String score, int games, int players) {
        List<String> names = winners.stream().map(n -> "**" + n.replaceAll("([\\\\*_~`|])", "\\\\$1") + "**").toList();
        String who = names.size() == 1 ? names.get(0) : String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
        return "🏆 " + who + " won the session with " + score + "! (" + games + (games == 1 ? " game, " : " games, ") + players + (players == 1 ? " player)" : " players)");
    }

    private String score(Session se, UUID id) {
        int total = se.totals.getOrDefault(id, 0), stars = se.stars.getOrDefault(id, 0);
        return total + " coins" + (settings.stars().enabled() ? ", " + stars + (stars == 1 ? " star" : " stars") : "");
    }

    private int position(Session se, UUID id) {
        List<UUID> ranking = PartyScoring.ranking(se.stars, se.totals, se.places, se.names);
        return PartyScoring.positions(ranking, se.stars, se.totals, se.places).getOrDefault(id, ranking.size());
    }

    /** %mg_party_...% for a player, and the lobby's values while they wait in the Nano Games lobby. */
    String value(Player p, String key) {
        PartySettings s = settings;
        Session se = session;
        UUID id = p.getUniqueId();
        boolean in = se != null && se.names.containsKey(id);
        Match match = in ? se.match : null;
        return switch (key) {
            case "party_name", "game" -> s.name();
            case "party_game" -> match != null ? gameName(match.game().id()) : in ? "-" : "";
            case "party_round" -> in ? String.valueOf(Math.max(1, Math.min(se.order.size(), se.index + 1))) : "";
            case "party_rounds" -> in ? String.valueOf(se.order.size()) : String.valueOf(games().size());
            case "party_score" -> in ? String.valueOf(se.totals.getOrDefault(id, 0)) : "";
            case "party_stars" -> in ? String.valueOf(se.stars.getOrDefault(id, 0)) : "";
            case "party_bet" -> {
                Bet bet = in ? se.live.getOrDefault(id, se.bets.get(id)) : null;
                yield bet == null ? "-" : bet.chips() + " on " + bet.label();
            }
            case "party_bet_coins" -> {
                Bet bet = in ? se.live.getOrDefault(id, se.bets.get(id)) : null;
                yield bet == null ? "0" : String.format(Locale.ENGLISH, "%,d", (long) bet.chips());
            }
            case "party_bet_on" -> {
                Bet bet = in ? se.live.getOrDefault(id, se.bets.get(id)) : null;
                yield bet == null ? "0" : String.format(Locale.ENGLISH, "%,d", (long) bet.chips()) + " on " + bet.label();
            }
            case "party_position" -> in ? PartyScoring.ordinal(position(se, id)) : "";
            case "party_players" -> in ? String.valueOf(present(se).size()) : "";
            case "party_leader" -> {
                if (!in) {
                    yield "";
                }
                List<UUID> ranking = PartyScoring.ranking(se.stars, se.totals, se.places, se.names);
                yield ranking.isEmpty() ? "-" : se.names.get(ranking.get(0));
            }
            case "party_next" -> in && se.vote != null ? "Vote now" : in && se.index + 1 < se.order.size() ? gameName(se.order.get(se.index + 1)) : in ? "Final results" : "";
            case "state" -> in ? "Next game soon" : se != null ? "A session is being played"
                    : lobby.countdown >= 0 ? "Starting" : "Waiting for players";
            case "waiting", "players" -> String.valueOf(in ? present(se).size() : queue().size());
            case "max" -> String.valueOf(capacity(games()));
            case "min" -> String.valueOf(s.minPlayers());
            case "needed" -> String.valueOf(Math.max(0, s.minPlayers() - queue().size()));
            case "countdown" -> lobby.countdown >= 0 ? lobby.countdown + "s" : "-";
            default -> "";
        };
    }

    /** The sidebar of a session's player during a game: the session's lines, then the game's own. */
    List<String> boardLines(GameType game) {
        PartySettings s = settings;
        List<String> out = new ArrayList<>(s.header());
        if (s.gameLines()) {
            for (String line : game.scoreboardLines()) {
                // Which arena it is means nothing to a player who didn't choose one.
                if (!line.contains("%mg_arena%")) {
                    out.add(line);
                }
            }
        }
        int room = Math.min(15, s.stars().boardLines());
        if (out.isEmpty() || !showsBets()) {
            return fit(out, room);
        }
        // The bet takes no line from the game: it goes under the session's lines, or over the coins at the end of the game's.
        List<String> shown = fit(out, Math.min(14, room));
        int last = shown.size() - 1;
        return withBet(shown, s.betLine(), !s.header().isEmpty() ? Math.min(s.header().size(), shown.size()) : shown.get(last).contains("%coins%") ? last : last + 1);
    }

    /** At most this many lines: blank lines go first (from the bottom up, never the top one), then the end is cut. */
    static List<String> fit(List<String> lines, int max) {
        List<String> out = new ArrayList<>(lines);
        // Two blank lines in a row are one.
        for (int i = out.size() - 1; i > 0; i--) {
            if (out.get(i).isBlank() && out.get(i - 1).isBlank()) {
                out.remove(i);
            }
        }
        for (int i = out.size() - 1; i > 0 && out.size() > max; i--) {
            if (out.get(i).isBlank()) {
                out.remove(i);
            }
        }
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    // ---- /game status and /scores --------------------------------------------------------------

    List<String> statusLines() {
        PartySettings s = settings;
        List<String> out = new ArrayList<>();
        Session se = session;
        out.add("<brand><bold>Nano Games</bold></brand> <gray>" + (!s.enabled() ? "<red>switched off (party.yml)"
                : se == null ? "no session; <white>" + queue().size() + "</white> waiting (needs " + s.minPlayers() + ")"
                + (lobby.countdown >= 0 ? ", starts in <white>" + lobby.countdown + "s" : "")
                : "game <white>" + Math.min(se.order.size(), se.index + 1) + "</white>/" + se.order.size() + ", <white>" + present(se).size()
                + "</white> of " + se.names.size() + " players here, <white>" + queue().size() + "</white> waiting for the next"));
        if (se != null) {
            for (int i = 0; i < se.order.size(); i++) {
                String id = se.order.get(i);
                String state = se.skipped.contains(id) ? "<yellow>skipped" : se.scored.contains(i) ? "<green>played"
                        : i == se.index && se.match != null ? "<aqua>" + se.match.state().name().toLowerCase(Locale.ROOT)
                        + " <gray>in " + Text.escape(se.match.arena().name()) : i <= se.index ? "<yellow>no points" : s.voting().enabled() ? "<gray>unless players vote for another" : "<gray>to come";
                out.add("<gray> " + (i + 1) + ". <white>" + id + "</white> " + state);
            }
        } else {
            out.add("<gray>Order" + (s.randomise() ? " <dark_gray>(shuffled each session)" : "") + ", most players <white>" + capacity(games()) + "</white>:");
            int n = 1;
            for (String id : s.order()) {
                String why = problem(id);
                out.add("<gray> " + n++ + ". <white>" + Text.escape(id) + "</white> " + (why == null ? "<green>ready" : "<red>" + Text.escape(why)));
            }
        }
        if (m.waitingPlace(ID) == null) {
            out.add("<yellow>No Nano Games lobby yet: players wait at the hub. Stand where they should wait: <white>/minigames setwaiting");
        }
        if (m.resultsPlace(ID) == null) {
            out.add("<yellow>No results area yet: no podium at the end. <white>/minigames setresults</white>, then <white>/minigames setpodium 1|2|3");
        }
        return out;
    }

    /** The scores so far, best first: position, name, points, whether they are away. null = no session. */
    List<String[]> scores() {
        Session se = session;
        if (se == null) {
            return null;
        }
        List<UUID> ranking = PartyScoring.ranking(se.stars, se.totals, se.places, se.names);
        Map<UUID, Integer> positions = PartyScoring.positions(ranking, se.stars, se.totals, se.places);
        List<String[]> out = new ArrayList<>();
        for (UUID id : ranking) {
            out.add(new String[]{String.valueOf(positions.get(id)), se.names.get(id), score(se, id),
                    se.away.contains(id) ? "left" : ""});
        }
        return out;
    }

    /** The player's rank name, as plain text (for "[Admin] Phuw joined the game."). */
    private String rankName(Player p) {
        var ranks = plugin.ranks();
        var r = ranks == null ? null : ranks.rankOf(p.getUniqueId());
        return r == null ? "" : com.phuwmc.core.core.Text.plain(com.phuwmc.core.core.Text.parse(r.displayName()));
    }
}
