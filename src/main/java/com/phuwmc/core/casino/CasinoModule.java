package com.phuwmc.core.casino;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.economy.CoinLedger;
import com.phuwmc.core.economy.EconomyModule;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The casino (casino.yml, /casino): a double-or-nothing slot machine played with PHUWMC coins.
 * <p>
 * A click on a bet decides the result on the server and settles it in one database transaction
 * (the bet is taken and, on a win, double is paid back) before the reels move. The reels only
 * show that result. So closing the menu, clicking around, leaving or a restart during a spin can
 * neither change nor undo it, and nothing is ever paid twice. One spin per player at a time.
 */
public final class CasinoModule extends Module {

    /** The reels' slots in the 5-row machine: [reel][top, middle (pay line), bottom]. */
    static final int[][] REEL_SLOTS = {{11, 20, 29}, {13, 22, 31}, {15, 24, 33}};
    private static final int STATUS = 4, LINE_LEFT = 18, LINE_RIGHT = 26, AGAIN = 38, BACK = 40, CLOSE = 42;

    /** A spin being shown. The coins are already settled. */
    private static final class Spin {
        final UUID player;
        final String name;
        final CasinoSettings.Bet bet;
        final SlotSpin plan;
        final Menu menu;
        final int[] shown = new int[SlotSpin.REELS];
        int tick;
        boolean done;

        Spin(UUID player, String name, CasinoSettings.Bet bet, SlotSpin plan, Menu menu) {
            this.player = player;
            this.name = name;
            this.bet = bet;
            this.plan = plan;
            this.menu = menu;
            java.util.Arrays.fill(shown, -1);
        }
    }

    private final ConfigFile file;
    private CasinoSettings settings;
    private final SecureRandom random = new SecureRandom();
    /** Players whose bet is being settled or whose reels are spinning. */
    private final Map<UUID, Object> busy = new ConcurrentHashMap<>();
    private final Map<UUID, Spin> spins = new ConcurrentHashMap<>();
    /** When each player may spin again (millis). Kept in data/casino-cooldowns.yml, so a restart doesn't reset it. */
    private final Map<UUID, Long> nextSpin = new ConcurrentHashMap<>();

    private java.io.File cooldownFile() {
        return new java.io.File(new java.io.File(plugin.getDataFolder(), "data"), "casino-cooldowns.yml");
    }

    /** The waits still running, as YAML: one line per player, "uuid: millis". */
    static String dumpCooldowns(Map<UUID, Long> waits, long now) {
        YamlConfiguration y = new YamlConfiguration();
        new java.util.TreeMap<>(waits).forEach((id, until) -> {
            if (until > now) {
                y.set(id.toString(), until);
            }
        });
        return y.saveToString();
    }

    /** The waits in a saved file that haven't run out yet; anything unreadable is left out. */
    static Map<UUID, Long> readCooldowns(YamlConfiguration y, long now) {
        Map<UUID, Long> out = new java.util.HashMap<>();
        for (String key : y.getKeys(false)) {
            long until = y.getLong(key, 0);
            if (until <= now) {
                continue;
            }
            try {
                out.put(UUID.fromString(key), until);
            } catch (IllegalArgumentException ignored) {
                // not a player's id
            }
        }
        return out;
    }

    private void loadCooldowns() {
        java.io.File f = cooldownFile();
        if (f.isFile()) {
            nextSpin.putAll(readCooldowns(YamlConfiguration.loadConfiguration(f), System.currentTimeMillis()));
        }
    }

    private void saveCooldowns() {
        try {
            java.io.File f = cooldownFile();
            f.getParentFile().mkdirs();
            com.phuwmc.core.core.AsyncWriter.atomicWrite(f.toPath(), dumpCooldowns(nextSpin, System.currentTimeMillis()));
        } catch (Exception e) {
            plugin.getLogger().warning("[Casino] Could not save data/casino-cooldowns.yml: " + e.getMessage());
        }
    }
    private BukkitTask ticker;
    private final ClawMachine claw;

