package com.phuwmc.velocity;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What each server says about its players' tab-list lines, and from that, who should be added to whose
 * list. Kept apart from the proxy so it can be tested without one.
 */
public final class TabData {

    /** One player's line, as their own server shows it: the name with its rank tag (a chat-component JSON) and where it sorts. */
    public record Line(String server, String name, String display, int order) {
    }

    private final Map<UUID, Line> lines = new LinkedHashMap<>();

    /**
     * A server's message: every player it shows in its tab list (vanished staff are left out by the server).
     * Players it listed before and no longer lists are forgotten. Returns false when the message can't be read.
     */
    public synchronized boolean accept(String server, byte[] message) {
        List<Object[]> read = new ArrayList<>();
        try {
            JsonObject o = JsonParser.parseString(new String(message, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray players = o.getAsJsonArray("players");
            for (JsonElement e : players) {
                JsonObject p = e.getAsJsonObject();
                read.add(new Object[]{UUID.fromString(p.get("u").getAsString()),
                        new Line(server, p.get("n").getAsString(), p.get("d").getAsString(), p.has("o") ? p.get("o").getAsInt() : 0)});
            }
        } catch (RuntimeException e) {
            return false;
        }
        lines.values().removeIf(l -> l.server().equals(server));
        for (Object[] r : read) {
            lines.put((UUID) r[0], (Line) r[1]);
        }
        return true;
    }

    public synchronized void forget(UUID player) {
        lines.remove(player);
    }

    public synchronized Line line(UUID player) {
        return lines.get(player);
    }

    /**
     * Who a viewer should see from the other servers.
     *
     * @param viewerServer the server the viewer is on
     * @param online       every player on the proxy and the server each is on now
     * @return the players to show, with their lines: on another server than the viewer, and listed by that server
     */
    public synchronized Map<UUID, Line> wanted(UUID viewer, String viewerServer, Map<UUID, String> online) {
        Map<UUID, Line> out = new LinkedHashMap<>();
        for (Map.Entry<UUID, String> e : online.entrySet()) {
            Line line = lines.get(e.getKey());
            if (e.getKey().equals(viewer) || e.getValue() == null || e.getValue().equals(viewerServer)
                    || line == null || !line.server().equals(e.getValue())) {
                continue;
            }
            out.put(e.getKey(), line);
        }
        return out;
    }

    /** The entries that were added for a viewer and should go: no longer wanted. */
    public static Set<UUID> stale(Set<UUID> added, Set<UUID> wanted) {
        Set<UUID> out = new HashSet<>(added);
        out.removeAll(wanted);
        return out;
    }
}
