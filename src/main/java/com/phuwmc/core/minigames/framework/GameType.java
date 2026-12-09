package com.phuwmc.core.minigames.framework;

/**
 * One minigame, as the framework sees it. A game registers itself with the
 * {@link GameRegistry}; menus, NPC joining, queues, arenas, statistics and rewards then work
 * for it without knowing its rules. How it looks in menus (name, icon, description, whether it
 * is switched on) comes from minigames.yml, see {@link GameInfo}.
 */
public interface GameType {

    /** The id used in commands, files and the database, e.g. "pillars". Lower case, no spaces. */
    String id();

    /** Fewest players a match can start with, unless minigames.yml says otherwise. */
    int defaultMinPlayers();

    /** Most players in one match. */
    int maxPlayers();

    /** What an arena for this game must have. */
    ArenaRequirements requirements();
}
