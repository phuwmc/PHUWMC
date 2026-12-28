package com.phuwmc.core.teams;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.economy.CoinLedger;
import com.phuwmc.core.economy.EconomyModule;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Teams (teams.yml): up to 10 players (configurable) with a leader. /team for everything,
 * /topteams for the leaderboard, and %team% for the chat hover and other text.
 *
 * <p>Teams live in the database (teams, team_members) and in memory; every change is made in
 * memory on the main thread first, then saved. /team tp costs coins, only after a countdown
 * the player stood still through, and is separate from /tp.
 */
public final class TeamsModule extends Module implements Listener {

    public static final String USE = "phuwmc.team", TP = "phuwmc.team.tp", TOP = "phuwmc.team.top";

    public record Settings(int maxMembers, int nameMin, int nameMax, long inviteMs, boolean tpEnabled, long tpCost,
                           int tpSeconds, double tpMaxMove, double levelWeight, double coinWeight, int topMinMembers,
                           long refreshMs, boolean followLeader) {
        static Settings from(Cfg c) {
            Long invite = Durations.parseInterval(c.string("invite-expiry"));
            if (invite == null) {
                c.warn("invite-expiry '" + c.string("invite-expiry") + "' isn't a time like 5m. Using 5m.");
                invite = 5 * Durations.MINUTE;
            }
            Long refresh = Durations.parseInterval(c.string("top.refresh"));
            if (refresh == null || refresh < 10 * Durations.SECOND) {
                c.warn("top.refresh should be a time of at least 10s. Using 1m.");
                refresh = Durations.MINUTE;
            }
            int min = c.integer("name.min-length", 1, 32), max = c.integer("name.max-length", 1, 32);
            if (max < min) {
                c.warn("name.max-length is below name.min-length. Using " + min + " for both.");
                max = min;
            }
            return new Settings(c.integer("max-members", 2, 100), min, max, invite, c.bool("teleport.enabled"),
                    c.integer("teleport.cost", 0, 1_000_000), c.integer("teleport.countdown-seconds", 0, 60),
                    c.decimal("teleport.max-move", 0.1, 10.0), c.decimal("top.level-weight", 0, 1_000_000),
                    c.decimal("top.coin-weight", 0, 1_000_000), c.integer("top.min-members", 1, 100), refresh,
                    c.bool("follow-leader-into-games"));
        }
    }

    /** A team in memory. Members are changed on the main thread only. */
    static final class Team {
        final int id;
        volatile String name;
        volatile UUID leader;
        final long created;
        final Set<UUID> members = ConcurrentHashMap.newKeySet();

        Team(int id, String name, UUID leader, long created) {
            this.id = id;
            this.name = name;
            this.leader = leader;
            this.created = created;
        }
    }

    record Invite(int teamId, UUID from, long expires) {
    }

    /** A team's place on the leaderboard. */
    public record Ranked(int teamId, String name, int members, long totalLevels, long totalCoins, long score) {
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final Map<Integer, Team> teams = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> memberOf = new ConcurrentHashMap<>();
    private final Map<UUID, Invite> invites = new ConcurrentHashMap<>();
    private final Set<UUID> busy = ConcurrentHashMap.newKeySet();
    private volatile List<Ranked> ranking = List.of();
    /** Counts the changes made here, so parties read from the database never undo one made while they were being read. */
    private int changes;

    public TeamsModule(PHUWMCCore plugin) {
        super(plugin, "teams");
        this.file = new ConfigFile(plugin, "teams.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Teams need the database, which isn't available (" + plugin.databaseProblem() + "). The teams module is OFF.");
            return ReloadResult.FAILED;
        }
        try {
            put(plugin.database().query(TeamsModule::readAll).get());
        } catch (Exception e) {
            plugin.getLogger().severe("Could not load teams: " + e.getMessage() + ". The teams module is OFF.");
            return ReloadResult.FAILED;
        }
        listen(this);
        var net = plugin.network();
        if (net != null) {
            // Parties are the same on every server of a network: a change on one is read by the others.
            net.on("parties", e -> readAgain(null));
            net.on("party-tell", this::tellFromElsewhere);
            net.on("party-invite", this::invitedFromElsewhere);
        }
        repeat(this::refreshRanking, 40, Math.max(200, settings.refreshMs() / 50));
        registerPlaceholders();
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        refreshRanking();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        for (String k : placeholderKeys()) {
            plugin.placeholders().unregister(k);
            plugin.placeholders().unregister(partyKey(k));
        }
        invites.clear();
    }

    public Settings settings() {
        return settings;
    }

    private record All(Map<Integer, Team> teams, Map<UUID, Integer> memberOf) {
    }

    private void put(All all) {
        teams.putAll(all.teams());
        teams.keySet().retainAll(all.teams().keySet());
        memberOf.putAll(all.memberOf());
        memberOf.keySet().retainAll(all.memberOf().keySet());
    }

    /** Reads every party again after a change on another server, then runs {@code then}. Main thread. */
    private void readAgain(Runnable then) {
        int before = changes;
        plugin.database().query(TeamsModule::readAll).whenComplete((all, e) -> plugin.sync(() -> {
            if (!isEnabled()) {
                return;
            }
            if (e != null) {
                plugin.getLogger().warning("[Teams] Could not read the parties again: " + e.getMessage());
            } else if (before != changes) {
                readAgain(then); // something changed here in the meantime: that is saved by now
                return;
            } else {
                put(all);
                refreshRanking();
            }
            if (then != null) {
                then.run();
            }
        }));
    }

