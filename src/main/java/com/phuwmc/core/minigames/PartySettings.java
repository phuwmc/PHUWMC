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
 * party.yml: Party Games, one session that plays every game back to back.
 *
 * @param name           what it is called in chat and on the sidebar
 * @param enabled        Party Games can be joined
 * @param singleGames    not in the shipped file: the automated tests set it to play one game at a time. Always false on a server
 * @param order          the games of a session, in the order they are played
 * @param disabled       games left out of sessions
 * @param randomise      a new order every session
 * @param perSession     how many games a session plays (0 = all of them)
 * @param transition     seconds between one game's result and the next game
 * @param arenaWait      how long a session waits for a game's arena to be free before that game is skipped
 * @param keepGoingWith  fewest players a session carries on with
 * @param rejoinWait     how long a session waits for players to come back before it ends
 * @param points         points for first place, second place...
 * @param otherPoints    points for every place after the list
 * @param teamShared     team games: the winning team shares first place and the other second (false: ranked one by one)
 * @param rewards        what the session pays at the end: "play" is participation, "win" first place
 * @param perGameRewards each game also pays its own rewards from minigames.yml
 */
record PartySettings(String name, boolean enabled, boolean singleGames, List<String> order, Set<String> disabled, boolean randomise,
                     int minPlayers, int maxPlayers, int countdown, int fullCountdown, int transition, int arenaWait,
                     boolean autoRejoin, int keepGoingWith, int rejoinWait, List<Integer> points, int otherPoints,
                     boolean teamShared, Results.Rewards rewards, boolean perGameRewards, List<String> lobbyTitle,
                     List<String> lobbyLines, List<String> header, boolean gameLines, Stars stars, int perSession) {

    /**
     * The session's coins, bets and stars (party.yml "coins", "stars" and "betting").
     *
     * @param enabled     coins buy stars, and the most stars win (false: the most coins win)
     * @param startCoins  coins everyone starts a session with
     * @param firstCost   what a player's first star costs, in coins
     * @param costStep    how much more each star costs than the one before
     * @param bonusWins   bonus stars for winning the most games (0 = none); likewise the most bets won, and one lucky player
     * @param betting     players can bet coins on who wins the next game
     * @param betSeconds  the betting window before the first game (later games: the pause between games)
     * @param payout      a winning bet returns the stake times this
     * @param teamPayout  the same for a team game, where half the players win
     * @param betOnSelf   a player may bet on themselves
     * @param openMenu    the BET menu opens by itself when bets open
     */
    record Stars(boolean enabled, int startCoins, int firstCost, int costStep, int bonusWins, int bonusBets, int bonusLucky,
                 boolean betting, int betSeconds, double payout, double teamPayout, boolean betOnSelf, boolean openMenu) {
    }

    static PartySettings from(Cfg c) {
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
                new Stars(c.bool("stars.enabled"), c.integer("coins.starting", 0, 100_000), c.integer("stars.first-star-costs", 1, 100_000),
                        c.integer("stars.each-star-costs-more", 0, 100_000),
                        c.integer("stars.bonus.most-wins", 0, 100), c.integer("stars.bonus.best-bets", 0, 100), c.integer("stars.bonus.lucky", 0, 100),
                        c.bool("betting.enabled"), c.integer("betting.seconds-before-first-game", 0, 120), c.decimal("betting.payout", 1.0, 20.0),
                        c.decimal("betting.team-game-payout", 1.0, 20.0), c.bool("betting.bet-on-yourself"), c.bool("betting.open-menu")),
                c.integer("games.per-session", 0, 100));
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
