package com.phuwmc.core.particleareas;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * /particlearea create <name> (from the WorldEdit selection, or pos1/pos2), pos1, pos2,
 * delete <name>, list, set <name> <particle> [#colour] [density].
 */
public final class ParticleAreaCommand extends CoreCommand {

    private final ParticleAreasModule module;
    /** pos1/pos2 per player: world name and block coordinates. */
    private final Map<UUID, Location> pos1 = new HashMap<>();
    private final Map<UUID, Location> pos2 = new HashMap<>();

    public ParticleAreaCommand(PHUWMCCore plugin, ParticleAreasModule module) {
        super(plugin, "particlearea", "Make an area glow with particles", List.of("particleareas", "parea"), "particleareas",
                "phuwmc.particleareas.admin");
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        switch (sub) {
            case "pos1", "pos2" -> {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                Location at = p.getLocation().getBlock().getLocation();
                (sub.equals("pos1") ? pos1 : pos2).put(p.getUniqueId(), at);
                sender.sendMessage(Text.parse("<green>" + (sub.equals("pos1") ? "First" : "Second") + " corner set to <white>"
                        + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ() + "</white>."));
            }
            case "create" -> {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                if (args.length < 2 || !args[1].matches("[A-Za-z0-9_-]{1,32}")) {
                    sender.sendMessage(Text.parse("<red>Usage: /particlearea create <name>  <gray>(select the box with the WorldEdit wand, or /particlearea pos1 and pos2)"));
                    return;
                }
                if (module.fileName(args[1]) != null) {
                    sender.sendMessage(Text.parse("<red>There is already an area called " + Text.escape(args[1]) + ". /particlearea delete it first."));
                    return;
                }
                int[][] box = worldEditSelection(p);
                String from = "your WorldEdit selection";
                if (box == null) {
                    Location a = pos1.get(p.getUniqueId()), b = pos2.get(p.getUniqueId());
                    if (a == null || b == null || a.getWorld() != p.getWorld() || b.getWorld() != p.getWorld()) {
                        sender.sendMessage(Text.parse("<red>Select the box first: the WorldEdit wand, or /particlearea pos1 and pos2 in this world."));
                        return;
                    }
                    box = new int[][] {{a.getBlockX(), a.getBlockY(), a.getBlockZ()}, {b.getBlockX(), b.getBlockY(), b.getBlockZ()}};
                    from = "pos1 and pos2";
                }
                String problem = module.create(args[1], p.getWorld(), box[0], box[1]);
                if (problem != null) {
                    sender.sendMessage(Text.parse("<red>" + Text.escape(problem)));
                    return;
                }
                int volume = (Math.abs(box[0][0] - box[1][0]) + 1) * (Math.abs(box[0][1] - box[1][1]) + 1) * (Math.abs(box[0][2] - box[1][2]) + 1);
                sender.sendMessage(Text.parse("<green>Area <white>" + Text.escape(args[1]) + "</white> made from " + from + " ("
                        + volume + " blocks). Change its look with /particlearea set " + Text.escape(args[1]) + " <particle> [#colour] [density]"));
            }
            case "delete", "remove" -> {
                String name = args.length > 1 ? module.fileName(args[1]) : null;
                if (name == null) {
                    sender.sendMessage(Text.parse("<red>Usage: /particlearea delete <name>  <gray>(see /particlearea list)"));
                    return;
                }
                String problem = module.delete(name);
                sender.sendMessage(Text.parse(problem == null ? "<green>Area <white>" + Text.escape(name) + "</white> deleted." : "<red>" + Text.escape(problem)));
            }
            case "set" -> {
                String name = args.length > 2 ? module.fileName(args[1]) : null;
                if (name == null) {
                    sender.sendMessage(Text.parse("<red>Usage: /particlearea set <name> <particle> [#colour] [density]  <gray>(e.g. dust #FFAA00 0.15)"));
                    return;
                }
                String particle = args[2].toLowerCase(Locale.ROOT).replace("minecraft:", "");
                String why = ParticleAreasModule.particleProblem(particle);
                if (why != null) {
                    sender.sendMessage(Text.parse("<red>" + Text.escape(why)));
                    return;
                }
                String color = null;
                Double density = null;
                for (int i = 3; i < args.length; i++) {
                    if (args[i].matches("#?[0-9A-Fa-f]{6}")) {
                        color = "#" + args[i].replace("#", "").toUpperCase(Locale.ROOT);
                    } else {
                        try {
                            density = Math.max(0.01, Math.min(5.0, Double.parseDouble(args[i])));
                        } catch (NumberFormatException e) {
                            sender.sendMessage(Text.parse("<red>\"" + Text.escape(args[i]) + "\" is not a colour (#FFAA00) or a density (0.15)."));
                            return;
                        }
                    }
                }
                String problem = module.set(name, particle, color, density);
                sender.sendMessage(Text.parse(problem == null ? "<green>Area <white>" + Text.escape(name) + "</white> now uses " + particle
                        + (color != null ? " " + color : "") + (density != null ? ", density " + density : "") + "." : "<red>" + Text.escape(problem)));
            }
            case "list" -> {
                if (module.areas().isEmpty()) {
                    sender.sendMessage(Text.parse("<gray>No particle areas yet. /particlearea create <name>"));
                    return;
                }
                sender.sendMessage(Text.parse("<primary>Particle areas (" + module.areas().size() + "):"));
                for (ParticleAreasModule.Area a : module.areas().values()) {
                    sender.sendMessage(Text.parse("<gray>- <white>" + Text.escape(a.name()) + "</white> in " + Text.escape(a.world()) + ": "
                            + a.x1() + " " + a.y1() + " " + a.z1() + " to " + a.x2() + " " + a.y2() + " " + a.z2()
                            + " <dark_gray>(" + a.look().particle().getKey().getKey() + ")"));
                }
            }
            default -> sender.sendMessage(Text.parse("<primary>/particlearea create <name><gray>, </gray>pos1<gray>, </gray>pos2<gray>, </gray>"
                    + "set <name> <particle> [#colour] [density]<gray>, </gray>delete <name><gray>, </gray>list"));
        }
    }

    /**
     * The player's WorldEdit (or FastAsyncWorldEdit) selection in their world as two corners, or null when
     * WorldEdit is missing or nothing is selected. Reflection, so Nano Games needs no WorldEdit to build or run.
     */
    public static int[][] worldEditSelection(Player p) {
        if (Bukkit.getPluginManager().getPlugin("WorldEdit") == null && Bukkit.getPluginManager().getPlugin("FastAsyncWorldEdit") == null) {
            return null;
        }
        try {
            Class<?> adapter = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter");
            Object wePlayer = adapter.getMethod("adapt", Player.class).invoke(null, p);
            Object weWorld = adapter.getMethod("adapt", World.class).invoke(null, p.getWorld());
            Class<?> we = Class.forName("com.sk89q.worldedit.WorldEdit");
            Object instance = we.getMethod("getInstance").invoke(null);
            Object sessions = we.getMethod("getSessionManager").invoke(instance);
            Method get = null;
            for (Method m : sessions.getClass().getMethods()) {
                if (m.getName().equals("get") && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].isInstance(wePlayer)) {
                    get = m;
                    break;
                }
            }
            if (get == null) {
                return null;
            }
            Object session = get.invoke(sessions, wePlayer);
            Method selection = null;
            for (Method m : session.getClass().getMethods()) {
                if (m.getName().equals("getSelection") && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].isInstance(weWorld)) {
                    selection = m;
                    break;
                }
            }
            if (selection == null) {
                return null;
            }
            Object region = selection.invoke(session, weWorld);
            return new int[][] {point(region.getClass().getMethod("getMinimumPoint").invoke(region)),
                    point(region.getClass().getMethod("getMaximumPoint").invoke(region))};
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // Incomplete selection (IncompleteRegionException arrives wrapped) or an unknown WorldEdit version.
            return null;
        }
    }

    private static int[] point(Object v) throws ReflectiveOperationException {
        return new int[] {coord(v, "x"), coord(v, "y"), coord(v, "z")};
    }

    private static int coord(Object v, String axis) throws ReflectiveOperationException {
        try {
            return ((Number) v.getClass().getMethod(axis).invoke(v)).intValue();
        } catch (NoSuchMethodException e) {
            return ((Number) v.getClass().getMethod("get" + axis.toUpperCase(Locale.ROOT)).invoke(v)).intValue();
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("create", "pos1", "pos2", "set", "delete", "list");
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("delete") || args[0].equalsIgnoreCase("set"))) {
            List<String> names = new ArrayList<>();
            module.areas().values().forEach(a -> names.add(a.name()));
            return names;
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("set")) {
            List<String> out = new ArrayList<>();
            for (var particle : Registry.PARTICLE_TYPE) {
                NamespacedKey key = particle.getKey();
                if (ParticleAreasModule.particleProblem(key.getKey()) == null) {
                    out.add(key.getKey());
                }
            }
            return out;
        }
        return List.of();
    }
}
