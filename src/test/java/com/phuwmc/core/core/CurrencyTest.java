package com.phuwmc.core.core;

import com.phuwmc.core.economy.EconomyModule;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CurrencyTest {

    @AfterEach
    void reset() {
        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins");
        Glyphs.update(Map.of());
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
    void eachPlayerSeesTheirOwnCoinSymbol() {
        Glyphs.update(Map.of("coin_gold", "\uE009"), Key.key("phuwmc", "ranks"));
        Glyphs.updateSymbols(Map.of("coin_gold", "\u26C3"));
        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins", "");
        String withPack = Text.plain(Text.parse(Currency.display(7), true));
        String without = Text.plain(Text.parse(Currency.display(7), false));
        assertTrue(withPack.contains("\uE009"), withPack);
        assertFalse(without.contains("\uE009"), without);
        assertTrue(without.contains("\u26C3"), without);

        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins", "\uE010");
        String ignored = Text.plain(Text.parse(Currency.display(7), false));
        assertFalse(ignored.contains("\uE010"), ignored);
        assertFalse(ignored.contains("\uE009"), ignored);
        assertTrue(ignored.contains("\u26C3"), ignored);

        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins", "G");
        String custom = Text.plain(Text.parse(Currency.display(7), false));
        assertTrue(custom.startsWith("G "), custom);
        assertFalse(custom.contains("\uE009"), custom);

        Currency.update("$", "<symbol><amount>", "Coin", "Coins", "");
        assertEquals("$7", Text.plain(Text.parse(Currency.display(7), false)));
        assertEquals("$7", Text.plain(Text.parse(Currency.display(7), true)));

        Glyphs.update(Map.of("coin_gold", "\uE009"), Key.key("phuwmc", "ranks"));
        Glyphs.updateSymbols(Map.of("coin_gold", "\u26C3"));
        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins", "");
        TagResolver coins = EconomyModule.amountTag("balance", 7);
        String taggedPack = Text.plain(Text.parse("Bal <balance>", true, coins));
        String taggedPlain = Text.plain(Text.parse("Bal <balance>", false, coins));
        assertTrue(taggedPack.contains("\uE009"), taggedPack);
        assertFalse(taggedPlain.contains("\uE009"), taggedPlain);
        assertTrue(taggedPlain.contains("\u26C3"), taggedPlain);
    }

    @Test
    void unknownShortcodesStayAndKnownGlyphsUseTheFallback() {
        Glyphs.update(Map.of("clock", "\uE010", "logo_hud", "\uE8FE", "admin", "\uE000"), Key.key("phuwmc", "ranks"));
        Glyphs.updateSymbols(Map.of("check", "✔", "users", "☺"));
        String plain = Text.plain(Text.parse(":clock: :admin: :users: :check: :missing: <click:run_command:'/banish confirm'>go</click>", false));
        assertFalse(plain.contains(":clock:"), plain);
        assertFalse(plain.contains(":admin:"), plain);
        assertTrue(plain.contains(":missing:"), plain);
        assertTrue(plain.contains("go"), plain);
        assertFalse(plain.contains("\uE010"), plain);
        assertFalse(plain.contains("\uE000"), plain);
        assertFalse(plain.contains("\uE8FE"), plain);
        String withPack = Text.plain(Text.parse(":admin:", true));
        assertTrue(withPack.contains("\uE000"), withPack);
        assertTrue(plain.contains("☺"), plain);
        assertTrue(plain.contains("✔"), plain);
        assertEquals("", Text.plain(Glyphs.shown("admin", false)));
        assertEquals("", Text.plain(Glyphs.shown("clock", false)));
        assertEquals("", Text.plain(Glyphs.shown("logo_hud", false)));
        assertTrue(Text.plain(Glyphs.shown("logo_hud", true)).contains("\uE8FE"));
    }

    @Test
    void customFormatAndNoSymbol() {
        Glyphs.update(Map.of("coin_gold", "\uE009"), Key.key("phuwmc", "ranks"));
        Glyphs.updateSymbols(Map.of());
        Currency.update("<white>:coin_gold:</white>", "<symbol> <amount> <name>", "Coin", "Coins", "");
        String bare = Text.plain(Text.parse(Currency.display(5), false));
        assertFalse(bare.startsWith(" "), bare);
        assertTrue(bare.startsWith("5"), bare);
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
