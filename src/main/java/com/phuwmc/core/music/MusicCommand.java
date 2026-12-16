package com.phuwmc.core.music;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.menus.MenusModule;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/** /music: the Settings page of /menu, where the music switch is. */
public final class MusicCommand extends CoreCommand {

    public MusicCommand(PHUWMCCore plugin) {
        super(plugin, "music", "Open Settings, where music is switched on and off", List.of(), "music", MenusModule.USE);
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        Player p = requirePlayer(sender);
        MenusModule menus = plugin.menus();
        if (p != null && menus != null) {
            menus.open(p, "settings");
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        return List.of();
    }
}
