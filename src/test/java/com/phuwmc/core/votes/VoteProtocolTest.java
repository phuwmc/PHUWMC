package com.phuwmc.core.votes;

import com.phuwmc.core.core.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataOutputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoteProtocolTest {

    private static final Map<String, String> TOKENS = Map.of("default", "secret-token");

    @TempDir
    Path dir;

    @Test
    void v2VoteIsReadWhenSignedWithTheToken() throws Exception {
        String msg = VoteProtocol.writeV2("secret-token", "abc", "TestSite", "Steve", "1.2.3.4", 1700000000000L);
        VoteProtocol.Vote v = VoteProtocol.readV2(msg, "abc", TOKENS);
        assertEquals("TestSite", v.service());
        assertEquals("Steve", v.username());
        assertEquals("1700000000000", v.timestamp());
        assertEquals("v2", v.protocol());
        assertNull(v.uuid());
    }

    @Test
    void v2RefusesWrongTokenChallengeAndGarbage() {
        String wrongToken = VoteProtocol.writeV2("other", "abc", "TestSite", "Steve", "", 1);
        assertThrows(VoteProtocol.VoteException.class, () -> VoteProtocol.readV2(wrongToken, "abc", TOKENS));
        String ok = VoteProtocol.writeV2("secret-token", "abc", "TestSite", "Steve", "", 1);
        assertThrows(VoteProtocol.VoteException.class, () -> VoteProtocol.readV2(ok, "different", TOKENS));
        assertThrows(VoteProtocol.VoteException.class, () -> VoteProtocol.readV2("{not json", "abc", TOKENS));
        String badName = VoteProtocol.writeV2("secret-token", "abc", "TestSite", "<red>Steve", "", 1);
        assertThrows(VoteProtocol.VoteException.class, () -> VoteProtocol.readV2(badName, "abc", TOKENS));
        // A tampered payload no longer matches its signature.
        String tampered = ok.replace("Steve", "Alex1");
        assertThrows(VoteProtocol.VoteException.class, () -> VoteProtocol.readV2(tampered, "abc", TOKENS));
    }

    @Test
    void v2UsesASitesOwnTokenWhenThereIsOne() throws Exception {
        Map<String, String> tokens = Map.of("default", "a", "specialsite", "b");
        String msg = VoteProtocol.writeV2("b", "c", "SpecialSite", "Steve", "", 1);
        assertEquals("Steve", VoteProtocol.readV2(msg, "c", tokens).username());
        String withDefault = VoteProtocol.writeV2("a", "c", "SpecialSite", "Steve", "", 1);
        assertThrows(VoteProtocol.VoteException.class, () -> VoteProtocol.readV2(withDefault, "c", tokens));
    }

    @Test
    void v1VoteRoundTripsThroughRsa() throws Exception {
        KeyPair keys = VoteProtocol.newKeyPair();
        byte[] block = VoteProtocol.writeV1(keys.getPublic(), "OldSite", "Alex", "5.6.7.8", "12345");
        assertEquals(256, block.length);
        VoteProtocol.Vote v = VoteProtocol.readV1(block, keys.getPrivate());
        assertEquals("OldSite", v.service());
        assertEquals("Alex", v.username());
        assertEquals("12345", v.timestamp());
        KeyPair other = VoteProtocol.newKeyPair();
        assertThrows(VoteProtocol.VoteException.class, () -> VoteProtocol.readV1(block, other.getPrivate()));
        // Saved and read back as text (data/votifier/rsa).
        KeyPair again = VoteProtocol.decode(VoteProtocol.encode(keys.getPublic()), VoteProtocol.encode(keys.getPrivate()));
        assertEquals("Alex", VoteProtocol.readV1(block, again.getPrivate()).username());
    }

    @Test
    void serverAcceptsV1AndV2AndRefusesBadVotes() throws Exception {
        KeyPair keys = VoteProtocol.newKeyPair();
        List<VoteProtocol.Vote> got = new CopyOnWriteArrayList<>();
        VoteServer server = new VoteServer(Logger.getAnonymousLogger(),
                new VoteServer.Settings("127.0.0.1", 0, TOKENS, keys.getPrivate(), true, false), got::add);
        server.start();
        try {
            assertTrue(sendV2(server.port(), "secret-token", "Steve").contains("\"ok\""));
            assertTrue(sendV2(server.port(), "wrong", "Steve").contains("error"));
            try (Socket s = new Socket("127.0.0.1", server.port())) {
                new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
                s.getOutputStream().write(VoteProtocol.writeV1(keys.getPublic(), "OldSite", "Alex", "", "9"));
                s.getOutputStream().flush();
                s.shutdownOutput();
                s.getInputStream().read();
            }
            for (int i = 0; i < 50 && got.size() < 2; i++) {
                Thread.sleep(50);
            }
        } finally {
            server.stop();
        }
        assertEquals(2, got.size());
        assertTrue(got.stream().anyMatch(v -> v.username().equals("Steve") && v.protocol().equals("v2")));
        assertTrue(got.stream().anyMatch(v -> v.username().equals("Alex") && v.protocol().equals("v1")));
    }

    private static String sendV2(int port, String token, String name) throws Exception {
        try (Socket s = new Socket("127.0.0.1", port)) {
            s.setSoTimeout(5000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String challenge = in.readLine().split(" ")[2];
            byte[] msg = VoteProtocol.writeV2(token, challenge, "TestSite", name, "", System.nanoTime())
                    .getBytes(StandardCharsets.UTF_8);
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            out.writeShort(VoteProtocol.V2_MAGIC);
            out.writeShort(msg.length);
            out.write(msg);
            out.flush();
            String reply = in.readLine();
            return reply == null ? "" : reply;
        }
    }

    @Test
    void aRepeatedVoteIsSavedOnce() throws Exception {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("v.db"));
        assertTrue(db.open());
        VoteProtocol.Vote v = new VoteProtocol.Vote("Site", "Steve", "", "100", null, "v2");
        assertTrue(db.query(c -> VotesModule.insert(c, v, "100", 1)).get());
        assertFalse(db.query(c -> VotesModule.insert(c, v, "100", 2)).get(), "same site, name and time: ignored");
        VoteProtocol.Vote lower = new VoteProtocol.Vote("Site", "steve", "", "100", null, "v2");
        assertFalse(db.query(c -> VotesModule.insert(c, lower, "100", 3)).get(), "names are compared without case");
        VoteProtocol.Vote next = new VoteProtocol.Vote("Site", "Steve", "", "200", null, "v2");
        assertTrue(db.query(c -> VotesModule.insert(c, next, "200", 4)).get(), "a new vote counts");
        db.close();
    }
}
