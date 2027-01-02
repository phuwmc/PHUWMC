package com.phuwmc.core.minigames;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.framework.Results;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * party.yml: Nano Games, one session that plays every game back to back.
 *
 * @param name           what it is called in chat and on the sidebar
 * @param enabled        Nano Games can be joined
 * @param singleGames    not in the shipped file: the automated tests set it to play one game at a time. Always false on a server
 * @param order          the games of a session, in the order they are played
 * @param disabled       games left out of sessions
 * @param randomise      a new order every session
 * @param perSession     how many games a session plays (0 = all of them)
 * @param everyArena     a game is played once in each of its ready arenas (two Sumo maps: Sumo twice)
 * @param transition     seconds between one game's result and the next game
 * @param arenaWait      how long a session waits for a game's arena to be free before that game is skipped
 * @param keepGoingWith  fewest players a session carries on with
 * @param rejoinWait     how long a session waits for players to come back before it ends
 * @param points         points for first place, second place...
 * @param otherPoints    points for every place after the list
 * @param teamShared     team games: the winning team shares first place and the other second (false: ranked one by one)
 * @param rewards        what the session pays at the end: "play" is participation, "win" first place
 * @param betLine        the line with a player's bet, on the sidebar while the next game is about to start ("" = none)
 * @param voting         players choose the next game in the pause (party.yml "voting")
 * @param perGameRewards each game also pays its own rewards from minigames.yml
 */
