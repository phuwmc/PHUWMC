package com.phuwmc.core.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Where each message is shown (calm.yml): chat, above the hotbar, as a title, or not at all. The texts
 * stay in messages.yml; this only moves them, so a match no longer fills the chat with lines that
 * matter for a second. {@link Messages#send} asks here for every message it sends to a player.
 */
public final class Calm {

    public enum How { CHAT, HIDE, ACTIONBAR, TITLE }

    /** What calm.yml says. */
    public record Settings(boolean enabled, List<Pattern> hide, List<Pattern> actionbar, List<Pattern> title, List<Pattern> explainOnce,
                           boolean quietInGames, boolean noPrefixInGames) {

        public Settings(boolean enabled, List<Pattern> hide, List<Pattern> actionbar, List<Pattern> title, List<Pattern> explainOnce,
                        boolean quietInGames) {
            this(enabled, hide, actionbar, title, explainOnce, quietInGames, false);
        }


        public static Settings from(Cfg c) {
            return new Settings(c.bool("enabled"), globs(c.lines("hide")), globs(c.lines("actionbar")), globs(c.lines("title")),
                    globs(c.lines("explain-once")), c.bool("quiet-in-games"), c.bool("no-prefix-in-games"));
        }

        /** Where a message with this key goes. */
        public How how(String key) {
            if (!enabled || key == null) {
                return How.CHAT;
            }
            if (matches(hide, key)) {
                return How.HIDE;
            }
            if (matches(title, key)) {
                return How.TITLE;
            }
            return matches(actionbar, key) ? How.ACTIONBAR : How.CHAT;
        }

        public boolean explainedOnce(String key) {
            return enabled && matches(explainOnce, key);
        }
    }

    private static final Settings OFF = new Settings(false, List.of(), List.of(), List.of(), List.of(), false);
    private static volatile Settings settings = OFF;
    private static volatile Predicate<Player> inGame = p -> false;
    private static volatile Plugin plugin;

    private Calm() {
    }

    public static void update(Plugin owner, Settings next, Predicate<Player> playing) {
        plugin = owner;
        settings = next == null ? OFF : next;
        inGame = playing == null ? p -> false : playing;
    }

    public static Settings settings() {
        return settings;
    }

    /** Whether this player is waiting for, playing or watching a minigame (whatever calm.yml says). */
    public static boolean playing(Player p) {
        return inGame.test(p);
    }

    /** Whether a line with this key goes to this player without the prefix: a game's own line, to someone in a game. */
    public static boolean bare(Player p, String key) {
        Settings s = settings;
        return s.enabled() && s.noPrefixInGames() && key != null && key.startsWith("minigames.") && inGame.test(p);
    }

    /** Whether this player is left alone right now: in a game, with calm.yml quiet-in-games on. */
    public static boolean quiet(Player p) {
        Settings s = settings;
        return s.enabled() && s.quietInGames() && inGame.test(p);
    }

    static List<Pattern> globs(List<String> keys) {
        List<Pattern> out = new ArrayList<>();
        for (String key : keys) {
            if (key != null && !key.isBlank()) {
                out.add(glob(key.trim()));
            }
        }
        return List.copyOf(out);
    }

    /** A key with * for any one part of it (no dots), or the end of a part: minigames.*.out-*. */
    static Pattern glob(String key) {
        StringBuilder b = new StringBuilder();
        for (String piece : key.split("\\*", -1)) {
            if (b.length() > 0) {
                b.append("[^.]*");
            }
            b.append(Pattern.quote(piece));
        }
        return Pattern.compile(b.toString());
    }

    static boolean matches(List<Pattern> patterns, String key) {
        for (Pattern p : patterns) {
            if (p.matcher(key).matches()) {
                return true;
            }
        }
        return false;
    }

    /**
     * A line as a title: its first sentence is the big line and the rest the small one. A first
     * sentence too long to read as a title makes the whole line the small one.
     */
    static String[] split(String plain) {
        String text = plain.trim();
        int cut = -1;
        for (int i = 0; i < text.length() - 1; i++) {
            char c = text.charAt(i);
            if ((c == '!' || c == '.' || c == '?') && text.charAt(i + 1) == ' ') {
                cut = i + 1;
                break;
            }
        }
        String first = cut < 0 ? text : text.substring(0, cut);
        String rest = cut < 0 ? "" : text.substring(cut).trim();
        if (first.length() > 30) {
            return new String[]{"", text};
        }
        return new String[]{first, rest};
    }

    /** Shows a message as a title. With explain-once, the small line is left out after the first time. */
    static void title(Player p, String key, Component message) {
        String[] parts = split(PlainTextComponentSerializer.plainText().serialize(message));
        boolean explain = settings.explainedOnce(key);
        if (explain && !parts[0].isEmpty() && !parts[1].isEmpty() && seen(p, parts[1])) {
            parts[1] = "";
        }
        Component big = Component.text(parts[0], NamedTextColor.GOLD, TextDecoration.BOLD);
        Component small = Component.text(parts[1], NamedTextColor.GRAY);
        long stay = parts[1].length() > 40 ? 4500 : 2500;
        p.showTitle(Title.title(big, small, Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(stay), Duration.ofMillis(500))));
    }

    /** Whether this player has been shown this explanation before (and notes that they now have). */
    private static boolean seen(Player p, String explanation) {
        Plugin owner = plugin;
        if (owner == null) {
            return false;
        }
        // Numbers differ from match to match ("every 2 seconds"): the words are what was explained.
        String mark = Integer.toHexString(explanation.replaceAll("[0-9]+", "#").hashCode());
        NamespacedKey key = new NamespacedKey(owner, "explained");
        String had = p.getPersistentDataContainer().getOrDefault(key, PersistentDataType.STRING, "");
        for (String each : had.split(",")) {
            if (each.equals(mark)) {
                return true;
            }
        }
        String now = had.isEmpty() ? mark : had + "," + mark;
        if (now.length() > 4000) {
            now = now.substring(now.indexOf(',', now.length() - 3000) + 1);
        }
        p.getPersistentDataContainer().set(key, PersistentDataType.STRING, now);
        return false;
    }
}
