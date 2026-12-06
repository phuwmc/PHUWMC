package com.phuwmc.core.graves;

import org.bukkit.inventory.ItemStack;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Items in a grave, stored as bytes: each item in Minecraft's own full format (Paper's
 * serializeAsBytes), so enchantments, names, lore, custom model data, trims, contents of
 * shulker boxes and everything else come back exactly as they were.
 */
final class GraveItems {

    private static final int VERSION = 1;

    private GraveItems() {
    }

    static byte[] write(List<ItemStack> items) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DataOutputStream data = new DataOutputStream(out)) {
            List<byte[]> each = new ArrayList<>();
            for (ItemStack item : items) {
                if (item != null && !item.isEmpty()) {
                    each.add(item.serializeAsBytes());
                }
            }
            data.writeInt(VERSION);
            data.writeInt(each.size());
            for (byte[] b : each) {
                data.writeInt(b.length);
                data.write(b);
            }
        }
        return out.toByteArray();
    }

    static List<ItemStack> read(byte[] bytes) throws IOException {
        List<ItemStack> items = new ArrayList<>();
        try (DataInputStream data = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int version = data.readInt();
            if (version != VERSION) {
                throw new IOException("unknown grave format " + version);
            }
            int n = data.readInt();
            for (int i = 0; i < n; i++) {
                byte[] b = new byte[data.readInt()];
                data.readFully(b);
                items.add(ItemStack.deserializeBytes(b));
            }
        }
        return items;
    }
}
