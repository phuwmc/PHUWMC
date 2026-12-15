package com.phuwmc.core.casino;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/** /casino: the slot machine. */
public final class CasinoCommand extends CoreCommand {

    private final CasinoModule module;

    public CasinoCommand(PHUWMCCore plugin, CasinoModule module) {
        super(plugin, "casino", "Double-or-nothing slot machine", List.of("slots"), "casino", "phuwmc.casino");
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        Player p = requirePlayer(sender);
        if (p == null) {
            return;
        }
        if (!module.isEnabled()) {
            plugin.messages().send(p, "casino.closed");
            return;
        }
        module.openMain(p);
    }
}
