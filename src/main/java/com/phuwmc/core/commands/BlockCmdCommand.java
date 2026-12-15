package com.phuwmc.core.commands;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * /blockcmd: make the block you are looking at run a command, like a crate.
 * set (right-click), left (left-click), title (floating text, small caps), sparkles, info, remove, list.
 */
public final class BlockCmdCommand extends CoreCommand {

    static final String PERMISSION = "phuwmc.blockcmd";
    private final UtilityModule module;

    public BlockCmdCommand(PHUWMCCore plugin, UtilityModule module) {
        super(plugin, "blockcmd", "Make a block run a command when clicked", List.of("blockcommand"), "commands", PERMISSION);
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        BlockCommands blocks = module.blockCommands();
        if (blocks == null) {
            plugin.messages().send(sender, "feature-disabled");
            return;
        }
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("list")) {
            list(sender, blocks);
            return;
        }
        Player p = requirePlayer(sender);
        if (p == null) {
            return;
        }
        if (sub.equals("help")) {
            plugin.messages().send(p, "blockcmd.help");
            return;
        }
        Block b = p.getTargetBlockExact(6);
        if (b == null || b.getType().isAir()) {
            plugin.messages().send(p, "blockcmd.look");
            return;
        }
        String rest = joinFrom(args, 1).strip();
        switch (sub) {
            case "set", "right" -> {
                if (rest.isEmpty()) {
                    plugin.messages().send(p, "blockcmd.help");
                    return;
                }
                blocks.put(b, x -> x.withRight(rest));
                plugin.messages().send(p, "blockcmd.set", Placeholder.unparsed("command", "/" + strip(rest)), Placeholder.unparsed("block", where(b)));
            }
            case "left" -> {
                String c = rest.equalsIgnoreCase("none") ? "" : rest;
                blocks.put(b, x -> x.withLeft(c));
                plugin.messages().send(p, c.isEmpty() ? "blockcmd.left-off" : "blockcmd.left", Placeholder.unparsed("command", "/" + strip(c)));
            }
            case "title" -> {
                List<String> lines = rest.isEmpty() || rest.equalsIgnoreCase("none") ? List.of()
                        : Arrays.stream(rest.split("\\s*\\|\\s*")).filter(s -> !s.isBlank()).toList();
                blocks.put(b, x -> x.withTitle(lines));
                plugin.messages().send(p, lines.isEmpty() ? "blockcmd.title-off" : "blockcmd.title");
            }
            case "sparkles", "particles" -> {
                String style = BlockSparkles.parse(rest);
                if (style == null) {
                    plugin.messages().send(p, "blockcmd.sparkles-unknown", Placeholder.unparsed("styles", String.join(", ", BlockSparkles.STYLES.keySet())));
                    return;
                }
                blocks.put(b, x -> x.withParticles(style));
                plugin.messages().send(p, style.isEmpty() ? "blockcmd.sparkles-off" : "blockcmd.sparkles-on", Placeholder.unparsed("style", style));
            }
            case "info" -> {
                BlockCommands.Bound bound = blocks.at(b);
                if (bound == null) {
                    plugin.messages().send(p, "blockcmd.none");
                    return;
                }
                info(p, bound);
            }
            case "remove", "delete" -> plugin.messages().send(p, blocks.remove(b) ? "blockcmd.removed" : "blockcmd.none");
            default -> plugin.messages().send(p, "blockcmd.help");
        }
    }

    private static String strip(String c) {
        return c.startsWith("/") ? c.substring(1) : c;
    }

    private static String where(Block b) {
        return b.getType().getKey().getKey().replace('_', ' ') + " at " + b.getX() + " " + b.getY() + " " + b.getZ();
    }

    private void info(Player p, BlockCommands.Bound b) {
        p.sendMessage(Text.parse("<gray>Right-click: <white>" + (b.right().isEmpty() ? "nothing" : Text.escape("/" + strip(b.right())))));
        p.sendMessage(Text.parse("<gray>Left-click: <white>" + (b.left().isEmpty() ? "nothing" : Text.escape("/" + strip(b.left())))));
        p.sendMessage(Text.parse("<gray>Title: <white>" + (b.title().isEmpty() ? "none" : Text.escape(String.join(" | ", b.title())))));
        p.sendMessage(Text.parse("<gray>Sparkles: <white>" + (b.particles().isEmpty() ? "off" : b.particles())));
    }

    private void list(CommandSender sender, BlockCommands blocks) {
        List<BlockCommands.Bound> all = blocks.all();
        if (all.isEmpty()) {
            plugin.messages().send(sender, "blockcmd.list-empty");
            return;
        }
        sender.sendMessage(Text.parse("<gray>Blocks with a command (" + all.size() + "):"));
        for (BlockCommands.Bound b : all) {
            sender.sendMessage(Text.parse("<dark_gray> • <white>" + Text.escape(b.world()) + " " + b.x() + " " + b.y() + " " + b.z()
                    + " <gray>→ <white>" + Text.escape(b.right().isEmpty() ? "-" : "/" + strip(b.right()))
                    + (b.left().isEmpty() ? "" : " <gray>(left: <white>" + Text.escape("/" + strip(b.left())) + "<gray>)")));
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("set", "left", "title", "sparkles", "info", "remove", "list");
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("sparkles") || args[0].equalsIgnoreCase("particles"))) {
            List<String> out = new java.util.ArrayList<>(BlockSparkles.STYLES.keySet());
            out.add("off");
            return out.stream().filter(s -> s.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("left") || args[0].equalsIgnoreCase("title"))) {
            return List.of("none");
        }
        return List.of();
    }
}
