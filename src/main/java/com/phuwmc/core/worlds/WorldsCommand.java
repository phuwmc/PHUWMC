package com.phuwmc.core.worlds;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/** /worlds: the worlds menu. /worlds reload (staff) reads worlds.yml again. */
public final class WorldsCommand extends CoreCommand {

    private final WorldsModule module;
    private WorldsMenu menu;

    public WorldsCommand(PHUWMCCore plugin, WorldsModule module) {
        super(plugin, "worlds", "Go to a world, or make and change worlds (staff)", List.of(), "worlds", null);
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (require(sender, WorldsModule.ADMIN)) {
                module.reload();
                messages().sendText(sender, "success", "Reloaded worlds.yml.");
            }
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
        return args.length == 1 && sender.hasPermission(WorldsModule.ADMIN) ? List.of("reload") : List.of();
    }
}
