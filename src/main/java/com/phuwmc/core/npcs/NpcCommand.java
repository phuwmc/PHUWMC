package com.phuwmc.core.npcs;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * /npc: create and change NPCs in game.
 * <pre>
 * /npc create &lt;id&gt; [skin]    /npc remove &lt;id&gt;    /npc list    /npc info &lt;id&gt;    /npc tp &lt;id&gt;
 * /npc movehere &lt;id&gt;         /npc skin &lt;id&gt; &lt;player|none&gt;     /npc name &lt;id&gt; &lt;text|none&gt;
 * /npc pose &lt;id&gt; &lt;pose&gt;      /npc look &lt;id&gt; &lt;on|off&gt; [range]  /npc equip &lt;id&gt; &lt;slot|clear&gt;
 * /npc cmd &lt;id&gt; add &lt;player|console&gt; &lt;command...&gt;   /npc cmd &lt;id&gt; clear
 * /npc msg &lt;id&gt; add &lt;text...&gt;   /npc msg &lt;id&gt; clear    /npc reload
 * </pre>
 */
public final class NpcCommand extends CoreCommand {

    private static final List<String> SUBS = List.of("create", "remove", "list", "info", "tp", "movehere", "skin", "name",
            "pose", "look", "equip", "cmd", "msg", "holo", "greet", "sound", "cooldown", "reload");
    private static final List<String> SLOTS = List.of("hand", "off_hand", "head", "chest", "legs", "feet");

    private final NpcModule m;

    public NpcCommand(PHUWMCCore plugin, NpcModule module) {
        super(plugin, "npc", "Create and manage NPCs", List.of("npcs"), "npcs", NpcModule.ADMIN);
        this.m = module;
    }

