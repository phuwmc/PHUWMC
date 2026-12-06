package com.phuwmc.core;

import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.CoreSettings;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** /phuwmc: help, info and reloading. */
final class PhuwmcCommand extends CoreCommand {

    static final String RELOAD = "phuwmc.reload";
    static final String INFO = "phuwmc.info";

    PhuwmcCommand(PHUWMCCore plugin) {
        super(plugin, "phuwmc", "PHUWMC Core help, info and reload", List.of("phuwmccore"), null, null);
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> reload(sender, args);
            case "info" -> info(sender);
            case "parse" -> parse(sender, args);
            case "integrations" -> integrations(sender, args);
            default -> messages().sendList(sender, "phuwmc.help");
        }
    }

    private void reload(CommandSender sender, String[] args) {
        if (!require(sender, RELOAD)) {
            return;
        }
        if (args.length >= 2) {
            String id = args[1].toLowerCase(Locale.ROOT);
            if (!CoreSettings.MODULE_IDS.contains(id)) {
                messages().send(sender, "phuwmc.unknown-module", Placeholder.unparsed("input", args[1]),
                        Placeholder.unparsed("modules", String.join(", ", CoreSettings.MODULE_IDS)));
                return;
            }
            String result = plugin.reloadModule(id);
            messages().send(sender, "phuwmc.reload-line",
                    Placeholder.unparsed("module", id), Placeholder.unparsed("result", result));
            return;
        }
        long start = System.nanoTime();
        Map<String, String> report = plugin.reloadAll();
        messages().send(sender, "phuwmc.reload-header",
                Placeholder.unparsed("ms", String.valueOf((System.nanoTime() - start) / 1_000_000)));
        report.forEach((module, result) -> sender.sendMessage(Text.parse(messages().raw("phuwmc.reload-line"),
                Placeholder.unparsed("module", module), Placeholder.unparsed("result", result))));
    }

    /** /phuwmc parse <text>: shows text with placeholders filled in (for the sender), to try them out. */
    private void parse(CommandSender sender, String[] args) {
        if (!require(sender, INFO)) {
            return;
        }
        String text = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
        org.bukkit.entity.Player p = sender instanceof org.bukkit.entity.Player pl ? pl : null;
        String applied = plugin.placeholders().apply(text, p);
        sender.sendMessage(Text.parse(applied));
        if (!(sender instanceof org.bukkit.entity.Player)) {
            // The console can't draw heads or glyphs: also show the MiniMessage it became.
            sender.sendMessage(net.kyori.adventure.text.Component.text("= " + applied));
        }
    }

    /**
     * /phuwmc integrations [player | x y z [world]]: which optional plugins PHUWMC works with right now,
     * the WorldGuard regions at a spot, and a balance read back through nightcore.
     */
    private void integrations(CommandSender sender, String[] args) {
        if (!require(sender, INFO)) {
            return;
        }
        var pm = plugin.getServer().getPluginManager();
        org.bukkit.Location at = sender instanceof org.bukkit.entity.Player p ? p.getLocation() : null;
        java.util.UUID who = sender instanceof org.bukkit.entity.Player p ? p.getUniqueId() : null;
        String whoName = sender.getName();
        if (args.length >= 4) {
            try {
                org.bukkit.World world = args.length >= 5 ? plugin.getServer().getWorld(args[4])
                        : at != null ? at.getWorld() : plugin.getServer().getWorlds().getFirst();
                if (world == null) {
                    sender.sendMessage(Text.parse("<red>No world called " + Text.escape(args[4]) + "."));
                    return;
                }
                at = new org.bukkit.Location(world, Double.parseDouble(args[1]), Double.parseDouble(args[2]), Double.parseDouble(args[3]));
            } catch (NumberFormatException e) {
                sender.sendMessage(Text.parse("<red>Use /phuwmc integrations [player | x y z [world]]"));
                return;
            }
        } else if (args.length >= 2) {
            var target = plugin.resolveKnown(args[1]);
            if (target == null) {
                sender.sendMessage(Text.parse("<red>No player called " + Text.escape(args[1]) + " has joined this server."));
                return;
            }
            who = target.uuid();
            whoName = args[1];
            org.bukkit.entity.Player online = plugin.getServer().getPlayer(target.uuid());
            at = online != null ? online.getLocation() : null;
        }
        List<String> lines = new ArrayList<>();
        lines.add("<gold>PHUWMC integrations</gold>");
        lines.add(line("PlaceholderAPI", pm.getPlugin("PlaceholderAPI"),
                plugin.placeholders().hasPapi() ? "<green>hooked</green>: %phuwmc_...% works in other plugins" : "<red>installed but not hooked</red>"));
        String wg;
        if (!com.phuwmc.core.integrations.WorldGuardBridge.active()) {
            wg = "<red>installed but its regions can't be read</red> (see the startup log)";
        } else if (at == null) {
            wg = "<green>hooked</green> (give a player online or x y z to see the regions there)";
        } else {
            List<String> regions = com.phuwmc.core.integrations.WorldGuardBridge.regionsAt(at);
            wg = "<green>hooked</green>: regions at " + at.getWorld().getName() + " " + at.getBlockX() + " " + at.getBlockY() + " "
                    + at.getBlockZ() + ": " + (regions.isEmpty() ? "none" : Text.escape(String.join(", ", regions)));
        }
        lines.add(line("WorldGuard", pm.getPlugin("WorldGuard"), wg));
        String nc;
        String id = com.phuwmc.core.integrations.NightcoreBridge.id();
        if (id == null) {
            nc = plugin.economy() == null || !plugin.economy().isEnabled() ? "<red>coins are off</red> (economy module)"
                    : "<red>coins not added</red> (economy.yml nightcore.enabled, or see the startup log)";
        } else {
            nc = "<green>hooked</green>: coins are the currency '" + id + "'";
            Double bal = who == null ? null : com.phuwmc.core.integrations.NightcoreBridge.balance(who);
            if (bal != null) {
                nc += "; " + Text.escape(whoName) + " has " + Text.escape(com.phuwmc.core.core.Currency.plain(bal.longValue())) + " through nightcore";
            }
        }
        lines.add(line("nightcore", pm.getPlugin("nightcore"), nc));
        lines.add(line("FancyNpcs", pm.getPlugin("FancyNpcs"), "<green>installed</green>: use %phuwmc_...% in NPC text (needs PlaceholderAPI)"));
        lines.add(line("DiscordSRV", pm.getPlugin("DiscordSRV"), "<green>installed</green>: /discord shows its link"));
        lines.forEach(l -> sender.sendMessage(Text.parse(l)));
    }

    /** One line of /phuwmc integrations: "name version: what PHUWMC does with it", or "not installed". */
    private static String line(String name, org.bukkit.plugin.Plugin other, String state) {
        if (other == null) {
            return "<gray>" + name + ": not installed</gray>";
        }
        if (!other.isEnabled()) {
            return "<white>" + name + "</white> <red>installed but not enabled</red>";
        }
        return "<white>" + name + " " + Text.escape(other.getPluginMeta().getVersion()) + "</white><gray>:</gray> " + state;
    }

    private void info(CommandSender sender) {
        if (!require(sender, INFO)) {
            return;
        }
        List<String> parts = new ArrayList<>();
        for (Module module : plugin.modules().values()) {
            parts.add((module.isEnabled() ? "<green>" : "<red>") + module.id() + "</" + (module.isEnabled() ? "green" : "red") + ">");
        }
        messages().sendList(sender, "phuwmc.info",
                Placeholder.unparsed("version", plugin.getPluginMeta().getVersion()),
                Placeholder.parsed("modules", String.join("<gray>, ", parts)),
                Placeholder.unparsed("server", plugin.getServer().getVersion()));
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("help"));
            if (sender.hasPermission(RELOAD)) {
                options.add("reload");
            }
            if (sender.hasPermission(INFO)) {
                options.add("info");
                options.add("parse");
                options.add("integrations");
            }
            return options;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("reload") && sender.hasPermission(RELOAD)) {
            return CoreSettings.MODULE_IDS;
        }
        return List.of();
    }
}
