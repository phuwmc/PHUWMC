package com.phuwmc.core.boards;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Text;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /board create <name> [stat]: an interactive leaderboard where you stand, facing the way you look.
 * /board remove <name>, /board list, /board refresh (work the numbers out now).
 */
public final class BoardCommand extends CoreCommand {

    private final BoardsModule module;

    public BoardCommand(PHUWMCCore plugin, BoardsModule module) {
        super(plugin, "board", "Place interactive leaderboards", List.of("boards"), "boards", "phuwmc.board.admin");
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        switch (sub) {
            case "create" -> {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                if (args.length < 2 || !args[1].matches("[A-Za-z0-9_-]{1,32}")) {
                    sender.sendMessage(Text.parse("<red>Usage: /board create <name> [" + String.join("|", BoardsModule.STATS)
                            + "]  <gray>(stand where it goes, looking at where players will stand)"));
                    return;
                }
                String stat = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "wins";
                if (!BoardsModule.STATS.contains(stat)) {
                    sender.sendMessage(Text.parse("<red>A board can show: " + String.join(", ", BoardsModule.STATS)));
                    return;
                }
                if (!module.create(args[1], stat, p.getLocation())) {
                    sender.sendMessage(Text.parse("<red>There is already a board called " + Text.escape(args[1]) + ". /board remove it first."));
                    return;
                }
                sender.sendMessage(Text.parse("<green>Board <white>" + Text.escape(args[1]) + "</white> placed (" + stat
                        + "). It appears in a second; texts are in boards.yml."));
            }
            case "remove", "delete" -> {
                if (args.length < 2 || !module.remove(args[1])) {
                    sender.sendMessage(Text.parse("<red>Usage: /board remove <name>  <gray>(see /board list)"));
                    return;
                }
                sender.sendMessage(Text.parse("<green>Board <white>" + Text.escape(args[1]) + "</white> removed."));
            }
            case "list" -> {
                if (module.boards().isEmpty()) {
                    sender.sendMessage(Text.parse("<gray>No boards yet. /board create <name>"));
                    return;
                }
                sender.sendMessage(Text.parse("<primary>Boards (" + module.boards().size() + "):"));
                for (BoardsModule.Board b : module.boards().values()) {
                    sender.sendMessage(Text.parse("<gray>- <white>" + Text.escape(b.id()) + "</white> " + b.stat() + " in " + Text.escape(b.world())
                            + " at " + Math.round(b.x()) + " " + Math.round(b.y()) + " " + Math.round(b.z())));
                }
            }
            case "refresh" -> {
                module.update();
                sender.sendMessage(Text.parse("<green>The boards' numbers are being worked out again."));
            }
            default -> sender.sendMessage(Text.parse("<primary>/board create <name> [wins]<gray>, </gray>/board remove <name><gray>, </gray>/board list<gray>, </gray>/board refresh"));
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("create", "remove", "list", "refresh");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("remove")) {
            return new ArrayList<>(module.boards().keySet());
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("create")) {
            return BoardsModule.STATS;
        }
        return List.of();
    }
}
