package com.phuwmc.core.moderation;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Forms;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Player reports: /report picks a player from a menu, a pop-up asks what happened, staff are
 * told at once and the report waits in /mod until someone marks it handled. Kept in PHUWMC's
 * database (table reports).
 */
public final class Reports {

    public static final String USE = "phuwmc.report";

    public record Report(long id, UUID reporter, String reporterName, UUID target, String targetName, String reason, long created) {
    }

    public record Settings(boolean enabled, int cooldownSeconds, int minLength, int maxLength, List<Sounds.Entry> sound) {
        static Settings from(Cfg c) {
            return new Settings(c.bool("reports.enabled"), c.integer("reports.cooldown-seconds", 0, 86_400),
                    c.integer("reports.min-length", 1, 100), c.integer("reports.max-length", 20, 256), Sounds.parse(c, "reports.staff-sound"));
        }
    }

    private final PHUWMCCore plugin;
    private volatile Settings settings;
    private final Map<UUID, Long> lastReport = new ConcurrentHashMap<>();

    Reports(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    void update(Settings s) {
        this.settings = s;
    }

    Settings settings() {
        return settings;
    }

    // ---- The database ---------------------------------------------------------------------

    static long add(Connection c, Report r) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT INTO reports (reporter, reporter_name, target, target_name, reason, created)"
                + " VALUES (?, ?, ?, ?, ?, ?)", java.sql.Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, r.reporter().toString());
            s.setString(2, r.reporterName());
            s.setString(3, r.target().toString());
            s.setString(4, r.targetName());
            s.setString(5, r.reason());
            s.setLong(6, r.created());
            s.executeUpdate();
            try (ResultSet keys = s.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0;
            }
        }
    }

    /** Reports nobody has handled yet, the newest first. */
    static List<Report> open(Connection c) throws SQLException {
        List<Report> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT id, reporter, reporter_name, target, target_name, reason, created FROM reports"
                + " WHERE handled_at IS NULL ORDER BY created DESC, id DESC LIMIT 500"); ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                out.add(new Report(rs.getLong(1), UUID.fromString(rs.getString(2)), rs.getString(3), UUID.fromString(rs.getString(4)),
                        rs.getString(5), rs.getString(6), rs.getLong(7)));
            }
        }
        return out;
    }

    static int countOpen(Connection c) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM reports WHERE handled_at IS NULL"); ResultSet rs = s.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /** Marks a report handled. False when someone else already did. */
    static boolean handle(Connection c, long id, String by, long now) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("UPDATE reports SET handled_by = ?, handled_at = ? WHERE id = ? AND handled_at IS NULL")) {
            s.setString(1, by);
            s.setLong(2, now);
            s.setLong(3, id);
            return s.executeUpdate() > 0;
        }
    }

    // ---- Reporting ------------------------------------------------------------------------

    /** What a typed reason becomes: one line, single spaces, cut to the longest allowed. */
    static String clean(String typed, int max) {
        String t = typed == null ? "" : typed.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        return t.length() > max ? t.substring(0, max).trim() : t;
    }

    /** Seconds until this player may report again (0 = now). */
    long wait(UUID reporter, long now) {
        Long last = lastReport.get(reporter);
        long left = last == null ? 0 : settings.cooldownSeconds() * 1000L - (now - last);
        return Math.max(0, (left + 999) / 1000);
    }

    /** The pop-up asking what happened. */
    void ask(Player reporter, Player target) {
        UUID id = target.getUniqueId();
        String name = target.getName();
        var who = Placeholder.unparsed("player", name);
        Forms.show(plugin, reporter, plugin.messages().get("reports.form-title", who), List.of(plugin.messages().get("reports.form-body", who)),
                List.of(Forms.text("reason", plugin.messages().get("reports.form-label", who), "", settings.maxLength())),
                plugin.messages().get("reports.form-send"), plugin.messages().get("reports.form-cancel"),
                (p, view) -> file(p, id, name, view.getText("reason")), null);
    }

    /** Files a report: saved, the reporter told, staff pinged. */
    void file(Player reporter, UUID target, String targetName, String typed) {
        Settings s = settings;
        String reason = clean(typed, s.maxLength());
        if (reason.length() < s.minLength()) {
            plugin.messages().send(reporter, "reports.too-short");
            return;
        }
        long now = System.currentTimeMillis();
        long wait = wait(reporter.getUniqueId(), now);
        if (wait > 0) {
            plugin.messages().send(reporter, "reports.cooldown", Placeholder.unparsed("seconds", String.valueOf(wait)));
            return;
        }
        lastReport.put(reporter.getUniqueId(), now);
        Report r = new Report(0, reporter.getUniqueId(), reporter.getName(), target, targetName, reason, now);
        plugin.database().transaction(c -> add(c, r)).whenComplete((id, error) -> plugin.sync(() -> {
            if (error != null) {
                lastReport.remove(r.reporter());
                plugin.getLogger().warning("[Reports] Could not save " + r.reporterName() + "'s report of " + targetName + ": " + error.getMessage());
                if (reporter.isOnline()) {
                    plugin.messages().send(reporter, "storage-error");
                }
                return;
            }
            plugin.getLogger().info("[Reports] #" + id + " " + r.reporterName() + " reported " + targetName + ": " + reason);
            if (reporter.isOnline()) {
                plugin.messages().send(reporter, "reports.sent", Placeholder.unparsed("player", targetName));
            }
            Component line = plugin.messages().get("reports.staff", Placeholder.unparsed("reporter", r.reporterName()),
                    Placeholder.unparsed("player", targetName), Placeholder.unparsed("reason", reason), Placeholder.unparsed("id", String.valueOf(id)));
            for (Player staff : plugin.getServer().getOnlinePlayers()) {
                if (staff.hasPermission(ModerationGui.USE)) {
                    staff.sendMessage(line);
                    Sounds.play(staff, s.sound());
                }
            }
        }));
    }

    void forget(UUID player) {
        lastReport.remove(player);
    }

    /** /report [player] [what happened] */
    static final class Command extends CoreCommand {
        private final ModerationModule m;

        Command(PHUWMCCore plugin, ModerationModule m) {
            super(plugin, "report", "Report a player to the staff", List.of(), "moderation", USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Reports reports = m.reports();
            if (!(sender instanceof Player reporter)) {
                messages().send(sender, "player-only");
                return;
            }
            if (!reports.settings().enabled()) {
                messages().send(sender, "reports.disabled");
                return;
            }
            if (args.length == 0) {
                // The list of everyone online; clicking a head comes back here with their name.
                if (plugin.menus() == null || !plugin.menus().isEnabled() || !plugin.menus().open(reporter, "report")) {
                    messages().send(sender, "usage", Placeholder.unparsed("usage", "/report <player>"));
                }
                return;
            }
            Player target = plugin.findVisiblePlayer(sender, args[0]);
            if (target == null) {
                messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[0]));
                return;
            }
            if (target.getUniqueId().equals(reporter.getUniqueId())) {
                messages().send(sender, "reports.yourself");
                return;
            }
            long wait = reports.wait(reporter.getUniqueId(), System.currentTimeMillis());
            if (wait > 0) {
                messages().send(sender, "reports.cooldown", Placeholder.unparsed("seconds", String.valueOf(wait)));
                return;
            }
            if (args.length > 1) {
                reports.file(reporter, target.getUniqueId(), target.getName(), joinFrom(args, 1));
            } else {
                reports.ask(reporter, target);
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length != 1) {
                return List.of();
            }
            List<String> out = new ArrayList<>();
            for (Player p : plugin.getServer().getOnlinePlayers()) {
                if (p != sender && plugin.canFind(sender, p)) {
                    out.add(p.getName());
                }
            }
            return out;
        }
    }

    static String when(long created) {
        return ModerationModule.DATE.format(java.time.Instant.ofEpochMilli(created).atZone(java.time.ZoneId.systemDefault()));
    }

    static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    static String escape(String s) {
        return Text.escape(s == null ? "?" : s);
    }
}
