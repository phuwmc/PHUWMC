package com.phuwmc.core.votes;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Map;

/**
 * The Votifier protocol, which vote sites use to tell a server about a vote.
 *
 * <ul>
 *   <li><b>v2</b> (current): the server greets with {@code VOTIFIER 2 <challenge>}; the site
 *       answers with the bytes 0x733A, a 16-bit length and JSON {@code {payload, signature}}.
 *       The payload is JSON with serviceName, username, address, timestamp, challenge (and maybe
 *       uuid); the signature is the base64 HMAC-SHA256 of the payload with the shared token.</li>
 *   <li><b>v1</b> (older sites): a 256-byte block, RSA-encrypted with the server's public key,
 *       holding the lines VOTE, serviceName, username, address, timeStamp.</li>
 * </ul>
 * No server objects here, so it is unit-tested directly.
 */
public final class VoteProtocol {

    /** v2 messages start with these two bytes. */
    public static final int V2_MAGIC = 0x733A;
    /** Largest v2 message accepted (the length field is 16 bits). */
    public static final int MAX_V2 = 65_535;

    /** A vote as the site sent it. */
    public record Vote(String service, String username, String address, String timestamp, String uuid, String protocol) {
    }

    /** A vote that can't be accepted; {@code reason} is safe to send back to the site. */
    public static final class VoteException extends Exception {
        public VoteException(String reason) {
            super(reason);
        }
    }

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String TOKEN_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789";

    private VoteProtocol() {
    }

    /** A fresh challenge for one connection. */
    public static String challenge() {
        return token(24);
    }

    /** A random token for vote sites (letters and digits). */
    public static String token(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(TOKEN_CHARS.charAt(RANDOM.nextInt(TOKEN_CHARS.length())));
        }
        return sb.toString();
    }

    public static String greeting(String challenge) {
        return "VOTIFIER 2 " + challenge + "\n";
    }

    // ---- v2 -------------------------------------------------------------------------

    /**
     * Checks and reads a v2 message.
     *
     * @param tokens service name (lower case) -> token; "default" is used for any other service
     */
    public static Vote readV2(String message, String challenge, Map<String, String> tokens) throws VoteException {
        JsonObject outer;
        JsonObject payload;
        String payloadText;
        try {
            outer = JsonParser.parseString(message).getAsJsonObject();
            payloadText = outer.get("payload").getAsString();
            payload = JsonParser.parseString(payloadText).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new VoteException("Malformed vote message");
        }
        String service = string(payload, "serviceName");
        String username = string(payload, "username");
        if (service.isEmpty() || username.isEmpty()) {
            throw new VoteException("Vote has no service or username");
        }
        String token = tokens.get(service.toLowerCase(java.util.Locale.ROOT));
        if (token == null) {
            token = tokens.get("default");
        }
        if (token == null || token.isEmpty()) {
            throw new VoteException("Unknown service '" + service + "'");
        }
        byte[] sent;
        try {
            sent = Base64.getDecoder().decode(outer.get("signature").getAsString());
        } catch (RuntimeException e) {
            throw new VoteException("Malformed signature");
        }
        if (!MessageDigest.isEqual(sent, hmac(token, payloadText))) {
            throw new VoteException("Signature is not valid (wrong token?)");
        }
        if (!challenge.equals(string(payload, "challenge"))) {
            throw new VoteException("Challenge is not valid");
        }
        if (!validName(username)) {
            throw new VoteException("Username is not valid");
        }
        String uuid = string(payload, "uuid");
        return new Vote(service, username, string(payload, "address"), string(payload, "timestamp"),
                uuid.isEmpty() ? null : uuid, "v2");
    }

    /** What a site sends for a v2 vote (used by tests and /vote test). */
    public static String writeV2(String token, String challenge, String service, String username, String address, long timestamp) {
        JsonObject payload = new JsonObject();
        payload.addProperty("serviceName", service);
        payload.addProperty("username", username);
        payload.addProperty("address", address);
        payload.addProperty("timestamp", timestamp);
        payload.addProperty("challenge", challenge);
        String text = payload.toString();
        JsonObject outer = new JsonObject();
        outer.addProperty("payload", text);
        outer.addProperty("signature", Base64.getEncoder().encodeToString(hmac(token, text)));
        return outer.toString();
    }

    public static String okReply() {
        return "{\"status\":\"ok\"}\r\n";
    }

    public static String errorReply(String reason) {
        JsonObject o = new JsonObject();
        o.addProperty("status", "error");
        o.addProperty("cause", "PHUWMC");
        o.addProperty("error", reason);
        return o + "\r\n";
    }

    static byte[] hmac(String token, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String string(JsonObject o, String key) {
        var e = o.get(key);
        if (e == null || e.isJsonNull()) {
            return "";
        }
        try {
            return e.getAsString().trim();
        } catch (RuntimeException ex) {
            return "";
        }
    }

    // ---- v1 -------------------------------------------------------------------------

    /** Decrypts and reads a 256-byte v1 block. */
    public static Vote readV1(byte[] block, PrivateKey key) throws VoteException {
        String text;
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.DECRYPT_MODE, key);
            text = new String(cipher.doFinal(block), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new VoteException("Could not decrypt the vote (wrong public key on the vote site?)");
        }
        String[] lines = text.split("\n", -1);
        if (lines.length < 5 || !lines[0].equals("VOTE")) {
            throw new VoteException("Malformed v1 vote");
        }
        String service = lines[1].trim(), username = lines[2].trim();
        if (service.isEmpty() || !validName(username)) {
            throw new VoteException("Vote has no service or a username that is not valid");
        }
        return new Vote(service, username, lines[3].trim(), lines[4].trim(), null, "v1");
    }

    /** What a site sends for a v1 vote (used by tests). */
    public static byte[] writeV1(PublicKey key, String service, String username, String address, String timestamp) {
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            return cipher.doFinal(("VOTE\n" + service + "\n" + username + "\n" + address + "\n" + timestamp + "\n")
                    .getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Keys -----------------------------------------------------------------------

    public static KeyPair newKeyPair() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            return g.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Keys as base64 text, the format vote sites ask for (and NuVotifier uses). */
    public static String encode(PublicKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    public static String encode(PrivateKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    public static KeyPair decode(String publicKey, String privateKey) throws GeneralSecurityException {
        KeyFactory f = KeyFactory.getInstance("RSA");
        PublicKey pub = f.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(publicKey.trim())));
        PrivateKey priv = f.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKey.trim())));
        return new KeyPair(pub, priv);
    }

    /** Minecraft usernames: 1-16 letters, digits and _ (Bedrock names through Geyser may start with . or *). */
    public static boolean validName(String name) {
        return name != null && name.matches("[.*]?[A-Za-z0-9_]{1,16}");
    }
}
