package com.phuwmc.core.coinparty;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Coin parties (coinparty.yml): the winner of a Nano Games session earns one, kept until they open
 * it with /coinparty (or a /blockcmd block that runs it). Opening it rains gold ingots from the sky
 * round them; anyone who picks one up gets a random handful of coins and a ding, and the ingot is gone.
 */
public final class CoinPartyModule extends Module implements Listener {

    public record Settings(int seconds, int ingots, double radius, double height, int minCoins, int maxCoins, int lifetimeTicks,
                           Material item, int sessionWinner) {

        static Settings from(Cfg c) {
            Material item = Material.matchMaterial(c.string("item").trim().toUpperCase(java.util.Locale.ROOT));
            if (item == null || !item.isItem()) {
                c.warn("item: \"" + c.string("item") + "\" is not an item. GOLD_INGOT is used.");
                item = Material.GOLD_INGOT;
            }
            int min = c.integer("coins.min", 0, 1_000_000);
            return new Settings(c.integer("seconds", 1, 120), c.integer("ingots", 1, 500), c.decimal("radius", 1.0, 64.0),
                    c.decimal("height", 2.0, 64.0), min, Math.max(min, c.integer("coins.max", 0, 1_000_000)),
                    c.integer("ingot-seconds", 5, 600) * 20, item, c.integer("party-games-winner", 0, 100));
        }
    }

    private final ConfigFile file;
    private final NamespacedKey key;
    private volatile Settings settings;
    /** How many unopened coin parties each player has (online players, kept up to date). */
    private final Map<UUID, Integer> held = new HashMap<>();
    /** Parties raining now: who opened it, and its task. */
    private final Map<UUID, BukkitTask> raining = new HashMap<>();

    public CoinPartyModule(PHUWMCCore plugin) {
        super(plugin, "coinparty");
        this.file = new ConfigFile(plugin, "coinparty.yml");
        this.key = new NamespacedKey(plugin, "coin_party_ingot");
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult r = load();
        listen(this);
        plugin.placeholders().register("coinparties", p -> String.valueOf(held.getOrDefault(p.getUniqueId(), 0)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            refresh(p.getUniqueId(), false);
        }
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        return load();
    }

    @Override
    protected void onDisable() {
        raining.values().forEach(BukkitTask::cancel);
        raining.clear();
        // Ingots still lying about would be free gold with nothing to stop them being kept.
        for (World w : Bukkit.getWorlds()) {
            for (Item i : w.getEntitiesByClass(Item.class)) {
                if (isPartyIngot(i)) {
                    i.remove();
                }
            }
        }
    }

    private ReloadResult load() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : settings != null ? settings : file.loadBundled(Settings::from);
        return loaded.value() == null ? ReloadResult.FAILED : loaded.result();
    }

    public Settings settings() {
        return settings;
    }

    // ---- Earning and keeping ---------------------------------------------------------------

    /** Adds (or with a negative number takes, never below 0) coin parties; completes with how many they have now. */
    public CompletableFuture<Integer> add(UUID id, int n) {
        if (plugin.database() == null) {
            return CompletableFuture.completedFuture(-1);
        }
        writes.merge(id, 1, Integer::sum); // a count being read right now is out of date (see refresh)
        return plugin.database().transaction(c -> {
            try (var st = c.prepareStatement("INSERT INTO coin_parties (uuid, count) VALUES (?, MAX(0, ?))"
                    + " ON CONFLICT(uuid) DO UPDATE SET count = MAX(0, count + excluded.count)")) {
                st.setString(1, id.toString());
                st.setInt(2, n);
                st.executeUpdate();
            }
            if (n < 0) {
                try (var st = c.prepareStatement("UPDATE coin_parties SET count = MAX(0, count + ?) WHERE uuid = ?")) {
                    st.setInt(1, n);
                    st.setString(2, id.toString());
                    st.executeUpdate();
                }
            }
            return count(c, id);
        }).whenComplete((v, e) -> plugin.sync(() -> {
            writes.merge(id, 1, Integer::sum);
            if (v != null && v >= 0) {
                held.put(id, v);
            }
        }));
    }

