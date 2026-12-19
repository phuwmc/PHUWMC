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

    /** Reads the game's own settings file. Called when the module starts and on every reload. */
    default com.phuwmc.core.core.ReloadResult reload(com.phuwmc.core.PHUWMCCore plugin) {
        return com.phuwmc.core.core.ReloadResult.SUCCESS;
    }

    /** The match scoreboard: title frames and lines (MiniMessage, with %mg_...% placeholders). Empty = none. */
    default java.util.List<String> scoreboardTitle() {
        return java.util.List.of();
    }

    default java.util.List<String> scoreboardLines() {
        return java.util.List.of();
    }

    /**
     * What Party Games players bet on before this game: its teams or roles. Empty = they bet on
     * a player to win it. Each side's key is what its matches' {@link Match#betWinner()} returns.
     */
    default java.util.List<BetSide> betSides() {
        return java.util.List.of();
    }

    /** A new match of this game in an arena. The framework fills it with players and runs it. */
    Match createMatch(com.phuwmc.core.minigames.MinigamesModule minigames, Arena arena);
}
