package com.phuwmc.core.challenges;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.AsyncWriter;
import com.phuwmc.core.core.ConfigFile;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Adds the chat-challenge settings (time-limit, made-up sums and the questions, with their
 * comments) to the end of a challenges.yml made when challenges were things to do in the world,
 * once, so the questions are there to edit. Nothing already in the file is changed.
 */
final class ChallengesUpgrade {

    static final String MATH = "# Sums made up on the spot";
    static final String QUESTIONS = "# ---- Questions ----";

    private ChallengesUpgrade() {
    }

    static void addQuestions(PHUWMCCore plugin, ConfigFile file) {
        Path path = file.file().toPath();
        if (!Files.exists(path)) {
            return;
        }
        try (InputStream in = plugin.getResource("challenges.yml")) {
            if (in == null) {
                return;
            }
            String bundled = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String user = Files.readString(path, StandardCharsets.UTF_8);
            String updated = withQuestions(user, bundled);
            if (updated != null) {
                AsyncWriter.atomicWrite(path, updated);
                plugin.getLogger().info("challenges.yml: challenges are questions answered in chat now. The questions were added"
                        + " at the end of the file; the old challenges: list is no longer used and can be deleted.");
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not add the questions to challenges.yml (" + e.getMessage()
                    + "). The built-in questions are used.");
        }
    }

    /** The user's text with the missing sections appended, or null if nothing should change. */
    static String withQuestions(String user, String bundled) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(user);
        } catch (Exception e) {
            return null; // broken YAML: the normal loader reports it; don't touch the file
        }
        if (y.contains("questions")) {
            return null;
        }
        int at = bundled.indexOf(y.contains("math") ? QUESTIONS : MATH);
        if (at < 0) {
            return null;
        }
        String add = bundled.substring(at);
        if (!y.contains("time-limit")) {
            add = "# How long players have to answer a question.\ntime-limit: 60s\n\n" + add;
        }
        return user + (user.endsWith("\n") ? "\n" : "\n\n") + add;
    }
}
