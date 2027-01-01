package com.phuwmc.core.commands;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.GameMode;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * General player commands from commands.yml: /discord, /gms /gmc /gmsp and /fly.
 *
 * Flight given with /fly is remembered in the database, so it survives a disconnect
 * or restart, and is re-checked against permissions and disabled worlds on join,
 * world change and game mode change.
 */
public final class UtilityModule extends Module implements Listener {

    public static final String DISCORD = "phuwmc.discord";
    public static final String FLY = "phuwmc.fly";
    public static final String FLY_OTHERS = "phuwmc.fly.others";
    public static final String GAMEMODE_OTHERS = "phuwmc.gamemode.others";
    public static final String FLY_SPEED = "phuwmc.flyspeed";

    public record Settings(boolean discordEnabled, String discordLink, List<String> discordLines,
                           boolean gamemodeEnabled, boolean flyEnabled, boolean flyRestoreOnJoin,
                           boolean flyKeepOnWorldChange, Set<String> flyDisabledWorlds, int noFallSeconds,
                           boolean flySpeedEnabled) {
        static Settings from(Cfg c) {
            Set<String> worlds = new java.util.HashSet<>();
            c.lines("fly.disabled-worlds").forEach(w -> worlds.add(w.trim().toLowerCase(Locale.ROOT)));
            String link = c.string("discord.link").trim();
            if (!link.startsWith("https://") && !link.startsWith("http://")) {
                c.warn("discord.link should start with https://. Players may not be able to click it.");
            }
            return new Settings(c.bool("discord.enabled"), link, c.lines("discord.message"),
                    c.bool("gamemode.enabled"), c.bool("fly.enabled"), c.bool("fly.restore-on-join"),
                    c.bool("fly.keep-on-world-change"), Set.copyOf(worlds), c.integer("fly.no-fall-damage-seconds", 0, 120),
                    c.bool("flyspeed.enabled"));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    /** Players who have flight from /fly (not from creative or spectator). */
    private final Set<UUID> flying = ConcurrentHashMap.newKeySet();
    /** Fall damage is ignored until this time after flight is turned off. */
    private final Map<UUID, Long> softLanding = new ConcurrentHashMap<>();

    public UtilityModule(PHUWMCCore plugin) {
        super(plugin, "commands");
        this.file = new ConfigFile(plugin, "commands.yml");
        this.own = new OwnCommands(plugin);
    }

    private CommandVisibility visibility;
    private final OwnCommands own;
    private BlockCommands blockCommands;

    /** Blocks that run a command (/blockcmd), or null while this module is off. */
    public BlockCommands blockCommands() {
        return blockCommands;
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        // The Discord link from this file, usable in any PHUWMC text (announcements, MOTD...).
        plugin.placeholders().register("discord_link", p -> safeLink(settings.discordLink()));
        ConfigFile.Loaded<CommandVisibility.Settings> vis = file.load(CommandVisibility.Settings::from);
        visibility = new CommandVisibility(plugin, vis.value() != null ? vis.value() : file.loadBundled(CommandVisibility.Settings::from), own);
        listen(visibility);
        // Once the server has its own commands in place; until then none is missing for anybody.
        ConfigFile.Loaded<OwnCommands.Settings> mine = file.load(OwnCommands.Settings::from);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (isEnabled() && mine.value() != null) {
                own.update(mine.value());
            }
        });
        blockCommands = new BlockCommands(plugin);
        listen(blockCommands);
        blockCommands.start();
        plugin.getServer().getOnlinePlayers().forEach(Player::updateCommands);
        // After /phuwmc reload, players who are online keep the flight they had.
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (p.getAllowFlight() && isSurvivalLike(p)) {
                flying.add(p.getUniqueId());
            }
        }
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            recheckFlight(p, true);
        }
        ConfigFile.Loaded<CommandVisibility.Settings> vis = file.load(CommandVisibility.Settings::from);
        if (vis.value() != null && visibility != null) {
            visibility.update(vis.value());
        }
        ConfigFile.Loaded<OwnCommands.Settings> mine = file.load(OwnCommands.Settings::from);
        if (mine.value() != null) {
            own.update(mine.value());
        }
        return loaded.result();
    }

    public Settings settings() {
        return settings;
    }

    /** The link as text that is safe inside <click:open_url:'...'>. */
    static String safeLink(String link) {
        return link.replace("'", "%27").replace("<", "").replace(">", "").replace(" ", "%20");
    }

    @Override
    protected void onDisable() {
        try {
            own.clear();
        } catch (RuntimeException e) {
            plugin.getLogger().warning("The own commands could not be taken away: " + e);
        }
        if (blockCommands != null) {
            blockCommands.stop();
            blockCommands = null;
        }
        plugin.placeholders().unregister("discord_link");
        // Send everyone the full list again (the hiding listener is removed after this).
        try {
            plugin.getServer().getScheduler().runTask(plugin, () -> plugin.getServer().getOnlinePlayers().forEach(Player::updateCommands));
        } catch (IllegalStateException | org.bukkit.plugin.IllegalPluginAccessException ignored) {
            // the server is stopping
        }
    }

    /** Whether a non-op would see this command label (for checks). */
    public boolean visibleToPlayers(String label) {
        return visibility == null || visibility.visible(label);
    }

    // ---- Flight -----------------------------------------------------------------------

    private static boolean isSurvivalLike(Player p) {
        return p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
    }

    private boolean worldAllows(Player p) {
        return !settings.flyDisabledWorlds().contains(p.getWorld().getName().toLowerCase(Locale.ROOT));
    }

    public boolean hasFly(Player p) {
        return flying.contains(p.getUniqueId());
    }

    /** Turns /fly flight on or off for a player. */
    public void setFly(Player p, boolean on) {
        if (on) {
            flying.add(p.getUniqueId());
            p.setAllowFlight(true);
            softLanding.remove(p.getUniqueId());
        } else {
            flying.remove(p.getUniqueId());
            if (isSurvivalLike(p)) {
                softLanding.put(p.getUniqueId(), System.currentTimeMillis() + settings.noFallSeconds() * 1000L);
                p.setFlying(false);
                p.setAllowFlight(false);
            }
        }
        save(p, on);
    }

    private void save(Player p, boolean on) {
        if (!plugin.database().isOpen()) {
            return;
        }
        UUID id = p.getUniqueId();
        String name = p.getName();
        plugin.database().query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO players(uuid, name, name_lower, last_seen, flying) VALUES(?,?,?,?,?)"
                            + " ON CONFLICT(uuid) DO UPDATE SET name=excluded.name, name_lower=excluded.name_lower,"
                            + " last_seen=excluded.last_seen, flying=excluded.flying")) {
                s.setString(1, id.toString());
                s.setString(2, name);
                s.setString(3, name.toLowerCase(Locale.ROOT));
                s.setLong(4, System.currentTimeMillis());
                s.setInt(5, on ? 1 : 0);
                return s.executeUpdate();
            }
        }).exceptionally(e -> {
            plugin.getLogger().warning("Could not save flight for " + name + ": " + e.getMessage());
            return 0;
        });
    }

    /**
     * Makes flight match the rules: /fly flight needs the permission and an allowed world.
     * Minecraft remembers "may fly" in player data, so flight that wasn't given by /fly
     * (or no longer allowed) is also removed here.
     */
    private void recheckFlight(Player p, boolean tell) {
        if (!isSurvivalLike(p)) {
            return;
        }
        boolean want = settings.flyEnabled() && flying.contains(p.getUniqueId()) && p.hasPermission(FLY) && worldAllows(p);
        if (want && !p.getAllowFlight()) {
            p.setAllowFlight(true);
        } else if (!want && flying.contains(p.getUniqueId())) {
            String reason = !worldAllows(p) ? "commands.fly.world-disabled" : "commands.fly.lost-permission";
            setFly(p, false);
            if (tell) {
                plugin.messages().send(p, reason, Placeholder.unparsed("world", p.getWorld().getName()));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        if (!plugin.database().isOpen()) {
            if (p.getAllowFlight() && isSurvivalLike(p) && p.hasPermission(FLY) && settings.flyRestoreOnJoin()) {
                flying.add(id);
            }
            return;
        }
        String name = p.getName();
        plugin.database().query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT flying FROM players WHERE uuid=?")) {
                s.setString(1, id.toString());
                try (var rs = s.executeQuery()) {
                    return rs.next() && rs.getInt(1) == 1;
                }
            }
        }).whenComplete((stored, error) -> plugin.sync(() -> {
            if (!p.isOnline() || !isEnabled()) {
                return;
            }
            boolean restore = error == null && Boolean.TRUE.equals(stored) && settings.flyRestoreOnJoin();
            if (restore) {
                flying.add(id);
                // Minecraft also remembers whether they were flying, so someone who left mid-air stays up.
                recheckFlight(p, true);
            } else if (isSurvivalLike(p) && p.getAllowFlight() && !flying.contains(id)
                    && settings.flyEnabled() && p.hasPermission(FLY) && worldAllows(p)) {
                flying.add(id);
            } else if (isSurvivalLike(p) && p.getAllowFlight() && !flying.contains(id)) {
                // Flight saved by Minecraft that the player isn't allowed any more.
                softLanding.put(id, System.currentTimeMillis() + settings.noFallSeconds() * 1000L);
                p.setFlying(false);
                p.setAllowFlight(false);
            }
            if (error == null) {
                save(p, flying.contains(id));
            } else {
                plugin.getLogger().warning("Could not read flight for " + name + ": " + error.getMessage());
            }
        }));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        save(event.getPlayer(), flying.contains(id));
        flying.remove(id);
        softLanding.remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player p = event.getPlayer();
        if (!flying.contains(p.getUniqueId())) {
            return;
        }
        if (!settings.flyKeepOnWorldChange()) {
            setFly(p, false);
            plugin.messages().send(p, "commands.fly.disabled");
            return;
        }
        // Next tick: Minecraft may reset flight while the world changes.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && isEnabled()) {
                recheckFlight(p, true);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        Player p = event.getPlayer();
        if (!flying.contains(p.getUniqueId())) {
            return;
        }
        // Leaving creative or spectator turns flight off; give /fly flight back.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && isEnabled()) {
                recheckFlight(p, true);
            }
        });
    }

    /**
     * Minecraft resets "may fly" when a player respawns after dying, so /fly flight was lost
     * on death while PHUWMC still thought it was on (the next /fly then turned it "off").
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        if (!flying.contains(p.getUniqueId())) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && isEnabled()) {
                recheckFlight(p, true);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFall(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL || !(event.getEntity() instanceof Player p)) {
            return;
        }
        Long until = softLanding.remove(p.getUniqueId());
        if (until != null && System.currentTimeMillis() <= until) {
            event.setCancelled(true);
        }
    }

    // ---- Commands ---------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, UtilityModule module) {
        return List.of(
                new DiscordCommand(plugin, module),
                new ApplyCommand(plugin, module),
                new GamemodeCommand(plugin, module, "gms", GameMode.SURVIVAL, "phuwmc.gamemode.survival", List.of()),
                new GamemodeCommand(plugin, module, "gmc", GameMode.CREATIVE, "phuwmc.gamemode.creative", List.of()),
                new GamemodeCommand(plugin, module, "gmsp", GameMode.SPECTATOR, "phuwmc.gamemode.spectator", List.of()),
                new FlyCommand(plugin, module),
                new FlySpeedCommand(plugin, module),
                new BlockCmdCommand(plugin, module));
    }

    /**
     * /flyspeed 1-20 as Bukkit's fly speed: 1 is Minecraft's normal 0.1, 20 is the fastest (1.0),
     * evenly spaced in between (each step adds 0.9 / 19, about 0.047).
     */
    public static float flySpeedFor(int level) {
        int n = Math.max(1, Math.min(20, level));
        return (float) (0.1 + (n - 1) * 0.9 / 19.0);
    }

    /**
     * The /flyspeed argument as a level, or null when it must be refused.
     * {@code reset}, {@code default} and {@code normal} are level 1. 0, negatives and
     * anything that isn't a whole number from 1 to 20 (such as 5.5) are refused.
     */
    static Integer flySpeedLevel(String raw) {
        if (raw == null) {
            return null;
        }
        String in = raw.trim().toLowerCase(Locale.ROOT);
        if (in.equals("reset") || in.equals("default") || in.equals("normal")) {
            return 1;
        }
        int level;
        try {
            level = Integer.parseInt(in);
        } catch (NumberFormatException e) {
            return null;
        }
        return level >= 1 && level <= 20 ? level : null;
    }

    /** /flyspeed &lt;1-20|reset&gt;: the player's own flight speed. Doesn't turn flight on or off (that's /fly). */
    static final class FlySpeedCommand extends CoreCommand {
        private static final List<String> OPTIONS;

        static {
            List<String> o = new java.util.ArrayList<>();
            for (int i = 1; i <= 20; i++) {
                o.add(String.valueOf(i));
            }
            o.add("reset");
            OPTIONS = List.copyOf(o);
        }

        private final UtilityModule module;

        FlySpeedCommand(PHUWMCCore plugin, UtilityModule module) {
            super(plugin, "flyspeed", "Set your own flight speed (1-20)", List.of("fs"), "commands", FLY_SPEED);
            this.module = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (!module.settings().flySpeedEnabled()) {
                messages().send(sender, "commands.disabled");
                return;
            }
            if (!require(sender, FLY_SPEED)) {
                return;
            }
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            if (args.length != 1) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/flyspeed <1-20|reset>"));
                return;
            }
            String in = args[0].trim().toLowerCase(Locale.ROOT);
            Integer parsed = flySpeedLevel(in);
            if (parsed == null) {
                messages().send(sender, "commands.flyspeed.invalid");
                return;
            }
            int level = parsed;
            float speed = flySpeedFor(level);
            p.setFlySpeed(speed);
            if (level == 1 && !Character.isDigit(in.charAt(0))) {
                messages().send(p, "commands.flyspeed.reset");
            } else {
                messages().send(p, "commands.flyspeed.set", Placeholder.unparsed("speed", String.valueOf(level)),
                        Placeholder.unparsed("multiplier", String.format(Locale.ROOT, "%.1f", speed / 0.1f)));
            }
            plugin.getLogger().info("[Fly] " + p.getName() + " set their flight speed to " + level + "/20 (" + speed + ").");
            // A WorldGuard Extra Flags Plus fly-speed region flag sets the speed back; say so rather than look broken.
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && Math.abs(p.getFlySpeed() - speed) > 0.001f) {
                    messages().send(p, "commands.flyspeed.overridden");
                }
            }, 2L);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? OPTIONS : List.of();
        }
    }

    static final class DiscordCommand extends CoreCommand {
        private final UtilityModule module;

        DiscordCommand(PHUWMCCore plugin, UtilityModule module) {
            super(plugin, "discord", "Get the server's Discord invite", List.of(), "commands", DISCORD);
            this.module = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            // With DiscordSRV installed, "/discord link", "/discord unlink" etc. are its account
            // commands: hand anything after /discord to it. Plain /discord shows PHUWMC's invite.
            if (args.length > 0) {
                org.bukkit.command.PluginCommand dsrv = discordSrvCommand();
                if (dsrv != null) {
                    dsrv.execute(sender, "discord", args);
                    return;
                }
            }
            if (args.length > 0 && sender instanceof Player p && (args[0].equalsIgnoreCase("link") || args[0].equalsIgnoreCase("unlink"))) {
                if (plugin.network() == null || !plugin.network().active() || plugin.studioDesk() == null) {
                    messages().send(sender, "discord.unavailable");
                } else if (args[0].equalsIgnoreCase("link")) {
                    plugin.studioDesk().link(p);
                } else {
                    plugin.studioDesk().unlink(p);
                }
                return;
            }
            Settings s = module.settings();
            if (!s.discordEnabled()) {
                messages().send(sender, "commands.disabled");
                return;
            }
            Player player = sender instanceof Player p ? p : null;
            // The link goes in as text, so it also works inside <click:open_url:'<link>'>.
            String link = safeLink(s.discordLink());
            for (String line : s.discordLines()) {
                sender.sendMessage(Text.parse(plugin.placeholders().apply(line.replace("<link>", link), player)));
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            org.bukkit.command.PluginCommand dsrv = discordSrvCommand();
            if (dsrv == null) {
                return args.length == 1 ? List.of("link", "unlink") : List.of();
            }
            try {
                List<String> out = dsrv.tabComplete(sender, "discord", args);
                return out == null ? List.of() : out;
            } catch (RuntimeException e) {
                return List.of();
            }
        }
    }

    /** /apply: applications for staff and the Build Team are sent on Discord, by someone whose account is linked. */
    static final class ApplyCommand extends CoreCommand {
        private final UtilityModule module;

        ApplyCommand(PHUWMCCore plugin, UtilityModule module) {
            super(plugin, "apply", "Apply for staff or the Build Team", List.of(), "commands", DISCORD);
            this.module = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (!(sender instanceof Player p)) {
                messages().send(sender, "player-only");
                return;
            }
            var link = com.phuwmc.core.core.Messages.literal("link", safeLink(module.settings().discordLink()));
            // The Studio keeps who is linked; without it there is no such table, and nobody is.
            plugin.database().query(c -> {
                try (var st = c.prepareStatement("SELECT 1 FROM studio_discord_links WHERE uuid = ?")) {
                    st.setString(1, p.getUniqueId().toString());
                    try (var rs = st.executeQuery()) {
                        return rs.next();
                    }
                }
            }).whenComplete((linked, e) -> plugin.sync(() -> messages().send(p, e == null && linked ? "apply.linked" : "apply.not-linked", link)));
        }
    }

    /** DiscordSRV's /discord, if DiscordSRV is installed and running. */
    static org.bukkit.command.PluginCommand discordSrvCommand() {
        org.bukkit.plugin.Plugin p = org.bukkit.Bukkit.getPluginManager().getPlugin("DiscordSRV");
        if (p == null || !p.isEnabled()) {
            return null;
        }
        org.bukkit.command.PluginCommand cmd = org.bukkit.Bukkit.getPluginCommand("discordsrv:discord");
        return cmd != null && cmd.getPlugin() == p ? cmd : null;
    }

    /** Admins: /gmc everywhere. Without it /gmc is refused in the lobby world and in minigames. */
    public static final String CREATIVE_ANYWHERE = "phuwmc.gamemode.anywhere";

    /** True in the lobby (the world of the minigames hub, or of the server's spawn) and anywhere a minigame owns the player. */
    static boolean creativeOffLimits(PHUWMCCore plugin, Player player) {
        var games = plugin.minigames();
        org.bukkit.World lobby = null;
        if (games != null && games.isEnabled()) {
            if (games.owns(player)) {
                return true;
            }
            org.bukkit.Location hub = games.hubFor(player);
            lobby = hub == null ? null : hub.getWorld();
        } else if (plugin.spawn() != null && plugin.isModuleEnabled("spawn")) {
            org.bukkit.Location spawn = plugin.spawn().spawnFor(player);
            lobby = spawn == null ? null : spawn.getWorld();
        }
        return lobby != null && lobby.equals(player.getWorld());
    }

    static final class GamemodeCommand extends CoreCommand {
        private final UtilityModule module;
        private final GameMode mode;
        private final String node;

        GamemodeCommand(PHUWMCCore plugin, UtilityModule module, String name, GameMode mode, String node, List<String> aliases) {
            super(plugin, name, "Switch to " + mode.name().toLowerCase(Locale.ROOT) + " mode", aliases, "commands", node);
            this.module = module;
            this.mode = mode;
            this.node = node;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (!module.settings().gamemodeEnabled()) {
                messages().send(sender, "commands.disabled");
                return;
            }
            String modeName = mode.name().toLowerCase(Locale.ROOT);
            if (args.length == 0) {
                Player player = requirePlayer(sender);
                if (player == null) {
                    return;
                }
                // Creative in the lobby or in a minigame is for Admins: Mods are players there, with a few extra commands.
                if (mode == GameMode.CREATIVE && !player.hasPermission(CREATIVE_ANYWHERE) && creativeOffLimits(plugin, player)) {
                    messages().send(player, "commands.gamemode.not-here");
                    return;
                }
                player.setGameMode(mode);
                messages().send(player, "commands.gamemode.self", Placeholder.unparsed("mode", modeName));
                return;
            }
            if (!require(sender, GAMEMODE_OTHERS)) {
                return;
            }
            Player target = plugin.findVisiblePlayer(sender, args[0]);
            if (target == null) {
                messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[0]));
                return;
            }
            target.setGameMode(mode);
            messages().send(sender, "commands.gamemode.other", Placeholder.unparsed("mode", modeName),
                    Placeholder.unparsed("player", target.getName()));
            if (target != sender) {
                messages().send(target, "commands.gamemode.by", Placeholder.unparsed("mode", modeName),
                        Placeholder.unparsed("player", sender.getName()));
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 && sender.hasPermission(GAMEMODE_OTHERS) ? visiblePlayers(sender) : List.of();
        }
    }

    static final class FlyCommand extends CoreCommand {
        private final UtilityModule module;

        FlyCommand(PHUWMCCore plugin, UtilityModule module) {
            super(plugin, "fly", "Toggle flight", List.of(), "commands", FLY);
            this.module = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (!module.settings().flyEnabled()) {
                messages().send(sender, "commands.disabled");
                return;
            }
            Player target;
            if (args.length == 0) {
                target = requirePlayer(sender);
                if (target == null) {
                    return;
                }
            } else {
                if (!require(sender, FLY_OTHERS)) {
                    return;
                }
                target = plugin.findVisiblePlayer(sender, args[0]);
                if (target == null) {
                    messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[0]));
                    return;
                }
            }
            if (!isSurvivalLike(target)) {
                messages().send(sender, "commands.fly.not-needed",
                        Placeholder.unparsed("mode", target.getGameMode().name().toLowerCase(Locale.ROOT)));
                return;
            }
            boolean on = !module.hasFly(target);
            if (on && !module.worldAllows(target)) {
                messages().send(sender, "commands.fly.world-disabled", Placeholder.unparsed("world", target.getWorld().getName()));
                return;
            }
            module.setFly(target, on);
            messages().send(target, on ? "commands.fly.enabled" : "commands.fly.disabled");
            if (target != sender) {
                messages().send(sender, on ? "commands.fly.on-other" : "commands.fly.off-other",
                        Placeholder.unparsed("player", target.getName()));
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 && sender.hasPermission(FLY_OTHERS) ? visiblePlayers(sender) : List.of();
        }
    }

    /** Players who currently have /fly flight (for tests and other modules). */
    public List<String> flyingNames() {
        List<String> names = new ArrayList<>();
        flying.forEach(id -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) {
                names.add(p.getName());
            }
        });
        return names;
    }
}