    private void say(CommandSender to, String key, String... pairs) {
        var tags = new ArrayList<net.kyori.adventure.text.minimessage.tag.resolver.TagResolver>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            tags.add(Placeholder.unparsed(pairs[i], pairs[i + 1]));
        }
        messages().send(to, "npcs." + key, tags.toArray(new net.kyori.adventure.text.minimessage.tag.resolver.TagResolver[0]));
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("help") || !SUBS.contains(sub)) {
            messages().sendList(sender, "npcs.help");
            return;
        }
        if (sub.equals("list")) {
            if (m.all().isEmpty()) {
                say(sender, "none");
                return;
            }
            List<String> ids = new ArrayList<>();
            m.all().forEach(n -> ids.add(n.id));
            say(sender, "list", "count", String.valueOf(ids.size()), "ids", String.join(", ", ids));
            return;
        }
        if (sub.equals("reload")) {
            say(sender, "reloaded", "result", String.valueOf(m.reload()));
            return;
        }
        if (args.length < 2) {
            messages().sendList(sender, "npcs.help");
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (sub.equals("create")) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            if (!id.matches("[a-z0-9_-]{1,32}")) {
                say(sender, "bad-id");
                return;
            }
            if (m.get(id) != null) {
                say(sender, "exists", "id", id);
                return;
            }
            Npc n = m.create(id, p.getLocation());
            if (args.length >= 3) {
                n.skin = args[2];
                m.changed(n);
            }
            say(sender, "created", "id", id);
            return;
        }
        Npc n = m.get(id);
        if (n == null) {
            say(sender, "unknown", "id", id);
            return;
        }
        String rest = args.length > 2 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "";
        switch (sub) {
            case "remove" -> {
                m.remove(n);
                say(sender, "removed", "id", id);
            }
            case "info" -> {
                Location l = n.location;
                messages().sendList(sender, "npcs.info", Placeholder.unparsed("id", n.id),
                        Placeholder.component("name", Text.parse(n.name.isBlank() ? "<gray>-" : n.name)),
                        Placeholder.unparsed("skin", n.skin.isBlank() ? "default" : n.skin),
                        Placeholder.unparsed("pose", n.pose),
                        Placeholder.unparsed("look", n.lookAtPlayers ? "on (" + n.lookRange + " blocks)" : "off"),
                        Placeholder.unparsed("where", l.getWorld().getName() + " " + l.getBlockX() + ", " + l.getBlockY() + ", " + l.getBlockZ()),
                        Placeholder.unparsed("commands", String.valueOf(n.commands.size())),
                        Placeholder.unparsed("messages", String.valueOf(n.messages.size())),
                        Placeholder.unparsed("spawned", m.entity(n) != null ? "yes" : "no (chunk not loaded)"),
                        Placeholder.unparsed("holo", String.valueOf(n.hologram.size())),
                        Placeholder.unparsed("greet", n.greet ? "yes" : "no"));
            }
            case "tp" -> {
                Player p = requirePlayer(sender);
                if (p != null) {
                    p.teleportAsync(n.location);
                }
            }
            case "movehere" -> {
                Player p = requirePlayer(sender);
                if (p != null) {
                    n.location = p.getLocation().clone();
                    m.changed(n);
                    say(sender, "moved", "id", id);
                }
            }
            case "skin" -> {
                if (rest.isBlank() || !rest.matches("[A-Za-z0-9_]{1,16}")) {
                    say(sender, "bad-skin");
                    return;
                }
                n.skin = rest.equalsIgnoreCase("none") ? "" : rest;
                m.changed(n);
                say(sender, "skin-set", "id", id, "skin", n.skin.isBlank() ? "default" : n.skin);
            }
            case "name" -> {
                if (rest.isBlank()) {
                    usage(sender, "/npc name <id> <text|none>");
                    return;
                }
                n.name = rest.equalsIgnoreCase("none") ? "" : rest;
                n.showName = !n.name.isBlank();
                m.changed(n);
                say(sender, "changed", "id", id);
            }
            case "pose" -> {
                String pose = rest.toLowerCase(Locale.ROOT);
                if (!NpcModule.POSES.contains(pose)) {
                    say(sender, "bad-pose", "poses", String.join(", ", NpcModule.POSES));
                    return;
                }
                n.pose = pose;
                m.changed(n);
                say(sender, "changed", "id", id);
            }
            case "look" -> {
                if (args.length < 3) {
                    usage(sender, "/npc look <id> <on|off> [range]");
                    return;
                }
                n.lookAtPlayers = args[2].equalsIgnoreCase("on");
                if (args.length >= 4) {
                    try {
                        n.lookRange = Math.max(1, Math.min(64, Double.parseDouble(args[3])));
                    } catch (NumberFormatException e) {
                        usage(sender, "/npc look <id> <on|off> [range]");
                        return;
                    }
                }
                m.changed(n);
                say(sender, "changed", "id", id);
            }
            case "equip" -> {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                String slot = rest.toLowerCase(Locale.ROOT);
                if (slot.equals("clear")) {
                    n.equipment.clear();
                } else if (SLOTS.contains(slot)) {
                    EquipmentSlot es = EquipmentSlot.valueOf(slot.toUpperCase(Locale.ROOT));
                    ItemStack hand = p.getInventory().getItemInMainHand();
                    if (hand.getType().isAir()) {
                        n.equipment.remove(es);
                    } else {
                        n.equipment.put(es, hand.clone());
                    }
                } else {
                    say(sender, "bad-slot", "slots", String.join(", ", SLOTS));
                    return;
                }
                m.changed(n);
                say(sender, "changed", "id", id);
            }
            case "cmd" -> {
                if (args.length >= 3 && args[2].equalsIgnoreCase("clear")) {
                    n.commands.clear();
                } else if (args.length >= 5 && args[2].equalsIgnoreCase("add")
                        && (args[3].equalsIgnoreCase("player") || args[3].equalsIgnoreCase("console"))) {
                    n.commands.add(new Npc.ClickCommand(args[3].toLowerCase(Locale.ROOT),
                            String.join(" ", Arrays.copyOfRange(args, 4, args.length))));
                } else {
                    usage(sender, "/npc cmd <id> add <player|console> <command>  or  /npc cmd <id> clear");
                    return;
                }
                m.changed(n);
                say(sender, "changed", "id", id);
            }
            case "msg" -> {
                if (args.length >= 3 && args[2].equalsIgnoreCase("clear")) {
                    n.messages.clear();
                } else if (args.length >= 4 && args[2].equalsIgnoreCase("add")) {
                    n.messages.add(String.join(" ", Arrays.copyOfRange(args, 3, args.length)));
                } else {
                    usage(sender, "/npc msg <id> add <text>  or  /npc msg <id> clear");
                    return;
                }
                m.changed(n);
                say(sender, "changed", "id", id);
            }
            case "holo" -> {
                if (args.length >= 3 && args[2].equalsIgnoreCase("clear")) {
                    n.hologram.clear();
                } else if (args.length >= 4 && args[2].equalsIgnoreCase("add")) {
                    n.hologram.add(String.join(" ", Arrays.copyOfRange(args, 3, args.length)));
                } else if (args.length == 4 && args[2].equalsIgnoreCase("height")) {
                    try {
                        n.hologramHeight = Math.max(-2, Math.min(5, Double.parseDouble(args[3])));
                    } catch (NumberFormatException e) {
                        usage(sender, "/npc holo <id> height <blocks>");
                        return;
                    }
                } else {
                    usage(sender, "/npc holo <id> add <text>  |  clear  |  height <blocks>");
                    return;
                }
                m.changed(n);
                say(sender, "changed", "id", id);
            }
            case "greet" -> {
                if (args.length < 3) {
                    usage(sender, "/npc greet <id> <on|off> [message]");
                    return;
                }
                n.greet = args[2].equalsIgnoreCase("on");
                if (args.length >= 4) {
                    n.greeting.clear();
                    n.greeting.add(String.join(" ", Arrays.copyOfRange(args, 3, args.length)));
                }
                m.changed(n);
                say(sender, "changed", "id", id);
            }
            case "sound" -> {
                if (rest.isBlank()) {
                    usage(sender, "/npc sound <id> <sound|none>");
                    return;
                }
                n.clickSound = rest.equalsIgnoreCase("none") ? "" : rest;
                m.changed(n);
                say(sender, "changed", "id", id);
            }
            case "cooldown" -> {
                try {
                    n.cooldown = Math.max(0, Math.min(3600, Double.parseDouble(rest)));
                } catch (NumberFormatException e) {
                    usage(sender, "/npc cooldown <id> <seconds>");
                    return;
                }
                m.changed(n);
                say(sender, "changed", "id", id);
            }
            default -> messages().sendList(sender, "npcs.help");
        }
    }

    private void usage(CommandSender sender, String usage) {
        messages().send(sender, "usage", Placeholder.unparsed("usage", usage));
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return SUBS;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && !sub.equals("create") && !sub.equals("list") && !sub.equals("reload")) {
            List<String> ids = new ArrayList<>();
            m.all().forEach(n -> ids.add(n.id));
            return ids;
        }
        if (args.length == 3) {
            return switch (sub) {
                case "pose" -> NpcModule.POSES;
                case "look" -> List.of("on", "off");
                case "equip" -> {
                    List<String> o = new ArrayList<>(SLOTS);
                    o.add("clear");
                    yield o;
                }
                case "cmd", "msg" -> List.of("add", "clear");
                case "holo" -> List.of("add", "clear", "height");
                case "greet" -> List.of("on", "off");
                case "sound" -> List.of("none", "minecraft:entity.villager.yes", "minecraft:block.note_block.pling");
                case "skin", "create" -> visiblePlayers(sender);
                default -> List.of();
            };
        }
        if (args.length == 4 && sub.equals("cmd") && args[2].equalsIgnoreCase("add")) {
            return List.of("player", "console");
        }
        return List.of();
    }
}
