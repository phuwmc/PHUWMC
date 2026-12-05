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
                           int updateIntervalTicks, int smoothingTicks, boolean ride) {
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
                    cfg.choice("mode", "ride", "follow").equals("ride"));
        }
    }

    /** One player's tag. */
    private static final class Tag {
        TextDisplay display;
        Component text = Component.empty();
        final Set<UUID> hiddenFrom = new HashSet<>();
    }

    public static final String SELF = "phuwmc.nametag.self";

    private final ConfigFile file;
    private final NamespacedKey key;
    /** Each player's own choice (/nametag on|off), saved with their player data. */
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
        removeAll();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        removeAll();
    }

    // ---- Main loop --------------------------------------------------------------------

    private void tick() {
        ticks++;
        boolean refreshText = settings.updateIntervalTicks() > 0 && ticks % settings.updateIntervalTicks() == 0;
        boolean refreshVisibility = ticks % 20 == 0;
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
            } else if (settings.ride()) {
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
                && !player.hasPotionEffect(PotionEffectType.INVISIBILITY);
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
        Component text = Text.parse(plugin.placeholders().apply(String.join("\n", lines), player));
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
        if (s.ride()) {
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

    /** Whether a player sees their own tag (in third person): their choice, else hide-own-tag. */
    public boolean seesOwnTag(Player p) {
        Byte choice = p.getPersistentDataContainer().get(ownKey, PersistentDataType.BYTE);
        return choice != null ? choice == 1 : !settings.hideOwn();
    }

    /** Saves a player's choice and applies it at once. */
    public void setSeesOwnTag(Player p, boolean see) {
        p.getPersistentDataContainer().set(ownKey, PersistentDataType.BYTE, (byte) (see ? 1 : 0));
        Tag tag = tags.get(p.getUniqueId());
        if (tag != null) {
            syncVisibility(p, tag);
        }
    }

    // ---- /nametag ---------------------------------------------------------------------

    public static java.util.List<com.phuwmc.core.core.CoreCommand> commands(PHUWMCCore plugin, NametagModule module) {
        return java.util.List.of(new NametagCommand(plugin, module));
    }

    /** /nametag [on|off] (also /nametag self [on|off]): see your own rank tag in third person, or not. */
    static final class NametagCommand extends com.phuwmc.core.core.CoreCommand {
        private final NametagModule module;

        NametagCommand(PHUWMCCore plugin, NametagModule module) {
            super(plugin, "nametag", "Show or hide your own rank tag (third-person view)", java.util.List.of(),
                    "nametags", SELF);
            this.module = module;
        }

        @Override
        protected void run(org.bukkit.command.CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            String arg = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
            if (args.length > 0 && arg.equals("self")) {
                arg = "";
            }
            boolean see;
            switch (arg) {
                case "" -> see = !module.seesOwnTag(p);
                case "on", "show" -> see = true;
                case "off", "hide" -> see = false;
                default -> {
                    messages().send(p, "usage", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed(
                            "usage", "/nametag [on|off]"));
                    return;
                }
            }
            module.setSeesOwnTag(p, see);
            messages().send(p, see ? "nametags.self-shown" : "nametags.self-hidden");
        }

        @Override
        protected java.util.List<String> complete(org.bukkit.command.CommandSender sender, String[] args) {
            return args.length == 1 ? java.util.List.of("on", "off", "self") : args.length == 2 && args[0].equalsIgnoreCase("self")
                    ? java.util.List.of("on", "off") : java.util.List.of();
        }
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
