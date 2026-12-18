package com.phuwmc.core.music;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * The admin music menu (/music): every song with its title, author and length, the controls for
 * the music where the admin stands, and a page to give a song to the lobby, waiting lobby, podium
 * or a game.
 */
final class MusicMenu {

    private static final int PER_PAGE = 36;
    private static final Material[] DISCS = {Material.MUSIC_DISC_CAT, Material.MUSIC_DISC_BLOCKS, Material.MUSIC_DISC_CHIRP,
            Material.MUSIC_DISC_FAR, Material.MUSIC_DISC_MALL, Material.MUSIC_DISC_MELLOHI, Material.MUSIC_DISC_STAL,
            Material.MUSIC_DISC_STRAD, Material.MUSIC_DISC_WARD, Material.MUSIC_DISC_WAIT, Material.MUSIC_DISC_PIGSTEP,
            Material.MUSIC_DISC_OTHERSIDE};

    private MusicMenu() {
    }

    private static String e(String s) {
        return Text.escape(s);
    }

    static void open(PHUWMCCore plugin, MusicModule module, Player p, int page) {
        List<NbsSong> songs = new ArrayList<>(module.library().songs().values());
        int pages = Math.max(1, (songs.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(p, 6, Text.parse("Music" + (pages > 1 ? " <dark_gray>(" + (pg + 1) + "/" + pages + ")" : "")));
        Channel here = module.channelOf(p);
        String playing = here == null || here.song == null ? null : here.song.id();
        for (int i = 0; i < PER_PAGE && pg * PER_PAGE + i < songs.size(); i++) {
            NbsSong s = songs.get(pg * PER_PAGE + i);
            List<String> places = new ArrayList<>();
            for (String path : module.assignable()) {
                if (module.assigned(path, s.id())) {
                    places.add(label(path));
                }
            }
            List<String> lore = new ArrayList<>();
            if (!s.displayAuthor().isBlank()) {
                lore.add("<gray>By <white>" + e(s.displayAuthor()));
            }
            lore.add("<gray>Length <white>" + MusicCommand.time(s.seconds()) + "</white> · " + s.notes() + " notes");
            lore.add("<dark_gray>" + e(s.id()) + ".nbs");
            lore.add("");
            lore.add(places.isEmpty() ? "<gray>Not playing anywhere yet" : "<gray>Plays in: <white>" + e(String.join(", ", places)));
            lore.add("");
            lore.add("<highlight>Left click</highlight> <gray>play it here for everyone");
            lore.add("<highlight>Right click</highlight> <gray>preview it, just you");
            lore.add("<highlight>Shift click</highlight> <gray>choose where it plays");
            Material icon = s.id().equals(playing) ? Material.JUKEBOX : DISCS[Math.floorMod(s.id().hashCode(), DISCS.length)];
            menu.set(i, Items.item(icon, (s.id().equals(playing) ? "<yellow>♫ " : "<primary>") + e(s.displayTitle()), lore, TagResolver.empty()),
                    (who, click) -> {
                        if (click.isShiftClick()) {
                            assign(plugin, module, who, s, pg);
                        } else if (click.isRightClick()) {
                            who.performCommand("music preview " + s.id());
                            open(plugin, module, who, pg);
                        } else {
                            who.performCommand("music play " + s.id());
                            open(plugin, module, who, pg);
                        }
                    });
        }
        if (songs.isEmpty()) {
            menu.set(13, Items.item(Material.NOTE_BLOCK, "<primary>No songs yet", List.of("<gray>Put .nbs files (Note Block Studio)",
                    "<gray>in <white>plugins/PHUWMC/music/</white>,", "<gray>then click Reload."), TagResolver.empty()), (who, click) -> { });
        }
        // Bottom row: pages, what's playing and the controls.
        if (pg > 0) {
            menu.set(45, Items.item(Material.ARROW, "<primary>Previous page", List.of(), TagResolver.empty()), (who, click) -> open(plugin, module, who, pg - 1));
        }
        List<String> now = new ArrayList<>();
        if (here == null) {
            now.add("<gray>No music where you are" + (module.on(p) ? "." : " (yours is off)."));
        } else if (here.song == null) {
            now.add("<gray>Between songs, or stopped.");
            now.add("<gray>Where: <white>" + e(MusicCommand.placeName(here.key)));
        } else {
            now.add("<white>" + e(here.song.displayTitle()) + (here.song.displayAuthor().isBlank() ? "" : " <gray>by " + e(here.song.displayAuthor())));
            now.add("<gray>" + MusicCommand.time(here.seconds()) + " / " + MusicCommand.time(here.song.seconds()) + (here.paused ? " <yellow>paused" : ""));
            now.add("<gray>Where: <white>" + e(MusicCommand.placeName(here.key)));
        }
        menu.set(47, Items.item(Material.JUKEBOX, "<primary>Now playing", now, TagResolver.empty()), (who, click) -> open(plugin, module, who, pg));
        boolean paused = here != null && (here.paused || here.stopped);
        menu.set(48, Items.item(paused ? Material.LIME_DYE : Material.YELLOW_DYE, paused ? "<green>Resume" : "<yellow>Pause", List.of("<gray>The music where you are."),
                TagResolver.empty()), (who, click) -> {
            who.performCommand(paused ? "music resume" : "music pause");
            open(plugin, module, who, pg);
        });
        menu.set(49, Items.item(Material.BARRIER, "<red>Stop", List.of("<gray>Quiet here until Resume or Skip.", "<gray>Also ends your preview."), TagResolver.empty()),
                (who, click) -> {
                    who.performCommand("music stop");
                    open(plugin, module, who, pg);
                });
        menu.set(50, Items.item(Material.FEATHER, "<primary>Skip", List.of("<gray>The next song of this place's list."), TagResolver.empty()), (who, click) -> {
            who.performCommand("music skip");
            open(plugin, module, who, pg);
        });
        List<String> reloadLore = new ArrayList<>(List.of("<gray>Read plugins/PHUWMC/music/ and", "<gray>music.yml again.", "",
                "<gray>Songs: <white>" + songs.size()));
        if (!module.library().problems().isEmpty()) {
            reloadLore.add("<red>" + module.library().problems().size() + " file(s) can't be read: /music list");
        }
        menu.set(51, Items.item(Material.COMPARATOR, "<primary>Reload", reloadLore, TagResolver.empty()), (who, click) -> {
            who.performCommand("music reload");
            open(plugin, module, who, pg);
        });
        if (pg < pages - 1) {
            menu.set(53, Items.item(Material.ARROW, "<primary>Next page", List.of(), TagResolver.empty()), (who, click) -> open(plugin, module, who, pg + 1));
        }
        menu.open(p);
    }

    /** "games.sumo" as "Sumo", "games.default" as "Every game". */
    static String label(String path) {
        return switch (path) {
            case "lobby" -> "Lobby";
            case "waiting" -> "Waiting lobby";
            case "podium" -> "Podium";
            case "games.default" -> "Every game";
            default -> {
                String id = path.substring(path.indexOf('.') + 1);
                yield id.isEmpty() ? path : Character.toUpperCase(id.charAt(0)) + id.substring(1);
            }
        };
    }

    /** Where a song plays: one button per place and game, on or off. */
    static void assign(PHUWMCCore plugin, MusicModule module, Player p, NbsSong song, int backPage) {
        List<String> paths = module.assignable();
        int rows = Math.min(6, 2 + (paths.size() + 8) / 9);
        Menu menu = new Menu(p, rows, Text.parse("Where " + e(shorten(song.displayTitle())) + " plays"));
        for (int i = 0; i < paths.size() && i < (rows - 1) * 9; i++) {
            String path = paths.get(i);
            boolean on = module.assigned(path, song.id());
            boolean all = module.allPlaylists().getOrDefault(path, Channel.Playlist.NONE).songs().contains("*");
            Material icon = switch (path) {
                case "lobby" -> Material.GRASS_BLOCK;
                case "waiting" -> Material.CLOCK;
                case "podium" -> Material.GOLD_BLOCK;
                case "games.default" -> Material.NETHER_STAR;
                default -> Material.IRON_SWORD;
            };
            List<String> lore = new ArrayList<>();
            lore.add(on ? "<green>✔ Plays here" + (all ? " <gray>(every song does)" : "") : "<gray>Doesn't play here");
            if (path.equals("games.default")) {
                lore.add("<gray>In every game without songs of its own.");
            }
            lore.add("");
            lore.add("<highlight>» Click to " + (on ? "take it out" : "add it"));
            menu.set(i, Items.item(on ? Material.LIME_DYE : icon, (on ? "<green>" : "<primary>") + label(path), lore, TagResolver.empty()), (who, click) -> {
                String problem = module.assign(path, song.id(), !on);
                if (problem != null) {
                    who.sendMessage(Text.parse("<red>" + e(problem)));
                }
                assign(plugin, module, who, song, backPage);
            });
        }
        menu.set(rows * 9 - 5, Items.item(Material.ARROW, "<primary>Back", List.of("<gray>Saved in music.yml as you click."), TagResolver.empty()),
                (who, click) -> open(plugin, module, who, backPage));
        menu.open(p);
    }

    private static String shorten(String s) {
        return s.length() > 22 ? s.substring(0, 21) + "…" : s;
    }
}
