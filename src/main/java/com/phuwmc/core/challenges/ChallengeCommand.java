package com.phuwmc.core.challenges;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.ReloadResult;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /challenge — status for everyone, start and stop for staff. */
final class ChallengeCommand extends CoreCommand {

    private final ChallengesModule module;

    ChallengeCommand(PHUWMCCore plugin, ChallengesModule module) {
        super(plugin, "challenge", "See or run a random event challenge", List.of("challenges"), "challenges",
                ChallengesModule.PERMISSION);
        this.module = module;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> messages().sendList(sender, "challenges.help");
            case "status" -> module.sendStatus(sender);
            case "start" -> {
                if (require(sender, ChallengesModule.ADMIN)) {
                    module.staffStart(sender, args.length > 1 ? args[1] : null);
                }
            }
            case "stop" -> {
                if (require(sender, ChallengesModule.ADMIN)) {
                    module.staffStop(sender);
                }
            }
            case "reload" -> {
                if (!require(sender, ChallengesModule.ADMIN)) {
                    return;
                }
                ReloadResult result = module.reload();
                messages().send(sender, result == ReloadResult.FAILED ? "challenges.reload-failed" : "challenges.reloaded",
                        Placeholder.unparsed("count", String.valueOf(module.settings().enabledChallenges().size())),
                        Placeholder.unparsed("warnings", result == ReloadResult.SUCCESS ? "" : " (with warnings, see the console)"));
            }
            default -> messages().sendList(sender, "challenges.help");
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("status", "help"));
            if (sender.hasPermission(ChallengesModule.ADMIN)) {
                options.add("start");
                options.add("stop");
                options.add("reload");
            }
            return options;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("start") && sender.hasPermission(ChallengesModule.ADMIN)) {
            return new ArrayList<>(module.ids());
        }
        return List.of();
    }
}
