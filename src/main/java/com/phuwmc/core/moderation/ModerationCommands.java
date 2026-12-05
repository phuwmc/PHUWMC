package com.phuwmc.core.moderation;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.moderation.Punishments.Entry;
import com.phuwmc.core.moderation.Punishments.Type;
import com.phuwmc.core.ranks.Rank;
import com.phuwmc.core.ranks.RankModule;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** /ban /mute /freeze /warn /kick /banish /unban /unmute /unfreeze /history /vanish */
public final class ModerationCommands {

    private ModerationCommands() {
    }

    public static List<CoreCommand> all(PHUWMCCore plugin, ModerationModule m) {
        return List.of(
                new Punish(plugin, m, "ban", Type.BAN, "phuwmc.ban", "Ban a player (for a time or permanently)", List.of("tempban")),
                new Punish(plugin, m, "mute", Type.MUTE, "phuwmc.mute", "Stop a player chatting and messaging", List.of("tempmute")),
                new Punish(plugin, m, "freeze", Type.FREEZE, "phuwmc.freeze", "Freeze a player at spawn", List.of()),
                new Punish(plugin, m, "warn", Type.WARN, "phuwmc.warn", "Give a player a formal warning", List.of()),
                new Punish(plugin, m, "kick", Type.KICK, "phuwmc.kick", "Disconnect a player", List.of()),
                new Lift(plugin, m, "unban", Type.BAN, "phuwmc.unban", List.of("pardon")),
                new Lift(plugin, m, "unmute", Type.MUTE, "phuwmc.unmute", List.of()),
                new Lift(plugin, m, "unfreeze", Type.FREEZE, "phuwmc.unfreeze", List.of()),
                new Banish(plugin, m),
                new History(plugin, m),
                new VanishCommand(plugin, m),
                new ModerationGui.Command(plugin, m.gui()));
    }

    static String usage(Type type) {
        return switch (type) {
            case BAN, MUTE, FREEZE -> "/" + type.id() + " <player> [time] [reason]   time: 1h, 2d, 1w2d, 1m, 1y, 30min, perm";
            default -> "/" + type.id() + " <player> [reason]";
        };
    }

    /** /ban, /mute, /freeze, /warn, /kick */
    static final class Punish extends CoreCommand {
        private final ModerationModule m;
        private final Type type;

