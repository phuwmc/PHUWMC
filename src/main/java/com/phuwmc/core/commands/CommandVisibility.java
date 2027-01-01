package com.phuwmc.core.commands;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Text;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Hides commands players shouldn't see (commands.yml, command-visibility).
 *
 * Two parts, both needed:
 * <ul>
 *   <li>{@link PlayerCommandSendEvent}: the list of commands sent to the player's game, which is
 *       what tab completion and the command suggestions show. Hidden commands simply aren't there.</li>
 *   <li>{@link PlayerCommandPreprocessEvent}: typed commands. A hidden command, or any
 *       "namespace:command" form (/minecraft:me, /bukkit:plugins, /phuwmc:pay), gets the
 *       unknown-command reply instead of running.</li>
 * </ul>
 * Players with phuwmc.commands.seeall (operators) see and use everything as normal, and the
 * console is never affected. Permissions still apply on top: nobody gains a command.
 */
public final class CommandVisibility implements Listener {

    public static final String SEE_ALL = "phuwmc.commands.seeall";

    /** Namespaces of Minecraft and the server software itself. */
    private static final Set<String> SERVER_NAMESPACES = Set.of("minecraft", "bukkit", "paper", "spigot");

    /**
     * Every way to send a private message, whoever provides it (Minecraft, PHUWMC, another plugin).
     * While private messages are off these are gone for everyone, operators included.
     */
    static final Set<String> PRIVATE_MESSAGE_COMMANDS = Set.of("msg", "tell", "w", "whisper", "m", "pm", "dm", "message",
            "r", "reply", "teammsg", "tm", "emsg", "etell", "ewhisper", "er", "ereply");

