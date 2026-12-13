package com.phuwmc.core.logos;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.holograms.HologramModule;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** /logo: place, move, resize, turn and remove the floating logos. */
public final class LogoCommand extends CoreCommand {

    public static final String ADMIN = "phuwmc.logo.admin";

    private static final List<String> SUBCOMMANDS = List.of("list", "place", "move", "nudge", "size", "rotate", "flip", "remove", "teleport", "reload", "help");
    private static final List<String> DIRECTIONS = List.of("up", "down", "north", "south", "east", "west");

    private final LogosModule logos;

    public LogoCommand(PHUWMCCore plugin, LogosModule logos) {
        super(plugin, "logo", "Place floating logos", List.of("logos"), "logos", ADMIN);
        this.logos = logos;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        if (args.length == 0) {
            messages().sendList(sender, "logo.help");
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "list" -> list(sender);
            case "place", "create" -> place(sender, args);
            case "move", "movehere" -> with(sender, args, 2, "/logo move <name>", p -> {
                Player player = player(sender);
                if (player != null) {
                    logos.moveTo(p, player.getLocation());
                    messages().send(sender, "logo.moved", name(p));
                }
            });
            case "nudge" -> nudge(sender, args);
            case "size", "scale" -> with(sender, args, 3, "/logo size <name> <blocks wide>", p -> {
                Double size = number(args[2]);
                if (size == null || size < 0.5 || size > 64) {
                    messages().send(sender, "logo.invalid-size");
                    return;
                }
                p.size = size;
                logos.changed(p);
                messages().send(sender, "logo.size-set", name(p), Placeholder.unparsed("size", trim(size)));
            });
            case "rotate", "face" -> with(sender, args, 3, "/logo rotate <name> <north|south|east|west|degrees>", p -> {
                Float yaw = HologramModule.yawOf(args[2]);
                if (yaw == null) {
                    messages().send(sender, "logo.invalid-direction");
                    return;
                }
                p.yaw = yaw;
                logos.changed(p);
                messages().send(sender, "logo.rotated", name(p), Placeholder.unparsed("direction", HologramModule.describeYaw(yaw)));
            });
            case "flip", "turn" -> with(sender, args, 2, "/logo flip <name>", p -> {
                // Turns it round, so the side players see becomes the front (a 3D logo reads backwards from behind).
                p.yaw = HologramModule.normalizeYaw(p.yaw + 180f);
                logos.changed(p);
                messages().send(sender, "logo.rotated", name(p), Placeholder.unparsed("direction", HologramModule.describeYaw(p.yaw)));
            });
            case "remove", "delete" -> with(sender, args, 2, "/logo remove <name>", p -> {
                logos.remove(p);
                messages().send(sender, "logo.removed", name(p));
            });
            case "teleport", "tp" -> with(sender, args, 2, "/logo teleport <name>", p -> {
                Player player = player(sender);
                if (player == null) {
                    return;
                }
                Location at = logos.locationOf(p);
                if (at == null) {
                    messages().send(sender, "logo.world-not-loaded", name(p));
                    return;
                }
                player.teleportAsync(at);
            });
            case "reload" -> messages().send(sender, switch (logos.reload()) {
                case SUCCESS -> "reload-success";
                case WARNINGS -> "reload-warnings";
                case FAILED -> "reload-failed";
            }, Placeholder.unparsed("what", "logos.yml and the pictures in logos/"));
            default -> messages().sendList(sender, "logo.help");
        }
    }

    private void list(CommandSender sender) {
        var images = logos.images();
        if (images.isEmpty()) {
            messages().send(sender, "logo.no-images");
        } else {
            messages().send(sender, "logo.images", Placeholder.unparsed("count", String.valueOf(images.size())),
                    Placeholder.unparsed("images", String.join(", ", images.keySet().stream().sorted().toList())));
        }
        var all = logos.all();
        if (all.isEmpty()) {
            messages().send(sender, "logo.none");
            return;
        }
        messages().send(sender, "logo.list-header", Placeholder.unparsed("count", String.valueOf(all.size())));
        for (LogosModule.Placed p : all) {
            messages().send(sender, "logo.list-entry", name(p), Placeholder.unparsed("image", p.image),
                    Placeholder.unparsed("world", p.world), Placeholder.unparsed("x", String.valueOf((int) Math.floor(p.x))),
                    Placeholder.unparsed("y", String.valueOf((int) Math.floor(p.y))), Placeholder.unparsed("z", String.valueOf((int) Math.floor(p.z))),
                    Placeholder.unparsed("size", trim(p.size)));
        }
    }