    /** How many times each player's count has been changed: a read that started before a change is thrown away. */
    private final Map<UUID, Integer> writes = new java.util.concurrent.ConcurrentHashMap<>();

    /** Uses one of a player's coin parties if they have any: completes with how many are left, or -1 when they had none. */
    private CompletableFuture<Integer> take(UUID id) {
        if (plugin.database() == null) {
            return CompletableFuture.completedFuture(-1);
        }
        writes.merge(id, 1, Integer::sum);
        return plugin.database().transaction(c -> {
            int have = count(c, id);
            if (have <= 0) {
                return -1;
            }
            try (var st = c.prepareStatement("UPDATE coin_parties SET count = ? WHERE uuid = ?")) {
                st.setInt(1, have - 1);
                st.setString(2, id.toString());
                st.executeUpdate();
            }
            return have - 1;
        }).whenComplete((v, e) -> plugin.sync(() -> {
            writes.merge(id, 1, Integer::sum);
            if (v != null) {
                held.put(id, Math.max(0, v));
            }
        }));
    }

    private static int count(java.sql.Connection c, UUID id) throws java.sql.SQLException {
        try (var st = c.prepareStatement("SELECT count FROM coin_parties WHERE uuid = ?")) {
            st.setString(1, id.toString());
            try (var rs = st.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** Reads a player's count; with {@code remind}, tells them if they have some waiting. */
    private void refresh(UUID id, boolean remind) {
        if (plugin.database() == null) {
            return;
        }
        int seen = writes.getOrDefault(id, 0);
        plugin.database().query(c -> count(c, id)).whenComplete((v, e) -> plugin.sync(() -> {
            if (v == null || writes.getOrDefault(id, 0) != seen) {
                return; // the count changed while this was being read: the change's own number stands
            }
            held.put(id, v);
            Player p = Bukkit.getPlayer(id);
            if (remind && v > 0 && p != null) {
                plugin.messages().send(p, "coinparty.waiting", Placeholder.unparsed("count", String.valueOf(v)));
            }
        }));
    }

    /** The winner of a Nano Games session: their coin party, and they're told how to open it. */
    public void sessionWon(UUID id) {
        Settings s = settings;
        if (s == null || s.sessionWinner() <= 0) {
            return;
        }
        add(id, s.sessionWinner()).whenComplete((v, e) -> plugin.sync(() -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null || v == null || v < 0) {
                return;
            }
            plugin.messages().send(p, "coinparty.unlocked", Placeholder.unparsed("count", String.valueOf(v)));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
            // After the results title has had its moment.
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    p.showTitle(net.kyori.adventure.title.Title.title(com.phuwmc.core.core.Text.parse("<gold><bold>COIN PARTY UNLOCKED!"),
                            com.phuwmc.core.core.Text.parse("<gray>Type <white>/coinparty</white> to make it rain gold")));
                }
            }, 120L);
        }));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> refresh(id, true), 60L);
    }

    // ---- Opening -------------------------------------------------------------------------

    /** /coinparty: uses one, and gold starts raining round them. */
    void open(Player p) {
        UUID id = p.getUniqueId();
        var games = plugin.minigames();
        if (games != null && games.isEnabled() && games.gameOf(id) != null) {
            plugin.messages().send(p, "coinparty.not-in-games");
            return;
        }
        if (raining.containsKey(id)) {
            plugin.messages().send(p, "coinparty.already");
            return;
        }
        // The database says whether they have one (what is remembered here can be a moment behind it).
        take(id).whenComplete((left, e) -> plugin.sync(() -> {
            if (e != null || left == null || !p.isOnline()) {
                return;
            }
            if (left < 0) {
                plugin.messages().send(p, "coinparty.none");
                return;
            }
            start(p, p.getLocation());
            for (Player each : Bukkit.getOnlinePlayers()) {
                plugin.messages().send(each, "coinparty.started", Placeholder.unparsed("player", p.getName()));
            }
            plugin.messages().send(p, "coinparty.left", Placeholder.unparsed("count", String.valueOf(left)));
        }));
    }

    /** The rain itself: the ingots spread over the party's seconds, round where it was opened. */
    void start(Player by, Location centre) {
        Settings s = settings;
        World w = centre.getWorld();
        if (s == null || w == null) {
            return;
        }
        int[] dropped = {0};
        int every = Math.max(1, s.seconds() * 20 / s.ingots());
        for (Player p : w.getPlayers()) {
            if (p.getLocation().distanceSquared(centre) <= 64 * 64) {
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.8f);
            }
        }
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            int now = Math.max(1, s.ingots() / Math.max(1, s.seconds() * 20 / every));
            for (int i = 0; i < now && dropped[0] < s.ingots(); i++) {
                drop(centre, s);
                dropped[0]++;
            }
            if (dropped[0] >= s.ingots()) {
                task[0].cancel();
                raining.remove(by.getUniqueId());
            }
        }, 10L, every);
        raining.put(by.getUniqueId(), task[0]);
    }

    private void drop(Location centre, Settings s) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double angle = r.nextDouble(Math.PI * 2), dist = Math.sqrt(r.nextDouble()) * s.radius();
        Location at = centre.clone().add(Math.cos(angle) * dist, s.height(), Math.sin(angle) * dist);
        ItemStack stack = new ItemStack(s.item());
        // Each ingot is its own, so none of them stack together on the ground.
        stack.editMeta(m -> m.getPersistentDataContainer().set(key, PersistentDataType.STRING, UUID.randomUUID().toString()));
        Item item = centre.getWorld().dropItem(at, stack, it -> {
            it.setCanMobPickup(false);
            it.setPersistent(false);
            it.setVelocity(new org.bukkit.util.Vector(0, -0.2, 0));
        });
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (item.isValid()) {
                item.remove();
            }
        }, s.lifetimeTicks());
    }

    private boolean isPartyIngot(Item item) {
        var meta = item.getItemStack().getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    /**
     * Every player can collect ingots, whatever their rank: this runs first (LOWEST), before other
     * plugins or region rules that stop some players picking items up (WorldGuard's item-pickup,
     * hub protection) can cancel it.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onAttemptPickup(org.bukkit.event.player.PlayerAttemptPickupItemEvent event) {
        if (!isPartyIngot(event.getItem())) {
            return;
        }
        event.setCancelled(true);
        event.setFlyAtPlayer(false);
        collect(event.getPlayer(), event.getItem());
    }

    /** Picking an ingot up: it's gone, and they get the coins and a ding. Never kept in an inventory. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onPickup(EntityPickupItemEvent event) {
        if (!isPartyIngot(event.getItem())) {
            return;
        }
        event.setCancelled(true);
        if (event.getEntity() instanceof Player p) {
            collect(p, event.getItem());
        }
    }

    private void collect(Player p, Item item) {
        if (item.isDead() || p.getGameMode() == org.bukkit.GameMode.SPECTATOR || com.phuwmc.core.minigames.framework.Ghosts.is(p)) {
            return;
        }
        item.remove();
        Settings s = settings;
        long coins = s.minCoins() == s.maxCoins() ? s.minCoins() : ThreadLocalRandom.current().nextLong(s.minCoins(), s.maxCoins() + 1L);
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.8f);
        var eco = plugin.economy();
        if (eco == null || !eco.isEnabled() || coins <= 0) {
            return;
        }
        eco.deposit(p.getUniqueId(), coins, "coin-party", "coin party", null).whenComplete((bal, e) -> plugin.sync(() -> {
            if (e == null && p.isOnline()) {
                plugin.messages().send(p, "coinparty.picked", Placeholder.unparsed("coins", String.valueOf(coins)));
            }
        }));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onHopper(InventoryPickupItemEvent event) {
        if (isPartyIngot(event.getItem())) {
            event.setCancelled(true);
        }
    }

    /** The count is read again when they come back (onJoin). */
    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        held.remove(event.getPlayer().getUniqueId());
    }
}
