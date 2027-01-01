package com.phuwmc.core.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The pictures of the Nano Games resource pack (pack/): rank tags, extra tags, mastery tags, levels, the coin and what the scoreboards are made of.
 * <p>
 * A picture is sent as a translation the pack knows, with the words as its fallback, so everyone sees the right thing by
 * themselves: the picture with the pack, the words without it. Nothing has to know who has the pack.
 */
public final class Pictures {

    /** Ranks by what they are called (their name first, then their id). */
    private static final Map<String, String> RANKS = Map.of("manager", "manager", "admin", "manager", "staff", "staff", "mod", "staff", "patron", "patron", "guest", "guest");
    private static final Map<String, String> TAGS = Map.of("bt", "tag_bt", "build team", "tag_bt", "beta", "tag_beta", "beta tester", "tag_beta", "booster", "tag_booster", "event", "tag_event",
            "event winner", "tag_event");
    private static final Set<String> MASTERY = Set.of("pillars", "sumo", "turfwars", "buildbattle", "ctw", "tag", "blockparty", "ladder", "sniper", "murder", "hunters", "hide",
            "colourrun", "territory", "trivia", "trytodeath", "slimewalls", "sabotage", "snowdown");
    private static final Map<String, String> MADE = new ConcurrentHashMap<>();

    /** One thing in the row in front of a name: a picture, or null for words alone. words: MiniMessage. hover: "" for none. */
    public record Part(String picture, String words, String hover) {
    }

    /** Levels have a picture up to this one. */
    public static final int LEVELS = 500;
    private static final TextColor RED = TextColor.color(0xFF6B6B), BLUE = TextColor.color(0x6BA8FF), GREEN = TextColor.color(0x5BE37D);
    /** Teams and roles by the word a game shows, with the colour of the word for who has no resource pack. */
    private static final Map<String, TextColor> ROLES = Map.ofEntries(Map.entry("red", RED), Map.entry("hunter", RED), Map.entry("murderer", RED), Map.entry("seeker", RED),
            Map.entry("saboteur", RED), Map.entry("blue", BLUE), Map.entry("detective", BLUE), Map.entry("runner", GREEN), Map.entry("hider", GREEN), Map.entry("innocent", GREEN),
            Map.entry("personnel", GREEN));

    /**
     * Two tags for every configured text: {@code <pic:label_time_6f7787:'Time'>} is a picture of the pack, or the words
     * without it, and {@code <role:'Hunter'>} the coloured tag of a team or role (a word it doesn't know stays a word).
     */
    static final TagResolver RESOLVER = TagResolver.resolver(
            TagResolver.resolver("pic", (args, context) -> {
                String name = args.popOr("<pic:name:'words'> needs the name of a picture").value().strip().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
                return Tag.selfClosingInserting(picture(name, args.hasNext() ? args.pop().value() : ""));
            }),
            TagResolver.resolver("role", (args, context) -> Tag.selfClosingInserting(role(args.hasNext() ? args.pop().value() : ""))));

    private Pictures() {
    }

    /** A picture of the pack as it is, with these words for who doesn't have it ("" for nothing). */
    public static Component picture(String name, String words) {
        return !name(name) ? Component.text(words)
                : Component.translatable().key("nano." + name).fallback(words).shadowColor(ShadowColor.none()).build();
    }

    private static Component role(String word) {
        String w = word.strip();
        TextColor colour = ROLES.get(w.toLowerCase(Locale.ROOT));
        return w.isEmpty() ? Component.text("-", NamedTextColor.GRAY) : colour == null ? Component.text(w) : picture("role_" + w.toLowerCase(Locale.ROOT), w).color(colour);
    }

    /** What stands between a level and what follows it: no room in front of another picture, a space in front of words. */
    public static String gap(boolean beforePicture) {
        return beforePicture ? "<pic:gap:' '>" : " ";
    }

    /** The tag of a level as MiniMessage, with these words for who has no resource pack. small: the one for the scoreboard. */
    public static String level(int level, String words, boolean small) {
        return level < 1 || level > LEVELS ? words : one(new Part((small ? "level_small_" : "level_") + level, words, ""), false, false);
    }

    /** Whether a picture may be called this (ranks.yml "picture:"). */
    public static boolean name(String s) {
        return s != null && s.matches("[a-z0-9_]{1,40}");
    }

    /** The picture for a rank, such as "manager" (rank_manager in chat, rank_icon_manager in the tab list), or null. */
    public static String rank(String id, String shownName) {
        String byName = RANKS.get(shownName.strip().toLowerCase(Locale.ROOT));
        return byName != null ? byName : RANKS.get(id.toLowerCase(Locale.ROOT));
    }

    public static String tag(String id, String name) {
        String byId = TAGS.get(id.toLowerCase(Locale.ROOT));
        return byId != null ? byId : TAGS.get(name.strip().toLowerCase(Locale.ROOT));
    }

    /** The mastery tag of a game in one of its colours: bronze, silver, gold or diamond. */
    public static String mastery(String game, String tier) {
        return MASTERY.contains(game) ? "mastery_" + game + "_" + tier : null;
    }

    /**
     * The parts one after another, as MiniMessage. Pictures stand close together; words, and what comes after the row when
     * space is true, get a space.
     */
    public static String row(List<Part> parts, boolean space) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            Part p = parts.get(i);
            boolean last = i == parts.size() - 1, after = last ? space : true;
            if (p.picture() == null) {
                out.append(p.words()).append(after ? " " : "");
            } else {
                out.append(one(p, last ? space : parts.get(i + 1).picture() == null, after));
            }
        }
        return out.toString();
    }

    /** spaceInPack: a space after the picture; spaceInWords: one after the words (never after none). */
    private static String one(Part p, boolean spaceInPack, boolean spaceInWords) {
        return MADE.computeIfAbsent(p.picture() + '\n' + p.words() + '\n' + p.hover() + '\n' + spaceInPack + spaceInWords, k -> {
            Component words = Text.parse(p.words());
            String plain = Text.plain(words);
            StringBuilder out = new StringBuilder("<shadow:#00000000>");
            TextColor colour = colour(words);
            boolean bold = bold(words);
            if (!p.hover().isEmpty()) {
                out.append("<hover:show_text:'").append(quote(p.hover())).append("'>");
            }
            if (colour != null) {
                out.append('<').append(colour.asHexString()).append('>');
            }
            out.append(bold ? "<bold>" : "").append("<lang_or:nano.").append(p.picture()).append(spaceInPack ? ".s" : "").append(":'")
                    .append(quote(plain.isEmpty() ? "" : plain + (spaceInWords ? " " : ""))).append("'>").append(bold ? "</bold>" : "");
            if (colour != null) {
                out.append("</").append(colour.asHexString()).append('>');
            }
            return out.append(p.hover().isEmpty() ? "" : "</hover>").append("</shadow>").toString();
        });
    }

    private static String quote(String s) {
        return s.replace("\\", "\\\\").replace("'", "\\'");
    }

    /** The colour of the first words. */
    private static TextColor colour(Component c) {
        if (c.color() != null) {
            return c.color();
        }
        for (Component child : c.children()) {
            TextColor found = colour(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static boolean bold(Component c) {
        if (c.decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE) {
            return true;
        }
        return !(c instanceof TextComponent t && !t.content().isBlank()) && !c.children().isEmpty() && bold(c.children().get(0));
    }

    /** The coin of the pack, for as long as economy.yml has the symbol it came with. */
    static String coin(String symbol) {
        return symbol.equals(Currency.DEFAULT_SYMBOL) ? "<gold><lang_or:nano.coin:⛃></gold>" : symbol;
    }
}
