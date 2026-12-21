package com.phuwmc.core.ranks;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.ReloadResult;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** /rank: view and manage player ranks. Works from the console. */
public final class RankCommand extends CoreCommand {

    public static final String LIST = "phuwmc.rank.list";
    public static final String VIEW = "phuwmc.rank.view";
    public static final String SET = "phuwmc.rank.set";
    public static final String RELOAD = "phuwmc.rank.reload";
    public static final String TAG = "phuwmc.rank.tag";

    private static final List<String> SUBCOMMANDS = List.of("list", "view", "set", "remove", "tag", "reload", "help");

    private final RankModule ranks;

    public RankCommand(PHUWMCCore plugin, RankModule ranks) {
        super(plugin, "rank", "View and manage player ranks", List.of(), "ranks", null);
        this.ranks = ranks;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        if (lockedOut(sender)) {
            messages().send(sender, "no-permission");
            return;
        }
        if (args.length == 0) {
            help(sender);
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> help(sender);
            case "list" -> list(sender);
            case "reload" -> reload(sender);
            case "view" -> {
                if (args.length == 2) {
                    view(sender, args[1]);
                } else {
                    usage(sender, "/rank view <player>");
                }
            }
            case "set" -> {
                if (args.length == 3) {
                    set(sender, args[1], args[2]);
                } else {
                    usage(sender, "/rank set <player> <rank>");
                }
            }
            case "tag" -> tag(sender, args);
            case "remove" -> {
                if (args.length == 2) {
                    remove(sender, args[1]);
                } else {
                    usage(sender, "/rank remove <player>");
                }
            }
            default -> {
                // SimpleChat shortcuts: /rank <player> and /rank <player> <rank>
                if (args.length == 1) {
                    view(sender, args[0]);
                } else if (args.length == 2) {
                    set(sender, args[0], args[1]);
                } else {
                    help(sender);
                }
            }
        }
    }

    /** Players on the default rank (guests) can't use /rank at all, unless ranks.yml allows it or they manage ranks. */
    private boolean lockedOut(CommandSender sender) {
        if (!(sender instanceof org.bukkit.entity.Player p) || p.isOp() || p.hasPermission(SET)
                || ranks.registry().defaultRankUsesRankCommand()) {
            return false;
        }
        Rank rank = ranks.rankOf(p.getUniqueId());
        return rank == null || rank == ranks.registry().defaultRank();
    }

    private void help(CommandSender sender) {
        messages().sendList(sender, "rank.help");
    }

    private void usage(CommandSender sender, String usage) {
        messages().send(sender, "usage", Placeholder.unparsed("usage", usage));
    }

    private void list(CommandSender sender) {
        if (!require(sender, LIST)) {
            return;
        }
        List<Component> names = new ArrayList<>();
        for (Rank rank : ranks.registry().all()) {
            Component name = rank.displayComponent();
            if (rank == ranks.registry().defaultRank()) {
                name = name.append(messages().get("rank.default-marker"));
            }
            names.add(name.hoverEvent(Component.text("id: " + rank.id() + ", weight: " + rank.weight())));
        }
        messages().send(sender, "rank.list",
                Placeholder.component("ranks", Component.join(JoinConfiguration.commas(true), names)));
    }

    private void view(CommandSender sender, String input) {
        if (!require(sender, VIEW)) {
            return;
        }
        resolve(sender, input).ifPresent(target -> {
            Rank rank = ranks.rankOf(target.uuid());
            Optional<String> assigned = ranks.assignedRankId(target.uuid());
            String key = assigned.isEmpty() ? "rank.view-default"
                    : ranks.registry().get(assigned.get()).isPresent() ? "rank.view" : "rank.view-missing";
            messages().send(sender, key,
                    Placeholder.unparsed("player", target.name()),
                    rankTag(rank),
                    Placeholder.unparsed("stored", assigned.orElse("")));
        });
    }

