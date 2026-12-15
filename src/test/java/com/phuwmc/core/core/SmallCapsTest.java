package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Small capitals, the same as the Studio's Small Text tool: tags, placeholders and codes stay. */
class SmallCapsTest {

    @Test
    void lettersBecomeSmallCapitals() {
        assertEquals("ᴄᴀꜱɪɴᴏ", SmallCaps.convert("Casino"));
        assertEquals("ᴛʜᴇ ᴄʟᴀᴡ!", SmallCaps.convert("THE CLAW!"));
        assertEquals("ᴘᴀʀᴛɪᴄɪᴘᴀɴᴛꜱ", SmallCaps.convert("participants"));
        assertEquals("ǫx 123", SmallCaps.convert("qx 123"));
    }

    @Test
    void tagsPlaceholdersAndCodesStay() {
        assertEquals("<red><bold>ᴄᴀꜱɪɴᴏ</bold> %casino_cooldown% :coin_gold: &aᴏᴋ {player}",
                SmallCaps.convert("<red><bold>Casino</bold> %casino_cooldown% :coin_gold: &aok {player}"));
        assertEquals("", SmallCaps.convert(null));
    }
}
