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
import com.phuwmc.core.core.ColorSpec;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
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
    /** Lets a player use colours, gradients and &-codes in their own messages. */
    public static final String COLOR_PERMISSION = "phuwmc.chat.color";
    /** Lets a player use resource pack textures in chat by typing :name:. */
    public static final String GLYPH_PERMISSION = "phuwmc.chat.glyphs";

    /** Immutable snapshot, read from the asynchronous chat thread. */
    public record Settings(String format, boolean prefixesEnabled, boolean colorUsernames,
                           ColorSpec plainNameColor, ColorSpec messageColor, boolean hoverEnabled,
                           java.util.List<String> hoverLines, java.time.format.DateTimeFormatter dateFormat,
                           String nameClick) {

        static Settings from(Cfg cfg) {
            String format = cfg.string("format");
            if (!format.contains("<message>")) {
                cfg.warn("format must contain <message>. Using the default format.");
                format = "<verified><level><prefix><name><gray>:</gray> <message>";
            }
            java.time.format.DateTimeFormatter date;
            String pattern = cfg.string("name-hover.date-format");
            try {
                date = java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.ENGLISH);
            } catch (IllegalArgumentException e) {
                cfg.warn("name-hover.date-format '" + pattern + "' isn't a valid date pattern. Using d MMM yyyy.");
                date = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH);
            }
            return new Settings(format, cfg.bool("prefixes-enabled"), cfg.bool("color-usernames"),
                    cfg.colorSpec("plain-name-color"), cfg.colorSpec("message-color"), cfg.bool("name-hover.enabled"),
                    java.util.List.copyOf(cfg.lines("name-hover.lines")), date, cfg.string("name-hover.click").trim());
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
        // Extra tags (Build Team...) sit to the left of the rank tag.
        String tags = current.prefixesEnabled() ? plugin.rankTags(source.getUniqueId()) : "";
        if (!tags.isEmpty()) {
            prefix = Component.text().append(Text.parse(tags)).append(Component.space()).build();
        }
        if (rank != null) {
            rankName = rank.displayComponent();
            if (current.prefixesEnabled() && rank.showPrefix()) {
                // The space sits outside the styled tag so it is never bold.
                prefix = Component.text().append(prefix).append(rank.prefixComponent()).append(Component.space()).build();
            }
        }

        ColorSpec nameColor = current.colorUsernames() && rank != null ? rank.nameColor() : current.plainNameColor();
        // The colour (or gradient) applies unless another plugin already coloured the display name.
        Component name = Text.parse(nameColor.wrap("<name>"), Placeholder.component("name", displayName));
        name = withHover(current, source, name);
        // A tag from /cosmetics, made in the Network Studio.
        Component worn = plugin.cosmetics() != null ? plugin.cosmetics().tag(source.getUniqueId(), true) : null;
        if (worn != null) {
            name = Component.text().append(worn).append(Component.space()).append(name).build();
        }

        boolean colors = source.hasPermission(COLOR_PERMISSION);
        boolean glyphs = source.hasPermission(GLYPH_PERMISSION);
        if (colors || glyphs) {
            // Players with permission may style their own text; click, hover and other tags are never allowed.
            message = Text.parsePlayer(PlainTextComponentSerializer.plainText().serialize(message), colors, glyphs);
        }
        ColorSpec messageColor = rank != null && rank.chatColor() != null ? rank.chatColor() : current.messageColor();
        // A chat colour from /cosmetics wins over the rank's and the default message colour.
        var cosmetics = plugin.cosmetics();
        String bought = cosmetics != null ? cosmetics.chatColor(source.getUniqueId()) : null;
        Component styledMessage = bought != null
                ? Text.parse("<" + bought + "><message>", Placeholder.component("message", message))
                : Text.parse(messageColor.wrap("<message>"), Placeholder.component("message", message));

        String format = rank != null && !rank.chatFormat().isBlank() ? rank.chatFormat() : current.format();
        // Component placeholders are inserted as-is: player input is never parsed as configured MiniMessage.
        var verification = plugin.verification();
        var levels = plugin.levels();
        return Text.parse(format,
                Placeholder.component("verified", verification != null ? verification.chatSymbol(source.getUniqueId()) : Component.empty()),
                Placeholder.component("level", levels != null ? levels.chatTag(source.getUniqueId()) : Component.empty()),
                Placeholder.component("prefix", prefix),
                Placeholder.component("name", name),
                Placeholder.component("rank", rankName),
                Placeholder.component("message", styledMessage));
    }

    private static final java.util.regex.Pattern TOKEN = java.util.regex.Pattern.compile("%[a-zA-Z0-9_:\\-]+%");

    /**
     * The name with a hover card (rank, join date, playtime, level, team...) and a click that
     * suggests /msg. Lines whose placeholders are all empty (e.g. no team) are left out.
     * Only the name gets these: links and text in the message itself are untouched.
     */
    Component withHover(Settings s, Player source, Component name) {
        if (s.hoverEnabled() && !s.hoverLines().isEmpty()) {
            String joined = source.getFirstPlayed() <= 0 ? "-" : s.dateFormat().format(
                    java.time.Instant.ofEpochMilli(source.getFirstPlayed()).atZone(java.time.ZoneId.systemDefault()));
            java.util.List<String> lines = new java.util.ArrayList<>();
            for (String line : s.hoverLines()) {
                var m = TOKEN.matcher(line);
                boolean empty = false;
                while (m.find()) {
                    if (plugin.placeholders().applyOwn(m.group(), source).isBlank()) {
                        empty = true;
                        break;
                    }
                }
                if (!empty) {
                    // Only PHUWMC's own placeholders: this runs on the chat thread, where other
                    // plugins' PlaceholderAPI values may not be safe.
                    lines.add(plugin.placeholders().applyOwn(line, source));
                }
            }
            if (!lines.isEmpty()) {
                Component card = Text.parse(String.join("\n", lines), Placeholder.unparsed("joined", joined),
                        Placeholder.unparsed("player", source.getName()));
                name = name.hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(card));
            }
        }
        if (!s.nameClick().isEmpty()) {
            name = name.clickEvent(net.kyori.adventure.text.event.ClickEvent.suggestCommand(
                    s.nameClick().replace("<player>", source.getName())));
        }
        return name;
    }
}