    private void place(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, "/logo place <picture> [blocks wide] [name]");
            return;
        }
        Player player = player(sender);
        if (player == null) {
            return;
        }
        String image = args[1].toLowerCase(Locale.ROOT);
        if (!logos.images().containsKey(image)) {
            messages().send(sender, "logo.no-image", Placeholder.unparsed("image", image));
            return;
        }
        double size = logos.settings().defaultSize();
        if (args.length >= 3) {
            Double given = number(args[2]);
            if (given == null || given < 0.5 || given > 64) {
                messages().send(sender, "logo.invalid-size");
                return;
            }
            size = given;
        }
        String name = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : logos.freeName(image);
        if (!LogoImages.NAME.matcher(name).matches()) {
            messages().send(sender, "logo.invalid-name");
            return;
        }
        if (logos.get(name) != null) {
            messages().send(sender, "logo.exists", Placeholder.unparsed("name", name));
            return;
        }
        // Three blocks above the feet, so it floats over the player (or the NPC they stand on); turned to the nearest 15 degrees.
        Location at = player.getLocation().add(0, 3, 0);
        float yaw = HologramModule.normalizeYaw(Math.round(player.getLocation().getYaw() / 15f) * 15f);
        LogosModule.Placed p = logos.place(name, image, at, yaw, size);
        messages().send(sender, "logo.placed", name(p), Placeholder.unparsed("size", trim(size)));
        if (!logos.inPack(image)) {
            messages().send(sender, "logo.not-in-pack", Placeholder.unparsed("image", image));
        }
    }

    private void nudge(CommandSender sender, String[] args) {
        with(sender, args, 3, "/logo nudge <name> <up|down|north|south|east|west> [blocks]", p -> {
            String direction = args[2].toLowerCase(Locale.ROOT);
            double blocks = 0.5;
            if (args.length >= 4) {
                Double given = number(args[3]);
                if (given == null || Math.abs(given) > 64) {
                    usage(sender, "/logo nudge <name> <up|down|north|south|east|west> [blocks]");
                    return;
                }
                blocks = given;
            }
            switch (direction) {
                case "up" -> p.y += blocks;
                case "down" -> p.y -= blocks;
                case "north" -> p.z -= blocks;
                case "south" -> p.z += blocks;
                case "east" -> p.x += blocks;
                case "west" -> p.x -= blocks;
                default -> {
                    usage(sender, "/logo nudge <name> <up|down|north|south|east|west> [blocks]");
                    return;
                }
            }
            logos.changed(p);
            messages().send(sender, "logo.nudged", name(p), Placeholder.unparsed("blocks", trim(blocks)), Placeholder.unparsed("direction", direction));
        });
    }

    private void with(CommandSender sender, String[] args, int minArgs, String usage, Consumer<LogosModule.Placed> action) {
        if (args.length < minArgs) {
            usage(sender, usage);
            return;
        }
        LogosModule.Placed p = logos.get(args[1].toLowerCase(Locale.ROOT));
        if (p == null) {
            messages().send(sender, "logo.not-found", Placeholder.unparsed("name", args[1]));
            return;
        }
        action.accept(p);
    }

    private Player player(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        messages().send(sender, "player-only");
        return null;
    }

    private void usage(CommandSender sender, String usage) {
        messages().send(sender, "usage", Placeholder.unparsed("usage", usage));
    }

    private static TagResolver name(LogosModule.Placed p) {
        return Placeholder.unparsed("name", p.name);
    }

    private static Double number(String text) {
        try {
            double v = Double.parseDouble(text);
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(Math.round(v * 100) / 100.0);
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return SUBCOMMANDS;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && (sub.equals("place") || sub.equals("create"))) {
            return new ArrayList<>(logos.images().keySet());
        }
        if (args.length == 2 && !sub.equals("list") && !sub.equals("reload") && !sub.equals("help")) {
            List<String> names = new ArrayList<>();
            logos.all().forEach(p -> names.add(p.name));
            return names;
        }
        if (args.length == 3 && sub.equals("nudge")) {
            return DIRECTIONS;
        }
        if (args.length == 3 && (sub.equals("rotate") || sub.equals("face"))) {
            return List.of("north", "south", "east", "west");
        }
        return List.of();
    }
}
