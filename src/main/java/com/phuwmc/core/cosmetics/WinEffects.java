package com.phuwmc.core.cosmetics;

import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/** The win effects: each plays where the winner stands, for everyone around to see. */
final class WinEffects {

    private static final Color[] BRIGHT = {Color.fromRGB(0xF7C948), Color.fromRGB(0xFF6B78), Color.fromRGB(0x5FDCF5),
            Color.fromRGB(0x7DDB4B), Color.fromRGB(0xC86BD6), Color.WHITE};

    private final JavaPlugin plugin;
    /** Marks PHUWMC's fireworks, so their bang hurts nobody. */
    final NamespacedKey harmless;

    WinEffects(JavaPlugin plugin) {
        this.plugin = plugin;
        this.harmless = new NamespacedKey(plugin, "cosmetic_firework");
    }

    void play(Player p, String effect) {
        Location at = p.getLocation();
        World w = at.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (effect) {
            case "lightning" -> later(3, 12, i -> w.strikeLightningEffect(at.clone().add(r.nextDouble(-2.5, 2.5), 0, r.nextDouble(-2.5, 2.5))));
            case "firework-show" -> later(10, 5, i -> {
                double a = i * Math.PI * 2 / 10;
                firework(at.clone().add(Math.cos(a) * 3, 0, Math.sin(a) * 3), i % 3 == 0 ? FireworkEffect.Type.BALL_LARGE : FireworkEffect.Type.BURST, 1);
            });
            case "totem" -> {
                w.spawnParticle(Particle.TOTEM_OF_UNDYING, at.clone().add(0, 1, 0), 120, 0.5, 0.9, 0.5, 0.6);
                w.playSound(at, Sound.ITEM_TOTEM_USE, 1f, 1f);
            }
            case "helix" -> helix(at);
            case "dragon" -> dragon(at);
            default -> later(3, 8, i -> firework(at.clone().add(r.nextDouble(-1.5, 1.5), 0, r.nextDouble(-1.5, 1.5)), FireworkEffect.Type.BALL, 1));
        }
    }

