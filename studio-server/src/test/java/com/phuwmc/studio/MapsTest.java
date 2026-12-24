package com.phuwmc.studio;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MapsTest {

    @Test
    void onlyPicturesArePictures() {
        assertEquals("image/jpeg", Maps.type(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 1}));
        assertEquals("image/png", Maps.type(new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0}));
        assertEquals("image/webp", Maps.type("RIFF1234WEBPVP8 ".getBytes(StandardCharsets.US_ASCII)));
        for (String no : new String[]{"", "<svg onload=alert(1)>", "<html><script>", "GIF89a.........", "RIFF1234WAVE...."}) {
            assertNull(Maps.type(no.getBytes(StandardCharsets.US_ASCII)), no);
        }
    }
}
