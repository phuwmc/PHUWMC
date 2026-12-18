package com.phuwmc.core.cosmetics;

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

    public CosmeticsModule(PHUWMCCore plugin) {
        super(plugin, "cosmetics");
        this.file = new ConfigFile(plugin, "cosmetics.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult result = load();
        if (result == ReloadResult.FAILED) {
            return result;
        }
        effects = new WinEffects(plugin);
        listen(this);
        startTrails();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            loadPlayer(p.getUniqueId());
        }
        return result;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult r = load();
        startTrails();
        return r;
    }

    @Override
    protected void onDisable() {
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
        if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR || plugin.isVanished(p) || plugin.isAfk(p.getUniqueId()) || p.isDead()) {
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
                Trails.draw(key, p, viewers, trailTick, stepped.computeIfAbsent(id, x -> new double[1]), moved);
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
                ArrowTrails.draw(key, at, viewers, a.getTicksLived());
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
        settings = CosmeticsSettings.from(cfg);
        openSound = com.phuwmc.core.core.Sounds.parse(cfg, "open-sound");
        Map<String, Material> icons = new HashMap<>();
        for (String key : List.of("win-effects", "kill-effects", "cages", "trails", "arrow-trails", "chat-colours")) {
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
        plugin.getLogger().info("[Cosmetics] " + settings.winEffects().size() + " win effects, " + settings.killEffects().size() + " kill effects, "
                + settings.cages().size() + " cages.");
        return warned[0] ? ReloadResult.WARNINGS : ReloadResult.SUCCESS;
    }

    public CosmeticsSettings settings() {
        return settings;
    }

    // ---- What a player has ------------------------------------------------------------------

    /** The cosmetic a player uses of a kind: their pick if they still may use it, else the first in the list. */
    public Cosmetic current(UUID id, Kind kind) {
        if (settings == null) {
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
            for (Cosmetic c : settings.of(k).values()) {
                if (c.price() > 0) {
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

    /** "Win effect", "Kill effect" or "Pillars cage". */
    public static String kindName(Kind k) {
        return switch (k) {
            case WIN -> "Win effect";
            case KILL -> "Kill effect";
            case CAGE -> "Pillars cage";
            case TRAIL -> "Trail";
            case ARROW -> "Arrow trail";
            case CHAT -> "Chat colour";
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
        if (c != null) {
            effects.play(p, c.key());
        }
    }

    /** Plays the killer's kill effect where the player they knocked out was. */
    public void killed(Player killer, org.bukkit.Location where) {
        if (!isEnabled() || effects == null || killer == null || where == null || where.getWorld() == null) {
            return;
        }
        Cosmetic c = current(killer.getUniqueId(), Kind.KILL);
        if (c != null) {
            effects.kill(where, c.key());
        }
    }

    private void loadPlayer(UUID id) {
        if (plugin.database() == null) {
            return;
        }
        plugin.database().query(c -> {
            Set<String> have = new HashSet<>();
            Map<Kind, String> picks = new EnumMap<>(Kind.class);
            try (PreparedStatement s = c.prepareStatement("SELECT reward FROM reward_flags WHERE uuid = ? AND reward LIKE 'cosmetic%'")) {
                s.setString(1, id.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        String flag = rs.getString(1);
                        boolean pick = false;
                        for (Kind kind : Kind.values()) {
                            if (flag.startsWith(chosenPrefix(kind))) {
                                picks.put(kind, flag.substring(chosenPrefix(kind).length()));
                                pick = true;
                            }
                        }
                        if (!pick) {
                            have.add(flag);
                        }
                    }
                }
            }
            return new Object[]{have, picks};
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
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        loadPlayer(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        owned.remove(event.getPlayer().getUniqueId());
        chosen.remove(event.getPlayer().getUniqueId());
        lastAt.remove(event.getPlayer().getUniqueId());
        stepped.remove(event.getPlayer().getUniqueId());
        previews.remove(event.getPlayer().getUniqueId());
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
    private void pickChat(Player p, Cosmetic c, boolean forever) {
        UUID id = p.getUniqueId();
        CosmeticsSettings.ChatRental r = settings.chatRental();
        boolean wantForever = forever || !r.on();
        if (ownsForever(id, c) || (!wantForever && owns(id, c))) {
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

    public void openMain(Player p) {
        Menu menu = new Menu(p, 3, Text.parse(settings.menuTitle()));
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
        menu.set(15, Items.item(mainIcon("trails", trail, Material.BLAZE_POWDER), "<light_purple><bold>Trails",
                List.of("<gray>Particles that follow you as you walk.", "", "<gray>Yours: <white>" + (trail == null ? "none" : trail.name()), "",
                        "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openTrails(who, Kind.TRAIL, 0));
        Cosmetic arrow = current(p.getUniqueId(), Kind.ARROW);
        menu.set(17, Items.item(mainIcon("arrow-trails", arrow, Material.SPECTRAL_ARROW), "<gold><bold>Arrow Trails",
                List.of("<gray>Particles behind the arrows you shoot.", "", "<gray>Yours: <white>" + (arrow == null ? "none" : arrow.name()), "",
                        "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openTrails(who, Kind.ARROW, 0));
        Cosmetic chat = current(p.getUniqueId(), Kind.CHAT);
        if (!settings.chatColors().isEmpty()) {
            String yours = chat == null || chat.key().equals("none") ? "<white>none" : "<" + chat.key() + ">" + chat.name();
            menu.set(22, Items.item(mainIcon("chat-colours", chat == null || chat.key().equals("none") ? null : chat, Material.LIGHT_BLUE_DYE), "<aqua><bold>Chat Colours",
                    List.of("<gray>The colour of your chat messages.", "", "<gray>Yours: " + yours, "",
                            "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openChatColors(who));
        }
        menu.centerRows(0, 1, false);
        menu.open(p);
    }

    void openPage(Player p, Kind kind) {
        if (kind == Kind.TRAIL || kind == Kind.ARROW) {
            openTrails(p, kind, 0);
            return;
        }
        if (kind == Kind.CHAT) {
            openChatColors(p);
            return;
        }
        UUID id = p.getUniqueId();
        Menu menu = new Menu(p, 3, Text.parse(settings.menuTitle() + " <dark_gray>·</dark_gray> " + (switch (kind) {
            case WIN -> "Win effects";
            case KILL -> "Kill effects";
            case CAGE -> "Cages";
            case TRAIL -> "Trails";
            case ARROW -> "Arrow trails";
            case CHAT -> "Chat colours";
        })));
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
        menu.open(p);
    }

    /** Where the chat colours go: two blocks of three on rows 3 and 4 (as on the reference shop), then row 5. */
    static final int[] CHAT_SLOTS = {19, 20, 21, 23, 24, 25, 28, 29, 30, 32, 33, 34, 38, 39, 40, 41, 42};

    /** The colour a player's chat messages are in (a Minecraft colour name), or null for the normal colour. */
    public String chatColor(UUID id) {
        if (!isEnabled() || settings == null) {
            return null;
        }
        Cosmetic c = current(id, Kind.CHAT);
        return c == null || c.key().equals("none") ? null : c.key();
    }

    /** The Chat Colours shop: one dye per colour; buy once with coins, click an owned one to wear it. */
    void openChatColors(Player p) {
        UUID id = p.getUniqueId();
        Menu menu = new Menu(p, 6, Text.parse(settings.menuTitle() + " <dark_gray>·</dark_gray> Chat Colours"));
        Cosmetic mine = current(id, Kind.CHAT);
        var economy = plugin.economy();
        Long balance = economy != null ? economy.cachedBalance(id) : null;
        CosmeticsSettings.ChatRental rental = settings.chatRental();
        String coinWord = Text.escape(Currency.name(2).toLowerCase(java.util.Locale.ROOT));
        menu.set(4, Items.item(Material.SUNFLOWER, "<gold><bold>Your coins", List.of("<white>" + (balance == null ? "?" : economy.amount(balance)), "",
                rental.on() ? "<gray>Left-click a colour: " + rental.days() + " days. Right-click: keep it forever." : "<gray>Buy a colour once and keep it for good."),
                TagResolver.empty()), (who, click) -> { });
        int i = 0;
        for (Cosmetic c : settings.chatColors().values()) {
            boolean none = c.key().equals("none");
            if (!none && i >= CHAT_SLOTS.length) {
                continue;
            }
            boolean has = owns(id, c), current = mine != null && mine.key().equals(c.key());
            String tag = none ? "<white>" : "<" + c.key() + "><bold>";
            String shown = tag + Text.escape(c.name()) + (none ? "</white>" : "</bold></" + c.key() + ">");
            boolean forever = ownsForever(id, c);
            long left = forever ? 0 : rentedUntil(id, c) - System.currentTimeMillis();
            List<String> lore = new ArrayList<>();
            if (none) {
                lore.add("<white>Your messages in the normal chat colour.");
            } else if (forever) {
                lore.add("<white>You own the " + shown + " <white>chatcolor for good.");
            } else if (has) {
                lore.add("<white>You have the " + shown + " <white>chatcolor for <yellow>" + com.phuwmc.core.core.Durations.formatShort(left) + "</yellow> more.");
            } else if (rental.on()) {
                lore.add("<white>Purchase access to the " + shown + " <white>chatcolor for " + rental.days() + " days.");
            } else {
                lore.add("<white>Purchase access to the " + shown + " <white>chatcolor.");
            }
            c.description().forEach(line -> lore.add("<gray>" + line));
            lore.add("");
            if (current) {
                lore.add("<green>✔ Using it now");
            } else if (has) {
                lore.add("<highlight>» Click to use it");
            }
            if (!none && !forever) {
                if (rental.on()) {
                    if (!has) {
                        lore.add("<white>Price: <green>" + Currency.number(rental.price()) + "</green> " + coinWord + ".");
                    }
                    lore.add("<white>Forever: <green>" + Currency.number(c.price()) + "</green> " + coinWord + " <gray>(right-click)");
                    if (has) {
                        lore.add("<gray>Left-click again to add " + rental.days() + " more days for " + Currency.number(rental.price()) + ".");
                    }
                } else {
                    lore.add("<white>Price: <green>" + Currency.number(c.price()) + "</green> " + coinWord + ".");
                }
                long cheapest = rental.on() ? Math.min(rental.price(), c.price()) : c.price();
                if (!has) {
                    lore.add(balance != null && balance < cheapest ? "<red><bold>You need more " + coinWord + "."
                            : rental.on() ? "<highlight>» Left-click: " + rental.days() + " days  <dark_gray>|</dark_gray>  <highlight>Right-click: forever" : "<highlight>» Click to buy it");
                }
            }
            ItemStack icon = Items.item(c.icon(), shown + (none ? "" : " <white>chatcolor"), lore, TagResolver.empty());
            icon.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, current);
            menu.set(none ? 13 : CHAT_SLOTS[i++], icon, (who, click) -> pickChat(who, c, click.isRightClick()));
        }
        menu.set(49, Items.item(Material.OAK_SIGN, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> openMain(who));
        menu.open(p);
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
        UUID id = p.getUniqueId();
        boolean arrowsPage = kind == Kind.ARROW;
        List<Cosmetic> all = new ArrayList<>(settings.of(kind).values());
        int pages = Math.max(1, (all.size() + TRAIL_SLOTS.length - 1) / TRAIL_SLOTS.length);
        int pg = Math.max(0, Math.min(pages - 1, page));
        Menu menu = new Menu(p, 6, Text.parse(settings.menuTitle() + " <dark_gray>·</dark_gray> " + (arrowsPage ? "Arrow Trails" : "Trails")
                + (pages > 1 ? " <dark_gray>(" + (pg + 1) + "/" + pages + ")" : "")));
        Cosmetic mine = current(id, kind);
        var economy = plugin.economy();
        for (int i = 0; i < TRAIL_SLOTS.length && pg * TRAIL_SLOTS.length + i < all.size(); i++) {
            Cosmetic c = all.get(pg * TRAIL_SLOTS.length + i);
            boolean has = owns(id, c), current = mine != null && mine.key().equals(c.key());
            List<String> lore = new ArrayList<>();
            lore.add(rarity(c.price()) + (c.price() > 0 ? " <dark_gray>" + (arrowsPage ? "arrow trail" : "trail") : ""));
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
            if (!c.key().equals("none")) {
                lore.add(arrowsPage ? "<gray>Right-click to shoot a test arrow" : "<gray>Right-click to try it for 10 seconds");
            }
            ItemStack icon = Items.item(c.icon(), (current ? "<green>" : has ? "<white>" : "<gray>") + "<bold>" + c.name(), lore, TagResolver.empty());
            icon.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, current);
            menu.set(TRAIL_SLOTS[i], icon, (who, click) -> {
                if (click.isRightClick() && !c.key().equals("none") && arrowsPage) {
                    who.closeInventory();
                    previewArrow(who, c);
                } else if (click.isRightClick() && !c.key().equals("none")) {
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
        menu.set(48, Items.item(hiding ? Material.ENDER_EYE : Material.ENDER_PEARL, "<white><bold>Other players' trails: " + (hiding ? "<red>hidden" : "<green>shown"),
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
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private void pick(Player p, Cosmetic c) {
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
}
