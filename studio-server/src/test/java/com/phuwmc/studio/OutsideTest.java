package com.phuwmc.studio;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OutsideTest {

    private static byte[] zip(String... names) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (String n : names) {
                z.putNextEntry(new ZipEntry(n));
                z.write(1);
            }
        }
        return out.toByteArray();
    }

    @Test
    void onlyARealPackIsTaken() throws Exception {
        assertNull(Outside.mistake(zip("pack.mcmeta", "assets/x.png")));
        assertTrue(Outside.mistake(zip("My pack/pack.mcmeta")).contains("inside a folder"));
        assertTrue(Outside.mistake(zip("a.txt")).contains("no pack.mcmeta"));
        assertTrue(Outside.mistake("hello".getBytes()).contains("not a .zip"));
    }

    @Test
    void theFingerprintIsTheOneTheGameUses() {
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", Outside.sha1("abc".getBytes()));
    }
}
