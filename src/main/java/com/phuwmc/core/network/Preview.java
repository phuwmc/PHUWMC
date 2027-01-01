package com.phuwmc.core.network;

import com.phuwmc.core.core.Moments;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.regex.Pattern;

/**
 * "Show me in game" of the Network Studio: a message, a title, a sound or a menu that is still being written, shown to one
 * player only. Nothing in it can be clicked, so a preview never runs a command.
 */
final class Preview {

    private static final Pattern SOUND = Pattern.compile("([a-z0-9_.-]+:)?[a-z0-9_./-]{1,120}");

    private Preview() {
    }

    /** The answer for the Studio: "yes:..." or "no:...". On the main thread. */
    static String show(PHUWMCCore plugin, Player p, String json) {
        JsonObject o;
        try {
            o = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            return "no:That can't be shown.";
        }
        String text = text(o, "text");
        switch (text(o, "kind")) {
            case "chat" -> p.sendMessage(line(plugin, p, text, text(o, "style")));
            case "actionbar" -> p.sendActionBar(line(plugin, p, text, text(o, "style")));
            case "title" -> p.showTitle(Title.title(line(plugin, p, text, "plain"), line(plugin, p, text(o, "more"), "plain")));
            case "sound" -> {
                String sound = text(o, "sound").strip().toLowerCase(java.util.Locale.ROOT);
                if (!SOUND.matcher(sound).matches()) {
                    return "no:That is not the name of a sound.";
                }
                Sounds.play(p, List.of(new Sounds.Entry(net.kyori.adventure.key.Key.key(sound.contains(":") ? sound : "minecraft:" + sound),
                        number(o, "volume", 0, 10), number(o, "pitch", 0.5f, 2), 0)));
            }
            case "moment" -> {
                String wrong = com.phuwmc.core.core.Moments.preview(plugin, p, text(o, "yaml"), o.has("seconds") ? (int) number(o, "seconds", 0, 30) : 0);
                if (wrong != null) {
                    return "no:" + wrong;
                }
            }
            case "menu" -> {
                var menus = plugin.menus();
                if (menus == null || !menus.isEnabled()) {
                    return "no:Menus are switched off on this server.";
                }
                String wrong = menus.preview(p, text(o, "menu"), text(o, "yaml"));
                if (wrong != null) {
                    return "no:" + wrong;
                }
            }
            default -> {
                return "no:This server does not know how to show that.";
            }
        }
        return "yes:Shown to " + p.getName() + ".";
    }

    private static Component line(PHUWMCCore plugin, Player p, String text, String style) {
        String filled = plugin.placeholders().apply(text, p);
        return still(plugin.messages().render(style.isEmpty() ? "plain" : style, filled, Placeholder.unparsed("player", p.getName())));
    }

    /** The same text without anything to click. */
    static Component still(Component c) {
        return c.clickEvent(null).insertion(null).children(c.children().stream().map(Preview::still).toList());
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private static float number(JsonObject o, String key, float min, float max) {
        try {
            return o.has(key) ? Math.clamp(o.get(key).getAsFloat(), min, max) : 1;
        } catch (RuntimeException e) {
            return 1;
        }
    }
}
