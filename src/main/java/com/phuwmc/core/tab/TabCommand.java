package com.phuwmc.core.tab;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;

import java.util.List;

/** /tab: reload the tab list or refresh it for everyone. */
public final class TabCommand extends CoreCommand {

    public static final String ADMIN = "phuwmc.tab.admin";

    private final TabModule tab;

    public TabCommand(PHUWMCCore plugin, TabModule tab) {
        super(plugin, "tab", "Manage the tab list", List.of(), "tab", ADMIN);
        this.tab = tab;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            messages().send(sender, switch (tab.reload()) {
                case SUCCESS -> "reload-success";
                case WARNINGS -> "reload-warnings";
                case FAILED -> "reload-failed";
            }, Placeholder.unparsed("what", "tab.yml"));
        } else if (args.length == 1 && args[0].equalsIgnoreCase("refresh")) {
            tab.refreshAll();
            messages().send(sender, "tab.refreshed");
        } else {
            messages().sendList(sender, "tab.help");
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? List.of("reload", "refresh") : List.of();
    }
}
