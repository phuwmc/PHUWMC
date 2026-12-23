package com.phuwmc.studio;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The six-digit codes of an authenticator app (RFC 6238: HMAC-SHA1, 30 seconds, 6 digits), and the recovery codes. */
public final class Totp {

    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom RANDOM = new SecureRandom();
    static final long STEP_MS = 30_000L;

    private Totp() {
    }

    /** A new secret for the app: 160 bits. */
    public static String newSecret() {
        return random(20);
    }

    /** Eight single-use codes for when the phone is lost, 80 bits each. Only their hashes are stored. */
    public static List<String> recoveryCodes() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String s = random(10).toLowerCase(Locale.ROOT);
            out.add(s.substring(0, 4) + "-" + s.substring(4, 8) + "-" + s.substring(8, 12) + "-" + s.substring(12, 16));
        }
        return out;
    }

    /** A recovery code as it is hashed: typed with or without dashes, spaces and capitals, it is the same code. */
    public static String recoveryHash(String code) {
        return Publishing.hash(code.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "").getBytes(StandardCharsets.UTF_8));
    }

    /** What the QR code holds. */
    public static String link(String secret, String username) {
        return "otpauth://totp/Network%20Studio:" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "?secret=" + secret + "&issuer=Network%20Studio";
    }

    public static String code(String secret, long step) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(decode(secret), "HmacSHA1"));
            byte[] h = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int at = h[h.length - 1] & 0xf;
            int n = ByteBuffer.wrap(h, at, 4).getInt() & 0x7fffffff;
            return String.format("%06d", n % 1_000_000);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The 30-second step this code belongs to, or -1 when it is wrong. One step either side is allowed for a clock
     * that is a little off. A step at or before the last one used is refused, so a code works once.
     */
    public static long match(String secret, String typed, long now, long lastStep) {
        String code = typed == null ? "" : typed.replaceAll("\\s", "");
        if (!code.matches("[0-9]{6}")) {
            return -1;
        }
        long current = now / STEP_MS;
        for (long step = current - 1; step <= current + 1; step++) {
            if (step > lastStep && MessageDigest.isEqual(code(secret, step).getBytes(StandardCharsets.UTF_8), code.getBytes(StandardCharsets.UTF_8))) {
                return step;
            }
        }
        return -1;
    }

    private static String random(int bytes) {
        byte[] raw = new byte[bytes];
        RANDOM.nextBytes(raw);
        return encode(raw);
    }

    static String encode(byte[] raw) {
        StringBuilder sb = new StringBuilder();
        int buffer = 0;
        int bits = 0;
        for (byte b : raw) {
            buffer = (buffer << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 5) {
                bits -= 5;
                sb.append(BASE32.charAt((buffer >> bits) & 31));
            }
            buffer &= (1 << bits) - 1;
        }
        if (bits > 0) {
            sb.append(BASE32.charAt((buffer << (5 - bits)) & 31));
        }
        return sb.toString();
    }

    static byte[] decode(String text) {
        ByteBuffer out = ByteBuffer.allocate(text.length() * 5 / 8);
        int buffer = 0;
        int bits = 0;
        for (char ch : text.toCharArray()) {
            buffer = (buffer << 5) | BASE32.indexOf(ch);
            bits += 5;
            if (bits >= 8) {
                bits -= 8;
                out.put((byte) (buffer >> bits));
            }
            buffer &= (1 << bits) - 1;
        }
        return out.array();
    }
}