    private static All readAll(Connection c) throws SQLException {
        Map<Integer, Team> teams = new java.util.HashMap<>();
        Map<UUID, Integer> memberOf = new java.util.HashMap<>();
        try (var rs = c.createStatement().executeQuery("SELECT id, name, leader, created FROM teams")) {
            while (rs.next()) {
                Team t = new Team(rs.getInt(1), rs.getString(2), UUID.fromString(rs.getString(3)), rs.getLong(4));
                teams.put(t.id, t);
            }
        }
        try (var rs = c.createStatement().executeQuery("SELECT uuid, team_id FROM team_members")) {
            while (rs.next()) {
                Team t = teams.get(rs.getInt(2));
                if (t != null) {
                    UUID id = UUID.fromString(rs.getString(1));
                    t.members.add(id);
                    memberOf.put(id, t.id);
                }
            }
        }
        return new All(teams, memberOf);
    }

    // ---- Lookups (any thread) ----------------------------------------------------------

    Team teamOf(UUID player) {
        Integer id = memberOf.get(player);
        return id == null ? null : teams.get(id);
    }

    Team byName(String name) {
        for (Team t : teams.values()) {
            if (t.name.equalsIgnoreCase(name)) {
                return t;
            }
        }
        return null;
    }

    /** The team a player has an open invite to, or null. */
    private Team invitedTo(UUID player) {
        Invite inv = invites.get(player);
        if (inv == null || inv.expires() < System.currentTimeMillis()) {
            return null;
        }
        return teams.get(inv.teamId());
    }

    /** One member of a team, for the teams menu. */
    public record Member(UUID uuid, String name, boolean leader, boolean online) {
    }

    /** The members of this player's team, the leader first, then by name. Empty without a team. */
    public List<Member> membersOf(UUID player) {
        Team t = teamOf(player);
        if (t == null) {
            return List.of();
        }
        List<Member> out = new ArrayList<>();
        Player viewer = plugin.getServer().getPlayer(player);
        for (UUID id : t.members) {
            Player online = plugin.getServer().getPlayer(id);
            // A vanished staff member shows as offline to those who can't see them.
            out.add(new Member(id, plugin.resolveName(id), id.equals(t.leader),
                    online != null ? viewer == null || plugin.canFind(viewer, online) : isElsewhere(id)));
        }
        out.sort(java.util.Comparator.comparing((Member x) -> !x.leader()).thenComparing(x -> x.name().toLowerCase(Locale.ROOT)));
        return out;
    }

    /** On another server of the network (a vanished player never is). */
    private boolean isElsewhere(UUID id) {
        var net = plugin.network();
        return net != null && net.active() && net.elsewhere(id) != null;
    }

    /** Whether this player leads a party with room, and the other one (on any server) is in none: for the friends page. */
    public boolean canInvite(UUID leader, UUID other) {
        Team mine = teamOf(leader);
        return isEnabled() && mine != null && mine.leader.equals(leader) && teamOf(other) == null && mine.members.size() < settings.maxMembers();
    }

    /**
     * Where things stand between a player and someone they might invite to their team, for the
     * profile menu: self, no_team (the viewer has none), not_leader, same_team, in_team (the
     * other player has another team), sent (an invite from this team is open), full, or can.
     */
    public String inviteState(Player viewer, Player target) {
        if (viewer.getUniqueId().equals(target.getUniqueId())) {
            return "self";
        }
        Team mine = teamOf(viewer.getUniqueId());
        Team theirs = teamOf(target.getUniqueId());
        if (mine != null && theirs != null && mine.id == theirs.id) {
            return "same_team";
        }
        if (mine == null) {
            return "no_team";
        }
        if (theirs != null) {
            return "in_team";
        }
        if (!mine.leader.equals(viewer.getUniqueId())) {
            return "not_leader";
        }
        Team invited = invitedTo(target.getUniqueId());
        if (invited != null && invited.id == mine.id) {
            return "sent";
        }
        return mine.members.size() >= settings.maxMembers() ? "full" : "can";
    }

    public boolean isLeader(UUID player) {
        Team t = teamOf(player);
        return t != null && t.leader.equals(player);
    }

