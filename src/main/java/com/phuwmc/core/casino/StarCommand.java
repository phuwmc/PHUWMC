package com.phuwmc.core.casino;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Text;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** /star give|remove|set <player> <amount>: an admin changes someone's stars (online or not). */
public final class StarCommand extends CoreCommand {

    public StarCommand(PHUWMCCore plugin) {
        super(plugin, "star", "Give, take or set a player's stars", List.of("stars"), "minigames", "phuwmc.star.admin");
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String how = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (args.length < 3 || !List.of("give", "remove", "set").contains(how)) {
            sender.sendMessage(Text.parse("<red>Usage: /star <give|remove|set> <player> <amount>"));
            return;
        }
        var target = plugin.resolveKnown(args[1]);
        if (target == null) {
            sender.sendMessage(Text.parse("<red>No player called " + Text.escape(args[1]) + " has played here."));
            return;
        }
        int n;
        try {
            n = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            n = -1;
        }
        if (n < 0 || n == 0 && !how.equals("set")) {
            sender.sendMessage(Text.parse("<red>The amount must be a whole number" + (how.equals("set") ? " (0 or more)." : " above 0.")));
            return;
        }
        var games = plugin.minigames();
        if (games == null || !games.isEnabled()) {
            sender.sendMessage(Text.parse("<red>Minigames are switched off, so stars can't be changed."));
            return;
        }
        int amount = n;
        CompletableFuture<Integer> done = switch (how) {
            case "give" -> games.addStars(target.uuid(), amount);
            case "remove" -> games.addStars(target.uuid(), -amount);
            default -> games.setStars(target.uuid(), amount);
        };
        String name = target.name();
        plugin.settle(sender, done).whenComplete((total, e) -> plugin.sync(() -> sender.sendMessage(Text.parse(e != null || total == null || total < 0
                ? "<red>The stars could not be saved."
                : "<green>" + switch (how) {
                    case "give" -> "Gave " + amount + " ★ to " + name;
                    case "remove" -> "Took " + amount + " ★ from " + name;
                    default -> "Set " + name + "'s stars to " + amount;
                } + ". They have " + total + " ★."))));
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("give", "remove", "set");
        }
        if (args.length == 2) {
            return plugin.knownNames(sender, true);
        }
        return args.length == 3 ? List.of("1", "3", "5", "10") : List.of();
    }
}
