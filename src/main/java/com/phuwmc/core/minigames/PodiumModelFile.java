package com.phuwmc.core.minigames;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The posed podium figure: a BetterModel player model (made by tools/podium-poses/make-model.js from the
 * pose mockup) that PHUWMC puts in plugins/BetterModel/players/ so BetterModel loads it with its own
 * models. Nothing here needs BetterModel's classes, so it is safe to call without BetterModel.
 */
public final class PodiumModelFile {

    static final String MODEL = "phuwmc_podium";
    static final String MODEL_RESOURCE = "podium/phuwmc_podium.bbmodel";
    static final String INFO_RESOURCE = "podium/phuwmc_podium.json";
    /** The animated NPC model of PHUWMC 1.x-2.3: taken out of BetterModel's folder when the new one goes in. */
    private static final String OLD_MODEL = "phuwmc_npc.bbmodel";

    private PodiumModelFile() {
    }

    /** Called from onLoad, before BetterModel starts (and again when the minigames start). */
    public static void install(JavaPlugin plugin) {
        Path folder = plugin.getDataFolder().toPath().getParent().resolve("BetterModel");
        if (!Files.isDirectory(folder)) {
            return; // BetterModel isn't installed (or hasn't made its folder yet)
        }
        try (InputStream in = plugin.getResource(MODEL_RESOURCE)) {
            if (in == null) {
                return;
            }
            byte[] bytes = in.readAllBytes();
            Path players = folder.resolve("players");
            Files.createDirectories(players);
            if (Files.deleteIfExists(players.resolve(OLD_MODEL))) {
                plugin.getLogger().info("[Podium] Removed the old animated NPC model (plugins/BetterModel/players/" + OLD_MODEL + ").");
            }
            Path target = players.resolve(MODEL + ".bbmodel");
            if (Files.isRegularFile(target) && Arrays.equals(Files.readAllBytes(target), bytes)) {
                return;
            }
            Files.write(target, bytes);
            plugin.getLogger().info("[Podium] Put the posed figure model in plugins/BetterModel/players/" + MODEL + ".bbmodel.");
        } catch (IOException e) {
            plugin.getLogger().warning("[Podium] Could not put the posed figure model in plugins/BetterModel/players: " + e.getMessage());
        }
    }

    static boolean installed(JavaPlugin plugin) {
        return Files.isRegularFile(plugin.getDataFolder().toPath().getParent().resolve("BetterModel").resolve("players").resolve(MODEL + ".bbmodel"));
    }

    /** The poses in the model, in order. */
    static List<String> poses(InputStream json) throws IOException {
        if (json == null) {
            throw new IOException(INFO_RESOURCE + " is missing from the plugin");
        }
        try (var reader = new InputStreamReader(json, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            return new ArrayList<>(root.getAsJsonObject("poses").keySet());
        } catch (RuntimeException e) {
            throw new IOException(INFO_RESOURCE + " could not be read: " + e.getMessage());
        }
    }
}
