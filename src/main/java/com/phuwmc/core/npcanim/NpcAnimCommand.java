package com.phuwmc.core.npcanim;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /npcanim: see which NPCs are animated and preview any animation on the nearest one. */
public final class NpcAnimCommand extends CoreCommand {

    public static final String ADMIN = "phuwmc.npcanim.admin";

    private final NpcAnimationsModule module;

    public NpcAnimCommand(PHUWMCCore plugin, NpcAnimationsModule module) {
        super(plugin, "npcanim", "Animated lobby NPCs", List.of("npcanimation", "npcanimations"), "npcanimations", ADMIN);
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> {
                messages().send(sender, "npcanim.status", Placeholder.unparsed("status", module.status()),
                        Placeholder.unparsed("model", module.modelLoaded() ? "loaded" : "not loaded"));
                List<String> npcs = module.animatedNpcs();
                messages().send(sender, npcs.isEmpty() ? "npcanim.no-npcs" : "npcanim.npcs",
                        Placeholder.unparsed("count", String.valueOf(npcs.size())), Placeholder.unparsed("npcs", String.join(", ", npcs)));
                if (module.info() != null) {
                    messages().send(sender, "npcanim.animations",
                            Placeholder.unparsed("idles", String.join(", ", module.info().names(true))),
                            Placeholder.unparsed("greetings", String.join(", ", module.info().names(false))));
                }
            }
            case "debug" -> {
                NpcAnimator.DEBUG_GLOBAL = args.length > 1 && args[1].contains("global");
                NpcAnimator.DEBUG_NO_BLEND = args.length > 1 && args[1].contains("noblend");
                sender.sendMessage("npcanim debug: global=" + NpcAnimator.DEBUG_GLOBAL + " noblend=" + NpcAnimator.DEBUG_NO_BLEND);
            }
            case "play" -> {
                Player player = requirePlayer(sender);
                if (player == null) {
                    return;
                }
                if (args.length < 2 || module.info() == null || module.info().get(args[1]) == null) {
                    messages().send(sender, "npcanim.unknown", Placeholder.unparsed("animation", args.length < 2 ? "" : args[1]));
                    return;
                }
                Double speed = null;
                if (args.length >= 3) {
                    try {
                        speed = Double.parseDouble(args[2]);
                    } catch (NumberFormatException e) {
                        speed = null;
                    }
                }
                String npc = module.preview(player, args[1].toLowerCase(Locale.ROOT), speed);
                if (npc == null) {
                    messages().send(sender, "npcanim.none-near", Placeholder.unparsed("status", module.status()));
                } else if (npc.isEmpty()) {
                    messages().send(sender, "npcanim.not-played");
                } else {
                    messages().send(sender, "npcanim.played", Placeholder.unparsed("animation", args[1].toLowerCase(Locale.ROOT)),
                            Placeholder.unparsed("npc", npc));
                }
            }
            default -> messages().sendList(sender, "npcanim.help");
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("list", "play", "help");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("play") && module.info() != null) {
            return new ArrayList<>(module.info().all().keySet());
        }
        return List.of();
    }
}
