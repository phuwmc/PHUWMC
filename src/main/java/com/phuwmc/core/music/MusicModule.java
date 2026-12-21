package com.phuwmc.core.music;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.spawn.SpawnStore;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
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
import java.util.UUID;

/**
 * Note Block Studio music (music.yml, plugins/PHUWMC/music/*.nbs). Songs play to players as
 * Minecraft's own note block sounds, so no resource pack is needed.
 *
 * Each player hears the music of where they are: a minigame's match (that game's songs, or every
 * game's), its waiting lobby, the results podium, a WorldGuard region, a world with its own songs, or
 * the lobby. Everyone in one place hears one shared {@link Channel}, in step; a match has its own.
 * One task runs every server tick for all of it. Players switch music off and set its loudness for
 * themselves (/music off, /music volume, /settings); Minecraft's "Jukebox/Note Blocks" slider applies too.
 */
public final class MusicModule extends Module implements Listener {

    public static final String ADMIN = "phuwmc.music.admin";
    /** The places with their own songs in music.yml, apart from games, worlds and regions. */
    public static final List<String> PLACES = List.of("lobby", "waiting", "podium");
    public static final List<Integer> VOLUMES = List.of(100, 75, 50, 25);

    public record Settings(float volume, boolean stereo, int gapTicks, Map<String, Channel.Playlist> places,
                           Channel.Playlist gameDefault, Map<String, Channel.Playlist> games,
                           Map<String, Channel.Playlist> worlds, Map<String, Channel.Playlist> regions, List<String> lobbyWorlds,
                           boolean startOn) {

        static Settings from(Cfg c) {
            Map<String, Channel.Playlist> places = new HashMap<>();
            for (String place : PLACES) {
                places.put(place, playlist(c, place));
            }
            List<String> lobbyWorlds = new ArrayList<>();
            for (String w : c.lines("lobby.worlds")) {
                lobbyWorlds.add(w.toLowerCase(Locale.ROOT));
            }
            Map<String, Channel.Playlist> games = named(c, "games");
            Channel.Playlist gameDefault = games.getOrDefault("default", Channel.Playlist.NONE);
            games.remove("default");
            return new Settings((float) c.decimal("volume", 0.0, 1.0), c.bool("stereo"), (int) Math.round(c.decimal("gap-seconds", 0.0, 60.0) * 20),
                    Map.copyOf(places), gameDefault, Map.copyOf(games), Map.copyOf(named(c, "worlds")), Map.copyOf(named(c, "regions")),
                    List.copyOf(lobbyWorlds), c.bool("players-start-with-music-on"));
        }

        /** A playlist: a section {songs, order}, or just a list of songs (shuffled). */
        static Channel.Playlist playlist(Cfg c, String path) {
            YamlConfiguration user = c.user();
            ConfigurationSection s = user.isConfigurationSection(path) ? user.getConfigurationSection(path)
                    : user.isList(path) ? null : c.bundledSection(path);
            List<String> songs;
            String order = "shuffle";
            if (s != null) {
                songs = Cfg.linesFrom(s, "songs");
                order = s.getString("order", "shuffle").trim().toLowerCase(Locale.ROOT);
            } else {
                songs = Cfg.linesFrom(user, path);
            }
            if (!order.equals("shuffle") && !order.equals("in-order")) {
                c.warn(path + ".order should be shuffle or in-order. Using shuffle.");
                order = "shuffle";
            }
            List<String> ids = new ArrayList<>();
            for (String song : songs == null ? List.<String>of() : songs) {
                ids.add(song.trim().equals("*") ? "*" : MusicLibrary.idOf(song));
            }
            return new Channel.Playlist(List.copyOf(ids), order.equals("shuffle"));
        }

        private static Map<String, Channel.Playlist> named(Cfg c, String path) {
            Map<String, Channel.Playlist> out = new LinkedHashMap<>();
            ConfigurationSection s = c.user().isConfigurationSection(path) ? c.user().getConfigurationSection(path) : c.bundledSection(path);
            if (s != null) {
                for (String name : s.getKeys(false)) {
                    out.put(name.toLowerCase(Locale.ROOT), playlist(c, path + "." + name));
                }
            }
            return out;
        }
    }

