package com.phuwmc.core.motd;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

import java.util.List;

/** /motd: reload the MOTD or preview it in chat. */
public final class MotdCommand extends CoreCommand {

    public static final String ADMIN = "phuwmc.motd.admin";

    private final MotdModule motd;

    public MotdCommand(PHUWMCCore plugin, MotdModule motd) {
        super(plugin, "motd", "Manage the server list MOTD", List.of(), "motd", ADMIN);
        this.motd = motd;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            messages().send(sender, switch (motd.reload()) {
                case SUCCESS -> "reload-success";
                case WARNINGS -> "reload-warnings";
                case FAILED -> "reload-failed";
            }, Placeholder.unparsed("what", "motd.yml"));
        } else if (args.length == 1 && args[0].equalsIgnoreCase("preview")) {
            messages().send(sender, "motd.preview");
            sender.sendMessage(motd.render(motd.current(Bukkit.getOnlinePlayers().size(), Bukkit.getMaxPlayers())));
        } else {
            messages().sendList(sender, "motd.help");
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? List.of("reload", "preview") : List.of();
    }
}
