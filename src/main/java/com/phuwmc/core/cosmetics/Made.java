package com.phuwmc.core.cosmetics;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Color;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A cosmetic made in the Network Studio: a trail, an arrow trail, a win or kill effect drawn in up to three layers, or a
 * tag shown with the player's name. They come from the network_flags row "cosmetics" and are added to those of cosmetics.yml.
 */
public record Made(String kind, String key, String name, String icon, long price, String get, List<String> about, List<Layer> layers, String sound,
                   String text, List<String> colours, boolean bold, String where) {

    public static final String FLAG = "cosmetics";
    static final int MOST = 60;

    /** One layer: a particle, how it moves, its colours (only for DUST), how many (1 to 5) and how big (only for DUST). */
    public record Layer(String particle, String motion, List<String> colours, int amount, double size) {
    }

    record File(long rev, List<Made> list) {
    }

    /** The particles that can be chosen. {@link Trails} gives each the data it needs. */
    static final Set<String> PARTICLES = Set.of("DUST", "FLAME", "SOUL_FIRE_FLAME", "HEART", "NOTE", "SNOWFLAKE", "HAPPY_VILLAGER", "CRIT", "ENCHANTED_HIT",
            "CLOUD", "BUBBLE_POP", "CHERRY_LEAVES", "ENCHANT", "PORTAL", "CAMPFIRE_COSY_SMOKE", "DRIPPING_WATER", "DRIPPING_LAVA", "SPORE_BLOSSOM_AIR", "END_ROD",
            "ELECTRIC_SPARK", "SCULK_SOUL", "WITCH", "TOTEM_OF_UNDYING", "DRAGON_BREATH", "FIREWORK", "LAVA", "GLOW");

    static final Map<String, Set<String>> MOTIONS = Map.of(
            "trail", Set.of("BEHIND", "RISE", "FALL", "BURST", "DRIFT", "SWIRL", "ORBIT", "HALO", "STEPS"),
            "arrow", Set.of("LINE", "CLOUD", "SPIRAL"),
            "win", Set.of("BURST", "RING", "FOUNTAIN", "SPIRAL", "RAIN"),
            "kill", Set.of("BURST", "RING", "FOUNTAIN", "SPIRAL", "RAIN"),
            "tag", Set.of());

    /** What the database says. Anything that makes no sense is left out, so a bad row never breaks the others. */
    static File parse(String json) {
        List<Made> out = new ArrayList<>();
        long rev = 0;
        if (json != null && !json.isBlank()) {
            try {
                File f = new Gson().fromJson(json, File.class);
                if (f != null) {
                    rev = f.rev();
                    Set<String> seen = new HashSet<>();
                    for (Made m : f.list() == null ? List.<Made>of() : f.list()) {
                        if (out.size() < MOST && m != null && m.valid() && seen.add(m.kind + ":" + m.key)) {
                            out.add(m);
                        }
                    }
                }
            } catch (JsonSyntaxException e) {
                return new File(0, List.of());
            }
        }
        return new File(rev, List.copyOf(out));
    }

    private boolean valid() {
        if (kind == null || !MOTIONS.containsKey(kind) || key == null || !key.matches("made-\\d{1,9}") || name == null || name.isBlank() || name.length() > 40
                || name.matches("(?s).*[<>\\p{Cntrl}§].*") || price < 0 || price > 1_000_000_000 || get == null || !Set.of("buy", "free", "gift").contains(get)) {
            return false;
        }
        if (about != null && (about.size() > 3 || about.stream().anyMatch(l -> l == null || l.length() > 60 || l.matches("(?s).*[<>\\p{Cntrl}§].*")))) {
            return false;
        }
        if (kind.equals("tag")) {
            return text != null && !text.isBlank() && text.length() <= 24 && !text.matches("(?s).*[<>\\p{Cntrl}§&].*") && hexes(colours, 1);
        }
        return layers != null && !layers.isEmpty() && layers.size() <= 3 && layers.stream().allMatch(l -> l != null && l.particle() != null && PARTICLES.contains(l.particle())
                && l.motion() != null && MOTIONS.get(kind).contains(l.motion()) && l.amount() >= 1 && l.amount() <= 5 && l.size() >= 0.3 && l.size() <= 3
                && hexes(l.colours(), l.particle().equals("DUST") ? 1 : 0));
    }

    private static boolean hexes(List<String> list, int least) {
        return list == null ? least == 0 : list.size() >= least && list.size() <= 6 && list.stream().allMatch(c -> c != null && c.matches("#[0-9a-fA-F]{6}"));
    }

    static List<Color> colours(List<String> hex) {
        return hex == null ? List.of() : hex.stream().map(c -> Color.fromRGB(Integer.parseInt(c.substring(1), 16))).toList();
    }

    /** Only given by staff: never sold, never won. */
    public boolean giftOnly() {
        return get.equals("gift");
    }

    /** What the shop asks: nothing for a free one, and at least a coin for the others, as 0 means everyone's. */
    long shopPrice() {
        return get.equals("free") ? 0 : Math.max(1, price);
    }

    /** The picture of a mastery tag ("mastery_sumo") or an event tag ("tag_og"), or null: a tag made in the Studio is words. */
    public String picture() {
        // A picture the pack does not have (yet) shows as the words.
        return key.startsWith("mastery-") ? com.phuwmc.core.core.Pictures.mastery(key.substring("mastery-".length()))
                : key.startsWith(EventTag.KEY) ? "tag_" + key.substring(EventTag.KEY.length()).replace('-', '_') : null;
    }

    /** This tag in the row in front of a name. */
    public com.phuwmc.core.core.Pictures.Part part() {
        return new com.phuwmc.core.core.Pictures.Part(picture(), picture() == null ? Text.serialize(shown()) : "<" + colours.get(0) + ">" + (bold ? "<bold>" : "") + Text.escape(text),
                "<" + colours.get(0) + ">" + Text.escape(name) + "</" + colours.get(0) + ">" + (about == null || about.isEmpty() ? "" : "<newline><gray>" + Text.escape(about.get(0))));
    }

    /** The tag as players see it. The text is only ever text. */
    Component shown() {
        if (picture() != null) {
            return Text.parse(com.phuwmc.core.core.Pictures.row(List.of(part()), false));
        }
        return Text.parse((colours.size() == 1 ? "<" + colours.get(0) + ">" : "<gradient:" + String.join(":", colours) + ">") + (bold ? "<bold>" : "") + "<tag>",
                Placeholder.unparsed("tag", text));
    }

    boolean inChat() {
        return !"head".equals(where);
    }

    boolean overHead() {
        return !"chat".equals(where);
    }
}
