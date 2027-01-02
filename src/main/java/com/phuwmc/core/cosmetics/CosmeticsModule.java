package com.phuwmc.core.cosmetics;

import com.phuwmc.core.core.Moments;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Currency;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.cosmetics.CosmeticsSettings.Cosmetic;
import com.phuwmc.core.cosmetics.CosmeticsSettings.Kind;
import com.phuwmc.core.economy.CoinLedger;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cosmetics (cosmetics.yml, /cosmetics): win effects and Pillars of Fortune cages, bought once
 * with coins (a reward_flags row each, like Turf Wars kits) and picked in a menu; the pick is saved.
 */
public final class CosmeticsModule extends Module implements Listener {

    /** reward_flags rows: "cosmetic:win:lightning" (bought), "cosmetic-chosen:win:lightning" (picked). */
    static String owned(Kind kind, String key) {
        return "cosmetic:" + kind.id + ":" + key;
    }

    static String chosenPrefix(Kind kind) {
        return "cosmetic-chosen:" + kind.id + ":";
    }

    public enum Bought { BOUGHT, ALREADY, NOT_ENOUGH, NO_COINS, FAILED }

    private final ConfigFile file;
    private CosmeticsSettings settings;
    private WinEffects effects;
    private final Map<UUID, Set<String>> owned = new ConcurrentHashMap<>();
    private final Map<UUID, Map<Kind, String>> chosen = new ConcurrentHashMap<>();
    /** reward_flags row of a player who hides everyone else's trails. */
    static final String HIDE_TRAILS = "cosmetic-option:hide-trails";
    /** Where each player was at the last trail draw, the distance walked since the last footprint, and trail previews (key, until). */
    private final Map<UUID, Location> lastAt = new java.util.HashMap<>();
    private final Map<UUID, double[]> stepped = new java.util.HashMap<>();
    private final Map<UUID, Object[]> previews = new java.util.HashMap<>();
    private org.bukkit.scheduler.BukkitTask trailTask;
    private long trailTick;
    /** Hats and pets on players, the wardrobe, the tick that moves them, and hats and pets being tried on (kind -> key, until). */
    private Hats hats;
    private ModelHats modelHats;
    private Pets pets;
    private Wardrobe wardrobe;
    private Wardrobe.Options wardrobeOptions;
    private org.bukkit.scheduler.BukkitTask wearTask;
    private long wearTick;
    private final Map<UUID, Map<Kind, Object[]>> tries = new java.util.HashMap<>();