    private final ConfigFile file;
    private final MusicLibrary library = new MusicLibrary();
    private final NamespacedKey offKey, choiceKey, volumeKey;
    private volatile Settings settings;
    // Concurrent: placeholders (%music_song%) may be read off the main thread.
    private final Map<String, Channel> channels = new java.util.concurrent.ConcurrentHashMap<>();
    /** Each player's channel, worked out every half second. */
    private final Map<UUID, String> listening = new java.util.concurrent.ConcurrentHashMap<>();
    /** Songs an admin is trying out by themselves (/music preview). */
    private final Map<UUID, Channel> previews = new java.util.concurrent.ConcurrentHashMap<>();
    private int tick;

    public MusicModule(PHUWMCCore plugin) {
        super(plugin, "music");
        this.file = new ConfigFile(plugin, "music.yml");
        this.offKey = new NamespacedKey(plugin, "music_off");
        this.choiceKey = new NamespacedKey(plugin, "music_choice");
        this.volumeKey = new NamespacedKey(plugin, "music_volume");
    }

    public File folder() {
        return new File(plugin.getDataFolder(), "music");
    }

    @Override
    protected ReloadResult onEnable() {
        retireOldFile();
        ReloadResult r = load();
        listen(this);
        repeat(this::tick, 1, 1);
        plugin.toggles().register("music", this::on, (p, on) -> setOn(p, on));
        plugin.placeholders().register("music_song", p -> {
            Channel c = heard(p);
            NbsSong song = c == null ? null : c.song;
            return song == null ? "" : song.displayTitle();
        });
        plugin.placeholders().register("music_author", p -> {
            Channel c = heard(p);
            NbsSong song = c == null ? null : c.song;
            return song == null ? "" : song.displayAuthor();
        });
        plugin.placeholders().register("music_volume", p -> p == null ? "" : volume(p) + "%");
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        return load();
    }

    @Override
    protected void onDisable() {
        plugin.toggles().unregister("music");
        plugin.placeholders().unregister("music_song");
        plugin.placeholders().unregister("music_author");
        plugin.placeholders().unregister("music_volume");
        channels.clear();
        listening.clear();
        previews.clear();
    }

    /** music.yml from 2.x (its own .ogg tracks in the resource pack) is kept as music-old.yml, and a new one written. */
    private void retireOldFile() {
        File f = file.file();
        try {
            if (f.isFile()) {
                String text = Files.readString(f.toPath(), StandardCharsets.UTF_8);
                if (text.contains("silence-minecraft-music") || text.contains("tracks:")) {
                    File old = new File(f.getParentFile(), "music-old.yml");
                    Files.move(f.toPath(), old.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    plugin.getLogger().info("[Music] music.yml was from the old .ogg music (before 3.0). Kept as music-old.yml; a new music.yml for .nbs songs is written.");
                }
            }
        } catch (IOException e) {
            plugin.getLogger().warning("[Music] Could not check the old music.yml: " + e.getMessage());
        }
    }

    private ReloadResult load() {
        File dir = folder();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            plugin.getLogger().warning("[Music] Could not make the folder " + dir.getPath());
        }
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : settings != null ? settings : file.loadBundled(Settings::from);
        library.load(dir);
        for (MusicLibrary.Problem p : library.problems()) {
            plugin.getLogger().warning("[Music] " + p.file() + " can't be played: " + p.reason());
        }
        for (Map.Entry<String, Channel.Playlist> e : allPlaylists().entrySet()) {
            for (String id : e.getValue().songs()) {
                if (!id.equals("*") && library.get(id) == null) {
                    plugin.getLogger().warning("[Music] music.yml " + e.getKey() + " lists \"" + id + "\", but there is no " + id
                            + ".nbs in plugins/PHUWMC/music/. Songs: " + String.join(", ", library.songs().keySet()));
                }
            }
        }
        // Channels pick up their new song lists; the song playing carries on if it is still listed.
        for (Channel c : channels.values()) {
            c.playlist(playlistFor(c.key));
        }
        plugin.getLogger().info("[Music] " + library.songs().size() + " song(s) in plugins/PHUWMC/music/"
                + (library.problems().isEmpty() ? "" : ", " + library.problems().size() + " could not be read") + ".");
        return library.problems().isEmpty() ? loaded.result() : ReloadResult.WARNINGS;
    }

