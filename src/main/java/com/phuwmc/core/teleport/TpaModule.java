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
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Teleport requests (tpa.yml): /tpa &lt;player&gt; asks to go to them, /tpahere &lt;player&gt; asks them
 * to come to you; the other player answers with /tpaccept or /tpdeny (or clicks). The one who
 * moves stands still for a countdown (the same one /team tp and /back use) and pays the cost if
 * there is one, only when it happens. /tptoggle stops requests reaching you. /back works after.
 */
public final class TpaModule extends Module implements Listener {

    public static final String USE = "phuwmc.tpa";

    public record Settings(long expireMs, long cooldownMs, int countdown, double maxMove, long cost,
                           java.util.List<com.phuwmc.core.core.Sounds.Entry> requestSound) {
        static Settings from(Cfg c) {
            return new Settings(c.integer("expire-seconds", 10, 600) * 1000L, c.integer("cooldown-seconds", 0, 600) * 1000L,
                    c.integer("countdown-seconds", 0, 60),
                    Math.max(0.1, c.user().getDouble("max-move", c.bundled().getDouble("max-move", 0.5))),
                    c.integer("cost", 0, 1_000_000), com.phuwmc.core.core.Sounds.parse(c, "request-sound"));
        }
    }

    /** A request: {@code from} asked {@code to}. With here, {@code to} goes to {@code from}; otherwise the other way. */
    record Request(UUID from, UUID to, boolean here, long expires) {
        UUID mover() {
            return here ? to : from;
        }

