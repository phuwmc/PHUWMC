package com.phuwmc.core.minigames.framework;

import com.phuwmc.core.minigames.MinigamesModule;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

/**
 * What the shorter games share, so each one is only its own rules: everyone is put on a spawn
 * point and held still for a countdown, then the game runs until it has a winner or its time
 * is up; who went out, who won and the time left are announced the same way in all of them
 * (messages.yml, minigames.round).
 * <p>
 * An arena for one of these games has a group of points called "spawn". Players are spread
 * over them in turn, so an arena with fewer spawns than players still works.
 */
public abstract class SimpleMatch extends Match {

    protected int countdown;

    protected SimpleMatch(MinigamesModule minigames, GameType game, Arena arena) {
        super(minigames, game, arena);
    }

    /** Seconds everyone is held in place before the start. */
    protected abstract int startCountdown();

    /** The longest the match runs, in seconds. */
    protected abstract int maxSeconds();

    /** One line that says how to play, shown at the start. */
    protected abstract String rule();

    /** The points players start on. */
    protected String spawnGroup(UUID id) {
        return "spawn";
    }

    /** The game's name as players see it (minigames.yml). */
    protected final String gameName() {
        GameInfo info = minigames.settings().games().get(game.id());
        return info == null ? game.id() : info.name();
    }

    protected final int played() {
        return (int) (playedMs() / 1000);
    }

    /** A point of a group for the n-th player (1, 2, 3...): they take turns over the points there are. */
    protected final Location point(String group, int n) {
        List<Pos> points = new ArrayList<>(new TreeMap<>(arena.points(group)).values());
        if (points.isEmpty()) {
            return null;
        }
        return points.get(Math.floorMod(n - 1, points.size())).location();
    }

    @Override
    public Location startPlace(UUID id) {
        Integer place = places().get(id);
        return place == null ? null : point(spawnGroup(id), place);
    }

    @Override
    public boolean canBuild() {
        return false;
    }

