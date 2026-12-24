package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Maintenance mode (/maintenance on|off): only staff can be on the server, everyone else is told why,
 * and the server list shows the maintenance MOTD (motd.yml). It is kept in the database, so it survives
 * a restart, and on a network one command covers every server.
 */
public final class Maintenance implements Listener {

    public static final String USE = "phuwmc.maintenance", JOIN = "phuwmc.maintenance.join";
    private static final String KEY = "maintenance";
    private static final String DEFAULT = "<red><bold>Down for maintenance</bold></red>\n<gray>We'll be back soon.";

    private final PHUWMCCore plugin;
    private volatile boolean on;
    private volatile String message = "";

    public Maintenance(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    public boolean on() {
        return on;
    }

    /** What a player who can't join sees (MiniMessage). */
    public String message() {
        return message.isBlank() ? DEFAULT : message;
    }

    /** At startup (blocks briefly), then listens: on a network another server may switch it. */
    public void start() {
        Database db = plugin.database();
        if (db == null || !db.isOpen()) {
            return;
        }
        try {
            apply(db.query(Maintenance::read).get(10, TimeUnit.SECONDS));
        } catch (Exception e) {
            plugin.getLogger().warning("[Maintenance] Could not read whether maintenance mode is on: " + e.getMessage());
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        var net = plugin.network();
        if (net != null && net.active()) {
            net.on("maintenance", e -> refresh());
            // A missed message must not leave one server open: look again every 30 seconds.
            plugin.getServer().getScheduler().runTaskTimer(plugin, this::refresh, 600L, 600L);
        }
        if (on) {
            plugin.getLogger().warning("[Maintenance] Maintenance mode is ON: only staff can join. /maintenance off opens the server again.");
        }
    }

    private static String read(java.sql.Connection c) throws java.sql.SQLException {
        try (PreparedStatement st = c.prepareStatement("SELECT value FROM network_flags WHERE name = ?")) {
            st.setString(1, KEY);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? String.valueOf(rs.getString(1)) : null;
            }
        }
    }

    private void refresh() {
        Database db = plugin.database();
        if (db == null || !db.isOpen()) {
            return;
        }
        db.query(Maintenance::read).whenComplete((value, error) -> plugin.sync(() -> {
            if (error == null) {
                boolean was = on;
                apply(value);
                if (on && !was) {
                    plugin.getLogger().warning("[Maintenance] Maintenance mode was switched ON from another server.");
                    clear();
                } else if (!on && was) {
                    plugin.getLogger().info("[Maintenance] Maintenance mode was switched off from another server.");
                }
            }
        }));
    }

    /** value: null = off; otherwise the message ("" = the default one). */
    private void apply(String value) {
        on = value != null;
        message = value == null || value.equals("null") ? "" : value;
    }

    /** Switches it, here and (on a network) everywhere. */
    public void set(CommandSender sender, boolean wanted, String text) {
        Database db = plugin.database();
        if (db == null || !db.isOpen()) {
            plugin.messages().sendText(sender, "error", "Maintenance mode needs the database, which isn't open (/phuwmc check).");
            return;
        }
        String value = text == null ? "" : text.trim();
        db.query(c -> {
            try (PreparedStatement st = c.prepareStatement("DELETE FROM network_flags WHERE name = ?")) {
                st.setString(1, KEY);
                st.executeUpdate();
            }
            if (wanted) {
                try (PreparedStatement st = c.prepareStatement("INSERT INTO network_flags (name, value, updated) VALUES (?, ?, ?)")) {
                    st.setString(1, KEY);
                    st.setString(2, value);
                    st.setLong(3, System.currentTimeMillis());
                    st.executeUpdate();
                }
            }
            return null;
        }).whenComplete((v, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.messages().sendText(sender, "error", "Maintenance mode could not be changed: " + Text.escape(String.valueOf(error.getMessage())));
                return;
            }
            apply(wanted ? value : null);
            var net = plugin.network();
            boolean network = net != null && net.active();
            if (network) {
                net.publish("maintenance", null, wanted ? "on" : "off");
            }
            plugin.getLogger().warning("[Maintenance] " + sender.getName() + " switched maintenance mode " + (wanted ? "ON" : "off") + ".");
            if (plugin.coreSettings().discord().maintenance()) {
                plugin.discord().post(wanted ? ":construction: maintenance mode was switched **on** by " + sender.getName() + ": only staff can join."
                        : ":unlock: maintenance mode was switched **off** by " + sender.getName() + ".");
            }
            plugin.discord().say(!wanted, "Nano Games", wanted ? "🚧 is closed for maintenance. Only staff can join." : "🔓 maintenance is over. Everyone can join again!");
            if (wanted) {
                int sent = clear();
                plugin.messages().sendText(sender, "success", "Maintenance mode is <red>ON</red>" + (network ? " on every server" : "") + ": only staff can join."
                        + (sent > 0 ? " " + sent + " player(s) here were sent off." : "") + " <white>/maintenance off</white> opens it again.");
            } else {
                plugin.messages().sendText(sender, "success", "Maintenance mode is <green>off</green>" + (network ? " on every server" : "") + ": everyone can join again.");
            }
        }));
    }

    /** Sends off everyone here who may not be on during maintenance. Returns how many. */
    private int clear() {
        List<Player> out = new ArrayList<>();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (!allowed(p)) {
                out.add(p);
            }
        }
        Component why = screen();
        out.forEach(p -> plugin.kick(p, why));
        return out.size();
    }

    private static boolean allowed(Player p) {
        return p.isOp() || p.hasPermission(JOIN);
    }

    private Component screen() {
        return Text.parse(message());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (!on) {
            return;
        }
        Player p = event.getPlayer();
        // A tick later: the player's rank permissions are in place by then.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!on || !p.isOnline()) {
                return;
            }
            if (allowed(p)) {
                plugin.messages().sendText(p, "info", "<red>Maintenance mode is on.</red> Only staff can join. <white>/maintenance off</white> opens the server again.");
            } else {
                plugin.kick(p, screen());
            }
        });
    }

    /** /maintenance [on [message] | off] */
    public static final class Command extends CoreCommand {
        public Command(PHUWMCCore plugin) {
            super(plugin, "maintenance", "Only staff can join while it is on", List.of(), null, USE);
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Maintenance m = plugin.maintenance();
            if (args.length == 0 || !(args[0].equalsIgnoreCase("on") || args[0].equalsIgnoreCase("off"))) {
                messages().sendText(sender, "info", "Maintenance mode is " + (m.on() ? "<red>ON</red>: only staff can join." : "<green>off</green>.")
                        + " <white>/maintenance on [message]</white> or <white>/maintenance off</white>.");
                if (m.on()) {
                    sender.sendMessage(Text.parse("<gray>Players see: <message>", Placeholder.component("message", Text.parse(m.message().replace("\n", " ")))));
                }
                return;
            }
            boolean wanted = args[0].equalsIgnoreCase("on");
            m.set(sender, wanted, args.length > 1 ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) : "");
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? List.of("on", "off") : List.of();
        }
    }
}
