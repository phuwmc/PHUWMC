package com.phuwmc.core.music;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.SoundStop;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The owner's own music (music.yml): .ogg files in plugins/PHUWMC/music/ go into the resource pack
 * PHUWMC serves, and play to each player by where they are: the lobby, a minigame's waiting lobby,
 * or a game. Each player hears their own copy and can switch it off in /menu > Settings.
 */
public final class MusicModule extends Module implements Listener {

    /** The pack's namespace for these sounds, apart from the owner's own sounds.json. */
    public static final String NS = "phuwmc_music";
    public static final List<String> PLACES = List.of("lobby", "waiting", "game", "podium");

    /** @param places the tracks of each place; @param lobbyWorlds lower-case world names, empty = every world */
    public record Settings(float volume, int gapTicks, Map<String, List<String>> places, List<String> lobbyWorlds, boolean silenceVanilla) {

        static Settings from(Cfg c) {
            Map<String, List<String>> places = new HashMap<>();
            for (String place : PLACES) {
                List<String> tracks = new ArrayList<>();
                for (String t : c.lines("places." + place + ".tracks")) {
                    String name = trackName(t);
                    if (name == null) {
                        c.warn("places." + place + ".tracks: \"" + t + "\" is not a track name (small letters, numbers and _ only). Left out.");
                    } else {
                        tracks.add(name);
                    }
                }
                places.put(place, List.copyOf(tracks));
            }
            // A game's own music (places.game.games.<game id>): kept as the place "game:<id>".
            org.bukkit.configuration.ConfigurationSection games = c.section("places.game.games");
            for (String game : games == null ? java.util.Set.<String>of() : games.getKeys(false)) {
                List<String> tracks = new ArrayList<>();
                for (String t : Cfg.linesFrom(games, game)) {
                    String name = trackName(t);
                    if (name == null) {
                        c.warn("places.game.games." + game + ": \"" + t + "\" is not a track name (small letters, numbers and _ only). Left out.");
                    } else {
                        tracks.add(name);
                    }
                }
                places.put("game:" + game.toLowerCase(Locale.ROOT), List.copyOf(tracks));
            }
            List<String> worlds = new ArrayList<>();
            for (String w : c.lines("places.lobby.worlds")) {
                worlds.add(w.toLowerCase(Locale.ROOT));
            }
            return new Settings((float) c.decimal("volume", 0.0, 1.0), (int) Math.round(c.decimal("gap-seconds", 0.0, 600.0) * 20),
                    Map.copyOf(places), List.copyOf(worlds), c.bool("silence-minecraft-music"));
        }
    }

    /** A track's name from what the owner wrote: "Lobby_Theme.ogg" is lobby_theme; null when it can't be a sound's name. */
    static String trackName(String written) {
        String name = written == null ? "" : written.trim().toLowerCase(Locale.ROOT);
        if (name.endsWith(".ogg")) {
            name = name.substring(0, name.length() - 4);
        }
        return name.matches("[a-z0-9_]{1,64}") ? name : null;
    }

    static String oggPath(String track) {
        return "assets/" + NS + "/sounds/" + track + ".ogg";
    }

    /** The pack's sounds.json for these tracks: each one a streamed sound of its own name. */
    static String soundsJson(Iterable<String> tracks) {
        StringBuilder json = new StringBuilder("{");
        boolean first = true;
        for (String t : tracks) {
            json.append(first ? "" : ",").append('"').append(t).append("\":{\"sounds\":[{\"name\":\"").append(NS).append(':').append(t)
                    .append("\",\"stream\":true}]}");
            first = false;
        }
        return json.append('}').toString();
    }

    /** Minecraft's own background music, by the names its sounds.json gives it. */
    static final List<String> VANILLA_MUSIC = List.of("music.game", "music.creative", "music.menu", "music.end", "music.dragon", "music.credits",
            "music.under_water", "music.nether.basalt_deltas", "music.nether.crimson_forest", "music.nether.nether_wastes",
            "music.nether.soul_sand_valley", "music.nether.warped_forest", "music.overworld.badlands", "music.overworld.bamboo_jungle",
            "music.overworld.cherry_grove", "music.overworld.deep_dark", "music.overworld.desert", "music.overworld.dripstone_caves",
            "music.overworld.flower_forest", "music.overworld.forest", "music.overworld.frozen_peaks", "music.overworld.grove",
            "music.overworld.jagged_peaks", "music.overworld.jungle", "music.overworld.lush_caves", "music.overworld.meadow",
            "music.overworld.old_growth_taiga", "music.overworld.snowy_slopes", "music.overworld.sparse_jungle",
            "music.overworld.stony_peaks", "music.overworld.swamp");