record PartySettings(String name, boolean enabled, boolean singleGames, List<String> order, Set<String> disabled, boolean randomise,
                     int minPlayers, int maxPlayers, int countdown, int fullCountdown, int transition, int arenaWait,
                     boolean autoRejoin, int keepGoingWith, int rejoinWait, List<Integer> points, int otherPoints,
                     boolean teamShared, Results.Rewards rewards, boolean perGameRewards, List<String> lobbyTitle,
                     List<String> lobbyLines, List<String> header, boolean gameLines, Stars stars, int perSession,
                     boolean everyArena, boolean endWhenAlone, String betLine, Voting voting, boolean avoidRepeats, boolean winnerOnDiscord) {

    /**
     * The session's coins, stars and bets (party.yml "coins", "stars" and "betting").
     *
     * @param enabled     winning a game outright gives a star
     * @param startCoins  coins everyone starts a session with
     * @param betting     players can bet coins on who wins the next game
     * @param betSeconds  the betting window before the first game (later games: the pause between games)
     * @param payout      a winning bet returns the stake times this
     * @param teamPayout  the same for a team game, where half the players win
     * @param betOnSelf   a player may bet on themselves
     * @param openMenu    the BET menu opens by itself when bets open
     * @param realCoins   bets use players' real balance (betting.coins: balance), not the session's coins
     * @param maxBet      the most one bet may stake with real coins (0 = no limit)
     * @param amounts     the stakes the BET menu offers, besides All in
     * @param brokeCoins  coins a player who ran out gets back after sitting out one game (0 = they don't sit out)
     * @param rejoinCoins coins a player who left and came back starts again with
     */
    record Stars(boolean enabled, int startCoins, boolean betting, int betSeconds, double payout, double teamPayout, boolean betOnSelf,
                 boolean openMenu, boolean realCoins, int maxBet, List<Integer> amounts, int brokeCoins, int rejoinCoins,
                 double payOutRate, boolean betItem, boolean playItem, int boardLines, int resultLines,
                 boolean onWinner, int mostCoins, double mostPayout, double payoutShare) {

        /** One bet for the whole session, on who wins it. False: a bet on each game, or no betting. */
        boolean betsOnWinner() {
            return betting && onWinner;
        }

        /** Bets take players' real coins: always for a bet on the session's winner. */
        boolean betsRealCoins() {
            return onWinner || realCoins;
        }

        /** The most coins in one bet; 0 = no limit. */
        int betLimit() {
            return onWinner ? mostCoins : maxBet;
        }

        /** The real coins a session's coins are worth when paid into a balance (coins.pay-out-rate). */
        long paid(int sessionCoins) {
            return Math.max(0, Math.round(Math.max(0, sessionCoins) * payOutRate));
        }
    }

    /** How many games to choose from, and whether the menu opens by itself. */
    record Voting(boolean enabled, int choices, boolean openMenu) {
    }

    static PartySettings from(Cfg c) {
        PartyScoring.starsFirst = !"coins".equalsIgnoreCase(c.string("scoring.rank-by"));
        List<String> order = new ArrayList<>();
        for (String id : c.lines("games.order")) {
            String key = id.toLowerCase(Locale.ROOT).trim();
            if (!key.isEmpty() && !order.contains(key)) {
                order.add(key);
            }
        }
        Set<String> disabled = new LinkedHashSet<>();
        for (String id : c.lines("games.disabled")) {
            disabled.add(id.toLowerCase(Locale.ROOT).trim());
        }
        List<Integer> points = new ArrayList<>();
        for (String value : c.lines("scoring.points")) {
            try {
                points.add(Math.max(0, Integer.parseInt(value.trim())));
            } catch (NumberFormatException e) {
                c.warn("scoring.points: \"" + value + "\" is not a whole number. It counts as 0.");
                points.add(0);
            }
        }
        if (points.isEmpty()) {
            points = List.of(10, 7, 5, 3, 2, 1);
        }
        int min = c.integer("players.min", 1, 100);
        return new PartySettings(c.string("name"), c.bool("enabled"), c.bool("testing.single-games"), List.copyOf(order), Set.copyOf(disabled),
                c.bool("games.randomise"), min, Math.max(min, c.integer("players.max", 1, 100)),
                c.integer("players.countdown-seconds", 3, 600), c.integer("players.full-countdown-seconds", 1, 600),
                c.integer("between-games.seconds", 2, 60), c.integer("between-games.arena-wait-seconds", 0, 600),
                c.bool("leaving.auto-rejoin"), c.integer("leaving.keep-going-with", 1, 100), c.integer("leaving.wait-seconds", 0, 600),
                List.copyOf(points), c.integer("scoring.other-places", 0, 1000),
                !c.choice("scoring.team-games", "team", "individual").equals("individual"),
                new Results.Rewards(amount(c, "rewards.participation.coins"), amount(c, "rewards.participation.xp"), 0, 0,
                        amount(c, "rewards.first.coins"), amount(c, "rewards.first.xp"), 0, 0,
                        amount(c, "rewards.second.coins"), amount(c, "rewards.second.xp"),
                        amount(c, "rewards.third.coins"), amount(c, "rewards.third.xp")),
                c.bool("rewards.per-game"), List.of(c.string("scoreboard.lobby.title")), List.copyOf(c.lines("scoreboard.lobby.lines")),
                List.copyOf(c.lines("scoreboard.game-header")), c.bool("scoreboard.show-game-lines"),
                new Stars(c.bool("stars.enabled"), c.integer("coins.starting", 0, 100_000),
                        c.bool("betting.enabled"), c.integer("betting.seconds-before-first-game", 0, 120), c.decimal("betting.payout", 1.0, 20.0),
                        c.decimal("betting.team-game-payout", 1.0, 20.0), c.bool("betting.bet-on-yourself"), c.bool("betting.open-menu"),
                        "balance".equalsIgnoreCase(c.string("betting.coins")), c.integer("betting.max-bet", 0, 1_000_000),
                        amounts(c), c.integer("betting.broke-coins", 0, 100_000), c.integer("betting.rejoin-coins", 0, 100_000),
                        c.decimal("coins.pay-out-rate", 0.0, 1.0), c.bool("betting.bet-item"), c.bool("play-item"), c.integer("scoreboard.max-lines", 3, 15), c.integer("scoring.results-shown", 1, 10),
                        !c.choice("betting.type", "session-winner", "each-game").equals("each-game"), c.integer("betting.session.most-coins", 1, 1_000_000),
                        c.decimal("betting.session.most-payout", 1.1, 100.0), c.decimal("betting.session.payout-share", 0.1, 1.0)),
                c.integer("games.per-session", 0, 100), c.bool("games.every-arena"), c.bool("leaving.end-when-one-left"),
                c.string("scoreboard.bet-line"),
                // A bet on the next game needs to know which game that is, so then the order decides.
                new Voting(c.bool("voting.enabled") && !(c.bool("betting.enabled") && c.choice("betting.type", "session-winner", "each-game").equals("each-game")),
                        c.integer("voting.choices", 2, 5), c.bool("voting.open-menu")), c.bool("games.avoid-repeats"),
                c.bool("scoring.winner-on-discord"));
    }

    /** betting.amounts: up to 6 stakes, each 1 or more, smallest first. */
    private static List<Integer> amounts(Cfg c) {
        java.util.TreeSet<Integer> out = new java.util.TreeSet<>();
        for (String v : c.lines("betting.amounts")) {
            try {
                int n = Integer.parseInt(v.trim());
                if (n >= 1 && n <= 1_000_000) {
                    out.add(n);
                }
            } catch (NumberFormatException e) {
                c.warn("betting.amounts: '" + v + "' is not a number. Skipped.");
            }
        }
        if (out.isEmpty()) {
            out.addAll(List.of(5, 15, 50));
        }
        return List.copyOf(out).subList(0, Math.min(6, out.size()));
    }

    private static long amount(Cfg c, String path) {
        ConfigurationSection user = c.user();
        if (user.isSet(path)) {
            if (user.isInt(path) || user.isLong(path)) {
                return Math.max(0, user.getLong(path));
            }
            c.warn(path + " should be a whole number. Using the default.");
        }
        return c.bundled() == null ? 0 : Math.max(0, c.bundled().getLong(path, 0));
    }

    /** The games a session plays: the order without the switched-off ones. */
    List<String> playable() {
        List<String> out = new ArrayList<>(order);
        out.removeAll(disabled);
        return out;
    }
}
