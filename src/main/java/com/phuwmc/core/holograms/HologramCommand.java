package com.phuwmc.core.holograms;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import com.phuwmc.core.holograms.animated.AnimatedHolograms;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /hologram: create and edit holograms in game. */
public final class HologramCommand extends CoreCommand {

    public static final String ADMIN = "phuwmc.hologram.admin";

    private static final List<String> SUBCOMMANDS = List.of("create", "delete", "list", "edit", "addline", "setline",
            "insertline", "removeline", "movehere", "teleport", "spacing", "files", "load", "unload", "export", "reload", "help");

    private final HologramModule holograms;

    public HologramCommand(PHUWMCCore plugin, HologramModule holograms) {
        super(plugin, "hologram", "Create and edit holograms", List.of("holo", "holograms"), "holograms", ADMIN);
        this.holograms = holograms;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        if (args.length == 0) {
            messages().sendList(sender, "hologram.help");
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "create" -> create(sender, args);
            case "delete", "remove" -> withHologram(sender, args, 2, "/hologram delete <name>", h -> {
                holograms.delete(h);
                messages().send(sender, "hologram.deleted", name(h));
            });
            case "list" -> list(sender);
            case "edit", "info" -> withHologram(sender, args, 2, "/hologram edit <name>", h -> edit(sender, h));
            case "addline" -> withHologram(sender, args, 3, "/hologram addline <name> <text>", h -> {
                h.lines.add(joinFrom(args, 2));
                holograms.changed(h);
                messages().send(sender, "hologram.line-added", name(h),
                        Placeholder.unparsed("line", String.valueOf(h.lines.size())));
            });
            case "setline" -> withLine(sender, args, true, "/hologram setline <name> <line> <text>", (h, index) -> {
                h.lines.set(index, joinFrom(args, 3));
                holograms.changed(h);
                messages().send(sender, "hologram.line-set", name(h), Placeholder.unparsed("line", String.valueOf(index + 1)));
            });
            case "insertline" -> insertLine(sender, args);
            case "removeline" -> withLine(sender, args, false, "/hologram removeline <name> <line>", (h, index) -> {
                if (h.lines.size() == 1) {
                    messages().send(sender, "hologram.last-line", name(h));
                    return;
                }
                h.lines.remove((int) index);
                holograms.changed(h);
                messages().send(sender, "hologram.line-removed", name(h), Placeholder.unparsed("line", String.valueOf(index + 1)));
            });
            case "files" -> files(sender);
            case "load" -> load(sender, args);
            case "unload" -> unload(sender, args);
            case "export" -> withHologram(sender, args, 2, "/hologram export <name>", h -> {
                try {
                    java.nio.file.Path out = holograms.export(h);
                    messages().send(sender, "hologram.exported", name(h),
                            Placeholder.unparsed("file", plugin.getDataFolder().toPath().relativize(out).toString().replace('\\', '/')));
                } catch (java.io.IOException e) {
                    messages().send(sender, "hologram.export-failed", name(h), Placeholder.unparsed("error", String.valueOf(e.getMessage())));
                }
            });
            case "movehere" -> {
                if (args.length >= 2 && holograms.get(args[1]) == null && animated().get(args[1]) != null) {
                    placeAnimated(sender, args[1]);
                    return;
                }
                withHologram(sender, args, 2, "/hologram movehere <name>", h -> {
                Player player = requirePlayer(sender);
                if (player != null) {
                    holograms.moveTo(h, player.getLocation());
                    messages().send(sender, "hologram.moved", name(h));
                }
                });
            }
            case "teleport", "tp" -> {
                if (args.length >= 2 && holograms.get(args[1]) == null && animated().get(args[1]) != null) {
                    teleportAnimated(sender, animated().get(args[1]));
                    return;
                }
                withHologram(sender, args, 2, "/hologram teleport <name>", h -> {
                Player player = requirePlayer(sender);
                Location location = holograms.locationOf(h);
                if (player == null) {
                    return;
                }
                if (location == null) {
                    messages().send(sender, "hologram.world-not-loaded", name(h));
                    return;
                }
                player.teleportAsync(location);
                });
            }
            case "spacing" -> withHologram(sender, args, 3, "/hologram spacing <name> <blocks>", h -> {
                double value;
                try {
                    value = Double.parseDouble(args[2]);
                } catch (NumberFormatException e) {
                    value = -1;
                }
                if (value < 0.05 || value > 5.0) {
                    messages().send(sender, "hologram.invalid-spacing");
                    return;
                }
                holograms.setSpacing(h, value);
                messages().send(sender, "hologram.spacing-set", name(h), Placeholder.unparsed("value", args[2]));
            });
            case "reload" -> messages().send(sender, switch (holograms.reload()) {
                case SUCCESS -> "reload-success";
                case WARNINGS -> "reload-warnings";
                case FAILED -> "reload-failed";
            }, Placeholder.unparsed("what", "holograms.yml and holograms/*.json"));
            default -> messages().sendList(sender, "hologram.help");
        }
    }

