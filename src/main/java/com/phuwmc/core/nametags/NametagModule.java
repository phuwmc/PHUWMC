package com.phuwmc.core.nametags;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.afk.PlayerAfkChangeEvent;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.ranks.PlayerRankChangeEvent;
import com.phuwmc.core.ranks.Rank;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Rank lines shown above each player's name.
 *
 * Each tag is a text display that RIDES its player (mode: ride, the default): every
 * game client attaches it to the player itself, so it never lags behind, not even for
 * the player watching themselves in third person. Since Paper 1.21.10 a teleport simply
 * drops passengers instead of failing, so /spawn, /tp, portals and other plugins keep
 * working; the tag is put back on the next tick (or recreated in the new world).
 *
 * mode: follow is the older way: the tag is moved to the player every tick with the
 * client's movement smoothing. It trails slightly behind by the player's ping.
 *
 * Tags are never saved with the world, are hidden from their own player (optional),
 * from players who cannot see the owner (vanish plugins), and while the owner is
 * invisible, in spectator mode or dead.
 */
public final class NametagModule extends Module implements Listener {

    public record Settings(List<String> lines, double height, double scale, String background, boolean shadow,
                           boolean seeThrough, double viewRange, boolean hideOwn, int sneakOpacity,
                           int updateIntervalTicks, int smoothingTicks, boolean ride, boolean hideVanillaName) {
        static Settings from(Cfg cfg) {
            return new Settings(
                    cfg.lines("lines"),
                    cfg.decimal("height", -2.0, 5.0),
                    cfg.decimal("scale", 0.1, 5.0),
                    cfg.string("background"),
                    cfg.bool("shadow"),
                    cfg.bool("see-through-walls"),
                    cfg.decimal("view-range", 0.1, 10.0),
                    cfg.bool("hide-own-tag"),
                    cfg.integer("sneak-opacity-percent", 0, 100),
                    cfg.integer("update-interval-ticks", 0, 72000),
                    cfg.integer("smoothing-ticks", 0, 10),
                    cfg.choice("mode", "ride", "follow").equals("ride"),
                    cfg.bool("hide-vanilla-name"));
        }
    }

    /** One player's tag. */
    private static final class Tag {
        TextDisplay display;
        Component text = Component.empty();
        final Set<UUID> hiddenFrom = new HashSet<>();
    }

    /** The scoreboard team that hides Minecraft's own name above players (PHUWMC's tag shows it instead). */
    public static final String TEAM = "phuwmc_names";

    private final ConfigFile file;
    private final NamespacedKey key;
    /** The old per-player choice from the removed /nametag command; cleared when seen. */
    private final NamespacedKey ownKey;
    private Settings settings;
    private final Map<UUID, Tag> tags = new HashMap<>();
    private long ticks;

    public NametagModule(PHUWMCCore plugin) {
        super(plugin, "nametags");
        this.file = new ConfigFile(plugin, "nametags.yml");
        this.key = new NamespacedKey(plugin, "nametag");
        this.ownKey = new NamespacedKey(plugin, "own_nametag");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        loadLetGo();
        listen(this);
        repeat(this::tick, 1, 1);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        loadLetGo();
        removeAll();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        removeAll();
        removeTeams();
    }

    // ---- Hiding Minecraft's own name ----------------------------------------------------

