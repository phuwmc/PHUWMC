package com.phuwmc.core.ranks;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Ranks and their permissions. Built on SimpleChat's storage and permission code,
 * with ranks now defined in ranks.yml instead of in code.
 */
public final class RankModule extends Module implements Listener {

    /** A player found by name, online or offline. */
    public record Target(UUID uuid, String name) {
    }

    private final ConfigFile file;
    private volatile RankRegistry registry;
    private PlayerRankStore store;
    private final Map<UUID, PermissionAttachment> attachments = new HashMap<>();

    public RankModule(PHUWMCCore plugin) {
        super(plugin, "ranks");
        this.file = new ConfigFile(plugin, "ranks.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        RanksUpgrade.apply(file.file(), plugin.getLogger());
        ConfigFile.Loaded<RankRegistry> loaded = file.load(RankRegistry::from);
        if (loaded.value() == null) {
            plugin.getLogger().severe("The ranks module is OFF until ranks.yml is fixed. Then run /rank reload or /phuwmc reload.");
            return ReloadResult.FAILED;
        }
        registry = loaded.value();
        loadOpRank();
        loadRestricted();
        ConfigFile.Loaded<Map<String, RankTag>> tagsLoaded = file.load(RankTag::readAll);
        tags = tagsLoaded.value() != null ? tagsLoaded.value() : Map.of();

        Path data = plugin.getDataFolder().toPath().resolve("data").resolve("players.yml");
        migrateFromSimpleChat(data);
        store = new PlayerRankStore(data, plugin.writer());
        if (plugin.database() != null && plugin.database().isOpen()
                && plugin.database().kind() == com.phuwmc.core.core.Database.Kind.MYSQL) {
            // A network: ranks are shared through the database, and the other servers are told of each change.
            store.useDatabase(plugin.database(), id -> {
                var net = plugin.network();
                if (net != null) {
                    net.publish("rank", id, null);
                }
            });
            var net = plugin.network();
            if (net != null) {
                net.on("rank", e -> {
                    if (e.uuid() == null || store == null) {
                        return;
                    }
                    Rank old = rankOf(e.uuid());
                    store.refresh(e.uuid()).whenComplete((ok, error) -> plugin.sync(() -> {
                        if (error == null && store != null) {
                            changed(new Target(e.uuid(), store.get(e.uuid()).map(PlayerRankStore.Entry::name).orElse("")), old);
                        }
                    }));
                });
            }
        }
        try {
            store.load();
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not load data/players.yml. The file has NOT been changed."
                    + " The ranks module is OFF until you fix it and run /phuwmc reload.", e);
            store = null;
            return ReloadResult.FAILED;
        }
        plugin.getLogger().info("Loaded " + registry.all().size() + " ranks and " + store.size() + " assigned players.");

        listen(this);
        plugin.getServer().getOnlinePlayers().forEach(this::applyPermissions);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<RankRegistry> loaded = file.load(RankRegistry::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        Map<UUID, Rank> before = new HashMap<>();
        plugin.getServer().getOnlinePlayers().forEach(p -> before.put(p.getUniqueId(), rankOf(p.getUniqueId())));
        registry = loaded.value();
        loadOpRank();
        loadRestricted();
        ConfigFile.Loaded<Map<String, RankTag>> tagsLoaded = file.load(RankTag::readAll);
        if (tagsLoaded.value() != null) {
            tags = tagsLoaded.value();
        }
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            applyPermissions(player);
            // Fired for everyone, because colours and prefixes may have changed even if the rank did not.
            plugin.getServer().getPluginManager().callEvent(new PlayerRankChangeEvent(
                    player.getUniqueId(), player.getName(), before.get(player.getUniqueId()), rankOf(player.getUniqueId())));
        }
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        plugin.getServer().getOnlinePlayers().forEach(this::clearPermissions);
        attachments.clear();
    }

    // ---- Public API -------------------------------------------------------------------

    private volatile Map<String, RankTag> tags = Map.of();

    /** Every tag in ranks.yml, in display order. */
    public Map<String, RankTag> tags() {
        return tags;
    }

