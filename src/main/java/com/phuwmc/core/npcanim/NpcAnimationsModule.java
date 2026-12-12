package com.phuwmc.core.npcanim;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;

/**
 * Animated lobby NPCs (npc-animations.yml, /npcanim): FancyNpcs NPCs shown as BetterModel player
 * models with idle loops and greetings. Needs both plugins; without them the module just says so.
 * The model itself is put in BetterModel's players folder when the server starts (see {@link #installModel}).
 */
public final class NpcAnimationsModule extends Module {

    private final ConfigFile file;
    private NpcAnimInfo info;
    private NpcAnimSettings settings;
    private NpcAnimator animator;
    private String status = "off";

    public NpcAnimationsModule(PHUWMCCore plugin) {
        super(plugin, "npcanimations");
        this.file = new ConfigFile(plugin, "npc-animations.yml");
    }

    /**
     * Puts the NPC model in plugins/BetterModel/players/ (when BetterModel has a folder there), so
     * BetterModel loads it with its own models. Called from onLoad, before BetterModel starts.
     */
    public static void installModel(JavaPlugin plugin) {
        Path folder = plugin.getDataFolder().toPath().getParent().resolve("BetterModel");
        if (!Files.isDirectory(folder)) {
            return; // BetterModel isn't installed (or hasn't run yet: the module does this again later)
        }
        try (InputStream in = plugin.getResource(NpcAnimInfo.MODEL_RESOURCE)) {
            if (in == null) {
                return;
            }
            byte[] bytes = in.readAllBytes();
            Path players = folder.resolve("players");
            Files.createDirectories(players);
            Path target = players.resolve("phuwmc_npc.bbmodel");
            if (Files.isRegularFile(target) && Arrays.equals(Files.readAllBytes(target), bytes)) {
                return;
            }
            Files.write(target, bytes);
            plugin.getLogger().info("[NPC animations] Put the NPC model in plugins/BetterModel/players/phuwmc_npc.bbmodel.");
        } catch (IOException e) {
            plugin.getLogger().warning("[NPC animations] Could not put the NPC model in plugins/BetterModel/players: " + e.getMessage());
        }
    }

    /** The model file in BetterModel's folder, or null when it isn't there. */
    static Path modelFile(JavaPlugin plugin) {
        Path target = plugin.getDataFolder().toPath().getParent().resolve("BetterModel").resolve("players").resolve("phuwmc_npc.bbmodel");
        return Files.isRegularFile(target) ? target : null;
    }

    @Override
    protected ReloadResult onEnable() {
        try {
            info = NpcAnimInfo.load(plugin.getResource(NpcAnimInfo.RESOURCE));
        } catch (IOException e) {
            plugin.getLogger().severe("[NPC animations] " + e.getMessage());
            return ReloadResult.FAILED;
        }
        ReloadResult result = load();
        if (result == ReloadResult.FAILED) {
            return result;
        }
        var pm = plugin.getServer().getPluginManager();
        boolean fancy = pm.isPluginEnabled("FancyNpcs");
        boolean better = pm.isPluginEnabled("BetterModel");
        if (!fancy || !better) {
            status = "needs " + (fancy ? "" : "FancyNpcs") + (!fancy && !better ? " and " : "") + (better ? "" : "BetterModel");
            plugin.getLogger().info("[NPC animations] Off: " + status + ".");
            return result;
        }
        installModel(plugin);
        try {
            animator = new NpcAnimator(plugin, info, settings);
            animator.start();
            listen(animator);
            repeat(animator::tick, 20, 1);
            status = settings.enabled() ? "on" : "off (enabled: false)";
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.SEVERE, "[NPC animations] Could not start with this FancyNpcs/BetterModel version", e);
            animator = null;
            status = "failed to start (see the console)";
            return ReloadResult.WARNINGS;
        }
        return result;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult result = load();
        if (result != ReloadResult.FAILED && animator != null) {
            animator.settings(settings);
            status = settings.enabled() ? "on" : "off (enabled: false)";
        }
        return result;
    }

    @Override
    protected void onDisable() {
        if (animator != null) {
            animator.stop();
            animator = null;
        }
    }

    private ReloadResult load() {
        YamlConfiguration user;
        try {
            user = file.loadUser();
        } catch (InvalidConfigurationException e) {
            plugin.getLogger().severe("npc-animations.yml has a YAML error, so it was not loaded: " + e.getMessage());
            return settings == null ? ReloadResult.FAILED : ReloadResult.WARNINGS;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not read npc-animations.yml: " + e.getMessage());
            return settings == null ? ReloadResult.FAILED : ReloadResult.WARNINGS;
        }
        boolean[] warned = {false};
        Cfg cfg = new Cfg("npc-animations.yml", user, file.bundled(), message -> {
            warned[0] = true;
            plugin.getLogger().warning("npc-animations.yml: " + message);
        });
        settings = NpcAnimSettings.from(cfg, info);
        return warned[0] ? ReloadResult.WARNINGS : ReloadResult.SUCCESS;
    }

    public NpcAnimInfo info() {
        return info;
    }

    public String status() {
        return status;
    }

    /** The animated NPCs, for /npcanim list (empty without FancyNpcs and BetterModel). */
    public List<String> animatedNpcs() {
        return animator == null ? List.of() : animator.animatedNames();
    }

    /** Plays an animation on the nearest animated NPC for the player: the NPC's name, "" if it can't, null if none is near. */
    public String preview(Player player, String animation, Double speed) {
        return animator == null ? null : animator.playNearest(player, animation, speed);
    }

    /** Whether BetterModel has loaded the NPC model (false without BetterModel). */
    public boolean modelLoaded() {
        try {
            return animator != null && animator.modelLoaded();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    public boolean running() {
        return animator != null;
    }
}