    /** A kill effect, where the player who was knocked out stood. */
    void kill(Location where, String effect) {
        World w = where.getWorld();
        Location at = where.clone().add(0, 1, 0);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (effect) {
            case "blood" -> {
                w.spawnParticle(Particle.BLOCK, at, 40, 0.3, 0.5, 0.3, 0.1, org.bukkit.Material.REDSTONE_BLOCK.createBlockData());
                w.playSound(at, Sound.BLOCK_STONE_BREAK, 1f, 0.8f);
            }
            case "hearts" -> {
                w.spawnParticle(Particle.HEART, at, 8, 0.4, 0.4, 0.4, 0);
                w.playSound(at, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
            }
            case "flames" -> {
                w.spawnParticle(Particle.FLAME, at, 40, 0.25, 0.5, 0.25, 0.04);
                w.spawnParticle(Particle.LAVA, at, 6, 0.2, 0.2, 0.2, 0);
                w.playSound(at, Sound.BLOCK_FIRE_EXTINGUISH, 0.8f, 1f);
            }
            case "souls" -> {
                w.spawnParticle(Particle.SOUL_FIRE_FLAME, at, 30, 0.25, 0.5, 0.25, 0.03);
                w.spawnParticle(Particle.SOUL, at, 8, 0.3, 0.4, 0.3, 0.02);
                w.playSound(at, Sound.PARTICLE_SOUL_ESCAPE, 1f, 1f);
            }
            case "confetti" -> {
                for (int i = 0; i < 40; i++) {
                    w.spawnParticle(Particle.DUST, at.clone().add(r.nextDouble(-0.6, 0.6), r.nextDouble(-0.4, 0.9), r.nextDouble(-0.6, 0.6)), 1, 0, 0, 0, 0,
                            new Particle.DustOptions(BRIGHT[r.nextInt(BRIGHT.length)], 1.2f));
                }
                w.playSound(at, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 0.8f, 1.5f);
            }
            case "lightning" -> w.strikeLightningEffect(where);
            case "explosion" -> {
                w.spawnParticle(Particle.EXPLOSION_EMITTER, at, 1, 0, 0, 0, 0);
                w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
            }
            case "ender" -> {
                w.spawnParticle(Particle.PORTAL, at, 80, 0.3, 0.6, 0.3, 0.6);
                w.playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
            }
            default -> {
                // none
            }
        }
    }

    /** Runs {@code step} {@code times} times, {@code gap} ticks apart, starting now. */
    private void later(int times, int gap, java.util.function.IntConsumer step) {
        new BukkitRunnable() {
            int i = 0;

            @Override
            public void run() {
                step.accept(i++);
                if (i >= times) {
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0, gap);
    }

    private void firework(Location at, FireworkEffect.Type type, int power) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        at.getWorld().spawn(at, Firework.class, fw -> {
            FireworkMeta meta = fw.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder().with(type).withColor(BRIGHT[r.nextInt(BRIGHT.length)], BRIGHT[r.nextInt(BRIGHT.length)])
                    .withFade(Color.WHITE).flicker(r.nextBoolean()).trail(true).build());
            meta.setPower(power);
            fw.setFireworkMeta(meta);
            fw.getPersistentDataContainer().set(harmless, PersistentDataType.BYTE, (byte) 1);
        });
    }

    /** Two rainbow spirals rise round the winner for two seconds, then burst into stars. */
    private void helix(Location at) {
        World w = at.getWorld();
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= 40) {
                    Location top = at.clone().add(0, 3.2, 0);
                    w.spawnParticle(Particle.FIREWORK, top, 60, 0.2, 0.2, 0.2, 0.25);
                    w.playSound(top, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1.2f);
                    cancel();
                    return;
                }
                for (int k = 0; k < 2; k++) {
                    for (int s = 0; s < 3; s++) {
                        double step = t + s / 3.0;
                        double a = step * 0.45 + k * Math.PI;
                        Location p = at.clone().add(Math.cos(a) * 0.9, step * 0.08, Math.sin(a) * 0.9);
                        float hue = (float) ((step / 40.0 + k * 0.5) % 1.0);
                        int rgb = java.awt.Color.HSBtoRGB(hue, 0.85f, 1f) & 0xFFFFFF;
                        w.spawnParticle(Particle.DUST, p, 1, 0, 0, 0, 0, new Particle.DustOptions(Color.fromRGB(rgb), 1.3f));
                    }
                }
                t++;
            }
        }.runTaskTimer(plugin, 0, 1);
    }

    /** The dragon roars, and its breath swirls out round the winner. */
    private void dragon(Location at) {
        World w = at.getWorld();
        w.playSound(at, Sound.ENTITY_ENDER_DRAGON_GROWL, 1.2f, 1f);
        Particle breath = particle("dragon_breath", Particle.PORTAL);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= 30) {
                    cancel();
                    return;
                }
                double radius = 0.6 + t * 0.08;
                for (int i = 0; i < 12; i++) {
                    double a = i * Math.PI / 6 + t * 0.2;
                    spawn(w, breath, at.clone().add(Math.cos(a) * radius, 0.2 + t * 0.03, Math.sin(a) * radius));
                }
                t++;
            }
        }.runTaskTimer(plugin, 0, 1);
    }

    private static Particle particle(String name, Particle fallback) {
        Particle p = Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft(name.toLowerCase(Locale.ROOT)));
        return p == null ? fallback : p;
    }

    /** Spawns one particle, giving it data when this server's version of it needs some. */
    private static void spawn(World w, Particle particle, Location at) {
        Class<?> type = particle.getDataType();
        if (type == Void.class) {
            w.spawnParticle(particle, at, 1, 0, 0, 0, 0.01);
        } else if (type == Float.class) {
            w.spawnParticle(particle, at, 1, 0, 0, 0, 0.01, 1f);
        } else {
            w.spawnParticle(Particle.PORTAL, at, 1, 0, 0, 0, 0.01);
        }
    }
}
