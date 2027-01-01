package com.phuwmc.core.minigames;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Sounds;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * minigames.yml "sounds": the countdown tick (in a waiting lobby and in a match's own start
 * countdown, at the seconds listed) and the whoosh on arriving back in the hub after a game.
 *
 * @param lastPitch the pitch of the countdown at its last second (0 = always the same): it goes up to it over the last five
 * @param own       seconds with a sound of their own
 */
public record GameSounds(Set<Integer> countdownAt, List<Sounds.Entry> countdown, List<Sounds.Entry> back, double lastPitch, Map<Integer, List<Sounds.Entry>> own) {

    public static final GameSounds NONE = new GameSounds(Set.of(), List.of(), List.of());

    public GameSounds(Set<Integer> countdownAt, List<Sounds.Entry> countdown, List<Sounds.Entry> back) {
        this(countdownAt, countdown, back, 0, Map.of());
    }

    static GameSounds from(Cfg c) {
        Set<Integer> at = new HashSet<>();
        var source = c.user().isSet("sounds.countdown-at") ? c.user() : c.bundled();
        for (Object o : source.getList("sounds.countdown-at", List.of())) {
            if (o instanceof Number n && n.intValue() > 0) {
                at.add(n.intValue());
            } else {
                c.warn("sounds.countdown-at: \"" + o + "\" is not a number of seconds above 0. Skipped.");
            }
        }
        Map<Integer, List<Sounds.Entry>> own = new HashMap<>();
        var by = c.section("sounds.countdown-by-second");
        if (by != null) {
            for (String second : by.getKeys(false)) {
                try {
                    own.put(Integer.parseInt(second), Sounds.parse(c, "sounds.countdown-by-second." + second));
                } catch (NumberFormatException e) {
                    c.warn("sounds.countdown-by-second: \"" + second + "\" is not a number of seconds. Skipped.");
                }
            }
        }
        return new GameSounds(Set.copyOf(at), Sounds.parse(c, "sounds.countdown"), Sounds.parse(c, "sounds.return"),
                c.decimal("sounds.countdown-last-pitch", 0, 2), Map.copyOf(own));
    }

    /** Whether the countdown sound plays when this many seconds are left. */
    public boolean ticksAt(int seconds) {
        return countdownAt.contains(seconds);
    }

    /** The countdown shows this many seconds: its sound, if it is one of the listed seconds. */
    public void countdown(Player p, int seconds) {
        if (p != null && ticksAt(seconds)) {
            Sounds.play(p, heard(seconds));
        }
    }

    /** What is heard with this many seconds left. */
    List<Sounds.Entry> heard(int seconds) {
        List<Sounds.Entry> mine = own.get(seconds);
        if (mine != null) {
            return mine;
        }
        if (lastPitch <= 0 || countdown.isEmpty() || seconds > 5) {
            return countdown;
        }
        float first = countdown.get(0).pitch(), factor = (float) ((first + (lastPitch - first) * (5 - seconds) / 4) / first);
        return countdown.stream().map(e -> new Sounds.Entry(e.key(), e.volume(), Math.clamp(e.pitch() * factor, 0.5f, 2f), e.delayTicks())).toList();
    }

    /** Back in the hub after a game. */
    public void back(Player p) {
        if (p != null && p.isOnline()) {
            Sounds.play(p, back);
        }
    }
}
