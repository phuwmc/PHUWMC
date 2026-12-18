package com.phuwmc.core.music;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A Note Block Studio song (.nbs), read once into flat arrays for playback.
 *
 * Every version of the format is read: the original one (before Open Note Block Studio, no
 * version byte) and Open NBS versions 1 to 5. Per note: tick, layer, instrument, key, and from
 * version 4 velocity, panning and fine pitch. Layers carry a volume (and from version 2 a stereo
 * position). Custom instruments are listed at the end of the file.
 *
 * @param tempo    song ticks per second (Note Block Studio's "tempo", e.g. 10.0)
 * @param length   the last tick with a note, plus one
 * @param ticks    per note, the song tick it plays on (ascending)
 * @param inst     per note, the instrument (0..15 vanilla, 16+ custom)
 * @param key      per note, the key 0..87 (33 = F#3, the lowest note block note; 57 = F#5, the highest)
 * @param volume   per note, 0..1: the note's velocity times its layer's volume
 * @param pan      per note, -1 (left) .. 1 (right)
 * @param fine     per note, fine pitch in cents
 */
public record NbsSong(String id, String title, String author, String originalAuthor, String description,
                      int version, double tempo, int length, int layers, int loopStart, boolean loop,
                      int[] ticks, byte[] inst, byte[] key, float[] volume, float[] pan, short[] fine,
                      int vanillaInstruments, List<Custom> custom) {

    /** A custom instrument: its name and sound file as Note Block Studio saved them, plus its base key. */
    public record Custom(String name, String file, int key) {
    }

    /** A file that can't be read, with a reason the owner can act on. */
    public static final class Bad extends Exception {
        public Bad(String message) {
            super(message);
        }
    }

    public int notes() {
        return ticks.length;
    }

    /** How long the song plays, in seconds. */
    public double seconds() {
        return length / Math.max(0.01, tempo);
    }

    /** The name to show: the title in the file, or the file's name. */
    public String displayTitle() {
        return title.isBlank() ? id : title;
    }

    /** The author to show: the original author (the composer) if there is one, else who made the file. */
    public String displayAuthor() {
        return !originalAuthor.isBlank() ? originalAuthor : author;
    }

    /** The instruments the song uses, by index. */
    public int[] instrumentsUsed() {
        boolean[] seen = new boolean[256];
        for (byte b : inst) {
            seen[b & 0xFF] = true;
        }
        int n = 0;
        for (boolean s : seen) {
            n += s ? 1 : 0;
        }
        int[] out = new int[n];
        for (int i = 0, j = 0; i < 256; i++) {
            if (seen[i]) {
                out[j++] = i;
            }
        }
        return out;
    }

    /** The index of the first note on or after this tick. */
    public int firstNoteAt(int tick) {
        int lo = 0, hi = ticks.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (ticks[mid] < tick) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    // ---- Reading ------------------------------------------------------------------------------

    public static NbsSong read(String id, byte[] data) throws Bad {
        if (data.length < 8) {
            throw new Bad("the file is empty or cut short (" + data.length + " bytes). Download it again.");
        }
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        try {
            int first = b.getShort() & 0xFFFF;
            int version = 0, vanilla = 10, length = first;
            if (first == 0) {
                version = b.get() & 0xFF;
                vanilla = b.get() & 0xFF;
                if (version > 5) {
                    throw new Bad("it was saved by a newer Note Block Studio (format version " + version
                            + "). Nano Games reads versions up to 5: in Note Block Studio, use File > Save song as an older version.");
                }
                if (version == 0) {
                    throw new Bad("its header is broken (format version 0 after the new-format mark). Download it again.");
                }
                if (version >= 3) {
                    length = b.getShort() & 0xFFFF;
                }
            }
            int layerCount = b.getShort() & 0xFFFF;
            String title = string(b), author = string(b), original = string(b), description = string(b);
            double tempo = (b.getShort() & 0xFFFF) / 100.0;
            b.get(); // auto-saving
            b.get(); // auto-saving minutes
            b.get(); // time signature
            b.getInt(); // minutes spent
            b.getInt(); // left clicks
            b.getInt(); // right clicks
            b.getInt(); // note blocks added
            b.getInt(); // note blocks removed
            string(b); // imported file name
            boolean loop = false;
            int loopStart = 0;
            if (version >= 4) {
                loop = b.get() != 0;
                b.get(); // max loop count
                loopStart = b.getShort() & 0xFFFF;
            }
            if (tempo <= 0) {
                throw new Bad("its tempo is 0. Open it in Note Block Studio, set a tempo and save it again.");
            }

            List<int[]> raw = new ArrayList<>(); // tick, layer, inst, key, velocity, panning, fine
            int tick = -1, lastTick = 0;
            while (true) {
                int jump = b.getShort() & 0xFFFF;
                if (jump == 0) {
                    break;
                }
                tick += jump;
                int layer = -1;
                while (true) {
                    int lj = b.getShort() & 0xFFFF;
                    if (lj == 0) {
                        break;
                    }
                    layer += lj;
                    int instrument = b.get() & 0xFF, k = b.get() & 0xFF, velocity = 100, panning = 100, fine = 0;
                    if (version >= 4) {
                        velocity = b.get() & 0xFF;
                        panning = b.get() & 0xFF;
                        fine = b.getShort();
                    }
                    raw.add(new int[] {tick, layer, instrument, k, velocity, panning, fine});
                    lastTick = Math.max(lastTick, tick);
                }
            }

            // Layers: name, (lock), volume, (stereo). Older files may end early: missing layers are at full volume.
            int known = Math.max(layerCount, raw.stream().mapToInt(n -> n[1] + 1).max().orElse(0));
            float[] layerVolume = new float[known];
            float[] layerPan = new float[known];
            java.util.Arrays.fill(layerVolume, 1f);
            for (int i = 0; i < layerCount && b.remaining() >= 4; i++) {
                string(b);
                if (version >= 4) {
                    b.get(); // locked
                }
                layerVolume[i] = Math.min(100, b.get() & 0xFF) / 100f;
                if (version >= 2) {
                    layerPan[i] = ((b.get() & 0xFF) - 100) / 100f;
                }
            }
            List<Custom> custom = new ArrayList<>();
            if (b.remaining() >= 1) {
                int count = b.get() & 0xFF;
                for (int i = 0; i < count && b.remaining() >= 10; i++) {
                    String name = string(b), file = string(b);
                    int k = b.get() & 0xFF;
                    b.get(); // press piano key
                    custom.add(new Custom(name, file, k));
                }
            }

            raw.sort((x, y) -> x[0] != y[0] ? Integer.compare(x[0], y[0]) : Integer.compare(x[1], y[1]));
            int n = raw.size();
            int[] ticks = new int[n];
            byte[] inst = new byte[n], key = new byte[n];
            float[] volume = new float[n], pan = new float[n];
            short[] fine = new short[n];
            for (int i = 0; i < n; i++) {
                int[] r = raw.get(i);
                ticks[i] = r[0];
                inst[i] = (byte) r[2];
                key[i] = (byte) Math.min(87, r[3]);
                volume[i] = Math.min(1f, r[4] / 100f) * layerVolume[r[1]];
                float p = (r[5] - 100) / 100f + layerPan[r[1]];
                pan[i] = Math.max(-1f, Math.min(1f, p));
                fine[i] = (short) r[6];
            }
            int songLength = Math.max(length, n == 0 ? 0 : lastTick + 1);
            return new NbsSong(id, title.trim(), author.trim(), original.trim(), description.trim(), version, tempo, songLength,
                    layerCount, loopStart, loop, ticks, inst, key, volume, pan, fine, vanilla, List.copyOf(custom));
        } catch (java.nio.BufferUnderflowException | IllegalArgumentException e) {
            throw new Bad("the file ends too early or isn't a Note Block Studio song. Download it again, or open it in Note Block Studio and save it.");
        }
    }

    private static String string(ByteBuffer b) throws Bad {
        int len = b.getInt();
        if (len < 0 || len > b.remaining() || len > 1_000_000) {
            throw new Bad("the file is broken (a text field claims " + len + " bytes). Download it again.");
        }
        byte[] bytes = new byte[len];
        b.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