        UUID destination() {
            return here ? from : to;
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final NamespacedKey toggleKey;
    /** Requests waiting, by the player who must answer, then by who asked (newest last). */
    private final Map<UUID, LinkedHashMap<UUID, Request>> incoming = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastSent = new ConcurrentHashMap<>();

    public TpaModule(PHUWMCCore plugin) {
        super(plugin, "tpa");
        this.file = new ConfigFile(plugin, "tpa.yml");
        this.toggleKey = new NamespacedKey(plugin, "tpa_off");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        repeat(this::expire, 20, 20);
        plugin.toggles().register("tpa", this::accepting, (p, on) -> {
            if (on) {
                p.getPersistentDataContainer().remove(toggleKey);
            } else {
                p.getPersistentDataContainer().set(toggleKey, PersistentDataType.BYTE, (byte) 1);
            }
        });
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
        plugin.toggles().unregister("tpa");
        incoming.clear();
        lastSent.clear();
    }

    public Settings settings() {
        return settings;
    }

    private TagResolver tags(Player viewer, String player) {
        Settings s = settings;
        return TagResolver.resolver(Placeholder.unparsed("player", player),
                EconomyModule.amountTag("cost", s.cost(), plugin.packLoaded(viewer)),
                Placeholder.unparsed("seconds", String.valueOf(s.countdown())),
                Placeholder.unparsed("expire", String.valueOf(s.expireMs() / 1000)));
    }

    private boolean accepting(Player p) {
        return !p.getPersistentDataContainer().has(toggleKey, PersistentDataType.BYTE);
    }

    private void expire() {
        long now = System.currentTimeMillis();
        for (var byTarget : incoming.entrySet()) {
            for (Iterator<Request> it = byTarget.getValue().values().iterator(); it.hasNext(); ) {
                Request r = it.next();
                if (r.expires() < now) {
                    it.remove();
                    Player from = plugin.getServer().getPlayer(r.from());
                    Player to = plugin.getServer().getPlayer(r.to());
                    if (from != null) {
                        plugin.messages().send(from, "tpa.expired-sender", tags(from, to == null ? "?" : to.getName()));
                    }
                }
            }
        }
    }

    // ---- Asking ---------------------------------------------------------------------------

    void request(Player from, String name, boolean here) {
        Settings s = settings;
        Player to = plugin.findVisiblePlayer(from, name);
        if (to == null) {
            plugin.messages().send(from, "player-not-online", Placeholder.unparsed("input", name));
            return;
        }
        if (to.equals(from)) {
            plugin.messages().send(from, "tpa.self");
            return;
        }
        if (!accepting(to) && !from.hasPermission("phuwmc.tpa.bypass")) {
            plugin.messages().send(from, "tpa.blocked", tags(from, to.getName()));
            return;
        }
        var mod = plugin.moderation();
        if (mod != null && (mod.isFrozen(from) || mod.isFrozen(to))) {
            plugin.messages().send(from, "tpa.frozen");
            return;
        }
        Long last = lastSent.get(from.getUniqueId());
        long now = System.currentTimeMillis();
        if (last != null && now - last < s.cooldownMs()) {
            plugin.messages().send(from, "tpa.cooldown", Placeholder.unparsed("left", String.valueOf((s.cooldownMs() - (now - last) + 999) / 1000)));
            return;
        }
        Request r = new Request(from.getUniqueId(), to.getUniqueId(), here, now + s.expireMs());
        var map = incoming.computeIfAbsent(to.getUniqueId(), k -> new LinkedHashMap<>());
        map.remove(from.getUniqueId());
        map.put(from.getUniqueId(), r);
        lastSent.put(from.getUniqueId(), now);
        plugin.messages().send(from, here ? "tpa.sent-here" : "tpa.sent", tags(from, to.getName()));
        // The name also goes into the [Accept]/[Deny] click commands (Messages.literal must be passed on its own).
        plugin.messages().send(to, here ? "tpa.received-here" : "tpa.received", tags(to, from.getName()),
                com.phuwmc.core.core.Messages.literal("player", from.getName()));
        com.phuwmc.core.core.Sounds.play(to, s.requestSound());
    }

    /** The request to answer: from that player, or the newest. */
    private Request take(Player to, String fromName) {
        var map = incoming.get(to.getUniqueId());
        if (map == null || map.isEmpty()) {
            return null;
        }
        long now = System.currentTimeMillis();
        map.values().removeIf(r -> r.expires() < now);
        Request r = null;
        if (fromName == null) {
            for (Request x : map.values()) {
                r = x; // the newest is last
            }
        } else {
            Player from = plugin.getServer().getPlayerExact(fromName);
            r = from == null ? null : map.get(from.getUniqueId());
        }
        if (r != null) {
            map.remove(r.from());
        }
        return r;
    }

    void accept(Player to, String fromName) {
        Request r = take(to, fromName);
        if (r == null) {
            plugin.messages().send(to, "tpa.nothing");
            return;
        }
        Player from = plugin.getServer().getPlayer(r.from());
        if (from == null) {
            plugin.messages().send(to, "tpa.left");
            return;
        }
        Player mover = plugin.getServer().getPlayer(r.mover());
        Player dest = plugin.getServer().getPlayer(r.destination());
        Teleports t = plugin.teleports();
        if (t.counting(mover)) {
            plugin.messages().send(to, "tpa.busy", tags(to, mover.getName()));
            return;
        }
        var mod = plugin.moderation();
        if (mod != null && (mod.isFrozen(mover) || mod.isFrozen(dest))) {
            plugin.messages().send(to, "tpa.frozen");
            return;
        }
        plugin.messages().send(to, "tpa.accepted", tags(to, from.getName()));
        plugin.messages().send(from, "tpa.accepted-sender", tags(from, to.getName()));
        Settings s = settings;
        UUID destId = dest.getUniqueId();
        String destName = dest.getName();
        plugin.messages().send(mover, "tpa.started", tags(mover, destName));
        t.countdown(mover, s.countdown(), s.maxMove(),
                sec -> plugin.messages().send(mover, "tpa.countdown", tags(mover, destName), Placeholder.unparsed("seconds", String.valueOf(sec))),
                () -> plugin.getServer().getPlayer(destId) != null,
                () -> plugin.messages().send(mover, "tpa.cancelled-left", tags(mover, destName)),
                () -> {
                    plugin.messages().send(mover, "tpa.cancelled-moved");
                    Player d = plugin.getServer().getPlayer(destId);
                    if (d != null) {
                        plugin.messages().send(d, "tpa.cancelled-moved-other", tags(d, mover.getName()));
                    }
                },
                () -> go(mover, destId, destName));
    }

    private void go(Player mover, UUID destId, String destName) {
        long cost = plugin.isModuleEnabled("economy") ? settings.cost() : 0;
        plugin.teleports().paidTeleport(mover, () -> {
            Player d = plugin.getServer().getPlayer(destId);
            return d == null ? null : d.getLocation();
        }, cost, "tpa", "/tpa " + destName, (result, balance) -> {
            if (!mover.isOnline()) {
                return;
            }
            switch (result) {
                case DONE -> {
                    plugin.getLogger().info("[TPA] " + mover.getName() + " teleported to " + destName + ".");
                    plugin.messages().send(mover, balance >= 0 ? "tpa.done-paid" : "tpa.done", tags(mover, destName),
                            EconomyModule.amountTag("balance", Math.max(0, balance), plugin.packLoaded(mover)));
                }
                case NO_COINS -> plugin.messages().send(mover, "tpa.no-coins", tags(mover, destName));
                case NO_DESTINATION, LEFT -> plugin.messages().send(mover, "tpa.cancelled-left", tags(mover, destName));
                case FAILED -> plugin.messages().send(mover, "tpa.failed", tags(mover, destName));
                case ERROR -> plugin.messages().send(mover, "command-error");
            }
        });
    }

    void deny(Player to, String fromName) {
        Request r = take(to, fromName);
        if (r == null) {
            plugin.messages().send(to, "tpa.nothing");
            return;
        }
        Player from = plugin.getServer().getPlayer(r.from());
        String name = from == null ? "?" : from.getName();
        plugin.messages().send(to, "tpa.denied", tags(to, name));
        if (from != null) {
            plugin.messages().send(from, "tpa.denied-sender", tags(from, to.getName()));
        }
    }

    void cancel(Player from) {
        boolean any = false;
        for (var map : incoming.values()) {
            if (map.remove(from.getUniqueId()) != null) {
                any = true;
            }
        }
        plugin.messages().send(from, any ? "tpa.cancelled" : "tpa.nothing-sent");
    }

    void toggle(Player p) {
        boolean nowOff = accepting(p);
        if (nowOff) {
            p.getPersistentDataContainer().set(toggleKey, PersistentDataType.BYTE, (byte) 1);
        } else {
            p.getPersistentDataContainer().remove(toggleKey);
        }
        plugin.messages().send(p, nowOff ? "tpa.toggled-off" : "tpa.toggled-on");
    }

    List<String> requesters(Player to) {
        List<String> out = new ArrayList<>();
        var map = incoming.get(to.getUniqueId());
        if (map != null) {
            for (UUID id : map.keySet()) {
                Player p = plugin.getServer().getPlayer(id);
                if (p != null) {
                    out.add(p.getName());
                }
            }
        }
        return out;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        incoming.remove(id);
        incoming.values().forEach(m -> m.remove(id));
    }

    // ---- Commands ---------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, TpaModule module) {
        return List.of(new TpaCommand(plugin, module, "tpa", false), new TpaCommand(plugin, module, "tpahere", true),
                new AnswerCommand(plugin, module, "tpaccept", List.of("tpyes"), true),
                new AnswerCommand(plugin, module, "tpdeny", List.of("tpno"), false),
                new SimpleCommand(plugin, module, "tpacancel", "Cancel your teleport requests", p -> module.cancel(p)),
                new SimpleCommand(plugin, module, "tptoggle", "Turn teleport requests to you on or off", p -> module.toggle(p)));
    }

