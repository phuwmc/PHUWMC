package com.phuwmc.core.moderation;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Messages;
import com.phuwmc.core.moderation.Punishments.Entry;
import com.phuwmc.core.moderation.Punishments.Type;
import com.phuwmc.core.ranks.Rank;
import com.phuwmc.core.ranks.RankModule;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The one place moderation actions happen. The commands (/ban, /mute, ...) and the
 * /moderation menus both call these methods, so the rules (rank order, Mod limits,
 * not overriding a higher rank's decision), the history records and the staff
 * notifications are the same whichever way an action is taken.
 *
 * Every method checks everything again itself and tells the sender why when it refuses;
 * the returned future completes with the saved entry, or null if nothing was done.
 * Call from the main thread.
 */
public final class ModerationService {

    /** Where an action came from, saved in the history ("command" or "gui"). */
    public static final String VIA_COMMAND = "command", VIA_GUI = "gui";

    private final PHUWMCCore plugin;
    private final ModerationModule m;

    ModerationService(PHUWMCCore plugin, ModerationModule m) {
        this.plugin = plugin;
        this.m = m;
    }

    private Messages messages() {
        return plugin.messages();
    }

    private static CompletableFuture<Entry> none() {
        return CompletableFuture.completedFuture(null);
    }

    // ---- Checks the menus use to decide what to show ---------------------------------------

    /** Whether the sender may act on this player at all (rank order, not themselves). */
    public boolean mayAct(CommandSender sender, UUID target) {
        return m.outranks(sender, target);
    }

    /** The longest the sender may give for a ban, mute or freeze; {@link Durations#PERMANENT} = no limit. */
    public long limit(CommandSender sender, Type type) {
        return m.limitFor(sender, type);
    }

    /** Whether the sender may replace or lift this active punishment (Mods can't undo an Admin's). */
    public boolean mayOverride(CommandSender sender, Entry active) {
        return m.mayOverride(sender, active);
    }

    public Entry active(Type type, UUID id) {
        return m.active(type, id);
    }

    /** Every active ban, mute or freeze, newest first. */
    public List<Entry> allActive(Type type) {
        List<Entry> list = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Entry e : m.mapFor(type).values()) {
            if (e.activeAt(now)) {
                list.add(e);
            }
        }
        list.sort((a, b) -> Long.compare(b.created(), a.created()));
        return list;
    }

    public boolean isVanished(Player p) {
        return m.vanish.isVanished(p);
    }

    public Rank lowestRank() {
        return m.lowestRank();
    }

    // ---- Actions ------------------------------------------------------------------------

    /**
     * Ban, mute, freeze, warn or kick.
     *
     * @param requested how long: null = not given (limited staff get their limit, others permanent),
     *                  {@link Durations#PERMANENT} = permanent; ignored for warn and kick
     * @param reason    null or blank = the default reason
     */
    public CompletableFuture<Entry> punish(CommandSender sender, RankModule.Target target, Type type, Long requested,
                                           String reason, String via) {
        if (type == Type.BANISH) {
            throw new IllegalArgumentException("use banish()");
        }
        if (type == Type.KICK && plugin.getServer().getPlayer(target.uuid()) == null && !m.onAnotherServer(target.name())) {
            messages().send(sender, "player-not-online", Placeholder.unparsed("input", target.name()));
            return none();
        }
        if (!m.outranks(sender, target.uuid())) {
            messages().send(sender, sender instanceof Player p && p.getUniqueId().equals(target.uuid())
                    ? "moderation.not-yourself" : "moderation.outranked", Placeholder.unparsed("player", target.name()));
            return none();
        }
        Long duration = null; // null = permanent
        if (type.lasting()) {
            long limit = m.limitFor(sender, type);
            if (requested != null) {
                duration = requested == Durations.PERMANENT ? null : requested;
            } else if (limit != Durations.PERMANENT) {
                // Limited staff must say how long; default to their limit.
                duration = limit;
            }
            if (limit != Durations.PERMANENT && (duration == null || duration > limit)) {
                messages().send(sender, "moderation.over-limit", Placeholder.unparsed("type", type.id()),
                        Placeholder.unparsed("limit", Durations.formatShort(limit)));
                return none();
            }
            Entry existing = m.active(type, target.uuid());
            if (existing != null && !m.mayOverride(sender, existing)) {
                messages().send(sender, "moderation.cant-override", m.tags(existing));
                return none();
            }
        }
        String why = reason == null || reason.isBlank() ? m.settings().defaultReason() : reason.trim();
        long now = System.currentTimeMillis();
        Long expires = duration == null ? null : now + duration;
        UUID actorId = ModerationModule.actorId(sender);
        String actor = ModerationModule.actorName(sender);
        boolean online = plugin.getServer().getPlayer(target.uuid()) != null || m.onAnotherServer(target.name());
        CompletableFuture<Entry> saved = plugin.settle(sender, plugin.database().transaction(c -> {
            Entry e = Punishments.add(c, target.uuid(), target.name(), type, why, actorId, actor, now, expires);
            Punishments.setVia(c, e.id(), via);
            if (type == Type.WARN && !online) {
                Punishments.addPending(c, target.uuid(), "warn:" + e.id(), actor + "\n" + why, now);
            }
            return e;
        }));
        CompletableFuture<Entry> done = new CompletableFuture<>();
        saved.whenComplete((e, err) -> plugin.sync(() -> {
            if (err != null) {
                plugin.getLogger().warning("Could not save the " + type.id() + " of " + target.name() + ": " + err.getMessage());
                messages().send(sender, "storage-error");
                done.complete(null);
                return;
            }
            if (type.lasting()) {
                m.mapFor(type).put(e.uuid(), e);
            }
            m.applied(e);
            String key = "moderation.did-" + type.id() + (type.lasting() && e.permanent() ? "-permanent" : "");
            messages().send(sender, key, m.tags(e));
            m.notifyStaff("moderation.staff-" + type.id() + (type.lasting() && e.permanent() ? "-permanent" : ""), e,
                    sender instanceof Player p ? p : null);
            done.complete(e);
        }));
        return done;
    }

    /** Unban, unmute or unfreeze. @param reason optional, added to the history note */
    public CompletableFuture<Entry> lift(CommandSender sender, RankModule.Target target, Type type, String reason, String via) {
        Entry active = m.active(type, target.uuid());
        if (active == null) {
            messages().send(sender, "moderation.not-" + type.id(), Placeholder.unparsed("player", target.name()));
            return none();
        }
        if (!m.mayOverride(sender, active)) {
            messages().send(sender, "moderation.cant-override", m.tags(active));
            return none();
        }
        String actor = ModerationModule.actorName(sender);
        String note = "lifted" + (reason == null || reason.isBlank() ? "" : ": " + reason.trim())
                + (VIA_GUI.equals(via) ? " (menu)" : "");
        long now = System.currentTimeMillis();
        CompletableFuture<Entry> done = new CompletableFuture<>();
        plugin.settle(sender, plugin.database().transaction(c -> Punishments.end(c, target.uuid(), type, actor, note, now)))
                .whenComplete((ended, err) -> plugin.sync(() -> {
                    if (err != null) {
                        messages().send(sender, "storage-error");
                        done.complete(null);
                        return;
                    }
                    Entry e = ended != null ? ended : active;
                    m.lifted(e, false);
                    messages().send(sender, "moderation.lifted-" + type.id(), m.tags(e));
                    m.notifyStaff("moderation.staff-lifted-" + type.id(), new Entry(e.id(), e.uuid(), e.name(), e.type(),
                            note, null, actor, e.created(), e.expires(), now, actor, note), sender instanceof Player p ? p : null);
                    done.complete(e);
                }));
        return done;
    }

    /**
     * Banish: clear the inventory, reset the rank to the lowest one, record it and kick.
     * Callers must have confirmed with the sender first (/banish confirm, or the menu's two confirmations).
     */
    public CompletableFuture<Entry> banish(CommandSender sender, RankModule.Target target, String reason, String via) {
        if (!m.outranks(sender, target.uuid())) {
            messages().send(sender, "moderation.outranked", Placeholder.unparsed("player", target.name()));
            return none();
        }
        String why = reason == null || reason.isBlank() ? m.settings().defaultReason() : reason.trim();
        Rank lowest = m.lowestRank();
        var ranks = plugin.ranks();
        if (lowest != null && ranks != null && ranks.isEnabled()) {
            // Through the rank system, so chat, tab and nametags update and the change is saved as usual.
            ranks.setRank(target, lowest);
        }
        Player online = plugin.getServer().getPlayer(target.uuid());
        String actor = ModerationModule.actorName(sender);
        UUID actorId = ModerationModule.actorId(sender);
        long now = System.currentTimeMillis();
        if (online != null) {
            m.clearInventory(online);
        }
        CompletableFuture<Entry> done = new CompletableFuture<>();
        plugin.settle(sender, plugin.database().transaction(c -> {
            Entry e = Punishments.add(c, target.uuid(), target.name(), Type.BANISH, why, actorId, actor, now, null);
            Punishments.setVia(c, e.id(), via);
            if (online == null) {
                Punishments.addPending(c, target.uuid(), "banish", actor, now);
            }
            return e;
        })).whenComplete((e, err) -> plugin.sync(() -> {
            if (err != null) {
                messages().send(sender, "storage-error");
                done.complete(null);
                return;
            }
            Player still = plugin.getServer().getPlayer(target.uuid());
            boolean elsewhere = still == null && m.onAnotherServer(target.name());
            if (still != null) {
                plugin.kick(still, m.screen(m.settings().banishScreen(), e));
            } else if (elsewhere) {
                // They are on another server of the network: it clears their inventory and removes them.
                m.tellNetwork("apply", e);
            }
            messages().send(sender, online != null || elsewhere ? "moderation.did-banish" : "moderation.did-banish-offline", m.tags(e),
                    Placeholder.parsed("rank", lowest == null ? "(ranks are off)" : lowest.styledName()));
            m.notifyStaff("moderation.staff-banish", e, sender instanceof Player pl ? pl : null);
            done.complete(e);
        }));
        return done;
    }

    /** Turns vanish on or off for a player and tells them and the staff who can see it. @return the new state */
    public boolean toggleVanish(Player p) {
        boolean on = !m.vanish.isVanished(p);
        m.vanish.set(p, on);
        messages().send(p, on ? "moderation.vanished" : "moderation.unvanished");
        for (Player staff : plugin.getServer().getOnlinePlayers()) {
            if (staff != p && staff.hasPermission(Vanish.SEE)) {
                messages().send(staff, on ? "moderation.staff-vanished" : "moderation.staff-unvanished",
                        Placeholder.unparsed("player", p.getName()));
            }
        }
        plugin.getLogger().info("[Moderation] " + p.getName() + " turned vanish " + (on ? "on" : "off") + ".");
        return on;
    }
}
