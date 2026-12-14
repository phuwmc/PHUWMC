package com.phuwmc.core.launchpads;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.AsyncWriter;
import com.phuwmc.core.core.ConfigFile;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Adds the slime block settings (with their comments) to the end of a launchpads.yml made before
 * they existed, once, so they are there to edit. Nothing already in the file is changed; a file
 * that already has "slime:" is left alone. Without this the bundled defaults still apply.
 */
final class SlimeSectionUpgrade {

    /** The line in the bundled launchpads.yml where the slime section starts. */
    static final String MARKER = "# Slime blocks:";

    private SlimeSectionUpgrade() {
    }

    static void addSlimeSection(PHUWMCCore plugin, ConfigFile file) {
        Path path = file.file().toPath();
        if (!Files.exists(path)) {
            return;
        }
        try (InputStream in = plugin.getResource("launchpads.yml")) {
            if (in == null) {
                return;
            }
            String bundled = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String user = Files.readString(path, StandardCharsets.UTF_8);
            String updated = withSlimeSection(user, bundled);
            if (updated != null) {
                AsyncWriter.atomicWrite(path, updated);
                plugin.getLogger().info("launchpads.yml: added the new slime block settings (slime:) at the end of the file.");
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not add the slime block settings to launchpads.yml (" + e.getMessage()
                    + "). The built-in defaults are used; see the bundled launchpads.yml for the settings.");
        }
    }

    /** The user's text with the bundled slime section appended, or null if nothing should change. */
    static String withSlimeSection(String user, String bundled) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(user);
        } catch (Exception e) {
            return null; // broken YAML: the normal loader reports it; don't touch the file
        }
        int at = bundled.indexOf(MARKER);
        if (y.contains("slime") || at < 0) {
            return null;
        }
        return user + (user.endsWith("\n") ? "\n" : "\n\n") + bundled.substring(at);
    }
}
