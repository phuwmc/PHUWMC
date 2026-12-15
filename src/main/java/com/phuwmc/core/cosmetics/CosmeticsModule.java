package com.phuwmc.core.cosmetics;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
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
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            loadPlayer(p.getUniqueId());
        }
        return result;
    }

    @Override
    protected ReloadResult onReload() {
        return load();
    }

    @Override
    protected void onDisable() {
        owned.clear();
        chosen.clear();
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
        settings = CosmeticsSettings.from(new Cfg("cosmetics.yml", user, file.bundled(), message -> {
            warned[0] = true;
            plugin.getLogger().warning("cosmetics.yml: " + message);
        }));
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
        };
    }

    public boolean owns(UUID id, Cosmetic c) {
        return c.price() <= 0 || owned.getOrDefault(id, Set.of()).contains(owned(c.kind(), c.key()));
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

    // ---- Menus ------------------------------------------------------------------------------

    public void openMain(Player p) {
        Menu menu = new Menu(p, 3, Text.parse(settings.menuTitle()));
        Cosmetic win = current(p.getUniqueId(), Kind.WIN), kill = current(p.getUniqueId(), Kind.KILL), cage = current(p.getUniqueId(), Kind.CAGE);
        menu.set(10, Items.item(win == null ? Material.FIREWORK_ROCKET : win.icon(), "<yellow><bold>Win effects",
                List.of("<gray>What happens when you win a game.", "", "<gray>Yours: <white>" + (win == null ? "none" : win.name()), "",
                        "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openPage(who, Kind.WIN));
        menu.set(12, Items.item(kill == null ? Material.GRAY_DYE : kill.icon(), "<red><bold>Kill effects",
                List.of("<gray>What happens where a player you", "<gray>knock out was, in every game.", "", "<gray>Yours: <white>" + (kill == null ? "none" : kill.name()), "",
                        "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openPage(who, Kind.KILL));
        menu.set(14, Items.item(cage == null ? Material.GLASS : cage.icon(), "<aqua><bold>Cages",
                List.of("<gray>Your cage in Pillars of Fortune.", "", "<gray>Yours: <white>" + (cage == null ? "none" : cage.name()), "",
                        "<highlight>» Click to choose"), TagResolver.empty()), (who, click) -> openPage(who, Kind.CAGE));
        menu.item(16, Items.item(Material.GRAY_DYE, "<light_purple><bold>Coming later",
                List.of("<gray>Trails and more...", "<gray>New kinds will show up here."), TagResolver.empty()));
        menu.centerRows(0, 2, false);
        menu.open(p);
    }

    void openPage(Player p, Kind kind) {
        UUID id = p.getUniqueId();
        Menu menu = new Menu(p, 3, Text.parse(settings.menuTitle() + " <dark_gray>·</dark_gray> " + (switch (kind) {
            case WIN -> "Win effects";
            case KILL -> "Kill effects";
            case CAGE -> "Cages";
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

    private void pick(Player p, Cosmetic c) {
        UUID id = p.getUniqueId();
        if (owns(id, c)) {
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
