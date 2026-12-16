package com.phuwmc.core.music;

/** How long an Ogg Vorbis file plays, read from the file itself (no decoding). */
public final class OggLength {

    private OggLength() {
    }

    /**
     * @return the length in seconds, or -1 when the bytes aren't an Ogg Vorbis file this can read
     */
    public static double seconds(byte[] file) {
        long rate = sampleRate(file);
        long samples = lastGranule(file);
        return rate <= 0 || samples <= 0 ? -1 : (double) samples / rate;
    }

    /** The sample rate in the Vorbis identification header: "\x01vorbis", version (4), channels (1), rate (4, little-endian). */
    static long sampleRate(byte[] f) {
        byte[] tag = {1, 'v', 'o', 'r', 'b', 'i', 's'};
        int end = Math.min(f.length - tag.length - 9, 4096);
        for (int i = 0; i <= end; i++) {
            boolean match = true;
            for (int k = 0; k < tag.length && match; k++) {
                match = f[i + k] == tag[k];
            }
            if (match) {
                return u32(f, i + tag.length + 5);
            }
        }
        return -1;
    }

    /** The granule position (samples so far) of the last Ogg page: "OggS", version (1), flags (1), granule (8, little-endian). */
    static long lastGranule(byte[] f) {
        for (int i = f.length - 14; i >= 0; i--) {
            if (f[i] == 'O' && f[i + 1] == 'g' && f[i + 2] == 'g' && f[i + 3] == 'S') {
                long granule = u32(f, i + 6) | u32(f, i + 10) << 32;
                if (granule > 0) {
                    return granule;
                }
            }
        }
        return -1;
    }

    private static long u32(byte[] f, int at) {
        return (f[at] & 0xFFL) | (f[at + 1] & 0xFFL) << 8 | (f[at + 2] & 0xFFL) << 16 | (f[at + 3] & 0xFFL) << 24;
    }
}
