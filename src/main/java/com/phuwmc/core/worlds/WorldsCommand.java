package com.phuwmc.core.worlds;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/** /worlds (staff, phuwmc.worlds.admin): the worlds menu. /worlds reload reads worlds.yml again. */
public final class WorldsCommand extends CoreCommand {

    private final WorldsModule module;
    private WorldsMenu menu;

    public WorldsCommand(PHUWMCCore plugin, WorldsModule module) {
        super(plugin, "worlds", "Make, change and go to worlds (staff)", List.of(), "worlds", WorldsModule.ADMIN);
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            module.reload();
            messages().sendText(sender, "success", "Reloaded worlds.yml.");
            return;
        }
        Player p = requirePlayer(sender);
        if (p == null) {
            return;
        }
        if (menu == null) {
            menu = new WorldsMenu(plugin, module);
        }
        menu.open(p);
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? List.of("reload") : List.of();
    }
}