    /** The team name of a player, or "" (for placeholders and other modules). */
    /**
     * The members who go where this player goes: everyone else in the party when this player leads it
     * (teams.yml follow-leader-into-games). Empty for a member, for someone in no party, and when it is off.
     */
    public List<UUID> followers(UUID leader) {
        Team t = teamOf(leader);
        if (t == null || !settings.followLeader() || !leader.equals(t.leader)) {
            return List.of();
        }
        List<UUID> out = new ArrayList<>();
        for (Map.Entry<UUID, Integer> e : memberOf.entrySet()) {
            if (e.getValue() == t.id && !e.getKey().equals(leader)) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    public String teamName(UUID player) {
        Team t = teamOf(player);
        return t == null ? "" : t.name;
    }

    /** A team's leader's name (for leaderboard heads), or "". */
    public String leaderName(int teamId) {
        Team t = teams.get(teamId);
        return t == null ? "" : plugin.resolveName(t.leader);
    }

    public List<Ranked> ranking() {
        return ranking;
    }

    // ---- Placeholders -----------------------------------------------------------------

    private static final int TOP_PLACEHOLDERS = 10;

    private List<String> placeholderKeys() {
        List<String> keys = new ArrayList<>(List.of("team", "team_members", "team_leader", "team_rank", "team_is_leader",
                "team_invite", "team_invite_from", "team_max"));
        for (int i = 1; i <= TOP_PLACEHOLDERS; i++) {
            for (String part : List.of("name", "score", "members", "level")) {
                keys.add("topteam_" + i + "_" + part);
            }
        }
        return keys;
    }

    /** %team...% under its new name too: %party%, %party_members%, %topparty_1_name%... Both work. */
    static String partyKey(String teamKey) {
        return teamKey.startsWith("topteam") ? "topparty" + teamKey.substring(7) : teamKey.startsWith("team") ? "party" + teamKey.substring(4) : teamKey;
    }

    private static void both(com.phuwmc.core.core.Placeholders ph, String key, java.util.function.Function<org.bukkit.entity.Player, String> value) {
        ph.register(key, value);
        ph.register(partyKey(key), value);
    }

    private void registerPlaceholders() {
        var ph = plugin.placeholders();
        both(ph, "team", p -> p == null ? "" : Text.escape(teamName(p.getUniqueId())));
        both(ph, "team_members", p -> {
            Team t = p == null ? null : teamOf(p.getUniqueId());
            return t == null ? "" : String.valueOf(t.members.size());
        });
        both(ph, "team_leader", p -> {
            Team t = p == null ? null : teamOf(p.getUniqueId());
            return t == null ? "" : plugin.resolveName(t.leader);
        });
        // For the teams menu: "yes" for the leader of a team, and the team that has invited this player.
        both(ph, "team_is_leader", p -> {
            Team t = p == null ? null : teamOf(p.getUniqueId());
            return t != null && t.leader.equals(p.getUniqueId()) ? "yes" : "";
        });
        both(ph, "team_invite", p -> {
            Team t = p == null ? null : invitedTo(p.getUniqueId());
            return t == null ? "" : Text.escape(t.name);
        });
        both(ph, "team_invite_from", p -> {
            Invite inv = p == null ? null : invites.get(p.getUniqueId());
            return inv == null || invitedTo(p.getUniqueId()) == null ? "" : plugin.resolveName(inv.from());
        });
        both(ph, "team_max", p -> String.valueOf(settings.maxMembers()));
        both(ph, "team_rank", p -> {
            Team t = p == null ? null : teamOf(p.getUniqueId());
            if (t == null) {
                return "";
            }
            List<Ranked> r = ranking;
            for (int i = 0; i < r.size(); i++) {
                if (r.get(i).teamId() == t.id) {
                    return String.valueOf(i + 1);
                }
            }
            return "";
        });
        for (int i = 1; i <= TOP_PLACEHOLDERS; i++) {
            int place = i - 1;
            both(ph, "topteam_" + i + "_name", p -> {
                List<Ranked> r = ranking;
                return place < r.size() ? Text.escape(r.get(place).name()) : "-";
            });
            both(ph, "topteam_" + i + "_score", p -> {
                List<Ranked> r = ranking;
                return place < r.size() ? com.phuwmc.core.core.Currency.number(r.get(place).score()) : "";
            });
            both(ph, "topteam_" + i + "_members", p -> {
                List<Ranked> r = ranking;
                return place < r.size() ? String.valueOf(r.get(place).members()) : "";
            });
            both(ph, "topteam_" + i + "_level", p -> {
                List<Ranked> r = ranking;
                return place < r.size() ? String.valueOf(r.get(place).totalLevels()) : "";
            });
            both(ph, "topteam_" + i + "_coins", p -> {
                List<Ranked> r = ranking;
                return place < r.size() ? com.phuwmc.core.core.Currency.number(r.get(place).totalCoins()) : "";
            });
        }
    }

    // ---- Ranking ----------------------------------------------------------------------

    /** Recalculates every team's score from the database (levels and balances). */
    CompletableFuture<List<Ranked>> refreshRanking() {
        Settings s = settings;
        Map<Integer, String> names = new java.util.HashMap<>();
        teams.values().forEach(t -> names.put(t.id, t.name));
        return plugin.database().query(c -> {
            List<Ranked> out = new ArrayList<>();
            try (PreparedStatement q = c.prepareStatement("SELECT m.team_id, COUNT(*), SUM(COALESCE(l.level, 1)),"
                    + " SUM(COALESCE(b.coins, 0)) FROM team_members m LEFT JOIN levels l ON l.uuid = m.uuid"
                    + " LEFT JOIN balances b ON b.uuid = m.uuid GROUP BY m.team_id")) {
                try (var rs = q.executeQuery()) {
                    while (rs.next()) {
                        String name = names.get(rs.getInt(1));
                        int members = rs.getInt(2);
                        if (name == null || members < s.topMinMembers()) {
                            continue;
                        }
                        long level = rs.getLong(3), coins = rs.getLong(4);
                        out.add(new Ranked(rs.getInt(1), name, members, level, coins,
                                TeamScore.score(level, coins, s.levelWeight(), s.coinWeight())));
                    }
                }
            }
            out.sort(Comparator.comparingLong(Ranked::score).reversed().thenComparing(Ranked::name, String.CASE_INSENSITIVE_ORDER));
            return List.copyOf(out);
        }).whenComplete((r, e) -> {
            if (e == null) {
                ranking = r;
            } else {
                plugin.getLogger().warning("[Teams] Could not work out the leaderboard: " + e.getMessage());
            }
        });
    }

    // ---- Changes (main thread) -----------------------------------------------------------

    /** Something changed here and is being saved: the other servers read the parties again once it is. */
    private void changed() {
        changes++;
        var net = plugin.network();
        if (net != null && net.active()) {
            net.publish("parties", null, "");
        }
    }

    private void save(String what, com.phuwmc.core.core.Database.Task<Object> task) {
        plugin.database().transaction(task).whenComplete((r, e) -> {
            if (e != null) {
                plugin.getLogger().warning("[Teams] Could not save (" + what + "): " + e.getMessage());
            }
        });
        changed(); // queued behind the save, on the same one thread
    }

    private void addMember(Team t, UUID id) {
        t.members.add(id);
        memberOf.put(id, t.id);
        long now = System.currentTimeMillis();
        save("join", c -> {
            try (PreparedStatement s = c.prepareStatement("INSERT OR REPLACE INTO team_members(uuid, team_id, joined) VALUES(?,?,?)")) {
                s.setString(1, id.toString());
                s.setInt(2, t.id);
                s.setLong(3, now);
                s.executeUpdate();
            }
            return null;
        });
    }

    private void removeMember(Team t, UUID id) {
        t.members.remove(id);
        memberOf.remove(id, t.id);
        save("leave", c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM team_members WHERE uuid=? AND team_id=?")) {
                s.setString(1, id.toString());
                s.setInt(2, t.id);
                s.executeUpdate();
            }
            return null;
        });
    }

