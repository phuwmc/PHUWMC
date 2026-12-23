package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PackSenderTest {

    private static String json(String url, String sha1, boolean on) {
        return "{\"url\":\"" + url + "\",\"sha1\":\"" + sha1 + "\",\"required\":false,\"prompt\":\"hi\",\"on\":" + on + "}";
    }

    @Test
    void onlyAPackThatIsOnAndHasAWebAddressIsSent() {
        assertEquals("https://x.example/a.zip", PackSender.Pack.parse(json("https://x.example/a.zip", "a".repeat(40), true)).url());
        assertEquals("", PackSender.Pack.parse(json("https://x.example/a.zip", "", true)).sha1());
        assertNull(PackSender.Pack.parse(json("https://x.example/a.zip", "a".repeat(40), false)));
        assertNull(PackSender.Pack.parse(json("file:///etc/passwd", "", true)));
        assertNull(PackSender.Pack.parse(json("https://x.example/a.zip", "nothex", true)));
        assertNull(PackSender.Pack.parse(""));
        assertNull(PackSender.Pack.parse(null));
    }
}
