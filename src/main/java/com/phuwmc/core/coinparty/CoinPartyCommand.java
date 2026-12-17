package com.phuwmc.core.coinparty;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Text;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/**
 * /coinparty: opens one of your coin parties (gold rains round you).
 * /coinparty give|remove <player> [amount]: an admin gives or takes them.
 * /coinparty start: an admin starts one where they stand, without using one up.
 */
public final class CoinPartyCommand extends CoreCommand {

    public static final String ADMIN = "phuwmc.coinparty.admin";
    private final CoinPartyModule module;

    public CoinPartyCommand(PHUWMCCore plugin, CoinPartyModule module) {
        super(plugin, "coinparty", "Open a coin party: gold rains round you", List.of("cp"), "coinparty", "phuwmc.coinparty");
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if ((sub.equals("give") || sub.equals("remove")) && sender.hasPermission(ADMIN)) {
            if (args.length < 2) {
                sender.sendMessage(Text.parse("<red>Usage: /coinparty " + sub + " <player> [amount]"));
                return;
            }
            var target = plugin.resolveKnown(args[1]);
            int n = 1;
            if (args.length > 2) {
                try {
                    n = Integer.parseInt(args[2]);
                } catch (NumberFormatException e) {
                    n = 0;
                }
            }
            if (target == null || n <= 0) {
                sender.sendMessage(Text.parse("<red>Usage: /coinparty " + sub + " <player who has played here> [amount above 0]"));
                return;
            }
            int amount = sub.equals("give") ? n : -n;
            String name = target.name();
            plugin.settle(sender, module.add(target.uuid(), amount)).whenComplete((v, e) -> plugin.sync(() -> {
                sender.sendMessage(Text.parse(e != null || v == null || v < 0 ? "<red>That could not be saved."
                        : "<green>" + (amount > 0 ? "Gave " + amount + " coin part" + (amount == 1 ? "y" : "ies") + " to " : "Took " + (-amount) + " from ")
                        + name + ". They have " + v + "."));
                Player online = plugin.getServer().getPlayer(target.uuid());
                if (online != null && amount > 0 && v != null && v > 0) {
                    plugin.messages().send(online, "coinparty.waiting", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("count", String.valueOf(v)));
                }
            }));
            return;
        }
        Player p = requirePlayer(sender);
        if (p == null) {
            return;
        }
        if (sub.equals("start") && sender.hasPermission(ADMIN)) {
            module.start(p, p.getLocation());
            return;
        }
        module.open(p);
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            return List.of();
        }
        if (args.length == 1) {
            return List.of("give", "remove", "start");
        }
        return args.length == 2 && !args[0].equalsIgnoreCase("start") ? plugin.knownNames(sender, true) : List.of();
    }
}