    /** A sounds.json for the "minecraft" namespace that leaves each of Minecraft's music events with nothing to play. */
    static String silenceJson() {
        StringBuilder json = new StringBuilder("{");
        for (int i = 0; i < VANILLA_MUSIC.size(); i++) {
            json.append(i == 0 ? "" : ",").append('"').append(VANILLA_MUSIC.get(i)).append("\":{\"replace\":true,\"sounds\":[]}");
        }
        return json.append('}').toString();
    }

    /** What a player is hearing: the place it belongs to, which of its tracks, and the tick it ends. */
    private record Playing(String place, int index, Key key, long endsAt) {
    }

    private final ConfigFile file;
    private final NamespacedKey offKey;
    private volatile Settings settings;
    /** Every .ogg in the music folder: its name and how long it plays, in ticks. */
    private volatile Map<String, Integer> lengths = Map.of();
    private final Map<UUID, Playing> playing = new HashMap<>();
    private boolean registered;

    public MusicModule(PHUWMCCore plugin) {
        super(plugin, "music");
        this.file = new ConfigFile(plugin, "music.yml");
        this.offKey = new NamespacedKey(plugin, "music_off");
    }

    private File folder() {
        return new File(plugin.getDataFolder(), "music");
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult r = load();
        if (settings == null) {
            settings = file.loadBundled(Settings::from);
        }
        listen(this);
        repeat(this::tick, 40, 10);
        plugin.toggles().register("music", p -> !off(p), (p, on) -> {
            if (on) {
                p.getPersistentDataContainer().remove(offKey);
            } else {
                p.getPersistentDataContainer().set(offKey, PersistentDataType.BYTE, (byte) 1);
                stop(p);
            }
        });
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult r = load();
        // Changed tracks start from the top.
        for (Player p : Bukkit.getOnlinePlayers()) {
            stop(p);
        }
        return r;
    }

    @Override
    protected void onDisable() {
        plugin.toggles().unregister("music");
        for (Player p : Bukkit.getOnlinePlayers()) {
            stop(p);
        }
        playing.clear();
    }

