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
            }
            return options;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("reload") && sender.hasPermission(RELOAD)) {
            return CoreSettings.MODULE_IDS;
        }
        return List.of();
    }
}