    /**
     * Nothing is dropped and no chest is opened: a game's items (the Detective's bow, the round's
     * block, a Hider's blocks) would otherwise be thrown away or lost.
     */
    @Override
    public boolean allowsItemsOut() {
        return false;
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "countdown" -> state() == MatchState.STARTING ? String.valueOf(Math.max(0, countdown)) : "";
            case "time_left" -> clock(state() == MatchState.RUNNING ? maxSeconds() - played() : maxSeconds());
            default -> null;
        };
    }

    protected static String clock(int seconds) {
        seconds = Math.max(0, seconds);
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    @Override
    protected void prepare(Player p, int place) {
        Location at = startPlace(p.getUniqueId());
        if (at != null) {
            minigames.move(p, at);
        }
        hold(p, startCountdown() + 2);
    }

    /** Held in place: too slow to walk and unable to jump. */
    protected final void hold(Player p, int seconds) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, seconds * 20, 9, true, false, false));
        p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, seconds * 20, 200, true, false, false));
    }

    protected final void release(Player p) {
        p.removePotionEffect(PotionEffectType.SLOWNESS);
        p.removePotionEffect(PotionEffectType.JUMP_BOOST);
    }

    @Override
    protected void prepared() {
        countdown = startCountdown();
        tell("minigames.round.starting", Placeholder.parsed("game", gameName()), Placeholder.unparsed("seconds", String.valueOf(countdown)),
                Placeholder.unparsed("players", String.valueOf(alive().size())), Placeholder.parsed("rule", rule()));
        setup();
    }

    /** Everyone is in place and the countdown has begun: a game sets its arena up here. */
    protected void setup() {
    }

    @Override
    protected void second() {
        if (state() == MatchState.STARTING) {
            countdown--;
            countdownSound(countdown);
            if (countdown <= 0) {
                run();
                return;
            }
            for (Player p : online()) {
                title(p, "<yellow>" + countdown, "<gray>Get ready", 22);
            }
            return;
        }
        if (played() >= maxSeconds()) {
            tell("minigames.round.time-up", Placeholder.parsed("game", gameName()));
            timeUp();
            return;
        }
        running();
    }

    /** Once a second while the match runs. */
    protected void running() {
    }

    /** The time is up. By default nobody wins: everyone still in shares first place. */
    protected void timeUp() {
        finish(null);
    }

    @Override
    protected void started() {
        for (Player p : alivePlayers()) {
            release(p);
            p.setGameMode(GameMode.ADVENTURE);
            equip(p);
            title(p, "<green><bold>GO!", "<gray>" + rule(), 40);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        }
        tell("minigames.round.started", Placeholder.parsed("game", gameName()), Placeholder.parsed("rule", rule()));
        begun();
    }

    /** What a player holds and wears when the match starts. */
    protected void equip(Player p) {
    }

    /** The match is running: a game starts its first round here. */
    protected void begun() {
    }

    @Override
    /**
     * Round and role games (Block Party, Tag, Murder Mystery, Hide and Seek, Hunters, Sniper, the Ladder):
     * sitting a round out offline, or leaving with a role, would get round the rules, so a player who leaves
     * is out and comes back to watch. They don't take late players either: those watch and play the next game.
     */
    @Override
    public boolean keepsPlace() {
        return false;
    }

    @Override
    protected void out(Player p, Player killer, String reason) {
        String key = reason.equals("left") ? "minigames.round.out-left" : killer != null ? "minigames.round.out-killed"
                : reason.equals("void") ? "minigames.round.out-fell" : "minigames.round.out";
        tell(key, Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("killer", killer == null ? "" : killer.getName()),
                Placeholder.unparsed("left", String.valueOf(alive().size())));
        if (p.isOnline() && !reason.equals("left")) {
            title(p, "<red><bold>OUT!", "<gray>You're back in the next game", 50);
        }
        gone(p, reason);
    }

    /**
     * The one-hit arrow, as in Turf Wars: an arrow that hits a living player of this match kills them
     * right there, when it hits, instead of through Minecraft's damage (which the hurt cooldown, armour
     * and faster arrows can all make smaller). Call it from {@link #projectileHit} for the arrows that
     * should kill; it says whether it did.
     */
    protected final boolean arrowKill(Player shooter, org.bukkit.event.entity.ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.AbstractArrow arrow) || !(event.getHitEntity() instanceof Player victim)
                || victim.equals(shooter) || state() != MatchState.RUNNING || !isAlive(victim.getUniqueId())
                || !isAlive(shooter.getUniqueId()) || event.isCancelled()) {
            return false;
        }
        event.setCancelled(true);
        arrow.remove();
        if (victim.getWorld().equals(shooter.getWorld())) {
            bowHit(shooter.getUniqueId(), shooter.getLocation().distance(victim.getLocation()));
        }
        hit(victim, shooter);
        if (!died(victim, shooter, "shot")) {
            eliminate(victim, shooter, "shot");
        }
        return true;
    }

    /** A bow that never breaks and never runs out (one arrow, which comes back), in this slot. */
    protected static void bow(Player p, int slot) {
        org.bukkit.inventory.ItemStack bow = new org.bukkit.inventory.ItemStack(org.bukkit.Material.BOW);
        bow.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.INFINITY, 1);
        bow.editMeta(meta -> meta.setUnbreakable(true));
        p.getInventory().setItem(slot, bow);
        p.getInventory().setItem(9, new org.bukkit.inventory.ItemStack(org.bukkit.Material.ARROW));
    }

    /** A player is out or has left: a game tidies up after them here (their effects, what they carried). */
    protected void gone(Player p, String reason) {
    }

    @Override
    protected void ended() {
        cleanup();
        announce();
    }

    /** The match is over (a winner, time up, or stopped): everything the game added is taken away again. */
    protected void cleanup() {
    }

    /** Who won, in chat and as a title. A team game says it its own way. */
    protected void announce() {
        UUID w = winner();
        Component name = w == null ? Component.text("nobody") : nameOf(w);
        tell(w == null ? "minigames.round.draw" : "minigames.round.winner", Placeholder.component("player", name),
                Placeholder.parsed("game", gameName()));
        for (Player p : online()) {
            boolean won = p.getUniqueId().equals(w);
            title(p, won ? "<gold><bold>VICTORY!" : "<red><bold>GAME OVER", w == null ? "<gray>Nobody won"
                    : "<gray>Winner: <white>" + names().get(w), 60);
            p.playSound(p.getLocation(), won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1f);
        }
    }
}
