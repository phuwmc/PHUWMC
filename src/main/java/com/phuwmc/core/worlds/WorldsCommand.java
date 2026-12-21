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
        if (args.length > 0 && (args[0].equalsIgnoreCase("flag") || args[0].equalsIgnoreCase("flags"))) {
            flag(sender, args);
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

    /** /worlds flags <world>, /worlds flag <world> <flag|all> <on|off>: the Flags page of the menu, as a command. */
    private void flag(CommandSender sender, String[] args) {
        List<String> ids = java.util.Arrays.stream(WorldFlags.Flag.values()).map(f -> f.id).toList();
        if (args.length < 2) {
            messages().sendText(sender, "info", "/worlds flags <world> <gray>or</gray> /worlds flag <world> <flag|all> <on|off>. Flags: <white>" + String.join(", ", ids));
            return;
        }
        org.bukkit.World w = org.bukkit.Bukkit.getWorld(args[1]);
        String world = w == null ? args[1] : w.getName();
        if (args.length < 4) {
            java.util.Set<WorldFlags.Flag> off = module.flags().off(world);
            messages().sendText(sender, "info", "Flags of <white>" + com.phuwmc.core.core.Text.escape(world) + "</white>: " + (off.isEmpty() ? "<green>everything on"
                    : "<red>off: <white>" + String.join(", ", off.stream().map(f -> f.id).toList())));
            return;
        }
        boolean all = args[2].equalsIgnoreCase("all");
        WorldFlags.Flag f = WorldFlags.Flag.of(args[2]);
        boolean on = args[3].equalsIgnoreCase("on") || args[3].equalsIgnoreCase("true");
        if ((!all && f == null) || (!on && !args[3].equalsIgnoreCase("off") && !args[3].equalsIgnoreCase("false"))) {
            messages().sendText(sender, "error", "/worlds flag <world> <flag|all> <on|off>. Flags: <white>" + String.join(", ", ids));
            return;
        }
        if (!module.setFlags(world, all ? List.of(WorldFlags.Flag.values()) : List.of(f), on)) {
            messages().sendText(sender, "error", "Couldn't save worlds.yml (see the console).");
            return;
        }
        messages().sendText(sender, "success", (all ? "Every flag" : f.title) + " is now " + (on ? "<green>on</green>" : "<red>off</red>") + " in <white>"
                + com.phuwmc.core.core.Text.escape(world) + "</white>.");
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("reload", "flag", "flags");
        }
        if (args[0].equalsIgnoreCase("flag") || args[0].equalsIgnoreCase("flags")) {
            if (args.length == 2) {
                return org.bukkit.Bukkit.getWorlds().stream().map(org.bukkit.World::getName).toList();
            }
            if (args.length == 3) {
                List<String> out = new java.util.ArrayList<>(List.of("all"));
                for (WorldFlags.Flag f : WorldFlags.Flag.values()) {
                    out.add(f.id);
                }
                return out;
            }
            if (args.length == 4) {
                return List.of("on", "off");
            }
        }
        return List.of();
    }
}
