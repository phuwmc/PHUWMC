package com.phuwmc.core.cosmetics;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.cosmetics.CosmeticsSettings.Cosmetic;
import com.phuwmc.core.cosmetics.CosmeticsSettings.Kind;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /wardrobe: go into the wardrobe (again: leave it).
 * Staff: /wardrobe setstand | removestand | give &lt;player&gt; &lt;kind&gt; &lt;key&gt; | take &lt;player&gt; &lt;kind&gt; &lt;key&gt;.
 */
public final class WardrobeCommand extends CoreCommand {

    static final String ADMIN = "phuwmc.wardrobe.admin";
    private static final List<String> KINDS = List.of("hat", "pet", "trail", "arrow", "win", "kill", "cage", "chat", "tag");

    private final CosmeticsModule module;

    public WardrobeCommand(PHUWMCCore plugin, CosmeticsModule module) {
        super(plugin, "wardrobe", "Try on hats, pets and other cosmetics", List.of(), "cosmetics", "phuwmc.wardrobe");
        this.module = module;
    }

    private static Kind kind(String word) {
        for (Kind k : Kind.values()) {
            if (k.id.equalsIgnoreCase(word) || k.section.equalsIgnoreCase(word) || (k.id + "s").equalsIgnoreCase(word)) {
                return k;
            }
        }
        return null;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "setstand", "removestand" -> {
                if (!require(sender, ADMIN)) {
                    return;
                }
                Player p = sub.equals("setstand") ? requirePlayer(sender) : null;
                if (sub.equals("setstand") && p == null) {
                    return;
                }
                try {
                    module.wardrobe().setStand(p == null ? null : p.getLocation());
                } catch (IOException e) {
                    plugin.messages().sendText(sender, "error", "Could not save data/wardrobe.yml: " + e.getMessage());
                    return;
                }
                plugin.messages().send(sender, p == null ? "cosmetics.wardrobe-stand-removed" : "cosmetics.wardrobe-stand-set",
                        Placeholder.unparsed("distance", String.valueOf(module.wardrobe().options().distance())));
            }
            case "give", "take" -> {
                if (!require(sender, ADMIN)) {
                    return;
                }
                if (args.length < 4) {
                    plugin.messages().sendText(sender, "info", "/wardrobe " + sub + " <player> <" + String.join("|", KINDS) + "> <name in cosmetics.yml>");
                    return;
                }
                Kind k = kind(args[2]);
                Cosmetic c = k == null ? null : module.settings().of(k).get(args[3].toLowerCase(Locale.ROOT));
                if (c == null) {
                    plugin.messages().sendText(sender, "error", "There is no " + args[2] + " called " + args[3] + " in cosmetics.yml.");
                    return;
                }
                OfflinePlayer target = plugin.getServer().getPlayerExact(args[1]);
                if (target == null) {
                    target = plugin.getServer().getOfflinePlayerIfCached(args[1]);
                }
                if (target == null) {
                    plugin.messages().sendText(sender, "error", "No player called " + args[1] + " has played here.");
                    return;
                }
                String name = target.getName() == null ? args[1] : target.getName();
                boolean give = sub.equals("give");
                (give ? module.give(target.getUniqueId(), c) : module.take(target.getUniqueId(), c)).whenComplete((changed, error) -> plugin.sync(() -> {
                    if (error != null) {
                        plugin.messages().sendText(sender, "error", "That could not be saved: " + error.getMessage());
                    } else if (Boolean.TRUE.equals(changed)) {
                        plugin.messages().sendText(sender, "success", (give ? "Gave " : "Took ") + c.name() + (give ? " to " : " from ") + name + ".");
                    } else {
                        plugin.messages().sendText(sender, "info", name + (give ? " already has " : " doesn't have ") + c.name() + ".");
                    }
                }));
            }
            default -> {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                if (module.inWardrobe(p.getUniqueId())) {
                    module.wardrobe().leave(p, true);
                    return;
                }
                module.openWardrobe(p);
            }
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            return List.of();
        }
        if (args.length == 1) {
            return List.of("setstand", "removestand", "give", "take");
        }
        boolean gives = args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("take");
        if (gives && args.length == 2) {
            return visiblePlayers(sender);
        }
        if (gives && args.length == 3) {
            return KINDS;
        }
        if (gives && args.length == 4) {
            Kind k = kind(args[2]);
            return k == null || module.settings() == null ? List.of() : new ArrayList<>(module.settings().of(k).keySet());
        }
        return List.of();
    }
}
