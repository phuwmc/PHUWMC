package com.phuwmc.core.minigames.ctw;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The rules of Capture the Wool that need no server: where each team's wool is, who may take
 * it, what counts as a capture, the score, and the once-only bonuses. Every change of state
 * goes through here, so a wool is always in exactly one place (at its base, carried by one
 * player, or dropped) and one wool can never be scored twice. Tested on its own.
 */
public final class WoolRules {

    public enum Team {
        RED, BLUE;

        public Team other() {
            return this == RED ? BLUE : RED;
        }
    }

    /** Where a wool is. */
    public enum State { BASE, CARRIED, DROPPED }

    /** One team's wool. */
    public static final class Wool {
        private final Team owner;
        private State state = State.BASE;
        private UUID carrier;
        private int droppedFor;

        Wool(Team owner) {
            this.owner = owner;
        }

        public Team owner() {
            return owner;
        }

        public State state() {
            return state;
        }

        /** Who is carrying it, or null. */
        public UUID carrier() {
            return carrier;
        }

        /** Seconds it has been lying where it was dropped. */
        public int droppedFor() {
            return droppedFor;
        }
    }

    private final int target, perfectMinPlayers;
    private final Map<Team, Wool> wools = new EnumMap<>(Team.class);
    private final Map<Team, Integer> score = new EnumMap<>(Team.class);
    private final Map<UUID, Integer> captures = new HashMap<>();
    private final Set<UUID> perfect = new HashSet<>();
    private UUID firstBowKill;

    /**
     * @param target            captures a team needs to win (at least 1)
     * @param perfectMinPlayers the fewest players a match must have started with for a perfect run to count
     */
    public WoolRules(int target, int perfectMinPlayers) {
        this.target = Math.max(1, target);
        this.perfectMinPlayers = perfectMinPlayers;
        for (Team t : Team.values()) {
            wools.put(t, new Wool(t));
            score.put(t, 0);
        }
    }

    public int target() {
        return target;
    }

    public Wool wool(Team owner) {
        return wools.get(owner);
    }

    public int score(Team team) {
        return score.get(team);
    }

    public boolean won(Team team) {
        return score.get(team) >= target;
    }

    /** How many wool a player has captured in this match. */
    public int captures(UUID player) {
        return captures.getOrDefault(player, 0);
    }

    /** The wool a player is carrying, or null. */
    public Wool carriedBy(UUID player) {
        for (Wool w : wools.values()) {
            if (w.state == State.CARRIED && player.equals(w.carrier)) {
                return w;
            }
        }
        return null;
    }

    /**
     * A player takes a wool, from its base or from where it was dropped. Only a player of the other
     * team can, only when nobody is carrying it, and only while that player's team still needs a capture.
     */
    public boolean take(Team woolOf, UUID player, Team playerTeam) {
        Wool w = wools.get(woolOf);
        if (playerTeam == null || playerTeam == woolOf || w.state == State.CARRIED || won(playerTeam) || carriedBy(player) != null) {
            return false;
        }
        w.state = State.CARRIED;
        w.carrier = player;
        w.droppedFor = 0;
        return true;
    }

    /** The carrier died or left: the wool lies where they were. False when nobody was carrying it. */
    public boolean drop(Team woolOf) {
        Wool w = wools.get(woolOf);
        if (w.state != State.CARRIED) {
            return false;
        }
        w.state = State.DROPPED;
        w.carrier = null;
        w.droppedFor = 0;
        return true;
    }

    /** The wool goes back to its base. False when it was already there. */
    public boolean home(Team woolOf) {
        Wool w = wools.get(woolOf);
        if (w.state == State.BASE) {
            return false;
        }
        w.state = State.BASE;
        w.carrier = null;
        w.droppedFor = 0;
        return true;
    }

    /**
     * One second passes for a dropped wool. True = it has lain there for {@code returnAfter} seconds and
     * is back at its base now (0 = it never goes back by itself).
     */
    public boolean dropSecond(Team woolOf, int returnAfter) {
        Wool w = wools.get(woolOf);
        if (w.state != State.DROPPED) {
            return false;
        }
        w.droppedFor++;
        return returnAfter > 0 && w.droppedFor >= returnAfter && home(woolOf);
    }

    /**
     * The carrier puts the wool into their own team's monument. It counts only when this player is the
     * one carrying this wool, it is the other team's, and their team hasn't won yet; then the wool is
     * back at its base and can be taken again.
     *
     * @return the team's new score, or -1 when it doesn't count
     */
    public int capture(Team woolOf, UUID player, Team playerTeam) {
        Wool w = wools.get(woolOf);
        if (playerTeam == null || playerTeam == woolOf || w.state != State.CARRIED || !player.equals(w.carrier) || won(playerTeam)) {
            return -1;
        }
        w.state = State.BASE;
        w.carrier = null;
        w.droppedFor = 0;
        captures.merge(player, 1, Integer::sum);
        return score.merge(playerTeam, 1, Integer::sum);
    }

    /**
     * Whether this player has just completed a perfect run: every capture their team needed was theirs,
     * in a match that started with enough players. True once per player per match.
     */
    public boolean perfectRun(UUID player, int playersAtStart) {
        if (playersAtStart < perfectMinPlayers || captures(player) < target || perfect.contains(player)) {
            return false;
        }
        perfect.add(player);
        return true;
    }

    public boolean hadPerfectRun(UUID player) {
        return perfect.contains(player);
    }

    /** The first kill with a bow in the match: true for the first player this is asked for, never again. */
    public boolean claimFirstBowKill(UUID player) {
        if (firstBowKill != null) {
            return false;
        }
        firstBowKill = player;
        return true;
    }

    public boolean hasFirstBowKill(UUID player) {
        return player.equals(firstBowKill);
    }
}
