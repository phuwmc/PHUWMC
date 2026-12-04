package com.phuwmc.core.resourcepack;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Glyphs;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * /resourcepack: players re-download the pack; staff reload, resend, inspect it
 * and list its glyphs.
 */
public final class ResourcePackCommand extends CoreCommand {

    public static final String USE = "phuwmc.resourcepack";
    public static final String ADMIN = "phuwmc.resourcepack.admin";

    private final ResourcePackModule packs;

    public ResourcePackCommand(PHUWMCCore plugin, ResourcePackModule packs) {
        super(plugin, "resourcepack", "Download the server resource pack", List.of("rp", "pack"), "resourcepack", USE);
        this.packs = packs;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "" -> {
                Player player = requirePlayer(sender);
                if (player != null) {
                    messages().send(sender, packs.send(player) ? "resourcepack.sent" : "resourcepack.none");
                }
            }
            case "reload" -> {
                if (require(sender, ADMIN)) {
                    messages().send(sender, switch (packs.reload()) {
                        case SUCCESS -> "reload-success";
                        case WARNINGS -> "reload-warnings";
                        case FAILED -> "reload-failed";
                    }, Placeholder.unparsed("what", "resource pack"));
                }
            }
            case "send" -> send(sender, args);
            case "info" -> {
                if (require(sender, ADMIN)) {
                    info(sender);
                }
            }
            case "glyphs" -> {
                if (require(sender, ADMIN)) {
                    glyphs(sender);
                }
            }
            default -> messages().sendList(sender, "resourcepack.help");
        }
    }

    private void send(CommandSender sender, String[] args) {
        if (!require(sender, ADMIN)) {
            return;
        }
        if (args.length != 2) {
            messages().send(sender, "usage", Placeholder.unparsed("usage", "/resourcepack send <player|all>"));
            return;
        }
        if (packs.pack() == null) {
            messages().send(sender, "resourcepack.none");
            return;
        }
        if (args[1].equalsIgnoreCase("all")) {
            plugin.getServer().getOnlinePlayers().forEach(packs::send);
            messages().send(sender, "resourcepack.sent-all");
            return;
        }
        Player target = plugin.getServer().getPlayerExact(args[1]);
        if (target == null) {
            messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[1]));
            return;
        }
        packs.send(target);
        messages().send(sender, "resourcepack.sent-other", Placeholder.unparsed("player", target.getName()));
    }

    private void info(CommandSender sender) {
        PackFile pack = packs.pack();
        ResourcePackModule.Settings s = packs.settings();
        String url = packs.urlFor(sender instanceof Player p ? p : null);
        messages().sendList(sender, "resourcepack.info",
                Placeholder.unparsed("file", "plugins/PHUWMC/resourcepack/" + s.file()),
                Placeholder.unparsed("status", pack == null ? "no pack file found" : "loaded"),
                Placeholder.unparsed("size", pack == null ? "-" : (pack.bytes().length / 1024) + " KB"),
                Placeholder.unparsed("sha1", pack == null ? "-" : pack.sha1()),
                Placeholder.unparsed("glyphs", String.valueOf(Glyphs.names().size())),
                Placeholder.unparsed("hosting", s.mode() + (s.mode().equals("self-host")
                        ? (packs.isServing() ? " (port " + s.port() + ", running)" : " (NOT running, see console)") : "")),
                Placeholder.unparsed("url", url == null ? "-" : url),
                Placeholder.unparsed("required", String.valueOf(s.required())));
    }

    /** Lists every glyph with a preview; click one to put its tag in the chat box. */
    private void glyphs(CommandSender sender) {
        if (Glyphs.names().isEmpty()) {
            messages().send(sender, "resourcepack.no-glyphs");
            return;
        }
        messages().send(sender, "resourcepack.glyphs-header",
                Placeholder.unparsed("count", String.valueOf(Glyphs.names().size())));
        Component line = Component.empty();
        for (String name : new TreeSet<>(Glyphs.names())) {
            line = line.append(Component.text(" "))
                    .append(Glyphs.component(name))
                    .append(Component.text(" " + name, NamedTextColor.GRAY)
                            .hoverEvent(HoverEvent.showText(Component.text("Click to type <glyph:" + name + ">")))
                            .clickEvent(ClickEvent.suggestCommand("<glyph:" + name + ">")));
        }
        sender.sendMessage(line);
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("help"));
            if (sender.hasPermission(ADMIN)) {
                options.addAll(List.of("reload", "send", "info", "glyphs"));
            }
            return options;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("send") && sender.hasPermission(ADMIN)) {
            List<String> options = new ArrayList<>(visiblePlayers(sender));
            options.add("all");
            return options;
        }
        return List.of();
    }
}
