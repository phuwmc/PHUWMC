package com.phuwmc.core.music;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NbsTest {

    /** One note to write: tick, layer, instrument, key, velocity, panning, fine pitch. */
    record N(int tick, int layer, int inst, int key, int vel, int pan, int fine) {
    }

    /** Writes a .nbs file the way Note Block Studio does, in the given format version (0 = the original format). */
    static byte[] write(int version, String title, String author, String original, double tempo, int layers, List<N> notes,
                        int[] layerVolume, List<String[]> custom) {
        Out o = new Out();
        int last = notes.stream().mapToInt(N::tick).max().orElse(0);
        if (version == 0) {
            o.s16(last + 1);
        } else {
            o.s16(0);
            o.u8(version);
            o.u8(16);
            if (version >= 3) {
                o.s16(last + 1);
            }
        }
        o.s16(layers);
        o.str(title);
        o.str(author);
        o.str(original);
        o.str("a test song");
        o.s16((int) Math.round(tempo * 100));
        o.u8(0);
        o.u8(10);
        o.u8(4);
        for (int i = 0; i < 5; i++) {
            o.i32(i);
        }
        o.str("");
        if (version >= 4) {
            o.u8(1);
            o.u8(0);
            o.s16(0);
        }
        List<N> sorted = new ArrayList<>(notes);
        sorted.sort((a, b) -> a.tick != b.tick ? Integer.compare(a.tick, b.tick) : Integer.compare(a.layer, b.layer));
        int tick = -1, i = 0;
        while (i < sorted.size()) {
            int t = sorted.get(i).tick;
            o.s16(t - tick);
            tick = t;
            int layer = -1;
            while (i < sorted.size() && sorted.get(i).tick == t) {
                N n = sorted.get(i++);
                o.s16(n.layer - layer);
                layer = n.layer;
                o.u8(n.inst);
                o.u8(n.key);
                if (version >= 4) {
                    o.u8(n.vel);
                    o.u8(n.pan);
                    o.s16(n.fine);
                }
            }
            o.s16(0);
        }
        o.s16(0);
        for (int l = 0; l < layers; l++) {
            o.str("Layer " + l);
            if (version >= 4) {
                o.u8(0);
            }
            o.u8(layerVolume[l]);
            if (version >= 2) {
                o.u8(100);
            }
        }
        o.u8(custom.size());
        for (String[] c : custom) {
            o.str(c[0]);
            o.str(c[1]);
            o.u8(Integer.parseInt(c[2]));
            o.u8(0);
        }
        return o.bytes();
    }

    static final class Out {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        void u8(int v) {
            out.write(v & 0xFF);
        }

        void s16(int v) {
            out.write(v & 0xFF);
            out.write((v >> 8) & 0xFF);
        }

        void i32(int v) {
            byte[] b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array();
            out.write(b, 0, 4);
        }

        void str(String s) {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            i32(b.length);
            out.write(b, 0, b.length);
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }

    static final List<N> TUNE = List.of(new N(0, 0, 0, 45, 100, 100, 0), new N(0, 1, 1, 33, 50, 0, 0),
            new N(4, 0, 0, 57, 100, 200, 0), new N(8, 2, 2, 20, 100, 100, 0), new N(9, 0, 5, 70, 80, 100, 50));

    @Test
    void readsEveryFormatVersion() throws Exception {
        for (int v = 0; v <= 5; v++) {
            byte[] data = write(v, "Tune", "Maker", "Composer", 10.0, 3, TUNE, new int[] {100, 50, 100}, List.of());
            NbsSong s = NbsSong.read("tune", data);
            assertEquals("Tune", s.title(), "version " + v);
            assertEquals("Composer", s.displayAuthor());
            assertEquals(10.0, s.tempo(), 1e-9);
            assertEquals(5, s.notes());
            assertEquals(10, s.length());
            assertArrayEquals(new int[] {0, 0, 4, 8, 9}, s.ticks());
            assertEquals(1.0, s.seconds(), 1e-9);
            // Layer 1 is at half volume, and from version 4 the note's own velocity too.
            assertEquals(v >= 4 ? 0.25f : 0.5f, s.volume()[1], 1e-6);
            if (v >= 4) {
                assertEquals(-1f, s.pan()[1], 1e-6);
                assertEquals(1f, s.pan()[2], 1e-6);
                assertEquals(50, s.fine()[4]);
            }
            assertArrayEquals(new int[] {0, 1, 2, 5}, s.instrumentsUsed());
        }
    }

    @Test
    void readsTheOriginalFormatWithOddTempos() throws Exception {
        byte[] data = write(0, "Billie", "Cranium", "Someone", 7.75, 1, List.of(new N(0, 0, 0, 33, 100, 100, 0), new N(2238, 0, 4, 57, 100, 100, 0)),
                new int[] {100}, List.of());
        NbsSong s = NbsSong.read("billie", data);
        assertEquals(7.75, s.tempo(), 1e-9);
        assertEquals(2239, s.length());
        assertEquals(10, s.vanillaInstruments());
    }

    @Test
    void brokenFilesSayWhy() {
        NbsSong.Bad cut = assertThrows(NbsSong.Bad.class, () -> {
            byte[] good = write(5, "T", "", "", 10, 1, TUNE.subList(0, 1), new int[] {100}, List.of());
            NbsSong.read("x", java.util.Arrays.copyOf(good, 40));
        });
        assertTrue(cut.getMessage().contains("ends too early") || cut.getMessage().contains("broken"), cut.getMessage());
        assertThrows(NbsSong.Bad.class, () -> NbsSong.read("x", new byte[3]));
        byte[] future = write(5, "T", "", "", 10, 1, TUNE.subList(0, 1), new int[] {100}, List.of());
        future[2] = 9;
        NbsSong.Bad newer = assertThrows(NbsSong.Bad.class, () -> NbsSong.read("x", future));
        assertTrue(newer.getMessage().contains("newer"));
    }

    @Test
    void pitchesFollowNoteBlocks() {
        assertEquals(1.0f, NoteSounds.pitch(45, 0, 45), 1e-6); // F#4
        assertEquals(0.5f, NoteSounds.pitch(33, 0, 45), 1e-6); // F#3, lowest
        assertEquals(2.0f, NoteSounds.pitch(57, 0, 45), 1e-6); // F#5, highest
        // Out of range: moved by octaves, so the note name stays.
        assertEquals(NoteSounds.pitch(46, 0, 45), NoteSounds.pitch(70, 0, 45), 1e-6);
        assertEquals(NoteSounds.pitch(32 + 12, 0, 45), NoteSounds.pitch(20, 0, 45), 1e-6);
        float up = NoteSounds.pitch(45, 100, 45);
        assertEquals(Math.pow(2, 1 / 12.0), up, 1e-5);
    }

    @Test
    void instrumentsBecomeMinecraftSounds() throws Exception {
        NbsSong s = NbsSong.read("c", write(5, "C", "", "", 10, 1, List.of(new N(0, 0, 16, 45, 100, 100, 0), new N(1, 0, 17, 45, 100, 100, 0)),
                new int[] {100}, List.of(new String[] {"Meow", "entity.cat.ambient", "45"}, new String[] {"Mine", "mysound.ogg", "45"})));
        assertEquals("minecraft:block.note_block.harp", NoteSounds.sound(s, 0));
        assertEquals("minecraft:block.note_block.pling", NoteSounds.sound(s, 15));
        assertEquals("minecraft:entity.cat.ambient", NoteSounds.sound(s, 16));
        assertEquals("minecraft:block.note_block.harp", NoteSounds.sound(s, 17));
        assertTrue(NoteSounds.replaced(s, 17));
    }

    @Test
    void aChannelKeepsTheSongsTempo() throws Exception {
        // 10 song ticks a second = one song tick every 2 server ticks.
        NbsSong s = NbsSong.read("tune", write(5, "Tune", "", "", 10.0, 3, TUNE, new int[] {100, 100, 100}, List.of()));
        MusicLibrary lib = new MusicLibrary();
        lib.put(Map.of("tune", s));
        Channel c = new Channel("lobby", new Channel.Playlist(List.of("tune"), false));
        List<Integer> heardAt = new ArrayList<>();
        List<Channel.Note> out = new ArrayList<>();
        for (int serverTick = 0; serverTick < 30; serverTick++) {
            out.clear();
            c.tick(lib, 40, out);
            for (int i = 0; i < out.size(); i++) {
                heardAt.add(serverTick);
            }
        }
        // Song ticks 0, 0, 4, 8, 9 at server ticks 0, 0, 8, 16, 18.
        assertEquals(List.of(0, 0, 8, 16, 18), heardAt);
        assertEquals(null, c.song, "the song is over after its 10 ticks (20 server ticks)");
    }

    @Test
    void aSongFasterThanTheServerPlaysEveryNote() throws Exception {
        List<N> fast = new ArrayList<>();
        for (int t = 0; t < 60; t++) {
            fast.add(new N(t, 0, 0, 45, 100, 100, 0));
        }
        NbsSong s = NbsSong.read("fast", write(5, "Fast", "", "", 30.0, 1, fast, new int[] {100}, List.of()));
        MusicLibrary lib = new MusicLibrary();
        lib.put(Map.of("fast", s));
        Channel c = new Channel("x", new Channel.Playlist(List.of("fast"), false));
        List<Channel.Note> out = new ArrayList<>();
        int total = 0;
        for (int i = 0; i < 60; i++) {
            out.clear();
            c.tick(lib, 1000, out);
            total += out.size();
        }
        assertEquals(60, total, "30 song ticks a second for 2 seconds: all 60 notes in 40 server ticks");
    }

    @Test
    void joiningMidSongStartsWhereTheSongIs() throws Exception {
        NbsSong s = NbsSong.read("tune", write(5, "Tune", "", "", 10.0, 3, TUNE, new int[] {100, 100, 100}, List.of()));
        MusicLibrary lib = new MusicLibrary();
        lib.put(Map.of("tune", s));
        Channel c = new Channel("lobby", new Channel.Playlist(List.of("tune"), false));
        List<Channel.Note> out = new ArrayList<>();
        c.tick(lib, 0, out);
        c.seek(5);
        out.clear();
        for (int i = 0; i < 12; i++) {
            c.tick(lib, 1000, out);
        }
        assertEquals(2, out.size(), "only the notes at ticks 8 and 9 are left after tick 5");
    }

    @Test
    void shuffledPlaylistsNeverRepeatASongStraightAway() throws Exception {
        MusicLibrary lib = new MusicLibrary();
        Map<String, NbsSong> songs = new java.util.TreeMap<>();
        for (String id : List.of("a", "b", "c")) {
            songs.put(id, NbsSong.read(id, write(5, id, "", "", 20.0, 1, List.of(new N(0, 0, 0, 45, 100, 100, 0)), new int[] {100}, List.of())));
        }
        lib.put(songs);
        Channel c = new Channel("lobby", new Channel.Playlist(List.of("a", "b", "c"), true));
        String last = null;
        for (int i = 0; i < 60; i++) {
            c.next(lib);
            assertTrue(c.song != null);
            assertTrue(!c.song.id().equals(last), "the same song twice in a row");
            last = c.song.id();
        }
        Channel inOrder = new Channel("w", new Channel.Playlist(List.of("c", "a"), false));
        inOrder.next(lib);
        assertEquals("c", inOrder.song.id());
        inOrder.next(lib);
        assertEquals("a", inOrder.song.id());
        inOrder.next(lib);
        assertEquals("c", inOrder.song.id());
    }

    @Test
    void fileNamesBecomeSongIds() {
        assertEquals("blue_monday", MusicLibrary.idOf("Blue Monday.nbs"));
        assertEquals("axel_f_beverly_hills_cop", MusicLibrary.idOf("Axel_F_-_Beverly_Hills_Cop.nbs"));
        assertEquals("billie_jean", MusicLibrary.idOf("billie_jean"));
    }
}
