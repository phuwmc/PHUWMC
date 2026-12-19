package com.phuwmc.core.minigames.tag;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** One match of Tag: who is IT, how long they have left, and passing it on. */
public final class TagMatch extends SimpleMatch {

    private final TagGame.Settings settings;
    private final Random random = new Random();
    /** The player who is IT, or null before the start. */
    private UUID it;
    private int left;
    private int tags;

    TagMatch(MinigamesModule minigames, TagGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
    }

    @Override
    protected int startCountdown() {
        return settings.startCountdown();
    }

    @Override
    protected int maxSeconds() {
        return settings.maxSeconds();
    }

    @Override
    protected String rule() {
        return "Whoever is IT glows and has " + settings.tagSeconds() + " seconds to tag someone with a punch"
                + (settings.snowball() ? " (or their one snowball)" : "") + ", or they are out.";
    }

    UUID it() {
        return it;
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "it" -> it == null ? "-" : names().getOrDefault(it, "?");
            case "tag_time" -> it == null ? "-" : left + "s";
            default -> super.value(key, viewer);
        };
    }

    @Override
    protected void equip(Player p) {
        if (settings.bow()) {
            ItemStack bow = new ItemStack(Material.BOW);
            bow.addUnsafeEnchantment(Enchantment.INFINITY, 1);
            bow.editMeta(meta -> meta.setUnbreakable(true));
            p.getInventory().setItem(0, bow);
            p.getInventory().setItem(9, new ItemStack(Material.ARROW));
        }
        speed(p, false);
    }

    private void speed(Player p, boolean isIt) {
        p.removePotionEffect(PotionEffectType.SPEED);
        int level = settings.speed() + (isIt ? settings.itSpeed() : 0);
        if (level > 0) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, level - 1, true, false, false));
        }
    }

    @Override
    protected void begun() {
        choose(null);
    }

    /** Someone at random becomes IT (not the player who was just IT, when there is anyone else). */
    private void choose(UUID not) {
        List<UUID> pool = new ArrayList<>(alive());
        if (pool.size() > 1) {
            pool.remove(not);
        }
        if (pool.isEmpty()) {
            return;
        }
        make(pool.get(random.nextInt(pool.size())), null);
    }

    /** This player is IT now, with the whole time to pass it on. */
    private void make(UUID next, Player tagger) {
        Player before = it == null ? null : Bukkit.getPlayer(it);
        if (before != null) {
            before.setGlowing(false);
            speed(before, false);
        }
        it = next;
        left = settings.tagSeconds();
        Player now = Bukkit.getPlayer(next);
        if (now == null) {
            return;
        }
        if (settings.glow()) {
            now.setGlowing(true);
        }
        speed(now, true);
        // One snowball for whoever is IT: the last IT's goes with the title.
        if (before != null) {
            before.getInventory().remove(Material.SNOWBALL);
        }
        if (settings.snowball()) {
            now.getInventory().remove(Material.SNOWBALL);
            now.getInventory().setItem(1, new ItemStack(Material.SNOWBALL));
        }
        tell(tagger == null ? "minigames.tag.it" : "minigames.tag.tagged", Placeholder.unparsed("player", now.getName()),
                Placeholder.unparsed("tagger", tagger == null ? "" : tagger.getName()), Placeholder.unparsed("seconds", String.valueOf(left)));
        title(now, "<red><bold>YOU'RE IT!", "<gray>Tag someone within " + left + " seconds", 40);
        now.playSound(now.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 1.4f);
    }

    @Override
    protected void running() {
        Player now = it == null ? null : Bukkit.getPlayer(it);
        if (now == null || !isAlive(it)) {
            choose(null);
            return;
        }
        left--;
        for (Player p : online()) {
            boolean mine = p.getUniqueId().equals(it);
            p.sendActionBar(Text.parse(mine ? "<red><bold>You're IT!</bold> <white>" + left + "s</white> <gray>to tag someone"
                    : "<gray><white>" + Text.escape(now.getName()) + "</white> is IT <dark_gray>·</dark_gray> <white>" + left + "s"));
        }
        if (left <= 5 && left > 0) {
            now.playSound(now.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.6f);
        }
        if (left <= 0) {
            UUID was = it;
            it = null;
            now.setGlowing(false);
            eliminate(now, null, "time");
            if (state() == MatchState.RUNNING) {
                choose(was);
            }
        }
    }

    /**
     * Nothing hurts. The player who is IT tags with a punch from an empty hand, their one snowball
     * (see {@link #projectileHit}), or an arrow when bows are on.
     */
    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
            return;
        }
        if (attacker == null || attacker == victim) {
            event.setCancelled(true);
            return;
        }
        event.setDamage(0.0);
        boolean tags = false;
        if (event instanceof org.bukkit.event.entity.EntityDamageByEntityEvent by) {
            if (by.getDamager() instanceof org.bukkit.entity.Arrow) {
                tags = settings.bow();
            } else if (by.getDamager() instanceof org.bukkit.entity.Projectile) {
                tags = false; // a snowball tags in projectileHit
            } else {
                tags = attacker.getInventory().getItemInMainHand().getType().isAir();
            }
        } else if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            tags = attacker.getInventory().getItemInMainHand().getType().isAir();
        }
        if (tags) {
            tag(victim, attacker);
        }
    }

    private void tag(Player victim, Player attacker) {
        if (attacker.getUniqueId().equals(it) && isAlive(victim.getUniqueId()) && !victim.getUniqueId().equals(it)) {
            this.tags++;
            make(victim.getUniqueId(), attacker);
        }
    }

    /** The IT's snowball tags whoever it hits. Arrows and snowballs don't stay in the arena. */
    @Override
    public void projectileHit(Player shooter, org.bukkit.event.entity.ProjectileHitEvent event) {
        if (event.getEntity() instanceof org.bukkit.entity.Snowball && settings.snowball()
                && event.getHitEntity() instanceof Player victim && shooter != null && state() == MatchState.RUNNING) {
            tag(victim, shooter);
        }
        if (event.getHitBlock() != null) {
            event.getEntity().remove();
        }
    }

    @Override
    public boolean pickingUp(Player p, org.bukkit.entity.Item item) {
        return false;
    }

    @Override
    protected void gone(Player p, String reason) {
        p.setGlowing(false);
        if (p.getUniqueId().equals(it)) {
            it = null; // they left or fell while IT: the next second picks someone else
        }
    }

    @Override
    protected void cleanup() {
        for (Player p : online()) {
            p.setGlowing(false);
            p.removePotionEffect(PotionEffectType.SPEED);
        }
        it = null;
    }

    int tags() {
        return tags;
    }
}
