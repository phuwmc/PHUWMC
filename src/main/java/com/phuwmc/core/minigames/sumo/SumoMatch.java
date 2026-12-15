package com.phuwmc.core.minigames.sumo;

import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** One match of Sumo: everyone on the platform, held still for the countdown, then pushed off one by one. */
public final class SumoMatch extends Match {

    private final SumoGame.Settings settings;
    private int countdown;
    /** How much stronger punches are right now (1 = normal); grows in sudden death. */
    private double boost = 1.0;
    private boolean suddenTold;

    SumoMatch(MinigamesModule minigames, SumoGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
    }

    /** Punches push, nothing hurts. */
    @Override
    public boolean harmless() {
        return true;
    }

    @Override
    public boolean canBuild() {
        return false;
    }

    @Override
    public Location startPlace(UUID id) {
        Integer place = places().get(id);
        Pos spawn = place == null ? null : arena.points("spawn").get(place);
        return spawn == null ? null : spawn.location();
    }

    private int played() {
        return (int) (playedMs() / 1000);
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "countdown" -> state() == MatchState.STARTING ? String.valueOf(Math.max(0, countdown)) : "";
            case "time_left" -> {
                int left = state() == MatchState.RUNNING ? Math.max(0, settings.maxSeconds() - played()) : settings.maxSeconds();
                yield String.format("%d:%02d", left / 60, left % 60);
            }
            case "knockback" -> "x" + (Math.round(boost * 100) / 100.0);
            default -> null;
        };
    }

    @Override
    protected void prepare(Player p, int place) {
        Location at = startPlace(p.getUniqueId());
        if (at != null) {
            minigames.move(p, at);
        }
        hold(p);
    }

    /** Held in place until the start: too slow to walk and unable to jump. */
    private void hold(Player p) {
        int ticks = (settings.startCountdown() + 2) * 20;
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 9, true, false, false));
        p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, ticks, 200, true, false, false));
    }

    @Override
    protected void prepared() {
        countdown = settings.startCountdown();
        tell("minigames.sumo.starting", Placeholder.unparsed("seconds", String.valueOf(countdown)),
                Placeholder.unparsed("arena", arena.name()), Placeholder.unparsed("players", String.valueOf(alive().size())));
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
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
            }
            return;
        }
        int played = played();
        if (played >= settings.maxSeconds()) {
            timeUp();
            return;
        }
        if (settings.suddenAfter() > 0 && played >= settings.suddenAfter() && settings.suddenStep() > 0) {
            int steps = 1 + (played - settings.suddenAfter()) / settings.suddenEvery();
            double now = Math.min(settings.suddenMax(), 1.0 + steps * settings.suddenStep());
            if (!suddenTold) {
                suddenTold = true;
                tell("minigames.sumo.sudden-death");
                for (Player p : online()) {
                    title(p, "<red><bold>SUDDEN DEATH", "<gray>Every punch pushes harder", 40);
                    p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f, 1.4f);
                }
            }
            boost = now;
        }
    }

    /** Time is up: whoever stands closest to the middle of the platform wins; the rest are out, farthest first. */
    private void timeUp() {
        tell("minigames.sumo.time-up");
        Location middle = centre();
        List<Player> standing = new ArrayList<>(alivePlayers());
        standing.sort(Comparator.comparingDouble((Player p) -> flat(p.getLocation(), middle)).reversed());
        for (int i = 0; i < standing.size() - 1; i++) {
            eliminate(standing.get(i), null, "time");
        }
        if (state() == MatchState.RUNNING) {
            finish(alive().isEmpty() ? null : alive().iterator().next());
        }
    }

    private static double flat(Location a, Location b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    /** A late player gets a spawn nobody has. */
    @Override
    protected int latePlace(Player p) {
        return freePoint("spawn");
    }

    /** Left while held at the start and back after it: free to move. */
    @Override
    protected void returned(Player p) {
        if (state() == MatchState.RUNNING) {
            p.removePotionEffect(PotionEffectType.SLOWNESS);
            p.removePotionEffect(PotionEffectType.JUMP_BOOST);
            p.setGameMode(GameMode.ADVENTURE);
        }
    }

    @Override
    protected void joinedRunning(Player p) {
        p.removePotionEffect(PotionEffectType.SLOWNESS);
        p.removePotionEffect(PotionEffectType.JUMP_BOOST);
        p.setGameMode(GameMode.ADVENTURE);
        title(p, "<green><bold>FIGHT!", "<gray>Push everyone else off", 30);
    }

    @Override
    protected void started() {
        for (Player p : alivePlayers()) {
            p.removePotionEffect(PotionEffectType.SLOWNESS);
            p.removePotionEffect(PotionEffectType.JUMP_BOOST);
            p.setGameMode(GameMode.ADVENTURE);
            title(p, "<green><bold>FIGHT!", "<gray>Push everyone else off", 30);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        }
        tell("minigames.sumo.started");
    }

    /** A punch landed: make its push stronger or weaker, as sumo.yml and sudden death say. */
    @Override
    public void hit(Player victim, Player attacker) {
        double h = settings.horizontal() * boost, v = settings.vertical();
        if (Math.abs(h - 1.0) < 0.01 && Math.abs(v - 1.0) < 0.01) {
            return; // Minecraft's own knockback, untouched
        }
        // Worked out now, from the puncher's facing and sprint, the way Minecraft does it. (Reading the
        // victim's velocity afterwards doesn't work: the server barely knows a player's speed, so the
        // old way replaced the real push with a smaller one.) Sent one tick later, over the game's own.
        Vector push = push(attacker.getLocation().getYaw(), attacker.isSprinting(), victim.isOnGround(), h, v);
        minigames.plugin().getServer().getScheduler().runTask(minigames.plugin(), () -> {
            if (victim.isOnline() && isAlive(victim.getUniqueId()) && state() == MatchState.RUNNING) {
                victim.setVelocity(push);
            }
        });
    }

    /** Minecraft's punch: 0.4 sideways (0.9 when sprinting) in the puncher's facing, 0.4 up off the ground; then scaled. */
    static Vector push(float yaw, boolean sprinting, boolean onGround, double horizontal, double vertical) {
        double rad = Math.toRadians(yaw);
        double strength = (sprinting ? 0.9 : 0.4) * horizontal;
        double up = (onGround ? 0.4 : 0.25) * vertical;
        return new Vector(clamp(-Math.sin(rad) * strength), clamp(up), clamp(Math.cos(rad) * strength));
    }

    private static double clamp(double v) {
        return Math.max(-3.5, Math.min(3.5, v));
    }

    @Override
    protected void out(Player p, Player killer, String reason) {
        String key = killer != null ? "minigames.sumo.out-knocked" : reason.equals("left") ? "minigames.sumo.out-left"
                : reason.equals("time") ? "minigames.sumo.out-time" : "minigames.sumo.out-fell";
        tell(key, Placeholder.unparsed("player", p.getName()),
                Placeholder.unparsed("killer", killer == null ? "" : killer.getName()),
                Placeholder.unparsed("left", String.valueOf(alive().size())));
        if (p.isOnline() && !reason.equals("left")) {
            minigames.plugin().messages().send(p, "minigames.sumo.you-are-out");
            title(p, "<red><bold>OUT!", "<gray>You can watch, or /leave", 50);
        }
    }

    @Override
    protected void ended() {
        UUID w = winner();
        Component name = w == null ? Component.text("nobody") : nameOf(w);
        tell(w == null ? "minigames.sumo.draw" : "minigames.sumo.winner", Placeholder.component("player", name),
                Placeholder.unparsed("kills", String.valueOf(w == null ? 0 : kills(w))),
                Placeholder.unparsed("arena", arena.name()));
        for (Player p : online()) {
            boolean won = p.getUniqueId().equals(w);
            title(p, won ? "<gold><bold>VICTORY!" : "<red><bold>GAME OVER", w == null ? "<gray>Nobody won"
                    : "<gray>Winner: <white>" + names().get(w), 70);
            p.playSound(p.getLocation(), won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_WITHER_DEATH, 0.7f, 1f);
        }
    }
}
