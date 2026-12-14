package com.phuwmc.core.minigames;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.phuwmc.core.PHUWMCCore;
import kr.toxicity.model.api.BetterModel;
import kr.toxicity.model.api.animation.AnimationIterator;
import kr.toxicity.model.api.animation.AnimationModifier;
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter;
import kr.toxicity.model.api.data.renderer.ModelRenderer;
import kr.toxicity.model.api.manager.ProfileManager;
import kr.toxicity.model.api.platform.PlatformPlayer;
import kr.toxicity.model.api.profile.ModelProfile;
import kr.toxicity.model.api.profile.ModelProfileInfo;
import kr.toxicity.model.api.profile.ModelProfileSkin;
import kr.toxicity.model.api.tracker.DummyTracker;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Posed podium figures: a BetterModel player model wearing the player's skin and holding one still pose.
 * Only loaded when BetterModel is enabled. The model has no entity under it, so it is shown to the
 * players near it here (and taken away from those who leave).
 */
final class PodiumModels {

    /** Players within this many blocks see the figure. */
    private static final double RANGE = 64;

    private static final class Figure {
        final DummyTracker tracker;
        final Location at;
        final Set<UUID> viewers = new HashSet<>();

        Figure(DummyTracker tracker, Location at) {
            this.tracker = tracker;
            this.at = at;
        }
    }

    private final PHUWMCCore plugin;
    private final Map<UUID, Figure> figures = new HashMap<>();
    private boolean askedReload;
    private boolean warned;

    PodiumModels(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    /** Whether BetterModel has loaded the posed figure model. */
    boolean ready() {
        return BetterModel.limb(PodiumModelFile.MODEL).isPresent();
    }

    /**
     * When BetterModel loaded its models before PHUWMC put the file in (the first start), it is asked
     * once to reload so it picks the model up.
     */
    void checkLoaded() {
        if (ready()) {
            plugin.getLogger().info("[Podium] BetterModel has loaded the posed figure model: podium figures are posed.");
            return;
        }
        if (!askedReload && PodiumModelFile.installed(plugin)) {
            askedReload = true;
            plugin.getLogger().info("[Podium] Asking BetterModel to reload so it loads the posed figure model.");
            plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), "bettermodel reload");
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                try {
                    if (ready()) {
                        plugin.getLogger().info("[Podium] BetterModel has loaded the posed figure model: podium figures are posed.");
                    } else {
                        plugin.getLogger().warning("[Podium] BetterModel still has no model called " + PodiumModelFile.MODEL
                                + ", so the podium shows plain figures. Check that module.player-animation is true in plugins/BetterModel/config.yml.");
                    }
                } catch (RuntimeException | LinkageError ignored) {
                    // BetterModel is stopping
                }
            }, 200);
        }
    }

    /** Stands a posed figure here; its handle, or null when it can't (a plain figure is used instead). */
    UUID show(Location at, PlayerProfile profile, String pose) {
        ModelRenderer renderer = BetterModel.limb(PodiumModelFile.MODEL).orElse(null);
        if (renderer == null) {
            if (!warned) {
                warned = true;
                plugin.getLogger().warning("[Podium] BetterModel has no model called " + PodiumModelFile.MODEL
                        + ", so the podium shows plain figures. Check that module.player-animation is true in plugins/BetterModel/config.yml.");
            }
            return null;
        }
        ModelProfileSkin skin = ModelProfileSkin.EMPTY;
        String textures = textures(profile);
        if (textures != null) {
            try {
                skin = BetterModel.platform().manager(ProfileManager.class).skin(textures);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[Podium] A player's skin could not be read (" + e.getMessage() + "); the figure shows as Steve.");
            }
        }
        UUID id = UUID.randomUUID();
        String name = profile != null && profile.getName() != null ? profile.getName() : "podium";
        Location loc = at.clone();
        loc.setPitch(0);
        DummyTracker tracker = renderer.create(BukkitAdapter.adapt(loc), ModelProfile.of(new ModelProfileInfo(id, name), skin));
        tracker.animate(pose, AnimationModifier.builder().type(AnimationIterator.Type.LOOP).speed(1f).start(1).end(1).build());
        Figure f = new Figure(tracker, loc);
        figures.put(id, f);
        viewers(f);
        return id;
    }

    private static String textures(PlayerProfile profile) {
        if (profile == null) {
            return null;
        }
        for (ProfileProperty p : profile.getProperties()) {
            if ("textures".equals(p.getName()) && p.getValue() != null && !p.getValue().isBlank()) {
                return p.getValue();
            }
        }
        return null;
    }

    void close(UUID id) {
        Figure f = figures.remove(id);
        if (f == null) {
            return;
        }
        try {
            if (!f.tracker.isClosed()) {
                f.tracker.close();
            }
        } catch (RuntimeException | LinkageError ignored) {
            // BetterModel is stopping
        }
    }

    void closeAll() {
        for (UUID id : Set.copyOf(figures.keySet())) {
            close(id);
        }
    }

    boolean any() {
        return !figures.isEmpty();
    }

    /** Shows each figure to the players near it, and takes it away from players who left. */
    void viewers() {
        for (Iterator<Figure> it = figures.values().iterator(); it.hasNext(); ) {
            Figure f = it.next();
            if (f.tracker.isClosed()) {
                it.remove();
                continue;
            }
            viewers(f);
        }
    }

    private void viewers(Figure f) {
        Set<UUID> now = new HashSet<>();
        if (f.at.getWorld() != null) {
            for (Player p : f.at.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(f.at) > RANGE * RANGE) {
                    continue;
                }
                now.add(p.getUniqueId());
                if (f.viewers.add(p.getUniqueId())) {
                    PlatformPlayer pp = BukkitAdapter.adapt(p);
                    if (!f.tracker.isSpawned(pp)) {
                        f.tracker.spawn(pp);
                    }
                }
            }
        }
        for (Iterator<UUID> it = f.viewers.iterator(); it.hasNext(); ) {
            UUID id = it.next();
            if (!now.contains(id)) {
                it.remove();
                Player p = plugin.getServer().getPlayer(id);
                if (p != null) {
                    f.tracker.remove(BukkitAdapter.adapt(p));
                }
            }
        }
    }
}
