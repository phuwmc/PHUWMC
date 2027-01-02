package com.phuwmc.core.minigames.hunters;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;

import java.util.List;

/**
 * Hunters vs Runners: everyone starts in the middle of a maze. The Runners get a head start to
 * find gold blocks (3 of 9 possible places, picked each match); the Hunter, fast and armoured,
 * must catch them all first. Every 30 seconds the Runners glow for a moment. Settings are in
 * hunters.yml.
 */
public final class HuntersGame extends SimpleGame<HuntersGame.Settings> {

    public static final String ID = "hunters";

    /**
     * @param headStart   seconds the Hunter is held while the Runners run
     * @param goldNeeded  gold blocks the Runners must find (each match picks this many of the gold points)
     * @param revealEvery seconds between two times the Runners glow
     * @param revealFor   how long they glow
     * @param hunterSpeed the Hunter's Speed level
     * @param damage      a Hunter's hit (20 = one hit kills)
     * @param playersPerHunter one Hunter per this many players (at least one)
     * @param goldCoins   coins on top for each gold block a Runner finds
     * @param marker      the block that marks a place gold can be: gold goes on top of it
     * @param goldApart   at least so many blocks between two gold blocks of a match, when the places allow it
     * @param cover       what goes on top of the marker blocks that get no gold this match
     */
    public record Settings(int startCountdown, int maxSeconds, int headStart, int goldNeeded, int revealEvery, int revealFor,
                           int hunterSpeed, double damage, int playersPerHunter, long goldCoins,
                           org.bukkit.Material marker, org.bukkit.Material cover, int nightTime,
                           com.phuwmc.core.minigames.framework.Dread.Settings dread, boolean locatorBar,
                           Stalker stalker, Walls walls, int goldGlowEvery, int goldGlowFor, Pad pad, double goldScare, int goldApart,
                           boolean watchersSeeInTheDark, int fewPlayers, int fewGold) {

        /** How many gold blocks a match with this many players has to find: fewer in a small one. */
        int goldFor(int players) {
            return gold(players, goldNeeded, fewPlayers, fewGold);
        }

        static int gold(int players, int usual, int fewPlayers, int fewGold) {
            return players < fewPlayers ? Math.min(usual, fewGold) : usual;
        }

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 60, 3600),
                    c.integer("head-start-seconds", 0, 120), c.integer("gold-blocks", 1, 20), c.integer("reveal.every-seconds", 5, 600),
                    c.integer("reveal.seconds", 1, 60), c.integer("hunter.speed", 0, 5), c.decimal("hunter.damage", 1.0, 1000.0),
                    c.integer("hunter.one-per-players", 2, 100), c.integer("bonus-coins.per-gold-block", 0, 10_000),
                    block(c, "gold-places.marker", org.bukkit.Material.YELLOW_CONCRETE), block(c, "gold-places.others-get", org.bukkit.Material.STONE),
                    c.integer("night-time", -1, 23_999), com.phuwmc.core.minigames.framework.Dread.Settings.from(c, "creepy-sounds"), c.bool("locator-bar"),
                    Stalker.from(c), new Walls(c.bool("moving-walls.enabled"), c.integer("moving-walls.open-seconds.min", 1, 600),
                    c.integer("moving-walls.open-seconds.max", 1, 600), c.integer("moving-walls.closed-seconds.min", 1, 3600),
                    c.integer("moving-walls.closed-seconds.max", 1, 3600), c.integer("moving-walls.warning-seconds", 0, 30)),
                    c.integer("gold-glow.every-seconds", 0, 600), c.integer("gold-glow.seconds", 1, 60),
                    new Pad(c.lines("far-away-sounds.sounds").stream().map(l -> l.trim().toLowerCase(java.util.Locale.ROOT)).filter(l -> !l.isEmpty()).toList(),
                            c.integer("far-away-sounds.every-seconds.min", 1, 3600), c.integer("far-away-sounds.every-seconds.max", 1, 3600),
                            c.decimal("far-away-sounds.quiet-within-blocks", 0.0, 128.0), c.decimal("far-away-sounds.volume", 0.0, 4.0)),
                    c.decimal("gold-places.scare-within-blocks", 0.0, 32.0),
                    c.integer("gold-places.blocks-apart", 0, 500), c.bool("spectators-night-vision"),
                    c.integer("small-match.players-below", 0, 100), c.integer("small-match.gold-blocks", 1, 20));
        }

        private static org.bukkit.Material block(Cfg c, String path, org.bukkit.Material fallback) {
            org.bukkit.Material m = org.bukkit.Material.matchMaterial(c.string(path).trim());
            if (m == null || !m.isBlock()) {
                c.warn(path + ": \"" + c.string(path) + "\" is not a block. Using " + fallback.name() + ".");
                return fallback;
            }
            return m;
        }
    }

    /**
     * The sounds a Runner hears now and then while no Stalker is near.
     *
     * @param sounds   Minecraft sound names or ones from a resource pack; one is picked each time (none = off)
     * @param everyMin the shortest and longest wait between two of them, in seconds
     * @param quiet    nothing plays for a Runner with a Stalker within this many blocks, and one that is playing stops
     */
    public record Pad(List<String> sounds, int everyMin, int everyMax, double quiet, double volume) {

        public static String key(String sound) {
            return sound.contains(":") ? sound : "minecraft:" + sound;
        }
    }

    /** The moving walls: how long a section stays open and closed (a random time between the two), and the warning before it closes. */
    public record Walls(boolean enabled, int openMin, int openMax, int closedMin, int closedMax, int warning) {
    }

    /**
     * The Stalker: a mob the plugin controls that chases the Runners (mode: stalker). No player hunts then.
     *
     * @param on          mode is stalker (false = a player is the Hunter, as before)
     * @param onePer      one Stalker for every so many players (at least one)
     * @param speed       how fast it runs: 1.0 = about a sprinting player
     * @param damage      a hit, in half hearts; never the whole of a full health bar
     * @param pause       seconds it stands still after a hit
     * @param hearSprint  blocks from which it hears a sprinting Runner (then a walking one, a sneaking or still one)
     * @param sees        blocks from which it sees a Runner in plain view
     * @param givesUp     seconds without hearing or seeing its target before it wanders again
     * @param regenEvery  seconds between each half heart a Runner gets back (0 = never)
     * @param sounds      the sound of each event (a Minecraft sound name or one from a resource pack; "" = none)
     */
    public record Stalker(boolean on, int onePer, double speed, double damage, int pause, double hearSprint, double hearWalk,
                          double hearSneak, double sees, int givesUp, int regenEvery,
                          java.util.Map<String, String> sounds, String model) {

        /** The events that have a sound, in the order of hunters.yml. */
        public static final List<String> EVENTS = List.of("stalker-released", "stalker-spots-you", "stalker-hits", "runner-caught",
                "stalker-gives-up", "gold-found", "last-runner", "near-gold", "wall-warning", "wall-opens", "wall-closes",
                "stalker-step", "stalker-twitch", "stalker-creak", "stalker-growl");

        static Stalker from(Cfg c) {
            java.util.Map<String, String> sounds = new java.util.LinkedHashMap<>();
            for (String event : EVENTS) {
                String raw = c.string("sounds." + event).trim().toLowerCase(java.util.Locale.ROOT);
                sounds.put(event, raw);
            }
            return new Stalker(c.choice("mode", "stalker", "players").equals("stalker"), c.integer("stalker.one-per-players", 1, 100),
                    c.decimal("stalker.speed", 0.3, 2.5), c.decimal("stalker.damage", 1.0, 1000.0),
                    c.integer("stalker.pause-after-hit-seconds", 0, 60), c.decimal("stalker.hears.sprinting", 0.0, 64.0),
                    c.decimal("stalker.hears.walking", 0.0, 64.0), c.decimal("stalker.hears.sneaking", 0.0, 64.0),
                    c.decimal("stalker.sees-blocks", 0.0, 64.0), c.integer("stalker.gives-up-after-seconds", 1, 120),
                    c.integer("runners.regen-half-heart-every-seconds", 0, 600), java.util.Map.copyOf(sounds), c.string("stalker.model").trim());
        }

        /** The sound of an event ("" = none). */
        public String sound(String event) {
            return sounds.getOrDefault(event, "");
        }
    }

    public HuntersGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false),
                new ArenaRequirements.Group("gold", 0, false, true), new ArenaRequirements.Group("hunter", 0, false, true),
                new ArenaRequirements.Group("wall", 0, false, true),
                new ArenaRequirements.Group(com.phuwmc.core.minigames.framework.Arena.VIEW, 0, false, true)), true);
    }

    @Override
    public java.util.List<com.phuwmc.core.minigames.framework.BetSide> betSides() {
        return java.util.List.of(
                new com.phuwmc.core.minigames.framework.BetSide("hunters", settings() != null && settings().stalker().on()
                        ? "<#FF5555>The Stalker" : "<#FF5555>Hunters", org.bukkit.Material.IRON_SWORD),
                new com.phuwmc.core.minigames.framework.BetSide("runners", "<#55FF55>Runners", org.bukkit.Material.FEATHER));
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new HuntersMatch(minigames, this, arena);
    }
}