    private void create(CommandSender sender, String[] args) {
        Player player = requirePlayer(sender);
        if (player == null) {
            return;
        }
        if (args.length < 2) {
            usage(sender, "/hologram create <name> [first line]");
            return;
        }
        String name = args[1].toLowerCase(Locale.ROOT);
        if (!HologramModule.NAME.matcher(name).matches()) {
            messages().send(sender, "hologram.invalid-name");
            return;
        }
        if (holograms.get(name) != null) {
            messages().send(sender, "hologram.exists", Placeholder.unparsed("name", name));
            return;
        }
        String firstLine = args.length > 2 ? joinFrom(args, 2) : "<white>Edit me with /hologram setline " + name + " 1 <text>";
        // Place the top line just above eye level.
        Location at = player.getLocation().add(0, 2.2, 0);
        Hologram h = holograms.create(name, at, firstLine);
        messages().send(sender, "hologram.created", name(h));
    }

    private void insertLine(CommandSender sender, String[] args) {
        if (args.length < 4) {
            usage(sender, "/hologram insertline <name> <before line> <text>");
            return;
        }
        Hologram h = find(sender, args[1]);
        if (h == null) {
            return;
        }
        Integer index = parseLine(args[2], h.lines.size() + 1);
        if (index == null) {
            messages().send(sender, "hologram.invalid-line", Placeholder.unparsed("max", String.valueOf(h.lines.size() + 1)));
            return;
        }
        h.lines.add(index, joinFrom(args, 3));
        holograms.changed(h);
        messages().send(sender, "hologram.line-added", name(h), Placeholder.unparsed("line", String.valueOf(index + 1)));
    }

    // ---- Animated holograms (Creator Studio files) -----------------------------------

    private AnimatedHolograms animated() {
        return holograms.animated();
    }

    /** Every holograms/*.json file: loaded ones and ones with errors. */
    private void files(CommandSender sender) {
        AnimatedHolograms a = animated();
        if (a.all().isEmpty() && a.problems().isEmpty()) {
            messages().send(sender, "hologram.no-files");
            return;
        }
        messages().send(sender, "hologram.files-header", Placeholder.unparsed("count", String.valueOf(a.all().size() + a.problems().size())));
        for (AnimatedHolograms.Live l : a.all().values()) {
            sender.sendMessage(Component.text(" • ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(l.name(), NamedTextColor.LIGHT_PURPLE)
                            .clickEvent(ClickEvent.runCommand("/hologram teleport " + l.name()))
                            .hoverEvent(HoverEvent.showText(Component.text("Click to teleport"))))
                    .append(Component.text(" " + a.describe(l), NamedTextColor.GRAY))
                    .append(Component.space())
                    .append(button("[Reload]", NamedTextColor.GREEN, "Read the file again",
                            ClickEvent.runCommand("/hologram load " + l.name())))
                    .append(Component.space())
                    .append(button("[Move here]", NamedTextColor.AQUA, "Place it where you stand",
                            ClickEvent.runCommand("/hologram load " + l.name() + " here")))
                    .append(Component.space())
                    .append(button("[Unload]", NamedTextColor.RED, "Hide it (the file is kept)",
                            ClickEvent.runCommand("/hologram unload " + l.name()))));
        }
        a.problems().forEach((name, problem) -> sender.sendMessage(Component.text(" • ", NamedTextColor.DARK_GRAY)
                .append(Component.text(name, NamedTextColor.RED))
                .append(Component.text(" not loaded: " + problem, NamedTextColor.GRAY))));
    }

