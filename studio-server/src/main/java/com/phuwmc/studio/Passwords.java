package com.phuwmc.studio;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Passwords are never stored: only a slow, salted hash of them (PBKDF2 with HMAC-SHA256, built into Java,
 * so no extra library). The stored text carries its own round count, so it can be raised later without
 * locking anyone out.
 */
public final class Passwords {

    /** OWASP's figure for PBKDF2-HMAC-SHA256. */
    public static final int ROUNDS = 600_000;
    public static final int MIN_LENGTH = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Passwords() {
    }

    /** Why this password is refused, or null when it may be used. */
    public static String weak(String password, String username) {
        if (password == null || password.length() < MIN_LENGTH) {
            return "the password must be at least " + MIN_LENGTH + " characters";
        }
        if (password.length() > 256) {
            return "the password is too long";
        }
        if (username != null && !username.isBlank() && password.toLowerCase().contains(username.toLowerCase())) {
            return "the password must not contain the username";
        }
        if (password.chars().distinct().count() < 5) {
            return "the password repeats the same few characters";
        }
        return null;
    }

    public static String hash(String password) {
        return hash(password, ROUNDS);
    }

    static String hash(String password, int rounds) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        Base64.Encoder b64 = Base64.getEncoder().withoutPadding();
        return "pbkdf2-sha256$" + rounds + "$" + b64.encodeToString(salt) + "$" + b64.encodeToString(derive(password, salt, rounds));
    }

    /** True only for the right password. Takes the same time for a wrong password as for a right one. */
    public static boolean matches(String password, String stored) {
        if (password == null || stored == null) {
            return false;
        }
        String[] parts = stored.split("\\$");
        if (parts.length != 4 || !parts[0].equals("pbkdf2-sha256")) {
            return false;
        }
        try {
            int rounds = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] want = Base64.getDecoder().decode(parts[3]);
            return rounds > 0 && MessageDigest.isEqual(want, derive(password, salt, rounds));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt, int rounds) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, rounds, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A random token nobody can guess: for sessions and the one-time setup code. */
    public static String token(int bytes) {
        byte[] raw = new byte[bytes];
        RANDOM.nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }
}
