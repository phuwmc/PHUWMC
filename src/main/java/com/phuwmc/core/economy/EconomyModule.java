package com.phuwmc.core.economy;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Currency;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.ranks.RankModule;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coins: /coins, /pay and /givecoins. Balances live in the database (CoinLedger); online
 * players' balances are also kept in memory for the %coins% placeholder.
 */
public final class EconomyModule extends Module implements Listener, com.phuwmc.core.integrations.CoinAccess {

    public static final String COINS = "phuwmc.coins", COINS_OTHERS = "phuwmc.coins.others",
            PAY = "phuwmc.pay", GIVE = "phuwmc.coins.give";
    static final UUID CONSOLE = new UUID(0, 0);

    public record Settings(String singular, String plural, String symbol, String format, String fallback,
                           long starting, long maxBalance, long maxPayment, boolean logToConsole,
                           boolean nightcore, String nightcoreId) {
        static Settings from(Cfg c) {
            long max = Math.max(1, c.user().isSet("max-balance") ? c.user().getLong("max-balance", 1_000_000_000_000L)
                    : c.bundled().getLong("max-balance"));
            String format = c.string("currency.format");
            if (!format.contains("<amount>")) {
                c.warn("currency.format has no <amount> in it, so amounts would not show. Using \"" + Currency.DEFAULT_FORMAT + "\".");
                format = Currency.DEFAULT_FORMAT;
            }
            return new Settings(c.string("currency.singular"), c.string("currency.plural"),
                    c.string("currency.symbol"), format, c.string("currency.fallback"),
                    Math.max(0, c.integer("starting-balance", 0, Integer.MAX_VALUE)), max,
                    Math.max(1, c.integer("max-payment", 1, Integer.MAX_VALUE)), c.bool("log-to-console"),
                    c.bool("nightcore.enabled"), nightcoreId(c));
        }

        /** A currency id nightcore accepts: lower case letters, digits and _. */
        private static String nightcoreId(Cfg c) {
            String id = c.string("nightcore.currency-id").trim().toLowerCase(java.util.Locale.ROOT);
            if (!id.matches("[a-z0-9_]{1,32}")) {
                c.warn("nightcore.currency-id '" + id + "' should be letters, digits and _ only (like phuwmc_coins). Using phuwmc_coins.");
                id = "phuwmc_coins";
            }
            return id;
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final Map<UUID, Long> cache = new ConcurrentHashMap<>();

    public EconomyModule(PHUWMCCore plugin) {
        super(plugin, "economy");
        this.file = new ConfigFile(plugin, "economy.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        applyCurrency();
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Coins need the database, which isn't available (" + plugin.databaseProblem() + "). The economy module is OFF.");
            return ReloadResult.FAILED;
        }
        listen(this);
        plugin.getServer().getOnlinePlayers().forEach(this::load);
        if (plugin.network() != null) {
            // Coins given or taken in the Network Studio: the balance shown here is read again.
            plugin.network().on("coins", e -> {
                Player p = e.uuid() == null ? null : plugin.getServer().getPlayer(e.uuid());
                if (p != null) {
                    load(p);
                }
            });
        }
        plugin.placeholders().register("coins", p -> p == null ? "" : number(cache.getOrDefault(p.getUniqueId(), 0L)));
        plugin.placeholders().register("coins_name", p -> p == null ? settings.plural() : name(cache.getOrDefault(p.getUniqueId(), 0L)));
        startNightcore();
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        applyCurrency();
        startNightcore();
        return loaded.result();
    }

    private void applyCurrency() {
        Settings s = settings;
        Currency.update(s.symbol(), s.format(), s.singular(), s.plural(), s.fallback());
    }

    /** With nightcore installed: PHUWMC coins become a currency NightExpress plugins can use. */
    private void startNightcore() {
        Settings s = settings;
        com.phuwmc.core.integrations.NightcoreBridge.start(plugin, this, s.nightcore(), s.nightcoreId());
    }

    @Override
    protected void onDisable() {
        com.phuwmc.core.integrations.NightcoreBridge.stop();
        plugin.placeholders().unregister("coins");
        plugin.placeholders().unregister("coins_name");
        cache.clear();
    }

    public Settings settings() {
        return settings;
    }

    // ---- Formatting -------------------------------------------------------------------

    public String number(long n) {
        return Currency.number(n);
    }

    public String name(long n) {
        return n == 1 ? settings.singular() : settings.plural();
    }

    /** "250 Coins", plain, for logs. Messages use {@link #display}. */
    public String amount(long n) {
        return number(n) + " " + name(n);
    }

    /** An amount the configured way, with the pack coin symbol, ready to send. */
    public static net.kyori.adventure.text.Component display(long n) {
        return display(n, true);
    }

    /** The same amount for one viewer. Without the pack, the fallback symbol is used. */
    public static net.kyori.adventure.text.Component display(long n, boolean packLoaded) {
        return Text.parse(Currency.display(n), packLoaded);
    }

    /**
     * {@code <name>} as a coin amount. The symbol is chosen when the message is parsed,
     * so the player it is sent to sees their own glyph or fallback.
     */
    public static TagResolver amountTag(String name, long n) {
        return Placeholder.parsed(name, Currency.display(n));
    }

    /** {@code <name>} as a coin amount for one viewer. */
    public static TagResolver amountTag(String name, long n, boolean packLoaded) {
        return Placeholder.component(name, display(n, packLoaded));
    }

    /** A whole, positive number of coins ("1,000" allowed), or -1. */
    static long parseAmount(String raw) {
        String s = raw.replace(",", "").replace("_", "").trim();
        if (!s.matches("\\d{1,15}")) {
            return -1;
        }
        long v = Long.parseLong(s);
        return v > 0 ? v : -1;
    }

    // ---- Balances ---------------------------------------------------------------------

    private void load(Player p) {
        UUID id = p.getUniqueId();
        long starting = settings.starting();
        plugin.database().transaction(c -> {
            CoinLedger.open(c, id, starting);
            return CoinLedger.balance(c, id);
        }).whenComplete((bal, e) -> {
            if (e == null) {
                cache.put(id, bal);
            } else {
                plugin.getLogger().warning("Could not load coins for " + p.getName() + ": " + e.getMessage());
            }
        });
    }

    /** Updates the cached balance of an online player (after a reward, for example). */
    public void cached(UUID id, long balance) {
        if (plugin.getServer().getPlayer(id) != null) {
            cache.put(id, balance);
        }
    }

    // ---- For other plugins (through nightcore) -------------------------------------------

    @Override
    public String pluralName() {
        return settings.plural();
    }

    /** The balance in memory for an online player, or null (offline, or not loaded yet). */
    @Override
    public Long cachedBalance(UUID id) {
        return cache.get(id);
    }

    /** A player's balance from the database (online or not). */
    @Override
    public java.util.concurrent.CompletableFuture<Long> balance(UUID id) {
        return plugin.database().query(c -> CoinLedger.balance(c, id));
    }

    /** Adds coins (logged as {@code kind}); completes with the new balance. Fails with TOO_RICH above max-balance. */
    @Override
    public java.util.concurrent.CompletableFuture<Long> deposit(UUID id, long amount, String kind, String actor, String note) {
        return plugin.database().transaction(c -> CoinLedger.give(c, id, amount, settings.maxBalance(), kind, actor, note))
                .whenComplete((bal, e) -> {
                    if (e == null) {
                        cached(id, bal);
                    }
                });
    }

    /** Takes coins (logged as {@code kind}); completes with the new balance. Fails with NOT_ENOUGH, changing nothing. */
    @Override
    public java.util.concurrent.CompletableFuture<Long> withdraw(UUID id, long amount, String kind, String note) {
        return plugin.database().transaction(c -> CoinLedger.spend(c, id, amount, kind, note))
                .whenComplete((bal, e) -> {
                    if (e == null) {
                        cached(id, bal);
                    }
                });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        load(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        cache.remove(event.getPlayer().getUniqueId());
    }

    private TagResolver tags(CommandSender viewer, String player, long amount, long balance) {
        boolean pack = viewer instanceof Player p && plugin.packLoaded(p);
        return TagResolver.resolver(Placeholder.unparsed("player", player), amountTag("amount", amount, pack),
                amountTag("balance", balance, pack));
    }

    // ---- Commands ---------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, EconomyModule module) {
        return List.of(new CoinsCommand(plugin, module), new PayCommand(plugin, module), new GiveCommand(plugin, module),
                new TakeCommand(plugin, module), new SetCommand(plugin, module));
    }

    static final class CoinsCommand extends CoreCommand {
        private final EconomyModule m;

        CoinsCommand(PHUWMCCore plugin, EconomyModule m) {
            super(plugin, "coins", "Show your coin balance", List.of(), "economy", COINS);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            RankModule.Target target;
            boolean self;
            if (args.length == 0) {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                target = new RankModule.Target(p.getUniqueId(), p.getName());
                self = true;
            } else {
                if (!require(sender, COINS_OTHERS)) {
                    return;
                }
                target = plugin.resolveKnown(args[0]);
                if (target == null) {
                    messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                    return;
                }
                self = sender instanceof Player p && p.getUniqueId().equals(target.uuid());
            }
            UUID id = target.uuid();
            plugin.settle(sender, plugin.database().query(c -> CoinLedger.balance(c, id))).whenComplete((bal, e) -> plugin.sync(() -> {
                if (e != null) {
                    messages().send(sender, "storage-error");
                    return;
                }
                m.cached(id, bal);
                messages().send(sender, self ? "economy.balance" : "economy.balance-other", m.tags(sender, target.name(), 0, bal));
            }));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 && sender.hasPermission(COINS_OTHERS) ? plugin.knownNames(sender, true) : List.of();
        }
    }

    static final class PayCommand extends CoreCommand {
        private final EconomyModule m;

        PayCommand(PHUWMCCore plugin, EconomyModule m) {
            super(plugin, "pay", "Give some of your coins to another player", List.of(), "economy", PAY);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player from = requirePlayer(sender);
            if (from == null) {
                return;
            }
            if (args.length < 2) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/pay <player> <amount>"));
                return;
            }
            RankModule.Target to = plugin.resolveKnown(args[0]);
            Player online = to == null ? null : plugin.getServer().getPlayer(to.uuid());
            if (to == null || (online != null && !plugin.canFind(sender, online))) {
                messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                return;
            }
            if (to.uuid().equals(from.getUniqueId())) {
                messages().send(sender, "economy.pay-self");
                return;
            }
            long amount = parseAmount(args[1]);
            if (amount <= 0) {
                messages().send(sender, "economy.invalid-amount", Placeholder.unparsed("input", args[1]));
                return;
            }
            Settings s = m.settings();
            if (amount > s.maxPayment()) {
                messages().send(sender, "economy.too-much", amountTag("amount", s.maxPayment(),
                        sender instanceof Player viewer && plugin.packLoaded(viewer)));
                return;
            }
            UUID fromId = from.getUniqueId();
            String actor = from.getName();
            plugin.database().transaction(c -> CoinLedger.transfer(c, fromId, to.uuid(), amount, s.maxBalance(), actor))
                    .whenComplete((paid, e) -> plugin.sync(() -> {
                        if (e != null) {
                            Throwable cause = e.getCause() != null ? e.getCause() : e;
                            if (cause instanceof CoinLedger.CoinException ce) {
                                if (ce.failure == CoinLedger.Failure.NOT_ENOUGH) {
                                    plugin.database().query(c -> CoinLedger.balance(c, fromId)).thenAccept(bal -> plugin.sync(() ->
                                            messages().send(sender, "economy.not-enough", m.tags(sender, to.name(), amount, bal))));
                                } else {
                                    messages().send(sender, "economy.receiver-full", m.tags(sender, to.name(), amount, 0));
                                }
                            } else {
                                plugin.getLogger().warning("Payment from " + actor + " failed: " + cause);
                                messages().send(sender, "storage-error");
                            }
                            return;
                        }
                        m.cached(fromId, paid.fromBalance());
                        m.cached(to.uuid(), paid.toBalance());
                        messages().send(sender, "economy.paid", m.tags(sender, to.name(), amount, paid.fromBalance()));
                        Player receiver = plugin.getServer().getPlayer(to.uuid());
                        if (receiver != null) {
                            messages().send(receiver, "economy.received", m.tags(receiver, actor, amount, paid.toBalance()));
                        }
                        if (s.logToConsole()) {
                            plugin.getLogger().info("[Coins] " + actor + " paid " + to.name() + " " + m.amount(amount) + ".");
                        }
                    }));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                List<String> names = plugin.knownNames(sender, false);
                names.remove(sender.getName());
                return names;
            }
            return args.length == 2 ? List.of("10", "50", "100") : List.of();
        }
    }

