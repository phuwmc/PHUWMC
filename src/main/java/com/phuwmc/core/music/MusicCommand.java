package com.phuwmc.core.music;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Text;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /music. Everyone: on, off, volume. Admins (phuwmc.music.admin): the music menu, play, preview,
 * stop, pause, resume, skip, list, info, reload.
 */
public final class MusicCommand extends CoreCommand {

    private static final List<String> ADMIN_SUBS = List.of("menu", "play", "preview", "stop", "pause", "resume", "skip", "list", "info", "reload");
    private final MusicModule module;

    public MusicCommand(PHUWMCCore plugin, MusicModule module) {
        super(plugin, "music", "Music: switch it on or off, or set how loud it is", List.of(), "music", null);
        this.module = module;
    }

    static String time(double seconds) {
        int s = (int) Math.round(seconds);
        return s / 60 + ":" + String.format("%02d", s % 60);
    }

    private static void say(CommandSender to, String mini) {
        to.sendMessage(Text.parse(mini));
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        boolean admin = sender.hasPermission(MusicModule.ADMIN);
        Player p = sender instanceof Player pl ? pl : null;
        switch (sub) {
            case "" -> {
                if (p == null) {
                    say(sender, "<gray>/music list, info, reload");
                } else if (admin) {
                    MusicMenu.open(plugin, module, p, 0);
                } else if (plugin.menus() != null && plugin.menus().isEnabled()) {
                    plugin.menus().open(p, "settings");
                } else {
                    say(p, "<gray>Music is " + (module.on(p) ? "<green>on" : "<red>off") + "<gray>. /music on, /music off, /music volume <0-100>");
                }
            }
            case "on", "off", "toggle" -> {
                if (p == null) {
                    return;
                }
                boolean on = sub.equals("toggle") ? !module.on(p) : sub.equals("on");
                module.setOn(p, on);
                say(p, on ? "<gray>Music <green>on</green>." : "<gray>Music <red>off</red>. <dark_gray>/music on to hear it again");
            }
            case "volume" -> {
                if (p == null) {
                    return;
                }
                int v;
                if (args.length < 2 || args[1].equalsIgnoreCase("cycle")) {
                    v = module.cycleVolume(p);
                } else {
                    try {
                        v = Integer.parseInt(args[1].replace("%", ""));
                    } catch (NumberFormatException e) {
                        say(p, "<red>Usage: /music volume <0-100>");
                        return;
                    }
                    module.setVolume(p, v);
                    v = module.volume(p);
                }
                if (!(args.length > 2 && args[2].equalsIgnoreCase("quiet"))) {
                    say(p, "<gray>Music volume: <white>" + v + "%");
                }
            }
            default -> {
                if (!admin) {
                    plugin.messages().send(sender, "no-permission");
                    return;
                }
                adminCommand(sender, p, sub, args);
            }
        }
    }

