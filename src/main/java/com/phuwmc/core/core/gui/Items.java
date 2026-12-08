package com.phuwmc.core.core.gui;

import com.phuwmc.core.core.Text;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Menu items with MiniMessage names and lore (no italics unless asked for). */
public final class Items {

    private Items() {
    }

    public static ItemStack item(Material material, String name, List<String> lore, TagResolver tags) {
        return item(material, name, lore, true, tags);
    }

    public static ItemStack item(Material material, String name, List<String> lore, boolean packLoaded, TagResolver tags) {
        ItemStack item = ItemStack.of(material == null || !material.isItem() || material.isAir() ? Material.PAPER : material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(plain(Text.parse(name, packLoaded, tags)));
        List<Component> lines = new ArrayList<>();
        for (String line : lore) {
            // A line with "\n" in a placeholder value becomes several lines.
            for (String part : line.split("\n", -1)) {
                lines.add(plain(Text.parse(part, packLoaded, tags)));
            }
        }
        meta.lore(lines);
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    /** A player's head with their real skin, also when they're offline (see {@link com.phuwmc.core.core.Skins}). Never waits. */
    public static ItemStack head(UUID uuid, String name, String displayName, List<String> lore, TagResolver tags) {
        return head(uuid, name, displayName, lore, true, tags);
    }

    public static ItemStack head(UUID uuid, String name, String displayName, List<String> lore, boolean packLoaded, TagResolver tags) {
        ItemStack item = item(Material.PLAYER_HEAD, displayName, lore, packLoaded, tags);
        try {
            item.setData(DataComponentTypes.PROFILE, ResolvableProfile.resolvableProfile(com.phuwmc.core.core.Skins.profile(uuid, name)));
        } catch (RuntimeException ignored) {
            // A plain head is fine.
        }
        return item;
    }

    /** Glass pane used to frame menus. */
    public static ItemStack filler(Material material) {
        ItemStack item = ItemStack.of(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(" "));
        item.setItemMeta(meta);
        return item;
    }

    public static Material material(String name, Material fallback) {
        if (name == null || name.isBlank()) {
            return fallback;
        }
        Material m = Material.matchMaterial(name.trim());
        return m == null || !m.isItem() || m.isAir() ? fallback : m;
    }

    private static Component plain(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