    /** Every playlist by its path in music.yml. */
    Map<String, Channel.Playlist> allPlaylists() {
        Settings s = settings;
        Map<String, Channel.Playlist> all = new LinkedHashMap<>();
        for (String place : PLACES) {
            all.put(place, s.places().get(place));
        }
        all.put("games.default", s.gameDefault());
        s.games().forEach((k, v) -> all.put("games." + k, v));
        s.worlds().forEach((k, v) -> all.put("worlds." + k, v));
        s.regions().forEach((k, v) -> all.put("regions." + k, v));
        return all;
    }

    // ---- Where each player is -----------------------------------------------------------------

    /** The channel key for where this player is, or null for no music. */
    String placeOf(Player p) {
        Settings s = settings;
        MinigamesModule games = plugin.minigames();
        if (games != null && games.isEnabled()) {
            String place = games.musicPlace(p);
            if (place != null) {
                return switch (place) {
                    case "game" -> {
                        String game = games.musicGame(p);
                        Channel.Playlist own = s.games().get(game);
                        boolean hasOwn = own != null && !own.empty();
                        yield hasOwn || !s.gameDefault().empty() ? "match:" + (hasOwn ? game : "default") + ":" + games.musicMatch(p) : null;
                    }
                    case "waiting", "podium" -> s.places().get(place).empty() ? null : place;
                    default -> null;
                };
            }
        }
        if (!s.regions().isEmpty()) {
            for (String region : com.phuwmc.core.integrations.WorldGuardBridge.regionsAt(p.getLocation())) {
                Channel.Playlist pl = s.regions().get(region.toLowerCase(Locale.ROOT));
                if (pl != null) {
                    return pl.empty() ? null : "region:" + region.toLowerCase(Locale.ROOT);
                }
            }
        }
        String world = p.getWorld().getName().toLowerCase(Locale.ROOT);
        Channel.Playlist own = s.worlds().get(world);
        if (own != null) {
            return own.empty() ? null : "world:" + world;
        }
        if (s.places().get("lobby").empty()) {
            return null;
        }
        if (s.lobbyWorlds().isEmpty()) {
            var spawn = plugin.spawn();
            SpawnStore.Point main = spawn == null || spawn.store() == null ? null : spawn.store().get(SpawnStore.MAIN);
            String mainWorld = main == null ? null : main.world();
            return mainWorld == null || mainWorld.equalsIgnoreCase(world) ? "lobby" : null;
        }
        return s.lobbyWorlds().contains(world) ? "lobby" : null;
    }

    /** The songs a channel plays, with "*" turned into every song in the folder. */
    Channel.Playlist playlistFor(String key) {
        Settings s = settings;
        Channel.Playlist pl;
        if (key.startsWith("match:")) {
            String game = key.split(":", 3)[1];
            pl = game.equals("default") ? s.gameDefault() : s.games().getOrDefault(game, s.gameDefault());
        } else if (key.startsWith("region:")) {
            pl = s.regions().getOrDefault(key.substring(7), Channel.Playlist.NONE);
        } else if (key.startsWith("world:")) {
            pl = s.worlds().getOrDefault(key.substring(6), Channel.Playlist.NONE);
        } else {
            pl = s.places().getOrDefault(key, Channel.Playlist.NONE);
        }
        if (!pl.songs().contains("*")) {
            return pl;
        }
        List<String> all = new ArrayList<>();
        for (String id : pl.songs()) {
            if (id.equals("*")) {
                library.songs().keySet().stream().filter(x -> !all.contains(x)).forEach(all::add);
            } else if (!all.contains(id)) {
                all.add(id);
            }
        }
        return new Channel.Playlist(List.copyOf(all), pl.shuffle());
    }

    // ---- Playing ------------------------------------------------------------------------------

