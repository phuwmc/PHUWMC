package com.phuwmc.core.core;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.levels.Progression;
import com.phuwmc.core.network.Network;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.UUID;

/**
 * The game of the week, chosen by the Network Studio: one row in the shared database, kept to by every server's own
 * clock. That game pays more: its place's coins in a Nano Games session, and coins and XP when it is played on its own.
 */
public final class GameWeek {

    static final String FLAG = "game-week";

    /** times: how many times the usual coins and XP. */
    public record Week(String game, double times, long from, long to) {

        public boolean on(long now) {
            return now >= from && now < to;
        }
    }

    private final PHUWMCCore plugin;
    private volatile Week week;

    public GameWeek(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    /** What the database says; null when there is none or it makes no sense. */
    static Week parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            Week w = new Gson().fromJson(json, Week.class);
            return w == null || w.game() == null || !w.game().matches("[a-z0-9_-]{1,40}") || !(w.times() >= 1 && w.times() <= 5) || w.to() <= w.from() ? null : w;
        } catch (JsonSyntaxException e) {
            return null;
        }
    }

    public void start(Network network) {
        network.on(FLAG, e -> read());
        plugin.placeholders().register("game_of_the_week", p -> {
            Week w = week;
            var games = plugin.minigames();
            if (w == null || !w.on(System.currentTimeMillis()) || games == null || games.settings() == null) {
                return "";
            }
            var info = games.settings().games().get(w.game());
            return info == null ? "" : info.name();
        });
        read();
        // The message above is quick; this is for a server that missed it.
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::read, 1200L, 1200L);
    }

    private void read() {
        if (plugin.database() == null || !plugin.database().isOpen()) {
            return;
        }
        plugin.database().query(c -> {
            try (PreparedStatement st = c.prepareStatement("SELECT value FROM network_flags WHERE name = ?")) {
                st.setString(1, FLAG);
                try (ResultSet rs = st.executeQuery()) {
                    return rs.next() ? rs.getString(1) : "";
                }
            }
        }).thenAccept(json -> week = parse(json));
    }

    /** The game of the week's id now, or "". */
    public String game() {
        Week w = week;
        return w != null && w.on(System.currentTimeMillis()) ? w.game() : "";
    }

    /** How many times the usual a game pays now: 1 for every game but the one of the week. Any thread. */
    public double times(String game) {
        Week w = week;
        return w != null && w.game().equals(game) && w.on(System.currentTimeMillis()) ? w.times() : 1;
    }

    /** The same settings for paying, with the game's extra on top of rank and event. */
    public Progression.Context paying(Progression.Context ctx, String game) {
        double times = times(game);
        if (times == 1) {
            return ctx;
        }
        Progression.Boost usual = ctx.boost();
        return new Progression.Context(ctx.coins(), ctx.maxBalance(), ctx.levels(), ctx.curve(), ctx.xpPerHour(), ctx.afkXpPerHour(), ctx.backfill(), ctx.milestones(),
                new Progression.Boost() {
                    public double coins(UUID id) {
                        return usual.coins(id) * times;
                    }

                    public double xp(UUID id) {
                        return usual.xp(id) * times;
                    }
                });
    }
}
