package com.phuwmc.core.core;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.logging.Level;

/**
 * One YAML file in plugins/PHUWMC/, with the copy bundled in the jar as the
 * source of default values. Loading never replaces working settings with broken ones.
 */
public final class ConfigFile {

    private final JavaPlugin plugin;
    private final String name;
    private YamlConfiguration bundled;

    public ConfigFile(JavaPlugin plugin, String name) {
        this.plugin = plugin;
        this.name = GameFiles.path(name);
    }

    public String name() {
        return name;
    }

    public File file() {
        return new File(plugin.getDataFolder(), name);
    }

    /** Creates the file from the jar if it does not exist yet. */
    public void saveDefault() {
        if (!file().exists()) {
            plugin.saveResource(name, false);
        }
    }

    /** The user's file. Throws if the YAML cannot be read, so the caller can keep its old settings. */
    public YamlConfiguration loadUser() throws IOException, InvalidConfigurationException {
        if (name.startsWith(GameFiles.FOLDER + "/")) {
            // A game file dropped into the plugin folder (by hand or from the Studio) takes its place in games/.
            GameFiles.adopt(plugin.getDataFolder(), name.substring(GameFiles.FOLDER.length() + 1), plugin.getLogger());
        }
        saveDefault();
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(file());
        return yaml;
    }

    /** The copy inside the jar. Never shown to users; used for fallback values. */
    public synchronized YamlConfiguration bundled() {
        if (bundled == null) {
            try (InputStream stream = Objects.requireNonNull(plugin.getResource(name), name + " missing from jar");
                 Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                bundled = YamlConfiguration.loadConfiguration(reader);
            } catch (IOException e) {
                throw new IllegalStateException("Could not read the bundled " + name, e);
            }
        }
        return bundled;
    }

    /**
     * Loads and parses the file into a settings object.
     *
     * @return the settings and how loading went; settings are null when loading failed
     */
    public <T> Loaded<T> load(Function<Cfg, T> parser) {
        List<String> warnings = new ArrayList<>();
        T value;
        try {
            Cfg cfg = new Cfg(name, loadUser(), bundled(), warnings::add);
            value = parser.apply(cfg);
        } catch (InvalidConfigurationException e) {
            plugin.getLogger().severe(name + " has a YAML error, so it was not loaded: " + e.getMessage());
            return new Loaded<>(null, ReloadResult.FAILED);
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not load " + name, e);
            return new Loaded<>(null, ReloadResult.FAILED);
        }
        warnings.forEach(w -> plugin.getLogger().warning("[" + name + "] " + w));
        return new Loaded<>(value, warnings.isEmpty() ? ReloadResult.SUCCESS : ReloadResult.WARNINGS);
    }

    /** Settings built from the jar's copy only. Used at startup when the user's file is broken. */
    public <T> T loadBundled(Function<Cfg, T> parser) {
        YamlConfiguration jar = bundled();
        return parser.apply(new Cfg(name, jar, jar, w -> plugin.getLogger().warning("[" + name + " (built-in)] " + w)));
    }

    public record Loaded<T>(T value, ReloadResult result) {
    }
}
