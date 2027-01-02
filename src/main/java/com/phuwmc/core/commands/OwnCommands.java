package com.phuwmc.core.commands;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The owner's say over commands (commands.yml, "manage"): PHUWMC commands that are switched off, more names for them, and
 * commands of the owner's own, which show a message, open a menu or run another PHUWMC command as the player. None of them
 * runs anything from the console or with more rights than the player has. They come and go without a restart.
 */
public final class OwnCommands {

    public enum Does { MESSAGE, MENU, COMMAND }

    /** @param value the menu's id, or the PHUWMC command with what comes after it */
    public record Own(String name, String about, Does does, List<String> message, String value, boolean staff) {
    }

    public record Settings(Set<String> off, Map<String, String> names, Map<String, Own> own) {
        public static final Settings NONE = new Settings(Set.of(), Map.of(), Map.of());

        public static Settings from(Cfg c) {
            Set<String> off = new HashSet<>();
            for (String s : c.lines("manage.turned-off")) {
                String name = bare(s);
                if (ALWAYS_ON.contains(name)) {
                    c.warn("manage.turned-off: /" + name + " can't be switched off. It stays on.");
                } else if (!name.isEmpty()) {
                    off.add(name);
                }
            }
            Map<String, String> names = new LinkedHashMap<>();
            ConfigurationSection more = c.section("manage.other-names");
            if (more != null) {
                for (String command : more.getKeys(false)) {
                    for (String s : more.isList(command) ? more.getStringList(command) : List.of(more.getString(command, ""))) {
                        String name = bare(s);
                        if (usable(c, "manage.other-names." + command, name)) {
                            names.put(name, bare(command));
                        }
                    }
                }
            }
            Map<String, Own> own = new LinkedHashMap<>();
            ConfigurationSection mine = c.section("manage.own");
            if (mine != null) {
                for (String key : mine.getKeys(false)) {
                    ConfigurationSection s = mine.getConfigurationSection(key);
                    String name = bare(key), where = "manage.own." + key;
                    if (s == null || !s.getBoolean("enabled", true) || !usable(c, where, name)) {
                        continue;
                    }
                    Does does;
                    try {
                        does = Does.valueOf(s.getString("does", "message").trim().toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException e) {
                        c.warn(where + ".does must be message, menu or command. /" + name + " is left out.");
                        continue;
                    }
                    List<String> lines = Cfg.linesFrom(s, "message");
                    String value = does == Does.MENU ? s.getString("menu", "").trim() : does == Does.COMMAND ? s.getString("command", "").trim().replaceFirst("^/+", "") : "";
                    if (does != Does.MESSAGE && value.isEmpty()) {
                        c.warn(where + " does not say which " + does.name().toLowerCase(Locale.ROOT) + ". /" + name + " is left out.");
                        continue;
                    }
                    names.remove(name);
                    own.put(name, new Own(name, s.getString("about", ""), does, lines == null ? List.of() : List.copyOf(lines), value, s.getString("for", "everyone").trim().equalsIgnoreCase("staff")));
                }
            }
            return new Settings(Set.copyOf(off), Map.copyOf(names), Map.copyOf(own));
        }
    }

    /** What can't be switched off: the way to undo a mistake, and the way out of a game. */
    public static final Set<String> ALWAYS_ON = Set.of("phuwmc", "leave");
    /** Who may use a command that is for staff. */
    public static final String STAFF = com.phuwmc.core.moderation.ModerationGui.USE;
    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final Set<String> SERVER = Set.of("minecraft", "bukkit", "paper", "spigot");
    private static final String PREFIX = "nanogames";

    private final PHUWMCCore plugin;
    private volatile Settings settings = Settings.NONE;
    /** What is registered now, and the command of the server itself that had the name before (or null). */
    private final Map<String, Command> here = new HashMap<>();
    private final Map<String, Command> before = new HashMap<>();
    private final Set<String> told = new HashSet<>();

