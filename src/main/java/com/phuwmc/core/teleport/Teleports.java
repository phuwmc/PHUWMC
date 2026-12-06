package com.phuwmc.core.teleport;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.economy.CoinLedger;
import com.phuwmc.core.economy.EconomyModule;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * Teleporting shared by every feature, so they behave the same:
 * <ul>
 *   <li><b>Countdowns:</b> "don't move for N seconds", cancelled if the player moves or the
 *       destination goes away (/team tp, /back, /home).</li>
 *   <li><b>Paid teleports:</b> the coins are taken only when the teleport really happens, and
 *       given back if it fails after paying.</li>
 *   <li><b>/back:</b> where each player last teleported from (saved on the player, so it
 *       survives restarts). Teleports PHUWMC does for other reasons (joining at spawn, the void,
 *       freezing) are not remembered.</li>
 * </ul>
 */
public final class Teleports implements Listener {

    /** How a paid teleport ended. */
    public enum Result { DONE, NO_COINS, NO_DESTINATION, FAILED, LEFT, ERROR }

    private final class Countdown {
        final Location start;
        final double maxMove;
        int ticksLeft;
        final IntConsumer onSecond;
        final Supplier<Boolean> stillValid;
        final Runnable onInvalid, onMoved, onDone;

        Countdown(Location start, int seconds, double maxMove, IntConsumer onSecond, Supplier<Boolean> stillValid,
                  Runnable onInvalid, Runnable onMoved, Runnable onDone) {
            this.start = start;
            this.ticksLeft = seconds * 20;
            this.maxMove = maxMove;
            this.onSecond = onSecond;
            this.stillValid = stillValid;
            this.onInvalid = onInvalid;
            this.onMoved = onMoved;
            this.onDone = onDone;
        }
    }

    private final PHUWMCCore plugin;
    private final NamespacedKey backKey;
    /** Player -> until when (ms) their next teleport isn't remembered for /back. */
    private final Map<UUID, Long> notForBack = new ConcurrentHashMap<>();
    private final Map<UUID, Countdown> countdowns = new HashMap<>();

    public Teleports(PHUWMCCore plugin) {
        this.plugin = plugin;
        this.backKey = new NamespacedKey(plugin, "back_location");
    }

    public void start() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    // ---- /back --------------------------------------------------------------------------

    /** The next teleport of this player (within 5 seconds) is not one to go back from. */
    public void notForBack(Player p) {
        notForBack.put(p.getUniqueId(), System.currentTimeMillis() + 5000);
    }

    /** Where a player last teleported from: world name and position, or null. */
    public record BackPoint(String world, double x, double y, double z, float yaw, float pitch) {
        /** The location, or null if that world isn't loaded. */
        public Location toLocation(PHUWMCCore plugin) {
            World w = plugin.getServer().getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }

        String encode() {
            return world + ";" + x + ";" + y + ";" + z + ";" + yaw + ";" + pitch;
        }

