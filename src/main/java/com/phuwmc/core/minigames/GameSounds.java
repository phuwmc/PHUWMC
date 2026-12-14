package com.phuwmc.core.minigames;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Sounds;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * minigames.yml "sounds": the countdown tick (in a waiting lobby and in a match's own start
 * countdown, at the seconds listed) and the whoosh on arriving back in the hub after a game.
 */
public record GameSounds(Set<Integer> countdownAt, List<Sounds.Entry> countdown, List<Sounds.Entry> back) {

    public static final GameSounds NONE = new GameSounds(Set.of(), List.of(), List.of());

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
        return new GameSounds(Set.copyOf(at), Sounds.parse(c, "sounds.countdown"), Sounds.parse(c, "sounds.return"));
    }

    /** Whether the countdown sound plays when this many seconds are left. */
    public boolean ticksAt(int seconds) {
        return countdownAt.contains(seconds);
    }

    /** The countdown shows this many seconds: its sound, if it is one of the listed seconds. */
    public void countdown(Player p, int seconds) {
        if (p != null && ticksAt(seconds)) {
            Sounds.play(p, countdown);
        }
    }

    /** Back in the hub after a game. */
    public void back(Player p) {
        if (p != null && p.isOnline()) {
            Sounds.play(p, back);
        }
    }
}
