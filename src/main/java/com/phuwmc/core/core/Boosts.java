package com.phuwmc.core.core;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.network.Network;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Events planned in the Network Studio: more coins or XP for a while (double coins on Saturday evening). The plan
 * is one row in the shared database, so every server keeps to it by its own clock, also when the Studio is off.
 * It counts for what players earn by playing, on top of their rank's own multiplier; never for gifts.
 */
public final class Boosts implements Listener {

    static final String FLAG = "boosts";
    private static final long DAY = 24 * 3600_000L;

    /** One event. repeatDays: 0 = once, 1 = every day, 7 = every week. */
    public record Boost(String id, String name, double coins, double xp, long from, long to, int repeatDays) {

        boolean sound() {
            return id != null && name != null && to > from && coins >= 1 && coins <= 10 && xp >= 1 && xp <= 10
                    && (repeatDays == 0 || repeatDays == 1 || repeatDays == 7) && (repeatDays == 0 || to - from < repeatDays * DAY);
        }

        /** When the time it is on now, or else the next one, begins (its last one once it is over for good). */
        public long start(long now) {
            if (repeatDays == 0 || now < to) {
                return from;
            }
            long every = repeatDays * DAY;
            return from + ((now - to) / every + 1) * every;
        }

        public long end(long now) {
            return start(now) + (to - from);
        }

        public boolean on(long now) {
            return now >= start(now) && now < end(now);
        }
    }

    private final PHUWMCCore plugin;
    private volatile List<Boost> plan = List.of();
    private Set<String> running;
    private final Set<String> told = new HashSet<>();

    public Boosts(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    /** The plan in the database's words; anything that makes no sense is left out. */
    static List<Boost> parse(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<Boost> all = new Gson().fromJson(json, new TypeToken<List<Boost>>() { }.getType());
            return all == null ? List.of() : all.stream().filter(b -> b != null && b.sound()).toList();
        } catch (JsonSyntaxException e) {
            return List.of();
        }
    }

    /** How many times the usual coins now. Two at once don't multiply: the biggest counts. Any thread. */
    public double coins(long now) {
        double most = 1;
        for (Boost b : plan) {
            most = b.on(now) ? Math.max(most, b.coins()) : most;
        }
        return most;
    }

    public double xp(long now) {
        double most = 1;
        for (Boost b : plan) {
            most = b.on(now) ? Math.max(most, b.xp()) : most;
        }
        return most;
    }

    public void start(Network network) {
        network.on(FLAG, e -> read());
        network.statusPart("event", () -> {
            long now = System.currentTimeMillis();
            return java.util.Map.of("on", String.join(", ", plan.stream().filter(b -> b.on(now)).map(Boost::name).toList()));
        });
        plugin.placeholders().register("event", p -> {
            long now = System.currentTimeMillis();
            return plan.stream().filter(b -> b.on(now)).map(Boost::name).findFirst().orElse("");
        });
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        read();
        // The message above is quick; this is for a server that missed it.
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::read, 1200L, 1200L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 40L, 20L);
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
        }).thenAccept(json -> plan = parse(json));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        Set<String> on = new HashSet<>();
        for (Boost b : plan) {
            if (b.on(now)) {
                on.add(b.id());
                if (running != null && !running.contains(b.id())) {
                    tell("boosts.started", b, b.end(now) - now);
                }
            } else if (b.start(now) > now) {
                for (int minutes : new int[]{60, 10, 1}) {
                    long left = b.start(now) - now;
                    if (left <= minutes * 60_000L && left > (minutes - 1) * 60_000L && told.add(b.id() + "@" + b.start(now) + "/" + minutes)) {
                        tell("boosts.soon", b, minutes * 60_000L);
                    }
                }
            }
            if (running != null && running.contains(b.id()) && !b.on(now)) {
                tell("boosts.ended", b, 0);
            }
        }
        // What was already on when this server started is not announced again; players hear of it as they join.
        running = on;
    }

    private void tell(String key, Boost b, long left) {
        plugin.getLogger().info("[Event] " + key.substring(key.indexOf('.') + 1) + ": " + b.name());
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            tell(p, key, b, left);
        }
    }

    private void tell(Player p, String key, Boost b, long left) {
        plugin.messages().send(p, key, Placeholder.component("event", Text.parse(b.name())),
                Placeholder.unparsed("time", Restarts.words(Math.max(1, Math.round(left / 60_000.0)))));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            long now = System.currentTimeMillis();
            for (Boost b : plan) {
                if (b.on(now) && event.getPlayer().isOnline()) {
                    tell(event.getPlayer(), "boosts.active", b, b.end(now) - now);
                }
            }
        }, 60L);
    }
}
