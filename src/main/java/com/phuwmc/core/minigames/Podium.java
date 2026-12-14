package com.phuwmc.core.minigames;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.Pos;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The results area of a game: after a match, the players still in it are taken there and the
 * first three are stood on its pedestals as figures wearing their skins (1st, 2nd, 3rd).
 * <p>
 * The figures are Minecraft's own mannequins, so nothing else needs installing. They can't be
 * hurt, moved or used, are never saved with the world, and are taken away after the configured
 * time or when the next match of that game shows its own.
 */
final class Podium implements Listener {

    /** Marks a figure as ours, so a leftover one (after a crash) is found and removed. */
    static final String TAG = "phuwmc_podium";

    /**
     * @param enabled     use results areas at all
     * @param staySeconds how long the figures stay (0 = until the next match of that game ends)
     * @param names       the name above each figure: first, second, third. {@code <player>} is the player
     * @param descriptions the small line under each name
     * @param returnSeconds after this long the players who were brought here go on to the hub (0 = they stay)
     * @param winEffects  the winners' win effects (cosmetics) play again once they stand in the results area
     */
    record Settings(boolean enabled, int staySeconds, List<String> names, List<String> descriptions, int returnSeconds,
                    boolean winEffects) {
    }

    /** How long after the players arrive the winners' effects play, in ticks: time for the place to load on their screen. */
    private static final long CELEBRATE_AFTER = 30;

