package com.phuwmc.core.network;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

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
        network.on("discord-chat", e -> {
            if (e.origin().equals(STUDIO) && e.data() != null) {
                Component line = fromDiscord(e.data());
                if (line != null) {
                    plugin.getServer().getConsoleSender().sendMessage(line);
                    plugin.getServer().getOnlinePlayers().forEach(p -> p.sendMessage(line));
                }
            }
        });
        network.on("discord-linked", e -> {
            Player p = e.uuid() == null || !e.origin().equals(STUDIO) ? null : plugin.getServer().getPlayer(e.uuid());
            if (p != null) {
                plugin.messages().send(p, "discord.linked", Placeholder.unparsed("name", String.valueOf(e.data())));
            }
        });
        // The bot saw someone start or stop boosting, and has changed what they own.
        network.on("discord-boost", e -> {
            if (e.origin().equals(STUDIO) && e.uuid() != null && plugin.getServer().getPlayer(e.uuid()) != null && plugin.cosmetics() != null && plugin.cosmetics().isEnabled()) {
                plugin.cosmetics().tags().giveNow();
            }
        });
        // A tag was given, taken or put on in the Studio.
        network.on("tags", e -> {
            if (e.origin().equals(STUDIO) && plugin.cosmetics() != null) {
                plugin.sync(() -> plugin.cosmetics().tagsChanged(e.uuid(), e.data()));
            }
        });
        network.statusPart("ranks", this::ranks);
        network.statusPart("levels", this::levels);
        Map<String, String> commands = Map.of("list", com.phuwmc.core.commands.OwnCommands.list(plugin.allCommands(), node -> {
            var permission = plugin.getServer().getPluginManager().getPermission(node);
            return permission != null && permission.getDefault() == org.bukkit.permissions.PermissionDefault.TRUE;
        }));
        network.statusPart("commands", () -> commands);
        network.on("studio-do", e -> {
            String[] parts = e.data() == null ? new String[0] : e.data().split(":", 3);
            if (!e.origin().equals(STUDIO) || parts.length != 3 || e.uuid() == null) {
                return;
            }
            CompletableFuture<String> done = switch (parts[1]) {
                case "xp" -> xp(e.uuid(), parts[2]);
                case "cosmetic" -> cosmetic(e.uuid(), parts[2]);
                case "show" -> show(e.uuid(), parts[2]);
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

    // ---- Discord (the bot runs in the Studio) ---------------------------------------------------

    /** A line someone wrote in the Discord channel. Their name and words are shown as they are: no colours, no links to click. */
    private Component fromDiscord(String data) {
        try {
            JsonObject o = JsonParser.parseString(data).getAsJsonObject();
            return plugin.messages().get("chat.from-discord", Placeholder.unparsed("name", o.get("name").getAsString()),
                    Placeholder.unparsed("message", o.get("text").getAsString()));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The XP at which each level starts, for the bar on the player card on Discord. */
    private Map<String, String> levels() {
        var module = plugin.levels();
        if (module == null || module.settings() == null) {
            return Map.of();
        }
        var curve = module.settings().curve();
        return Map.of("starts", java.util.stream.IntStream.rangeClosed(1, Math.min(curve.maxLevel(), 500)).mapToObj(l -> String.valueOf(curve.totalFor(l))).collect(java.util.stream.Collectors.joining(",")));
    }

    /** The ranks as this server has them now, for the Discord roles: id, name and first colour, the highest first. */
    private Map<String, String> ranks() {
        var module = plugin.ranks();
        if (module == null || module.registry() == null) {
            return null;
        }
        StringBuilder list = new StringBuilder();
        module.registry().all().stream().sorted(java.util.Comparator.comparingInt((com.phuwmc.core.ranks.Rank r) -> r.weight()).reversed()).forEach(r -> {
            list.append(list.isEmpty() ? "" : ";").append(r.id()).append('|').append(Text.plain(Text.parse(r.displayName())).replaceAll("[|;]", " "))
                    .append('|').append(r.prefixColor() == null ? "" : r.prefixColor().primary().asHexString());
        });
        var fallback = module.registry().defaultRank();
        return Map.of("list", list.toString(), "default", fallback == null ? "" : fallback.id());
    }

    private static final String LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Map<UUID, Long> asked = new ConcurrentHashMap<>();

    static String code() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            out.append(LETTERS.charAt(RANDOM.nextInt(LETTERS.length())));
        }
        return out.toString();
    }

    /** /discord link: a code to give the bot. It proves that the Discord account and the Minecraft account are one person's. */
    public void link(Player p) {
        long now = System.currentTimeMillis();
        Long last = asked.put(p.getUniqueId(), now);
        if (last != null && now - last < 5000) {
            plugin.messages().send(p, "discord.wait");
            return;
        }
        String code = code();
        network.publish(STUDIO, "discord-link", p.getUniqueId(), code);
        plugin.messages().send(p, "discord.code", Placeholder.unparsed("code", code));
    }

    public void unlink(Player p) {
        network.publish(STUDIO, "discord-unlink", p.getUniqueId(), "");
        plugin.messages().send(p, "discord.unlinked");
    }

    /** Something that is still being written in the Studio, for one player to look at. */
    private CompletableFuture<String> show(UUID id, String json) {
        CompletableFuture<String> out = new CompletableFuture<>();
        plugin.sync(() -> {
            Player p = plugin.getServer().getPlayer(id);
            try {
                out.complete(p == null ? "no:They are not on this server any more." : Preview.show(plugin, p, json));
            } catch (RuntimeException x) {
                out.complete("no:It could not be shown: " + x.getMessage());
            }
        });
        return out;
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
