package com.phuwmc.core.casino;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A casino winner's moment: they float up, glowing through the colours of the rainbow, while
 * fireworks of particles shoot into the sky, all for 3 seconds and seen by everyone around.
 * <p>
 * Minecraft draws a glow in the colour of the scoreboard team the player is in (on the
 * viewer's scoreboard), so the winner is moved through coloured teams on every scoreboard,
 * then put back in the team that hides Minecraft's own name tag.
 */
final class Celebration {

    static final int TICKS = 60;
    private static final String TEAM = "phuwmc_rainbow_";
    private static final List<NamedTextColor> RAINBOW = List.of(NamedTextColor.RED, NamedTextColor.GOLD, NamedTextColor.YELLOW,
            NamedTextColor.GREEN, NamedTextColor.AQUA, NamedTextColor.BLUE, NamedTextColor.LIGHT_PURPLE);
    private static final Color[] DUST = {Color.RED, Color.ORANGE, Color.YELLOW, Color.LIME, Color.AQUA, Color.BLUE, Color.FUCHSIA};
    private static final Set<java.util.UUID> RUNNING = new HashSet<>();

    private Celebration() {
    }

    static void play(Plugin plugin, Player p) {
        if (!RUNNING.add(p.getUniqueId())) {
            return;
        }
        p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, TICKS, 0, false, false, true));
        p.setGlowing(true);
        World w = p.getWorld();
        w.playSound(p.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 2f, 1f);
        new BukkitRunnable() {
            int t;

            @Override
            public void run() {
                if (!p.isOnline() || t >= TICKS) {
                    stop(p);
                    cancel();
                    return;
                }
                if (t % 3 == 0) {
                    color(p, (t / 3) % RAINBOW.size());
                }
                Location at = p.getLocation().add(0, 1, 0);
                ThreadLocalRandom r = ThreadLocalRandom.current();
                // Streams shooting up into the sky (count 0 = the offsets are the direction).
                for (int i = 0; i < 3; i++) {
                    double dx = r.nextDouble(-0.25, 0.25), dz = r.nextDouble(-0.25, 0.25);
                    Location from = at.clone().add(r.nextDouble(-0.8, 0.8), r.nextDouble(-0.5, 0.5), r.nextDouble(-0.8, 0.8));
                    w.spawnParticle(Particle.FIREWORK, from, 0, dx, 1, dz, 0.6);
                    w.spawnParticle(Particle.END_ROD, from, 0, dx, 1, dz, 0.45);
                }
                w.spawnParticle(Particle.TOTEM_OF_UNDYING, at, 6, 0.6, 0.6, 0.6, 0.5);
                w.spawnParticle(Particle.DUST, at, 8, 0.7, 0.9, 0.7, 0, new Particle.DustOptions(DUST[(t / 2) % DUST.length], 1.4f));
                if (t % 4 == 0) {
                    w.spawnParticle(Particle.NOTE, at.clone().add(0, 1.2, 0), 3, 0.6, 0.3, 0.6, 1);
                    w.spawnParticle(Particle.HAPPY_VILLAGER, at, 6, 0.7, 0.8, 0.7, 0);
                }
                if (t % 15 == 0) {
                    w.spawnParticle(Particle.FIREWORK, at.clone().add(0, 3, 0), 40, 0.2, 0.2, 0.2, 0.25);
                    w.playSound(at, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.6f, 1f + r.nextFloat() * 0.4f);
                }
                t++;
            }
        }.runTaskTimer(plugin, 0, 1);
    }

    private static Set<Scoreboard> boards() {
        Set<Scoreboard> boards = new HashSet<>();
        boards.add(Bukkit.getScoreboardManager().getMainScoreboard());
        for (Player o : Bukkit.getOnlinePlayers()) {
            boards.add(o.getScoreboard());
        }
        return boards;
    }

    private static void color(Player p, int index) {
        String name = p.getName();
        for (Scoreboard board : boards()) {
            Team team = board.getTeam(TEAM + index);
            if (team == null) {
                team = board.registerNewTeam(TEAM + index);
                team.color(RAINBOW.get(index));
                team.setAllowFriendlyFire(true);
                team.setCanSeeFriendlyInvisibles(false);
            }
            Team names = board.getTeam(com.phuwmc.core.nametags.NametagModule.TEAM);
            team.setOption(Team.Option.NAME_TAG_VISIBILITY, names == null ? Team.OptionStatus.ALWAYS : names.getOption(Team.Option.NAME_TAG_VISIBILITY));
            Team current = board.getEntryTeam(name);
            if (current != null && !current.equals(team) && (current.getName().startsWith(TEAM)
                    || current.getName().equals(com.phuwmc.core.nametags.NametagModule.TEAM))) {
                current.removeEntry(name);
            }
            if (board.getEntryTeam(name) == null) {
                team.addEntry(name);
            }
        }
    }

    private static void stop(Player p) {
        RUNNING.remove(p.getUniqueId());
        if (!p.isOnline()) {
            return;
        }
        p.setGlowing(false);
        String name = p.getName();
        for (Scoreboard board : boards()) {
            Team current = board.getEntryTeam(name);
            if (current != null && current.getName().startsWith(TEAM)) {
                current.removeEntry(name);
                Team names = board.getTeam(com.phuwmc.core.nametags.NametagModule.TEAM);
                if (names != null) {
                    names.addEntry(name);
                }
            }
        }
    }
}
