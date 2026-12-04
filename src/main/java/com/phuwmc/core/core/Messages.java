package com.phuwmc.core.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Every player-facing command message, from messages.yml. Missing keys fall back
 * to the built-in text, so an outdated messages.yml still works after an update.
 */
public final class Messages {

    private final Map<String, String> text;
    private final Map<String, List<String>> lists;

    private Messages(Map<String, String> text, Map<String, List<String>> lists) {
        this.text = text;
        this.lists = lists;
    }

    public static Messages from(Cfg cfg, YamlConfiguration bundled) {
        Map<String, String> text = new HashMap<>();
        Map<String, List<String>> lists = new HashMap<>();
        for (String key : bundled.getKeys(true)) {
            if (bundled.isConfigurationSection(key)) {
                continue;
            }
            if (bundled.isList(key)) {
                lists.put(key, cfg.lines(key));
            } else {
                text.put(key, cfg.string(key));
            }
        }
        return new Messages(Map.copyOf(text), Map.copyOf(lists));
    }

    public String raw(String key) {
        return text.getOrDefault(key, "<red>Missing message: " + key);
    }

    public Component get(String key, TagResolver... resolvers) {
        return Text.parse(raw(key), resolvers);
    }

    /** Sends a message with the PHUWMC prefix. Empty messages are not sent. */
    public void send(CommandSender to, String key, TagResolver... resolvers) {
        String message = raw(key);
        if (message.isEmpty()) {
            return;
        }
        to.sendMessage(Text.parse(raw("prefix")).append(Text.parse(message, resolvers)));
    }

    /** Sends a list of lines (help pages) without the prefix. */
    public void sendList(CommandSender to, String key, TagResolver... resolvers) {
        for (String line : lists.getOrDefault(key, List.of("<red>Missing message: " + key))) {
            to.sendMessage(Text.parse(line, resolvers));
        }
    }
}
