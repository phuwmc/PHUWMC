package com.phuwmc.core.resourcepack;

import com.phuwmc.core.core.Glyphs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

/**
 * A resource pack as players receive it: its exact bytes, their SHA-1 checksum, the glyph
 * registry read from it, and what the check found.
 *
 * @param glyphs glyph name -> character(s) and font
 * @param font   the font PHUWMC adds its own images to (from phuwmc-glyphs.json), e.g. "phuwmc:ranks"
 * @param check  the result of {@link PackCheck} on these bytes
 */
public record PackFile(byte[] bytes, String sha1, Map<String, Glyphs.Glyph> glyphs, String font, PackCheck.Result check) {

    /** The one file name PHUWMC uses for the server's pack. */
    public static final String NAME = "phuwmcpack.zip";
    public static final String MANIFEST = PackCheck.MANIFEST;

    /** Reads and checks a pack. Throws if it can't be used at all (the message says why). */
    public static PackFile read(Path file, PackCheck.Format server) throws IOException {
        return of(Files.readAllBytes(file), server);
    }

    public static PackFile of(byte[] bytes, PackCheck.Format server) throws IOException {
        PackCheck.Result check = PackCheck.check(bytes, server);
        if (check.fatal()) {
            throw new IOException(check.problems().getFirst().message());
        }
        return new PackFile(bytes, sha1(bytes), check.glyphs(), check.font(), check);
    }

    public static String sha1(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