    /**
     * The winners' win effects play again in the results area, where they now stand: for each winner
     * who was brought here, is still around it and hasn't joined another game.
     */
    void celebrateLater(List<UUID> winners, Location results) {
        var cosmetics = plugin.cosmetics();
        if (!m.settings().results().winEffects() || winners.isEmpty() || results == null || results.getWorld() == null
                || cosmetics == null || !cosmetics.isEnabled()) {
            return;
        }
        List<UUID> ids = List.copyOf(winners);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (UUID id : ids) {
                org.bukkit.entity.Player p = plugin.getServer().getPlayer(id);
                if (p == null || m.inAnyGame(id) || !shouldReturn(p.getWorld().equals(results.getWorld()),
                        p.getWorld().equals(results.getWorld()) ? p.getLocation().distance(results) : Double.MAX_VALUE)) {
                    continue;
                }
                cosmetics.celebrate(p);
            }
        }, CELEBRATE_AFTER);
    }

    /** How near the results area someone must still be to be taken on to the hub. */
    private static final double NEAR = 64;

    /**
     * The players brought to a results area go on to the hub after the configured time: those
     * who are still around it and haven't joined another game. Someone who has already walked
     * off is left where they are.
     */
    void returnLater(List<UUID> players, Location results) {
        int seconds = m.settings().results().returnSeconds();
        if (seconds <= 0 || players.isEmpty() || results == null || results.getWorld() == null) {
            return;
        }
        List<UUID> ids = List.copyOf(players);
        atResults.addAll(ids);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (UUID id : ids) {
                org.bukkit.entity.Player p = plugin.getServer().getPlayer(id);
                // Someone who has joined a game since (even one that is over by now) made their own way on.
                if (!atResults.remove(id) || p == null || m.inAnyGame(id) || !shouldReturn(p.getWorld().equals(results.getWorld()),
                        p.getWorld().equals(results.getWorld()) ? p.getLocation().distance(results) : Double.MAX_VALUE)) {
                    continue;
                }
                m.moveBack(p, m.hubFor(p));
                plugin.messages().send(p, "minigames.results-over");
            }
        }, seconds * 20L);
    }

    /** Players brought to a results area who haven't joined anything since. */
    private final java.util.Set<UUID> atResults = new java.util.HashSet<>();

    /** The player has joined a game (or left the server): they are no longer waiting at a results area. */
    void forget(UUID id) {
        atResults.remove(id);
    }

    static boolean shouldReturn(boolean sameWorld, double distance) {
        return sameWorld && distance <= NEAR;
    }

    private final PHUWMCCore plugin;
    private final MinigamesModule m;
    /** game -> the figures standing now */
    private final Map<String, List<UUID>> standing = new HashMap<>();
    private final Map<String, BukkitTask> removals = new HashMap<>();
    /** game -> the chunks its figures stand in, held loaded while they stand. */
    private final Map<String, List<org.bukkit.Chunk>> held = new HashMap<>();

    Podium(PHUWMCCore plugin, MinigamesModule m) {
        this.plugin = plugin;
        this.m = m;
    }

    /** The first three of a finished match: the winner, then whoever lasted longest. */
    static List<UUID> topThree(UUID winner, List<UUID> eliminatedInOrder) {
        List<UUID> out = new ArrayList<>();
        if (winner != null) {
            out.add(winner);
        }
        for (int i = eliminatedInOrder.size() - 1; i >= 0 && out.size() < 3; i--) {
            UUID id = eliminatedInOrder.get(i);
            if (!out.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    /** Where players of this game go after a match, or null when it has no results area (they go to the hub). */
    Location arrival(String game) {
        Settings s = m.settings().results();
        Pos p = m.resultsPlace(game);
        return s.enabled() && p != null ? p.location() : null;
    }

    /** Stands the first three of this match on the game's pedestals. */
    void show(Match match) {
        List<UUID> top = match.podiumOrder() != null ? match.podiumOrder() : topThree(match.winner(), match.eliminatedInOrder());
        show(match.game().id(), top, id -> match.names().get(id), match::profile);
    }

    /**
     * Stands the first three of this order on the pedestals of a game's results area (Party Games
     * has its own, "party"): each as a figure with the player's name and, when known, their skin.
     */
    void show(String game, List<UUID> top, java.util.function.Function<UUID, String> names,
              java.util.function.Function<UUID, PlayerProfile> profiles) {
        Settings s = m.settings().results();
        if (!s.enabled() || m.resultsPlace(game) == null) {
            return;
        }
        clear(game);
        List<UUID> spawned = new ArrayList<>();
        for (int place = 1; place <= 3 && place <= top.size(); place++) {
            Pos pedestal = m.podiumPlace(game, place);
            Location at = pedestal == null ? null : pedestal.location();
            if (at == null) {
                continue;
            }
            UUID id = top.get(place - 1);
            String named = names.apply(id);
            String name = named == null ? "?" : named;
            PlayerProfile profile = profiles.apply(id);
            int index = place - 1;
            try {
                // The figures are placed while the players are still in the arena, so nothing keeps
                // the pedestals' chunks loaded. A figure isn't saved with its chunk: one whose chunk
                // unloads is gone for good (a pedestal across a chunk border from the arrival spot).
                org.bukkit.Chunk chunk = at.getChunk();
                chunk.addPluginChunkTicket(plugin);
                held.computeIfAbsent(game, k -> new ArrayList<>()).add(chunk);
                removeLeftovers(at);
                Mannequin figure = at.getWorld().spawn(at, Mannequin.class, e -> {
                    e.addScoreboardTag(TAG);
                    e.setPersistent(false);
                    e.setInvulnerable(true);
                    e.setImmovable(true);
                    e.setGravity(false);
                    e.setSilent(true);
                    e.setCollidable(false);
                    if (profile != null) {
                        e.setProfile(ResolvableProfile.resolvableProfile(profile));
                    }
                    e.customName(Text.parse(line(s.names(), index, "<white><player>"), Placeholder.unparsed("player", name)));
                    // The name and description are shown by a text display above the figure instead, so
                    // the description is seen from as far as the name (a mannequin's own description
                    // only shows up close).
                    e.setCustomNameVisible(false);
                });
                spawned.add(figure.getUniqueId());
                net.kyori.adventure.text.Component label = Text.parse(line(s.names(), index, "<white><player>"), Placeholder.unparsed("player", name));
                String description = line(s.descriptions(), index, "");
                if (!description.isBlank()) {
                    label = label.append(net.kyori.adventure.text.Component.newline())
                            .append(Text.parse(description, Placeholder.unparsed("player", name)));
                }
                net.kyori.adventure.text.Component text = label;
                org.bukkit.entity.TextDisplay tag = at.getWorld().spawn(at.clone().add(0, 2.05, 0), org.bukkit.entity.TextDisplay.class, t -> {
                    t.addScoreboardTag(TAG);
                    t.setPersistent(false);
                    t.text(text);
                    t.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
                    t.setAlignment(org.bukkit.entity.TextDisplay.TextAlignment.CENTER);
                    t.setViewRange(1.0f);
                });
                spawned.add(tag.getUniqueId());
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[Minigames] The figure for place " + place + " of " + game + " could not be placed: "
                        + e.getMessage());
            }
        }
        if (spawned.isEmpty()) {
            release(game);
            return;
        }
        standing.put(game, spawned);
        if (s.staySeconds() > 0) {
            removals.put(game, plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                removals.remove(game);
                clear(game);
            }, s.staySeconds() * 20L));
        }
    }

    private static String line(List<String> lines, int index, String fallback) {
        return index < lines.size() ? lines.get(index) : fallback;
    }

    /** Takes a game's figures away. */
    void clear(String game) {
        BukkitTask task = removals.remove(game);
        if (task != null) {
            task.cancel();
        }
        List<UUID> ids = standing.remove(game);
        if (ids == null) {
            release(game);
            return;
        }
        for (UUID id : ids) {
            Entity e = plugin.getServer().getEntity(id);
            if (e != null) {
                e.remove();
            }
        }
        release(game);
    }

    /** Lets the pedestals' chunks unload again. */
    private void release(String game) {
        List<org.bukkit.Chunk> chunks = held.remove(game);
        if (chunks == null) {
            return;
        }
        for (org.bukkit.Chunk c : chunks) {
            boolean other = false;
            for (List<org.bukkit.Chunk> list : held.values()) {
                other |= list.contains(c);
            }
            if (!other) {
                c.removePluginChunkTicket(plugin);
            }
        }
    }

    void clearAll() {
        for (String game : new ArrayList<>(standing.keySet())) {
            clear(game);
        }
    }

    /** A figure still standing on this pedestal from before (a crash, a changed setup) goes first. */
    private void removeLeftovers(Location at) {
        World w = at.getWorld();
        for (Entity e : w.getNearbyEntities(at, 1.5, 2.5, 1.5)) {
            if (e.getScoreboardTags().contains(TAG)) {
                e.remove();
            }
        }
    }

    // The figures are for looking at.

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity().getScoreboardTags().contains(TAG)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onUse(PlayerInteractEntityEvent event) {
        if (event.getRightClicked().getScoreboardTags().contains(TAG)) {
            event.setCancelled(true);
        }
    }

    static String placeName(int place) {
        return switch (place) {
            case 1 -> "first";
            case 2 -> "second";
            default -> "third";
        };
    }

    static String key(String game, int place) {
        return game.toLowerCase(Locale.ROOT) + "." + place;
    }
}
