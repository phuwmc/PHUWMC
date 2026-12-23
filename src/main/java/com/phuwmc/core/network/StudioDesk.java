package com.phuwmc.core.network;

import com.google.gson.Gson;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.cosmetics.CosmeticsSettings;
import com.phuwmc.core.levels.LevelsModule;
import com.phuwmc.core.levels.Progression;
import com.phuwmc.core.levels.XpLedger;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * What the Network Studio needs a server for: reading public chat and answering in it, and changing XP or giving a
 * cosmetic, which follow rules (level rewards, what exists) that only the plugin knows. A request names one of
 * these things; there is no way to run a command through it.
 */
public final class StudioDesk implements Listener {

    static final String STUDIO = "studio";
    private static final long MOST_XP = 100_000_000L;

    private final PHUWMCCore plugin;
    private final Network network;

    public StudioDesk(PHUWMCCore plugin, Network network) {
        this.plugin = plugin;
        this.network = network;
    }

    public void start() {
        network.on("studio-chat", e -> {
            if (e.origin().equals(STUDIO) && e.data() != null) {
                Component line = plugin.messages().get("chat.from-studio", Placeholder.component("message", Text.parsePlayer(e.data(), true, true)));
                plugin.getServer().getConsoleSender().sendMessage(line);
                plugin.getServer().getOnlinePlayers().forEach(p -> p.sendMessage(line));
            }
        });
        network.on("studio-do", e -> {
            String[] parts = e.data() == null ? new String[0] : e.data().split(":", 3);
            if (!e.origin().equals(STUDIO) || parts.length != 3 || e.uuid() == null) {
                return;
            }
            CompletableFuture<String> done = switch (parts[1]) {
                case "xp" -> xp(e.uuid(), parts[2]);
                case "cosmetic" -> cosmetic(e.uuid(), parts[2]);
                default -> CompletableFuture.completedFuture("no:This server does not know how to do that.");
            };
            done.exceptionally(x -> "no:" + (x.getCause() == null ? x : x.getCause()).getMessage())
                    .thenAccept(answer -> network.publish(STUDIO, "studio-did", e.uuid(), parts[0] + ":" + answer));
        });
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    /** Every public chat line, for the Studio's chat page. Staff chat and private messages are never sent. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player p = event.getPlayer();
        var minigames = plugin.minigames();
        network.publish(STUDIO, "chat-line", p.getUniqueId(), new Gson().toJson(Map.of("name", p.getName(),
                "text", PlainTextComponentSerializer.plainText().serialize(event.message()),
                "game", minigames != null && minigames.inSession(p.getUniqueId()))));
    }

    private CompletableFuture<String> xp(UUID id, String amount) {
        LevelsModule levels = plugin.levels();
        if (levels == null || !amount.matches("-?\\d{1,9}") || Math.abs(Long.parseLong(amount)) > MOST_XP || Long.parseLong(amount) == 0) {
            return CompletableFuture.completedFuture("no:" + (levels == null ? "Levels are switched off on this server." : "That is not an amount of XP."));
        }
        long n = Long.parseLong(amount);
        Progression.Context ctx = levels.context();
        return plugin.database().transaction(c -> n > 0 ? Progression.xp(c, id, n, "admin", "Network Studio", ctx)
                : new Progression.Outcome(XpLedger.add(c, id, n, "admin", "Network Studio", ctx.curve()), java.util.List.of(), 0, -1)).thenApply(outcome -> {
            plugin.sync(() -> plugin.deliverLevels(id, outcome));
            return "yes:Now level " + outcome.change().levelAfter() + " with " + outcome.change().xpAfter() + " XP.";
        });
    }

    /** "kind:key" of a cosmetic in cosmetics.yml. */
    private CompletableFuture<String> cosmetic(UUID id, String which) {
        var module = plugin.cosmetics();
        String[] parts = which.split(":", 2);
        CosmeticsSettings.Cosmetic found = null;
        if (module != null && parts.length == 2) {
            for (CosmeticsSettings.Kind kind : CosmeticsSettings.Kind.values()) {
                if (kind.id.equals(parts[0])) {
                    found = module.settings().of(kind).get(parts[1]);
                }
            }
        }
        if (found == null) {
            return CompletableFuture.completedFuture("no:" + (module == null ? "Cosmetics are switched off on this server." : "There is no such cosmetic."));
        }
        CosmeticsSettings.Cosmetic c = found;
        return module.give(id, c).thenApply(added -> {
            if (!added) {
                return "no:They already have " + Text.plain(Text.parse(c.name())) + ".";
            }
            plugin.sync(() -> {
                Player p = plugin.getServer().getPlayer(id);
                if (p != null) {
                    plugin.messages().send(p, "cosmetics.gift", Placeholder.component("cosmetic", Text.parse(c.name())));
                }
            });
            return "yes:Given: " + Text.plain(Text.parse(c.name())) + ".";
        });
    }
}
