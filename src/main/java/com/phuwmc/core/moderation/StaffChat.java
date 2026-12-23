package com.phuwmc.core.moderation;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.chat.ChatModule;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.network.Network;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Lines only staff see, on every server of the network: /sc, and the notice of a new report. Staff are the
 * players who may open /mod, so there is no second permission to hand out.
 */
final class StaffChat {

    private static final String CHAT = "staff-chat";
    private static final String REPORT = "staff-report";

    private final PHUWMCCore plugin;
    private final Reports reports;

    StaffChat(PHUWMCCore plugin, Reports reports) {
        this.plugin = plugin;
        this.reports = reports;
    }

    void listen(Network network) {
        network.on(CHAT, e -> fromNetwork(e, List.of()));
        network.on(REPORT, e -> fromNetwork(e, reports.settings().sound()));
    }

    /** A new report: staff here and on the other servers are told. */
    void report(Component line) {
        show(line, reports.settings().sound());
        send(REPORT, line);
    }

    void say(CommandSender from, String raw) {
        if (from instanceof Player p) {
            String muted = plugin.muteMessage(p);
            if (muted != null) {
                p.sendMessage(Text.parse(muted));
                return;
            }
        }
        boolean colors = !(from instanceof Player) || from.hasPermission(ChatModule.COLOR_PERMISSION);
        boolean glyphs = !(from instanceof Player) || from.hasPermission(ChatModule.GLYPH_PERMISSION);
        Component name = from instanceof Player p
                ? Text.parse(plugin.placeholders().apply("%player_name_colored%", p)) : Component.text("Console");
        Component line = plugin.messages().get("moderation.staff-chat", Placeholder.component("sender", name),
                Placeholder.component("message", Text.parsePlayer(raw, colors, glyphs)));
        show(line, List.of());
        plugin.getServer().getConsoleSender().sendMessage(line);
        send(CHAT, line);
    }

    private void send(String kind, Component line) {
        if (plugin.network() != null) {
            plugin.network().publish(kind, null, GsonComponentSerializer.gson().serialize(line));
        }
    }

    private void fromNetwork(Network.Event e, List<Sounds.Entry> sound) {
        if (e.data() != null) {
            show(GsonComponentSerializer.gson().deserialize(e.data()), sound);
        }
    }

    private void show(Component line, List<Sounds.Entry> sound) {
        for (Player staff : plugin.getServer().getOnlinePlayers()) {
            if (staff.hasPermission(ModerationGui.USE)) {
                staff.sendMessage(line);
                Sounds.play(staff, sound);
            }
        }
    }

    /** /sc <message> */
    static final class Command extends CoreCommand {
        private final ModerationModule m;

        Command(PHUWMCCore plugin, ModerationModule m) {
            super(plugin, "sc", "Talk to the staff on every server", List.of("staffchat"), "moderation", ModerationGui.USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length == 0) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/sc <message>"));
                return;
            }
            m.staffChat().say(sender, String.join(" ", args));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return List.of();
        }
    }
}