    public CasinoModule(PHUWMCCore plugin) {
        super(plugin, "casino");
        this.file = new ConfigFile(plugin, "casino.yml");
        this.claw = new ClawMachine(plugin, this);
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult r = load();
        loadCooldowns();
        if (r != ReloadResult.FAILED) {
            ticker = repeat(this::tick, 1, 1);
            // Each player's own wait, for holograms ("Each player sees their own copy") and menus.
            plugin.placeholders().register("casino_cooldown", p -> p == null ? "" : waitText(p.getUniqueId()));
            plugin.placeholders().register("casino_cooldown_seconds", p -> p == null ? "" : String.valueOf(waitSeconds(p.getUniqueId())));
        }
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        return load();
    }

    @Override
    protected void onDisable() {
        // The coins of every spin are already settled: only the showing stops.
        cancelTask(ticker);
        ticker = null;
        spins.clear();
        busy.clear();
        claw.clear();
        saveCooldowns();
    }

    private ReloadResult load() {
        YamlConfiguration user;
        try {
            user = file.loadUser();
        } catch (InvalidConfigurationException e) {
            plugin.getLogger().severe("casino.yml has a YAML error, so it was not loaded: " + e.getMessage());
            return settings == null ? ReloadResult.FAILED : ReloadResult.WARNINGS;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not read casino.yml: " + e.getMessage());
            return settings == null ? ReloadResult.FAILED : ReloadResult.WARNINGS;
        }
        boolean[] warned = {false};
        settings = CasinoSettings.from(new Cfg("casino.yml", user, file.bundled(), message -> {
            warned[0] = true;
            plugin.getLogger().warning("casino.yml: " + message);
        }));
        plugin.getLogger().info("[Casino] " + settings.bets().size() + " bets, " + settings.symbols().size() + " symbols, "
                + Math.round(settings.winChance() * 1000) / 10.0 + "% win chance.");
        return warned[0] ? ReloadResult.WARNINGS : ReloadResult.SUCCESS;
    }

    // ---- Items ----------------------------------------------------------------------------------

    private EconomyModule economy() {
        EconomyModule e = plugin.economy();
        return e != null && e.isEnabled() && plugin.database() != null ? e : null;
    }

    private String coins(long n) {
        EconomyModule e = plugin.economy();
        return e != null ? e.amount(n) : n + " coins";
    }

    /** An item with a PHUWMC Icon as its picture for players who have the interface art. */
    private ItemStack icon(Player viewer, String icon, Material item, boolean glint, String name, List<String> lore, TagResolver tags) {
        boolean pack = plugin.packLoaded(viewer);
        ItemStack stack = Items.item(item, name, lore, pack, tags);
        var rp = plugin.resourcePack();
        net.kyori.adventure.key.Key model = rp == null ? null : rp.iconModel(icon, viewer);
        if (model != null) {
            try {
                stack.setData(DataComponentTypes.ITEM_MODEL, model);
            } catch (RuntimeException ignored) {
                // The Minecraft item is shown.
            }
        }
        if (glint) {
            try {
                stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            } catch (RuntimeException ignored) {
                // No glint.
            }
        }
        return stack;
    }

    private ItemStack symbol(Player viewer, int index) {
        CasinoSettings.Symbol s = settings.symbols().get(index);
        return icon(viewer, s.icon(), s.item(), true, " ", List.of(), TagResolver.empty());
    }

    private static int chancePercent(double chance) {
        return (int) Math.round(chance * 100);
    }

    // ---- The casino menu --------------------------------------------------------------------------

    public void openMain(Player p) {
        if (rulesFirst(p, "casino")) {
            return;
        }
        Menu menu = new Menu(p, 3, Text.parse(settings.menuTitle()));
        EconomyModule eco = plugin.economy();
        Long balance = eco == null ? null : eco.cachedBalance(p.getUniqueId());
        menu.set(STATUS, icon(p, "coin_gold", Material.SUNFLOWER, false, "<gold><bold>Your coins",
                List.of("<white>" + (balance == null ? "..." : coins(balance)), "",
                        "<gray>Three of the same on the middle", "<gray>line wins <gold>double</gold> your bet.",
                        "<gray>Chance to win: <white>" + chancePercent(settings.winChance()) + "%"), TagResolver.empty()), null);
        List<CasinoSettings.Bet> bets = settings.bets();
        int[] slots = layout(bets.size());
        for (int i = 0; i < bets.size(); i++) {
            CasinoSettings.Bet b = bets.get(i);
            boolean afford = balance == null || balance >= b.amount();
            long wait = waitSeconds(p.getUniqueId());
            menu.set(slots[i], icon(p, b.icon(), b.item(), afford && wait == 0, b.name(), List.of(
                    "<gray>Bet: <white>" + coins(b.amount()),
                    "<gray>Win: <gold>" + coins(b.amount() * 2),
                    "",
                    wait > 0 ? "<red>Next gamble in " + duration(wait) + "."
                            : afford ? "<yellow>» Click to spin" : "<red>You need " + coins(b.amount()) + "."), TagResolver.empty()),
                    (who, click) -> spin(who, b.id()));
        }
        menu.set(22, icon(p, "close", Material.BARRIER, false, "<red>Close", List.of(), TagResolver.empty()), (who, click) -> who.closeInventory());
        menu.fill(Items.filler(Material.BLACK_STAINED_GLASS_PANE));
        menu.open(p);
        p.playSound(p.getLocation(), "minecraft:ui.loom.select_pattern", 1f, 1f);
    }