    /** /hologram load <file> [here]: (re)reads the file and shows it, placing it at the player if asked or if it has no location. */
    private void load(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, "/hologram load <file> [here]");
            return;
        }
        String name = args[1].toLowerCase(Locale.ROOT).replaceFirst("\\.json$", "");
        if (!AnimatedHolograms.NAME.matcher(name).matches()) {
            messages().send(sender, "hologram.invalid-name");
            return;
        }
        AnimatedHolograms.Live l = animated().reload(name);
        if (l == null) {
            messages().send(sender, "hologram.load-failed", Placeholder.unparsed("name", name),
                    Placeholder.unparsed("error", animated().problems().getOrDefault(name, "unknown error")));
            return;
        }
        boolean here = args.length > 2 && args[2].equalsIgnoreCase("here");
        if (here || l.model().location() == null) {
            if (!(sender instanceof Player)) {
                messages().send(sender, "hologram.needs-location", Placeholder.unparsed("name", name));
                return;
            }
            placeAnimated(sender, name);
            return;
        }
        if (!l.model().enabled()) {
            l = animated().setEnabled(name, true);
        }
        messages().send(sender, "hologram.loaded", Placeholder.unparsed("name", name),
                Placeholder.unparsed("count", String.valueOf(l == null ? 0 : l.model().elements().size())));
    }

    private void placeAnimated(CommandSender sender, String name) {
        Player player = requirePlayer(sender);
        if (player == null) {
            return;
        }
        AnimatedHolograms.Live l = animated().place(name.toLowerCase(Locale.ROOT), player.getLocation());
        if (l == null) {
            messages().send(sender, "hologram.load-failed", Placeholder.unparsed("name", name),
                    Placeholder.unparsed("error", animated().problems().getOrDefault(name, "unknown error")));
            return;
        }
        messages().send(sender, "hologram.placed", Placeholder.unparsed("name", l.name()));
    }

    private void unload(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, "/hologram unload <file>");
            return;
        }
        String name = args[1].toLowerCase(Locale.ROOT);
        if (animated().get(name) == null) {
            messages().send(sender, "hologram.not-found", Placeholder.unparsed("name", name));
            return;
        }
        animated().setEnabled(name, false);
        messages().send(sender, "hologram.unloaded", Placeholder.unparsed("name", name));
    }

    private void teleportAnimated(CommandSender sender, AnimatedHolograms.Live l) {
        Player player = requirePlayer(sender);
        if (player == null) {
            return;
        }
        var loc = l.model().location();
        org.bukkit.World world = loc == null ? null : org.bukkit.Bukkit.getWorld(loc.world());
        if (world == null) {
            messages().send(sender, "hologram.world-not-loaded", Placeholder.unparsed("name", l.name()));
            return;
        }
        player.teleportAsync(new Location(world, loc.x(), loc.y(), loc.z(), player.getYaw(), player.getPitch()));
    }

    private void list(CommandSender sender) {
        if (!animated().all().isEmpty()) {
            messages().send(sender, "hologram.files-hint", Placeholder.unparsed("count", String.valueOf(animated().all().size())));
        }
        if (holograms.all().isEmpty()) {
            messages().send(sender, "hologram.none");
            return;
        }
        messages().send(sender, "hologram.list-header", Placeholder.unparsed("count", String.valueOf(holograms.all().size())));
        for (Hologram h : holograms.all()) {
            Component line = Component.text(" • ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(h.name, NamedTextColor.AQUA)
                            .clickEvent(ClickEvent.runCommand("/hologram edit " + h.name))
                            .hoverEvent(HoverEvent.showText(Component.text("Click to edit"))))
                    .append(Component.text(String.format(Locale.ROOT, " %s %.1f, %.1f, %.1f (%d lines)",
                            h.world, h.x, h.y, h.z, h.lines.size()), NamedTextColor.GRAY));
            sender.sendMessage(line);
        }
    }

    /** A clickable editor: click a line to edit it, or the buttons to add, remove and move. */
    private void edit(CommandSender sender, Hologram h) {
        messages().send(sender, "hologram.edit-header", name(h));
        sender.sendMessage(Component.text(String.format(Locale.ROOT, "   %s %.2f, %.2f, %.2f   spacing %.2f   %s",
                h.world, h.x, h.y, h.z, holograms.spacingOf(h), holograms.isSpawned(h) ? "shown" : "not loaded"),
                NamedTextColor.GRAY));
        for (int i = 0; i < h.lines.size(); i++) {
            int number = i + 1;
            String raw = h.lines.get(i);
            Component line = Component.text(" " + number + ". ", NamedTextColor.DARK_GRAY)
                    .append(button("[✎]", NamedTextColor.YELLOW, "Edit this line",
                            ClickEvent.suggestCommand("/hologram setline " + h.name + " " + number + " " + raw)))
                    .append(Component.space())
                    .append(button("[✕]", NamedTextColor.RED, "Remove this line",
                            ClickEvent.runCommand("/hologram removeline " + h.name + " " + number)))
                    .append(Component.space())
                    .append(button("[+]", NamedTextColor.GREEN, "Insert a line above",
                            ClickEvent.suggestCommand("/hologram insertline " + h.name + " " + number + " ")))
                    .append(Component.text(" " + raw, NamedTextColor.WHITE));
            sender.sendMessage(line);
        }
        sender.sendMessage(Component.text("   ")
                .append(button("[Add line]", NamedTextColor.GREEN, "Add a line at the bottom",
                        ClickEvent.suggestCommand("/hologram addline " + h.name + " ")))
                .append(Component.space())
                .append(button("[Move here]", NamedTextColor.AQUA, "Move the hologram to where you stand",
                        ClickEvent.runCommand("/hologram movehere " + h.name)))
                .append(Component.space())
                .append(button("[Teleport]", NamedTextColor.AQUA, "Teleport to the hologram",
                        ClickEvent.runCommand("/hologram teleport " + h.name)))
                .append(Component.space())
                .append(button("[Spacing]", NamedTextColor.GOLD, "Change the gap between lines",
                        ClickEvent.suggestCommand("/hologram spacing " + h.name + " ")))
                .append(Component.space())
                .append(button("[Delete]", NamedTextColor.RED, "Delete this hologram",
                        ClickEvent.suggestCommand("/hologram delete " + h.name))));
    }

    private static Component button(String label, NamedTextColor color, String hover, ClickEvent click) {
        return Component.text(label, color).hoverEvent(HoverEvent.showText(Component.text(hover))).clickEvent(click);
    }

    private interface HologramAction {
        void run(Hologram h);
    }

    private interface LineAction {
        void run(Hologram h, Integer index);
    }

    private void withHologram(CommandSender sender, String[] args, int minArgs, String usage, HologramAction action) {
        if (args.length < minArgs) {
            usage(sender, usage);
            return;
        }
        Hologram h = find(sender, args[1]);
        if (h != null) {
            action.run(h);
        }
    }

    private void withLine(CommandSender sender, String[] args, boolean needsText, String usage, LineAction action) {
        if (args.length < (needsText ? 4 : 3)) {
            usage(sender, usage);
            return;
        }
        Hologram h = find(sender, args[1]);
        if (h == null) {
            return;
        }
        Integer index = parseLine(args[2], h.lines.size());
        if (index == null) {
            messages().send(sender, "hologram.invalid-line", Placeholder.unparsed("max", String.valueOf(h.lines.size())));
            return;
        }
        action.run(h, index);
    }

    /** Line numbers are 1-based for players; returns a 0-based index or null. */
    private static Integer parseLine(String input, int max) {
        try {
            int number = Integer.parseInt(input);
            return number >= 1 && number <= max ? number - 1 : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Hologram find(CommandSender sender, String name) {
        Hologram h = holograms.get(name);
        if (h == null) {
            messages().send(sender, "hologram.not-found", Placeholder.unparsed("name", name));
        }
        return h;
    }

    private void usage(CommandSender sender, String usage) {
        messages().send(sender, "usage", Placeholder.unparsed("usage", usage));
    }

    private static net.kyori.adventure.text.minimessage.tag.resolver.TagResolver name(Hologram h) {
        return Placeholder.unparsed("name", h.name);
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return SUBCOMMANDS;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && (sub.equals("load") || sub.equals("unload"))) {
            List<String> names = new ArrayList<>(animated().all().keySet());
            if (sub.equals("load")) {
                try (var files = java.nio.file.Files.list(animated().folder())) {
                    files.map(f -> f.getFileName().toString())
                            .filter(f -> f.endsWith(".json"))
                            .map(f -> f.substring(0, f.length() - 5).toLowerCase(Locale.ROOT))
                            .filter(n -> !names.contains(n))
                            .forEach(names::add);
                } catch (java.io.IOException | RuntimeException ignored) {
                    // Folder missing: nothing to suggest.
                }
            }
            return names;
        }
        if (args.length == 3 && sub.equals("load")) {
            return List.of("here");
        }
        if (args.length == 2 && !sub.equals("create") && !sub.equals("list") && !sub.equals("reload") && !sub.equals("files")) {
            List<String> names = new ArrayList<>();
            holograms.all().forEach(h -> names.add(h.name));
            if (sub.equals("teleport") || sub.equals("tp") || sub.equals("movehere")) {
                animated().all().keySet().stream().filter(n -> !names.contains(n)).forEach(names::add);
            }
            return names;
        }
        if (args.length == 3 && (sub.equals("setline") || sub.equals("removeline") || sub.equals("insertline"))) {
            Hologram h = holograms.get(args[1]);
            if (h != null) {
                List<String> numbers = new ArrayList<>();
                int max = sub.equals("insertline") ? h.lines.size() + 1 : h.lines.size();
                for (int i = 1; i <= max; i++) {
                    numbers.add(String.valueOf(i));
                }
                return numbers;
            }
        }
        return List.of();
    }
}
