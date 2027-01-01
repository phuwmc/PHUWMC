package com.phuwmc.core.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class MessagesTest {

    public static Messages load(String user, List<String> warnings) throws Exception {
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages.yml"));
        YamlConfiguration u = new YamlConfiguration();
        u.loadFromString(user);
        return Messages.from(new Cfg("messages.yml", u, bundled, warnings::add), bundled);
    }

    static String plain(Component c) {
        return Text.plain(c);
    }

    @Test
    void plainMessagesLookExactlyAsBefore() throws Exception {
        Messages m = load("", new ArrayList<>());
        // default style = prefix + text, the same as before styles existed
        assertEquals("[Nano Games] You don't have permission to do that.",
                plain(m.render(Messages.DEFAULT_STYLE, m.raw("no-permission"))));
        assertTrue(m.styles().containsAll(List.of("default", "info", "success", "error", "notify", "announcement", "plain")));
    }

    @Test
    void stylesPrefixesAndSections() throws Exception {
        List<String> warnings = new ArrayList<>();
        Messages m = load("""
                prefixes:
                  shop: "[Shop] "
                styles:
                  shopping: "<prefix:shop><green><message>"
                no-permission:
                  style: error
                  text:
                    - "Nope."
                    - "Ask staff."
                """, warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals("[Shop] Bought <item>!".replace("<item>", "a sword"),
                plain(m.render("shopping", "Bought <item>!", Placeholder.unparsed("item", "a sword"))));
        assertEquals("[Nano Games] Nope.\nAsk staff.", plain(m.render("error", m.raw("no-permission"))));
        assertEquals("Hi", plain(m.render("plain", "Hi")));
        // a caller's own <message> placeholder never replaces the style's text slot
        assertEquals("[Nano Games] Next (message 1/3)", plain(m.render("info", "Next (message <message>)",
                Placeholder.unparsed("message", "1/3"))));
        // unknown prefix names fall back to the main prefix
        assertEquals("[Nano Games] x", plain(m.render("plain", "<prefix:nope>x")));
        // the style colour applies to the text
        Component c = m.render("success", "Done");
        assertTrue(Text.plain(c).endsWith("Done"));
        assertNotNull(findColor(c, TextColor.fromHexString("#3DDC84")));
    }

    @Test
    void bundledSectionMessagesWork() throws Exception {
        Messages m = load("", new ArrayList<>());
        assertEquals("Sent discord to 3 player(s).", m.raw("announcements.sent")
                .replace("<white><id></white>", "discord").replace("<white><players></white>", "3"));
        assertFalse(m.keys().contains("announcements.sent.style"));
    }

    @Test
    void badStylesAreReported() throws Exception {
        List<String> warnings = new ArrayList<>();
        Messages m = load("""
                styles:
                  broken: "no message tag"
                no-permission:
                  style: missing
                  text: "x"
                """, warnings);
        assertEquals(2, warnings.size(), warnings.toString());
        assertEquals("no message tagHi", plain(m.render("broken", "Hi")));
    }

    private static TextColor findColor(Component c, TextColor want) {
        if (want.equals(c.color())) {
            return want;
        }
        for (Component child : c.children()) {
            if (findColor(child, want) != null) {
                return want;
            }
        }
        return null;
    }

    /** The command a component's (first) click event runs, searching children. */
    static String clickValue(Component c) {
        if (c.clickEvent() != null) {
            return String.valueOf(c.clickEvent()); // e.g. ClickEvent{action=run_command, payload=...value="/tpaccept Steve"}
        }
        for (Component child : c.children()) {
            String v = clickValue(child);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    @Test
    void tpaAcceptClickRunsTheRealName() throws Exception {
        Messages m = load("", new ArrayList<>());
        String text = m.raw("tpa.received");
        // MiniMessage leaves <player> inside the quoted click value as typed...
        Component plainTag = m.render("plain", text, Placeholder.unparsed("player", "Steve"),
                Placeholder.unparsed("expire", "60"));
        assertTrue(clickValue(plainTag).contains("/tpaccept <player>"), clickValue(plainTag));
        // ...so Messages.literal also writes it there.
        Component fixed = m.render("plain", text, Messages.literal("player", "Steve"), Placeholder.unparsed("expire", "60"));
        assertTrue(clickValue(fixed).contains("/tpaccept Steve") && !clickValue(fixed).contains("<player>"), clickValue(fixed));
        assertTrue(plain(fixed).contains("Steve wants to teleport to you"), plain(fixed));
        // A quote in a value can't end the click value early.
        assertEquals("<click:run_command:'/home a\\'b'>x</click>",
                Messages.fillClickValues("<click:run_command:'/home <name>'>x</click>", Messages.literal("name", "a'b")));
        Component home = m.render("plain", m.raw("homes.list-entry"), Messages.literal("name", "base"),
                Placeholder.unparsed("world", "world"), Placeholder.unparsed("x", "1"), Placeholder.unparsed("y", "2"),
                Placeholder.unparsed("z", "3"));
        assertTrue(clickValue(home).contains("/home base"), clickValue(home));
    }

    /** A button with a value in it, such as /friend accept <name>, needs that value as Messages.literal where it is sent. */
    @Test
    void everyButtonWithAValueIsSentWithIt() throws Exception {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages.yml"));
        List<String> sources = new ArrayList<>();
        try (var files = java.nio.file.Files.walk(java.nio.file.Path.of("src/main/java"))) {
            for (var f : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                sources.add(java.nio.file.Files.readString(f));
            }
        }
        var click = java.util.regex.Pattern.compile("<(?:click|insert)[^']*'([^']*)'");
        var value = java.util.regex.Pattern.compile("<([a-z_]+)>");
        int found = 0;
        for (String key : y.getKeys(true)) {
            String text = y.isString(key) ? y.getString(key) : y.isList(key) ? String.join("\n", y.getStringList(key)) : "";
            for (var c = click.matcher(text); c.find(); ) {
                for (var v = value.matcher(c.group(1)); v.find(); found++) {
                    String name = v.group(1), sent = '"' + (key.endsWith(".text") ? key.substring(0, key.length() - 5) : key) + '"';
                    assertTrue(sources.stream().anyMatch(s -> s.contains(sent) && s.contains("literal(\"" + name + '"')),
                            key + ": the button has <" + name + ">, so it has to be sent with Messages.literal");
                }
            }
        }
        assertTrue(found >= 10, "the buttons were found: " + found);
    }
}