    public OwnCommands(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    static String bare(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceFirst("^/+", "");
    }

    private static boolean usable(Cfg c, String where, String name) {
        if (NAME.matcher(name).matches()) {
            return true;
        }
        if (!name.isEmpty()) {
            c.warn(where + ": \"" + name + "\" can't be a command: only letters, numbers, - and _. Skipped.");
        }
        return false;
    }

    public Settings settings() {
        return settings;
    }

    /** Whether the owner switched this command off; any of its names will do. The console can still use it. */
    public boolean off(String label) {
        Set<String> off = settings.off();
        return !off.isEmpty() && (off.contains(label) || off.contains(plugin.commandName(label)));
    }

    /** An own command made for everyone: guests see it too, without it being in guests-see. */
    boolean forEveryone(String label) {
        Own o = settings.own().get(label.toLowerCase(Locale.ROOT));
        return o != null && !o.staff();
    }

    public void update(Settings next) {
        settings = next;
        apply();
    }

    /** Registers what the settings say, and takes away what they no longer say. On the main thread. */
    public void apply() {
        clear();
        CommandMap map = plugin.getServer().getCommandMap();
        Map<String, String> labels = new HashMap<>();
        settings.names().forEach((name, command) -> {
            CoreCommand target = plugin.command(command);
            if (target == null) {
                once("commands.yml: other-names has /" + command + ", and PHUWMC has no command of that name.");
            } else if (add(map, name, new Forward(name, target.description(), target.name(), ""))) {
                labels.put(name, target.name());
            }
        });
        settings.own().forEach((name, own) -> {
            String target = name;
            if (own.does() == Does.COMMAND) {
                String first = CommandVisibility.firstWord(own.value());
                CoreCommand command = plugin.command(plugin.commandName(first));
                if (command == null) {
                    once("commands.yml: /" + name + " should run /" + first + ", and PHUWMC has no command of that name. Only PHUWMC's own can be run.");
                    return;
                }
                target = command.name();
            }
            if (add(map, name, own.does() == Does.COMMAND ? new Forward(name, own.about(), target, rest(own.value())) : new Shown(own))) {
                labels.put(name, target);
                if (own.staff()) {
                    here.get(name).setPermission(STAFF);
                }
            }
        });
        plugin.ownLabels(labels);
        plugin.getServer().getOnlinePlayers().forEach(p -> CommandVisibility.refresh(plugin, p));
    }

    private static String rest(String command) {
        int space = command.indexOf(' ');
        return space < 0 ? "" : command.substring(space + 1).trim();
    }

    private boolean add(CommandMap map, String name, Command command) {
        if (plugin.command(plugin.commandName(name)) != null) {
            once("commands.yml: /" + name + " is a PHUWMC command already. Choose another name.");
            return false;
        }
        Map<String, Command> known = map.getKnownCommands();
        Command had = known.get(name);
        if (had != null) {
            boolean servers = SERVER.stream().anyMatch(ns -> known.containsKey(ns + ":" + name));
            if (!servers) {
                once("commands.yml: /" + name + " belongs to another plugin. Choose another name.");
                return false;
            }
            // Minecraft's own /help and the like: kept as minecraft:help, and back when this one goes.
            before.put(name, had);
            known.remove(name);
        }
        map.register(name, PREFIX, command);
        here.put(name, command);
        return true;
    }

    public void clear() {
        if (here.isEmpty()) {
            return;
        }
        CommandMap map = plugin.getServer().getCommandMap();
        Map<String, Command> known = map.getKnownCommands();
        here.forEach((name, command) -> {
            command.unregister(map);
            known.remove(name);
            known.remove(PREFIX + ":" + name);
            Command had = before.get(name);
            if (had != null) {
                known.put(name, had);
            }
        });
        here.clear();
        before.clear();
        plugin.ownLabels(Map.of());
    }

    private void once(String warning) {
        if (told.add(warning)) {
            plugin.getLogger().warning(warning);
        }
    }

    /** Another name for a PHUWMC command, or an own command that runs one: as the one who types it, with their permissions. */
    private final class Forward extends Command {
        private final String target, first;

        private Forward(String name, String about, String target, String first) {
            super(name);
            this.target = target;
            this.first = first;
            setDescription(about);
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            if (!testPermission(sender)) {
                return true;
            }
            CoreCommand command = plugin.command(target);
            if (command != null) {
                command.runFor(sender, with(args));
            }
            return true;
        }

        private String[] with(String[] args) {
            if (first.isEmpty()) {
                return args;
            }
            List<String> all = new ArrayList<>(List.of(first.split("\\s+")));
            all.addAll(List.of(args));
            return all.toArray(String[]::new);
        }

        @Override
        public boolean testPermissionSilent(CommandSender sender) {
            CoreCommand command = plugin.command(target);
            return super.testPermissionSilent(sender) && command != null && (command.permission() == null || sender.hasPermission(command.permission()));
        }

        @Override
        public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
            CoreCommand command = plugin.command(target);
            if (command == null) {
                return List.of();
            }
            String typed = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
            return command.completeFor(sender, with(args.length == 0 ? new String[]{""} : args)).stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).distinct().toList();
        }
    }

    /** An own command that shows a message or opens a menu. */
    private final class Shown extends Command {
        private final Own own;

        private Shown(Own own) {
            super(own.name());
            this.own = own;
            setDescription(own.about());
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            if (!testPermission(sender)) {
                return true;
            }
            Player p = sender instanceof Player player ? player : null;
            if (own.does() == Does.MENU) {
                var menus = plugin.menus();
                if (p == null) {
                    plugin.messages().send(sender, "player-only");
                } else if (menus == null || !menus.isEnabled() || !menus.open(p, own.value())) {
                    plugin.messages().send(p, "commands.turned-off");
                }
                return true;
            }
            for (String line : own.message()) {
                sender.sendMessage(Text.parse(plugin.placeholders().apply(line, p), p == null || plugin.packLoaded(p), Placeholder.unparsed("player", sender.getName())));
            }
            return true;
        }

        @Override
        public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
            return List.of();
        }
    }

    // ---- For the Studio ---------------------------------------------------------------------

    /** "name|other names|permission|module|what it does;..." for every PHUWMC command of this server. A permission everyone has ends in "+". */
    public static String list(java.util.Collection<CoreCommand> commands, java.util.function.Predicate<String> everyone) {
        List<String> out = new ArrayList<>();
        for (CoreCommand c : commands) {
            out.add(clean(c.name()) + "|" + String.join(",", c.aliases()) + "|" + clean(c.permission()) + (c.permission() != null && everyone.test(c.permission()) ? "+" : "") + "|" + clean(c.module()) + "|" + clean(c.description()));
        }
        out.sort(null);
        return String.join(";", out);
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("[|;]", ",");
    }
}
