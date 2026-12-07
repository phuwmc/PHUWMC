package com.phuwmc.core.afk;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.AsyncWriter;
import com.phuwmc.core.core.ConfigFile;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Adds the AFK Pool settings (with their comments) to the end of an afk.yml made before the AFK
 * Pool existed, once, so they are there to edit. Nothing already in the file is changed; a file
 * that already has "pool:" is left alone. Without this the bundled defaults still apply.
 */
final class AfkPoolUpgrade {

    /** The line in the bundled afk.yml where the pool section starts. */
    static final String MARKER = "# ---- AFK Pool";

    private AfkPoolUpgrade() {
    }

    static void addPoolSection(PHUWMCCore plugin, ConfigFile file) {
        Path path = file.file().toPath();
        if (!Files.exists(path)) {
            return;
        }
        try (InputStream in = plugin.getResource("afk.yml")) {
            if (in == null) {
                return;
            }
            String bundled = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String user = Files.readString(path, StandardCharsets.UTF_8);
            String updated = withPoolSection(user, bundled);
            if (updated != null) {
                AsyncWriter.atomicWrite(path, updated);
                plugin.getLogger().info("afk.yml: added the new AFK Pool settings (pool:) at the end of the file.");
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not add the AFK Pool settings to afk.yml (" + e.getMessage()
                    + "). The built-in defaults are used; see the bundled afk.yml for the settings.");
        }
    }

    /** The user's text with the bundled pool section appended, or null if nothing should change. */
    static String withPoolSection(String user, String bundled) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(user);
        } catch (Exception e) {
            return null; // broken YAML: the normal loader reports it; don't touch the file
        }
        int at = bundled.indexOf(MARKER);
        if (y.contains("pool") || at < 0) {
            return null;
        }
        String section = bundled.substring(at);
        return user + (user.endsWith("\n") ? "\n" : "\n\n") + section;
    }
}
