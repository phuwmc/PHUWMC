package com.phuwmc.core.spawn;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Who has hidden everyone else with /hideplayers. Kept in memory only: nothing is written to the
 * database or a file, so a restart clears it too.
 *
 * It lasts only for the player's current visit. Leaving the server (quitting, being kicked, or a
 * timeout) clears it, and so does joining, so a player always comes back seeing everyone. That
 * also covers a player who lost the /hideplayers permission (Patron) while away.
 *
 * What other players see isn't affected: the toggle only hides players from the one who used it.
 */
final class HidePlayersState {

    private final Set<UUID> hiding = new HashSet<>();

    /** /hideplayers: switches the player's state. @return true if they now hide others */
    boolean toggle(UUID viewer) {
        if (hiding.remove(viewer)) {
            return false;
        }
        hiding.add(viewer);
        return true;
    }

    /** The player left the server (quit or kick): forget their toggle. */
    void left(UUID player) {
        hiding.remove(player);
    }

    /**
     * The player joined: a fresh visit starts with everyone visible. Normally quit already cleared
     * it; this also covers a session that ended without a quit event.
     */
    void joined(UUID player) {
        hiding.remove(player);
    }

    boolean isHiding(UUID viewer) {
        return hiding.contains(viewer);
    }

    Collection<UUID> viewers() {
        return Set.copyOf(hiding);
    }

    void clear() {
        hiding.clear();
    }
}