    private void tick() {
        Settings s = settings;
        if (s == null) {
            return;
        }
        tick++;
        var online = plugin.getServer().getOnlinePlayers();
        if (tick % 10 == 1) {
            listening.keySet().retainAll(online.stream().map(Player::getUniqueId).toList());
            for (Player p : online) {
                String key = on(p) && volume(p) > 0 ? placeOf(p) : null;
                if (key == null) {
                    listening.remove(p.getUniqueId());
                } else {
                    listening.put(p.getUniqueId(), key);
                    channels.computeIfAbsent(key, k -> new Channel(k, playlistFor(k)));
                }
            }
        }
        Map<String, List<Player>> groups = new HashMap<>();
        for (Player p : online) {
            if (previews.containsKey(p.getUniqueId())) {
                continue;
            }
            String key = listening.get(p.getUniqueId());
            if (key != null) {
                groups.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
            }
        }
        List<Channel.Note> notes = new ArrayList<>();
        var it = channels.values().iterator();
        while (it.hasNext()) {
            Channel c = it.next();
            List<Player> who = groups.getOrDefault(c.key, List.of());
            // A match's music lives as long as its match: gone a little while after its last listener.
            c.idle = who.isEmpty() ? c.idle + 1 : 0;
            if (c.key.startsWith("match:") && c.idle > 200) {
                it.remove();
                continue;
            }
            notes.clear();
            c.tick(library, s.gapTicks(), notes);
            if (!who.isEmpty() && !notes.isEmpty()) {
                for (Player p : who) {
                    play(p, notes, s);
                }
            }
        }
        var pit = previews.entrySet().iterator();
        while (pit.hasNext()) {
            var e = pit.next();
            Player p = plugin.getServer().getPlayer(e.getKey());
            Channel c = e.getValue();
            if (p == null || (c.song == null && !c.paused)) {
                pit.remove();
                continue;
            }
            notes.clear();
            c.tick(library, 0, notes);
            if (c.song == null) {
                c.stopped = true; // one play-through only
            }
            play(p, notes, s);
        }
    }

    private void play(Player p, List<Channel.Note> notes, Settings s) {
        float personal = volume(p) / 100f;
        if (personal <= 0 || notes.isEmpty()) {
            return;
        }
        Location ear = p.getEyeLocation();
        double yaw = Math.toRadians(ear.getYaw());
        double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
        for (Channel.Note n : notes) {
            float vol = n.volume() * s.volume() * personal;
            if (vol <= 0.001f) {
                continue;
            }
            Location at = ear;
            if (s.stereo() && n.pan() != 0) {
                // Panned notes come from a little to the left or right of the player's head.
                at = ear.clone().add(rx * n.pan() * 2, 0, rz * n.pan() * 2);
            }
            p.playSound(at, n.sound(), SoundCategory.RECORDS, vol, n.pitch());
        }
    }

    // ---- Players' own settings ----------------------------------------------------------------

    /**
     * Whether this player hears music: their own choice (/music on|off, /settings) if they made one,
     * else music.yml's players-start-with-music-on. (An older "off" kept from before still counts.)
     */
    public boolean on(Player p) {
        var pdc = p.getPersistentDataContainer();
        Byte choice = pdc.get(choiceKey, PersistentDataType.BYTE);
        if (choice != null) {
            return choice != 0;
        }
        if (pdc.has(offKey, PersistentDataType.BYTE)) {
            return false;
        }
        return settings == null || settings.startOn();
    }

    public void setOn(Player p, boolean on) {
        var pdc = p.getPersistentDataContainer();
        pdc.remove(offKey);
        pdc.set(choiceKey, PersistentDataType.BYTE, (byte) (on ? 1 : 0));
        if (!on) {
            listening.remove(p.getUniqueId());
        }
    }

    /** The player's music loudness, 0..100 (100 unless they changed it). */
    public int volume(Player p) {
        Integer v = p.getPersistentDataContainer().get(volumeKey, PersistentDataType.INTEGER);
        return v == null ? 100 : Math.max(0, Math.min(100, v));
    }

    public void setVolume(Player p, int volume) {
        int v = Math.max(0, Math.min(100, volume));
        if (v == 100) {
            p.getPersistentDataContainer().remove(volumeKey);
        } else {
            p.getPersistentDataContainer().set(volumeKey, PersistentDataType.INTEGER, v);
        }
    }

