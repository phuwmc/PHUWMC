package com.phuwmc.core;

import com.phuwmc.core.afk.AfkModule;
import com.phuwmc.core.chat.ChatModule;
import com.phuwmc.core.core.AsyncWriter;
import com.phuwmc.core.core.ColorSpec;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.CoreSettings;
import com.phuwmc.core.core.Messages;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.Placeholders;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.holograms.HologramCommand;
import com.phuwmc.core.holograms.HologramModule;
import com.phuwmc.core.motd.MotdCommand;
import com.phuwmc.core.motd.MotdModule;
import com.phuwmc.core.nametags.NametagModule;
import com.phuwmc.core.resourcepack.ResourcePackCommand;
import com.phuwmc.core.resourcepack.ResourcePackModule;
import com.phuwmc.core.ranks.Rank;
import com.phuwmc.core.ranks.RankCommand;
import com.phuwmc.core.ranks.RankModule;
import com.phuwmc.core.spawn.SpawnCommands;
import com.phuwmc.core.spawn.SpawnModule;
import com.phuwmc.core.tab.TabCommand;
import com.phuwmc.core.tab.TabModule;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PHUWMCCore extends JavaPlugin {

    private static final TextColor WHITE = TextColor.color(0xFFFFFF);

    private AsyncWriter writer;
    private final ConfigFile coreFile = new ConfigFile(this, "config.yml");
    private final ConfigFile messagesFile = new ConfigFile(this, "messages.yml");
    private volatile CoreSettings coreSettings;
    private volatile Messages messages;
    private Placeholders placeholders;

    /**
     * In start-up order. The resource pack comes first so its textures are known before
     * anything is drawn; ranks come next because chat, tab and nametags read them.
     */
    private final Map<String, Module> modules = new LinkedHashMap<>();
    private ResourcePackModule resourcePack;
    private RankModule ranks;
    private AfkModule afk;
    private NametagModule nametags;
    private ChatModule chat;
    private TabModule tab;
    private MotdModule motd;
    private HologramModule holograms;
    private SpawnModule spawn;

    @Override
    public void onEnable() {
        writer = new AsyncWriter(getLogger());
        placeholders = new Placeholders(this);
        for (String name : List.of("config.yml", "messages.yml", "ranks.yml", "chat.yml", "tab.yml",
                "motd.yml", "holograms.yml", "spawn.yml", "nametags.yml", "afk.yml", "resourcepack.yml")) {
            new ConfigFile(this, name).saveDefault();
        }
        loadCoreFiles();
        hookPlaceholderApi();

        resourcePack = add(new ResourcePackModule(this));
        ranks = add(new RankModule(this));
        chat = add(new ChatModule(this));
        afk = add(new AfkModule(this));
        tab = add(new TabModule(this));
        nametags = add(new NametagModule(this));
        motd = add(new MotdModule(this));
        holograms = add(new HologramModule(this));
        spawn = add(new SpawnModule(this));

        registerCommands();

        for (Module module : modules.values()) {
            if (coreSettings.moduleEnabled(module.id())) {
                ReloadResult result = module.enable();
                getLogger().info("Module " + module.id() + ": " + describe(module, result));
            } else {
                getLogger().info("Module " + module.id() + ": disabled in config.yml");
            }
        }
    }

    private com.phuwmc.core.core.PapiHook papiHook;

    /** Optional: only when PlaceholderAPI is installed (plugin.yml soft-depends on it, so it is enabled first). */
    private void hookPlaceholderApi() {
        if (papiHook != null || !getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return;
        }
        try {
            com.phuwmc.core.core.PapiHook hook = new com.phuwmc.core.core.PapiHook(this);
            hook.register();
            papiHook = hook;
            placeholders.setPapi(hook);
            getLogger().info("PlaceholderAPI found: its placeholders work in PHUWMC text, and %phuwmc_...% placeholders are available to other plugins.");
        } catch (RuntimeException | LinkageError e) {
            getLogger().warning("PlaceholderAPI is installed but could not be hooked: " + e);
        }
    }

    @Override
    public void onDisable() {
        if (papiHook != null) {
            papiHook.unregister();
            papiHook = null;
        }
        List<Module> reversed = new ArrayList<>(modules.values());
        java.util.Collections.reverse(reversed);
        reversed.forEach(Module::disable);
        if (writer != null) {
            writer.shutdown();
        }
    }

    private <T extends Module> T add(T module) {
        modules.put(module.id(), module);
        return module;
    }

    private void registerCommands() {
        List<CoreCommand> commands = new ArrayList<>();
        commands.add(new PhuwmcCommand(this));
        commands.add(new RankCommand(this, ranks));
        commands.add(new TabCommand(this, tab));
        commands.add(new MotdCommand(this, motd));
        commands.add(new HologramCommand(this, holograms));
        commands.addAll(SpawnCommands.all(this, spawn));
        commands.add(new AfkModule.AfkCommand(this, afk));
        commands.add(new ResourcePackCommand(this, resourcePack));
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            for (CoreCommand command : commands) {
                event.registrar().register(command.name(), command.description(), command.aliases(), command);
            }
        });
    }

    /** Loads config.yml and messages.yml, keeping the previous versions if either is broken. */
    private ReloadResult loadCoreFiles() {
        ConfigFile.Loaded<CoreSettings> core = coreFile.load(CoreSettings::from);
        if (core.value() != null) {
            coreSettings = core.value();
        } else if (coreSettings == null) {
            getLogger().warning("Using built-in config.yml settings until the file is fixed.");
            coreSettings = coreFile.loadBundled(CoreSettings::from);
        }
        ConfigFile.Loaded<Messages> msgs = messagesFile.load(cfg -> Messages.from(cfg, messagesFile.bundled()));
        if (msgs.value() != null) {
            messages = msgs.value();
        } else if (messages == null) {
            getLogger().warning("Using built-in messages until messages.yml is fixed.");
            messages = messagesFile.loadBundled(cfg -> Messages.from(cfg, messagesFile.bundled()));
        }
        return core.result().and(msgs.result());
    }

    /**
     * Reloads config.yml, messages.yml and then every module: modules switched on
     * are started, modules switched off are stopped, and the rest reload.
     *
     * @return one line per module, describing what happened
     */
    public Map<String, String> reloadAll() {
        Map<String, String> report = new LinkedHashMap<>();
        report.put("config", describe(null, loadCoreFiles()));
        if (papiHook != null && !placeholders.hasPapi()) {
            placeholders.setPapi(papiHook);
        }
        hookPlaceholderApi();
        for (Module module : modules.values()) {
            report.put(module.id(), applyModuleState(module));
        }
        return report;
    }

    /** Reloads a single module (also starting or stopping it to match config.yml). */
    public String reloadModule(String id) {
        loadCoreFiles();
        return applyModuleState(modules.get(id));
    }

    private String applyModuleState(Module module) {
        boolean wanted = coreSettings.moduleEnabled(module.id());
        if (!wanted) {
            if (module.isEnabled()) {
                module.disable();
                return "stopped";
            }
            return "disabled";
        }
        boolean wasEnabled = module.isEnabled();
        ReloadResult result = module.enable();
        if (!wasEnabled && result != ReloadResult.FAILED) {
            return "started" + (result == ReloadResult.WARNINGS ? " (with warnings)" : "");
        }
        return describe(module, result);
    }

    private static String describe(Module module, ReloadResult result) {
        return switch (result) {
            case SUCCESS -> module == null || module.isEnabled() ? "ok" : "failed";
            case WARNINGS -> "ok, with warnings (see console)";
            case FAILED -> "FAILED (see console)";
        };
    }

    // ---- Shared access for modules ----------------------------------------------------

    public CoreSettings coreSettings() {
        return coreSettings;
    }

    public Messages messages() {
        return messages;
    }

    public Placeholders placeholders() {
        return placeholders;
    }

    public AsyncWriter writer() {
        return writer;
    }

    public Map<String, Module> modules() {
        return modules;
    }

    public boolean isModuleEnabled(String id) {
        Module module = modules.get(id);
        return module != null && module.isEnabled();
    }

    public RankModule ranks() {
        return ranks;
    }

    public ChatModule chat() {
        return chat;
    }

    public TabModule tab() {
        return tab;
    }

    public SpawnModule spawn() {
        return spawn;
    }

    public HologramModule holograms() {
        return holograms;
    }

    /** %afk%: the AFK tag while the player is AFK, otherwise empty. */
    public String afkTag(org.bukkit.entity.Player player) {
        AfkModule module = afk;
        return module != null && module.isEnabled() ? module.tagFor(player) : "";
    }

    /** The tab name format to use while the player is AFK, or null. */
    public String afkTabFormat(org.bukkit.entity.Player player) {
        AfkModule module = afk;
        return module != null && module.isEnabled() ? module.tabFormatFor(player) : null;
    }

    public boolean isAfk(UUID id) {
        AfkModule module = afk;
        return module != null && module.isEnabled() && module.isAfk(id);
    }

    /** The player's rank, or null when the ranks module is off. Safe from any thread. */
    public Rank rankOf(UUID uuid) {
        RankModule module = ranks;
        return module != null && module.isEnabled() ? module.rankOf(uuid) : null;
    }

    /** Username colour or gradient for a rank, respecting chat.yml's color-usernames setting. */
    public ColorSpec nameColor(Rank rank) {
        ChatModule chatModule = chat;
        if (chatModule != null && chatModule.isEnabled() && !chatModule.settings().colorUsernames()) {
            return chatModule.settings().plainNameColor();
        }
        return rank == null ? ColorSpec.of(WHITE) : rank.nameColor();
    }
}
