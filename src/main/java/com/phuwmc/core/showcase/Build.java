package com.phuwmc.core.showcase;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** A box of blocks without a place: what each block is (as Minecraft writes it), row by row. */
final class Build {

    static final String AIR = "minecraft:air";
    /** A build may be at most this many blocks, so that a damaged row can never fill the memory. */
    static final int MOST = 400_000;
    private static final int MAGIC = 0x50484231; // "PHB1"

    final int sizeX, sizeY, sizeZ;
    private final List<String> palette = new ArrayList<>(List.of(AIR));
    private final Map<String, Integer> ids = new HashMap<>(Map.of(AIR, 0));
    private final int[] blocks;

    Build(int sizeX, int sizeY, int sizeZ) {
        if (sizeX < 1 || sizeY < 1 || sizeZ < 1 || (long) sizeX * sizeY * sizeZ > MOST) {
            throw new IllegalArgumentException("a box of " + sizeX + " by " + sizeY + " by " + sizeZ + " blocks is too big");
        }
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.blocks = new int[sizeX * sizeY * sizeZ];
    }

    private int at(int x, int y, int z) {
        return (y * sizeZ + z) * sizeX + x;
    }

    void set(int x, int y, int z, String block) {
        blocks[at(x, y, z)] = ids.computeIfAbsent(block, b -> {
            palette.add(b);
            return palette.size() - 1;
        });
    }

    String get(int x, int y, int z) {
        return palette.get(blocks[at(x, y, z)]);
    }

    int volume() {
        return blocks.length;
    }

    /** How many layers have something in them, counted from the bottom. */
    int height() {
        for (int y = sizeY - 1; y >= 0; y--) {
            for (int i = at(0, y, 0); i < at(0, y, 0) + sizeX * sizeZ; i++) {
                if (blocks[i] != 0) {
                    return y + 1;
                }
            }
        }
        return 0;
    }

    /** The same without the empty layers on top. */
    Build trimmed() {
        Build out = new Build(sizeX, Math.max(1, height()), sizeZ);
        out.palette.clear();
        out.palette.addAll(palette);
        out.ids.clear();
        out.ids.putAll(ids);
        System.arraycopy(blocks, 0, out.blocks, 0, out.blocks.length);
        return out;
    }

    byte[] bytes() throws IOException {
        ByteArrayOutputStream to = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(to))) {
            out.writeInt(MAGIC);
            out.writeInt(sizeX);
            out.writeInt(sizeY);
            out.writeInt(sizeZ);
            out.writeInt(palette.size());
            for (String p : palette) {
                out.writeUTF(p);
            }
            for (int i = 0; i < blocks.length; ) {
                int run = 1;
                while (i + run < blocks.length && blocks[i + run] == blocks[i]) {
                    run++;
                }
                out.writeInt(blocks[i]);
                out.writeInt(run);
                i += run;
            }
        }
        return to.toByteArray();
    }

    static Build read(byte[] from) throws IOException {
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(from)))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("not a saved build");
            }
            Build b;
            try {
                b = new Build(in.readInt(), in.readInt(), in.readInt());
            } catch (IllegalArgumentException e) {
                throw new IOException(e.getMessage());
            }
            int n = in.readInt();
            if (n < 1 || n > 10_000) {
                throw new IOException("damaged build");
            }
            b.palette.clear();
            b.ids.clear();
            for (int i = 0; i < n; i++) {
                String p = in.readUTF();
                b.palette.add(p);
                b.ids.put(p, i);
            }
            for (int i = 0; i < b.blocks.length; ) {
                int id = in.readInt(), run = in.readInt();
                if (id < 0 || id >= n || run < 1 || i + (long) run > b.blocks.length) {
                    throw new IOException("damaged build");
                }
                Arrays.fill(b.blocks, i, i + run, id);
                i += run;
            }
            return b;
        }
    }
}