    private void adminCommand(CommandSender sender, Player p, String sub, String[] args) {
        MusicLibrary library = module.library();
        switch (sub) {
            case "menu", "gui" -> {
                if (p != null) {
                    MusicMenu.open(plugin, module, p, 0);
                }
            }
            case "list" -> {
                if (library.songs().isEmpty()) {
                    say(sender, "<gray>No songs yet. Put .nbs files in <white>plugins/PHUWMC/music/</white> and run /music reload.");
                } else {
                    say(sender, "<primary>Songs (" + library.songs().size() + "):");
                    for (NbsSong s : library.songs().values()) {
                        say(sender, "<gray>- <white>" + Text.escape(s.id()) + "</white> " + Text.escape(s.displayTitle())
                                + (s.displayAuthor().isBlank() ? "" : " <dark_gray>by</dark_gray> " + Text.escape(s.displayAuthor()))
                                + " <dark_gray>(" + time(s.seconds()) + ")");
                    }
                }
                for (MusicLibrary.Problem pr : library.problems()) {
                    say(sender, "<red>✘ " + Text.escape(pr.file()) + "<gray>: " + Text.escape(pr.reason()));
                }
            }
            case "reload" -> {
                plugin.reloadModule("music");
                say(sender, "<green>Music reloaded: <white>" + library.songs().size() + "</white> song(s)"
                        + (library.problems().isEmpty() ? "." : ", <red>" + library.problems().size() + " could not be read</red> (see /music list)."));
            }
            case "play", "preview" -> {
                if (p == null) {
                    say(sender, "<red>Only players can play music.");
                    return;
                }
                NbsSong song = args.length > 1 ? library.get(joinFrom(args, 1)) : null;
                if (song == null) {
                    say(p, "<red>Usage: /music " + sub + " <song>  <gray>(see /music list)");
                    return;
                }
                Channel c = sub.equals("play") ? module.channelOf(p) : null;
                if (c == null) {
                    module.preview(p, song);
                    say(p, "<gray>Playing <white>" + Text.escape(song.displayTitle()) + "</white> to you only"
                            + (sub.equals("play") ? " (there's no music where you are)" : "") + ". <dark_gray>/music stop to end it");
                } else {
                    c.play(song);
                    say(p, "<gray>Playing <white>" + Text.escape(song.displayTitle()) + "</white> for everyone here. Then the playlist carries on.");
                }
            }
            case "stop", "pause", "resume", "skip" -> {
                if (p == null) {
                    return;
                }
                if (sub.equals("stop") && module.stopPreview(p)) {
                    say(p, "<gray>Your preview stopped.");
                    return;
                }
                Channel c = module.channelOf(p);
                if (c == null) {
                    say(p, "<gray>There's no music where you are" + (module.on(p) ? "." : " (yours is off: /music on)."));
                    return;
                }
                switch (sub) {
                    case "stop" -> {
                        c.stopped = true;
                        say(p, "<gray>Music stopped here. <dark_gray>/music resume or /music skip to start it again");
                    }
                    case "pause" -> {
                        c.paused = true;
                        say(p, "<gray>Music paused here. <dark_gray>/music resume");
                    }
                    case "resume" -> {
                        c.paused = false;
                        c.stopped = false;
                        say(p, "<gray>Music playing again.");
                    }
                    default -> {
                        c.stopped = false;
                        c.paused = false;
                        c.next(library);
                        say(p, c.song == null ? "<gray>There's no other song to play here." : "<gray>Now playing <white>" + Text.escape(c.song.displayTitle()));
                    }
                }
            }
            case "info" -> {
                Channel c = p == null ? null : module.channelOf(p);
                if (c == null || c.song == null) {
                    say(sender, "<gray>Nothing is playing" + (p != null ? " where you are" : "") + ". <dark_gray>Songs: " + library.songs().size());
                    return;
                }
                NbsSong s = c.song;
                say(sender, "<primary>♫ " + Text.escape(s.displayTitle()) + (s.displayAuthor().isBlank() ? "" : " <gray>by <white>" + Text.escape(s.displayAuthor())));
                say(sender, "<gray>" + time(c.seconds()) + " / " + time(s.seconds()) + " · " + s.tempo() + " ticks a second · "
                        + s.notes() + " notes · " + s.layers() + " layers · file <white>" + Text.escape(s.id()) + ".nbs");
                say(sender, "<gray>Where: <white>" + Text.escape(placeName(c.key)) + (c.paused ? " <yellow>(paused)" : c.stopped ? " <red>(stopped)" : ""));
            }
            default -> say(sender, "<primary>/music <gray>(menu), </gray>play <song><gray>, </gray>preview <song><gray>, </gray>stop<gray>, </gray>pause<gray>, </gray>resume<gray>, </gray>skip<gray>, </gray>list<gray>, </gray>info<gray>, </gray>reload"
                    + "<newline><gray>Everyone: /music on, off, volume <0-100>");
        }
    }

    /** "match:sumo:arena@1" as "a Sumo match", and so on. */
    static String placeName(String key) {
        if (key.startsWith("match:")) {
            return "a " + key.split(":", 3)[1] + " match";
        }
        if (key.startsWith("preview:")) {
            return "your preview";
        }
        return key.replace("region:", "region ").replace("world:", "world ");
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        boolean admin = sender.hasPermission(MusicModule.ADMIN);
        if (args.length == 1) {
            List<String> out = new ArrayList<>(List.of("on", "off", "volume"));
            if (admin) {
                out.addAll(ADMIN_SUBS);
            }
            return out;
        }
        if (args.length == 2 && admin && (args[0].equalsIgnoreCase("play") || args[0].equalsIgnoreCase("preview"))) {
            return new ArrayList<>(module.library().songs().keySet());
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("volume")) {
            return List.of("100", "75", "50", "25", "0");
        }
        return List.of();
    }
}