    private void set(CommandSender sender, String input, String rankInput) {
        if (!require(sender, SET)) {
            return;
        }
        Optional<Rank> rank = ranks.registry().get(rankInput);
        if (rank.isEmpty()) {
            messages().send(sender, "rank.unknown-rank",
                    Placeholder.unparsed("input", rankInput),
                    Placeholder.unparsed("ranks", String.join(", ", ranks.registry().ids())));
            return;
        }
        resolve(sender, input).ifPresent(target -> {
            Rank current = ranks.rankOf(target.uuid());
            if (!mayManage(sender, current) || !mayManage(sender, rank.get())) {
                messages().send(sender, "rank.cannot-manage",
                        Placeholder.unparsed("player", target.name()));
                return;
            }
            ranks.setRank(target, rank.get());
            plugin.getLogger().info(sender.getName() + " set " + target.name() + "'s rank to " + rank.get().id());
            messages().send(sender, "rank.set", Placeholder.unparsed("player", target.name()), rankTag(rank.get()));
            notifyTarget(sender, target);
        });
    }

    private void remove(CommandSender sender, String input) {
        if (!require(sender, SET)) {
            return;
        }
        resolve(sender, input).ifPresent(target -> {
            if (!mayManage(sender, ranks.rankOf(target.uuid()))) {
                messages().send(sender, "rank.cannot-manage", Placeholder.unparsed("player", target.name()));
                return;
            }
            if (!ranks.removeRank(target)) {
                messages().send(sender, "rank.not-assigned", Placeholder.unparsed("player", target.name()));
                return;
            }
            plugin.getLogger().info(sender.getName() + " removed " + target.name() + "'s assigned rank");
            messages().send(sender, "rank.removed",
                    Placeholder.unparsed("player", target.name()), rankTag(ranks.rankOf(target.uuid())));
            notifyTarget(sender, target);
        });
    }

    /** /rank tag add|remove <player> <tag>, /rank tag list [player] */
    private void tag(CommandSender sender, String[] args) {
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (action.equals("list") || action.isEmpty()) {
            if (args.length >= 3) {
                if (!require(sender, VIEW)) {
                    return;
                }
                resolve(sender, args[2]).ifPresent(target -> {
                    List<String> held = ranks.tagsOf(target.uuid());
                    messages().send(sender, held.isEmpty() ? "rank.tags-none" : "rank.tags-player",
                            Placeholder.unparsed("player", target.name()),
                            Placeholder.component("tags", com.phuwmc.core.core.Text.parse(ranks.tagsMiniMessage(target.uuid()))),
                            Placeholder.unparsed("ids", String.join(", ", held)));
                });
                return;
            }
            List<String> lines = new ArrayList<>();
            for (RankTag t : ranks.tags().values()) {
                lines.add(t.display() + " <white>" + com.phuwmc.core.core.Text.escape(t.name()) + "</white> <dark_gray>(" + t.id() + ")</dark_gray>");
            }
            messages().send(sender, "rank.tags-list", Placeholder.component("tags",
                    com.phuwmc.core.core.Text.parse(lines.isEmpty() ? "<gray>none" : String.join("<gray>, ", lines))));
            return;
        }
        if (!action.equals("add") && !action.equals("remove") || args.length != 4) {
            usage(sender, "/rank tag add|remove <player> <tag>  or  /rank tag list [player]");
            return;
        }
        if (!require(sender, TAG)) {
            return;
        }
        RankTag tag = ranks.tags().get(args[3].toLowerCase(Locale.ROOT));
        if (tag == null) {
            messages().send(sender, "rank.unknown-tag", Placeholder.unparsed("input", args[3]),
                    Placeholder.unparsed("tags", String.join(", ", ranks.tags().keySet())));
            return;
        }
        boolean add = action.equals("add");
        resolve(sender, args[2]).ifPresent(target -> {
            if (!ranks.setTag(target, tag, add)) {
                messages().send(sender, add ? "rank.tag-already" : "rank.tag-not-held", Placeholder.unparsed("player", target.name()),
                        Placeholder.unparsed("tag", tag.name()));
                return;
            }
            plugin.getLogger().info(sender.getName() + (add ? " gave " : " took ") + target.name() + " the tag " + tag.id());
            TagResolver tags = TagResolver.resolver(Placeholder.unparsed("player", target.name()),
                    Placeholder.unparsed("tag", tag.name()), Placeholder.component("display", com.phuwmc.core.core.Text.parse(tag.display())));
            messages().send(sender, add ? "rank.tag-added" : "rank.tag-removed", tags);
            Player player = plugin.getServer().getPlayer(target.uuid());
            if (player != null && !player.equals(sender)) {
                messages().send(player, add ? "rank.tag-added-notify" : "rank.tag-removed-notify", tags);
            }
        });
    }

