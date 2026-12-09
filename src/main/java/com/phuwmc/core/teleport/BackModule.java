package com.phuwmc.core.teleport;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.economy.EconomyModule;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /back (back.yml): back to where you last teleported from (/home, /spawn, /tp, /team tp...).
 * It costs coins (5 by default), so /back first shows the price and /back confirm starts a
 * stand-still countdown (the same one /team tp uses). Coins are taken only when the teleport
 * happens, and given back if it fails.
 */
public final class BackModule extends Module implements Listener {

    public static final String USE = "phuwmc.back";

    public record Settings(long cost, int countdown, double maxMove, long confirmMs) {
        static Settings from(Cfg c) {
            return new Settings(c.integer("cost", 0, 1_000_000), c.integer("countdown-seconds", 0, 60),
                    Math.max(0.1, c.user().getDouble("max-move", c.bundled().getDouble("max-move", 0.5))),
                    c.integer("confirm-seconds", 5, 600) * 1000L);
        }
    }

    /** "/back" was typed: the place it showed, until when /back confirm is accepted. */
    private record Pending(Teleports.BackPoint point, long until) {
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    public BackModule(PHUWMCCore plugin) {
        super(plugin, "back");
        this.file = new ConfigFile(plugin, "back.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        pending.clear();
    }

    public Settings settings() {
        return settings;
    }

    private TagResolver tags(Player viewer, Teleports.BackPoint b) {
        Settings s = settings;
        return TagResolver.resolver(EconomyModule.amountTag("cost", s.cost(), plugin.packLoaded(viewer)),
                Placeholder.unparsed("seconds", String.valueOf(s.countdown())),
                Placeholder.unparsed("world", b == null ? "-" : b.world()),
                Placeholder.unparsed("x", b == null ? "-" : String.valueOf((int) Math.floor(b.x()))),
                Placeholder.unparsed("y", b == null ? "-" : String.valueOf((int) Math.floor(b.y()))),
                Placeholder.unparsed("z", b == null ? "-" : String.valueOf((int) Math.floor(b.z()))));
    }

    private long balance(Player p) {
        EconomyModule eco = plugin.economy();
        Long b = eco == null ? null : eco.cachedBalance(p.getUniqueId());
        return b == null ? 0 : b;
    }

    private boolean paid() {
        return settings.cost() > 0 && plugin.isModuleEnabled("economy");
    }

    /** Free while the player stands in the AFK Pool (coming back from being AFK); otherwise the normal price. */
    private boolean charges(Player p) {
        return paid() && !plugin.inAfkPool(p);
    }

    /** /back: checks there is somewhere to go and that the player can pay, then asks to confirm. */
    void ask(Player p) {
        Teleports t = plugin.teleports();
        if (t.counting(p)) {
            plugin.messages().send(p, "back.already");
            return;
        }
        Teleports.BackPoint b = t.back(p);
        if (b == null) {
            plugin.messages().send(p, "back.none");
            return;
        }
        if (b.toLocation(plugin) == null) {
            plugin.messages().send(p, "back.world-missing", tags(p, b));
            return;
        }
        if (charges(p) && balance(p) < settings.cost()) {
            plugin.messages().send(p, "back.no-coins", tags(p, b), EconomyModule.amountTag("balance", balance(p), plugin.packLoaded(p)));
            return;
        }
        pending.put(p.getUniqueId(), new Pending(b, System.currentTimeMillis() + settings.confirmMs()));
        plugin.messages().send(p, charges(p) ? "back.confirm" : paid() ? "back.confirm-pool" : "back.confirm-free", tags(p, b),
                Placeholder.unparsed("confirm_seconds", String.valueOf(settings.confirmMs() / 1000)));
    }

    /** /back confirm: the countdown, then pay and go. */
    void confirm(Player p) {
        Teleports t = plugin.teleports();
        if (t.counting(p)) {
            plugin.messages().send(p, "back.already");
            return;
        }
        Pending pend = pending.remove(p.getUniqueId());
        if (pend == null || pend.until() < System.currentTimeMillis()) {
            plugin.messages().send(p, "back.no-pending");
            return;
        }
        Teleports.BackPoint b = t.back(p);
        if (b == null || !b.equals(pend.point())) {
            // They teleported somewhere else since /back: show the new place first.
            plugin.messages().send(p, "back.changed");
            return;
        }
        if (b.toLocation(plugin) == null) {
            plugin.messages().send(p, "back.world-missing", tags(p, b));
            return;
        }
        if (charges(p) && balance(p) < settings.cost()) {
            plugin.messages().send(p, "back.no-coins", tags(p, b), EconomyModule.amountTag("balance", balance(p), plugin.packLoaded(p)));
            return;
        }
        var mod = plugin.moderation();
        if (mod != null && mod.isFrozen(p)) {
            plugin.messages().send(p, "back.frozen");
            return;
        }
        Settings s = settings;
        plugin.messages().send(p, "back.started", tags(p, b));
        t.countdown(p, s.countdown(), s.maxMove(),
                sec -> plugin.messages().send(p, "back.countdown", tags(p, b), Placeholder.unparsed("seconds", String.valueOf(sec))),
                () -> b.toLocation(plugin) != null,
                () -> plugin.messages().send(p, "back.cancelled-destination", tags(p, b)),
                () -> plugin.messages().send(p, "back.cancelled-moved"),
                () -> go(p, b, charges(p)));
    }

    private void go(Player p, Teleports.BackPoint b, boolean charge) {
        long cost = charge ? settings.cost() : 0;
        plugin.teleports().paidTeleport(p, () -> b.toLocation(plugin), cost, "back", "/back", (result, balance) -> {
            if (!p.isOnline()) {
                return;
            }
            switch (result) {
                case DONE -> {
                    plugin.getLogger().info("[Back] " + p.getName() + " went back to " + b.world() + " " + (int) b.x() + " "
                            + (int) b.y() + " " + (int) b.z() + (balance >= 0 ? " for " + cost + " coin(s)." : "."));
                    plugin.messages().send(p, balance >= 0 ? "back.done-paid" : "back.done", tags(p, b),
                            EconomyModule.amountTag("balance", Math.max(0, balance), plugin.packLoaded(p)));
                }
                case NO_COINS -> plugin.messages().send(p, "back.no-coins", tags(p, b), EconomyModule.amountTag("balance", balance(p), plugin.packLoaded(p)));
                case NO_DESTINATION, LEFT -> plugin.messages().send(p, "back.cancelled-destination", tags(p, b));
                case FAILED -> plugin.messages().send(p, "back.failed", tags(p, b));
                case ERROR -> plugin.messages().send(p, "command-error");
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
    }

    // ---- /back ----------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, BackModule module) {
        return List.of(new BackCommand(plugin, module));
    }

    static final class BackCommand extends CoreCommand {
        private final BackModule m;

        BackCommand(PHUWMCCore plugin, BackModule module) {
            super(plugin, "back", "Go back to where you last teleported from", List.of(), "back", USE);
            this.m = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            if (args.length == 0) {
                m.ask(p);
            } else if (args[0].toLowerCase(Locale.ROOT).equals("confirm")) {
                m.confirm(p);
            } else {
                messages().send(p, "usage", Placeholder.unparsed("usage", "/back, then /back confirm"));
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? List.of("confirm") : List.of();
        }
    }
}
