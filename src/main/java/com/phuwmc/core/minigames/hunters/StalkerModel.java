package com.phuwmc.core.minigames.hunters;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * The Stalker's own model, shown by the BetterModel plugin when the server has it (hunters.yml stalker: model).
 * PHUWMC is not built against BetterModel: everything here goes through its public API by name, so a server
 * without it, or with a version whose API differs, simply keeps the suit of armour. Nothing here can stop a match.
 */
final class StalkerModel {

    private static boolean warned;

    private final Object tracker;
    private final Object playOnce;
    private String loop = "";

    private StalkerModel(Object tracker, Object playOnce) {
        this.tracker = tracker;
        this.playOnce = playOnce;
    }

    /** Whether the BetterModel plugin is on this server and has a model of this name ("" = no; a reason otherwise for the console). */
    static String problem(String model) {
        if (Bukkit.getPluginManager().getPlugin("BetterModel") == null || !Bukkit.getPluginManager().isPluginEnabled("BetterModel")) {
            return "the BetterModel plugin is not on this server";
        }
        try {
            return find(model).isPresent() ? "" : "BetterModel has no model called \"" + model + "\" (put " + model + ".bbmodel in plugins/BetterModel/models and run /bettermodel reload)";
        } catch (Throwable t) {
            return "BetterModel's API was not as expected (" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")";
        }
    }

    private static Optional<?> find(String model) throws ReflectiveOperationException {
        Class<?> api = Class.forName("kr.toxicity.model.api.BetterModel");
        Object found = api.getMethod("model", String.class).invoke(null, model);
        return found instanceof Optional<?> o ? o : Optional.ofNullable(found);
    }

    /** Puts the model on this entity, or returns null (and says why, once) when that can't be done. */
    static StalkerModel attach(Entity entity, String model, Logger log) {
        try {
            Optional<?> renderer = find(model);
            if (renderer.isEmpty()) {
                warn(log, "BetterModel has no model called \"" + model + "\"");
                return null;
            }
            Object adapted = adapt(entity);
            Object tracker = null;
            for (String name : new String[]{"getOrCreate", "create"}) {
                for (Method m : renderer.get().getClass().getMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(adapted)) {
                        tracker = m.invoke(renderer.get(), adapted);
                        break;
                    }
                }
                if (tracker != null) {
                    break;
                }
            }
            if (tracker == null) {
                warn(log, "BetterModel's renderer has no way to put a model on an entity that this version of PHUWMC knows");
                return null;
            }
            Object once = null;
            try {
                once = Class.forName("kr.toxicity.model.api.animation.AnimationModifier").getField("DEFAULT_WITH_PLAY_ONCE").get(null);
            } catch (ReflectiveOperationException ignored) {
                // an older API: animations that should play once are left out
            }
            return new StalkerModel(tracker, once);
        } catch (Throwable t) {
            warn(log, t.getClass().getSimpleName() + ": " + t.getMessage());
            return null;
        }
    }

    private static Object adapt(Entity entity) throws ReflectiveOperationException {
        for (String[] way : new String[][]{{"kr.toxicity.model.api.bukkit.platform.BukkitAdapter", "adapt"}, {"kr.toxicity.model.api.entity.BaseEntity", "of"}}) {
            try {
                Class<?> c = Class.forName(way[0]);
                Method best = null;
                for (Method m : c.getMethods()) {
                    if (m.getName().equals(way[1]) && Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 1
                            && m.getParameterTypes()[0].isInstance(entity)
                            && (best == null || best.getParameterTypes()[0].isAssignableFrom(m.getParameterTypes()[0]))) {
                        best = m; // the most specific one that takes this entity
                    }
                }
                if (best != null) {
                    return best.invoke(null, entity);
                }
            } catch (ClassNotFoundException ignored) {
                // the other way, then
            }
        }
        throw new NoSuchMethodException("no adapter for a Bukkit entity");
    }

    private static void warn(Logger log, String why) {
        if (!warned) {
            warned = true;
            log.warning("[Hunters vs Runners] The Stalker's model could not be shown (" + why + "). It keeps its suit of armour.");
        }
    }

    private boolean call(String method, Object... args) {
        try {
            for (Method m : tracker.getClass().getMethods()) {
                if (!m.getName().equals(method) || m.getParameterCount() != args.length) {
                    continue;
                }
                boolean fits = true;
                for (int i = 0; i < args.length; i++) {
                    fits &= args[i] != null && (m.getParameterTypes()[i].isInstance(args[i]) || m.getParameterTypes()[i].isPrimitive());
                }
                if (fits) {
                    m.invoke(tracker, args);
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // an animation the model doesn't have, or a tracker that is gone: nothing to do
        }
        return false;
    }

    /** The animation that keeps playing (idle, walk, run...). Asking for the one already playing does nothing. */
    void loop(String animation) {
        if (animation.equals(loop)) {
            return;
        }
        if (!loop.isEmpty()) {
            call("stopAnimation", loop);
        }
        loop = animation;
        call("animate", animation);
    }

    /** An animation played once, over the looping one. */
    void once(String animation) {
        if (playOnce != null) {
            call("animate", animation, playOnce);
        }
    }

    void close() {
        call("close");
    }
}