    static final class GiveCommand extends CoreCommand {
        private final EconomyModule m;

        GiveCommand(PHUWMCCore plugin, EconomyModule m) {
            super(plugin, "givecoins", "Give coins to a player (staff)", List.of(), "economy", GIVE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length < 2) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/givecoins <player> <amount>"));
                return;
            }
            RankModule.Target to = plugin.resolveKnown(args[0]);
            if (to == null) {
                messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                return;
            }
            long amount = parseAmount(args[1]);
            if (amount <= 0) {
                messages().send(sender, "economy.invalid-amount", Placeholder.unparsed("input", args[1]));
                return;
            }
            Settings s = m.settings();
            String actor = sender instanceof Player p ? p.getName() : "CONSOLE";
            plugin.settle(sender, plugin.database().transaction(c -> CoinLedger.give(c, to.uuid(), amount, s.maxBalance(), "give", actor, null)))
                    .whenComplete((bal, e) -> plugin.sync(() -> {
                        if (e != null) {
                            Throwable cause = e.getCause() != null ? e.getCause() : e;
                            if (cause instanceof CoinLedger.CoinException) {
                                messages().send(sender, "economy.receiver-full", m.tags(sender, to.name(), amount, 0));
                            } else {
                                plugin.getLogger().warning("/givecoins failed: " + cause);
                                messages().send(sender, "storage-error");
                            }
                            return;
                        }
                        m.cached(to.uuid(), bal);
                        messages().send(sender, "economy.given", m.tags(sender, to.name(), amount, bal));
                        Player receiver = plugin.getServer().getPlayer(to.uuid());
                        if (receiver != null && receiver != sender) {
                            messages().send(receiver, "economy.given-to-you", m.tags(receiver, actor, amount, bal));
                        }
                        // Always logged: staff creating coins.
                        plugin.getLogger().info("[Coins] " + actor + " gave " + to.name() + " " + m.amount(amount)
                                + " (balance now " + m.amount(bal) + ").");
                    }));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? plugin.knownNames(sender, true) : List.of();
        }
    }

    /**
     * /takecoins and /setcoins (staff, the /givecoins permission): take coins away or set a balance
     * exactly. Both are written to the coin log and the console.
     */
    abstract static class AdjustCommand extends CoreCommand {
        final EconomyModule m;
        private final boolean set;

        AdjustCommand(PHUWMCCore plugin, EconomyModule m, String name, String description, boolean set) {
            super(plugin, name, description, List.of(), "economy", GIVE);
            this.m = m;
            this.set = set;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            String usage = "/" + (set ? "setcoins" : "takecoins") + " <player> <amount>";
            if (args.length < 2) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", usage));
                return;
            }
            RankModule.Target who = plugin.resolveKnown(args[0]);
            if (who == null) {
                messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                return;
            }
            String raw = args[1].trim();
            long amount = set && raw.equals("0") ? 0 : parseAmount(raw);
            if (amount < 0 || (!set && amount == 0)) {
                messages().send(sender, "economy.invalid-amount", Placeholder.unparsed("input", args[1]));
                return;
            }
            Settings s = m.settings();
            String actor = sender instanceof Player p ? p.getName() : "CONSOLE";
            plugin.settle(sender, plugin.database().transaction(c -> set
                            ? CoinLedger.set(c, who.uuid(), amount, s.maxBalance(), actor)
                            : CoinLedger.take(c, who.uuid(), amount, actor)))
                    .whenComplete((r, e) -> plugin.sync(() -> {
                        if (e != null) {
                            Throwable cause = e.getCause() != null ? e.getCause() : e;
                            if (cause instanceof CoinLedger.CoinException) {
                                messages().send(sender, "economy.receiver-full", m.tags(sender, who.name(), amount, 0));
                            } else {
                                plugin.getLogger().warning("/" + (set ? "setcoins" : "takecoins") + " failed: " + cause);
                                messages().send(sender, "storage-error");
                            }
                            return;
                        }
                        m.cached(who.uuid(), r.after());
                        long changed = set ? r.after() : r.before() - r.after();
                        messages().send(sender, set ? "economy.set" : "economy.taken", m.tags(sender, who.name(), changed, r.after()));
                        Player target = plugin.getServer().getPlayer(who.uuid());
                        if (target != null && target != sender) {
                            messages().send(target, set ? "economy.set-for-you" : "economy.taken-from-you", m.tags(target, actor, changed, r.after()));
                        }
                        // Always logged: staff changing balances.
                        plugin.getLogger().info("[Coins] " + actor + (set ? " set " + who.name() + "'s balance to " + m.amount(r.after())
                                : " took " + m.amount(changed) + " from " + who.name()) + " (it was " + m.amount(r.before()) + ").");
                    }));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? plugin.knownNames(sender, true) : List.of();
        }
    }

    static final class TakeCommand extends AdjustCommand {
        TakeCommand(PHUWMCCore plugin, EconomyModule m) {
            super(plugin, m, "takecoins", "Take coins from a player (staff)", false);
        }
    }

    static final class SetCommand extends AdjustCommand {
        SetCommand(PHUWMCCore plugin, EconomyModule m) {
            super(plugin, m, "setcoins", "Set a player's coin balance (staff)", true);
        }
    }
}
