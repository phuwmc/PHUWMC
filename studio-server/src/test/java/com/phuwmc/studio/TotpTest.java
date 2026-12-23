package com.phuwmc.studio;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class TotpTest {

    private static final String SECRET = Totp.encode("12345678901234567890".getBytes(StandardCharsets.UTF_8));

    @Test
    void codesAreTheOnesInTheStandard() {
        // RFC 6238 appendix B (SHA-1), last six of its eight digits.
        assertEquals("287082", Totp.code(SECRET, 59 / 30));
        assertEquals("081804", Totp.code(SECRET, 1111111109L / 30));
        assertEquals("050471", Totp.code(SECRET, 1111111111L / 30));
        assertEquals("005924", Totp.code(SECRET, 1234567890L / 30));
        assertEquals("279037", Totp.code(SECRET, 2000000000L / 30));
    }

    @Test
    void theSecretSurvivesItsTextForm() {
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", SECRET);
        assertArrayEquals("12345678901234567890".getBytes(StandardCharsets.UTF_8), Totp.decode(SECRET));
        assertEquals(32, Totp.newSecret().length());
        assertNotEquals(Totp.newSecret(), Totp.newSecret());
    }

    @Test
    void aCodeWorksOnceAndOnlyAroundItsTime() {
        long now = 1234567890_000L;
        long step = now / Totp.STEP_MS;
        String code = Totp.code(SECRET, step);
        assertEquals(step, Totp.match(SECRET, code, now, -1));
        assertEquals(step, Totp.match(SECRET, code.substring(0, 3) + " " + code.substring(3), now, -1), "a space is fine");
        assertEquals(step, Totp.match(SECRET, code, now + Totp.STEP_MS, -1), "one step late is fine");
        assertEquals(-1, Totp.match(SECRET, code, now + 2 * Totp.STEP_MS, -1), "two steps late is not");
        assertEquals(-1, Totp.match(SECRET, code, now, step), "a used code is refused");
        assertEquals(-1, Totp.match(SECRET, "", now, -1));
        assertEquals(-1, Totp.match(SECRET, null, now, -1));
        assertEquals(-1, Totp.match(SECRET, "abcdef", now, -1));
    }

    @Test
    void recoveryCodesAreDifferentAndForgivingToType() {
        List<String> codes = Totp.recoveryCodes();
        assertEquals(8, new HashSet<>(codes).size());
        String code = codes.get(0);
        assertEquals(Totp.recoveryHash(code), Totp.recoveryHash(" " + code.toUpperCase().replace("-", "") + " "));
        assertNotEquals(Totp.recoveryHash(code), Totp.recoveryHash(codes.get(1)));
    }
}