    private ReloadResult load() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() != null) {
            settings = loaded.value();
        }
        File dir = folder();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            plugin.getLogger().warning("[Music] Could not create the music folder.");
        }
        Map<String, Integer> found = new TreeMap<>();
        boolean warned = false;
        File[] files = dir.listFiles();
        for (File f : files == null ? new File[0] : files) {
            String n = f.getName();
            if (!f.isFile() || n.startsWith(".")) {
                continue;
            }
            String track = n.toLowerCase(Locale.ROOT).endsWith(".ogg") ? trackName(n) : null;
            if (track == null) {
                warned = true;
                plugin.getLogger().warning("[Music] music/" + n + " is left out: " + (n.toLowerCase(Locale.ROOT).endsWith(".ogg")
                        ? "name it with small letters, numbers and _ only (lobby_theme.ogg)."
                        : "Minecraft only plays .ogg files. Convert it to .ogg (Ogg Vorbis) first."));
                continue;
            }
            try {
                double seconds = OggLength.seconds(Files.readAllBytes(f.toPath()));
                if (seconds <= 0) {
                    warned = true;
                    plugin.getLogger().warning("[Music] music/" + n + " doesn't look like an Ogg Vorbis file (a renamed mp3?). Left out.");
                    continue;
                }
                found.put(track, (int) Math.ceil(seconds * 20));
            } catch (IOException e) {
                warned = true;
                plugin.getLogger().warning("[Music] Could not read music/" + n + ": " + e.getMessage());
            }
        }
        lengths = Map.copyOf(found);
        Settings s = settings;
        if (s != null) {
            for (String place : new TreeMap<>(s.places()).keySet()) {
                for (String t : s.places().getOrDefault(place, List.of())) {
                    if (!found.containsKey(t)) {
                        warned = true;
                        plugin.getLogger().warning("[Music] music.yml places." + place + ": there is no music/" + t + ".ogg. It is skipped.");
                    }
                }
            }
        }
        var pack = plugin.resourcePack();
        if (pack != null) {
            if (!registered) {
                pack.registerFiles("music", this::packFiles);
                registered = true;
            }
            // New or changed tracks go into the pack now; players get it at their next join or on /resourcepack reload.
            pack.rebuild(false);
        }
        plugin.getLogger().info("[Music] " + found.size() + " track(s) in the music folder.");
        return loaded.value() == null ? ReloadResult.FAILED : warned ? ReloadResult.WARNINGS : loaded.result();
    }

    /** Every track in the folder, and the sounds.json that names them. */
    Map<String, byte[]> packFiles() {
        Map<String, byte[]> out = new LinkedHashMap<>();
        List<String> tracks = new ArrayList<>();
        for (String track : lengths.keySet()) {
            try {
                out.put(oggPath(track), Files.readAllBytes(new File(folder(), track + ".ogg").toPath()));
                tracks.add(track);
            } catch (IOException e) {
                // A file named with capital letters is found by its own name.
                File[] files = folder().listFiles((d, n) -> track.equals(trackName(n)) && n.toLowerCase(Locale.ROOT).endsWith(".ogg"));
                try {
                    if (files != null && files.length > 0) {
                        out.put(oggPath(track), Files.readAllBytes(files[0].toPath()));
                        tracks.add(track);
                    }
                } catch (IOException again) {
                    plugin.getLogger().warning("[Music] Could not read music/" + track + ".ogg: " + again.getMessage());
                }
            }
        }
        if (!tracks.isEmpty()) {
            out.put("assets/" + NS + "/sounds.json", soundsJson(tracks).getBytes(StandardCharsets.UTF_8));
            // Minecraft's own music would play over these: while the server's pack is on, it has nothing to play.
            Settings s = settings;
            if (s != null && s.silenceVanilla() && s.places().values().stream().anyMatch(l -> !l.isEmpty())) {
                out.put("assets/minecraft/sounds.json", silenceJson().getBytes(StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    private boolean off(Player p) {
        return p.getPersistentDataContainer().has(offKey, PersistentDataType.BYTE);
    }

    /** Where this player is, for music: game, waiting, lobby, or null (a lobby world the owner didn't list). */
    private String placeOf(Player p, Settings s) {
        var games = plugin.minigames();
        String in = games == null || !games.isEnabled() ? null : games.musicPlace(p);
        if ("game".equals(in)) {
            // The game's own music if it has some; every other game plays places.game.tracks.
            String own = "game:" + games.musicGame(p);
            return s.places().getOrDefault(own, List.of()).isEmpty() ? in : own;
        }
        if (in != null) {
            return in;
        }
        return s.lobbyWorlds().isEmpty() || s.lobbyWorlds().contains(p.getWorld().getName().toLowerCase(Locale.ROOT)) ? "lobby" : null;
    }

    private void tick() {
        Settings s = settings;
        var pack = plugin.resourcePack();
        if (s == null) {
            return;
        }
        long now = Bukkit.getCurrentTick();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Playing was = playing.get(p.getUniqueId());
            String place = off(p) || pack == null || !pack.isEnabled() || !pack.hasLoaded(p) ? null : placeOf(p, s);
            List<String> tracks = place == null ? List.of() : s.places().getOrDefault(place, List.of());
            if (tracks.isEmpty()) {
                if (was != null) {
                    stop(p);
                }
                continue;
            }
            if (was != null && was.place().equals(place) && now < was.endsAt()) {
                continue;
            }
            int index = was != null && was.place().equals(place) ? was.index() + 1 : 0;
            if (was != null) {
                stop(p);
            }
            // The next track the pack really has; none = silence here.
            for (int tried = 0; tried < tracks.size(); tried++) {
                String track = tracks.get((index + tried) % tracks.size());
                Integer length = lengths.get(track);
                if (length != null && pack.served(oggPath(track))) {
                    Key key = Key.key(NS, track);
                    p.playSound(Sound.sound(key, Sound.Source.MUSIC, s.volume(), 1f), Sound.Emitter.self());
                    playing.put(p.getUniqueId(), new Playing(place, (index + tried) % tracks.size(), key, now + length + s.gapTicks()));
                    break;
                }
            }
        }
    }

    private void stop(Player p) {
        Playing was = playing.remove(p.getUniqueId());
        if (was != null) {
            p.stopSound(SoundStop.named(was.key()));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        playing.remove(event.getPlayer().getUniqueId());
    }

    /** A pack that has just loaded stopped every sound on that player's side: their track starts again. */
    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent event) {
        if (event.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) {
            playing.remove(event.getPlayer().getUniqueId());
        }
    }
}
