package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * A feature that can be switched on and off in config.yml and reloaded on its own.
 * Listeners and tasks registered through {@link #listen} and {@link #repeat}
 * are removed automatically when the module is disabled, so nothing leaks.
 */
public abstract class Module {

    protected final PHUWMCCore plugin;
    private final String id;
    private final List<Listener> listeners = new ArrayList<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private boolean enabled;

    protected Module(PHUWMCCore plugin, String id) {
        this.plugin = plugin;
        this.id = id;
    }

    public final String id() {
        return id;
    }

    public final boolean isEnabled() {
        return enabled;
    }

    /** Loads settings and starts the module. FAILED means the module stays off. */
    protected abstract ReloadResult onEnable();

    /** Re-reads settings. FAILED means the previous settings stay active. */
    protected abstract ReloadResult onReload();

    /** Undoes anything visible (tab names, holograms...). Listeners and tasks are removed afterwards. */
    protected void onDisable() {
    }

    public final ReloadResult enable() {
        if (enabled) {
            return reload();
        }
        ReloadResult result;
        try {
            result = onEnable();
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Module '" + id + "' failed to start", e);
            result = ReloadResult.FAILED;
        }
        if (result == ReloadResult.FAILED) {
            cleanup();
            return result;
        }
        enabled = true;
        return result;
    }

    public final void disable() {
        if (!enabled) {
            return;
        }
        try {
            onDisable();
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Error while stopping module '" + id + "'", e);
        }
        cleanup();
        enabled = false;
    }

    public final ReloadResult reload() {
        if (!enabled) {
            return ReloadResult.FAILED;
        }
        try {
            return onReload();
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Module '" + id + "' failed to reload", e);
            return ReloadResult.FAILED;
        }
    }

    protected final void listen(Listener listener) {
        plugin.getServer().getPluginManager().registerEvents(listener, plugin);
        listeners.add(listener);
    }

    protected final BukkitTask repeat(Runnable task, long delayTicks, long periodTicks) {
        BukkitTask handle = plugin.getServer().getScheduler().runTaskTimer(plugin, task, delayTicks, periodTicks);
        tasks.add(handle);
        return handle;
    }

    protected final void cancelTask(BukkitTask task) {
        if (task != null) {
            task.cancel();
            tasks.remove(task);
        }
    }

    private void cleanup() {
        listeners.forEach(HandlerList::unregisterAll);
        listeners.clear();
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
    }
}
