package com.phuwmc.core.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.function.Predicate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Every player-facing message, from messages.yml, and the shared way they are formatted.
 *
 * <p>Formatting is built from three reusable parts, all in messages.yml:
 * <ul>
 *   <li><b>prefixes</b>: named prefixes, used in any text as {@code <prefix>} (the main one)
 *       or {@code <prefix:name>}.</li>
 *   <li><b>styles</b>: named templates such as {@code success: "<prefix><success><message>"};
 *       {@code <message>} is where the text goes.</li>
 *   <li><b>messages</b>: a message is either one line (shown in the {@code default} style, as
 *       always), or a section {@code {style, text, sound, channel}} for full control.</li>
 * </ul>
 * Anything in the plugin can format its own text the same way with {@link #render} and
 * {@link #sendText} (announcements do), so every message can move to configuration over time
 * without its own formatting code. Missing keys fall back to the built-in text, so an
 * outdated messages.yml still works after an update.
 */
public final class Messages {

    /** Where a message is shown. */
    public enum Channel { CHAT, ACTIONBAR }

    /** One configured message. */
    public record Spec(String style, List<String> lines, List<Sounds.Entry> sounds, Channel channel) {
        public String text() {
            return String.join("\n", lines);
        }
    }

    public static final String DEFAULT_STYLE = "default";

    /** Set by the plugin. Used so a message sent to a player uses that player's pack. */
    private static volatile Predicate<Player> packProbe = player -> false;

    public static void packProbe(Predicate<Player> probe) {
        packProbe = probe == null ? player -> false : probe;
    }

    static boolean packLoaded(CommandSender sender) {
        return sender instanceof Player player && packProbe.test(player);
    }

    private final Map<String, String> text;
    private final Map<String, List<String>> lists;
    private final Map<String, Spec> specs;
    private final Map<String, String> styles;
    private final Map<String, String> prefixes;
    private final TagResolver prefixTag;

    private Messages(Map<String, String> text, Map<String, List<String>> lists, Map<String, Spec> specs,
                     Map<String, String> styles, Map<String, String> prefixes) {
        this.text = text;
        this.lists = lists;
        this.specs = specs;
        this.styles = styles;
        this.prefixes = prefixes;
        // <prefix> = the main prefix, <prefix:staff> = a named one (unknown names fall back to the main one).
        this.prefixTag = TagResolver.resolver("prefix", (args, ctx) -> {
            String name = args.hasNext() ? args.pop().value().toLowerCase(Locale.ROOT) : DEFAULT_STYLE;
            return Tag.selfClosingInserting(Text.parse(
                    prefixes.getOrDefault(name, prefixes.getOrDefault(DEFAULT_STYLE, "")), Text.packNow()));
        });
    }

    public static Messages from(Cfg cfg, YamlConfiguration bundled) {
        Map<String, String> text = new HashMap<>();
        Map<String, List<String>> lists = new HashMap<>();
        Map<String, Spec> specs = new HashMap<>();
        Map<String, String> styles = new HashMap<>(Map.of(DEFAULT_STYLE, "<prefix><message>", "plain", "<message>"));
        Map<String, String> prefixes = new HashMap<>();
        // Sections that are formatting settings, not messages.
        Set<String> reserved = Set.of("styles", "prefixes");

        readNamed(cfg, bundled, "styles", styles);
        readNamed(cfg, bundled, "prefixes", prefixes);
        prefixes.put(DEFAULT_STYLE, cfg.string("prefix"));

        Set<String> messageSections = new HashSet<>();
        for (String key : bundled.getKeys(true)) {
            String top = key.contains(".") ? key.substring(0, key.indexOf('.')) : key;
            if (reserved.contains(top) || insideSection(key, messageSections)) {
                continue;
            }
            if (bundled.isConfigurationSection(key)) {
                if (isMessageSection(bundled.getConfigurationSection(key))) {
                    messageSections.add(key);
                    Spec spec = specFrom(cfg, key, cfg.user().isConfigurationSection(key)
                            ? cfg.user().getConfigurationSection(key) : bundled.getConfigurationSection(key), styles);
                    specs.put(key, spec);
                    text.put(key, spec.text());
                }
                continue;
            }
            // A plain message an owner turned into {style, text, ...}.
            if (cfg.user().isConfigurationSection(key) && isMessageSection(cfg.user().getConfigurationSection(key))) {
                Spec spec = specFrom(cfg, key, cfg.user().getConfigurationSection(key), styles);
                specs.put(key, spec);
                text.put(key, spec.text());
                continue;
            }
            if (bundled.isList(key)) {
                lists.put(key, cfg.lines(key));
            } else {
                text.put(key, cfg.string(key));
            }
        }
        return new Messages(Map.copyOf(text), Map.copyOf(lists), Map.copyOf(specs), Map.copyOf(styles), Map.copyOf(prefixes));
    }

    private static boolean insideSection(String key, Set<String> sections) {
        for (String s : sections) {
            if (key.startsWith(s + ".")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMessageSection(ConfigurationSection section) {
        return section != null && section.contains("text");
    }

    private static void readNamed(Cfg cfg, YamlConfiguration bundled, String path, Map<String, String> into) {
        Set<String> keys = new HashSet<>();
        ConfigurationSection b = bundled.getConfigurationSection(path);
        if (b != null) {
            keys.addAll(b.getKeys(false));
        }
        ConfigurationSection u = cfg.user().getConfigurationSection(path);
        if (u != null) {
            keys.addAll(u.getKeys(false));
        }
        for (String key : keys) {
            String name = key.toLowerCase(Locale.ROOT);
            if (u != null && u.isSet(key) && !u.isString(key)) {
                cfg.warn(path + "." + key + " should be text. Using the default.");
            }
            String value = u != null && u.isString(key) ? u.getString(key) : b != null ? b.getString(key) : null;
            if (value != null) {
                if (path.equals("styles") && !value.contains("<message>")) {
                    cfg.warn("styles." + key + " has no <message> in it, so the text would never show. Adding it at the end.");
                    value = value + "<message>";
                }
                into.put(name, value);
            }
        }
    }

    private static Spec specFrom(Cfg cfg, String key, ConfigurationSection section, Map<String, String> styles) {
        String style = section.getString("style", DEFAULT_STYLE).toLowerCase(Locale.ROOT);
        if (!styles.containsKey(style)) {
            cfg.warn(key + ".style '" + style + "' isn't in styles. Using 'default'.");
            style = DEFAULT_STYLE;
        }
        List<String> lines = Cfg.linesFrom(section, "text");
        if (lines == null) {
            cfg.warn(key + ".text should be text or a list of lines. Leaving it empty.");
            lines = List.of();
        }
        Channel channel = Channel.CHAT;
        String ch = section.getString("channel", "chat").toLowerCase(Locale.ROOT);
        if (ch.equals("actionbar") || ch.equals("action-bar")) {
            channel = Channel.ACTIONBAR;
        } else if (!ch.equals("chat")) {
            cfg.warn(key + ".channel '" + ch + "' should be chat or actionbar. Using chat.");
        }
        List<Sounds.Entry> sounds = section.contains("sound") ? Sounds.parse(cfg, key + ".sound") : List.of();
        return new Spec(style, List.copyOf(lines), sounds, channel);
    }

    // ---- Reading ----------------------------------------------------------------------------

    public String raw(String key) {
        return text.getOrDefault(key, "<red>Missing message: " + key);
    }

    public Component get(String key, TagResolver... resolvers) {
        return Text.parse(raw(key), TagResolver.resolver(TagResolver.resolver(resolvers), prefixTag));
    }

    public Set<String> styles() {
        return styles.keySet();
    }

    public boolean hasStyle(String style) {
        return style != null && styles.containsKey(style.toLowerCase(Locale.ROOT));
    }

    /** The {@code <prefix>} / {@code <prefix:name>} tag, for code that formats its own text. */
    public TagResolver prefixTag() {
        return prefixTag;
    }

    // ---- Formatting -------------------------------------------------------------------------

    /**
     * Formats any text in a style: the text (MiniMessage, multi-line) goes where the style's
     * {@code <message>} is. Unknown styles use {@code default}. Usable by any feature.
     */
    public Component render(String style, String text, TagResolver... resolvers) {
        return render(style, text, true, resolvers);
    }

    /**
     * Same as {@link #render(String, String, TagResolver...)}, for one viewer.
     * A player without the resource pack does not receive a private-use pack character.
     */
    public Component render(String style, String text, boolean packLoaded, TagResolver... resolvers) {
        return render(style, text, packLoaded, true, resolvers);
    }

    private static final java.util.regex.Pattern PREFIX_TAG = java.util.regex.Pattern.compile("<prefix(:[^>]*)?>");

    /** As above; with {@code prefixed} false the style's own prefix is left out (calm.yml no-prefix-in-games). */
    private Component render(String style, String text, boolean packLoaded, boolean prefixed, TagResolver... resolvers) {
        text = fillClickValues(text, resolvers);
        TagResolver tags = TagResolver.resolver(TagResolver.resolver(resolvers), prefixTag);
        Component body = Text.parse(text, packLoaded, tags);
        String template = styles.getOrDefault(style == null ? DEFAULT_STYLE : style.toLowerCase(Locale.ROOT),
                styles.get(DEFAULT_STYLE));
        if (!prefixed) {
            template = PREFIX_TAG.matcher(template).replaceAll("");
        }
        // Only <message> and <prefix> in the template: a caller's own placeholder called "message"
        // (e.g. a private message's text) must never replace the slot the text goes into.
        return Text.parse(template, packLoaded, TagResolver.resolver(Placeholder.component("message", body), prefixTag));
    }

    /**
     * A placeholder (plain text, like {@link Placeholder#unparsed}) whose value is also written into
     * click and insert values: MiniMessage leaves a tag inside {@code <click:run_command:'/tpaccept <player>'>}
     * as typed, so without this the click would run "/tpaccept <player>" literally.
     */
    public record Literal(String name, String value) implements TagResolver {
        @Override
        public Tag resolve(String tagName, net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue arguments,
                           net.kyori.adventure.text.minimessage.Context ctx) {
            return has(tagName) ? Tag.inserting(Component.text(value)) : null;
        }

        @Override
        public boolean has(String tagName) {
            return tagName.equals(name);
        }
    }

    public static TagResolver literal(String name, String value) {
        return new Literal(name, value == null ? "" : value);
    }

    private static final java.util.regex.Pattern CLICK_VALUE = java.util.regex.Pattern.compile(
            "(<(?:click|insert)(?::[a-z_]+)?:)('(?:[^'\\\\]|\\\\.)*'|\"(?:[^\"\\\\]|\\\\.)*\")");

    /** Puts {@link Literal} values into quoted click/insert values. Public for tests. */
    public static String fillClickValues(String text, TagResolver... resolvers) {
        if (text == null || text.indexOf('<') < 0) {
            return text;
        }
        List<Literal> literals = new ArrayList<>();
        for (TagResolver r : resolvers) {
            if (r instanceof Literal l) {
                literals.add(l);
            }
        }
        if (literals.isEmpty()) {
            return text;
        }
        java.util.regex.Matcher m = CLICK_VALUE.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String quoted = m.group(2);
            char q = quoted.charAt(0);
            String inner = quoted.substring(1, quoted.length() - 1);
            for (Literal l : literals) {
                String escaped = l.value().replace("\\", "\\\\").replace(String.valueOf(q), "\\" + q);
                inner = inner.replace("<" + l.name() + ">", escaped);
            }
            m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(m.group(1) + q + inner + q));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** Sends any text in a style. Empty text is not sent. */
    public void sendText(CommandSender to, String style, String text, TagResolver... resolvers) {
        if (text == null || text.isEmpty()) {
            return;
        }
        to.sendMessage(render(style, text, packLoaded(to), resolvers));
    }

    /** Sends a configured message (its style, channel and sound). Empty messages are not sent. */
    public void send(CommandSender to, String key, TagResolver... resolvers) {
        Spec spec = specs.get(key);
        String message = spec != null ? spec.text() : raw(key);
        if (message.isEmpty()) {
            return;
        }
        // calm.yml: where this line is shown to a player (the console always gets it as chat).
        Calm.How how = to instanceof Player ? Calm.settings().how(key) : Calm.How.CHAT;
        if (how == Calm.How.HIDE) {
            return;
        }
        if (how != Calm.How.CHAT && to instanceof Player p) {
            Component bare = render("plain", message, packLoaded(to), resolvers);
            if (how == Calm.How.TITLE) {
                Calm.title(p, key, bare);
            } else {
                ActionBars.send(p, bare);
            }
            if (spec != null && !spec.sounds().isEmpty()) {
                Sounds.play(p, spec.sounds());
            }
            return;
        }
        boolean bare = to instanceof Player player && Calm.bare(player, key);
        Component out = render(spec != null ? spec.style() : DEFAULT_STYLE, message, packLoaded(to), !bare, resolvers);
        if (spec != null && spec.channel() == Channel.ACTIONBAR && to instanceof Player p) {
            ActionBars.send(p, out);
        } else {
            to.sendMessage(out);
        }
        if (spec != null && !spec.sounds().isEmpty() && to instanceof Player p) {
            Sounds.play(p, spec.sounds());
        }
    }

    /** Sends a list of lines (help pages) without the prefix. */
    public void sendList(CommandSender to, String key, TagResolver... resolvers) {
        TagResolver tags = TagResolver.resolver(TagResolver.resolver(resolvers), prefixTag);
        boolean pack = packLoaded(to);
        for (String line : lists.getOrDefault(key, List.of("<red>Missing message: " + key))) {
            to.sendMessage(Text.parse(line, pack, tags));
        }
    }

    /** All configured message keys (for editors and checks). */
    public List<String> keys() {
        List<String> all = new ArrayList<>(text.keySet());
        all.addAll(lists.keySet());
        all.sort(null);
        return all;
    }
}