    /** The next step of 100 / 75 / 50 / 25 (the settings menu's button). */
    public int cycleVolume(Player p) {
        int now = volume(p), next = VOLUMES.getFirst();
        for (int i = 0; i < VOLUMES.size(); i++) {
            if (now >= VOLUMES.get(i)) {
                next = VOLUMES.get((i + 1) % VOLUMES.size());
                break;
            }
        }
        setVolume(p, next);
        return next;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        listening.remove(event.getPlayer().getUniqueId());
        previews.remove(event.getPlayer().getUniqueId());
    }

    // ---- For /music and its menu -------------------------------------------------------------

    public MusicLibrary library() {
        return library;
    }

    public Settings settings() {
        return settings;
    }

    /** The channel this player hears now, without starting one (safe from any thread). */
    private Channel heard(Player p) {
        if (p == null) {
            return null;
        }
        Channel preview = previews.get(p.getUniqueId());
        String key = listening.get(p.getUniqueId());
        return preview != null ? preview : key == null ? null : channels.get(key);
    }

    /** The channel this player hears now (their preview first), or null. */
    Channel channelOf(Player p) {
        if (p == null) {
            return null;
        }
        Channel preview = previews.get(p.getUniqueId());
        if (preview != null) {
            return preview;
        }
        String key = listening.get(p.getUniqueId());
        if (key == null && on(p)) {
            key = placeOf(p);
            if (key != null) {
                listening.put(p.getUniqueId(), key);
            }
        }
        return key == null ? null : channels.computeIfAbsent(key, k -> new Channel(k, playlistFor(k)));
    }

    /** A song for just this player, once (an admin trying it out). */
    void preview(Player p, NbsSong song) {
        Channel c = new Channel("preview:" + p.getUniqueId(), Channel.Playlist.NONE);
        c.play(song);
        previews.put(p.getUniqueId(), c);
    }

    boolean stopPreview(Player p) {
        return previews.remove(p.getUniqueId()) != null;
    }

    /** The place names a song can be given to in the menu: the places, every game, and "games.default". */
    List<String> assignable() {
        List<String> out = new ArrayList<>(PLACES);
        out.add("games.default");
        MinigamesModule games = plugin.minigames();
        if (games != null && games.isEnabled()) {
            games.registry().all().stream().map(g -> "games." + g.id().toLowerCase(Locale.ROOT)).sorted().forEach(out::add);
        }
        return out;
    }

    /** True when the playlist at this path names the song (or plays every song). */
    boolean assigned(String path, String song) {
        Channel.Playlist pl = allPlaylists().get(path);
        return pl != null && (pl.songs().contains(song) || pl.songs().contains("*"));
    }

    /**
     * Adds a song to a playlist in music.yml, or takes it out, and reloads. A playlist that played
     * every song ("*") becomes the list of every song but this one when it is taken out.
     * @return null when done, otherwise why not
     */
    String assign(String path, String song, boolean add) {
        File f = file.file();
        try {
            YamlConfiguration y = file.loadUser();
            Channel.Playlist pl = allPlaylists().getOrDefault(path, Channel.Playlist.NONE);
            List<String> songs = new ArrayList<>(pl.songs());
            if (add) {
                if (!songs.contains(song) && !songs.contains("*")) {
                    songs.add(song);
                }
            } else {
                if (songs.remove("*")) {
                    library.songs().keySet().stream().filter(x -> !songs.contains(x)).forEach(songs::add);
                }
                songs.remove(song);
            }
            if (y.isList(path)) {
                y.set(path, null);
            }
            y.set(path + ".songs", songs);
            if (!y.isString(path + ".order")) {
                y.set(path + ".order", pl.shuffle() ? "shuffle" : "in-order");
            }
            com.phuwmc.core.core.AsyncWriter.atomicWrite(f.toPath(), y.saveToString());
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException e) {
            return "music.yml could not be changed: " + e.getMessage();
        }
        load();
        return null;
    }

    Map<String, Channel> channels() {
        return channels;
    }
}