    private void setLeader(Team t, UUID id) {
        t.leader = id;
        save("leader", c -> {
            try (PreparedStatement s = c.prepareStatement("UPDATE teams SET leader=? WHERE id=?")) {
                s.setString(1, id.toString());
                s.setInt(2, t.id);
                s.executeUpdate();
            }
            return null;
        });
    }

    private void disband(Team t) {
        teams.remove(t.id);
        t.members.forEach(m -> memberOf.remove(m, t.id));
        invites.values().removeIf(i -> i.teamId() == t.id);
        save("disband", c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM team_members WHERE team_id=?")) {
                s.setInt(1, t.id);
                s.executeUpdate();
            }
            try (PreparedStatement s = c.prepareStatement("DELETE FROM teams WHERE id=?")) {
                s.setInt(1, t.id);
                s.executeUpdate();
            }
            return null;
        });
    }

    /** Sends a team message to every online member, on every server of the network. */
    private void tellTeam(Team t, String key, String player) {
        tell(List.copyOf(t.members), key, t.name, player);
    }

    private void tell(List<UUID> who, String key, String team, String player) {
        List<String> away = new ArrayList<>();
        for (UUID id : who) {
            if (!tellHere(id, key, team, player)) {
                away.add(id.toString());
            }
        }
        var net = plugin.network();
        if (!away.isEmpty() && net != null && net.active()) {
            net.publish("party-tell", null, String.join("\n", key, team, player, String.join(",", away)));
        }
    }

    private boolean tellHere(UUID id, String key, String team, String player) {
        Player p = plugin.getServer().getPlayer(id);
        if (p != null) {
            plugin.messages().send(p, key, Placeholder.unparsed("team", team), Placeholder.unparsed("player", player));
        }
        return p != null;
    }

    /** What another server says to party members who are here: key, party, player, who (one a line). */
    private void tellFromElsewhere(com.phuwmc.core.network.Network.Event e) {
        String[] part = e.data().split("\n", -1);
        if (part.length == 4 && part[0].startsWith("teams.")) {
            for (String id : part[3].split(",")) {
                tellHere(UUID.fromString(id), part[0], part[1], part[2]);
            }
        }
    }

    /** An invite to someone who is here, from a leader on another server: party id, leader, until, leader's name (one a line). */
    private void invitedFromElsewhere(com.phuwmc.core.network.Network.Event e) {
        String[] part = e.data().split("\n", -1);
        if (part.length != 4 || e.uuid() == null || plugin.getServer().getPlayer(e.uuid()) == null) {
            return;
        }
        Invite invite = new Invite(Integer.parseInt(part[0]), UUID.fromString(part[1]), Long.parseLong(part[2]));
        // The party may have been made a moment ago.
        readAgain(() -> {
            Player target = plugin.getServer().getPlayer(e.uuid());
            Team t = teams.get(invite.teamId());
            if (target != null && t != null && teamOf(e.uuid()) == null) {
                invites.put(e.uuid(), invite);
                tellInvited(target, t, part[3]);
            }
        });
    }

    private void tellInvited(Player target, Team t, String from) {
        plugin.messages().send(target, "teams.invited", teamTag(t), Placeholder.unparsed("player", from),
                Placeholder.unparsed("time", Durations.format(settings.inviteMs())));
    }

    private TagResolver teamTag(Team t) {
        return Placeholder.unparsed("team", t.name);
    }

    // ---- Teleport -----------------------------------------------------------------------

    /** After the countdown: pay and go (the shared teleport code refunds if it can't happen). */
    private void finishTeleport(Player p, UUID targetId) {
        long cost = settings.tpCost();
        Player first = plugin.getServer().getPlayer(targetId);
        String name = first == null ? "?" : first.getName();
        plugin.teleports().paidTeleport(p, () -> {
            Player target = plugin.getServer().getPlayer(targetId);
            return target == null ? null : target.getLocation();
        }, cost, "team-tp", "/party tp " + name, (result, balance) -> {
            if (!p.isOnline()) {
                return;
            }
            switch (result) {
                case DONE -> {
                    boolean charged = balance >= 0;
                    plugin.getLogger().info("[Teams] " + p.getName() + " teleported to " + name + (charged ? " for " + cost + " coin(s)." : "."));
                    boolean pack = plugin.packLoaded(p);
                    plugin.messages().send(p, charged ? "teams.tp-done-paid" : "teams.tp-done", Placeholder.unparsed("player", name),
                            EconomyModule.amountTag("cost", cost, pack), EconomyModule.amountTag("balance", Math.max(0, balance), pack));
                }
                case NO_COINS -> plugin.messages().send(p, "teams.tp-no-coins", EconomyModule.amountTag("cost", cost, plugin.packLoaded(p)));
                case NO_DESTINATION, LEFT -> plugin.messages().send(p, "teams.tp-cancelled-target");
                case FAILED -> plugin.messages().send(p, "teams.tp-failed");
                case ERROR -> plugin.messages().send(p, "command-error");
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        invites.remove(id);
    }

    // ---- Commands -------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, TeamsModule module) {
        return List.of(new TeamCommand(plugin, module), new TopTeamsCommand(plugin, module));
    }

    static final class TeamCommand extends CoreCommand {
        private final TeamsModule m;
        private final Map<UUID, Long> disbandConfirm = new ConcurrentHashMap<>();

        TeamCommand(PHUWMCCore plugin, TeamsModule module) {
            super(plugin, "party", "Create and manage your party", List.of("team"), "teams", USE);
            this.m = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            // /team and /teams open the teams menu; the commands below still work for those who type them.
            if (args.length == 0 && sender instanceof Player viewer && plugin.menus() != null && plugin.menus().isEnabled()
                    && plugin.menus().open(viewer, "teams")) {
                return;
            }
            String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("list")) {
                list(sender);
                return;
            }
            if (sub.equals("info") && args.length >= 2) {
                info(sender, args[1]);
                return;
            }
            if (sub.equals("help")) {
                messages().sendList(sender, "teams.help");
                return;
            }
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            switch (sub) {
                case "create" -> create(p, args);
                case "invite" -> invite(p, args);
                case "accept" -> accept(p);
                case "deny" -> deny(p);
                case "leave" -> leave(p);
                case "kick" -> kick(p, args);
                case "disband" -> disband(p, args);
                case "transfer" -> transfer(p, args);
                case "info" -> info(p, null);
                case "tp" -> tp(p, args);
                default -> messages().sendList(p, "teams.help");
            }
        }

        private Team requireTeam(Player p) {
            Team t = m.teamOf(p.getUniqueId());
            if (t == null) {
                messages().send(p, "teams.not-in-team");
            }
            return t;
        }

        private Team requireLeader(Player p) {
            Team t = requireTeam(p);
            if (t != null && !t.leader.equals(p.getUniqueId())) {
                messages().send(p, "teams.leader-only");
                return null;
            }
            return t;
        }

        private void create(Player p, String[] args) {
            if (args.length < 2) {
                messages().send(p, "usage", Placeholder.unparsed("usage", "/team create <name>"));
                return;
            }
            if (m.teamOf(p.getUniqueId()) != null) {
                messages().send(p, "teams.already-in-team");
                return;
            }
            Settings s = m.settings();
            String name = args[1];
            String problem = TeamScore.nameProblem(name, s.nameMin(), s.nameMax());
            if (problem != null) {
                messages().send(p, "teams.bad-name", Placeholder.unparsed("min", String.valueOf(s.nameMin())),
                        Placeholder.unparsed("max", String.valueOf(s.nameMax())));
                return;
            }
            if (m.byName(name) != null) {
                messages().send(p, "teams.name-taken", Placeholder.unparsed("team", name));
                return;
            }
            UUID id = p.getUniqueId();
            if (!m.busy.add(id)) {
                return;
            }
            long now = System.currentTimeMillis();
            plugin.database().transaction(c -> {
                int teamId;
                try (PreparedStatement st = c.prepareStatement("INSERT INTO teams(name, name_lower, leader, created) VALUES(?,?,?,?)",
                        java.sql.Statement.RETURN_GENERATED_KEYS)) {
                    st.setString(1, name);
                    st.setString(2, TeamScore.key(name));
                    st.setString(3, id.toString());
                    st.setLong(4, now);
                    st.executeUpdate();
                    try (var keys = st.getGeneratedKeys()) {
                        keys.next();
                        teamId = keys.getInt(1);
                    }
                }
                try (PreparedStatement st = c.prepareStatement("INSERT OR REPLACE INTO team_members(uuid, team_id, joined) VALUES(?,?,?)")) {
                    st.setString(1, id.toString());
                    st.setInt(2, teamId);
                    st.setLong(3, now);
                    st.executeUpdate();
                }
                return teamId;
            }).whenComplete((teamId, e) -> plugin.sync(() -> {
                m.busy.remove(id);
                if (e != null) {
                    // The name was taken in the meantime (it's unique in the database too).
                    messages().send(p, "teams.name-taken", Placeholder.unparsed("team", name));
                    return;
                }
                Team t = new Team(teamId, name, id, now);
                t.members.add(id);
                m.teams.put(teamId, t);
                m.memberOf.put(id, teamId);
                m.changed();
                plugin.getLogger().info("[Teams] " + p.getName() + " created the team " + name + ".");
                messages().send(p, "teams.created", m.teamTag(t));
                m.refreshRanking();
            }));
        }

        private void invite(Player p, String[] args) {
            Team t = requireLeader(p);
            if (t == null) {
                return;
            }
            if (args.length < 2) {
                messages().send(p, "usage", Placeholder.unparsed("usage", "/team invite <player>"));
                return;
            }
            Player target = plugin.findVisiblePlayer(p, args[1]);
            // Not here, but on another server of the network: the invite goes there.
            var net = plugin.network();
            var remote = target != null || net == null || !net.active() ? null : net.elsewhere(args[1]);
            if (target == null && remote == null) {
                messages().send(p, "player-not-online", Placeholder.unparsed("input", args[1]));
                return;
            }
            UUID targetId = target != null ? target.getUniqueId() : remote.uuid();
            String targetName = target != null ? target.getName() : remote.name();
            if (targetId.equals(p.getUniqueId()) || m.teamOf(targetId) != null) {
                messages().send(p, "teams.target-in-team", Placeholder.unparsed("player", targetName));
                return;
            }
            if (t.members.size() >= m.settings().maxMembers()) {
                messages().send(p, "teams.full", Placeholder.unparsed("max", String.valueOf(m.settings().maxMembers())));
                return;
            }
            Team already = target == null ? null : m.invitedTo(targetId);
            if (already != null && already.id == t.id) {
                messages().send(p, "teams.already-invited", Placeholder.unparsed("player", targetName));
                return;
            }
            Invite invite = new Invite(t.id, p.getUniqueId(), System.currentTimeMillis() + m.settings().inviteMs());
            messages().send(p, "teams.invite-sent", Placeholder.unparsed("player", targetName));
            if (target == null) {
                net.publish(remote.server(), "party-invite", targetId, String.join("\n", String.valueOf(t.id), p.getUniqueId().toString(), String.valueOf(invite.expires()), p.getName()));
                return;
            }
            m.invites.put(targetId, invite);
            m.tellInvited(target, t, p.getName());
        }

        private Invite validInvite(Player p) {
            Invite inv = m.invites.get(p.getUniqueId());
            if (inv == null || inv.expires() < System.currentTimeMillis() || !m.teams.containsKey(inv.teamId())) {
                m.invites.remove(p.getUniqueId());
                messages().send(p, "teams.no-invite");
                return null;
            }
            return inv;
        }

        private void accept(Player p) {
            Invite inv = validInvite(p);
            if (inv == null) {
                return;
            }
            if (m.teamOf(p.getUniqueId()) != null) {
                messages().send(p, "teams.already-in-team");
                return;
            }
            Team t = m.teams.get(inv.teamId());
            if (t.members.size() >= m.settings().maxMembers()) {
                messages().send(p, "teams.full", Placeholder.unparsed("max", String.valueOf(m.settings().maxMembers())));
                return;
            }
            m.invites.remove(p.getUniqueId());
            m.addMember(t, p.getUniqueId());
            m.tellTeam(t, "teams.joined", p.getName());
            m.refreshRanking();
        }

        private void deny(Player p) {
            Invite inv = validInvite(p);
            if (inv == null) {
                return;
            }
            m.invites.remove(p.getUniqueId());
            Team t = m.teams.get(inv.teamId());
            messages().send(p, "teams.denied", m.teamTag(t));
            m.tell(List.of(inv.from()), "teams.invite-denied", t.name, p.getName());
        }

        private void leave(Player p) {
            Team t = requireTeam(p);
            if (t == null) {
                return;
            }
            if (t.leader.equals(p.getUniqueId())) {
                messages().send(p, t.members.size() > 1 ? "teams.leader-cant-leave" : "teams.leader-alone");
                return;
            }
            m.tellTeam(t, "teams.left", p.getName());
            m.removeMember(t, p.getUniqueId());
            m.refreshRanking();
        }

        private UUID memberByName(Team t, String name) {
            for (UUID id : t.members) {
                if (plugin.resolveName(id).equalsIgnoreCase(name)) {
                    return id;
                }
            }
            return null;
        }

        private void kick(Player p, String[] args) {
            Team t = requireLeader(p);
            if (t == null) {
                return;
            }
            if (args.length < 2) {
                messages().send(p, "usage", Placeholder.unparsed("usage", "/team kick <player>"));
                return;
            }
            UUID id = memberByName(t, args[1]);
            if (id == null || id.equals(p.getUniqueId())) {
                messages().send(p, "teams.not-a-member", Placeholder.unparsed("player", args[1]));
                return;
            }
            String name = plugin.resolveName(id);
            m.tellTeam(t, "teams.kicked", name);
            m.removeMember(t, id);
            m.tell(List.of(id), "teams.you-were-kicked", t.name, name);
            if (plugin.getServer().getPlayer(id) != null) {
                plugin.teleports().cancel(id);
            }
            m.refreshRanking();
        }

        private void disband(Player p, String[] args) {
            Team t = requireLeader(p);
            if (t == null) {
                return;
            }
            Long asked = disbandConfirm.get(p.getUniqueId());
            // "now" is the teams menu's own Yes button: the pop-up was the question.
            boolean confirmed = args.length >= 2 && (args[1].equalsIgnoreCase("now") || args[1].equalsIgnoreCase("confirm")
                    && asked != null && System.currentTimeMillis() - asked < 30_000);
            if (!confirmed) {
                disbandConfirm.put(p.getUniqueId(), System.currentTimeMillis());
                messages().send(p, "teams.disband-confirm", m.teamTag(t));
                return;
            }
            disbandConfirm.remove(p.getUniqueId());
            m.tellTeam(t, "teams.disbanded", p.getName());
            plugin.getLogger().info("[Teams] " + p.getName() + " disbanded the team " + t.name + ".");
            m.disband(t);
            m.refreshRanking();
        }

        private void transfer(Player p, String[] args) {
            Team t = requireLeader(p);
            if (t == null) {
                return;
            }
            if (args.length < 2) {
                messages().send(p, "usage", Placeholder.unparsed("usage", "/team transfer <player>"));
                return;
            }
            UUID id = memberByName(t, args[1]);
            if (id == null || id.equals(p.getUniqueId())) {
                messages().send(p, "teams.not-a-member", Placeholder.unparsed("player", args[1]));
                return;
            }
            m.setLeader(t, id);
            m.tellTeam(t, "teams.new-leader", plugin.resolveName(id));
        }

        private void info(CommandSender sender, String which) {
            Team t;
            if (which == null) {
                t = requireTeam((Player) sender);
                if (t == null) {
                    return;
                }
            } else {
                t = m.byName(which);
                if (t == null) {
                    var online = plugin.getServer().getPlayerExact(which);
                    t = online != null ? m.teamOf(online.getUniqueId()) : null;
                }
                if (t == null) {
                    messages().send(sender, "teams.unknown-team", Placeholder.unparsed("team", which));
                    return;
                }
            }
            Team team = t;
            plugin.settle(sender, m.refreshRanking()).whenComplete((r, e) -> plugin.sync(() -> {
                List<Ranked> rk = r != null ? r : m.ranking();
                int place = 0;
                Ranked mine = null;
                for (int i = 0; i < rk.size(); i++) {
                    if (rk.get(i).teamId() == team.id) {
                        place = i + 1;
                        mine = rk.get(i);
                    }
                }
                List<String> names = new ArrayList<>();
                for (UUID id : team.members) {
                    String n = Text.escape(plugin.resolveName(id));
                    boolean on = plugin.getServer().getPlayer(id) != null || m.isElsewhere(id);
                    names.add((on ? "<green>" : "<gray>") + n + (id.equals(team.leader) ? " <accent>★</accent>" : ""));
                }
                names.sort(String.CASE_INSENSITIVE_ORDER);
                messages().sendList(sender, "teams.info", m.teamTag(team),
                        Placeholder.unparsed("leader", plugin.resolveName(team.leader)),
                        Placeholder.unparsed("count", String.valueOf(team.members.size())),
                        Placeholder.unparsed("max", String.valueOf(m.settings().maxMembers())),
                        Placeholder.component("list", Text.parse(String.join("<gray>, ", names))),
                        Placeholder.unparsed("level", mine == null ? "-" : String.valueOf(mine.totalLevels())),
                        EconomyModule.amountTag("coins", mine == null ? 0 : mine.totalCoins(),
                                sender instanceof Player viewer && plugin.packLoaded(viewer)),
                        Placeholder.unparsed("score", mine == null ? "-" : com.phuwmc.core.core.Currency.number(mine.score())),
                        Placeholder.unparsed("place", place == 0 ? "-" : "#" + place));
            }));
        }

        private void list(CommandSender sender) {
            List<Team> all = new ArrayList<>(m.teams.values());
            if (all.isEmpty()) {
                messages().send(sender, "teams.none");
                return;
            }
            all.sort(Comparator.comparing((Team x) -> x.name, String.CASE_INSENSITIVE_ORDER));
            messages().send(sender, "teams.list-header", Placeholder.unparsed("count", String.valueOf(all.size())));
            for (Team t : all) {
                messages().send(sender, "teams.list-line", m.teamTag(t),
                        Placeholder.unparsed("count", String.valueOf(t.members.size())),
                        Placeholder.unparsed("max", String.valueOf(m.settings().maxMembers())),
                        Placeholder.unparsed("leader", plugin.resolveName(t.leader)));
            }
        }

        private void tp(Player p, String[] args) {
            Settings s = m.settings();
            if (!s.tpEnabled()) {
                messages().send(p, "commands.disabled");
                return;
            }
            if (!require(p, TP)) {
                return;
            }
            Team t = requireTeam(p);
            if (t == null) {
                return;
            }
            if (args.length < 2) {
                messages().send(p, "usage", Placeholder.unparsed("usage", "/team tp <player>"));
                return;
            }
            Player target = plugin.findVisiblePlayer(p, args[1]);
            if (target == null || target.equals(p) || !t.members.contains(target.getUniqueId())) {
                messages().send(p, "teams.tp-not-teammate", Placeholder.unparsed("player", args[1]));
                return;
            }
            var mod = plugin.moderation();
            if (mod != null && mod.isFrozen(p)) {
                messages().send(p, "teams.tp-frozen");
                return;
            }
            messages().send(p, "teams.tp-started", Placeholder.unparsed("player", target.getName()),
                    Placeholder.unparsed("seconds", String.valueOf(s.tpSeconds())),
                    EconomyModule.amountTag("cost", s.tpCost(), plugin.packLoaded(p)));
            UUID targetId = target.getUniqueId();
            String targetName = target.getName();
            plugin.teleports().countdown(p, s.tpSeconds(), s.tpMaxMove(),
                    sec -> messages().send(p, "teams.tp-countdown", Placeholder.unparsed("player", targetName),
                            Placeholder.unparsed("seconds", String.valueOf(sec))),
                    () -> {
                        Team team = m.teamOf(p.getUniqueId());
                        return plugin.getServer().getPlayer(targetId) != null && team != null && team.members.contains(targetId);
                    },
                    () -> messages().send(p, "teams.tp-cancelled-target"),
                    () -> messages().send(p, "teams.tp-cancelled-moved"),
                    () -> m.finishTeleport(p, targetId));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                return List.of("create", "invite", "accept", "deny", "leave", "kick", "disband", "transfer", "info", "list", "tp");
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (args.length == 2 && sub.equals("invite")) {
                List<String> names = new ArrayList<>(visiblePlayers(sender));
                if (plugin.network() != null && plugin.network().active()) {
                    plugin.network().playersElsewhere().forEach(r -> names.add(r.name()));
                }
                return names;
            }
            if (args.length == 2 && (sub.equals("kick") || sub.equals("transfer") || sub.equals("tp")) && sender instanceof Player p) {
                Team t = m.teamOf(p.getUniqueId());
                if (t == null) {
                    return List.of();
                }
                List<String> out = new ArrayList<>();
                for (UUID id : t.members) {
                    if (!id.equals(p.getUniqueId())) {
                        out.add(plugin.resolveName(id));
                    }
                }
                return out;
            }
            if (args.length == 2 && sub.equals("info")) {
                List<String> out = new ArrayList<>();
                m.teams.values().forEach(t -> out.add(t.name));
                return out;
            }
            if (args.length == 2 && sub.equals("disband")) {
                return List.of("confirm");
            }
            return List.of();
        }
    }

    static final class TopTeamsCommand extends CoreCommand {
        private final TeamsModule m;

        TopTeamsCommand(PHUWMCCore plugin, TeamsModule module) {
            super(plugin, "topparties", "The best parties", List.of("partytop", "topteams", "teamtop"), "teams", TOP);
            this.m = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            // Players get the leaderboard as a menu; the console (and a page number) still gets the text.
            if (args.length == 0 && sender instanceof Player viewer && plugin.menus() != null && plugin.menus().isEnabled()
                    && plugin.menus().open(viewer, "top-teams")) {
                return;
            }
            int page = 1;
            if (args.length > 0) {
                try {
                    page = Math.max(1, Integer.parseInt(args[0]));
                } catch (NumberFormatException e) {
                    messages().send(sender, "usage", Placeholder.unparsed("usage", "/topteams [page]"));
                    return;
                }
            }
            int pg = page;
            plugin.settle(sender, m.refreshRanking()).whenComplete((r, e) -> plugin.sync(() -> {
                List<Ranked> rk = r != null ? r : m.ranking();
                if (rk.isEmpty()) {
                    messages().send(sender, "teams.top-empty");
                    return;
                }
                int pages = (rk.size() + 9) / 10;
                int p = Math.min(pg, pages);
                messages().send(sender, "teams.top-header", Placeholder.unparsed("page", String.valueOf(p)),
                        Placeholder.unparsed("pages", String.valueOf(pages)));
                for (int i = (p - 1) * 10; i < Math.min(rk.size(), p * 10); i++) {
                    Ranked x = rk.get(i);
                    messages().send(sender, "teams.top-line", Placeholder.unparsed("place", String.valueOf(i + 1)),
                            Placeholder.unparsed("team", x.name()), Placeholder.unparsed("members", String.valueOf(x.members())),
                            Placeholder.unparsed("level", String.valueOf(x.totalLevels())),
                            EconomyModule.amountTag("coins", x.totalCoins(),
                                    sender instanceof Player viewer && plugin.packLoaded(viewer)),
                            Placeholder.unparsed("score", com.phuwmc.core.core.Currency.number(x.score())));
                }
                if (sender instanceof Player pl) {
                    Team mine = m.teamOf(pl.getUniqueId());
                    if (mine != null) {
                        for (int i = 0; i < rk.size(); i++) {
                            if (rk.get(i).teamId() == mine.id) {
                                messages().send(sender, "teams.top-yours", Placeholder.unparsed("place", String.valueOf(i + 1)),
                                        Placeholder.unparsed("team", mine.name));
                            }
                        }
                    }
                }
            }));
        }
    }

    /** For other modules: a component naming the player's team, or empty. */
    public Component teamComponent(UUID player) {
        String n = teamName(player);
        return n.isEmpty() ? Component.empty() : Component.text(n);
    }
}
