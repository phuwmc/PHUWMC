package com.phuwmc.core.minigames.hide;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

/**
 * Hide and Seek: the Hiders are disguised as blocks and get 30 seconds to hide; then the Seeker is
 * let go to find them. Stand still and a Hider becomes a real-looking block, snapped into place. A
 * Seeker's first hit gives a Hider away; a Hider who is caught joins the Seekers. Hiders win if
 * anyone is still hidden when the time is up. Settings are in hide.yml.
 */
public final class HideGame extends SimpleGame<HideGame.Settings> {

    public static final String ID = "hide";

    /**
     * @param hideSeconds   the Hiders' head start
     * @param seekers       Seekers at the start
     * @param perSeeker     one more Seeker for every so many players
     * @param blocks        the blocks a Hider can be
     * @param solidAfter    seconds standing still before a Hider becomes a solid block
     * @param revealed      seconds a Hider stays visible (and glowing) after a Seeker's first hit
     * @param damage        a Seeker's hit on a Hider who has been given away
     * @param offsetY       where the moving block is drawn, up or down from the player's head
     * @param foundCoins    coins on top for each Hider a Seeker catches
     */
    public record Settings(int startCountdown, int maxSeconds, int hideSeconds, int seekers, int perSeeker, List<Material> blocks,
                           int solidAfter, int revealed, double damage, double offsetY, long foundCoins, long seekersWin, long hidersWin, boolean locatorBar) {

        static Settings from(Cfg c) {
            List<Material> blocks = new ArrayList<>();
            for (String name : c.lines("disguise.blocks")) {
                Material m = Material.matchMaterial(name.trim());
                if (m == null || !m.isBlock() || !m.isSolid()) {
                    c.warn("disguise.blocks: \"" + name + "\" is not a solid block. Left out.");
                } else if (!blocks.contains(m) && blocks.size() < 9) {
                    blocks.add(m);
                }
            }
            if (blocks.isEmpty()) {
                blocks = List.of(Material.OAK_LEAVES, Material.HAY_BLOCK, Material.CRAFTING_TABLE);
            }
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 60, 3600),
                    c.integer("hiding-seconds", 5, 300), c.integer("seekers.at-start", 1, 8), c.integer("seekers.one-more-per-players", 2, 100),
                    List.copyOf(blocks), c.integer("disguise.solid-after-seconds", 1, 30), c.integer("disguise.given-away-seconds", 1, 60),
                    c.decimal("seekers.damage", 1.0, 1000.0), c.decimal("disguise.offset-y", -4.0, 2.0),
                    c.integer("bonus-coins.per-hider-caught", 0, 10_000),
                    c.integer("bonus-coins.seekers-win", 0, 10_000), c.integer("bonus-coins.hiders-win", 0, 10_000), c.bool("locator-bar"));
        }
    }

    public HideGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false),
                new ArenaRequirements.Group("seeker", 1, false, false)), true);
    }

    @Override
    public java.util.List<com.phuwmc.core.minigames.framework.BetSide> betSides() {
        return java.util.List.of(
                new com.phuwmc.core.minigames.framework.BetSide("seekers", "<#FF5555>Seekers", org.bukkit.Material.ENDER_EYE),
                new com.phuwmc.core.minigames.framework.BetSide("hiders", "<#55FF55>Hiders", org.bukkit.Material.OAK_LEAVES));
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new HideMatch(minigames, this, arena);
    }
}
