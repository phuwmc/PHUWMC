package com.phuwmc.core.casino;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/** /claw: spend a star for a cosmetic. */
public final class ClawCommand extends CoreCommand {

    private final CasinoModule module;

    public ClawCommand(PHUWMCCore plugin, CasinoModule module) {
        super(plugin, "claw", "Spend a star to grab a cosmetic", List.of(), "casino", "phuwmc.claw");
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("give") && sender.hasPermission("phuwmc.claw.admin")) {
            give(sender, args);
            return;
        }
        Player p = requirePlayer(sender);
        if (p != null && args.length >= 1 && args[0].equalsIgnoreCase("prizes")) {
            module.openClawPrizes(p);
        } else if (p != null) {
            module.openClaw(p);
        }
    }

    /** /claw give <player> <stars>: an admin gives stars (a negative number takes them). */
    private void give(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage(com.phuwmc.core.core.Text.parse("<red>Usage: /claw give <player> <stars>"));
            return;
        }
        Player target = plugin.getServer().getPlayerExact(args[1]);
        int n;
        try {
            n = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            n = 0;
        }
        if (target == null || n == 0 || plugin.minigames() == null || !plugin.minigames().isEnabled()) {
            sender.sendMessage(com.phuwmc.core.core.Text.parse("<red>Usage: /claw give <online player> <stars> (not 0)"));
            return;
        }
        String name = target.getName();
        int given = n;
        plugin.settle(sender, plugin.minigames().addStars(target.getUniqueId(), n)).whenComplete((total, e) -> plugin.sync(() ->
                sender.sendMessage(com.phuwmc.core.core.Text.parse(e != null || total == null || total < 0
                        ? "<red>The stars could not be saved."
                        : "<green>" + (given > 0 ? "Gave " + given + " ★ to " : "Took " + (-given) + " ★ from ") + name + ". They have " + total + " ★."))));
    }
}
