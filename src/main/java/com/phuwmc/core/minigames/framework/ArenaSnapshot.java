package com.phuwmc.core.minigames.framework;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The blocks of an arena's box as they should be before a match: what the arena is put
 * back to afterwards. Each block is its Minecraft block data as text ("minecraft:oak_stairs
 * [facing=north]"), kept as a palette plus one index per block, run-length encoded and
 * gzipped on disk (minigames/arenas/&lt;name&gt;.blocks). Order: x, then z, then y.
 *
 * <p>This class knows nothing about the server, so it can be unit-tested.
 */
public final class ArenaSnapshot {

    private static final int MAGIC = 0x50484131; // "PHA1"

    /**
     * The most blocks a snapshot can hold. It is also the highest max-arena-blocks (minigames.yml)
     * can be set to, so a box an admin is allowed to save can always be read back.
     */
    public static final int MAX_BLOCKS = 40_000_000;

    public final String world;
    public final int minX, minY, minZ, sizeX, sizeY, sizeZ;
    private final List<String> palette;
    private final int[] blocks;

    private ArenaSnapshot(String world, int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ,
                          List<String> palette, int[] blocks) {
        this.world = world;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.palette = palette;
        this.blocks = blocks;
    }

    /** Collects blocks in order (x, then z, then y) and builds the snapshot. */
    public static final class Builder {
        private final String world;
        private final int minX, minY, minZ, sizeX, sizeY, sizeZ;
        private final Map<String, Integer> ids = new HashMap<>();
        private final List<String> palette = new ArrayList<>();
        private final int[] blocks;

        public Builder(String world, int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ) {
            this.world = world;
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0 || (long) sizeX * sizeY * sizeZ > MAX_BLOCKS) {
                throw new IllegalArgumentException("a box of " + sizeX + "x" + sizeY + "x" + sizeZ + " blocks is too big to save (the most is "
                        + String.format(java.util.Locale.ROOT, "%,d", MAX_BLOCKS) + ")");
            }
            this.blocks = new int[Math.multiplyExact(Math.multiplyExact(sizeX, sizeY), sizeZ)];
        }

        public void set(int x, int y, int z, String data) {
            Integer id = ids.get(data);
            if (id == null) {
                id = palette.size();
                palette.add(data);
                ids.put(data, id);
            }
            blocks[index(x - minX, y - minY, z - minZ, sizeY, sizeZ)] = id;
        }

        public ArenaSnapshot build() {
            return new ArenaSnapshot(world, minX, minY, minZ, sizeX, sizeY, sizeZ, List.copyOf(palette), blocks);
        }
    }

    private static int index(int dx, int dy, int dz, int sizeY, int sizeZ) {
        return (dx * sizeZ + dz) * sizeY + dy;
    }

    public int volume() {
        return blocks.length;
    }

    /** The same blocks in another place (an arena pack unpacked somewhere else). */
    public ArenaSnapshot movedTo(String world, int minX, int minY, int minZ) {
        return new ArenaSnapshot(world, minX, minY, minZ, sizeX, sizeY, sizeZ, palette, blocks);
    }

    public List<String> palette() {
        return palette;
    }

    /** The palette index of the block at a world position inside the box. */
    public int idAt(int x, int y, int z) {
        return blocks[index(x - minX, y - minY, z - minZ, sizeY, sizeZ)];
    }

    public String at(int x, int y, int z) {
        return palette.get(idAt(x, y, z));
    }

    public boolean matches(Arena a) {
        return a.hasBounds() && world.equals(a.world()) && minX == a.minX() && minY == a.minY() && minZ == a.minZ()
                && sizeX == a.maxX() - a.minX() + 1 && sizeY == a.maxY() - a.minY() + 1 && sizeZ == a.maxZ() - a.minZ() + 1;
    }

    public void write(File file) throws IOException {
        file.getParentFile().mkdirs();
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp.toPath()))))) {
            out.writeInt(MAGIC);
            out.writeUTF(world);
            out.writeInt(minX);
            out.writeInt(minY);
            out.writeInt(minZ);
            out.writeInt(sizeX);
            out.writeInt(sizeY);
            out.writeInt(sizeZ);
            out.writeInt(palette.size());
            for (String p : palette) {
                out.writeUTF(p);
            }
            int i = 0;
            while (i < blocks.length) {
                int id = blocks[i];
                int run = 1;
                while (i + run < blocks.length && blocks[i + run] == id) {
                    run++;
                }
                out.writeInt(id);
                out.writeInt(run);
                i += run;
            }
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Whether a saved copy is for this arena's box as it is now, reading only the start of the file
     * (cheap, so it can be asked often). False for a file that can't be read or is too big to load.
     */
    public static boolean fits(File file, Arena a) {
        if (!a.hasBounds() || !file.isFile()) {
            return false;
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file.toPath()))))) {
            if (in.readInt() != MAGIC) {
                return false;
            }
            String world = in.readUTF();
            int minX = in.readInt(), minY = in.readInt(), minZ = in.readInt();
            int sizeX = in.readInt(), sizeY = in.readInt(), sizeZ = in.readInt();
            return sizeX > 0 && sizeY > 0 && sizeZ > 0 && (long) sizeX * sizeY * sizeZ <= MAX_BLOCKS
                    && world.equals(a.world()) && minX == a.minX() && minY == a.minY() && minZ == a.minZ()
                    && sizeX == a.maxX() - a.minX() + 1 && sizeY == a.maxY() - a.minY() + 1 && sizeZ == a.maxZ() - a.minZ() + 1;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    public static ArenaSnapshot read(File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file.toPath()))))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("not an arena snapshot");
            }
            String world = in.readUTF();
            int minX = in.readInt(), minY = in.readInt(), minZ = in.readInt();
            int sizeX = in.readInt(), sizeY = in.readInt(), sizeZ = in.readInt();
            long volume = (long) sizeX * sizeY * sizeZ;
            if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0 || volume > MAX_BLOCKS) {
                throw new IOException("bad size " + sizeX + "x" + sizeY + "x" + sizeZ);
            }
            int n = in.readInt();
            if (n <= 0 || n > 100_000) {
                throw new IOException("bad palette size " + n);
            }
            List<String> palette = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                palette.add(in.readUTF());
            }
            int[] blocks = new int[(int) volume];
            int i = 0;
            while (i < blocks.length) {
                int id = in.readInt();
                int run = in.readInt();
                if (id < 0 || id >= n || run <= 0 || i + run > blocks.length) {
                    throw new IOException("damaged block data");
                }
                java.util.Arrays.fill(blocks, i, i + run, id);
                i += run;
            }
            return new ArenaSnapshot(world, minX, minY, minZ, sizeX, sizeY, sizeZ, List.copyOf(palette), blocks);
        }
    }
}
