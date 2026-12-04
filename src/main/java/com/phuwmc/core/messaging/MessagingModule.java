package com.phuwmc.core.messaging;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.chat.ChatModule;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Private messages: /msg and /tell (also /w and /whisper), /r and /reply.
 *
 * The reply target is whoever you last messaged or were messaged by, updated on
 * every message. Muted players can't send but still receive. Vanished staff can't be
 * found by players who can't see them. The console can message players and be replied to.
 */
public final class MessagingModule extends Module implements Listener {

    public static final String USE = "phuwmc.msg";
    /** Used as the reply target when the console sent the last message. */
    static final UUID CONSOLE = new UUID(0, 0);

    public record Settings(String toSender, String toReceiver, String consoleName, boolean logToConsole,
                           List<Sounds.Entry> receiveSound) {
        static Settings from(Cfg c) {
            return new Settings(c.string("private-messages.format.to-sender"),
                    c.string("private-messages.format.to-receiver"),
                    c.string("private-messages.console-name"),
                    c.bool("private-messages.log-to-console"),
                    Sounds.parse(c, "private-messages.receive-sound"));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final Map<UUID, UUID> lastPartner = new ConcurrentHashMap<>();

    public MessagingModule(PHUWMCCore plugin) {
        super(plugin, "messaging");
        this.file = new ConfigFile(plugin, "commands.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        lastPartner.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        // Others keep their reply target: /r then says the player is offline.
        lastPartner.remove(event.getPlayer().getUniqueId());
    }

    private static UUID idOf(CommandSender sender) {
        return sender instanceof Player p ? p.getUniqueId() : CONSOLE;
    }

    /** Sends a private message. Returns false (after telling the sender why) if it wasn't sent. */
    boolean send(CommandSender from, CommandSender to, String raw) {
        if (from == to || (from instanceof Player a && to instanceof Player b && a.getUniqueId().equals(b.getUniqueId()))) {
            plugin.messages().send(from, "messaging.self");
            return false;
        }
        if (from instanceof Player player) {
            String muted = plugin.muteMessage(player);
            if (muted != null) {
                player.sendMessage(Text.parse(muted));
                return false;
            }
        }
        if (raw.isBlank()) {
            plugin.messages().send(from, "messaging.empty");
            return false;
        }
        Settings s = settings;
        boolean colors = !(from instanceof Player) || from.hasPermission(ChatModule.COLOR_PERMISSION);
        boolean glyphs = !(from instanceof Player) || from.hasPermission(ChatModule.GLYPH_PERMISSION);
        Component message = Text.parsePlayer(raw, colors, glyphs);
        TagResolver resolvers = TagResolver.resolver(
                Placeholder.component("sender", nameOf(from)),
                Placeholder.component("receiver", nameOf(to)),
                Placeholder.component("message", message));
        from.sendMessage(Text.parse(s.toSender(), resolvers));
        to.sendMessage(Text.parse(s.toReceiver(), resolvers));
        if (to instanceof Player receiver) {
            Sounds.play(receiver, s.receiveSound());
        }
        if (s.logToConsole() && !(from instanceof ConsoleCommandSender) && !(to instanceof ConsoleCommandSender)) {
            plugin.getLogger().info("[msg] " + from.getName() + " -> " + to.getName() + ": " + Text.plain(message));
        }
        lastPartner.put(idOf(from), idOf(to));
        lastPartner.put(idOf(to), idOf(from));
        return true;
    }

    private Component nameOf(CommandSender sender) {
        if (sender instanceof Player p) {
            return Text.parse(plugin.placeholders().apply("%player_name_colored%", p));
        }
        return Text.parse(settings.consoleName());
    }

    /** The reply target, or null. */
    CommandSender partnerOf(CommandSender sender) {
        UUID partner = lastPartner.get(idOf(sender));
        if (partner == null) {
            return null;
        }
        return partner.equals(CONSOLE) ? plugin.getServer().getConsoleSender() : plugin.getServer().getPlayer(partner);
    }

    UUID partnerId(CommandSender sender) {
        return lastPartner.get(idOf(sender));
    }

    // ---- Commands ---------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, MessagingModule module) {
        return List.of(new MsgCommand(plugin, module, "msg", List.of("w", "whisper", "m")),
                new MsgCommand(plugin, module, "tell", List.of()),
                new ReplyCommand(plugin, module, "reply", List.of("r")));
    }

    static final class MsgCommand extends CoreCommand {
        private final MessagingModule module;

        MsgCommand(PHUWMCCore plugin, MessagingModule module, String name, List<String> aliases) {
            super(plugin, name, "Send a private message", aliases, "messaging", USE);
            this.module = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length < 2) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/" + name() + " <player> <message>"));
                return;
            }
            CommandSender target = args[0].equalsIgnoreCase("console") && sender instanceof Player
                    ? null : plugin.findVisiblePlayer(sender, args[0]);
            if (target == null) {
                messages().send(sender, "messaging.offline", Placeholder.unparsed("input", args[0]));
                return;
            }
            module.send(sender, target, joinFrom(args, 1));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 ? visiblePlayers(sender) : List.of();
        }
    }

    static final class ReplyCommand extends CoreCommand {
        private final MessagingModule module;

        ReplyCommand(PHUWMCCore plugin, MessagingModule module, String name, List<String> aliases) {
            super(plugin, name, "Reply to your last private message", aliases, "messaging", USE);
            this.module = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length == 0) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/" + name() + " <message>"));
                return;
            }
            if (module.partnerId(sender) == null) {
                messages().send(sender, "messaging.no-reply-target");
                return;
            }
            CommandSender target = module.partnerOf(sender);
            if (target == null || (target instanceof Player p && !plugin.canFind(sender, p))) {
                messages().send(sender, "messaging.reply-offline");
                return;
            }
            module.send(sender, target, String.join(" ", args));
        }
    }
}