        static BackPoint decode(String s) {
            String[] p = s == null ? new String[0] : s.split(";");
            if (p.length != 6) {
                return null;
            }
            try {
                return new BackPoint(p[0], Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]),
                        Float.parseFloat(p[4]), Float.parseFloat(p[5]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    public BackPoint back(Player p) {
        return BackPoint.decode(p.getPersistentDataContainer().get(backKey, PersistentDataType.STRING));
    }

    public void clearBack(Player p) {
        p.getPersistentDataContainer().remove(backKey);
    }

    /** Remembers where players teleport from (commands and plugins: /home, /spawn, /tp, /team tp, /back...). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onTeleport(PlayerTeleportEvent event) {
        Player p = event.getPlayer();
        Long until = notForBack.remove(p.getUniqueId());
        if (event.isCancelled() || (until != null && until >= System.currentTimeMillis())) {
            return;
        }
        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        if (cause != PlayerTeleportEvent.TeleportCause.COMMAND && cause != PlayerTeleportEvent.TeleportCause.PLUGIN) {
            return; // ender pearls, portals, spectating... aren't "teleporting somewhere"
        }
        Location from = event.getFrom(), to = event.getTo();
        if (from.getWorld() == null || (to.getWorld() != null && from.getWorld().equals(to.getWorld()) && from.distanceSquared(to) < 4)) {
            return; // a nudge, not a trip
        }
        p.getPersistentDataContainer().set(backKey, PersistentDataType.STRING, new BackPoint(from.getWorld().getName(),
                from.getX(), from.getY(), from.getZ(), from.getYaw(), from.getPitch()).encode());
    }

    // ---- Countdowns ---------------------------------------------------------------------

    /**
     * Starts "stand still for {@code seconds}". {@code onSecond} gets the seconds left (each second),
     * {@code stillValid} is asked every tick (false = cancel with {@code onInvalid}), moving more than
     * {@code maxMove} blocks cancels with {@code onMoved}, and {@code onDone} runs at the end.
     * Replaces a countdown the player already had (without telling it).
     *
     * @return false if seconds is 0 (then onDone ran straight away)
     */
    public boolean countdown(Player p, int seconds, double maxMove, IntConsumer onSecond, Supplier<Boolean> stillValid,
                             Runnable onInvalid, Runnable onMoved, Runnable onDone) {
        if (seconds <= 0) {
            countdowns.remove(p.getUniqueId());
            onDone.run();
            return false;
        }
        countdowns.put(p.getUniqueId(), new Countdown(p.getLocation(), seconds, maxMove, onSecond, stillValid, onInvalid, onMoved, onDone));
        return true;
    }

    public boolean counting(Player p) {
        return countdowns.containsKey(p.getUniqueId());
    }

    public void cancel(UUID player) {
        countdowns.remove(player);
    }

    private void tick() {
        if (countdowns.isEmpty()) {
            return;
        }
        for (Iterator<Map.Entry<UUID, Countdown>> it = countdowns.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            Player p = plugin.getServer().getPlayer(e.getKey());
            Countdown c = e.getValue();
            if (p == null) {
                it.remove();
                continue;
            }
            try {
                if (!Boolean.TRUE.equals(c.stillValid.get())) {
                    it.remove();
                    c.onInvalid.run();
                    continue;
                }
                Location now = p.getLocation();
                if (!now.getWorld().equals(c.start.getWorld()) || now.distanceSquared(c.start) > c.maxMove * c.maxMove) {
                    it.remove();
                    c.onMoved.run();
                    continue;
                }
                if (c.ticksLeft % 20 == 0 && c.ticksLeft > 0) {
                    c.onSecond.accept(c.ticksLeft / 20);
                }
                if (c.ticksLeft-- <= 0) {
                    it.remove();
                    c.onDone.run();
                }
            } catch (RuntimeException ex) {
                it.remove();
                plugin.getLogger().warning("A teleport countdown for " + p.getName() + " failed: " + ex);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        countdowns.remove(event.getPlayer().getUniqueId());
        notForBack.remove(event.getPlayer().getUniqueId());
    }

    // ---- Staff /tp -----------------------------------------------------------------------

    /** Whether a player may use Minecraft's /tp (the same permission the command itself checks). */
    public boolean mayUseStaffTp(Player p) {
        org.bukkit.command.Command c = plugin.getServer().getCommandMap().getKnownCommands().get("minecraft:tp");
        if (c == null) {
            c = plugin.getServer().getCommandMap().getKnownCommands().get("minecraft:teleport");
        }
        return c != null && c.testPermissionSilent(p);
    }

    /**
     * Staff teleport to a player: runs Minecraft's own /tp as the staff member (no countdown, no cost),
     * so it is exactly /tp with its permission check. Returns false if it couldn't run.
     */
    public boolean staffTeleport(Player staff, Player target) {
        if (!mayUseStaffTp(staff) || !target.isOnline()) {
            return false;
        }
        return staff.performCommand("minecraft:tp " + target.getName());
    }

    // ---- Paid teleports -----------------------------------------------------------------

    /**
     * Takes {@code cost} coins, then teleports to {@code destination} (asked at that moment).
     * Coins are given back if the destination is gone, the player left, or the teleport fails.
     * {@code done} gets the result and the balance after (or -1), on the main thread.
     */
    public void paidTeleport(Player p, Supplier<Location> destination, long cost, String kind, String note,
                             BiConsumer<Result, Long> done) {
        UUID id = p.getUniqueId();
        boolean free = cost <= 0 || !plugin.isModuleEnabled("economy");
        CompletableFuture<Long> charge = free ? CompletableFuture.completedFuture(-1L)
                : plugin.database().transaction(c -> CoinLedger.spend(c, id, cost, kind, note));
        charge.whenComplete((balance, e) -> plugin.sync(() -> {
            if (e != null) {
                Throwable cause = e instanceof java.util.concurrent.CompletionException && e.getCause() != null ? e.getCause() : e;
                if (cause instanceof CoinLedger.CoinException) {
                    done.accept(Result.NO_COINS, -1L);
                } else {
                    plugin.getLogger().warning("Could not charge " + p.getName() + " for a teleport (" + kind + "): " + cause.getMessage());
                    done.accept(Result.ERROR, -1L);
                }
                return;
            }
            boolean charged = balance >= 0;
            EconomyModule eco = plugin.economy();
            if (charged && eco != null) {
                eco.cached(id, balance);
            }
            Location to = p.isOnline() ? destination.get() : null;
            if (!p.isOnline() || to == null) {
                refund(id, charged ? cost : 0, kind, p.isOnline() ? "the destination is gone" : "the player left");
                done.accept(p.isOnline() ? Result.NO_DESTINATION : Result.LEFT, charged ? balance + cost : -1L);
                return;
            }
            p.teleportAsync(to, PlayerTeleportEvent.TeleportCause.COMMAND).whenComplete((ok, err) -> plugin.sync(() -> {
                if (Boolean.TRUE.equals(ok)) {
                    done.accept(Result.DONE, charged ? balance : -1L);
                } else {
                    refund(id, charged ? cost : 0, kind, "the teleport was blocked");
                    done.accept(Result.FAILED, charged ? balance + cost : -1L);
                }
            }));
        }));
    }

    /** Gives coins back after a paid teleport didn't happen. */
    public void refund(UUID id, long amount, String kind, String why) {
        if (amount <= 0) {
            return;
        }
        EconomyModule eco = plugin.economy();
        long max = eco != null ? eco.settings().maxBalance() : Long.MAX_VALUE;
        plugin.database().transaction(c -> CoinLedger.give(c, id, amount, max, "refund", "CONSOLE",
                        kind.toLowerCase(Locale.ROOT) + " refund: " + why))
                .whenComplete((b, e) -> plugin.sync(() -> {
                    if (e == null && eco != null) {
                        eco.cached(id, b);
                    }
                }));
    }
}
