package com.phuwmc.core.core;

import java.text.NumberFormat;
import java.util.Locale;

/**
 * How coins look everywhere, from one place (economy.yml, currency section).
 *
 * <ul>
 *   <li>{@code <coin>} in any PHUWMC text is the coin symbol ({@code symbol}). A player who has
 *       the resource pack sees the pack glyph. Everyone else sees {@code fallback}, or the
 *       glyphs.yml symbol for that shortcode (⛃ by default). A private-use pack character is
 *       never sent to someone who does not have the pack.</li>
 *   <li>{@link #display(long)} writes an amount the configured way ({@code format}), e.g.
 *       "⛃ 250 Coins". Every coin message, reward and menu uses it.</li>
 * </ul>
 * Plain data, so it also works while the economy module is off.
 */
public final class Currency {

    public static final String DEFAULT_SYMBOL = "<white>:coin_gold:</white>";
    public static final String DEFAULT_FORMAT = "<symbol> <amount> <name>";

    private record State(String symbol, String format, String singular, String plural, String fallback) {
    }

    private static volatile State state = new State(DEFAULT_SYMBOL, DEFAULT_FORMAT, "Coin", "Coins", "");

    private Currency() {
    }

    public static void update(String symbol, String format, String singular, String plural) {
        update(symbol, format, singular, plural, "");
    }

    /**
     * @param fallback what players without the pack see. Empty means the glyphs.yml symbol
     *                 for the shortcode in {@code symbol}. A private-use character is ignored.
     */
    public static void update(String symbol, String format, String singular, String plural, String fallback) {
        state = new State(symbol == null ? "" : symbol, format == null || format.isBlank() ? DEFAULT_FORMAT : format,
                singular, plural, fallback == null ? "" : fallback);
    }

    /** The symbol as MiniMessage text (may be empty). This is the pack form. */
    public static String symbol() {
        return state.symbol();
    }

    /**
     * The symbol for one viewer. Pack players get {@code symbol}. Everyone else gets a symbol
     * that contains no private-use character: the configured fallback, then the glyphs.yml
     * symbol, then nothing.
     */
    public static String symbolFor(boolean packLoaded) {
        State s = state;
        if (packLoaded || !Glyphs.usesPrivateUse(s.symbol())) {
            return s.symbol();
        }
        if (!s.fallback().isBlank() && !Glyphs.containsPrivateUse(s.fallback())) {
            return s.fallback();
        }
        String derived = Glyphs.symbolsFor(s.symbol());
        return derived != null && !Glyphs.containsPrivateUse(derived) ? derived : "";
    }

    /** Replaces {@code <coin>} with the pack symbol. Runs before glyph shortcodes. */
    public static String expand(String text) {
        return expand(text, true);
    }

    /** Replaces {@code <coin>} with the symbol that viewer should see. */
    public static String expand(String text, boolean packLoaded) {
        if (text == null || !text.contains("<coin>")) {
            return text;
        }
        String symbol = symbolFor(packLoaded);
        if (symbol.isEmpty()) {
            return text.replace("<coin> ", "").replace(" <coin>", "").replace("<coin>", "");
        }
        return text.replace("<coin>", symbol);
    }

    public static String number(long n) {
        return NumberFormat.getIntegerInstance(Locale.US).format(n);
    }

    public static String name(long n) {
        State s = state;
        return n == 1 ? s.singular() : s.plural();
    }

    /** An amount as MiniMessage text in the configured format ("<coin> 250 Coins"). */
    public static String display(long n) {
        State s = state;
        String out = s.format().replace("<symbol>", "<coin>").replace("<amount>", number(n))
                .replace("<name>", Text.escape(name(n)));
        // An empty symbol leaves no stray space in front.
        if (s.symbol().isEmpty()) {
            out = out.replace("<coin> ", "").replace(" <coin>", "").replace("<coin>", "");
        }
        return out;
    }

    /** "250 Coins", for logs and the console. */
    public static String plain(long n) {
        return number(n) + " " + name(n);
    }
}
