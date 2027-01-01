package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/**
 * Base for every PHUWMC command. Commands are registered once at startup with
 * Paper's command API, work from the console, and answer "module disabled"
 * when their module is switched off.
 */
public abstract class CoreCommand implements BasicCommand {

    protected final PHUWMCCore plugin;
    private final String name;
    private final String description;
    private final List<String> aliases;
    private final String moduleId;
    private final String permission;

    /**
     * @param moduleId   module that must be enabled, or null for /phuwmc
     * @param permission needed to see and use the command at all, or null if anyone may
     */
    protected CoreCommand(PHUWMCCore plugin, String name, String description, List<String> aliases,
                          String moduleId, String permission) {
        this.plugin = plugin;
        this.name = name;
        this.description = description;
        this.aliases = aliases;
        this.moduleId = moduleId;
        this.permission = permission;
    }

    public String name() {
        return name;
    }

    public String description() {
        return description;
    }

    public List<String> aliases() {
        return aliases;
    }

    /** The module it belongs to, or null. */
    public String module() {
        return moduleId;
    }

    @Override
    public String permission() {
        return permission;
    }

    @Override
    public final void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (moduleId != null && !plugin.isModuleEnabled(moduleId)) {
            messages().send(sender, "module-disabled", Placeholder.unparsed("module", moduleId));
            return;
        }
        try {
            run(sender, args);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Error running /" + name + " " + String.join(" ", args), e);
            messages().send(sender, "command-error");
        }
    }

    /**
     * Runs this command for a sender from somewhere else (a tool under /phuwmc, for a command
     * that no longer has a name of its own). The command's own permission is checked here, as
     * the server would have checked it.
     */
    public final void runFor(CommandSender sender, String[] args) {
        if (permission != null && !sender.hasPermission(permission)) {
            messages().send(sender, "no-permission");
            return;
        }
        if (moduleId != null && !plugin.isModuleEnabled(moduleId)) {
            messages().send(sender, "module-disabled", Placeholder.unparsed("module", moduleId));
            return;
        }
        try {
            run(sender, args);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Error running " + name + " " + String.join(" ", args), e);
            messages().send(sender, "command-error");
        }
    }

    /** Tab completions for {@link #runFor}. */
    public final List<String> completeFor(CommandSender sender, String[] args) {
        return permission != null && !sender.hasPermission(permission) ? List.of() : complete(sender, args);
    }

    protected abstract void run(CommandSender sender, String[] args);

    @Override
    public final Collection<String> suggest(CommandSourceStack source, String[] args) {
        if (moduleId != null && !plugin.isModuleEnabled(moduleId)) {
            return List.of();
        }
        String[] safe = args.length == 0 ? new String[]{""} : args;
        String typed = safe[safe.length - 1].toLowerCase(Locale.ROOT);
        try {
            return complete(source.getSender(), safe).stream()
                    .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(typed))
                    .distinct()
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Error completing /" + name, e);
            return List.of();
        }
    }

    /** Options for the last argument. Filtering by what was typed is done for you. */
    protected List<String> complete(CommandSender sender, String[] args) {
        return List.of();
    }

    protected Messages messages() {
        return plugin.messages();
    }

    /** Checks a permission and sends the no-permission message if it is missing. */
    protected boolean require(CommandSender sender, String node) {
        if (sender.hasPermission(node)) {
            return true;
        }
        messages().send(sender, "no-permission");
        return false;
    }

    /** Returns the sender as a player, or tells the console it must be a player. */
    protected Player requirePlayer(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        messages().send(sender, "player-only");
        return null;
    }

    /** Online players the sender is allowed to see (vanished staff stay hidden). */
    protected List<String> visiblePlayers(CommandSender sender) {
        List<String> names = new ArrayList<>();
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            if (!(sender instanceof Player viewer) || viewer.canSee(online)) {
                names.add(online.getName());
            }
        }
        return names;
    }

    protected static String joinFrom(String[] args, int start) {
        return String.join(" ", java.util.Arrays.copyOfRange(args, start, args.length));
    }
}