    /** The tag ids a player holds (only ones still in ranks.yml), in display order. */
    public java.util.List<String> tagsOf(UUID uuid) {
        if (store == null) {
            return java.util.List.of();
        }
        java.util.List<String> held = store.tags(uuid);
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String id : tags.keySet()) {
            if (held.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    /** The player's tags, in the order they are shown. Any thread. */
    public java.util.List<com.phuwmc.core.core.Pictures.Part> tagParts(UUID uuid) {
        return store == null ? java.util.List.of() : RankTag.parts(tags, store.tags(uuid));
    }

    /** Gives or takes a tag. @return false if nothing changed */
    public boolean setTag(Target target, RankTag tag, boolean has) {
        Rank rank = rankOf(target.uuid());
        if (!store.setTag(target.uuid(), target.name(), tag.id(), has)) {
            return false;
        }
        changed(target, rank);
        return true;
    }

    public RankRegistry registry() {
        return registry;
    }

    /** The player's assigned rank, or the default rank. Safe from any thread. */
    public Rank rankOf(UUID uuid) {
        RankRegistry current = registry;
        if (store == null) {
            return current.defaultRank();
        }
        return store.get(uuid)
                .filter(entry -> entry.rankId() != null)
                .flatMap(entry -> current.get(entry.rankId()))
                .orElse(current.defaultRank());
    }

    /** The rank stored for the player, if one was assigned (it may no longer exist in ranks.yml). */
    public Optional<String> assignedRankId(UUID uuid) {
        return store.get(uuid).map(PlayerRankStore.Entry::rankId);
    }

    public void setRank(Target target, Rank rank) {
        Rank old = rankOf(target.uuid());
        store.set(target.uuid(), target.name(), rank.id());
        changed(target, old);
    }

    /** @return false if the player had no assigned rank */
    public boolean removeRank(Target target) {
        Rank old = rankOf(target.uuid());
        if (!store.remove(target.uuid())) {
            return false;
        }
        changed(target, old);
        return true;
    }

    private void changed(Target target, Rank old) {
        Player online = plugin.getServer().getPlayer(target.uuid());
        if (online != null) {
            applyPermissions(online);
        }
        plugin.getServer().getPluginManager().callEvent(
                new PlayerRankChangeEvent(target.uuid(), target.name(), old, rankOf(target.uuid())));
    }

    /**
     * Finds an online or previously seen player without contacting Mojang, which
     * would stall the server and could match someone who has never joined.
     */
    public Optional<Target> resolve(String input) {
        Player online = plugin.getServer().getPlayerExact(input);
        if (online != null) {
            return Optional.of(new Target(online.getUniqueId(), online.getName()));
        }
        OfflinePlayer cached = plugin.getServer().getOfflinePlayerIfCached(input);
        if (cached != null && (cached.hasPlayedBefore() || store.get(cached.getUniqueId()).isPresent())) {
            return Optional.of(new Target(cached.getUniqueId(), cached.getName() != null ? cached.getName() : input));
        }
        Optional<Target> stored = store.findByName(input).map(uuid ->
                new Target(uuid, store.get(uuid).map(PlayerRankStore.Entry::name).orElse(input)));
        return stored.isPresent() ? stored : Optional.ofNullable(plugin.sharedPlayer(input));
    }

    public java.util.List<String> knownNames() {
        return store == null ? java.util.List.of() : store.knownNames();
    }

    /** The stored name for a player, or null. */
    public String storedName(UUID uuid) {
        return store == null ? null : store.get(uuid).map(PlayerRankStore.Entry::name).filter(n -> !n.isEmpty()).orElse(null);
    }

    // ---- Operators get a rank -----------------------------------------------------------

    /** ranks.yml op-rank: the rank /op gives (empty = off). */
    private volatile String opRankId = "";

    private void loadOpRank() {
        ConfigFile.Loaded<String> loaded = file.load(c -> c.string("op-rank").trim().toLowerCase(java.util.Locale.ROOT));
        String id = loaded.value() == null ? "" : loaded.value();
        if (!id.isEmpty() && !id.equals("none") && registry.get(id).isEmpty()) {
            plugin.getLogger().warning("ranks.yml op-rank '" + id + "' is not a rank, so /op gives no rank.");
            id = "";
        }
        opRankId = id.equals("none") ? "" : id;
    }

    /** The rank operators get, or null when op-rank is off. */
    public Rank opRank() {
        String id = opRankId;
        return id.isEmpty() || registry == null ? null : registry.get(id).orElse(null);
    }

    /**
     * Ties the op-rank to being an operator: an operator below it is given it, and a player who is
     * no longer an operator loses it again (back to the default rank). A rank above it (an Owner)
     * is never lowered. Returns true when the rank changed.
     */
    public boolean syncOp(OfflinePlayer player, boolean deopped) {
        Rank op = opRank();
        if (op == null || store == null || player == null || player.getUniqueId() == null) {
            return false;
        }
        String name = player.getName() != null ? player.getName() : storedName(player.getUniqueId());
        Target target = new Target(player.getUniqueId(), name == null ? player.getUniqueId().toString() : name);
        if (player.isOp()) {
            Rank now = rankOf(player.getUniqueId());
            if (now.weight() < op.weight()) {
                setRank(target, op);
                plugin.getLogger().info("[Ranks] " + target.name() + " is an operator: rank set to " + op.id() + " (op-rank in ranks.yml).");
                return true;
            }
        } else if (deopped && assignedRankId(player.getUniqueId()).filter(op.id()::equals).isPresent()) {
            removeRank(target);
            plugin.getLogger().info("[Ranks] " + target.name() + " is no longer an operator: rank " + op.id() + " taken away (op-rank in ranks.yml).");
            return true;
        }
        return false;
    }

    /** /op and /deop (from a player or the console): the rank follows once the command has run. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerCommand(org.bukkit.event.player.PlayerCommandPreprocessEvent event) {
        opCommand(event.getMessage(), event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onServerCommand(org.bukkit.event.server.ServerCommandEvent event) {
        opCommand(event.getCommand(), event.getSender());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRconCommand(org.bukkit.event.server.RemoteServerCommandEvent event) {
        opCommand(event.getCommand(), event.getSender());
    }

    void opCommand(String line, org.bukkit.command.CommandSender sender) {
        String[] words = OpCommands.parse(line);
        if (words == null || opRank() == null) {
            return;
        }
        boolean deop = words[0].equals("deop");
        String who = words[1];
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            List<OfflinePlayer> targets = new java.util.ArrayList<>();
            if (who.startsWith("@")) {
                targets.addAll(plugin.getServer().getOnlinePlayers());
            } else {
                Player online = plugin.getServer().getPlayerExact(who);
                OfflinePlayer p = online != null ? online : plugin.getServer().getOfflinePlayerIfCached(who);
                if (p != null) {
                    targets.add(p);
                }
            }
            for (OfflinePlayer p : targets) {
                if (syncOp(p, deop) && sender != null) {
                    plugin.messages().send(sender, deop ? "rank.op-rank-taken" : "rank.op-rank-given",
                            net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("player", p.getName() == null ? who : p.getName()),
                            net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.parsed("rank", opRank() == null ? "" : opRank().styledName()));
                }
            }
        });
    }

    // ---- Other plugins' permissions kept for some ranks ------------------------------------

    /** ranks.yml restricted-permissions: for this rank and every rank above it, these permission prefixes. */
    record Restricted(String rank, int weight, List<String> prefixes, List<String> except) {

        boolean covers(String node) {
            String n = node.toLowerCase(java.util.Locale.ROOT);
            return prefixes.stream().anyMatch(n::startsWith) && except.stream().noneMatch(n::startsWith);
        }
    }

    private volatile List<Restricted> restricted = List.of();

    private void loadRestricted() {
        ConfigFile.Loaded<List<Restricted>> loaded = file.load(c -> {
            List<Restricted> out = new java.util.ArrayList<>();
            // The server's own list when ranks.yml has the key (even an empty one); the built-in list when it is from before this.
            org.bukkit.configuration.ConfigurationSection sec = c.user().isSet("restricted-permissions")
                    ? c.section("restricted-permissions") : c.bundled().getConfigurationSection("restricted-permissions");
            if (sec == null) {
                return out;
            }
            for (String id : sec.getKeys(false)) {
                Rank rank = registry.get(id.toLowerCase(java.util.Locale.ROOT)).orElse(null);
                if (rank == null) {
                    c.warn("restricted-permissions: '" + id + "' is not a rank. Skipped.");
                    continue;
                }
                List<String> prefixes = new java.util.ArrayList<>(), except = new java.util.ArrayList<>();
                for (String line : sec.getStringList(id)) {
                    String l = line.trim().toLowerCase(java.util.Locale.ROOT);
                    if (l.endsWith("*")) {
                        l = l.substring(0, l.length() - 1);
                    }
                    if (l.startsWith("-")) {
                        except.add(l.substring(1));
                    } else if (!l.isEmpty()) {
                        prefixes.add(l);
                    }
                }
                out.add(new Restricted(rank.id(), rank.weight(), List.copyOf(prefixes), List.copyOf(except)));
            }
            return out;
        });
        restricted = loaded.value() == null ? List.of() : List.copyOf(loaded.value());
    }

    /**
     * What a restricted permission is for a rank: TRUE for the rank it is kept for and the ranks above
     * it, FALSE for everyone else, null when no restriction covers it.
     */
    static Boolean restrictedValue(List<Restricted> restricted, String node, int rankWeight) {
        Boolean value = null;
        for (Restricted r : restricted) {
            if (r.covers(node)) {
                // Covered twice: allowed when any of them allows this rank.
                value = Boolean.TRUE.equals(value) || rankWeight >= r.weight();
            }
        }
        return value;
    }

    /** Sets every restricted permission a plugin has registered, plus each prefix's own "*" node, unless the rank lists it itself. */
    private void applyRestricted(PermissionAttachment attachment, Rank rank) {
        List<Restricted> rules = restricted;
        if (rules.isEmpty()) {
            return;
        }
        java.util.Set<String> nodes = new java.util.TreeSet<>();
        for (org.bukkit.permissions.Permission p : plugin.getServer().getPluginManager().getPermissions()) {
            nodes.add(p.getName());
        }
        for (Restricted r : rules) {
            for (String prefix : r.prefixes()) {
                nodes.add(prefix + "*");
            }
        }
        for (String node : nodes) {
            Boolean value = restrictedValue(rules, node, rank.weight());
            if (value != null && !rank.permissions().containsKey(node) && !rank.permissions().containsKey(node.toLowerCase(java.util.Locale.ROOT))) {
                attachment.setPermission(node, value);
            }
        }
    }

    // ---- Permissions ------------------------------------------------------------------

    /** Early priority, so other plugins' join handlers already see the permissions. */
    /** On a shared database, a login reads that player's rank again: another server may have changed it while this one wasn't told. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(org.bukkit.event.player.AsyncPlayerPreLoginEvent event) {
        if (store == null || !store.isShared()) {
            return;
        }
        try {
            store.refresh(event.getUniqueId()).get(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            plugin.getLogger().warning("[Ranks] Could not read " + event.getName() + "'s rank from the shared database: " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        store.updateName(player.getUniqueId(), player.getName());
        // An operator (made one while offline, or in ops.json) gets the op-rank too.
        if (!syncOp(player, false)) {
            applyPermissions(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        clearPermissions(event.getPlayer());
    }

    public void applyPermissions(Player player) {
        clearPermissions(player);
        Rank rank = rankOf(player.getUniqueId());
        PermissionAttachment attachment = player.addAttachment(plugin);
        attachment.setPermission(rank.groupPermission(), true);
        rank.permissions().forEach(attachment::setPermission);
        applyRestricted(attachment, rank);
        for (String id : tagsOf(player.getUniqueId())) {
            RankTag t = tags.get(id);
            attachment.setPermission(t.permission(), true);
            t.permissions().forEach(attachment::setPermission);
        }
        attachments.put(player.getUniqueId(), attachment);
        // Refreshes which commands the player's client shows and can tab-complete.
        com.phuwmc.core.commands.CommandVisibility.refresh(plugin, player);
    }

    private void clearPermissions(Player player) {
        PermissionAttachment attachment = attachments.remove(player.getUniqueId());
        if (attachment != null) {
            player.removeAttachment(attachment);
        }
    }

    // ---- SimpleChat migration ---------------------------------------------------------

    private void migrateFromSimpleChat(Path target) {
        Path old = plugin.getDataFolder().toPath().getParent().resolve("SimpleChat").resolve("ranks.yml");
        if (Files.exists(target) || !Files.exists(old)) {
            return;
        }
        try {
            Files.createDirectories(target.getParent());
            Files.copy(old, target);
            plugin.getLogger().info("Imported player ranks from plugins/SimpleChat/ranks.yml into data/players.yml."
                    + " You can now remove the SimpleChat jar.");
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not import SimpleChat ranks", e);
        }
    }
}