    public CosmeticsModule(PHUWMCCore plugin) {
        super(plugin, "cosmetics");
        this.file = new ConfigFile(plugin, "cosmetics.yml");
        this.tags = new Tags(plugin, this);
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult result = load();
        if (result == ReloadResult.FAILED) {
            return result;
        }
        effects = new WinEffects(plugin);
        Pets.removeLeftovers(plugin);
        hats = new Hats(plugin);
        pets = new Pets(plugin);
        modelHats = new ModelHats(plugin, this::seesModels);
        listen(modelHats);
        wardrobe = new Wardrobe(plugin, this, hats, pets);
        wardrobe.options(wardrobeOptions);
        listen(this);
        listen(wardrobe);
        startTrails();
        // Tags for having been there: every ten minutes, also for who is not online.
        repeat(tags::giveNow, 200, 12_000);
        repeat(tags::watchChampion, 1_200, 1_200);
        wearTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::wear, 1L, 1L);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            loadPlayer(p.getUniqueId());
        }
        return result;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult r = load();
        startTrails();
        if (wardrobe != null) {
            wardrobe.options(wardrobeOptions);
        }
        if (hats != null) {
            modelHats.clear();
            hats.clear(); // rebuilt with the new shapes on the next tick
        }
        return r;
    }

    @Override
    protected void onDisable() {
        if (wardrobe != null) {
            wardrobe.leaveAll();
        }
        if (wearTask != null) {
            wearTask.cancel();
            wearTask = null;
        }
        if (hats != null) {
            hats.clear();
            modelHats.clear();
        }
        if (pets != null) {
            pets.clear();
        }
        tries.clear();
        if (trailTask != null) {
            trailTask.cancel();
            trailTask = null;
        }
        if (arrowTask != null) {
            arrowTask.cancel();
            arrowTask = null;
        }
        arrows.clear();
        owned.clear();
        chosen.clear();
        lastAt.clear();
        stepped.clear();
        previews.clear();
    }

    // ---- Trails -----------------------------------------------------------------------------

    private void startTrails() {
        if (trailTask != null) {
            trailTask.cancel();
        }
        int every = settings == null ? 2 : settings.trailOptions().everyTicks();
        trailTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::drawTrails, every, every);
    }

    /** Whether this player hides everyone else's trails. */
    public boolean hidesTrails(UUID id) {
        return owned.getOrDefault(id, Set.of()).contains(HIDE_TRAILS);
    }

    /** The trail a player shows now: a preview they asked for, else their own (null or "none" = no trail). */
    String trailOf(UUID id) {
        if (settings == null || settings.soon(Kind.TRAIL)) {
            return null;
        }
        Object[] pv = previews.get(id);
        if (pv != null) {
            if (System.currentTimeMillis() < (long) pv[1]) {
                return (String) pv[0];
            }
            previews.remove(id);
        }
        Cosmetic c = current(id, Kind.TRAIL);
        return c == null ? null : c.key();
    }

    /** Whether a trail can be drawn for this player now: moving, seen, not AFK, not watching, not in a game (unless allowed). */
    private boolean showsTrail(Player p) {
        if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR || com.phuwmc.core.minigames.framework.Ghosts.is(p) || plugin.isVanished(p) || plugin.isAfk(p.getUniqueId()) || p.isDead()) {
            return false;
        }
        var minigames = plugin.minigames();
        return settings.trailOptions().inGames() || minigames == null || minigames.gameOf(p.getUniqueId()) == null;
    }

    private void drawTrails() {
        if (settings == null) {
            return;
        }
        trailTick++;
        double range = settings.trailOptions().range();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            Location now = p.getLocation();
            Location before = lastAt.put(id, now);
            String key = trailOf(id);
            if (key == null || key.equals("none") || before == null || before.getWorld() != now.getWorld()) {
                continue;
            }
            double moved = before.distance(now);
            if (moved < 0.03 || moved > 8 || !showsTrail(p)) {
                continue; // standing still, or a teleport
            }
            List<Player> viewers = new ArrayList<>();
            for (Player v : now.getWorld().getPlayers()) {
                if ((v == p || !hidesTrails(v.getUniqueId()) && v.canSee(p)) && v.getLocation().distanceSquared(now) <= range * range) {
                    viewers.add(v);
                }
            }
            try {
                Made made = settings.made().get("trail:" + key);
                double[] steps = stepped.computeIfAbsent(id, x -> new double[1]);
                if (made != null) {
                    MadeCosmetics.trail(made, p, viewers, trailTick, steps, moved);
                } else {
                    Trails.draw(key, p, viewers, trailTick, steps, moved);
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[Cosmetics] The trail " + key + " could not be drawn: " + e);
                previews.remove(id);
            }
        }
    }

    // ---- Arrow trails ---------------------------------------------------------------------

    /** Arrows in flight with a trail: the arrow, its trail, and the tick it was shot. */
    private final Map<org.bukkit.entity.AbstractArrow, Object[]> arrows = new java.util.HashMap<>();
    private org.bukkit.scheduler.BukkitTask arrowTask;

    /** A player with an arrow trail shoots: their arrow is followed until it lands. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(org.bukkit.event.entity.ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.AbstractArrow arrow) || !(arrow.getShooter() instanceof Player p) || settings == null) {
            return;
        }
        Cosmetic c = current(p.getUniqueId(), Kind.ARROW);
        if (c == null || c.key().equals("none") || !showsTrail(p)) {
            return;
        }
        follow(arrow, c.key(), p);
    }

    private void follow(org.bukkit.entity.AbstractArrow arrow, String key, Player shooter) {
        arrows.put(arrow, new Object[]{key, shooter.getUniqueId(), trailTick});
        if (arrowTask == null) {
            arrowTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::drawArrows, 1L, 1L);
        }
    }

    private void drawArrows() {
        double range = settings == null ? 32 : settings.trailOptions().range() * 2;
        var it = arrows.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            org.bukkit.entity.AbstractArrow a = e.getKey();
            String key = (String) e.getValue()[0];
            UUID shooter = (UUID) e.getValue()[1];
            if (!a.isValid() || a.isInBlock() || a.isOnGround() || a.getTicksLived() > 200) {
                it.remove();
                continue;
            }
            Location at = a.getLocation();
            List<Player> viewers = new ArrayList<>();
            for (Player v : at.getWorld().getPlayers()) {
                if ((v.getUniqueId().equals(shooter) || !hidesTrails(v.getUniqueId())) && v.getLocation().distanceSquared(at) <= range * range) {
                    viewers.add(v);
                }
            }
            try {
                Made made = settings == null ? null : settings.made().get("arrow:" + key);
                if (made != null) {
                    MadeCosmetics.arrow(made, at, a.getVelocity(), viewers, a.getTicksLived());
                } else {
                    ArrowTrails.draw(key, at, viewers, a.getTicksLived());
                }
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("[Cosmetics] The arrow trail " + key + " could not be drawn: " + ex);
                it.remove();
            }
        }
        if (arrows.isEmpty() && arrowTask != null) {
            arrowTask.cancel();
            arrowTask = null;
        }
    }

    /** Tries an arrow trail: a harmless arrow flies from the player's eyes with it (nobody can pick it up). */
    void previewArrow(Player p, Cosmetic c) {
        org.bukkit.entity.Arrow arrow = p.launchProjectile(org.bukkit.entity.Arrow.class, p.getEyeLocation().getDirection().multiply(2.2));
        arrow.setPickupStatus(org.bukkit.entity.AbstractArrow.PickupStatus.DISALLOWED);
        arrow.setDamage(0);
        arrow.setPersistent(false);
        arrow.addScoreboardTag("phuwmc-preview");
        arrows.remove(arrow);
        follow(arrow, c.key(), p);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (arrow.isValid()) {
                arrow.remove();
            }
        }, 100L);
    }

    /** Shows a trail on a player for a few seconds, even one they don't own (from the Trails page). */
    void preview(Player p, Cosmetic c, int seconds) {
        previews.put(p.getUniqueId(), new Object[]{c.key(), System.currentTimeMillis() + seconds * 1000L});
    }

    /** Turns hiding other players' trails on or off for this player, and saves it. */
    void toggleHideTrails(UUID id) {
        Set<String> have = owned.computeIfAbsent(id, x -> ConcurrentHashMap.newKeySet());
        boolean hide = !have.contains(HIDE_TRAILS);
        if (hide) {
            have.add(HIDE_TRAILS);
        } else {
            have.remove(HIDE_TRAILS);
        }
        if (plugin.database() == null) {
            return;
        }
        plugin.database().transaction(conn -> {
            if (hide) {
                return RewardFlags.claim(conn, id, HIDE_TRAILS);
            }
            try (PreparedStatement st = conn.prepareStatement("DELETE FROM reward_flags WHERE uuid = ? AND reward = ?")) {
                st.setString(1, id.toString());
                st.setString(2, HIDE_TRAILS);
                st.executeUpdate();
            }
            return true;
        }).exceptionally(e -> {
            plugin.getLogger().warning("[Cosmetics] Could not save the trail setting of " + id + ": " + e);
            return false;
        });
    }

    private ReloadResult load() {
        YamlConfiguration user;
        try {
            user = file.loadUser();
        } catch (InvalidConfigurationException e) {
            plugin.getLogger().severe("cosmetics.yml has a YAML error, so it was not loaded: " + e.getMessage());
            return settings == null ? ReloadResult.FAILED : ReloadResult.WARNINGS;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not read cosmetics.yml: " + e.getMessage());
            return settings == null ? ReloadResult.FAILED : ReloadResult.WARNINGS;
        }
        boolean[] warned = {false};
        Cfg cfg = new Cfg("cosmetics.yml", user, file.bundled(), message -> {
            warned[0] = true;
            plugin.getLogger().warning("cosmetics.yml: " + message);
        });
        fromFile = CosmeticsSettings.from(cfg);
        tags.read(cfg);
        settings = fromFile.withMade(plugin.madeCosmetics().list(), Material::isItem);
        openSound = com.phuwmc.core.core.Sounds.parse(cfg, "open-sound");
        Map<String, Material> icons = new HashMap<>();
        for (String key : List.of("win-effects", "kill-effects", "cages", "trails", "arrow-trails", "chat-colours", "hats", "pets")) {
            String value = cfg.string("main-menu-icons." + key).trim();
            if (value.isEmpty() || value.equalsIgnoreCase("equipped")) {
                continue;
            }
            Material m = Material.matchMaterial(value);
            if (m == null || !m.isItem() || m.isAir()) {
                warned[0] = true;
                plugin.getLogger().warning("cosmetics.yml: main-menu-icons." + key + " \"" + value + "\" is not an item. Showing the equipped one.");
                continue;
            }
            icons.put(key, m);
        }
        mainIcons = Map.copyOf(icons);
        Set<String> allowed = new HashSet<>();
        for (String command : cfg.lines("wardrobe.allowed-commands")) {
            String c = command.trim().toLowerCase(java.util.Locale.ROOT);
            allowed.add(c.startsWith("/") ? c.substring(1) : c);
        }
        allowed.add("wardrobe");
        wardrobeOptions = new Wardrobe.Options(cfg.bool("wardrobe.enabled"), cfg.decimal("wardrobe.distance", 1.5, 10.0),
                (float) cfg.decimal("wardrobe.spin", 0.0, 30.0), cfg.decimal("wardrobe.pet-side", 0.0, 5.0),
                cfg.string("wardrobe.action-bar"), Set.copyOf(allowed), cfg.decimal("wardrobe.walk-in", 0.0, 6.0), cfg.bool("wardrobe.doll"),
                cfg.string("wardrobe.doll-text"), cfg.bool("wardrobe.bright"));
        plugin.getLogger().info("[Cosmetics] " + settings.winEffects().size() + " win effects, " + settings.killEffects().size() + " kill effects, "
                + settings.cages().size() + " cages, " + Math.max(0, settings.hats().size() - 1) + " hats, " + settings.petSpecs().size() + " pets."
                + (settings.comingSoon().isEmpty() ? "" : " Coming soon (off for now): " + String.join(", ",
                        settings.comingSoon().stream().map(k -> k.section).toList()) + "."));
        return warned[0] ? ReloadResult.WARNINGS : ReloadResult.SUCCESS;
    }

    /** cosmetics.yml alone, without what was made in the Network Studio. */
    private CosmeticsSettings fromFile;

    /** The Network Studio's cosmetics changed: they are added to the file's again. */
    public void addMade() {
        if (fromFile == null || !isEnabled()) {
            return; // load() adds them
        }
        settings = fromFile.withMade(plugin.madeCosmetics().list(), Material::isItem);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            plugin.refreshNametag(p);
        }
    }

    /** The tags of a player, and which of them show. */
    private final Tags tags;

    public Tags tags() {
        return tags;
    }

    /** What a player has is known (it is read when they join). */
    boolean isLoaded(UUID id) {
        return owned.containsKey(id);
    }

    public CosmeticsSettings settings() {
        return settings;
    }

    // ---- What a player has ------------------------------------------------------------------

    /** The cosmetic a player uses of a kind: their pick if they still may use it, else the first in the list. */
    public Cosmetic current(UUID id, Kind kind) {
        if (settings == null || settings.soon(kind)) {
            return null;
        }
        Map<Kind, String> picks = chosen.get(id);
        String key = picks == null ? null : picks.get(kind);
        Cosmetic c = key == null ? null : settings.of(kind).get(key);
        return c != null && owns(id, c) ? c : settings.first(kind);
    }

    /** Every cosmetic that can be won (those with a price: the free ones everyone has). */
    public java.util.List<Cosmetic> prizes() {
        java.util.List<Cosmetic> out = new java.util.ArrayList<>();
        if (settings == null) {
            return out;
        }
        for (Kind k : Kind.values()) {
            if (settings.soon(k)) {
                continue;
            }
            for (Cosmetic c : settings.of(k).values()) {
                if (c.price() > 0 && !settings.giftOnly(c)) {
                    out.add(c);
                }
            }
        }
        return out;
    }

    /** The prizes this player doesn't have yet. */
    public java.util.List<Cosmetic> notOwned(UUID id) {
        java.util.List<Cosmetic> out = new java.util.ArrayList<>();
        for (Cosmetic c : prizes()) {
            if (!owns(id, c)) {
                out.add(c);
            }
        }
        return out;
    }

    /** Whether a player's cosmetics have been read (they are read when the player joins). */
    public boolean loaded(UUID id) {
        return owned.containsKey(id);
    }

    /** The reward_flags row that says a player owns this cosmetic. */
    public static String ownedFlag(Cosmetic c) {
        return owned(c.kind(), c.key());
    }

    /** After the flag was saved elsewhere (/claw): the player owns it now. */
    public void markOwned(UUID id, Cosmetic c) {
        owned.computeIfAbsent(id, x -> ConcurrentHashMap.newKeySet()).add(owned(c.kind(), c.key()));
    }

    /** The flag is gone: the player does not have it any more (their choice to show it is kept for if it comes back). */
    void lost(UUID id, Cosmetic c) {
        Set<String> have = owned.get(id);
        if (have != null) {
            have.remove(owned(c.kind(), c.key()));
        }
    }

    /** "Win effect", "Kill effect" or "Pillars cage". */
    public static String kindName(Kind k) {
        return switch (k) {
            case WIN -> "Win effect";
            case KILL -> "Kill effect";
            case CAGE -> "Pillars cage";
            case TRAIL -> "Trail";
            case ARROW -> "Arrow trail";
            case CHAT -> "Chat colour";
            case HAT -> "Hat";
            case PET -> "Pet";
            case TAG -> "Tag";
        };
    }

    public boolean owns(UUID id, Cosmetic c) {
        return ownsForever(id, c) || rentedUntil(id, c) > System.currentTimeMillis();
    }

    /** Bought for good (or free), not only rented. */
    public boolean ownsForever(UUID id, Cosmetic c) {
        return c.price() <= 0 || owned.getOrDefault(id, Set.of()).contains(owned(c.kind(), c.key()));
    }

    /** The reward_flags rows of a rented cosmetic start with this; the rest is when it runs out (epoch ms). */
    static String rentPrefix(Cosmetic c) {
        return "cosmetic-rent:" + c.kind().id + ":" + c.key() + ":";
    }

    /** When a player's rental of this cosmetic runs out (epoch ms), or 0 when they never rented it. */
    public long rentedUntil(UUID id, Cosmetic c) {
        String prefix = rentPrefix(c);
        long until = 0;
        for (String flag : owned.getOrDefault(id, Set.of())) {
            if (flag.startsWith(prefix)) {
                try {
                    until = Math.max(until, Long.parseLong(flag.substring(prefix.length())));
                } catch (NumberFormatException ignored) {
                    // not a rental row
                }
            }
        }
        return until;
    }

    /** The block a player's Pillars cage is made of, or {@code fallback} (pillars.yml's cage) when cosmetics are off. */
    public Material cage(UUID id, Material fallback) {
        if (!isEnabled()) {
            return fallback;
        }
        Cosmetic c = current(id, Kind.CAGE);
        return c == null || c.block() == null ? fallback : c.block();
    }

    /** Plays the winner's win effect where they stand. */
    public void celebrate(Player p) {
        if (!isEnabled() || effects == null) {
            return;
        }
        Cosmetic c = current(p.getUniqueId(), Kind.WIN);
        Made made = settings.made(c);
        if (made != null) {
            plugin.madeCosmetics().play(made, p.getLocation());
        } else if (c != null) {
            effects.play(p, c.key());
        }
    }

    /** Plays the killer's kill effect where the player they knocked out was. */
    public void killed(Player killer, org.bukkit.Location where) {
        if (!isEnabled() || effects == null || killer == null || where == null || where.getWorld() == null) {
            return;
        }
        Cosmetic c = current(killer.getUniqueId(), Kind.KILL);
        Made made = settings.made(c);
        if (made != null) {
            plugin.madeCosmetics().play(made, where);
        } else if (c != null) {
            effects.kill(where, c.key());
        }
    }

    private void loadPlayer(UUID id) {
        loadPlayer(id, null);
    }

    /** then: on the main thread, for a player who is still online. */
    private void loadPlayer(UUID id, java.util.function.Consumer<Player> then) {
        if (plugin.database() == null) {
            return;
        }
        plugin.database().query(c -> {
            Set<String> have = new HashSet<>();
            Map<Kind, String> picks = new EnumMap<>(Kind.class);
            List<String> worn = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT reward FROM reward_flags WHERE uuid = ? AND reward LIKE 'cosmetic%'")) {
                s.setString(1, id.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        String flag = rs.getString(1);
                        boolean pick = false;
                        for (Kind kind : Kind.values()) {
                            if (flag.startsWith(chosenPrefix(kind))) {
                                if (kind == Kind.TAG) {
                                    worn.add(flag.substring(chosenPrefix(kind).length()));
                                } else {
                                    picks.put(kind, flag.substring(chosenPrefix(kind).length()));
                                }
                                pick = true;
                            }
                        }
                        if (!pick) {
                            have.add(flag);
                        }
                    }
                }
            }
            return new Object[]{have, picks, worn};
        }).whenComplete((r, error) -> {
            if (error != null) {
                plugin.getLogger().warning("[Cosmetics] Could not read the cosmetics of " + id + ": " + error);
                return;
            }
            @SuppressWarnings("unchecked") Set<String> have = (Set<String>) r[0];
            @SuppressWarnings("unchecked") Map<Kind, String> picks = (Map<Kind, String>) r[1];
            owned.put(id, ConcurrentHashMap.newKeySet());
            owned.get(id).addAll(have);
            chosen.put(id, new ConcurrentHashMap<>(picks));
            @SuppressWarnings("unchecked") List<String> worn = (List<String>) r[2];
            tags.loaded(id, worn);
            if (!worn.isEmpty() || then != null) {
                plugin.sync(() -> {
                    Player p = plugin.getServer().getPlayer(id);
                    if (p != null) {
                        plugin.refreshNametag(p);
                        if (then != null) {
                            then.accept(p);
                        }
                    }
                });
            }
        });
    }

    /** Tags were given, taken or put on in the Studio. data: "given:event-og", or nothing to say. */
    public void tagsChanged(UUID id, String data) {
        if (id == null || !isEnabled() || plugin.getServer().getPlayer(id) == null) {
            return;
        }
        loadPlayer(id, p -> {
            String key = data != null && data.startsWith("given:") ? data.substring(6) : "";
            Cosmetic c = settings.of(Kind.TAG).get(key);
            var special = key.startsWith(Tags.SPECIAL) && plugin.ranks() != null ? plugin.ranks().tags().get(key.substring(Tags.SPECIAL.length())) : null;
            String name = c != null ? c.name() : special != null ? special.name() : "";
            if (!name.isEmpty()) {
                plugin.messages().send(p, "tags.given", Placeholder.unparsed("name", Text.plain(Text.parse(name))));
                Moments.play(p, "lobby.tag-given");
            }
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        loadPlayer(event.getPlayer().getUniqueId());
        // After the join messages, and once what they have is known.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (event.getPlayer().isOnline() && isEnabled()) {
                tags.giveNow();
            }
        }, 120L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        owned.remove(event.getPlayer().getUniqueId());
        chosen.remove(event.getPlayer().getUniqueId());
        tags.forget(event.getPlayer().getUniqueId());
        lastAt.remove(event.getPlayer().getUniqueId());
        stepped.remove(event.getPlayer().getUniqueId());
        previews.remove(event.getPlayer().getUniqueId());
        tries.remove(event.getPlayer().getUniqueId());
    }

    /** Win-effect fireworks are only for show. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFireworkDamage(EntityDamageByEntityEvent event) {
        if (effects != null && event.getDamager() instanceof Firework fw
                && fw.getPersistentDataContainer().has(effects.harmless, PersistentDataType.BYTE)) {
            event.setCancelled(true);
        }
    }

    /** Picks a cosmetic the player owns, and saves the pick. */
    void choose(UUID id, Cosmetic c) {
        if (c.kind() == Kind.TAG) {
            tags.bought(id, c.key());
            return;
        }
        chosen.computeIfAbsent(id, x -> new ConcurrentHashMap<>()).put(c.kind(), c.key());
        if (plugin.database() == null) {
            return;
        }
        String prefix = chosenPrefix(c.kind());
        plugin.database().transaction(conn -> {
            try (PreparedStatement s = conn.prepareStatement("DELETE FROM reward_flags WHERE uuid = ? AND reward LIKE ?")) {
                s.setString(1, id.toString());
                s.setString(2, prefix + "%");
                s.executeUpdate();
            }
            return RewardFlags.claim(conn, id, prefix + c.key());
        }).exceptionally(e -> {
            plugin.getLogger().warning("[Cosmetics] Could not save the cosmetic " + id + " picked: " + e);
            return false;
        });
    }

    /** Buys a cosmetic with coins: the coins and the ownership are one transaction. */
    CompletableFuture<Bought> buy(UUID id, Cosmetic c) {
        if (settings.giftOnly(c)) {
            return CompletableFuture.completedFuture(Bought.FAILED); // a menu from before it was taken off sale
        }
        if (plugin.database() == null || plugin.economy() == null || !plugin.economy().isEnabled()) {
            return CompletableFuture.completedFuture(Bought.NO_COINS);
        }
        String flag = owned(c.kind(), c.key());
        return plugin.database().transaction(conn -> {
            if (RewardFlags.has(conn, id, flag)) {
                return -1L;
            }
            long balance = CoinLedger.spend(conn, id, c.price(), "cosmetic", "Cosmetic " + c.kind().id + " " + c.key());
            RewardFlags.claim(conn, id, flag);
            return balance;
        }).handle((balance, error) -> {
            if (error != null) {
                Throwable t = error;
                while (t.getCause() != null && !(t instanceof CoinLedger.CoinException)) {
                    t = t.getCause();
                }
                return t instanceof CoinLedger.CoinException ? Bought.NOT_ENOUGH : Bought.FAILED;
            }
            owned.computeIfAbsent(id, x -> ConcurrentHashMap.newKeySet()).add(flag);
            if (balance >= 0) {
                plugin.economy().cached(id, balance);
                return Bought.BOUGHT;
            }
            return Bought.ALREADY;
        });
    }

    /**
     * Rents a chat colour for cosmetics.yml's chat-color-rental days. Renting again while it still runs
     * adds the days on to the end. The coins and the new end are saved together.
     */
    CompletableFuture<Bought> rent(UUID id, Cosmetic c) {
        CosmeticsSettings.ChatRental r = settings.chatRental();
        if (plugin.database() == null || plugin.economy() == null || !plugin.economy().isEnabled()) {
            return CompletableFuture.completedFuture(Bought.NO_COINS);
        }
        String prefix = rentPrefix(c);
        long until = Math.max(System.currentTimeMillis(), rentedUntil(id, c)) + r.days() * com.phuwmc.core.core.Durations.DAY;
        String flag = prefix + until;
        return plugin.database().transaction(conn -> {
            long balance = CoinLedger.spend(conn, id, r.price(), "cosmetic", "Chat colour " + c.key() + " for " + r.days() + " days");
            try (PreparedStatement st = conn.prepareStatement("DELETE FROM reward_flags WHERE uuid = ? AND reward LIKE ?")) {
                st.setString(1, id.toString());
                st.setString(2, prefix + "%");
                st.executeUpdate();
            }
            RewardFlags.claim(conn, id, flag);
            return balance;
        }).handle((balance, error) -> {
            if (error != null) {
                Throwable t = error;
                while (t.getCause() != null && !(t instanceof CoinLedger.CoinException)) {
                    t = t.getCause();
                }
                return t instanceof CoinLedger.CoinException ? Bought.NOT_ENOUGH : Bought.FAILED;
            }
            Set<String> have = owned.computeIfAbsent(id, x -> ConcurrentHashMap.newKeySet());
            have.removeIf(f -> f.startsWith(prefix));
            have.add(flag);
            plugin.economy().cached(id, balance);
            return Bought.BOUGHT;
        });
    }

    /** A click on a chat colour: left rents it (or wears it if they have it), right buys it for good. */
    /** forever: buy it for good. null: add days to one that is rented already. */
    private void pickChat(Player p, Cosmetic c, Boolean forever) {
        if (!mayColour(p)) { // the rank ran out with the page open
            p.closeInventory();
            plugin.messages().send(p, "cosmetics.chat-colours-patron");
            return;
        }
        UUID id = p.getUniqueId();
        CosmeticsSettings.ChatRental r = settings.chatRental();
        boolean more = forever == null, wantForever = !more && forever || !r.on();
        if (ownsForever(id, c) || (!wantForever && !more && owns(id, c))) {
            choose(id, c);
            plugin.messages().send(p, "cosmetics.picked", Placeholder.unparsed("name", c.name()));
            openChatColors(p);
            return;
        }
        if (wantForever) {
            pick(p, c);
            return;
        }
        p.closeInventory();
        rent(id, c).thenAccept(result -> plugin.sync(() -> {
            switch (result) {
                case BOUGHT, ALREADY -> {
                    choose(id, c);
                    plugin.messages().send(p, "cosmetics.rented", Placeholder.unparsed("name", c.name()),
                            Placeholder.unparsed("days", String.valueOf(r.days())));
                    if (p.isOnline()) {
                        openChatColors(p);
                    }
                }
                case NOT_ENOUGH -> plugin.messages().send(p, "cosmetics.not-enough", Placeholder.unparsed("name", c.name()),
                        Placeholder.unparsed("price", plugin.economy() != null ? plugin.economy().amount(r.price()) : String.valueOf(r.price())));
                case NO_COINS -> plugin.messages().send(p, "cosmetics.no-coins");
                default -> plugin.messages().send(p, "cosmetics.failed");
            }
        }));
    }

    // ---- Menus ------------------------------------------------------------------------------

    /** cosmetics.yml open-sound: played to the player who runs /cosmetics. */
    private volatile List<com.phuwmc.core.core.Sounds.Entry> openSound = List.of();

    /** cosmetics.yml main-menu-icons: a fixed icon per /cosmetics button; missing = the player's equipped one. */
    private volatile Map<String, Material> mainIcons = Map.of();

    private Material mainIcon(String key, Cosmetic equipped, Material fallback) {
        Material fixed = mainIcons.get(key);
        if (fixed != null) {
            return fixed;
        }
        return equipped == null ? fallback : equipped.icon();
    }

    /** /cosmetics: its sound, for that player only. Not played by a Back button. */
    void playOpenSound(Player p) {
        com.phuwmc.core.core.Sounds.play(p, openSound);
    }

    /** A kind that is switched off for now (cosmetics.yml coming-soon): says so, and returns true. */
    boolean comingSoon(Player p, Kind kind) {
        if (settings == null || !settings.soon(kind)) {
            return false;
        }
        plugin.messages().send(p, "cosmetics.coming-soon");
        return true;
    }

    public void openMain(Player p) {
        Menu menu = new Menu(p, 3, Text.parse(settings.menuTitle()));
        boolean tags = this.tags.any(p.getUniqueId()); // then four in the last row instead of three
        int hatSlot = tags ? 19 : 21, chatSlot = tags ? 21 : 22, petSlot = tags ? 25 : 23;
        Cosmetic win = current(p.getUniqueId(), Kind.WIN), kill = current(p.getUniqueId(), Kind.KILL), cage = current(p.getUniqueId(), Kind.CAGE);
        menu.set(9, Items.item(mainIcon("win-effects", win, Material.FIREWORK_ROCKET), "<yellow><bold>Win effects",
                List.of("<gray>What happens when you win a game.", "", "<gray>Yours: <white>" + (win == null ? "none" : win.name()), "",
                        "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openPage(who, Kind.WIN));
        menu.set(11, Items.item(mainIcon("kill-effects", kill, Material.GRAY_DYE), "<red><bold>Kill effects",
                List.of("<gray>What happens where a player you", "<gray>knock out was, in every game.", "", "<gray>Yours: <white>" + (kill == null ? "none" : kill.name()), "",
                        "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openPage(who, Kind.KILL));
        menu.set(13, Items.item(mainIcon("cages", cage, Material.GLASS), "<aqua><bold>Cages",
                List.of("<gray>Your cage in Pillars of Fortune.", "", "<gray>Yours: <white>" + (cage == null ? "none" : cage.name()), "",
                        "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openPage(who, Kind.CAGE));
        Cosmetic trail = current(p.getUniqueId(), Kind.TRAIL);
        if (!settings.soon(Kind.TRAIL)) menu.set(15, Items.item(mainIcon("trails", trail, Material.BLAZE_POWDER), "<light_purple><bold>Trails",
                List.of("<gray>Particles that follow you as you walk.", "", "<gray>Yours: <white>" + (trail == null ? "none" : trail.name()), "",
                        "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openTrails(who, Kind.TRAIL, 0));
        Cosmetic arrow = current(p.getUniqueId(), Kind.ARROW);
        if (!settings.soon(Kind.ARROW)) menu.set(17, Items.item(mainIcon("arrow-trails", arrow, Material.SPECTRAL_ARROW), "<gold><bold>Arrow Trails",
                List.of("<gray>Particles behind the arrows you shoot.", "", "<gray>Yours: <white>" + (arrow == null ? "none" : arrow.name()), "",
                        "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openTrails(who, Kind.ARROW, 0));
        Cosmetic hat = current(p.getUniqueId(), Kind.HAT);
        if (!settings.soon(Kind.HAT) && settings.hats().size() > 1) {
            menu.set(hatSlot, Items.item(mainIcon("hats", hat == null || hat.key().equals("none") ? null : hat, Material.LEATHER_HELMET), "<yellow><bold>Hats",
                    List.of("<gray>Something on top of your head.", "", "<gray>Yours: <white>" + (hat == null ? "none" : hat.name()), "",
                            "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openTrails(who, Kind.HAT, 0));
        }
        Cosmetic pet = current(p.getUniqueId(), Kind.PET);
        if (!settings.soon(Kind.PET) && !settings.petSpecs().isEmpty()) {
            menu.set(petSlot, Items.item(mainIcon("pets", pet == null || pet.key().equals("none") ? null : pet, Material.LEAD), "<green><bold>Pets",
                    List.of("<gray>A little friend that follows you.", "", "<gray>Yours: <white>" + (pet == null ? "none" : pet.name()), "",
                            "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openTrails(who, Kind.PET, 0));
        }
        Cosmetic chat = current(p.getUniqueId(), Kind.CHAT);
        if (!settings.chatColors().isEmpty()) {
            String yours = chat == null || chat.key().equals("none") ? "<white>none" : "<" + chat.key() + ">" + chat.name();
            menu.set(chatSlot, Items.item(mainIcon("chat-colours", chat == null || chat.key().equals("none") ? null : chat, Material.LIGHT_BLUE_DYE), "<aqua><bold>Chat Colours",
                    mayColour(p) ? List.of("<gray>The colour of your chat messages.", "", "<gray>Yours: " + yours, "", "<highlight>» Click to choose")
                            : List.of("<gray>The colour of your chat messages.", "", "<gold>Only for Patrons"), TagResolver.empty()), (who, click) -> openChatColors(who));
        }
        if (tags) {
            int shown = this.tags.shown(p.getUniqueId()).size();
            menu.set(23, Items.item(Material.NAME_TAG, "<yellow><bold>Tags",
                    List.of("<gray>What stands in front of your name.", "", "<gray>Shown: <white>" + (shown == 0 ? "none" : shown), "",
                            "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> this.tags.open(who, 0));
        }
        menu.centerRows(0, 1, false);
        menu.open(p);
    }

    void openPage(Player p, Kind kind) {
        if (comingSoon(p, kind)) {
            return;
        }
        if (kind == Kind.TAG) {
            tags.open(p, 0);
            return;
        }
        if (kind == Kind.TRAIL || kind == Kind.ARROW || kind == Kind.HAT || kind == Kind.PET
                || (kind == Kind.WIN || kind == Kind.KILL) && settings.of(kind).size() > 9) {
            openTrails(p, kind, 0);
            return;
        }
        if (kind == Kind.CHAT) {
            openChatColors(p);
            return;
        }
        UUID id = p.getUniqueId();
        Menu menu = new Menu(p, 3, Text.parse(settings.menuTitle() + " <dark_gray>·</dark_gray> " + title(kind)));
        Cosmetic mine = current(id, kind);
        int slot = 9;
        var economy = plugin.economy();
        for (Cosmetic c : settings.of(kind).values()) {
            if (slot > 17) {
                break; // one row: the first nine
            }
            boolean has = owns(id, c), current = mine != null && mine.key().equals(c.key());
            List<String> lore = new ArrayList<>();
            c.description().forEach(line -> lore.add("<gray>" + line));
            lore.add("");
            if (current) {
                lore.add("<green>✔ Yours");
            } else if (has) {
                lore.add("<highlight>» Click to use it");
            } else {
                lore.add("<gray>Costs <gold>" + (economy != null ? economy.amount(c.price()) : c.price() + " coins"));
                lore.add("<highlight>» Click to buy it");
            }
            ItemStack icon = Items.item(c.icon(), (current ? "<green>" : has ? "<white>" : "<gray>") + "<bold>" + c.name(), lore, TagResolver.empty());
            // What's equipped shines, like an enchanted item.
            icon.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, current);
            menu.set(slot++, icon, (who, click) -> pick(who, c));
        }
        menu.set(22, Items.item(Material.ARROW, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> openMain(who));
        menu.centerRows(0, 2, false);
        tabs(menu, p, kind);
        menu.open(p);
    }

    /** Where the chat colours go: two blocks of three on rows 3 and 4 (as on the reference shop), then row 5. */
    static final int[] CHAT_SLOTS = {19, 20, 21, 23, 24, 25, 28, 29, 30, 32, 33, 34, 38, 39, 40, 41, 42};

    /** The colour a player's chat messages are in (a Minecraft colour name), or null for the normal colour. */
    public String chatColor(Player p) {
        if (!isEnabled() || settings == null || !mayColour(p)) {
            return null;
        }
        Cosmetic c = current(p.getUniqueId(), Kind.CHAT);
        return c == null || c.key().equals("none") ? null : c.key();
    }

    /** Chat colours are for who has cosmetics.yml's chat-color-permission (Patrons). Any thread. */
    private boolean mayColour(Player p) {
        return settings.chatPermission().isBlank() || p.hasPermission(settings.chatPermission());
    }

    /** The page of a chat colour is just the colours: one click wears one you have, or asks how long you want it for. */
    void openChatColors(Player p) {
        if (!mayColour(p)) {
            plugin.messages().send(p, "cosmetics.chat-colours-patron");
            return;
        }
        UUID id = p.getUniqueId();
        Menu menu = new Menu(p, 6, Text.parse(settings.menuTitle() + " <dark_gray>·</dark_gray> Chat Colours"));
        Cosmetic mine = current(id, Kind.CHAT);
        CosmeticsSettings.ChatRental rental = settings.chatRental();
        int i = 0;
        for (Cosmetic c : settings.chatColors().values()) {
            boolean none = c.key().equals("none");
            if (!none && i >= CHAT_SLOTS.length) {
                continue;
            }
            boolean has = owns(id, c), current = mine != null && mine.key().equals(c.key()), forever = ownsForever(id, c);
            List<String> lore = new ArrayList<>();
            c.description().forEach(line -> lore.add("<gray>" + line));
            if (has && !forever) {
                lore.add("<gray>Yours for <white>" + com.phuwmc.core.core.Durations.formatShort(rentedUntil(id, c) - System.currentTimeMillis()));
            } else if (!has) {
                lore.add("<gold>" + (rental.on() ? "From " + coins(Math.min(rental.price(), c.price())) : coins(c.price())));
            }
            lore.add(current ? "<green>✔ Using it now" : "<highlight>» Click to use it");
            ItemStack icon = Items.item(c.icon(), colored(c), lore, TagResolver.empty());
            icon.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, current);
            menu.set(none ? 13 : CHAT_SLOTS[i++], icon, (who, click) -> {
                // A colour that is only rented, clicked again: more days, or for good.
                if (ownsForever(id, c) || owns(id, c) && !current) {
                    pickChat(who, c, false);
                } else {
                    openColor(who, c);
                }
            });
        }
        var economy = plugin.economy();
        Long balance = economy != null ? economy.cachedBalance(id) : null;
        if (balance != null) {
            menu.set(48, Items.item(Material.SUNFLOWER, "<gold><bold>Your coins", List.of("<white>" + economy.amount(balance)), TagResolver.empty()), (who, click) -> { });
        }
        menu.set(49, Items.item(Material.ARROW, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> openMain(who));
        tabs(menu, p, Kind.CHAT);
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private String coins(long price) {
        return plugin.economy() != null ? plugin.economy().amount(price) : price + " coins";
    }

    /** A chat colour's name, in that colour. */
    private static String colored(Cosmetic c) {
        return c.key().equals("none") ? "<white><bold>" + Text.escape(c.name()) : "<" + c.key() + "><bold>" + Text.escape(c.name());
    }

    /** One colour a player doesn't have (or only for some days): how long do they want it? */
    private void openColor(Player p, Cosmetic c) {
        UUID id = p.getUniqueId();
        CosmeticsSettings.ChatRental rental = settings.chatRental();
        Long balance = plugin.economy() != null ? plugin.economy().cachedBalance(id) : null;
        Menu menu = new Menu(p, 3, Text.parse(settings.menuTitle() + " <dark_gray>·</dark_gray> Chat Colours"));
        menu.set(4, Items.item(c.icon(), colored(c), List.of("<" + c.key() + ">This is how you will write."), TagResolver.empty()), (who, click) -> { });
        if (rental.on()) {
            boolean more = owns(id, c);
            menu.set(11, choice(Material.CLOCK, (more ? rental.days() + " more" : String.valueOf(rental.days())) + (rental.days() == 1 && !more ? " day" : " days"), rental.price(), balance),
                    (who, click) -> pickChat(who, c, more ? null : false));
        }
        menu.set(rental.on() ? 15 : 13, choice(Material.NETHER_STAR, "Forever", c.price(), balance), (who, click) -> pickChat(who, c, true));
        menu.set(22, Items.item(Material.ARROW, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> openChatColors(who));
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private ItemStack choice(Material icon, String what, long price, Long balance) {
        return Items.item(icon, "<white><bold>" + what, List.of("<gold>" + coins(price), "",
                balance != null && balance < price ? "<red>You need " + coins(price - balance) + " more" : "<highlight>» Click to get it"), TagResolver.empty());
    }

    /** The kinds of cosmetics along the top of every page, so nobody has to go back for another one. */
    void tabs(Menu menu, Player p, Kind on) {
        List<Kind> kinds = new ArrayList<>();
        for (Kind k : List.of(Kind.WIN, Kind.KILL, Kind.CAGE, Kind.TRAIL, Kind.ARROW, Kind.CHAT, Kind.TAG, Kind.HAT, Kind.PET)) {
            if (k == on || !settings.soon(k) && (switch (k) {
                case CHAT -> !settings.chatColors().isEmpty();
                case TAG -> tags.any(p.getUniqueId());
                case HAT -> settings.hats().size() > 1;
                case PET -> !settings.petSpecs().isEmpty();
                default -> true;
            })) {
                kinds.add(k);
            }
        }
        int slot = (9 - kinds.size()) / 2;
        for (Kind k : kinds) {
            Material icon = switch (k) {
                case WIN -> Material.FIREWORK_ROCKET;
                case KILL -> Material.IRON_SWORD;
                case CAGE -> Material.GLASS;
                case TRAIL -> Material.BLAZE_POWDER;
                case ARROW -> Material.SPECTRAL_ARROW;
                case CHAT -> Material.LIGHT_BLUE_DYE;
                case TAG -> Material.NAME_TAG;
                case HAT -> Material.LEATHER_HELMET;
                case PET -> Material.LEAD;
            };
            ItemStack tab = Items.item(icon, (k == on ? "<green><bold>" : "<white><bold>") + title(k), List.of(k == on ? "<green>You are here" : "<highlight>» Click to open"), TagResolver.empty());
            tab.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, k == on);
            menu.set(slot++, tab, (who, click) -> {
                if (k != on) {
                    openPage(who, k);
                }
            });
        }
    }

    static String title(Kind kind) {
        return switch (kind) {
            case WIN -> "Win effects";
            case KILL -> "Kill effects";
            case CAGE -> "Cages";
            case TRAIL -> "Trails";
            case ARROW -> "Arrow Trails";
            case CHAT -> "Chat Colours";
            case HAT -> "Hats";
            case PET -> "Pets";
            case TAG -> "Tags";
        };
    }

    /** The inside of a 6-row menu: 4 rows of 7, inside the frame. */
    private static final int[] TRAIL_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43};

    /** A trail's rarity, by its price: what the menu shows. */
    static String rarity(long price) {
        return price <= 0 ? "Free" : price <= 300 ? "<gray>Common" : price <= 800 ? "<blue>Rare" : price <= 1500 ? "<light_purple>Epic" : "<gold>Legendary";
    }

    /** The Trails page: 28 a page, left click to use or buy, right click to try it on for 10 seconds. */
    void openTrails(Player p, int page) {
        openTrails(p, Kind.TRAIL, page);
    }

    /** The Trails or Arrow Trails page: 28 a page, left click to use or buy, right click to try it. */
    void openTrails(Player p, Kind kind, int page) {
        if (comingSoon(p, kind)) {
            return;
        }
        UUID id = p.getUniqueId();
        boolean arrowsPage = kind == Kind.ARROW, wearPage = kind == Kind.HAT || kind == Kind.PET;
        String word = switch (kind) {
            case ARROW -> "arrow trail";
            case HAT -> "hat";
            case PET -> "pet";
            case TAG -> "tag";
            case WIN -> "win effect";
            case KILL -> "kill effect";
            default -> "trail";
        };
        boolean drawn = kind == Kind.TRAIL || arrowsPage;
        // What only staff give is seen by those who have it.
        List<Cosmetic> all = settings.of(kind).values().stream().filter(c -> !settings.giftOnly(c) || owns(id, c)).toList();
        int pages = Math.max(1, (all.size() + TRAIL_SLOTS.length - 1) / TRAIL_SLOTS.length);
        int pg = Math.max(0, Math.min(pages - 1, page));
        Menu menu = new Menu(p, 6, Text.parse(settings.menuTitle() + " <dark_gray>·</dark_gray> " + title(kind)
                + (pages > 1 ? " <dark_gray>(" + (pg + 1) + "/" + pages + ")" : "")));
        Cosmetic mine = current(id, kind);
        var economy = plugin.economy();
        for (int i = 0; i < TRAIL_SLOTS.length && pg * TRAIL_SLOTS.length + i < all.size(); i++) {
            Cosmetic c = all.get(pg * TRAIL_SLOTS.length + i);
            boolean has = owns(id, c), current = mine != null && mine.key().equals(c.key());
            List<String> lore = new ArrayList<>();
            lore.add(settings.giftOnly(c) ? "<gold>Special <dark_gray>" + word : rarity(c.price()) + (c.price() > 0 ? " <dark_gray>" + word : ""));
            c.description().forEach(line -> lore.add("<gray>" + line));
            lore.add("");
            if (current) {
                lore.add("<green>✔ Yours");
            } else if (has) {
                lore.add("<highlight>» Click to use it");
            } else {
                lore.add("<gray>Costs <gold>" + (economy != null ? economy.amount(c.price()) : c.price() + " coins"));
                lore.add("<highlight>» Click to buy it");
            }
            if (!c.key().equals("none") && (drawn || wearPage)) {
                lore.add(arrowsPage ? "<gray>Right-click to shoot a test arrow" : wearPage ? "<gray>Right-click to try it on for 10 seconds"
                        : "<gray>Right-click to try it for 10 seconds");
            }
            ItemStack icon = Items.item(c.icon(), (current ? "<green>" : has ? "<white>" : "<gray>") + "<bold>" + c.name(), lore, TagResolver.empty());
            icon.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, current);
            pictured(icon, c, p);
            menu.set(TRAIL_SLOTS[i], icon, (who, click) -> {
                if (click.isRightClick() && !c.key().equals("none") && wearPage) {
                    who.closeInventory();
                    tryOn(who.getUniqueId(), c, 10);
                    plugin.messages().send(who, "cosmetics.try-on", Placeholder.unparsed("name", c.name()));
                } else if (click.isRightClick() && !c.key().equals("none") && arrowsPage) {
                    who.closeInventory();
                    previewArrow(who, c);
                } else if (click.isRightClick() && !c.key().equals("none") && drawn) {
                    who.closeInventory();
                    preview(who, c, 10);
                    plugin.messages().send(who, "cosmetics.trail-preview", Placeholder.unparsed("name", c.name()));
                } else {
                    pick(who, c);
                }
            });
        }
        if (pg > 0) {
            menu.set(45, Items.item(Material.ARROW, "<gray>Previous page", List.of(), TagResolver.empty()), (who, click) -> openTrails(who, kind, pg - 1));
        }
        boolean hiding = hidesTrails(id);
        if (wearPage) {
            if (wardrobe != null && wardrobe.stand() != null && !wardrobe.isInside(id) && wardrobeOptions != null && wardrobeOptions.enabled()) {
                menu.set(48, Items.item(Material.ARMOR_STAND, "<gold><bold>Wardrobe", List.of("<gray>See yourself wearing it, from", "<gray>every side.",
                        "", "<highlight>» Click to go in"), TagResolver.empty()), (who, click) -> {
                    who.closeInventory();
                    openWardrobe(who);
                });
            }
        } else if (drawn) menu.set(48, Items.item(hiding ? Material.ENDER_EYE : Material.ENDER_PEARL, "<white><bold>Other players' trails: " + (hiding ? "<red>hidden" : "<green>shown"),
                List.of("<gray>Only changes what you see.", "", "<highlight>» Click to " + (hiding ? "show" : "hide") + " them"), TagResolver.empty()),
                (who, click) -> {
                    toggleHideTrails(who.getUniqueId());
                    plugin.messages().send(who, hidesTrails(who.getUniqueId()) ? "cosmetics.trails-hidden" : "cosmetics.trails-shown");
                    openTrails(who, kind, pg);
                });
        menu.set(49, Items.item(Material.ARROW, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> openMain(who));
        if (pg < pages - 1) {
            menu.set(53, Items.item(Material.ARROW, "<gray>Next page", List.of("<gray>Page " + (pg + 2) + " of " + pages), TagResolver.empty()),
                    (who, click) -> openTrails(who, kind, pg + 1));
        }
        tabs(menu, p, kind);
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    void pick(Player p, Cosmetic c) {
        UUID id = p.getUniqueId();
        if (ownsForever(id, c)) {
            choose(id, c);
            plugin.messages().send(p, "cosmetics.picked", Placeholder.unparsed("name", c.name()));
            openPage(p, c.kind());
            return;
        }
        p.closeInventory();
        buy(id, c).thenAccept(result -> plugin.sync(() -> {
            switch (result) {
                case BOUGHT, ALREADY -> {
                    choose(id, c);
                    plugin.messages().send(p, "cosmetics.bought", Placeholder.unparsed("name", c.name()));
                    if (p.isOnline()) {
                        openPage(p, c.kind());
                    }
                }
                case NOT_ENOUGH -> plugin.messages().send(p, "cosmetics.not-enough", Placeholder.unparsed("name", c.name()),
                        Placeholder.unparsed("price", plugin.economy() != null ? plugin.economy().amount(c.price()) : String.valueOf(c.price())));
                case NO_COINS -> plugin.messages().send(p, "cosmetics.no-coins");
                default -> plugin.messages().send(p, "cosmetics.failed");
            }
        }));
    }

    // ---- Hats, pets and the wardrobe --------------------------------------------------------

    /** Puts a hat or pet on a player for a few seconds, even one they don't own (right-click on its page). */
    void tryOn(UUID id, Cosmetic c, int seconds) {
        tries.computeIfAbsent(id, x -> new EnumMap<>(Kind.class)).put(c.kind(), new Object[]{c.key(), System.currentTimeMillis() + seconds * 1000L});
    }

    /** The hat or pet a player shows now: one they are trying on, else their own; null for none. */
    String shownKey(UUID id, Kind kind) {
        if (settings == null || settings.soon(kind)) {
            return null;
        }
        Map<Kind, Object[]> mine = tries.get(id);
        Object[] t = mine == null ? null : mine.get(kind);
        if (t != null) {
            if (System.currentTimeMillis() < (long) t[1]) {
                return (String) t[0];
            }
            mine.remove(kind);
        }
        Cosmetic c = current(id, kind);
        return c == null || c.key().equals("none") ? null : c.key();
    }

    /** Whether hats and pets from the resource pack can be shown to this player: without the pack they are purple and black blocks. */
    boolean seesModels(Player p) {
        return settings == null || !settings.wear().onlyWithPack() || com.phuwmc.core.core.PackSender.has(p);
    }

    ModelHats modelHats() {
        return modelHats;
    }

    /** A hat or pet in a menu looks like itself, for who has the resource pack. */
    private ItemStack pictured(ItemStack icon, Cosmetic c, Player viewer) {
        String picture = settings.picture(c);
        if (picture != null && seesModels(viewer)) {
            icon.setData(io.papermc.paper.datacomponent.DataComponentTypes.ITEM_MODEL, net.kyori.adventure.key.Key.key("nano", picture));
        }
        return icon;
    }

    /** Whether a player shows their hat and pet now: seen, alive, not in the wardrobe, and not in a game (unless allowed). */
    private boolean wears(Player p, boolean inGames) {
        if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR || com.phuwmc.core.minigames.framework.Ghosts.is(p) || plugin.isVanished(p) || p.isInvisible() || p.hasPotionEffect(org.bukkit.potion.PotionEffectType.INVISIBILITY) || p.isDead() || wardrobe.isInside(p.getUniqueId())) {
            return false;
        }
        var minigames = plugin.minigames();
        return inGames || minigames == null || !minigames.inSession(p.getUniqueId());
    }

    /** Every tick: the wardrobe turns, hats follow heads; every 5 ticks pets follow their owners. */
    private void wear() {
        if (settings == null || hats == null) {
            return;
        }
        wearTick++;
        try {
            wardrobe.tick(settings.hatParts(), settings.petSpecs(), settings.soon(Kind.HAT) ? Map.of() : settings.hatModels());
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[Cosmetics] The wardrobe had a problem: " + e);
        }
        CosmeticsSettings.WearOptions o = settings.wear();
        List<Player> hideFrom = wardrobe.players();
        Map<Player, String> wantHats = new java.util.LinkedHashMap<>(), wantPets = new java.util.LinkedHashMap<>();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            wantHats.put(p, wears(p, o.hatsInGames()) ? shownKey(id, Kind.HAT) : null);
            wantPets.put(p, wears(p, o.petsInGames()) ? shownKey(id, Kind.PET) : null);
        }
        try {
            hats.tick(wantHats, hideFrom, settings.hatParts(), o.seeOwnHat());
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[Cosmetics] Hats could not be shown: " + e);
            hats.clear();
        }
        try {
            Set<UUID> wearing = new java.util.HashSet<>(wardrobe.copies());
            wantHats.forEach((p, key) -> {
                String model = key == null ? null : settings.hatModels().get(key);
                if (model != null) {
                    wearing.add(p.getUniqueId());
                    modelHats.wear(p, model, settings.hats().get(key) == null ? "Hat" : settings.hats().get(key).name(), o.seeOwnHat());
                }
            });
            modelHats.keep(wearing);
            modelHats.tick();
            if (wearTick % PetBody.EVERY == 0) {
                pets.move();
            }
            if (wearTick % 20 == 0) {
                showPets();
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[Cosmetics] Hats and pets of the resource pack could not be shown: " + e);
            modelHats.clear();
        }
        if (wearTick % 5 == 0) {
            try {
                int before = pets.pets().hashCode();
                pets.tick(wantPets, hideFrom, settings.petSpecs(), o.petFollow(), o.petTeleport());
                if (before != pets.pets().hashCode()) {
                    showPets();
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[Cosmetics] Pets could not be shown: " + e);
                pets.clear();
            }
        }
    }

    private void showPets() {
        pets.show(p -> seesModels(p) && !wardrobe.isInside(p.getUniqueId()));
    }

    /** Someone goes into the wardrobe: they don't see anyone else's hat or pet. */
    void hideWornFrom(Player viewer) {
        hats.worn().values().forEach(w -> w.parts.forEach(d -> viewer.hideEntity(plugin, d)));
        pets.pets().values().forEach(pet -> viewer.hideEntity(plugin, pet.mob()));
        showPets();
    }

    /** They come out: they see the others' hats and pets again (their own hat only if see-own-hat is on). */
    void showWornTo(Player viewer) {
        boolean seeOwn = settings != null && settings.wear().seeOwnHat();
        hats.worn().forEach((owner, w) -> {
            if (seeOwn || !owner.equals(viewer.getUniqueId())) {
                w.parts.forEach(d -> viewer.showEntity(plugin, d));
            }
        });
        pets.pets().values().forEach(pet -> viewer.showEntity(plugin, pet.mob()));
        showPets();
    }

    /** /wardrobe: in, with the reason when it can't. */
    public void openWardrobe(Player p) {
        if (!isEnabled() || wardrobe == null) {
            return;
        }
        if (settings != null && settings.soon(Kind.HAT) && settings.soon(Kind.PET)) {
            // What the wardrobe is for (what you wear) is switched off for now.
            plugin.messages().send(p, "cosmetics.coming-soon");
            return;
        }
        switch (wardrobe.enter(p)) {
            case OK -> { }
            case OFF -> plugin.messages().send(p, "cosmetics.wardrobe-off");
            case NOT_SET -> plugin.messages().send(p, p.hasPermission("phuwmc.wardrobe.admin") ? "cosmetics.wardrobe-not-set-admin" : "cosmetics.wardrobe-not-set");
            case BUSY -> plugin.messages().send(p, "cosmetics.wardrobe-busy");
            case FAILED -> plugin.messages().send(p, "cosmetics.wardrobe-failed");
        }
    }

    /** Whether a player is in the wardrobe now. */
    public boolean inWardrobe(UUID id) {
        return wardrobe != null && wardrobe.isInside(id);
    }

    /** Takes a player out of the wardrobe with their items back (a game is about to save their inventory). */
    public void leaveWardrobe(Player p) {
        if (wardrobe != null) {
            wardrobe.leave(p, false);
        }
    }

    Wardrobe wardrobe() {
        return wardrobe;
    }

    /** /wardrobe give: a cosmetic for free, saved like a bought one. */
    public CompletableFuture<Boolean> give(UUID id, Cosmetic c) {
        if (plugin.database() == null) {
            return CompletableFuture.completedFuture(false);
        }
        String flag = owned(c.kind(), c.key());
        return plugin.database().transaction(conn -> RewardFlags.claim(conn, id, flag)).thenApply(added -> {
            owned.computeIfPresent(id, (k, have) -> {
                have.add(flag);
                return have;
            });
            return added;
        });
    }

    /** /wardrobe take: takes a bought cosmetic away (and its pick, so they go back to the first one). */
    public CompletableFuture<Boolean> take(UUID id, Cosmetic c) {
        if (plugin.database() == null) {
            return CompletableFuture.completedFuture(false);
        }
        String flag = owned(c.kind(), c.key());
        return plugin.database().transaction(conn -> {
            int n;
            try (PreparedStatement st = conn.prepareStatement("DELETE FROM reward_flags WHERE uuid = ? AND (reward = ? OR reward = ?)")) {
                st.setString(1, id.toString());
                st.setString(2, flag);
                st.setString(3, chosenPrefix(c.kind()) + c.key());
                n = st.executeUpdate();
            }
            return n > 0;
        }).thenApply(removed -> {
            Set<String> have = owned.get(id);
            if (have != null) {
                have.remove(flag);
            }
            Map<Kind, String> picks = chosen.get(id);
            if (picks != null && c.key().equals(picks.get(c.kind()))) {
                picks.remove(c.kind());
            }
            return removed;
        });
    }

    /** Pets and wardrobe copies are placed on purpose: region and mob-limit rules don't stop them. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onWornSpawn(org.bukkit.event.entity.EntitySpawnEvent event) {
        Set<String> tags = event.getEntity().getScoreboardTags();
        if (event.isCancelled() && (tags.contains(Pets.TAG) || tags.contains(Wardrobe.TAG) || tags.contains(Hats.TAG))) {
            event.setCancelled(false);
        }
    }

    private static boolean shown(org.bukkit.entity.Entity e) {
        Set<String> tags = e.getScoreboardTags();
        return tags.contains(Pets.TAG) || tags.contains(Wardrobe.TAG);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPetDamage(org.bukkit.event.entity.EntityDamageEvent event) {
        if (shown(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** No shearing, feeding, riding, leashing, dyeing or trading with a pet. */
    @EventHandler(priority = EventPriority.LOW)
    public void onPetInteract(org.bukkit.event.player.PlayerInteractEntityEvent event) {
        if (shown(event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPetLeash(org.bukkit.event.entity.PlayerLeashEntityEvent event) {
        if (shown(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPetTarget(org.bukkit.event.entity.EntityTargetEvent event) {
        if (shown(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** A chicken pet lays no eggs; an allay or fox pet picks nothing up; nothing changes a block. */
    @EventHandler(priority = EventPriority.LOW)
    public void onPetDrop(org.bukkit.event.entity.EntityDropItemEvent event) {
        if (shown(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPetPickup(org.bukkit.event.entity.EntityPickupItemEvent event) {
        if (shown(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPetBlock(org.bukkit.event.entity.EntityChangeBlockEvent event) {
        if (shown(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPetTransform(org.bukkit.event.entity.EntityTransformEvent event) {
        if (shown(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPetBurn(org.bukkit.event.entity.EntityCombustEvent event) {
        if (shown(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPetMount(org.bukkit.event.entity.EntityMountEvent event) {
        if (shown(event.getEntity()) || shown(event.getMount())) {
            event.setCancelled(true);
        }
    }
}