    /** Seconds until this player may gamble again (0 = now). */
    public long waitSeconds(UUID id) {
        long left = nextSpin.getOrDefault(id, 0L) - System.currentTimeMillis();
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    /** "4m 12s", "38s", or the ready text. */
    String waitText(UUID id) {
        long s = waitSeconds(id);
        return s <= 0 ? settings.readyText() : duration(s);
    }

    static String duration(long seconds) {
        long d = seconds / 86_400, h = seconds % 86_400 / 3600, m = seconds % 3600 / 60, s = seconds % 60;
        // The two biggest parts: "1d 3h", "11h 59m", "4m 12s", "9s".
        return d > 0 ? d + "d " + h + "h" : h > 0 ? h + "h " + m + "m" : m > 0 ? m + "m " + s + "s" : s + "s";
    }

    /** The middle row's slots for this many bet buttons, centred with a gap between them. */
    static int[] layout(int n) {
        int[] out = new int[n];
        if (n <= 4) {
            int start = 9 + (9 - (2 * n - 1)) / 2;
            for (int i = 0; i < n; i++) {
                out[i] = start + 2 * i;
            }
        } else {
            int start = 9 + (9 - n) / 2;
            for (int i = 0; i < n; i++) {
                out[i] = start + i;
            }
        }
        return out;
    }

    // ---- Spinning -----------------------------------------------------------------------------------

    /** A click on a bet (or Play again). Everything is checked here, on the server. */
    void spin(Player p, String betId) {
        CasinoSettings.Bet bet = settings.bet(betId);
        if (bet == null) {
            return;
        }
        EconomyModule eco = economy();
        if (eco == null) {
            plugin.messages().send(p, "casino.no-coins");
            return;
        }
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        if (now < nextSpin.getOrDefault(id, 0L)) {
            plugin.messages().send(p, "casino.cooldown", Placeholder.unparsed("time", duration(waitSeconds(id))));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
            return;
        }
        // One at a time: a second click (or a second menu) while a bet is settling or the reels spin does nothing.
        if (busy.putIfAbsent(id, Boolean.TRUE) != null) {
            plugin.messages().send(p, "casino.busy");
            return;
        }
        SlotSpin plan = SlotSpin.plan(settings.winChance(), settings.symbols().size(), settings.timing(), random);
        long amount = bet.amount();
        long max = eco.settings().maxBalance();
        String name = p.getName();
        plugin.database().transaction(c -> {
            long balance = CoinLedger.spend(c, id, amount, "casino", "Slots: bet " + amount);
            if (plan.win) {
                balance = CoinLedger.give(c, id, amount * 2, max, "casino", "CONSOLE", "Slots: won " + (amount * 2));
            }
            return balance;
        }).whenComplete((balance, error) -> plugin.sync(() -> {
            if (error != null) {
                busy.remove(id);
                Throwable t = error;
                while (t.getCause() != null && !(t instanceof CoinLedger.CoinException)) {
                    t = t.getCause();
                }
                if (t instanceof CoinLedger.CoinException ce) {
                    plugin.messages().send(p, ce.failure == CoinLedger.Failure.NOT_ENOUGH ? "casino.not-enough" : "casino.too-rich",
                            EconomyModule.amountTag("amount", amount, plugin.packLoaded(p)));
                    p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
                } else {
                    plugin.getLogger().warning("[Casino] A bet of " + amount + " by " + name + " could not be settled: " + error);
                    plugin.messages().send(p, "casino.failed");
                }
                return;
            }
            plugin.getLogger().info("[Casino] " + name + " bet " + amount + " and " + (plan.win ? "won " + (amount * 2) : "lost") + ".");
            if (!isEnabled()) {
                busy.remove(id);
                return;
            }
            Spin spin = new Spin(id, name, bet, plan, machine(p, bet));
            spins.put(id, spin);
            draw(spin, p);
            if (p.isOnline()) {
                spin.menu.open(p);
            }
        }));
    }

    /** The slot machine menu, before the reels are drawn. */
    private Menu machine(Player p, CasinoSettings.Bet bet) {
        Menu menu = new Menu(p, 5, Text.parse(settings.spinTitle()));
        menu.set(STATUS, icon(p, bet.icon(), bet.item(), true, "<yellow><bold>Spinning...",
                List.of("<gray>Bet: <white>" + coins(bet.amount()), "<gray>Three of the same wins <gold>" + coins(bet.amount() * 2)),
                TagResolver.empty()), null);
        menu.set(LINE_LEFT, icon(p, "arrow_right", Material.SPECTRAL_ARROW, false, "<gold>Pay line", List.of(), TagResolver.empty()), null);
        menu.set(LINE_RIGHT, icon(p, "arrow_left", Material.SPECTRAL_ARROW, false, "<gold>Pay line", List.of(), TagResolver.empty()), null);
        if (!menu.themed()) {
            for (int slot : new int[]{19, 21, 23, 25}) {
                menu.set(slot, Items.filler(Material.YELLOW_STAINED_GLASS_PANE), null);
            }
        }
        return menu;
    }

    /** Draws the reels as they are at the spin's current tick. */
    private void draw(Spin s, Player viewer) {
        for (int r = 0; r < SlotSpin.REELS; r++) {
            int done = s.plan.stepsDone(r, s.tick);
            if (done == s.shown[r]) {
                continue;
            }
            s.shown[r] = done;
            int[] w = s.plan.window(r, done);
            for (int row = 0; row < 3; row++) {
                s.menu.item(REEL_SLOTS[r][row], symbol(viewer, w[row]));
            }
        }
        if (s.tick == 0) {
            s.menu.fill(Items.filler(Material.BLACK_STAINED_GLASS_PANE));
        }
    }

    private void tick() {
        claw.tick();
        if (spins.isEmpty()) {
            return;
        }
        for (Spin s : new ArrayList<>(spins.values())) {
            Player p = plugin.getServer().getPlayer(s.player);
            s.tick++;
            if (p != null && p.isOnline()) {
                int[] before = s.shown.clone();
                draw(s, p);
                if (settings.sounds() && viewing(p, s)) {
                    for (int r = 0; r < SlotSpin.REELS; r++) {
                        if (before[r] != s.shown[r]) {
                            boolean stopped = s.plan.stopped(r, s.tick);
                            if (stopped) {
                                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.9f, 0.8f + r * 0.15f);
                                p.playSound(p.getLocation(), Sound.BLOCK_CHAIN_PLACE, 0.6f, 1.2f);
                            } else {
                                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.35f, 1.6f - r * 0.2f);
                            }
                            break;
                        }
                    }
                }
            }
            // A short pause after the last reel stops, then the result.
            if (s.tick >= s.plan.lastStop() + 8) {
                finish(s, p);
            }
        }
    }

    private static boolean viewing(Player p, Spin s) {
        return p.getOpenInventory().getTopInventory().getHolder() == s.menu;
    }

    private void finish(Spin s, Player p) {
        if (s.done) {
            return;
        }
        s.done = true;
        spins.remove(s.player);
        busy.remove(s.player);
        nextSpin.put(s.player, System.currentTimeMillis() + Math.round(settings.cooldownSeconds() * 1000));
        saveCooldowns();
        long won = s.plan.win ? s.bet.amount() * 2 : 0;
        // The balance shown on screens catches up now, so the reels aren't spoiled by the scoreboard.
        EconomyModule eco = plugin.economy();
        if (eco != null && p != null) {
            eco.balance(s.player).thenAccept(b -> plugin.sync(() -> eco.cached(s.player, b)));
        }
        if (s.plan.win && settings.announce() && won >= settings.announceFrom()) {
            for (Player o : plugin.getServer().getOnlinePlayers()) {
                plugin.messages().send(o, "casino.announce", Placeholder.unparsed("player", s.name),
                        EconomyModule.amountTag("amount", won, plugin.packLoaded(o)));
            }
            plugin.messages().send(plugin.getServer().getConsoleSender(), "casino.announce", Placeholder.unparsed("player", s.name),
                    EconomyModule.amountTag("amount", won, false));
        }
        if (p == null || !p.isOnline()) {
            return;
        }
        if (s.plan.win && settings.winEffects()) {
            celebrate(p);
        } else if (!s.plan.win && settings.loseSound()) {
            // Everyone nearby hears the loss.
            p.getWorld().playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 2.5f, 0.6f);
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 2.5f, 0.8f);
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    p.getWorld().playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 2.5f, 0.5f);
                }
            }, 6);
        }
        plugin.messages().send(p, s.plan.win ? "casino.won" : "casino.lost",
                EconomyModule.amountTag("amount", s.plan.win ? won : s.bet.amount(), plugin.packLoaded(p)));
        if (settings.sounds()) {
            if (s.plan.win) {
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);
            } else {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.9f, 0.6f);
            }
        }
        CasinoSettings.Bet bet = s.bet;
        Menu m = s.menu;
        m.set(STATUS, icon(p, s.plan.win ? "jackpot" : "close", s.plan.win ? Material.GOLD_BLOCK : Material.BARRIER, s.plan.win,
                s.plan.win ? "<gold><bold>YOU WON " + coins(won).toUpperCase(java.util.Locale.ROOT) + "!" : "<red><bold>No luck this time",
                s.plan.win ? List.of("<gray>Your bet of " + coins(bet.amount()) + " came back doubled.") : List.of("<gray>You lost " + coins(bet.amount()) + "."),
                TagResolver.empty()), null);
        if (!m.themed()) {
            Material line = s.plan.win ? Material.LIME_STAINED_GLASS_PANE : Material.RED_STAINED_GLASS_PANE;
            for (int slot : new int[]{19, 21, 23, 25}) {
                m.set(slot, Items.filler(line), null);
            }
        }
        m.set(AGAIN, icon(p, bet.icon(), bet.item(), true, "<green><bold>Play again", List.of("<gray>Bet " + coins(bet.amount()) + " again."),
                TagResolver.empty()), (who, click) -> spin(who, bet.id()));
        m.set(BACK, icon(p, "arrow_left", Material.ARROW, false, "<yellow>Back to the casino", List.of(), TagResolver.empty()),
                (who, click) -> openMain(who));
        m.set(CLOSE, icon(p, "close", Material.BARRIER, false, "<red>Close", List.of(), TagResolver.empty()), (who, click) -> who.closeInventory());
    }

    /** A casino win: levitation, a rainbow glow and celebration everyone sees. */
    private void celebrate(Player p) {
        try {
            Celebration.play(plugin, p);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[Casino] The win effects could not play: " + e);
        }
    }

    CasinoSettings settings() {
        return settings;
    }

    /** /claw. */
    public void openClaw(Player p) {
        if (rulesFirst(p, "claw")) {
            return;
        }
        claw.open(p);
    }

    /**
     * True when the player must accept /rules first (verification.yml, blocked-commands). Asked here, not
     * only for typed commands, so NPCs, holograms, menus and /blockcmd blocks can't get round it.
     */
    private boolean rulesFirst(Player p, String command) {
        var v = plugin.verification();
        return v != null && v.refuses(p, command);
    }

    /** /claw prizes: everything the claw can give. */
    public void openClawPrizes(Player p) {
        if (rulesFirst(p, "claw")) {
            return;
        }
        claw.prizes(p, 0);
    }

    /** One gamble at a time, casino or claw. False when one is already going. */
    boolean claimBusy(UUID id) {
        return busy.putIfAbsent(id, Boolean.TRUE) == null;
    }

    void releaseBusy(UUID id) {
        busy.remove(id);
    }

    ItemStack iconItem(Player viewer, String icon, Material item, boolean glint, String name, List<String> lore, TagResolver tags) {
        return icon(viewer, icon, item, glint, name, lore, tags);
    }

    /** Whether this player has a spin going (for tests and other modules). */
    public boolean spinning(UUID id) {
        return busy.containsKey(id);
    }
}
