package com.phuwmc.core.spawn;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** /spawn, /setspawn, /delspawn, and /serverinfo (retired). (/rules is in the verification module.) */
public final class SpawnCommands {

    public static final String SPAWN = "phuwmc.spawn";
    public static final String SPAWN_OTHERS = "phuwmc.spawn.others";
    public static final String SET = "phuwmc.spawn.set";
    public static final String RELOAD = "phuwmc.spawn.reload";
    public static final String INFO = "phuwmc.serverinfo";

    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");

    private SpawnCommands() {
    }

    public static List<CoreCommand> all(PHUWMCCore plugin, SpawnModule spawn) {
        return List.of(new Spawn(plugin, spawn), new SetSpawn(plugin, spawn), new SetFirstSpawn(plugin, spawn),
                new DelSpawn(plugin, spawn), new ServerInfo(plugin, spawn));
    }

    /** /spawn [name] [player], /spawn reload */
    static final class Spawn extends CoreCommand {
        private final SpawnModule spawn;

        Spawn(PHUWMCCore plugin, SpawnModule spawn) {
            super(plugin, "spawn", "Teleport to spawn", List.of(), "spawn", SPAWN);
            this.spawn = spawn;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
                if (require(sender, RELOAD)) {
                    messages().send(sender, switch (spawn.reload()) {
                        case SUCCESS -> "reload-success";
                        case WARNINGS -> "reload-warnings";
                        case FAILED -> "reload-failed";
                    }, Placeholder.unparsed("what", "spawn.yml"));
                }
                return;
            }
            if (args.length > 2) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/spawn [name] [player]"));
                return;
            }

            Player target;
            if (args.length == 2) {
                if (!require(sender, SPAWN_OTHERS)) {
                    return;
                }
                target = plugin.getServer().getPlayerExact(args[1]);
                if (target == null || (sender instanceof Player viewer && !viewer.canSee(target))) {
                    messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[1]));
                    return;
                }
            } else {
                target = requirePlayer(sender);
                if (target == null) {
                    return;
                }
            }

            Location location;
            String name;
            if (args.length >= 1) {
                name = args[0].toLowerCase(Locale.ROOT);
                SpawnStore.Point point = spawn.store().get(name);
                if (point == null) {
                    messages().send(sender, "spawn.not-found", Placeholder.unparsed("name", name));
                    return;
                }
                location = point.toLocation();
            } else {
                name = SpawnStore.MAIN;
                if (spawn.store().get(SpawnStore.MAIN) == null) {
                    messages().send(sender, "spawn.not-set");
                    return;
                }
                location = spawn.arrivalFor(target);
            }
            if (location == null) {
                messages().send(sender, "spawn.world-not-loaded", Placeholder.unparsed("name", name));
                return;
            }
            Runnable go = () -> target.teleportAsync(location).thenAccept(success -> {
                if (success) {
                    messages().send(target, "spawn.teleported");
                    // A moment later, so it plays where they arrive (a change of world cuts sounds off).
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                        if (target.isOnline()) {
                            com.phuwmc.core.core.Sounds.play(target, spawn.teleportSound());
                        }
                    }, 3L);
                }
            });
            // The screen goes dark first, then the teleport (teleport-fade.yml); at once without the fade.
            if (plugin.transitions() != null && plugin.transitions().isEnabled()) {
                plugin.transitions().fadeThen(target, go);
            } else {
                go.run();
            }
            if (!target.equals(sender)) {
                messages().send(sender, "spawn.teleported-other", Placeholder.unparsed("player", target.getName()));
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                List<String> options = new ArrayList<>(spawn.isEnabled() ? spawn.store().names() : List.of());
                if (sender.hasPermission(RELOAD)) {
                    options.add("reload");
                }
                return options;
            }
            if (args.length == 2 && sender.hasPermission(SPAWN_OTHERS)) {
                return visiblePlayers(sender);
            }
            return List.of();
        }
    }

    /** /setspawnfirsttime: where brand-new players arrive, once (the intro area). /delspawn firsttime removes it. */
    static final class SetFirstSpawn extends CoreCommand {
        private final SpawnModule spawn;

        SetFirstSpawn(PHUWMCCore plugin, SpawnModule spawn) {
            super(plugin, "setspawnfirsttime", "Set where brand-new players arrive (once)", List.of(), "spawn", SET);
            this.spawn = spawn;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            spawn.store().set(SpawnStore.FIRST, player.getLocation());
            messages().send(sender, "spawn.set-first");
        }
    }

    /** /setspawn [name] */
    static final class SetSpawn extends CoreCommand {
        private final SpawnModule spawn;

        SetSpawn(PHUWMCCore plugin, SpawnModule spawn) {
            super(plugin, "setspawn", "Set a spawn point where you stand", List.of(), "spawn", SET);
            this.spawn = spawn;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player player = requirePlayer(sender);
            if (player == null) {
                return;
            }
            String name = args.length >= 1 ? args[0].toLowerCase(Locale.ROOT) : SpawnStore.MAIN;
            if (!NAME.matcher(name).matches() || name.equals("reload")) {
                messages().send(sender, "spawn.invalid-name");
                return;
            }
            spawn.store().set(name, player.getLocation());
            messages().send(sender, name.equals(SpawnStore.MAIN) ? "spawn.set-main" : "spawn.set-named",
                    Placeholder.unparsed("name", name));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length != 1) {
                return List.of();
            }
            List<String> options = new ArrayList<>(spawn.isEnabled() ? spawn.store().names() : List.of());
            options.add(SpawnStore.MAIN);
            if (sender instanceof Player player) {
                options.add(player.getWorld().getName().toLowerCase(Locale.ROOT));
            }
            return options;
        }
    }

    /** /delspawn <name> */
    static final class DelSpawn extends CoreCommand {
        private final SpawnModule spawn;

        DelSpawn(PHUWMCCore plugin, SpawnModule spawn) {
            super(plugin, "delspawn", "Delete a spawn point", List.of(), "spawn", SET);
            this.spawn = spawn;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length != 1) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/delspawn <name>"));
                return;
            }
            String name = args[0].toLowerCase(Locale.ROOT);
            messages().send(sender, spawn.store().remove(name) ? "spawn.deleted" : "spawn.not-found",
                    Placeholder.unparsed("name", name));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 && spawn.isEnabled() ? spawn.store().names() : List.of();
        }
    }

    /** /serverinfo */
    static final class ServerInfo extends CoreCommand {
        private final SpawnModule spawn;

        ServerInfo(PHUWMCCore plugin, SpawnModule spawn) {
            super(plugin, "serverinfo", "Show server information", List.of(), "spawn", INFO);
            this.spawn = spawn;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (!spawn.settings().infoEnabled()) {
                messages().send(sender, "feature-disabled");
                return;
            }
            spawn.sendLines(sender, spawn.settings().info());
        }
    }
}
