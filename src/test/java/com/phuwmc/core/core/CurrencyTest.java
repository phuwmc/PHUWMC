package com.phuwmc.core.core;

import com.phuwmc.core.economy.EconomyModule;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CurrencyTest {

    @AfterEach
    void reset() {
        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins");
    }

    @Test
    void amountsUseTheFormatAndSymbol() {
        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins");
        assertEquals("<coin> 1,250 Coins", Currency.display(1250));
        assertEquals("<coin> 1 Coin", Currency.display(1));
        assertEquals("1,250 Coins", Currency.plain(1250));
    }

    @Test
    void theCoinIsAGoldSymbolForEveryone() {
        Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins");
        assertEquals("⛃ 250 Coins", Text.plain(Text.parse(Currency.display(250))));
        assertEquals("Price: ⛃ 5", Text.plain(Text.parse("Price: <coin> 5")));
        assertEquals(Text.plain(Text.parse(Currency.display(7), true)), Text.plain(Text.parse(Currency.display(7), false)));
        TagResolver coins = EconomyModule.amountTag("balance", 7);
        assertEquals("Bal ⛃ 7 Coins", Text.plain(Text.parse("Bal <balance>", false, coins)));
        Currency.update("$", "<symbol><amount>", "Coin", "Coins", "");
        assertEquals("$7", Text.plain(Text.parse(Currency.display(7), false)));
    }

    @Test
    void shortcodesAreNotSpecialAnyMore() {
        String plain = Text.plain(Text.parse(":clock: :admin: :missing: <click:run_command:'/banish confirm'>go</click>", false));
        assertTrue(plain.contains(":clock:"), plain);
        assertTrue(plain.contains(":admin:"), plain);
        assertTrue(plain.contains("go"), plain);
    }

    @Test
    void customFormatAndNoSymbol() {
        Currency.update("", "<symbol> <amount> <name>", "Coin", "Coins", "");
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