    /** /reload restarts every plugin in place and breaks them: gone for everyone, the console included. */
    static boolean isReload(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        int colon = l.indexOf(':');
        String bare = colon >= 0 ? l.substring(colon + 1) : l;
        return (bare.equals("reload") || bare.equals("rl")) && (colon < 0 || SERVER_NAMESPACES.contains(l.substring(0, colon)));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onConsole(org.bukkit.event.server.ServerCommandEvent event) {
        if (isReload(firstWord(event.getCommand().trim()))) {
            event.setCancelled(true);
            plugin.messages().send(event.getSender(), "commands.reload-off");
        }
    }

    /** RCON commands are their own event. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onRemote(org.bukkit.event.server.RemoteServerCommandEvent event) {
        onConsole(event);
    }

    /** True for /msg, /minecraft:tell, /essentials:r and so on. */
    static boolean isPrivateMessage(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        int colon = l.indexOf(':');
        return PRIVATE_MESSAGE_COMMANDS.contains(colon >= 0 ? l.substring(colon + 1) : l);
    }

    public record Settings(boolean enabled, boolean allowlist, Set<String> allowed, boolean hideNamespaced,
                           String unknownCommand, boolean privateMessages, Set<String> guestSuggestions) {

        /** As before 3.47: no shorter list for guests. */
        public Settings(boolean enabled, boolean allowlist, Set<String> allowed, boolean hideNamespaced,
                        String unknownCommand, boolean privateMessages) {
            this(enabled, allowlist, allowed, hideNamespaced, unknownCommand, privateMessages, Set.of());
        }

        static Settings from(Cfg c) {
            Set<String> guests = new HashSet<>();
            for (String s : c.lines("command-visibility.guests-see")) {
                String label = s.trim().toLowerCase(Locale.ROOT);
                if (label.startsWith("/")) {
                    label = label.substring(1);
                }
                if (label.equals("hub")) {
                    label = "lobby"; // /hub became /lobby in 3.61.0; a list written before that still means it
                }
                if (!label.isEmpty()) {
                    guests.add(label);
                }
            }
            Set<String> allowed = new HashSet<>();
            for (String s : c.lines("command-visibility.allowed")) {
                String label = s.trim().toLowerCase(Locale.ROOT);
                if (label.startsWith("/")) {
                    label = label.substring(1);
                }
                if (!label.isEmpty()) {
                    allowed.add(label);
                }
            }
            return new Settings(c.bool("command-visibility.enabled"),
                    c.choice("command-visibility.mode", "allowlist", "hide-vanilla").equals("allowlist"),
                    Set.copyOf(allowed), c.bool("command-visibility.hide-namespaced"),
                    c.string("command-visibility.unknown-command"), c.bool("private-messages.enabled"), Set.copyOf(guests));
        }
    }

    private final PHUWMCCore plugin;
    private volatile Settings settings;

    private final OwnCommands own;

    CommandVisibility(PHUWMCCore plugin, Settings settings, OwnCommands own) {
        this.plugin = plugin;
        this.settings = settings;
        this.own = own;
    }

    /** Players whose list of commands is sent once more in a moment. */
    private static final Set<java.util.UUID> AGAIN = new HashSet<>();

    /**
     * Sends a player's list of commands, and once more a second later. The server makes these lists beside the main
     * thread, so of two in a row (joining, and the rank a tick later) the older can arrive last: staff then
     * missed their own commands in the suggestions. On the main thread.
     */
    public static void refresh(org.bukkit.plugin.Plugin plugin, Player player) {
        player.updateCommands();
        if (plugin.isEnabled() && AGAIN.add(player.getUniqueId())) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                AGAIN.remove(player.getUniqueId());
                if (player.isOnline()) {
                    player.updateCommands();
                }
            }, 20L);
        }
    }

    void update(Settings settings) {
        this.settings = settings;
        // Players' games only learn the new list when it is sent again.
        plugin.getServer().getOnlinePlayers().forEach(p -> refresh(plugin, p));
    }

    /**
     * Whether a player may see a command: everything {@link #visible(String)} allows, plus Minecraft's
     * own commands their rank grants by name in ranks.yml (e.g. minecraft.command.teleport for /tp),
     * so staff keep /tp while the allowlist hides it from everyone else.
     */
    boolean visible(Player p, String label) {
        if (visible(label)) {
            return true;
        }
        String l = label.toLowerCase(Locale.ROOT);
        if (l.indexOf(':') >= 0) {
            return false;
        }
        return grantedVanilla(p, l);
    }

    /**
     * True if the player's PHUWMC rank grants this Minecraft command's permission by name in
     * ranks.yml (e.g. minecraft.command.teleport). Permissions everyone has by default (like
     * minecraft.command.me) don't count, so those commands stay hidden.
     */
    boolean grantedVanilla(Player p, String label) {
        Command c = p.getServer().getCommandMap().getKnownCommands().get("minecraft:" + label);
        com.phuwmc.core.ranks.Rank rank = plugin.rankOf(p.getUniqueId());
        if (c == null || c.getPermission() == null || rank == null) {
            return false;
        }
        for (String node : c.getPermission().split(";")) {
            if (Boolean.TRUE.equals(rank.permissions().get(node)) && p.hasPermission(node)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a player may see a command label (no namespace). Visible for tests via the module. */
    boolean visible(String label) {
        Settings s = settings;
        String l = label.toLowerCase(Locale.ROOT);
        int colon = l.indexOf(':');
        if (colon >= 0) {
            return !s.hideNamespaced();
        }
        if (s.allowed().contains(l) || plugin.isPhuwmcCommand(l)) {
            return true;
        }
        if (s.allowlist()) {
            return false;
        }
        // hide-vanilla: hide only commands that come from Minecraft or the server software.
        Map<String, Command> known = plugin.getServer().getCommandMap().getKnownCommands();
        for (String ns : SERVER_NAMESPACES) {
            if (known.containsKey(ns + ":" + l)) {
                return false;
            }
        }
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSend(PlayerCommandSendEvent event) {
        event.getCommands().removeIf(CommandVisibility::isReload);
        if (!settings.privateMessages()) {
            event.getCommands().removeIf(CommandVisibility::isPrivateMessage);
        }
        event.getCommands().removeIf(label -> own.off(bareLabel(label)));
        if (!settings.enabled() || event.getPlayer().hasPermission(SEE_ALL)) {
            return;
        }
        Player p = event.getPlayer();
        event.getCommands().removeIf(label -> !visible(p, label));
        // Players on the default rank are shown a short list when they type "/" (commands.yml guests-see).
        // The other commands their rank may use still work when typed.
        Set<String> few = settings.guestSuggestions();
        if (!few.isEmpty() && onDefaultRank(p)) {
            event.getCommands().removeIf(label -> !few.contains(label.toLowerCase(Locale.ROOT)) && !own.forEveryone(label));
        }
    }

    private boolean onDefaultRank(Player p) {
        var ranks = plugin.ranks();
        if (ranks == null || !ranks.isEnabled()) {
            return false;
        }
        var rank = ranks.rankOf(p.getUniqueId());
        return rank == null || rank == ranks.registry().defaultRank();
    }

    /** Before anything else handles the command (moderation's freeze check is LOWEST too, and harmless). */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Settings s = settings;
        if (isReload(firstWord(event.getMessage()))) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "commands.reload-off");
            return;
        }
        if (!s.privateMessages() && isPrivateMessage(firstWord(event.getMessage()))) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "commands.private-messages-off");
            return;
        }
        if (own.off(bareLabel(firstWord(event.getMessage())))) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "commands.turned-off");
            return;
        }
        if (!s.enabled() || event.getPlayer().hasPermission(SEE_ALL)) {
            return;
        }
        String label = firstWord(event.getMessage());
        if (label.isEmpty() || visible(event.getPlayer(), label)) {
            return;
        }
        event.setCancelled(true);
        if (!s.unknownCommand().isEmpty()) {
            event.getPlayer().sendMessage(Text.parse(s.unknownCommand()));
        }
    }

    /** "phuwmc:casino" is /casino too; "minecraft:list" is not ours. */
    private static String bareLabel(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        return l.startsWith("phuwmc:") ? l.substring(7) : l;
    }

    static String firstWord(String message) {
        String m = message.startsWith("/") ? message.substring(1) : message;
        int space = m.indexOf(' ');
        return (space < 0 ? m : m.substring(0, space)).toLowerCase(Locale.ROOT);
    }

    /** Labels that would stay visible, for /phuwmc info-style checks. */
    List<String> filter(List<String> labels) {
        return labels.stream().filter(this::visible).toList();
    }
}
