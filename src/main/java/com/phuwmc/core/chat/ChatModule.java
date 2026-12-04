package com.phuwmc.core.chat;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.ranks.Rank;
import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import com.phuwmc.core.core.Text;

/**
 * Chat formatting, carried over from SimpleChat. Only the renderer is replaced:
 * messages are never cancelled and re-sent, so recipients, console logging,
 * other plugins' cancellations and signed chat are all left to Paper.
 */
public final class ChatModule extends Module implements Listener {

    public static final String CHAT_PERMISSION = "phuwmc.chat";

    /** Immutable snapshot, read from the asynchronous chat thread. */
    public record Settings(String format, boolean prefixesEnabled, boolean colorUsernames,
                           TextColor plainNameColor, TextColor messageColor) {

        static Settings from(Cfg cfg) {
            String format = cfg.string("format");
            if (!format.contains("<message>")) {
                cfg.warn("format must contain <message>. Using the default format.");
                format = "<prefix><name><gray>:</gray> <message>";
            }
            return new Settings(format, cfg.bool("prefixes-enabled"), cfg.bool("color-usernames"),
                    cfg.color("plain-name-color"), cfg.color("message-color"));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;

    public ChatModule(PHUWMCCore plugin) {
        super(plugin, "chat");
        this.file = new ConfigFile(plugin, "chat.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            plugin.getLogger().warning("Using the built-in chat settings until chat.yml is fixed.");
            settings = file.loadBundled(Settings::from);
        } else {
            settings = loaded.value();
        }
        listen(this);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() != null) {
            settings = loaded.value();
        }
        return loaded.result();
    }

    public Settings settings() {
        return settings;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void checkPermission(AsyncChatEvent event) {
        if (!event.getPlayer().hasPermission(CHAT_PERMISSION)) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "chat.no-permission");
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void format(AsyncChatEvent event) {
        // Everyone sees the same line, so it is rendered once.
        event.renderer(ChatRenderer.viewerUnaware(this::render));
    }

    private Component render(Player source, Component displayName, Component message) {
        Settings current = settings;
        Rank rank = plugin.rankOf(source.getUniqueId());

        Component prefix = Component.empty();
        Component rankName = Component.empty();
        if (rank != null) {
            rankName = rank.displayComponent();
            if (current.prefixesEnabled() && rank.showPrefix()) {
                // The space sits outside the styled tag so it is never bold.
                prefix = Component.text().append(rank.prefixComponent()).append(Component.space()).build();
            }
        }

        TextColor nameColor = current.colorUsernames() && rank != null ? rank.nameColor() : current.plainNameColor();
        // The wrapper colour applies unless another plugin already coloured the display name.
        Component name = Component.text().color(nameColor).append(displayName).build();

        TextColor messageColor = rank != null && rank.chatColor() != null ? rank.chatColor() : current.messageColor();
        Component styledMessage = Component.text().color(messageColor).append(message).build();

        String format = rank != null && !rank.chatFormat().isBlank() ? rank.chatFormat() : current.format();
        // Component placeholders are inserted as-is: player input is never parsed as MiniMessage.
        return Text.parse(format,
                Placeholder.component("prefix", prefix),
                Placeholder.component("name", name),
                Placeholder.component("rank", rankName),
                Placeholder.component("message", styledMessage));
    }
}
