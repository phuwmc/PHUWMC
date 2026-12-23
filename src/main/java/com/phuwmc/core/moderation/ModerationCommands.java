package com.phuwmc.core.moderation;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.moderation.Punishments.Type;
import com.phuwmc.core.ranks.Rank;
import com.phuwmc.core.ranks.RankModule;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** /ban /mute /freeze /warn /kick /banish /unban /unmute /unfreeze /vanish (history is in the /mod menus) */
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
                new VanishCommand(plugin, m),
                new ModerationGui.Command(plugin, m.gui()),
                new Reports.Command(plugin, m),
                new StaffChat.Command(plugin, m));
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
                if (p != null) {
                    target = new RankModule.Target(p.getUniqueId(), p.getName());
                } else {
                    // On a network: a player on another server can be kicked from here.
                    target = m.onAnotherServer(args[0]) ? plugin.resolveKnown(args[0]) : null;
                    if (target == null) {
                        messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[0]));
                        return;
                    }
                }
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
                    Placeholder.parsed("rank", lowest == null ? "the lowest rank" : lowest.styledName()),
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