    static final class TpaCommand extends CoreCommand {
        private final TpaModule m;
        private final boolean here;

        TpaCommand(PHUWMCCore plugin, TpaModule module, String name, boolean here) {
            super(plugin, name, here ? "Ask a player to teleport to you" : "Ask to teleport to a player", List.of(), "tpa", USE);
            this.m = module;
            this.here = here;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            if (args.length != 1) {
                messages().send(p, "usage", Placeholder.unparsed("usage", "/" + name() + " <player>"));
                return;
            }
            m.request(p, args[0], here);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? visiblePlayers(sender) : List.of();
        }
    }

    static final class AnswerCommand extends CoreCommand {
        private final TpaModule m;
        private final boolean accept;

        AnswerCommand(PHUWMCCore plugin, TpaModule module, String name, List<String> aliases, boolean accept) {
            super(plugin, name, accept ? "Accept a teleport request" : "Deny a teleport request", aliases, "tpa", USE);
            this.m = module;
            this.accept = accept;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            String from = args.length >= 1 ? args[0] : null;
            if (accept) {
                m.accept(p, from);
            } else {
                m.deny(p, from);
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 && sender instanceof Player p ? m.requesters(p) : List.of();
        }
    }

    static final class SimpleCommand extends CoreCommand {
        private final java.util.function.Consumer<Player> action;

        SimpleCommand(PHUWMCCore plugin, TpaModule module, String name, String description, java.util.function.Consumer<Player> action) {
            super(plugin, name, description, List.of(), "tpa", USE);
            this.action = action;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p != null) {
                action.accept(p);
            }
        }
    }
}
