package com.phuwmc.core.core;

import java.text.NumberFormat;
import java.util.Locale;

/**
 * How coins look everywhere, from one place (economy.yml, currency section).
 *
 * <ul>
 *   <li>{@code <coin>} in any PHUWMC text is the coin symbol ({@code symbol}, by default the
 *       {@code :coin_gold:} glyph, or ⛃ from glyphs.yml when the pack has none).</li>
 *   <li>{@link #display(long)} writes an amount the configured way ({@code format}), e.g.
 *       "⛃ 250 Coins". Every coin message, reward and menu uses it.</li>
 * </ul>
 * Plain data, so it also works while the economy module is off.
 */
public final class Currency {

    public static final String DEFAULT_SYMBOL = "<white>:coin_gold:</white>";
    public static final String DEFAULT_FORMAT = "<symbol> <amount> <name>";

    private record State(String symbol, String format, String singular, String plural) {
    }

    private static volatile State state = new State(DEFAULT_SYMBOL, DEFAULT_FORMAT, "Coin", "Coins");

    private Currency() {
    }

    public static void update(String symbol, String format, String singular, String plural) {
        state = new State(symbol == null ? "" : symbol, format == null || format.isBlank() ? DEFAULT_FORMAT : format,
                singular, plural);
    }

    /** The symbol as MiniMessage text (may be empty). */
    public static String symbol() {
        return state.symbol();
    }

    /** Replaces {@code <coin>} with the symbol. Runs before glyph shortcodes, so :coin_gold: works. */
    public static String expand(String text) {
        if (text == null || !text.contains("<coin>")) {
            return text;
        }
        return text.replace("<coin>", state.symbol());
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