    private void reload(CommandSender sender) {
        if (!require(sender, RELOAD)) {
            return;
        }
        ReloadResult result = ranks.reload();
        messages().send(sender, switch (result) {
            case SUCCESS -> "reload-success";
            case WARNINGS -> "reload-warnings";
            case FAILED -> "reload-failed";
        }, Placeholder.unparsed("what", "ranks.yml"));
    }

    /**
     * Operators and the console may assign any rank (this is how the first Admin is made).
     * Everyone else may only touch ranks listed in their own rank's can-manage.
     */
    private boolean mayManage(CommandSender sender, Rank rank) {
        if (!(sender instanceof Player player) || player.isOp()) {
            return true;
        }
        return ranks.rankOf(player.getUniqueId()).canManage().contains(rank.id());
    }

    private void notifyTarget(CommandSender sender, RankModule.Target target) {
        Player player = plugin.getServer().getPlayer(target.uuid());
        if (player != null && !player.equals(sender)) {
            messages().send(player, "rank.changed-notify", rankTag(ranks.rankOf(target.uuid())));
        }
    }

    private Optional<RankModule.Target> resolve(CommandSender sender, String input) {
        Optional<RankModule.Target> target = ranks.resolve(input);
        if (target.isEmpty()) {
            messages().send(sender, "player-not-found", Placeholder.unparsed("input", input));
        }
        return target;
    }

    private static TagResolver rankTag(Rank rank) {
        return Placeholder.component("rank", rank.displayComponent());
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (lockedOut(sender)) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        boolean canSet = sender.hasPermission(SET);
        if (args.length == 1) {
            for (String sub : SUBCOMMANDS) {
                String node = switch (sub) {
                    case "list" -> LIST;
                    case "view" -> VIEW;
                    case "set", "remove" -> SET;
                    case "reload" -> RELOAD;
                    case "tag" -> VIEW;
                    default -> null;
                };
                if (node == null || sender.hasPermission(node)) {
                    options.add(sub);
                }
            }
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if ((sub.equals("view") && sender.hasPermission(VIEW)) || ((sub.equals("set") || sub.equals("remove")) && canSet)) {
                options.addAll(visiblePlayers(sender));
                if (canSet) {
                    // Stored offline names, skipping online ones so hidden (vanished) staff are not revealed.
                    ranks.knownNames().stream()
                            .filter(n -> plugin.getServer().getPlayerExact(n) == null)
                            .forEach(options::add);
                }
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("set") && canSet) {
            options.addAll(ranks.registry().ids());
        }
        if (args[0].equalsIgnoreCase("tag")) {
            boolean canTag = sender.hasPermission(TAG);
            if (args.length == 2) {
                options.clear();
                options.add("list");
                if (canTag) {
                    options.addAll(List.of("add", "remove"));
                }
            } else if (args.length == 3) {
                options.clear();
                options.addAll(visiblePlayers(sender));
            } else if (args.length == 4 && canTag) {
                options.clear();
                options.addAll(ranks.tags().keySet());
            }
        }
        return options;
    }
}
