package com.phuwmc.core.worlds;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Who may enter a world (worlds.yml). Kept apart from Bukkit so it can be tested on its own.
 *
 * A world worlds.yml doesn't list is open (arena worlds, worlds made outside /worlds). A listed world
 * is open to the ranks and tags in its "access" list, or to everyone with "*". The operator rank
 * (ranks.yml op-rank) and players with phuwmc.worlds.bypass can always enter.
 */
public final class WorldAccess {

    public static final String EVERYONE = "*";

    private WorldAccess() {
    }

    /**
     * @param listed  whether worlds.yml lists this world
     * @param access  its access list (rank or tag ids, or "*")
     * @param rank    the player's rank id
     * @param tags    the player's tag ids
     * @param bypass  the player is the operator rank or has the bypass permission
     */
    public static boolean allowed(boolean listed, Collection<String> access, String rank, Collection<String> tags, boolean bypass) {
        if (!listed || bypass) {
            return true;
        }
        for (String a : access) {
            String id = a.trim().toLowerCase(Locale.ROOT);
            if (id.equals(EVERYONE) || id.equalsIgnoreCase(rank)) {
                return true;
            }
            for (String t : tags) {
                if (id.equalsIgnoreCase(t)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A world name /worlds accepts: letters, digits, _ and -, 1 to 32 characters. */
    public static boolean validName(String name) {
        return name != null && name.matches("[A-Za-z0-9_-]{1,32}");
    }

    /** The access list with one id switched on or off ("*" stands for every rank). */
    public static List<String> toggled(List<String> access, String id, boolean on) {
        List<String> out = new java.util.ArrayList<>();
        for (String a : access) {
            if (!a.equalsIgnoreCase(id)) {
                out.add(a);
            }
        }
        if (on) {
            out.add(id.toLowerCase(Locale.ROOT));
        }
        return out;
    }
}
