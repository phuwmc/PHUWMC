package com.phuwmc.core.votes;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.economy.EconomyModule;
import com.phuwmc.core.levels.Progression;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Voting: receives votes from vote sites (its own Votifier receiver, no other plugin needed),
 * pays each vote once (coins + XP), pays offline players when they next join, and shows the
 * /vote menu of sites.
 *
 * <p>Every vote is saved in the votes table before it is paid; paying marks the row paid in
 * the same transaction as the reward, so a vote can never be paid twice or lost in a crash.
 * A site re-sending the same vote (same site, name and timestamp) is ignored.
 */
public final class VotesModule extends Module implements Listener {

    public static final String VOTE = "phuwmc.vote", ADMIN = "phuwmc.vote.admin";

    public record Site(String id, String name, String service, String link, Material item, int slot,
                       List<String> lore, long coins, long xp) {
    }

    public record Settings(boolean receiver, String host, int port, boolean v1, boolean debug, long coins, long xp,
                           List<String> message, List<Sounds.Entry> sound, String broadcast, String menuTitle, int rows,
                           Material filler, long votedForMs, String voted, String notVoted, List<String> linkMessage,
                           Map<String, Site> sites) {

        static Settings from(Cfg c) {
            Long votedFor = Durations.parseInterval(c.string("menu.voted-for"));
            if (votedFor == null) {
                c.warn("menu.voted-for '" + c.string("menu.voted-for") + "' isn't a time like 24h. Using 24h.");
                votedFor = Durations.DAY;
            }
            int rows = c.integer("menu.rows", 1, 6);
            Map<String, Site> sites = new LinkedHashMap<>();
            ConfigurationSection all = c.user().isConfigurationSection("sites") ? c.user().getConfigurationSection("sites")
                    : c.bundled().getConfigurationSection("sites");
            long coins = c.integer("reward.coins", 0, 1_000_000), xp = c.integer("reward.xp", 0, 1_000_000);
            if (all != null) {
                for (String id : all.getKeys(false)) {
                    ConfigurationSection s = all.getConfigurationSection(id);
                    String where = "sites." + id;
                    if (s == null) {
                        c.warn(where + " should have a name, service and link. Skipped.");
                        continue;
                    }
                    String link = s.getString("link", "").trim();
                    if (!link.startsWith("https://") && !link.startsWith("http://")) {
                        c.warn(where + ".link should start with https://. Players may not be able to open it.");
                    }
                    int slot = s.getInt("slot", -1);
                    if (slot < 0 || slot >= rows * 9) {
                        c.warn(where + ".slot " + slot + " isn't in the menu (0 to " + (rows * 9 - 1) + "). Skipped.");
                        continue;
                    }
                    String itemName = s.getString("item", "minecraft:paper");
                    Material item = Items.material(itemName, null);
                    if (item == null) {
                        c.warn(where + ".item '" + itemName + "' isn't an item. Using paper.");
                        item = Material.PAPER;
                    }
                    sites.put(id, new Site(id, s.getString("name", id), s.getString("service", id).trim(), link, item, slot,
                            List.copyOf(s.getStringList("lore")),
                            s.isInt("coins") ? Math.max(0, s.getLong("coins")) : coins,
                            s.isInt("xp") ? Math.max(0, s.getLong("xp")) : xp));
                }
            }
            String fillerName = c.string("menu.filler").trim();
            Material filler = fillerName.isEmpty() ? null : Items.material(fillerName, null);
            if (!fillerName.isEmpty() && filler == null) {
                c.warn("menu.filler '" + fillerName + "' isn't an item. No filler.");
            }
            return new Settings(c.bool("receiver.enabled"), c.string("receiver.host").trim(),
                    c.integer("receiver.port", 1, 65535), c.bool("receiver.v1"), c.bool("receiver.debug"), coins, xp,
                    c.lines("message"), Sounds.parse(c, "sound"), c.string("broadcast"), c.string("menu.title"), rows,
                    filler, votedFor, c.string("menu.voted"), c.string("menu.not-voted"), c.lines("link-message"),
                    Map.copyOf(sites));
        }

        /** The site a vote counts for, by the service name the site sends. */
        Site siteFor(String service) {
            for (Site s : sites.values()) {
                if (s.service().equalsIgnoreCase(service)) {
                    return s;
                }
            }
            return null;
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private VoteServer server;
    private volatile KeyPair keys;
    private volatile Map<String, String> tokens = Map.of();

    public VotesModule(PHUWMCCore plugin) {
        super(plugin, "votes");
        this.file = new ConfigFile(plugin, "votes.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Voting needs the database (data/phuwmc.db), which isn't available. The votes module is OFF.");
            return ReloadResult.FAILED;
        }
        listen(this);
        loadSecrets();
        ReloadResult r = startServer() ? loaded.result() : ReloadResult.WARNINGS.and(loaded.result());
        // Votes that arrived for players who are online now (e.g. after a restart).
        plugin.getServer().getOnlinePlayers().forEach(this::payPending);
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        Settings old = settings;
        settings = loaded.value();
        loadSecrets();
        Settings s = settings;
        boolean ok = true;
        if (server != null && (!s.receiver() || s.port() != old.port() || !s.host().equals(old.host()))) {
            server.stop();
            server = null;
        }
        if (server == null) {
            ok = startServer();
        } else {
            server.update(serverSettings());
        }
        return ok ? loaded.result() : ReloadResult.WARNINGS.and(loaded.result());
    }

    @Override
    protected void onDisable() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    public Settings settings() {
        return settings;
    }

    // ---- Receiver -------------------------------------------------------------------

    private Path secretsDir() {
        return plugin.getDataFolder().toPath().resolve("data").resolve("votifier");
    }

    /** RSA keys (data/votifier/rsa/, as NuVotifier keeps them) and tokens (data/votifier/tokens.yml), made on first start. */
    private void loadSecrets() {
        Path dir = secretsDir();
        Path pub = dir.resolve("rsa").resolve("public.key"), priv = dir.resolve("rsa").resolve("private.key");
        try {
            Files.createDirectories(pub.getParent());
            if (Files.exists(pub) && Files.exists(priv)) {
                keys = VoteProtocol.decode(Files.readString(pub), Files.readString(priv));
            } else {
                KeyPair k = VoteProtocol.newKeyPair();
                Files.writeString(pub, VoteProtocol.encode(k.getPublic()));
                Files.writeString(priv, VoteProtocol.encode(k.getPrivate()));
                keys = k;
                plugin.getLogger().info("[Votes] Made a new key pair for vote sites (data/votifier/rsa). See /vote setup.");
            }
        } catch (Exception e) {
            keys = null;
            plugin.getLogger().warning("[Votes] Could not read or make the vote keys in data/votifier/rsa: " + e.getMessage()
                    + ". v1 votes won't work until this is fixed.");
        }
        File tokenFile = dir.resolve("tokens.yml").toFile();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(tokenFile);
        if (!y.isConfigurationSection("tokens") || y.getString("tokens.default", "").isBlank()) {
            y.set("tokens.default", VoteProtocol.token(26));
            y.setComments("tokens", List.of("Tokens for Votifier v2 vote sites. Keep them secret.",
                    "default is used for every site; add a line per site (its service name) to give one its own."));
            try {
                y.save(tokenFile);
            } catch (IOException e) {
                plugin.getLogger().warning("[Votes] Could not save data/votifier/tokens.yml: " + e.getMessage());
            }
        }
        Map<String, String> t = new HashMap<>();
        ConfigurationSection sec = y.getConfigurationSection("tokens");
        if (sec != null) {
            for (String k : sec.getKeys(false)) {
                String v = sec.getString(k, "").trim();
                if (!v.isEmpty()) {
                    t.put(k.toLowerCase(Locale.ROOT), v);
                }
            }
        }
        tokens = Map.copyOf(t);
    }

    private VoteServer.Settings serverSettings() {
        Settings s = settings;
        KeyPair k = keys;
        return new VoteServer.Settings(s.host(), s.port(), tokens, k == null ? null : k.getPrivate(), s.v1(), s.debug());
    }

    private boolean startServer() {
        Settings s = settings;
        if (!s.receiver()) {
            plugin.getLogger().info("[Votes] The vote receiver is off (receiver.enabled: false). The /vote menu still works.");
            return true;
        }
        VoteServer vs = new VoteServer(plugin.getLogger(), serverSettings(), this::received);
        try {
            vs.start();
            server = vs;
            plugin.getLogger().info("[Votes] Receiving votes on port " + vs.port() + " (Votifier v2" + (s.v1() ? " and v1" : "") + ").");
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("[Votes] Could not open the vote port " + s.port() + ": " + e.getMessage()
                    + ". Is it used by another plugin (NuVotifier?) or not allowed by your host? Votes won't arrive until this is fixed.");
            return false;
        }
    }

    /** A valid vote arrived (on a receiver thread). Saved first, then paid if the player is online. */
    void received(VoteProtocol.Vote vote) {
        long now = System.currentTimeMillis();
        String timestamp = vote.timestamp().isEmpty() ? String.valueOf(now) : vote.timestamp();
        plugin.database().query(c -> insert(c, vote, timestamp, now)).whenComplete((inserted, e) -> {
            if (e != null) {
                plugin.getLogger().warning("[Votes] Could not save a vote from " + vote.service() + " for " + vote.username()
                        + ": " + e.getMessage());
                return;
            }
            if (!inserted) {
                plugin.getLogger().info("[Votes] Ignored a repeated vote from " + vote.service() + " for " + vote.username() + ".");
                return;
            }
            plugin.getLogger().info("[Votes] Vote from " + vote.service() + " for " + vote.username() + " (" + vote.protocol() + ").");
            plugin.sync(() -> {
                if (!isEnabled()) {
                    return;
                }
                Settings s = settings;
                Site site = s.siteFor(vote.service());
                if (!s.broadcast().isBlank()) {
                    plugin.getServer().broadcast(Text.parse(s.broadcast(), Placeholder.unparsed("player", vote.username()),
                            Placeholder.component("site", Text.parse(site != null ? site.name() : Text.escape(vote.service())))));
                }
                Player p = findOnline(vote);
                if (p != null) {
                    payPending(p);
                }
            });
        });
    }

    static boolean insert(Connection c, VoteProtocol.Vote vote, String timestamp, long now) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO votes(service, username, name_lower, uuid,"
                + " address, vote_time, received, protocol) VALUES(?,?,?,?,?,?,?,?)")) {
            s.setString(1, vote.service());
            s.setString(2, vote.username());
            s.setString(3, vote.username().toLowerCase(Locale.ROOT));
            s.setString(4, vote.uuid());
            s.setString(5, vote.address());
            s.setString(6, timestamp);
            s.setLong(7, now);
            s.setString(8, vote.protocol());
            return s.executeUpdate() == 1;
        }
    }

    private Player findOnline(VoteProtocol.Vote vote) {
        if (vote.uuid() != null) {
            try {
                Player p = plugin.getServer().getPlayer(UUID.fromString(vote.uuid()));
                if (p != null) {
                    return p;
                }
            } catch (IllegalArgumentException ignored) {
                // not a UUID
            }
        }
        return plugin.getServer().getPlayerExact(vote.username());
    }

    // ---- Paying ---------------------------------------------------------------------

    private record PaidVote(String service, Site site, Progression.Paid paid) {
    }

    /** Pays every unpaid vote for this player, once each. Main thread. */
    public void payPending(Player p) {
        UUID id = p.getUniqueId();
        String name = p.getName();
        Settings s = settings;
        Progression.Context ctx = plugin.rewardContext();
        plugin.database().transaction(c -> {
            List<long[]> rows = new ArrayList<>();
            List<String> services = new ArrayList<>();
            try (PreparedStatement q = c.prepareStatement("SELECT id, service FROM votes WHERE paid IS NULL"
                    + " AND (name_lower=? OR uuid=?) ORDER BY id LIMIT 100")) {
                q.setString(1, name.toLowerCase(Locale.ROOT));
                q.setString(2, id.toString());
                try (var rs = q.executeQuery()) {
                    while (rs.next()) {
                        rows.add(new long[]{rs.getLong(1)});
                        services.add(rs.getString(2));
                    }
                }
            }
            List<PaidVote> paid = new ArrayList<>();
            long now = System.currentTimeMillis();
            for (int i = 0; i < rows.size(); i++) {
                try (PreparedStatement u = c.prepareStatement("UPDATE votes SET paid=?, uuid=? WHERE id=? AND paid IS NULL")) {
                    u.setLong(1, now);
                    u.setString(2, id.toString());
                    u.setLong(3, rows.get(i)[0]);
                    if (u.executeUpdate() != 1) {
                        continue; // paid by another transaction already
                    }
                }
                String service = services.get(i);
                Site site = s.siteFor(service);
                long coins = site != null ? site.coins() : s.coins(), xp = site != null ? site.xp() : s.xp();
                paid.add(new PaidVote(service, site, Progression.reward(c, id, coins, xp, "vote", "vote on " + service, ctx)));
            }
            return paid;
        }).whenComplete((paid, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Votes] Could not pay " + name + "'s votes: " + e.getMessage());
                return;
            }
            for (PaidVote v : paid) {
                plugin.getLogger().info("[Votes] Paid " + name + " " + v.paid().coins() + " coins and " + v.paid().xp()
                        + " XP for a vote on " + v.service() + ".");
                EconomyModule eco = plugin.economy();
                if (eco != null && v.paid().balance() >= 0) {
                    eco.cached(id, v.paid().balance());
                }
                if (p.isOnline()) {
                    TagResolver tags = TagResolver.resolver(
                            Placeholder.component("site", Text.parse(v.site() != null ? v.site().name() : Text.escape(v.service()))),
                            Placeholder.unparsed("coins", String.valueOf(v.paid().coins())),
                            EconomyModule.amountTag("coins_amount", v.paid().coins()),
                            Placeholder.unparsed("xp", String.valueOf(v.paid().xp())));
                    for (String line : settings.message()) {
                        p.sendMessage(Text.parse(line, tags));
                    }
                    Sounds.play(p, settings.sound());
                }
                plugin.deliverLevels(id, v.paid().levels());
            }
        }));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        // A moment after joining, so the reward isn't lost among the join messages.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && isEnabled()) {
                payPending(p);
            }
        }, 60L);
    }

    // ---- Menu -----------------------------------------------------------------------

    void openMenu(Player p) {
        Settings s = settings;
        long since = System.currentTimeMillis() - s.votedForMs();
        UUID id = p.getUniqueId();
        String lower = p.getName().toLowerCase(Locale.ROOT);
        plugin.database().query(c -> {
            List<String> recent = new ArrayList<>();
            try (PreparedStatement q = c.prepareStatement("SELECT DISTINCT lower(service) FROM votes WHERE received>=?"
                    + " AND (name_lower=? OR uuid=?)")) {
                q.setLong(1, since);
                q.setString(2, lower);
                q.setString(3, id.toString());
                try (var rs = q.executeQuery()) {
                    while (rs.next()) {
                        recent.add(rs.getString(1));
                    }
                }
            }
            return recent;
        }).whenComplete((recent, e) -> plugin.sync(() -> {
            if (!p.isOnline() || !isEnabled()) {
                return;
            }
            List<String> voted = e == null ? recent : List.of();
            Menu menu = new Menu(p, s.rows(), Text.parse(s.menuTitle()));
            for (Site site : s.sites().values()) {
                boolean done = voted.contains(site.service().toLowerCase(Locale.ROOT));
                TagResolver tags = TagResolver.resolver(Placeholder.unparsed("coins", String.valueOf(site.coins())),
                        EconomyModule.amountTag("coins_amount", site.coins()),
                        Placeholder.unparsed("xp", String.valueOf(site.xp())),
                        Placeholder.component("status", Text.parse(done ? s.voted() : s.notVoted())));
                menu.set(site.slot(), Items.item(site.item(), site.name(), site.lore(), tags), (who, click) -> {
                    who.closeInventory();
                    String link = site.link().replace("'", "%27").replace("<", "").replace(">", "").replace(" ", "%20");
                    for (String line : settings.linkMessage()) {
                        who.sendMessage(Text.parse(line.replace("<link>", link), Placeholder.component("site", Text.parse(site.name()))));
                    }
                });
            }
            if (s.filler() != null) {
                menu.fill(Items.filler(s.filler()));
            }
            menu.open(p);
        }));
    }

    // ---- Admin helpers -----------------------------------------------------------------

    /** Sends a real, signed v2 vote to this server's own receiver (for testing the whole path). */
    boolean sendTestVote(String username, String service) {
        VoteServer vs = server;
        String token = tokens.getOrDefault(service.toLowerCase(Locale.ROOT), tokens.get("default"));
        if (vs == null || token == null) {
            return false;
        }
        try (Socket socket = new Socket("127.0.0.1", vs.port())) {
            socket.setSoTimeout(5000);
            var in = new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String greeting = in.readLine();
            String[] parts = greeting == null ? new String[0] : greeting.split(" ");
            if (parts.length < 3) {
                return false;
            }
            byte[] msg = VoteProtocol.writeV2(token, parts[2], service, username, "127.0.0.1", System.currentTimeMillis())
                    .getBytes(StandardCharsets.UTF_8);
            OutputStream out = socket.getOutputStream();
            out.write(new byte[]{(byte) 0x73, (byte) 0x3A, (byte) (msg.length >> 8), (byte) msg.length});
            out.write(msg);
            out.flush();
            String reply = in.readLine();
            return reply != null && reply.contains("\"ok\"");
        } catch (IOException e) {
            plugin.getLogger().warning("[Votes] Test vote failed: " + e.getMessage());
            return false;
        }
    }

    // ---- Commands -------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, VotesModule module) {
        return List.of(new VoteCommand(plugin, module));
    }

    static final class VoteCommand extends CoreCommand {
        private final VotesModule module;

        VoteCommand(PHUWMCCore plugin, VotesModule module) {
            super(plugin, "vote", "Vote for the server and get rewards", List.of("votes"), "votes", VOTE);
            this.module = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length >= 1 && args[0].equalsIgnoreCase("setup")) {
                if (!require(sender, ADMIN)) {
                    return;
                }
                setup(sender);
                return;
            }
            if (args.length >= 1 && args[0].equalsIgnoreCase("test")) {
                if (!require(sender, ADMIN)) {
                    return;
                }
                if (args.length < 2) {
                    messages().send(sender, "usage", Placeholder.unparsed("usage", "/vote test <player> [site]"));
                    return;
                }
                String service = "PHUWMC-Test";
                if (args.length >= 3) {
                    Site site = module.settings().sites().get(args[2]);
                    service = site != null ? site.service() : args[2];
                }
                if (!VoteProtocol.validName(args[1])) {
                    messages().send(sender, "votes.test-failed");
                    return;
                }
                String svc = service;
                String name = args[1];
                // Off the main thread: it's a real network connection to the receiver.
                var future = java.util.concurrent.CompletableFuture.supplyAsync(() -> module.sendTestVote(name, svc));
                plugin.settle(sender, future).thenAccept(ok -> plugin.sync(() -> messages().send(sender,
                        ok ? "votes.test-sent" : "votes.test-failed", Placeholder.unparsed("player", name),
                        Placeholder.unparsed("site", svc))));
                return;
            }
            Player p = requirePlayer(sender);
            if (p != null) {
                module.openMenu(p);
            }
        }

        private void setup(CommandSender sender) {
            Settings s = module.settings();
            VoteServer vs = module.server;
            KeyPair k = module.keys;
            String token = module.tokens.getOrDefault("default", "");
            String pub = k == null ? "" : VoteProtocol.encode(k.getPublic());
            messages().send(sender, vs != null ? "votes.setup-running" : "votes.setup-not-running",
                    Placeholder.unparsed("port", String.valueOf(s.port())));
            messages().sendList(sender, "votes.setup", Placeholder.unparsed("port", String.valueOf(s.port())),
                    Placeholder.unparsed("token", token), Placeholder.unparsed("key", pub));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (!sender.hasPermission(ADMIN)) {
                return List.of();
            }
            if (args.length == 1) {
                return List.of("setup", "test");
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("test")) {
                return visiblePlayers(sender);
            }
            if (args.length == 3 && args[0].equalsIgnoreCase("test")) {
                return new ArrayList<>(module.settings().sites().keySet());
            }
            return List.of();
        }
    }
}
