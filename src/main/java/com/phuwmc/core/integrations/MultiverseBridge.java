package com.phuwmc.core.integrations;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;

/**
 * Multiverse-Core next to PHUWMC. PHUWMC's arena worlds (/minigames world create) are empty worlds
 * made by PHUWMC's own generator, and PHUWMC loads them itself at every start. Multiverse is told
 * about each one so /mv tp, /mv list and its other commands work for them:
 *
 *   mv import &lt;world&gt; normal -g PHUWMC:void     Multiverse knows the world and its generator
 *   mv modify &lt;world&gt; set auto-load false        but leaves loading it to PHUWMC
 *   mv load &lt;world&gt;                              and takes the world PHUWMC has loaded as its own
 *
 * auto-load is off because Multiverse starts before PHUWMC (PHUWMC needs Multiverse's other worlds
 * loaded for arenas, spawns and holograms in them), and at that moment PHUWMC's generator can't be
 * asked for yet: Multiverse would load the world with Minecraft's normal terrain instead.
 *
 * Multiverse is reached through its console commands and, for the questions, by reflection, so
 * PHUWMC needs no Multiverse code to build and works with Multiverse 4 and 5.
 */
public final class MultiverseBridge {

    private MultiverseBridge() {
    }

    public static boolean present() {
        Plugin mv = Bukkit.getPluginManager().getPlugin("Multiverse-Core");
        return mv != null && mv.isEnabled();
    }

    /** Whether Multiverse has this world in its list: TRUE, FALSE, or null when it can't be asked. */
    public static Boolean knows(String world) {
        return ask("isWorld", world);
    }

    /** Whether Multiverse counts this world as loaded: TRUE, FALSE, or null when it can't be asked. */
    public static Boolean loaded(String world) {
        return ask("isLoadedWorld", world);
    }

    private static Boolean ask(String method, String world) {
        try {
            Object manager = worldManager();
            if (manager == null) {
                return null;
            }
            Method m = manager.getClass().getMethod(method, String.class);
            m.setAccessible(true);
            return (Boolean) m.invoke(manager, world);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static Object worldManager() throws ReflectiveOperationException {
        Plugin mv = Bukkit.getPluginManager().getPlugin("Multiverse-Core");
        if (mv == null) {
            return null;
        }
        ClassLoader loader = mv.getClass().getClassLoader();
        try {
            // Multiverse 5
            Class<?> api = Class.forName("org.mvplugins.multiverse.core.MultiverseCoreApi", true, loader);
            Object core = api.getMethod("get").invoke(null);
            return api.getMethod("getWorldManager").invoke(core);
        } catch (ClassNotFoundException e) {
            // Multiverse 4
            Method m = mv.getClass().getMethod("getMVWorldManager");
            Object manager = m.invoke(mv);
            return manager == null ? null : new Legacy(manager);
        }
    }

    /** Multiverse 4's world manager, answering the two questions under Multiverse 5's names. */
    public static final class Legacy {
        private final Object manager;

        Legacy(Object manager) {
            this.manager = manager;
        }

        public boolean isWorld(String world) throws ReflectiveOperationException {
            return (Boolean) manager.getClass().getMethod("isMVWorld", String.class).invoke(manager, world)
                    || ((java.util.Collection<?>) manager.getClass().getMethod("getUnloadedWorlds").invoke(manager)).contains(world);
        }

        public boolean isLoadedWorld(String world) throws ReflectiveOperationException {
            return (Boolean) manager.getClass().getMethod("isMVWorld", String.class).invoke(manager, world);
        }
    }

    /**
     * Makes Multiverse know a world PHUWMC has just loaded (see the class comment). Safe to call at
     * every start: each step only runs when it is needed.
     *
     * @return what was done, for the log; empty when nothing had to be
     */
    public static String adopt(JavaPlugin plugin, String world) {
        if (!present() || Bukkit.getWorld(world) == null) {
            return "";
        }
        StringBuilder done = new StringBuilder();
        Boolean known = knows(world);
        if (!Boolean.TRUE.equals(known)) {
            run("mv import " + world + " normal -g " + plugin.getName() + ":void");
            done.append("imported");
            // A world Multiverse has just heard of is loaded by it at the next start unless told otherwise.
            run("mv modify " + world + " set auto-load false");
            done.append(", auto-load off");
        } else if (Boolean.FALSE.equals(loaded(world))) {
            run("mv load " + world);
            done.append("loaded in Multiverse");
        }
        return done.toString();
    }

    /**
     * Multiverse sets every player's game mode and flight to the world's own whenever they join or
     * change world. On a PHUWMC server that undoes /fly, /gmc and what minigames set (spectators,
     * Build Battle's Creative), so both are switched off in Multiverse's settings, once: an owner
     * who switches them back on (/mv config enforce-gamemode true) is left alone after that.
     */
    public static void settle(JavaPlugin plugin) {
        if (!present()) {
            return;
        }
        java.io.File record = new java.io.File(plugin.getDataFolder(), "data/multiverse.yml");
        org.bukkit.configuration.file.YamlConfiguration y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(record);
        if (y.getBoolean("enforcement-switched-off", false)) {
            return;
        }
        run("mv config enforce-gamemode false");
        run("mv config enforce-flight false");
        plugin.getLogger().info("Multiverse: its game mode and flight enforcement were switched off (enforce-gamemode, enforce-flight),"
                + " because PHUWMC's /fly, /gmc and minigames set these themselves. This is done once;"
                + " /mv config enforce-gamemode true switches it back on.");
        y.options().setHeader(java.util.List.of("What PHUWMC has set up in Multiverse-Core, so it is only done once."));
        y.set("enforcement-switched-off", true);
        try {
            record.getParentFile().mkdirs();
            com.phuwmc.core.core.AsyncWriter.atomicWrite(record.toPath(), y.saveToString());
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("Could not save data/multiverse.yml: " + e.getMessage());
        }
    }

    private static void run(String command) {
        try {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
        } catch (RuntimeException e) {
            Bukkit.getLogger().warning("[PHUWMC] Multiverse command '" + command + "' failed: " + e);
        }
    }
}
