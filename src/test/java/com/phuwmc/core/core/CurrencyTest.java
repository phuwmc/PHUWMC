package com.phuwmc.core.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CurrencyTest {

    @AfterEach
    void reset() {
        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins");
        Glyphs.updateSymbols(Map.of());
    }

    @Test
    void amountsUseTheFormatAndSymbol() {
        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins");
        assertEquals("<coin> 1,250 Coins", Currency.display(1250));
        assertEquals("<coin> 1 Coin", Currency.display(1));
        assertEquals("1,250 Coins", Currency.plain(1250));
    }

    @Test
    void coinTagBecomesTheGlyphFallback() {
        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins");
        Glyphs.updateSymbols(Map.of("coin_gold", "⛃"));
        assertEquals("⛃ 250 Coins", Text.plain(Text.parse(Currency.display(250))));
        assertEquals("Price: ⛃ 5", Text.plain(Text.parse("Price: <coin> 5")));
    }

    @Test
    void customFormatAndNoSymbol() {
        Currency.update("", "<amount> <name>", "Gem", "Gems");
        assertEquals("3 Gems", Text.plain(Text.parse(Currency.display(3))));
        Currency.update("$", "<symbol><amount>", "Dollar", "Dollars");
        assertEquals("$7", Text.plain(Text.parse(Currency.display(7))));
    }

    @Test
    void namesCannotInjectTags() {
        Currency.update("", "<amount> <name>", "<red>Coin", "<red>Coins");
        assertEquals("2 <red>Coins", Text.plain(Text.parse(Currency.display(2))));
    }
}
