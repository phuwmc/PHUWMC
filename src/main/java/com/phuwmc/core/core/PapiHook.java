package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * Optional PlaceholderAPI support. This class is only loaded when PlaceholderAPI is
 * installed, so PHUWMC works the same without it.
 *
 * - Text PHUWMC shows (chat, tab, MOTD, holograms, nametags) also gets PlaceholderAPI's placeholders.
 * - Other plugins can use PHUWMC's placeholders as %phuwmc_rank%, %phuwmc_rank_prefix%, %phuwmc_afk% ...
 */
public final class PapiHook {

    private final PHUWMCCore plugin;
    private Expansion expansion;

    public PapiHook(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    public void register() {
        expansion = new Expansion();
        expansion.register();
    }

    public void unregister() {
        if (expansion != null) {
            expansion.unregister();
            expansion = null;
        }
    }

    /** Replaces PlaceholderAPI placeholders that PHUWMC did not handle itself. */
    public String apply(String text, Player player) {
        return PlaceholderAPI.setPlaceholders(player, text);
    }

    private final class Expansion extends PlaceholderExpansion {
        private final LegacyComponentSerializer legacy = LegacyComponentSerializer.builder()
                .character('§').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

        @Override
        public String getIdentifier() {
            return "phuwmc";
        }

        @Override
        public String getAuthor() {
            return "PHUWMC";
        }

        @Override
        public String getVersion() {
            return plugin.getPluginMeta().getVersion();
        }

        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public String onRequest(OfflinePlayer offline, String params) {
            Player player = offline == null ? null : offline.getPlayer();
            // %phuwmc_glyph_<name>%: the pack glyph as MiniMessage with its font, for plugins that read
            // MiniMessage (FancyNpcs names, holograms and dialogue). Legacy colour codes cannot carry a
            // font, so this one is not converted. %phuwmc_glyphchar_<name>%: only the character.
            // With no viewer (a request not made for one player) the glyph itself is returned.
            if (params.startsWith("glyph_")) {
                boolean pack = player == null || plugin.packLoaded(player);
                return Glyphs.miniMessage(params.substring("glyph_".length()), pack);
            }
            if (params.startsWith("glyphchar_")) {
                String name = params.substring("glyphchar_".length());
                if (player != null && !plugin.packLoaded(player)) {
                    String chars = Glyphs.chars(name);
                    return chars == null ? null : "";
                }
                return Glyphs.chars(name);
            }
            String token = "%" + params + "%";
            String value = plugin.placeholders().applyOwn(token, player);
            if (value.equals(token)) {
                return null;
            }
            // Other plugins expect legacy colour codes, so MiniMessage values are converted.
            // No player means the fallback symbol: the request is not for one viewer's pack.
            boolean pack = player != null && plugin.packLoaded(player);
            return legacy.serialize(Text.parse(value, pack));
        }
    }
}
