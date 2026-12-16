package com.phuwmc.core.music;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OggLengthTest {

    private static byte[] page(long granule, byte[] body) {
        ByteBuffer b = ByteBuffer.allocate(27 + body.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("OggS".getBytes(StandardCharsets.US_ASCII)).put((byte) 0).put((byte) 0).putLong(granule);
        b.putInt(1).putInt(0).putInt(0).put((byte) 0);
        b.put(body);
        return b.array();
    }

    private static byte[] ident(int rate) {
        ByteBuffer b = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 1).put("vorbis".getBytes(StandardCharsets.US_ASCII)).putInt(0).put((byte) 2).putInt(rate);
        return b.array();
    }

    @Test
    void theLengthIsTheLastPagesSamplesOverTheSampleRate() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(page(0, ident(44_100)));
        out.write(page(44_100L * 30, new byte[40]));
        out.write(page(44_100L * 95, new byte[40]));
        assertEquals(95.0, OggLength.seconds(out.toByteArray()), 0.001);
    }

    @Test
    void aFileThatIsNotOggHasNoLength() {
        assertEquals(-1, OggLength.seconds("ID3 this is an mp3 renamed to .ogg, not an Ogg file at all".getBytes(StandardCharsets.US_ASCII)));
        assertEquals(-1, OggLength.seconds(new byte[0]));
    }
}
