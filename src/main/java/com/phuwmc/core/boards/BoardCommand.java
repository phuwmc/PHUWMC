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
            case "move" -> {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                if (args.length < 2 || !module.boards().containsKey(args[1])) {
                    sender.sendMessage(Text.parse("<red>Usage: /board move <name>  <gray>(moves it to where you stand, facing the way you look)"));
                    return;
                }
                var at = p.getLocation();
                float yaw = Math.round(at.getYaw() / 45f) * 45f;
                tell(sender, module.change(args[1], b -> new BoardsModule.Board(b.id(), b.stat(), at.getWorld().getName(),
                        at.getBlockX() + 0.5, at.getY(), at.getBlockZ() + 0.5, yaw)), "moved to you");
            }
            case "nudge", "up", "down" -> {
                boolean vertical = !sub.equals("nudge");
                int amountAt = vertical ? 2 : 3;
                if (args.length < (vertical ? 2 : 3) || !module.boards().containsKey(args[1])) {
                    sender.sendMessage(Text.parse(vertical
                            ? "<red>Usage: /board " + sub + " <name> [blocks]  <gray>(default 0.5)"
                            : "<red>Usage: /board nudge <name> <north|south|east|west|up|down|forward|back|left|right> [blocks]  <gray>(default 0.5)"));
                    return;
                }
                double amount = 0.5;
                if (args.length > amountAt) {
                    try {
                        amount = Double.parseDouble(args[amountAt]);
                    } catch (NumberFormatException e) {
                        sender.sendMessage(Text.parse("<red>\"" + Text.escape(args[amountAt]) + "\" is not a number of blocks, e.g. 0.25 or 2."));
                        return;
                    }
                    if (Math.abs(amount) > 50) {
                        sender.sendMessage(Text.parse("<red>Nudge by 50 blocks at most. Use /board move to take it further."));
                        return;
                    }
                }
                String dir = vertical ? sub : args[2].toLowerCase(Locale.ROOT);
                BoardsModule.Board b = module.boards().get(args[1]);
                double[] d = BoardsModule.offset(dir, b.yaw());
                if (d == null) {
                    sender.sendMessage(Text.parse("<red>Nudge which way? north, south, east, west, up, down, forward, back, left or right."));
                    return;
                }
                double a = amount;
                tell(sender, module.change(args[1], o -> new BoardsModule.Board(o.id(), o.stat(), o.world(),
                        o.x() + d[0] * a, o.y() + d[1] * a, o.z() + d[2] * a, o.yaw())), "moved " + amount + " " + dir);
            }
            case "rotate", "turn" -> {
                if (args.length < 2 || !module.boards().containsKey(args[1])) {
                    sender.sendMessage(Text.parse("<red>Usage: /board rotate <name> [degrees]  <gray>(default 45; negative turns the other way)"));
                    return;
                }
                float by = 45f;
                if (args.length > 2) {
                    try {
                        by = Float.parseFloat(args[2]);
                    } catch (NumberFormatException e) {
                        sender.sendMessage(Text.parse("<red>\"" + Text.escape(args[2]) + "\" is not a number of degrees, e.g. 45, 90 or -15."));
                        return;
                    }
                }
                float turn = by;
                BoardsModule.Board done = module.change(args[1], o -> new BoardsModule.Board(o.id(), o.stat(), o.world(),
                        o.x(), o.y(), o.z(), BoardsModule.wrap(o.yaw() + turn)));
                tell(sender, done, done == null ? "" : "turned " + by + "\u00b0 (now facing " + Math.round(done.yaw()) + ")");
            }
            case "refresh" -> {
                module.update();
                sender.sendMessage(Text.parse("<green>The boards' numbers are being worked out again."));
            }
            default -> sender.sendMessage(Text.parse("<primary>/board create <name> [wins|parkour]<gray>, </gray>/board remove <name><gray>, </gray>/board list<gray>, </gray>/board refresh"
                    + "<newline><primary>/board move <name><gray>, </gray>/board nudge <name> <direction> [blocks]<gray>, </gray>/board up|down <name> [blocks]<gray>, </gray>/board rotate <name> [degrees]"));
        }
    }

    private void tell(CommandSender sender, BoardsModule.Board b, String what) {
        sender.sendMessage(Text.parse(b == null ? "<red>No such board. See /board list."
                : "<green>Board <white>" + Text.escape(b.id()) + "</white> " + what + ". <gray>Now at " + round(b.x()) + " " + round(b.y()) + " " + round(b.z())
                + ", facing " + Math.round(b.yaw()) + "."));
    }

    private static String round(double v) {
        return String.valueOf(Math.round(v * 100) / 100.0);
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("create", "remove", "list", "refresh", "move", "nudge", "up", "down", "rotate");
        }
        if (args.length == 2 && List.of("remove", "move", "nudge", "up", "down", "rotate").contains(args[0].toLowerCase(Locale.ROOT))) {
            return new ArrayList<>(module.boards().keySet());
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("nudge")) {
            return List.of("north", "south", "east", "west", "up", "down", "forward", "back", "left", "right");
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("rotate")) {
            return List.of("45", "90", "180", "-45", "-90", "15", "-15");
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("create")) {
            return BoardsModule.STATS;
        }
        return List.of();
    }
}
