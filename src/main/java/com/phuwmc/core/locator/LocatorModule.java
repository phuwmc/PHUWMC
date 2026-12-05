package com.phuwmc.core.locator;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Locator heads (locator.yml): each player's face on Minecraft's locator bar (1.21.6+) instead
 * of a coloured dot.
 *
 * <p>The bar can only draw pictures from the resource pack, so PHUWMC keeps each player's face
 * (cut from their skin when they join) in data/faces/, and adds them to the served pack as
 * waypoint styles. A face is in the pack from the next restart or /resourcepack reload, so
 * everyone online always has the same pack; a brand-new player shows as a dot until then.
 */
public final class LocatorModule extends Module implements Listener {

    public static final String NS = "phuwmc";

    public record Settings(boolean enabled, long refreshMs, String color, int maxFaces) {
        static Settings from(Cfg c) {
            Long refresh = Durations.parseInterval(c.string("refresh-skins-every"));
            if (refresh == null) {
                c.warn("refresh-skins-every should be a time like 7d. Using 7d.");
                refresh = 7 * Durations.DAY;
            }
            return new Settings(c.bool("enabled"), refresh, c.string("color").trim(), c.integer("max-faces", 1, 100_000));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public LocatorModule(PHUWMCCore plugin) {
        super(plugin, "locator");
        this.file = new ConfigFile(plugin, "locator.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        try {
            Files.createDirectories(faces());
        } catch (IOException e) {
            plugin.getLogger().warning("[Locator] Could not create data/faces: " + e.getMessage());
        }
        var pack = plugin.resourcePack();
        if (pack != null) {
            pack.registerFiles("locator-heads", this::packFiles);
            // Faces collected before this start go into the pack now.
            pack.rebuild(false);
        }
        listen(this);
        plugin.getServer().getOnlinePlayers().forEach(this::applyStyle);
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

    private Path faces() {
        return plugin.getDataFolder().toPath().resolve("data").resolve("faces");
    }

    static String styleId(UUID id) {
        return "face_" + id.toString().replace("-", "");
    }

    static String stylePath(UUID id) {
        return "assets/" + NS + "/waypoint_style/" + styleId(id) + ".json";
    }

    /** Every saved face as a waypoint style and its sprite. */
    Map<String, byte[]> packFiles() {
        Map<String, byte[]> out = new LinkedHashMap<>();
        Settings s = settings;
        if (s == null || !s.enabled()) {
            return out;
        }
        try (Stream<Path> list = Files.list(faces())) {
            list.filter(p -> p.getFileName().toString().endsWith(".png")).limit(s.maxFaces()).forEach(p -> {
                String name = p.getFileName().toString();
                UUID id;
                try {
                    id = UUID.fromString(name.substring(0, name.length() - 4));
                } catch (IllegalArgumentException e) {
                    return;
                }
                try {
                    out.put("assets/" + NS + "/textures/gui/sprites/hud/locator_bar_dot/" + styleId(id) + ".png", Files.readAllBytes(p));
                    out.put(stylePath(id), ("{\"sprites\":[\"" + NS + ":" + styleId(id) + "\"]}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                } catch (IOException e) {
                    plugin.getLogger().warning("[Locator] Could not read " + name + ": " + e.getMessage());
                }
            });
        } catch (IOException e) {
            plugin.getLogger().warning("[Locator] Could not list data/faces: " + e.getMessage());
        }
        return out;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        fetchFace(p);
        // A moment after joining, once the waypoint exists.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && isEnabled()) {
                applyStyle(p);
            }
        }, 20L);
    }

    /** Shows the player's face on everyone's locator bar, if it's in the pack they have. */
    void applyStyle(Player p) {
        Settings s = settings;
        var pack = plugin.resourcePack();
        if (!s.enabled() || pack == null || !pack.served(stylePath(p.getUniqueId()))) {
            return;
        }
        var console = plugin.getServer().getConsoleSender();
        String target = p.getUniqueId().toString();
        boolean ok = plugin.getServer().dispatchCommand(console, "minecraft:waypoint modify " + target + " style set " + NS + ":" + styleId(p.getUniqueId()));
        if (!s.color().isEmpty()) {
            // The bar tints its icons; white leaves the face as it is.
            plugin.getServer().dispatchCommand(console, "minecraft:waypoint modify " + target + " color " + s.color());
        }
        plugin.getLogger().info("[Locator] " + p.getName() + " shows as their face on the locator bar" + (ok ? "." : " (the command failed)."));
    }

    /** Saves the player's face from their skin (off the main thread), when missing or old. */
    private void fetchFace(Player p) {
        Settings s = settings;
        if (!s.enabled()) {
            return;
        }
        Path file = faces().resolve(p.getUniqueId() + ".png");
        try {
            if (Files.exists(file) && System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() < s.refreshMs()) {
                return;
            }
        } catch (IOException ignored) {
            // fetch it again
        }
        var skin = p.getPlayerProfile().getTextures().getSkin();
        if (skin == null) {
            return; // offline-mode or no skin: stays a dot
        }
        String name = p.getName();
        URI uri;
        try {
            uri = skin.toURI();
        } catch (Exception e) {
            return;
        }
        if (!"textures.minecraft.net".equalsIgnoreCase(uri.getHost())) {
            return; // only Mojang's skin server
        }
        http.sendAsync(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()).whenComplete((res, err) -> {
            if (err != null || res.statusCode() != 200) {
                plugin.getLogger().info("[Locator] Could not download " + name + "'s skin" + (err != null ? ": " + err.getMessage() : "."));
                return;
            }
            try {
                boolean isNew = Files.notExists(file);
                Files.write(file, Faces.face(res.body()));
                if (isNew) {
                    plugin.getLogger().info("[Locator] Saved " + name + "'s face. It's on the locator bar from the next restart or /resourcepack reload.");
                }
            } catch (IOException e) {
                plugin.getLogger().info("[Locator] Could not read " + name + "'s skin: " + e.getMessage());
            }
        });
    }
}