        Punish(PHUWMCCore plugin, ModerationModule m, String name, Type type, String node, String description, List<String> aliases) {
            super(plugin, name, description, aliases, "moderation", node);
            this.m = m;
            this.type = type;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length == 0) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", usage(type)));
                return;
            }
            RankModule.Target target;
            if (type == Type.KICK) {
                Player p = plugin.findVisiblePlayer(sender, args[0]);
                if (p == null) {
                    messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[0]));
                    return;
                }
                target = new RankModule.Target(p.getUniqueId(), p.getName());
            } else {
                target = plugin.resolveKnown(args[0]);
                if (target == null) {
                    messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                    return;
                }
            }
            int reasonFrom = 1;
            Long requested = null; // not given
            if (type.lasting() && args.length > 1) {
                Long parsed = Durations.parse(args[1]);
                if (parsed != null) {
                    reasonFrom = 2;
                    requested = parsed;
                }
            }
            String reason = args.length > reasonFrom ? joinFrom(args, reasonFrom) : null;
            m.service().punish(sender, target, type, requested, reason, ModerationService.VIA_COMMAND);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                return plugin.knownNames(sender, type != Type.KICK);
            }
            if (args.length == 2 && type.lasting()) {
                List<String> out = new ArrayList<>(List.of("1h", "12h", "1d"));
                if (sender.hasPermission(ModerationModule.UNLIMITED)) {
                    out.addAll(List.of("1w", "1m", "1y", "perm"));
                }
                return out;
            }
            return List.of();
        }
    }

    /** /unban, /unmute, /unfreeze */
    static final class Lift extends CoreCommand {
        private final ModerationModule m;
        private final Type type;

        Lift(PHUWMCCore plugin, ModerationModule m, String name, Type type, String node, List<String> aliases) {
            super(plugin, name, "Lift a " + type.id(), aliases, "moderation", node);
            this.m = m;
            this.type = type;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length == 0) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/" + name() + " <player> [reason]"));
                return;
            }
            RankModule.Target target = plugin.resolveKnown(args[0]);
            if (target == null) {
                messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                return;
            }
            m.service().lift(sender, target, type, args.length > 1 ? joinFrom(args, 1) : null, ModerationService.VIA_COMMAND);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length != 1) {
                return List.of();
            }
            List<String> names = new ArrayList<>();
            m.mapFor(type).values().forEach(e -> names.add(e.name()));
            return names;
        }
    }

    /** /banish <player> [reason], then /banish confirm */
    static final class Banish extends CoreCommand {
        private record Pending(RankModule.Target target, String reason, long until) {
        }

        private final ModerationModule m;
        private final Map<String, Pending> pending = new ConcurrentHashMap<>();

        Banish(PHUWMCCore plugin, ModerationModule m) {
            super(plugin, "banish", "Clear a player's inventory, reset their rank and kick them", List.of(), "moderation", "phuwmc.banish");
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            String key = sender instanceof Player p ? p.getUniqueId().toString() : "console";
            if (args.length == 0) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/banish <player> [reason], then /banish confirm"));
                return;
            }
            if (args[0].equalsIgnoreCase("cancel")) {
                messages().send(sender, pending.remove(key) != null ? "moderation.banish-cancelled" : "moderation.banish-nothing");
                return;
            }
            if (args[0].equalsIgnoreCase("confirm")) {
                Pending p = pending.remove(key);
                if (p == null || p.until() < System.currentTimeMillis()) {
                    messages().send(sender, "moderation.banish-nothing");
                    return;
                }
                execute(sender, p);
                return;
            }
            RankModule.Target target = plugin.resolveKnown(args[0]);
            if (target == null) {
                messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                return;
            }
            if (!m.outranks(sender, target.uuid())) {
                messages().send(sender, "moderation.outranked", Placeholder.unparsed("player", target.name()));
                return;
            }
            String reason = args.length > 1 ? joinFrom(args, 1) : m.settings().defaultReason();
            int seconds = m.settings().banishConfirmSeconds();
            pending.put(key, new Pending(target, reason, System.currentTimeMillis() + seconds * 1000L));
            Rank lowest = m.lowestRank();
            messages().send(sender, "moderation.banish-confirm", Placeholder.unparsed("player", target.name()),
                    Placeholder.unparsed("rank", lowest == null ? "the lowest rank" : lowest.displayName()),
                    Placeholder.unparsed("seconds", String.valueOf(seconds)));
        }

        private void execute(CommandSender sender, Pending p) {
            m.service().banish(sender, p.target(), p.reason(), ModerationService.VIA_COMMAND);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length != 1) {
                return List.of();
            }
            List<String> names = plugin.knownNames(sender, true);
            names.add("confirm");
            names.add("cancel");
            return names;
        }
    }

    /** /history <player> [page] */
    static final class History extends CoreCommand {
        private static final int PAGE = 8;
        private final ModerationModule m;

        History(PHUWMCCore plugin, ModerationModule m) {
            super(plugin, "history", "Every punishment a player has had", List.of("modlog"), "moderation", "phuwmc.history");
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length == 0) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/history <player> [page]"));
                return;
            }
            RankModule.Target target = plugin.resolveKnown(args[0]);
            if (target == null) {
                messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                return;
            }
            int page = 1;
            if (args.length > 1) {
                try {
                    page = Math.max(1, Integer.parseInt(args[1]));
                } catch (NumberFormatException e) {
                    messages().send(sender, "usage", Placeholder.unparsed("usage", "/history <player> [page]"));
                    return;
                }
            }
            int offset = (page - 1) * PAGE;
            int shown = page;
            UUID id = target.uuid();
            plugin.settle(sender, plugin.database().query(c -> new Object[]{Punishments.history(c, id, offset, PAGE), Punishments.counts(c, id)}))
                    .whenComplete((r, err) -> plugin.sync(() -> {
                        if (err != null) {
                            messages().send(sender, "storage-error");
                            return;
                        }
                        @SuppressWarnings("unchecked")
                        List<Entry> list = (List<Entry>) r[0];
                        int[] n = (int[]) r[1];
                        int total = n[n.length - 1];
                        int pages = Math.max(1, (total + PAGE - 1) / PAGE);
                        messages().send(sender, "moderation.history-header", Placeholder.unparsed("player", target.name()),
                                Placeholder.unparsed("total", String.valueOf(total)),
                                Placeholder.unparsed("bans", String.valueOf(n[Type.BAN.ordinal()])),
                                Placeholder.unparsed("mutes", String.valueOf(n[Type.MUTE.ordinal()])),
                                Placeholder.unparsed("warns", String.valueOf(n[Type.WARN.ordinal()])),
                                Placeholder.unparsed("kicks", String.valueOf(n[Type.KICK.ordinal()])),
                                Placeholder.unparsed("freezes", String.valueOf(n[Type.FREEZE.ordinal()])),
                                Placeholder.unparsed("banishes", String.valueOf(n[Type.BANISH.ordinal()])),
                                Placeholder.unparsed("page", String.valueOf(shown)), Placeholder.unparsed("pages", String.valueOf(pages)));
                        if (list.isEmpty()) {
                            messages().send(sender, "moderation.history-empty");
                            return;
                        }
                        long now = System.currentTimeMillis();
                        for (Entry e : list) {
                            String status;
                            if (!e.type().lasting()) {
                                status = "";
                            } else if (e.activeAt(now)) {
                                status = messages().raw("moderation.status-active")
                                        .replace("<remaining>", e.expires() == null ? "permanent" : Durations.format(e.expires() - now) + " left");
                            } else if (e.ended() == null || "expired".equals(e.endNote())) {
                                status = messages().raw("moderation.status-expired");
                            } else if ("replaced".equals(e.endNote())) {
                                status = messages().raw("moderation.status-replaced");
                            } else {
                                status = messages().raw("moderation.status-lifted")
                                        .replace("<by>", Text.escape(e.endedBy() == null ? "?" : e.endedBy()))
                                        .replace("<note>", Text.escape(e.endNote() == null ? "" : e.endNote()));
                            }
                            sender.sendMessage(Text.parse(messages().raw("moderation.history-line"), m.tags(e),
                                    Placeholder.parsed("status", status),
                                    Placeholder.unparsed("type_upper", e.type().name()),
                                    Placeholder.unparsed("length", e.type().lasting()
                                            ? (e.expires() == null ? "permanent" : Durations.format(e.expires() - e.created())) : "-")));
                        }
                        if (shown < pages) {
                            messages().send(sender, "moderation.history-more", Placeholder.unparsed("player", target.name()),
                                    Placeholder.unparsed("next", String.valueOf(shown + 1)));
                        }
                    }));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? plugin.knownNames(sender, true) : List.of();
        }
    }

    /** /vanish */
    static final class VanishCommand extends CoreCommand {
        private final ModerationModule m;

        VanishCommand(PHUWMCCore plugin, ModerationModule m) {
            super(plugin, "vanish", "Become invisible to players", List.of("v"), "moderation", Vanish.USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            m.service().toggleVanish(p);
        }
    }
}
