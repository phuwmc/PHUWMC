package com.phuwmc.core.moderation;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.moderation.Punishments.Entry;
import com.phuwmc.core.moderation.Punishments.Type;
import com.phuwmc.core.ranks.Rank;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.ItemStack;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Moderation: bans, mutes, warnings, kicks, freezes and banishes, all recorded in the
 * database's punishments table with who, why, when and for how long. Active bans, mutes
 * and freezes are kept in memory (so login and chat checks never wait for the disk) and
 * reloaded from the database at startup, so they survive restarts. Vanish lives in
 * {@link Vanish}, part of this module.
 */
public final class ModerationModule extends Module implements Listener {

    public static final String UNLIMITED = "phuwmc.moderation.unlimited";
    public static final String NOTIFY = "phuwmc.moderation.notify";
    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);

    public record Settings(Map<Type, Long> limits, String defaultReason, boolean notifyStaff, boolean announceBans,
                           boolean announceKicks, List<String> banScreen, List<String> kickScreen, List<String> banishScreen,
                           Set<String> muteBlocked, boolean freezeToSpawn, Set<String> freezeAllowed, boolean freezeInvulnerable,
                           int banishConfirmSeconds, boolean banishEnderChest, boolean vanishFakeMessages, String vanishActionBar,
                           boolean vanishPersist) {
        static Settings from(Cfg c) {
            Map<Type, Long> limits = new java.util.EnumMap<>(Type.class);
            for (Type t : List.of(Type.BAN, Type.MUTE, Type.FREEZE)) {
                String raw = c.string("limits." + t.id());
                Long d = raw.isBlank() || raw.equalsIgnoreCase("none") ? Long.valueOf(Durations.PERMANENT) : Durations.parse(raw);
                if (d == null) {
                    c.warn("limits." + t.id() + " '" + raw + "' is not a duration (like 1d, 12h, 1w2d or none). Using 1d.");
                    d = Durations.DAY;
                }
                limits.put(t, d);
            }
            return new Settings(limits, c.string("default-reason"), c.bool("notify.staff"), c.bool("notify.announce-bans"),
                    c.bool("notify.announce-kicks"), c.lines("screens.ban"), c.lines("screens.kick"), c.lines("screens.banish"),
                    commands(c.lines("mute.blocked-commands")), c.bool("freeze.teleport-to-spawn"),
                    commands(c.lines("freeze.allowed-commands")), c.bool("freeze.invulnerable"),
                    c.integer("banish.confirm-seconds", 5, 300), c.bool("banish.clear-ender-chest"),
                    c.bool("vanish.fake-join-quit-messages"), c.string("vanish.action-bar"), c.bool("vanish.keep-after-restart"));
        }

        private static Set<String> commands(List<String> list) {
            Set<String> out = new HashSet<>();
            list.forEach(s -> out.add(s.trim().toLowerCase(Locale.ROOT).replaceFirst("^/", "")));
            return Set.copyOf(out);
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    final Map<UUID, Entry> bans = new ConcurrentHashMap<>();
    final Map<UUID, Entry> mutes = new ConcurrentHashMap<>();
    final Map<UUID, Entry> freezes = new ConcurrentHashMap<>();
    /** Teleports this module makes itself (to spawn when frozen) are allowed through the freeze. */
    private final Set<UUID> ownTeleport = ConcurrentHashMap.newKeySet();
    final Vanish vanish;

    public Vanish vanish() {
        return vanish;
    }
    private final ModerationService service;
    private final ModerationGui gui;
    private final ConfigFile guiFile;
    private final Reports reports;
    private final StaffChat staffChat;

    public Reports reports() {
        return reports;
    }

    StaffChat staffChat() {
        return staffChat;
    }

    public ModerationModule(PHUWMCCore plugin) {
        super(plugin, "moderation");
        this.file = new ConfigFile(plugin, "moderation.yml");
        this.vanish = new Vanish(plugin, this);
        this.service = new ModerationService(plugin, this);
        this.gui = new ModerationGui(plugin, this);
        this.guiFile = new ConfigFile(plugin, "moderation-gui.yml");
        this.reports = new Reports(plugin);
        this.staffChat = new StaffChat(plugin, reports);
    }

    public ModerationGui gui() {
        return gui;
    }

    private void loadReports() {
        ConfigFile.Loaded<Reports.Settings> r = file.load(Reports.Settings::from);
        reports.update(r.value() != null ? r.value() : file.loadBundled(Reports.Settings::from));
    }

    private ReloadResult loadGui() {
        ConfigFile.Loaded<ModerationGui.Settings> loaded = guiFile.load(ModerationGui::parse);
        if (loaded.value() != null) {
            gui.update(loaded.value());
        } else {
            gui.update(guiFile.loadBundled(ModerationGui::parse));
        }
        return loaded.result();
    }

    /** Every moderation action (commands and the /moderation menus) goes through this. */
    public ModerationService service() {
        return service;
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        loadReports();
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Moderation needs the database, which isn't available (" + plugin.databaseProblem() + ")."
                    + " The moderation module is OFF, so bans and mutes are NOT enforced.");
            return ReloadResult.FAILED;
        }
        long now = System.currentTimeMillis();
        try {
            // Blocking once at startup, so nobody banned can slip in before the list is loaded.
            plugin.database().transaction(c -> Punishments.expire(c, now)).get();
            List<Entry> active = plugin.database().query(c -> Punishments.allActive(c, now)).get();
            for (Entry e : active) {
                mapFor(e.type()).put(e.uuid(), e);
            }
            plugin.getLogger().info("Moderation: " + bans.size() + " active bans, " + mutes.size() + " mutes, "
                    + freezes.size() + " freezes.");
        } catch (Exception e) {
            plugin.getLogger().severe("Could not load bans and mutes from the database: " + e.getMessage()
                    + ". The moderation module is OFF.");
            return ReloadResult.FAILED;
        }
        listen(this);
        listen(vanish);
        if (plugin.network() != null) {
            plugin.network().on("moderation", this::fromNetwork);
            staffChat.listen(plugin.network());
        }
        vanish.enable();
        repeat(this::checkExpiry, 200, 200);
        plugin.setModerationHooks(vanish::isVanished, this::muteMessage);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (freezes.containsKey(p.getUniqueId())) {
                applyFreeze(p, false);
            }
        }
        return loaded.result().and(loadGui());
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        loadReports();
        return loaded.result().and(loadGui());
    }

    @Override
    protected void onDisable() {
        plugin.setModerationHooks(null, null);
        vanish.disable();
        bans.clear();
        mutes.clear();
        freezes.clear();
    }

    public Settings settings() {
        return settings;
    }

    Map<UUID, Entry> mapFor(Type type) {
        return switch (type) {
            case BAN -> bans;
            case MUTE -> mutes;
            case FREEZE -> freezes;
            default -> throw new IllegalArgumentException(type.name());
        };
    }

    /** The active punishment, or null (expired ones are treated as gone straight away). */
    public Entry active(Type type, UUID id) {
        Entry e = mapFor(type).get(id);
        return e != null && e.activeAt(System.currentTimeMillis()) ? e : null;
    }

    // ---- Who may punish whom ------------------------------------------------------------

    static String actorName(CommandSender sender) {
        return sender instanceof Player p ? p.getName() : "CONSOLE";
    }

    static UUID actorId(CommandSender sender) {
        return sender instanceof Player p ? p.getUniqueId() : null;
    }

    private int weight(UUID id) {
        Rank r = plugin.rankOf(id);
        return r == null ? 0 : r.weight();
    }

    /** Staff can only act on players of a lower rank. The console can act on anyone. */
    boolean outranks(CommandSender sender, UUID target) {
        if (!(sender instanceof Player p)) {
            return true;
        }
        if (p.getUniqueId().equals(target)) {
            return false;
        }
        if (plugin.rankOf(target) == null) {
            return true; // ranks module off: no hierarchy to check
        }
        return weight(p.getUniqueId()) > weight(target);
    }

    /**
     * Whether the sender may lift or replace a punishment someone else gave. Staff with
     * phuwmc.moderation.unlimited (Admins) and the console may; others only when it was
     * given by someone of their rank or lower (so a Mod can't undo an Admin's decision).
     */
    boolean mayOverride(CommandSender sender, Entry e) {
        if (!(sender instanceof Player p) || p.hasPermission(UNLIMITED)) {
            return true;
        }
        if (e.actorUuid() == null) {
            return false; // given by the console
        }
        return e.actorUuid().equals(p.getUniqueId()) || weight(e.actorUuid()) <= weight(p.getUniqueId());
    }

    /** The longest this sender may give, or PERMANENT for no limit. */
    long limitFor(CommandSender sender, Type type) {
        if (!(sender instanceof Player p) || p.hasPermission(UNLIMITED)) {
            return Durations.PERMANENT;
        }
        return settings.limits().getOrDefault(type, Durations.DAY);
    }

    // ---- Messages -----------------------------------------------------------------------

    TagResolver tags(Entry e) {
        long now = System.currentTimeMillis();
        return TagResolver.resolver(
                Placeholder.unparsed("player", e.name()),
                Placeholder.unparsed("reason", e.reason()),
                Placeholder.unparsed("actor", e.actorName()),
                Placeholder.unparsed("id", String.valueOf(e.id())),
                Placeholder.unparsed("type", e.type().id()),
                Placeholder.unparsed("duration", e.expires() == null ? "permanent" : Durations.format(e.expires() - e.created())),
                Placeholder.unparsed("remaining", e.expires() == null ? "never" : Durations.format(e.expires() - now)),
                Placeholder.unparsed("expires", e.expires() == null ? "never" : date(e.expires())),
                Placeholder.unparsed("date", date(e.created())));
    }

    static String date(long millis) {
        return DATE.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    Component screen(List<String> lines, Entry e) {
        return Text.parse(String.join("\n", lines), tags(e));
    }

    /** Tells staff (and always the console/log) about an action. */
    void notifyStaff(String key, Entry e, CommandSender except) {
        Component line = Text.parse(plugin.messages().raw("prefix")).append(plugin.messages().get(key, tags(e)));
        plugin.getLogger().info("[Moderation] " + Text.plain(plugin.messages().get(key, tags(e))));
        if (!settings.notifyStaff()) {
            return;
        }
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (p != except && p.hasPermission(NOTIFY)) {
                p.sendMessage(line);
            }
        }
    }

    void announce(String key, Entry e) {
        Component line = Text.parse(plugin.messages().raw("prefix")).append(plugin.messages().get(key, tags(e)));
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (!p.hasPermission(NOTIFY)) {
                p.sendMessage(line);
            }
        }
    }

    // ---- Effects ------------------------------------------------------------------------

    /** Called on the main thread after a punishment is saved. */
    void applied(Entry e) {
        tellNetwork("apply", e);
        appliedHere(e, true);
    }

    /** Whether a player of this name is online on another server of the network right now. */
    boolean onAnotherServer(String name) {
        var net = plugin.network();
        if (net == null || !net.active() || name == null) {
            return false;
        }
        for (String other : net.namesElsewhere()) {
            if (other.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    /** The other servers of a network do the same for their players (no announcement: the server it came from made it). */
    void tellNetwork(String what, Entry e) {
        var net = plugin.network();
        if (net != null && net.active()) {
            net.publish("moderation", e.uuid(), what + ":" + e.type().name());
        }
    }

    /** A punishment given or lifted on another server of the network. */
    private void fromNetwork(com.phuwmc.core.network.Network.Event ev) {
        if (ev.uuid() == null || ev.data() == null || !ev.data().contains(":")) {
            return;
        }
        String[] parts = ev.data().split(":", 2);
        Type type;
        try {
            type = Type.valueOf(parts[1]);
        } catch (IllegalArgumentException e) {
            return;
        }
        UUID id = ev.uuid();
        if (parts[0].equals("lift")) {
            if (type != Type.BAN && type != Type.MUTE && type != Type.FREEZE) {
                return;
            }
            Entry was = mapFor(type).get(id);
            if (was != null) {
                liftedHere(was, false);
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (type == Type.BANISH) {
            // Banished from another server while they are here: the inventory goes and they are removed, as there.
            if (plugin.getServer().getPlayer(id) == null) {
                return;
            }
            plugin.database().transaction(c -> {
                Punishments.takePending(c, id, "banish");
                List<Entry> h = Punishments.history(c, id, 0, 5);
                return h.stream().filter(x -> x.type() == Type.BANISH).findFirst().orElse(null);
            }).whenComplete((e, error) -> plugin.sync(() -> {
                Player p = plugin.getServer().getPlayer(id);
                if (p == null) {
                    return;
                }
                clearInventory(p);
                if (e != null) {
                    plugin.kick(p, screen(settings.banishScreen(), e));
                }
            }));
            return;
        }
        if (type == Type.KICK || type == Type.WARN) {
            // Not kept as active: show the newest one of that kind.
            plugin.database().query(c -> {
                List<Entry> h = Punishments.history(c, id, 0, 5);
                return h.stream().filter(x -> x.type() == type).findFirst().orElse(null);
            }).whenComplete((e, error) -> plugin.sync(() -> {
                if (e != null) {
                    appliedHere(e, false);
                }
            }));
            return;
        }
        plugin.database().query(c -> Punishments.active(c, id, type, now)).whenComplete((e, error) -> plugin.sync(() -> {
            if (e != null) {
                appliedHere(e, false);
            }
        }));
    }

    private void appliedHere(Entry e, boolean announce) {
        Player online = plugin.getServer().getPlayer(e.uuid());
        switch (e.type()) {
            case BAN -> {
                bans.put(e.uuid(), e);
                if (online != null) {
                    plugin.kick(online, screen(settings.banScreen(), e));
                }
                if (announce && settings.announceBans()) {
                    announce("moderation.announce-ban", e);
                }
            }
            case MUTE -> {
                mutes.put(e.uuid(), e);
                if (online != null) {
                    plugin.messages().send(online, e.permanent() ? "moderation.muted-permanent" : "moderation.muted", tags(e));
                }
            }
            case FREEZE -> {
                freezes.put(e.uuid(), e);
                if (online != null) {
                    applyFreeze(online, true);
                }
            }
            case KICK -> {
                if (online != null) {
                    plugin.kick(online, screen(settings.kickScreen(), e));
                }
                if (announce && settings.announceKicks()) {
                    announce("moderation.announce-kick", e);
                }
            }
            case WARN -> {
                if (online != null) {
                    plugin.messages().send(online, "moderation.warned", tags(e));
                }
            }
            default -> {
            }
        }
    }

    /** Called on the main thread after a punishment was lifted or ran out. */
    void lifted(Entry e, boolean expired) {
        if (!expired) {
            tellNetwork("lift", e);
        }
        liftedHere(e, expired);
    }

    private void liftedHere(Entry e, boolean expired) {
        mapFor(e.type()).remove(e.uuid());
        Player online = plugin.getServer().getPlayer(e.uuid());
        if (online == null) {
            if (e.type() == Type.FREEZE && settings.freezeInvulnerable()) {
                // Minecraft saved them as invulnerable; undo that when they next join.
                long now = System.currentTimeMillis();
                plugin.database().transaction(c -> {
                    Punishments.addPending(c, e.uuid(), "unfreeze", null, now);
                    return null;
                });
            }
            return;
        }
        switch (e.type()) {
            case MUTE -> plugin.messages().send(online, "moderation.unmuted-you");
            case FREEZE -> {
                online.setInvulnerable(false);
                plugin.messages().send(online, "moderation.unfrozen-you");
            }
            default -> {
            }
        }
    }

    private void checkExpiry() {
        long now = System.currentTimeMillis();
        boolean any = false;
        for (Map<UUID, Entry> map : List.of(bans, mutes, freezes)) {
            for (Entry e : List.copyOf(map.values())) {
                if (e.expiredAt(now)) {
                    lifted(e, true);
                    any = true;
                }
            }
        }
        if (any) {
            plugin.database().transaction(c -> Punishments.expire(c, now)).thenAccept(list -> plugin.sync(() -> {
                for (Entry e : list) {
                    plugin.getLogger().info("[Moderation] The " + e.type().id() + " of " + e.name() + " (#" + e.id() + ") has expired.");
                }
            }));
        }
    }

    // ---- Bans -----------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (plugin.database().kind() == com.phuwmc.core.core.Database.Kind.MYSQL) {
            // A shared database: read this player's ban, mute and freeze again (another server may have given or lifted one).
            UUID id = event.getUniqueId();
            long now = System.currentTimeMillis();
            try {
                Entry[] found = plugin.database().query(c -> new Entry[]{Punishments.active(c, id, Type.BAN, now),
                        Punishments.active(c, id, Type.MUTE, now), Punishments.active(c, id, Type.FREEZE, now)})
                        .get(5, java.util.concurrent.TimeUnit.SECONDS);
                Type[] types = {Type.BAN, Type.MUTE, Type.FREEZE};
                for (int i = 0; i < types.length; i++) {
                    if (found[i] != null) {
                        mapFor(types[i]).put(id, found[i]);
                    } else {
                        mapFor(types[i]).remove(id);
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("[Moderation] Could not read " + event.getName() + " from the shared database: " + e.getMessage());
            }
        }
        Entry ban = active(Type.BAN, event.getUniqueId());
        if (ban != null) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, screen(settings.banScreen(), ban));
        }
    }

    // ---- Mutes ----------------------------------------------------------------------------

    /** The message for a muted player, or null if they aren't muted. */
    public String muteMessage(Player p) {
        Entry e = active(Type.MUTE, p.getUniqueId());
        if (e == null) {
            return null;
        }
        String key = e.permanent() ? "moderation.you-are-muted-permanent" : "moderation.you-are-muted";
        return plugin.messages().raw("prefix") + Text.serialize(plugin.messages().get(key, tags(e)));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        String msg = muteMessage(event.getPlayer());
        if (msg != null) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Text.parse(msg));
        }
    }

    private static String commandName(String message) {
        String cmd = message.startsWith("/") ? message.substring(1) : message;
        int space = cmd.indexOf(' ');
        return (space < 0 ? cmd : cmd.substring(0, space)).toLowerCase(Locale.ROOT);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        String name = commandName(event.getMessage());
        String bare = name.contains(":") ? name.substring(name.indexOf(':') + 1) : name;
        if (freezes.containsKey(p.getUniqueId()) && active(Type.FREEZE, p.getUniqueId()) != null
                && !settings.freezeAllowed().contains(name) && !settings.freezeAllowed().contains(bare)) {
            event.setCancelled(true);
            plugin.messages().send(p, "moderation.frozen-no-commands");
            return;
        }
        // Another name for a command (commands.yml, manage) is no way around a mute.
        if (settings.muteBlocked().contains(name) || settings.muteBlocked().contains(bare) || settings.muteBlocked().contains(plugin.commandName(bare))) {
            String msg = muteMessage(p);
            if (msg != null) {
                event.setCancelled(true);
                p.sendMessage(Text.parse(msg));
            }
        }
    }

    // ---- Freeze ---------------------------------------------------------------------------

    public boolean isFrozen(Player p) {
        return freezes.containsKey(p.getUniqueId()) && active(Type.FREEZE, p.getUniqueId()) != null;
    }

    void applyFreeze(Player p, boolean tell) {
        Entry e = freezes.get(p.getUniqueId());
        if (e == null) {
            return;
        }
        if (p.isInsideVehicle()) {
            p.leaveVehicle();
        }
        p.setFlying(false);
        if (settings.freezeInvulnerable()) {
            p.setInvulnerable(true);
        }
        Location spawn = settings.freezeToSpawn() && plugin.spawn() != null && plugin.spawn().isEnabled()
                ? plugin.spawn().arrivalFor(p) : null;
        if (spawn != null) {
            ownTeleport.add(p.getUniqueId());
            plugin.teleports().notForBack(p);
            p.teleportAsync(spawn, PlayerTeleportEvent.TeleportCause.PLUGIN).whenComplete((ok, err) -> ownTeleport.remove(p.getUniqueId()));
        }
        if (tell) {
            plugin.messages().send(p, e.permanent() ? "moderation.frozen-permanent" : "moderation.frozen", tags(e));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!freezes.containsKey(event.getPlayer().getUniqueId()) || ownTeleport.contains(event.getPlayer().getUniqueId())) {
            return;
        }
        if (!isFrozen(event.getPlayer())) {
            return;
        }
        Location from = event.getFrom(), to = event.getTo();
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            // They may still look around.
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            event.setTo(back);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player p = event.getPlayer();
        if (freezes.containsKey(p.getUniqueId()) && !ownTeleport.contains(p.getUniqueId()) && isFrozen(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFlight(PlayerToggleFlightEvent event) {
        if (event.isFlying() && isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player p && isFrozen(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onVehicle(VehicleEnterEvent event) {
        if (event.getEntered() instanceof Player p && isFrozen(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player p && isFrozen(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (settings.freezeInvulnerable() && event.getEntity() instanceof Player p && isFrozen(p)) {
            event.setCancelled(true);
        }
    }

    // ---- Join and quit ----------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        if (isFrozen(p)) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && isEnabled()) {
                    applyFreeze(p, true);
                }
            }, 5);
        }
        Entry mute = active(Type.MUTE, id);
        if (mute != null) {
            plugin.messages().send(p, mute.permanent() ? "moderation.muted-permanent" : "moderation.muted", tags(mute));
        }
        plugin.database().transaction(c -> Punishments.takePending(c, id)).whenComplete((pending, err) -> plugin.sync(() -> {
            if (err != null || !p.isOnline()) {
                if (err != null) {
                    plugin.getLogger().warning("Could not read pending moderation actions for " + p.getName() + ": " + err.getMessage());
                }
                return;
            }
            for (String[] action : pending) {
                if (action[0].equals("unfreeze")) {
                    if (!isFrozen(p)) {
                        p.setInvulnerable(false);
                    }
                } else if (action[0].equals("banish")) {
                    clearInventory(p);
                    plugin.messages().send(p, "moderation.banished-while-away", Placeholder.unparsed("actor", action[1] == null ? "staff" : action[1]));
                } else if (action[0].startsWith("warn:")) {
                    String[] parts = action[1] == null ? new String[]{"staff", ""} : action[1].split("\n", 2);
                    plugin.messages().send(p, "moderation.warned-while-away", Placeholder.unparsed("actor", parts[0]),
                            Placeholder.unparsed("reason", parts.length > 1 ? parts[1] : ""));
                }
            }
        }));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        ownTeleport.remove(event.getPlayer().getUniqueId());
    }

    void clearInventory(Player p) {
        p.getInventory().clear();
        p.getInventory().setArmorContents(new ItemStack[4]);
        p.getInventory().setItemInOffHand(null);
        p.setItemOnCursor(null);
        if (settings.banishEnderChest()) {
            p.getEnderChest().clear();
        }
    }

    /** The lowest rank (by weight), which banish gives. */
    Rank lowestRank() {
        var ranks = plugin.ranks();
        if (ranks == null || !ranks.isEnabled()) {
            return null;
        }
        Rank lowest = null;
        for (Rank r : ranks.registry().all()) {
            if (lowest == null || r.weight() < lowest.weight()) {
                lowest = r;
            }
        }
        return lowest;
    }
}