    /**
     * Minecraft draws each player's name above their head by itself. PHUWMC's tag has the name in
     * it (under the rank tags, centred with them), so the vanilla name is hidden with a scoreboard
     * team whose name tags are "never" shown, on every scoreboard players are looking at (the
     * server's, and the HUD's own sidebar boards). Players already in another plugin's team on a
     * board are left in it.
     */
    private void syncTeams() {
        boolean hide = settings.hideVanillaName();
        Set<org.bukkit.scoreboard.Scoreboard> boards = new HashSet<>();
        boards.add(plugin.getServer().getScoreboardManager().getMainScoreboard());
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            boards.add(p.getScoreboard());
        }
        for (org.bukkit.scoreboard.Scoreboard board : boards) {
            org.bukkit.scoreboard.Team team = board.getTeam(TEAM);
            if (!hide) {
                if (team != null) {
                    team.unregister();
                }
                continue;
            }
            if (team == null) {
                team = board.registerNewTeam(TEAM);
                team.setOption(org.bukkit.scoreboard.Team.Option.NAME_TAG_VISIBILITY, org.bukkit.scoreboard.Team.OptionStatus.NEVER);
                team.setCanSeeFriendlyInvisibles(false);
                team.setAllowFriendlyFire(true);
            }
            for (Player p : plugin.getServer().getOnlinePlayers()) {
                String name = p.getName();
                org.bukkit.scoreboard.Team current = board.getEntryTeam(name);
                if (current == null) {
                    team.addEntry(name);
                } else if (!current.equals(team) && !current.getName().startsWith("phuwmc_") && warnedTeam.add(name + "@" + current.getName())) {
                    plugin.getLogger().info("[Nametags] " + name + " is in the scoreboard team '" + current.getName()
                            + "' (another plugin's), so their vanilla name isn't hidden; they may show two names.");
                }
            }
            for (String entry : new HashSet<>(team.getEntries())) {
                if (plugin.getServer().getPlayerExact(entry) == null) {
                    team.removeEntry(entry);
                }
            }
        }
    }

    private final Set<String> warnedTeam = new HashSet<>();

    private void removeTeams() {
        Set<org.bukkit.scoreboard.Scoreboard> boards = new HashSet<>();
        boards.add(plugin.getServer().getScoreboardManager().getMainScoreboard());
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            boards.add(p.getScoreboard());
        }
        for (org.bukkit.scoreboard.Scoreboard board : boards) {
            org.bukkit.scoreboard.Team team = board.getTeam(TEAM);
            if (team != null) {
                team.unregister();
            }
        }
    }

    // ---- Main loop --------------------------------------------------------------------

    private void tick() {
        ticks++;
        boolean refreshText = settings.updateIntervalTicks() > 0 && ticks % settings.updateIntervalTicks() == 0;
        boolean refreshVisibility = ticks % 20 == 0;
        if (refreshVisibility) {
            syncTeams();
        }
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            Tag tag = tags.get(player.getUniqueId());
            if (tag == null || refreshText) {
                tag = updateText(player, tag);
            }
            if (tag == null || tag.text == null) {
                continue; // nothing to show for this player (e.g. a Guest with no tag)
            }
            if (!shouldShow(player)) {
                removeDisplay(tag);
                continue;
            }
            Location target = targetFor(player);
            if (tag.display == null || !tag.display.isValid() || tag.display.getWorld() != target.getWorld()) {
                spawn(player, tag, target);
            } else if (settings.ride() && !released(player)) {
                // A teleport drops passengers: put the tag back on (or recreate it if it was left far away).
                if (tag.display.getVehicle() != player) {
                    if (tag.display.getLocation().distanceSquared(player.getLocation()) > 256) {
                        spawn(player, tag, target);
                    } else {
                        tag.display.teleport(player.getLocation());
                        player.addPassenger(tag.display);
                    }
                }
            } else {
                if (settings.ride()) {
                    // Let go for a moment (see release): the tag follows from where riding would hold it.
                    target = player.getLocation().add(0, player.getHeight(), 0);
                    target.setYaw(0);
                    target.setPitch(0);
                }
                Location current = tag.display.getLocation();
                double distance = current.distanceSquared(target);
                if (distance > 256) {
                    // Big jump (teleport): recreate instead of sliding across the world.
                    spawn(player, tag, target);
                } else if (distance > 0.0001) {
                    tag.display.teleport(target);
                }
            }
            if (refreshVisibility) {
                syncVisibility(player, tag);
            }
        }
    }

    private boolean shouldShow(Player player) {
        return !player.isDead()
                && player.getGameMode() != GameMode.SPECTATOR
                && !player.hasPotionEffect(PotionEffectType.INVISIBILITY)
                && (plugin.minigames() == null || !plugin.minigames().hidesNames(player.getUniqueId()));
    }

    private Location targetFor(Player player) {
        Location location = player.getLocation();
        if (!settings.ride()) {
            location.add(0, player.getHeight() + settings.height(), 0);
        }
        location.setYaw(0);
        location.setPitch(0);
        return location;
    }

    /** Re-renders the lines. Returns null (and removes the tag) when there is nothing to show. */
    private Tag updateText(Player player, Tag tag) {
        Rank rank = plugin.rankOf(player.getUniqueId());
        List<String> lines = rank != null && !rank.nametagLines().isEmpty() ? rank.nametagLines() : settings.lines();
        Component text = render(lines, player);
        if (PlainTextComponentSerializer.plainText().serialize(text).isBlank()) {
            if (tag != null) {
                removeDisplay(tag);
                tags.remove(player.getUniqueId());
            }
            // Remember "nothing to show" so it is not re-rendered every tick.
            Tag empty = new Tag();
            empty.text = null;
            tags.put(player.getUniqueId(), empty);
            return null;
        }
        if (tag == null || tag.text == null) {
            if (tag != null) {
                removeDisplay(tag);
            }
            tag = new Tag();
            tags.put(player.getUniqueId(), tag);
        }
        if (!text.equals(tag.text)) {
            tag.text = text;
            if (tag.display != null && tag.display.isValid()) {
                tag.display.text(text);
            }
        }
        return tag;
    }

    /**
     * The tag's text: each line on its own, without lines that come out empty (a Guest has no rank
     * tag, so only their name shows) and without spaces at either end of a line, so every line is
     * centred on what is really drawn: rank and extra tags as one group, the name under them.
     */
    Component render(List<String> lines, Player player) {
        List<Component> out = new java.util.ArrayList<>();
        for (String line : lines) {
            String filled = plugin.placeholders().apply(line, player).strip();
            Component c = Text.parse(filled);
            if (!PlainTextComponentSerializer.plainText().serialize(c).isBlank()) {
                out.add(c);
            }
        }
        // A tag from /cosmetics goes on top, but never on a player who shows nothing or is in a game.
        var cosmetics = plugin.cosmetics();
        Component worn = out.isEmpty() || cosmetics == null || plugin.minigames() != null && plugin.minigames().gameOf(player.getUniqueId()) != null
                ? null : cosmetics.tag(player.getUniqueId(), false);
        if (worn != null) {
            out.addFirst(worn);
        }
        return Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), out);
    }

    /** Forces a re-render now (rank change, AFK change, join). */
    public void refresh(Player player) {
        Tag tag = tags.remove(player.getUniqueId());
        if (tag != null) {
            removeDisplay(tag);
        }
        updateText(player, null);
    }

    private void spawn(Player owner, Tag tag, Location at) {
        removeDisplay(tag);
        Settings s = settings;
        tag.display = at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.getPersistentDataContainer().set(key, PersistentDataType.STRING, owner.getUniqueId().toString());
            d.text(tag.text);
            // Riding: turn to face the viewer only left/right, so the height offset stays straight up
            // from every angle (a fully facing tag would tilt the offset towards the camera).
            d.setBillboard(s.ride() ? Display.Billboard.VERTICAL : Display.Billboard.CENTER);
            d.setAlignment(TextDisplay.TextAlignment.CENTER);
            d.setLineWidth(1000);
            d.setShadowed(s.shadow());
            d.setSeeThrough(s.seeThrough() && !owner.isSneaking());
            d.setViewRange((float) s.viewRange());
            d.setTeleportDuration(s.smoothingTicks());
            if (owner.isSneaking()) {
                d.setTextOpacity(opacity(s.sneakOpacity()));
            }
            applyBackground(d, s.background());
            float scale = (float) s.scale();
            // Riding sits the tag on top of the player's head; height lifts it from there.
            Vector3f offset = s.ride() ? new Vector3f(0, (float) s.height(), 0) : new Vector3f();
            if (scale != 1.0f || s.ride()) {
                d.setTransformation(new Transformation(offset, new AxisAngle4f(),
                        new Vector3f(scale, scale, scale), new AxisAngle4f()));
            }
        });
        if (s.ride() && !released(owner)) {
            owner.addPassenger(tag.display);
        }
        tag.hiddenFrom.clear();
        syncVisibility(owner, tag);
    }

    private static byte opacity(int percent) {
        return (byte) Math.round(percent / 100.0 * 255);
    }

    private void applyBackground(TextDisplay d, String value) {
        String v = value == null ? "default" : value.trim().toLowerCase(Locale.ROOT);
        if (v.equals("default") || v.isEmpty()) {
            d.setDefaultBackground(true);
            return;
        }
        d.setDefaultBackground(false);
        if (v.equals("none") || v.equals("transparent")) {
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            return;
        }
        try {
            String hex = v.startsWith("#") ? v.substring(1) : v;
            long argb = Long.parseLong(hex, 16);
            d.setBackgroundColor(Color.fromARGB((int) (hex.length() == 6 ? 0x40000000L | argb : argb)));
        } catch (NumberFormatException e) {
            d.setDefaultBackground(true);
        }
    }

    /** Hides the tag from its owner (optional) and from anyone who cannot see the owner. */
    private void syncVisibility(Player owner, Tag tag) {
        if (tag.display == null) {
            return;
        }
        for (Player viewer : plugin.getServer().getOnlinePlayers()) {
            boolean hide = viewer.equals(owner) ? !seesOwnTag(owner) : !viewer.canSee(owner);
            boolean hidden = tag.hiddenFrom.contains(viewer.getUniqueId());
            if (hide && !hidden) {
                viewer.hideEntity(plugin, tag.display);
                tag.hiddenFrom.add(viewer.getUniqueId());
            } else if (!hide && hidden) {
                viewer.showEntity(plugin, tag.display);
                tag.hiddenFrom.remove(viewer.getUniqueId());
            }
        }
    }

    /** Whether a player sees their own tag (in third person): hide-own-tag in nametags.yml. */
    public boolean seesOwnTag(Player p) {
        return !settings.hideOwn();
    }

    private void removeDisplay(Tag tag) {
        if (tag.display != null) {
            if (tag.display.isValid()) {
                tag.display.remove();
            }
            tag.display = null;
        }
    }

    private void removeAll() {
        tags.values().forEach(this::removeDisplay);
        tags.clear();
    }

    // ---- Events -----------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        // The removed /nametag command saved a choice on the player; it no longer applies.
        event.getPlayer().getPersistentDataContainer().remove(ownKey);
        refresh(event.getPlayer());
        // The new player must not see tags of players hidden from them.
        for (Map.Entry<UUID, Tag> entry : tags.entrySet()) {
            Player owner = plugin.getServer().getPlayer(entry.getKey());
            if (owner != null) {
                syncVisibility(owner, entry.getValue());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Tag tag = tags.remove(id);
        if (tag != null) {
            removeDisplay(tag);
        }
        tags.values().forEach(t -> t.hiddenFrom.remove(id));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Tag tag = tags.get(event.getPlayer().getUniqueId());
        if (tag != null) {
            removeDisplay(tag);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Tag tag = tags.get(event.getPlayer().getUniqueId());
        if (tag != null) {
            removeDisplay(tag);
        }
    }

    // ---- Letting go for other plugins' teleports ---------------------------------------------

    /** Players whose tag isn't riding them for a moment, and until which tick. */
    private final Map<UUID, Long> released = new HashMap<>();
    private void loadLetGo() {
        ConfigFile.Loaded<Integer> ticksLoaded = file.load(c -> c.integer("let-go-ticks", 0, 600));
        releaseTicks = ticksLoaded.value() == null ? 60 : ticksLoaded.value();
        released.clear();
    }

    /** nametags.yml let-go-ticks: how long the tag stops riding after a command or a menu click (0 = it never lets go). */
    private volatile int releaseTicks = 60;

    private boolean released(Player player) {
        Long until = released.get(player.getUniqueId());
        if (until == null) {
            return false;
        }
        if (ticks >= until) {
            released.remove(player.getUniqueId());
            return false;
        }
        return true;
    }

    /**
     * Minecraft refuses to teleport a player to another world while something rides them, and the tag
     * does (mode: ride). PHUWMC's own teleports take it off first; another plugin's (/mv tp, a plot
     * plugin's /plot home, a menu button) would just fail. So the tag lets go for three seconds when a
     * player runs a command or clicks in a menu, following them like mode: follow, and rides again after.
     */
    public void release(Player player) {
        if (!settings.ride() || releaseTicks <= 0) {
            return;
        }
        released.put(player.getUniqueId(), ticks + releaseTicks);
        Tag tag = tags.get(player.getUniqueId());
        if (tag != null && tag.display != null && tag.display.isValid() && tag.display.getVehicle() == player) {
            player.removePassenger(tag.display);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(org.bukkit.event.player.PlayerCommandPreprocessEvent event) {
        release(event.getPlayer());
        releaseNamed(event.getMessage());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onConsoleCommand(org.bukkit.event.server.ServerCommandEvent event) {
        releaseNamed(event.getCommand());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onRconCommand(org.bukkit.event.server.RemoteServerCommandEvent event) {
        releaseNamed(event.getCommand());
    }

    /** Players a command names (/mv tp Steve world, from anyone) are let go of too. */
    private void releaseNamed(String command) {
        if (!settings.ride() || command == null) {
            return;
        }
        String[] words = command.trim().split("\\s+");
        for (int i = 1; i < words.length && i < 8; i++) {
            Player named = plugin.getServer().getPlayerExact(words[i]);
            if (named != null) {
                release(named);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMenuClick(org.bukkit.event.inventory.InventoryClickEvent event) {
        // A click in a menu (not the player's own inventory) may be a button that teleports.
        if (event.getWhoClicked() instanceof Player player
                && event.getView().getTopInventory().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING) {
            release(player);
        }
    }

    /** Sneaking dims the tag and stops it showing through walls, like the vanilla name. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent event) {
        Tag tag = tags.get(event.getPlayer().getUniqueId());
        if (tag == null || tag.display == null || !tag.display.isValid()) {
            return;
        }
        tag.display.setTextOpacity(event.isSneaking() ? opacity(settings.sneakOpacity()) : (byte) -1);
        tag.display.setSeeThrough(settings.seeThrough() && !event.isSneaking());
    }

    @EventHandler
    public void onRankChange(PlayerRankChangeEvent event) {
        Player player = plugin.getServer().getPlayer(event.getPlayerId());
        if (player != null) {
            refresh(player);
        }
    }

    @EventHandler
    public void onAfkChange(PlayerAfkChangeEvent event) {
        refresh(event.getPlayer());
    }

    /** Removes tags left over from a crash. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (entity instanceof TextDisplay && entity.getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
                boolean tracked = tags.values().stream().anyMatch(t -> t.display != null && t.display.equals(entity));
                if (!tracked) {
                    entity.remove();
                }
            }
        }
    }
}
