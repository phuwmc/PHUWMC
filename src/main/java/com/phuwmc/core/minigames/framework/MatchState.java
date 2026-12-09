package com.phuwmc.core.minigames.framework;

/** Where a match (and the arena it uses) is in its life. */
public enum MatchState {
    /** Players are gathering in the waiting lobby. */
    WAITING,
    /** Players are in the arena, held until the start countdown ends. */
    STARTING,
    /** The game is being played. */
    RUNNING,
    /** There is a result; the summary shows, then players go back to the hub. */
    ENDING,
    /** The arena is being put back as it was. Nobody can join it. */
    RESETTING
}
