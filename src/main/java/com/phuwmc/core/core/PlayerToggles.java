package com.phuwmc.core.core;

import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * The personal on/off settings of the settings menu, in one place. A module that has such a
 * setting (the sidebar, teleport requests...) registers how to read it and how to set it; the
 * menu shows the real state (%setting_<id>% is "on" or "off", %setting_<id>_state% a coloured ON or OFF) and a click flips it without a
 * chat message. Each module keeps the value itself, where it is saved with the player.
 */
public final class PlayerToggles {

    private record Toggle(Predicate<Player> on, BiConsumer<Player, Boolean> set) {
    }

    private final Map<String, Toggle> toggles = new ConcurrentHashMap<>();
    private final Placeholders placeholders;

    public PlayerToggles(Placeholders placeholders) {
        this.placeholders = placeholders;
    }

    /** @param on reads the setting for a player; @param set turns it on (true) or off, quietly */
    public void register(String id, Predicate<Player> on, BiConsumer<Player, Boolean> set) {
        String key = id.toLowerCase(Locale.ROOT);
        toggles.put(key, new Toggle(on, set));
        placeholders.register("setting_" + key, p -> p == null ? "" : on.test(p) ? "on" : "off");
        placeholders.register("setting_" + key + "_state", p -> p == null ? "" : on.test(p) ? "<success><bold>ON</bold></success>" : "<error><bold>OFF</bold></error>");
    }

    public void unregister(String id) {
        String key = id.toLowerCase(Locale.ROOT);
        toggles.remove(key);
        placeholders.unregister("setting_" + key);
        placeholders.unregister("setting_" + key + "_state");
    }

    public boolean has(String id) {
        return toggles.containsKey(id.toLowerCase(Locale.ROOT));
    }

    public List<String> ids() {
        return toggles.keySet().stream().sorted().toList();
    }

    /** Flips a setting. @return the new state, or null when there is no such setting */
    public Boolean flip(Player p, String id) {
        Toggle t = toggles.get(id.toLowerCase(Locale.ROOT));
        if (t == null) {
            return null;
        }
        boolean now = !t.on().test(p);
        t.set().accept(p, now);
        return now;
    }
}
