package com.phuwmc.core.cosmetics;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.network.Network;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Reads the cosmetics made in the Network Studio, tells the Studio which ones this server has, and draws them. */
public final class MadeCosmetics {

    private static final double SEEN = 48;

    private static final Map<String, Sound> SOUNDS = Map.of(
            "sparkle", Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, "chime", Sound.BLOCK_AMETHYST_BLOCK_CHIME, "level", Sound.ENTITY_PLAYER_LEVELUP,
            "pop", Sound.ENTITY_EXPERIENCE_ORB_PICKUP, "boom", Sound.ENTITY_GENERIC_EXPLODE, "totem", Sound.ITEM_TOTEM_USE, "souls", Sound.PARTICLE_SOUL_ESCAPE,
            "bell", Sound.BLOCK_BELL_USE, "roar", Sound.ENTITY_ENDER_DRAGON_GROWL, "teleport", Sound.ENTITY_ENDERMAN_TELEPORT);

    private final PHUWMCCore plugin;
    private volatile String last = "";
    private volatile Made.File file = new Made.File(0, List.of());

    public MadeCosmetics(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    /** What was made in the Studio, and the tags for mastering a game and for having been there. */
    List<Made> list() {
        List<Made> all = new java.util.ArrayList<>(file.list());
        if (plugin.cosmetics() != null) {
            all.addAll(plugin.cosmetics().tags().made());
        }
        // (Not asking whether it is on: it adds its tags while it is starting. Switched off it has none.)
        var mastery = plugin.mastery();
        if (mastery != null) {
            all.addAll(mastery.tags());
        }
        return all;
    }

    public void start(Network network) {
        network.on(Made.FLAG, e -> read());
        network.statusPart("made", () -> {
            var module = plugin.cosmetics();
            return Map.of("rev", String.valueOf(file.rev()), "count", String.valueOf(file.list().size()), "on", String.valueOf(module != null && module.isEnabled()));
        });
        read();
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::read, 1200L, 1200L);
    }

    private void read() {
        if (plugin.database() == null || !plugin.database().isOpen()) {
            return;
        }
        plugin.database().query(c -> {
            try (PreparedStatement st = c.prepareStatement("SELECT value FROM network_flags WHERE name = ?")) {
                st.setString(1, Made.FLAG);
                try (ResultSet rs = st.executeQuery()) {
                    return rs.next() ? rs.getString(1) : "";
                }
            }
        }).thenAccept(json -> plugin.sync(() -> {
            String now = json == null ? "" : json;
            if (now.equals(last)) {
                return;
            }
            last = now;
            file = Made.parse(now);
            var module = plugin.cosmetics();
            if (module != null) {
                module.addMade();
            }
            plugin.getLogger().info("[Cosmetics] " + file.list().size() + " cosmetics made in the Network Studio.");
        }));
    }

    static void trail(Made m, Player p, List<Player> viewers, long tick, double[] stepDistance, double moved) {
        if (viewers.isEmpty()) {
            return;
        }
        for (Made.Layer l : m.layers()) {
            Trails.draw(new Trails.Style(List.of(l.particle()), Trails.Mode.valueOf(l.motion()), Made.colours(l.colours()), l.amount(), (float) l.size()),
                    p, viewers, tick, stepDistance, moved);
        }
    }

    static void arrow(Made m, Location at, Vector flight, List<Player> viewers, long tick) {
        if (viewers.isEmpty()) {
            return;
        }
        for (Made.Layer l : m.layers()) {
            Color colour = colour(l, tick);
            if (!l.motion().equals("SPIRAL")) {
                double spread = l.motion().equals("CLOUD") ? 0.18 : 0.03;
                Trails.spawn(viewers, l.particle(), at, l.amount(), spread, spread, spread, 0, colour, (float) l.size());
                continue;
            }
            // Round the way it flies: two directions across it.
            Vector way = flight.lengthSquared() < 1e-6 ? new Vector(0, 0, 1) : flight.clone().normalize();
            Vector side = Math.abs(way.getY()) > 0.95 ? new Vector(1, 0, 0) : way.clone().crossProduct(new Vector(0, 1, 0)).normalize();
            Vector up = side.clone().crossProduct(way);
            for (int k = 0; k < l.amount(); k++) {
                double a = tick * 0.9 + k * 2 * Math.PI / l.amount();
                Location where = at.clone().add(side.clone().multiply(Math.cos(a) * 0.35)).add(up.clone().multiply(Math.sin(a) * 0.35));
                Trails.spawn(viewers, l.particle(), where, 1, 0, 0, 0, 0, colour, (float) l.size());
            }
        }
    }

    private static Color colour(Made.Layer l, long n) {
        List<Color> all = Made.colours(l.colours());
        return all.isEmpty() ? null : all.get((int) Math.floorMod(n, (long) all.size()));
    }

    /** A win or kill effect, where the feet were. */
    void play(Made m, Location where) {
        Location at = where.clone();
        Sound sound = m.sound() == null ? null : SOUNDS.get(m.sound());
        if (sound != null) {
            at.getWorld().playSound(at, sound, 1f, 1f);
        }
        int length = Shapes.length(m.kind());
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= length || at.getWorld() == null) {
                    cancel();
                    return;
                }
                List<Player> viewers = at.getWorld().getPlayers().stream().filter(v -> v.getLocation().distanceSquared(at) <= SEEN * SEEN).toList();
                ThreadLocalRandom r = ThreadLocalRandom.current();
                for (Made.Layer l : m.layers()) {
                    int i = 0;
                    for (double[] o : Shapes.at(l.motion(), t, l.amount(), r::nextDouble)) {
                        Trails.spawn(viewers, l.particle(), at.clone().add(o[0], o[1], o[2]), 1, 0, 0, 0, 0, colour(l, t + i++), (float) l.size());
                    }
                }
                t++;
            }
        }.runTaskTimer(plugin, 0, 1);
    }
}
