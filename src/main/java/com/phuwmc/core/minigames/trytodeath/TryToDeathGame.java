package com.phuwmc.core.minigames.trytodeath;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;

/**
 * TryToDeath: a big title gives everyone a way to "die" (SPIKES, LAVA, ROSE...); do it before the
 * timer runs out or you're out. Nobody really dies: doing it is what counts. The challenges are
 * built in the arena by the owner and described in trytodeath.yml.
 */
public final class TryToDeathGame extends SimpleGame<TryToDeathGame.Settings> {

    public static final String ID = "trytodeath";

    public record Settings(int startCountdown, int maxSeconds, int gapTicks, int perRound, int shortest, boolean lightningOnOut,
                           int anvilEveryTicks, int beesPerPoint, List<Challenge> challenges) {

        static Settings from(Cfg c) {
            List<Challenge> list = new ArrayList<>();
            ConfigurationSection s = c.section("challenges");
            if (s == null) {
                s = c.bundledSection("challenges");
            }
            for (String id : s == null ? java.util.Set.<String>of() : s.getKeys(false)) {
                ConfigurationSection one = s.getConfigurationSection(id);
                if (one == null || !one.getBoolean("enabled", true)) {
                    continue;
                }
                Challenge ch = Challenge.from(id, one, c::warn);
                if (ch != null) {
                    list.add(ch);
                }
            }
            return new Settings(c.integer("start-countdown-seconds", 3, 60), c.integer("max-seconds", 60, 3600),
                    (int) Math.round(c.decimal("gap-seconds", 1.0, 30.0) * 20), c.integer("faster-each-round", 0, 10),
                    c.integer("shortest-seconds", 3, 120), c.bool("lightning-on-out"),
                    (int) Math.round(c.decimal("anvils.every-seconds", 0.25, 10.0) * 20), c.integer("bees.per-point", 1, 10), List.copyOf(list));
        }
    }

    public TryToDeathGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false),
                new ArenaRequirements.Group("anvil", 0, false, true), new ArenaRequirements.Group("bee", 0, false, true),
                new ArenaRequirements.Group("lightning", 0, false, true)), true);
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new TryToDeathMatch(minigames, this, arena);
    }
}
