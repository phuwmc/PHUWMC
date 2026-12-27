package com.phuwmc.core.cosmetics;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** /cosmetics [win|cages]: the cosmetics menu. */
public final class CosmeticsCommand extends CoreCommand {

    private final CosmeticsModule module;

    public CosmeticsCommand(PHUWMCCore plugin, CosmeticsModule module) {
        super(plugin, "cosmetics", "Win effects and cages", List.of("cosmetic"), "cosmetics", "phuwmc.cosmetics");
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        Player p = requirePlayer(sender);
        if (p == null) {
            return;
        }
        String page = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        module.playOpenSound(p);
        switch (page) {
            case "win", "wins", "win-effects", "effects" -> module.openPage(p, CosmeticsSettings.Kind.WIN);
            case "kill", "kills", "kill-effects" -> module.openPage(p, CosmeticsSettings.Kind.KILL);
            case "cage", "cages" -> module.openPage(p, CosmeticsSettings.Kind.CAGE);
            case "trail", "trails" -> module.openPage(p, CosmeticsSettings.Kind.TRAIL);
            case "arrow", "arrows", "arrow-trails", "arrowtrails" -> module.openPage(p, CosmeticsSettings.Kind.ARROW);
            case "hat", "hats" -> module.openPage(p, CosmeticsSettings.Kind.HAT);
            case "pet", "pets" -> module.openPage(p, CosmeticsSettings.Kind.PET);
            case "chat", "chatcolor", "chatcolors", "chat-colors", "chat-colours", "colours", "colors" -> module.openPage(p, CosmeticsSettings.Kind.CHAT);
            case "tag", "tags" -> module.openPage(p, CosmeticsSettings.Kind.TAG);
            default -> module.openMain(p);
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? List.of("win-effects", "kill-effects", "cages", "trails", "arrow-trails", "chat-colors", "hats", "pets", "tags") : List.of();
    }

    /** /collection: every tag there is. */
    public static CoreCommand collection(PHUWMCCore plugin, CosmeticsModule module) {
        return new CoreCommand(plugin, "collection", "Every tag, and how to get it", List.of("tagcollection"), "cosmetics", "phuwmc.cosmetics") {
            @Override
            protected void run(CommandSender sender, String[] args) {
                Player p = requirePlayer(sender);
                if (p != null && !module.comingSoon(p, CosmeticsSettings.Kind.TAG)) {
                    module.tags().openAll(p, 0);
                }
            }
        };
    }

    /** /tags: the tags page straight away. */
    public static CoreCommand tags(PHUWMCCore plugin, CosmeticsModule module) {
        return new CoreCommand(plugin, "tags", "Choose the tags in front of your name", List.of("tag"), "cosmetics", "phuwmc.cosmetics") {
            @Override
            protected void run(CommandSender sender, String[] args) {
                Player p = requirePlayer(sender);
                if (p != null) {
                    module.openPage(p, CosmeticsSettings.Kind.TAG);
                }
            }
        };
    }
}
