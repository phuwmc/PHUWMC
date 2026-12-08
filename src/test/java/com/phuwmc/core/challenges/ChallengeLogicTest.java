package com.phuwmc.core.challenges;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Currency;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Glyphs;
import com.phuwmc.core.core.Text;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Bed;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ChallengeLogicTest {

    @Test
    void oneChallengeAtATimeThenAQuietGap() {
        ChallengeClock clock = new ChallengeClock();
        clock.arm(0, 10_000);
        assertEquals(ChallengeClock.Action.NONE, clock.tick(9_999, true, 5_000, () -> 0));
        assertEquals(ChallengeClock.Action.START, clock.tick(10_000, true, 5_000, () -> 3_000));
        assertEquals(ChallengeClock.Action.NONE, clock.tick(14_999, true, 5_000, () -> 3_000));
        assertEquals(ChallengeClock.Action.EXPIRE, clock.tick(15_000, true, 5_000, () -> 3_000));
        assertEquals(ChallengeClock.Phase.WAITING, clock.phase());
        assertEquals(18_000, clock.nextAt());
        assertEquals(ChallengeClock.Action.NONE, clock.tick(17_000, true, 5_000, () -> 0));
        assertEquals(ChallengeClock.Action.START, clock.tick(18_000, true, 5_000, () -> 0));
    }

    @Test
    void notEnoughPlayersLeavesItDue() {
        ChallengeClock clock = new ChallengeClock();
        clock.arm(0, 0);
        assertEquals(ChallengeClock.Action.NONE, clock.tick(5_000, false, 1_000, () -> 99));
        assertEquals(0, clock.nextAt(), "the wait is not rolled again while the server is empty");
        assertEquals(ChallengeClock.Action.START, clock.tick(5_000, true, 1_000, () -> 99));
        assertTrue(clock.running());
        assertEquals(ChallengeClock.Action.NONE, clock.tick(5_500, true, 1_000, () -> 99));
    }

    @Test
    void aWinOrAStopWaitsOutTheGap() {
        ChallengeClock clock = new ChallengeClock();
        clock.arm(0, 0);
        clock.forceStart(1_000, 60_000);
        clock.end(2_000, 10_000);
        assertFalse(clock.running());
        assertEquals(12_000, clock.nextAt());
        assertEquals(ChallengeClock.Action.NONE, clock.tick(11_000, true, 1_000, () -> 0));
    }

    @Test
    void reloadDoesNotCancelARunningChallenge() {
        ChallengeClock clock = new ChallengeClock();
        clock.forceStart(0, 5_000);
        clock.arm(1_000, 60_000);
        assertTrue(clock.running());
        assertEquals(5_000, clock.endsAt());
    }

    @Test
    void intervalRollStaysInsideTheRange() {
        Random random = new Random(1);
        for (int i = 0; i < 100; i++) {
            long rolled = ChallengeClock.between(10, 18, random);
            assertTrue(rolled >= 10 && rolled <= 18, rolled + " is outside 10..18");
        }
        assertEquals(7, ChallengeClock.between(7, 3, random));
        assertEquals(4, ChallengeClock.between(4, 4, random));
    }

    @Test
    void firstPlayerToFinishWinsAndNobodyElseDoes() {
        ChallengeProgress progress = new ChallengeProgress();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        assertEquals(ChallengeProgress.Result.ADVANCED, progress.add(first, 19, 20));
        assertEquals(19, progress.score(first), 0);
        assertEquals(ChallengeProgress.Result.WON, progress.add(first, 1, 20));
        assertEquals(first, progress.winner());
        assertEquals(ChallengeProgress.Result.IGNORED, progress.add(second, 20, 20));
        assertEquals(ChallengeProgress.Result.IGNORED, progress.add(first, 5, 20));
        assertEquals(0, progress.score(second), 0);
    }

    @Test
    void travelFractionsAddUp() {
        ChallengeProgress progress = new ChallengeProgress();
        UUID player = UUID.randomUUID();
        assertEquals(ChallengeProgress.Result.ADVANCED, progress.add(player, 0.4, 1));
        assertEquals(ChallengeProgress.Result.ADVANCED, progress.add(player, 0.4, 1));
        assertEquals(ChallengeProgress.Result.WON, progress.add(player, 0.2, 1));
    }

    @Test
    void signalsMatchOnlyTheOpenObjective() {
        Objectives.Objective logs = new Objectives.Objective("oak-logs", "break", "break 10 oak logs", 10, List.of("oak_log"));
        assertEquals(1, Objectives.progress(logs, new Objectives.Signal("break", "oak_log", false, 1)), 0);
        assertEquals(0, Objectives.progress(logs, new Objectives.Signal("break", "stripped_oak_log", false, 1)), 0);
        assertEquals(0, Objectives.progress(logs, new Objectives.Signal("jump", null, false, 1)), 0);

        Objectives.Objective hunt = new Objectives.Objective("hunt", "kill", "kill a hostile mob", 1, List.of("hostile"));
        assertEquals(1, Objectives.progress(hunt, new Objectives.Signal("kill", "zombie", true, 1)), 0);
        assertEquals(0, Objectives.progress(hunt, new Objectives.Signal("kill", "pig", false, 1)), 0);

        Objectives.Objective zombie = new Objectives.Objective("zombie", "kill", "kill 1 zombie", 1, List.of("zombie"));
        assertEquals(1, Objectives.progress(zombie, new Objectives.Signal("kill", "zombie", true, 1)), 0);
        assertEquals(0, Objectives.progress(zombie, new Objectives.Signal("kill", "skeleton", true, 1)), 0);

        Objectives.Objective fish = new Objectives.Objective("fish", "fish", "catch a fish", 1,
                List.of("cod", "salmon", "pufferfish", "tropical_fish"));
        assertEquals(1, Objectives.progress(fish, new Objectives.Signal("fish", "cod", false, 1)), 0);
        assertEquals(0, Objectives.progress(fish, new Objectives.Signal("fish", "bowl", false, 1)), 0);

        Objectives.Objective any = new Objectives.Objective("anything", "fish", "catch anything", 1, List.of("any"));
        assertEquals(1, Objectives.progress(any, new Objectives.Signal("fish", "bowl", false, 1)), 0);
    }

    @Test
    void travelIgnoresTeleportsAndCanStayHorizontal() {
        assertEquals(3, TravelMath.step(3, 100, 0, true, 16), 0);
        assertEquals(0, TravelMath.step(0, 4, 0, true, 16), 0);
        assertEquals(5, TravelMath.step(3, 4, 0, false, 16), 0);
        assertEquals(0, TravelMath.step(20, 0, 0, true, 16), 0);
        assertEquals(0, TravelMath.step(0, 0, 0, true, 16), 0);
    }

    @Test
    void shiftClickCountsWhatTheGridCanMake() {
        Map<String, Integer> pickaxe = Map.of("diamond", 3, "stick", 2);
        assertEquals(1, CraftCounter.results(1, false, pickaxe, Map.of("diamond", 6, "stick", 4)));
        assertEquals(2, CraftCounter.results(1, true, pickaxe, Map.of("diamond", 6, "stick", 4)));
        assertEquals(1, CraftCounter.results(1, true, pickaxe, Map.of("diamond", 3, "stick", 1)));
        assertEquals(1, CraftCounter.results(1, true, pickaxe, Map.of()));
        assertEquals(4, CraftCounter.results(4, false, Map.of(), Map.of()));
    }

    @Test
    void weightedRollStaysInRangeAndSkipsZero() {
        List<RewardPool.Entry> pool = List.of(
                new RewardPool.Entry("coins", RewardPool.Kind.COINS, 55, 20, 60, ""),
                new RewardPool.Entry("off", RewardPool.Kind.COINS, 0, 1, 1, ""),
                new RewardPool.Entry("bonus-xp", RewardPool.Kind.BONUS_XP, 45, 30, 80, ""));
        Random zero = new Random() {
            @Override
            public int nextInt(int bound) {
                return 0;
            }
        };
        RewardPool.Roll first = RewardPool.pick(pool, zero);
        assertEquals("coins", first.entry().id());
        assertEquals(20, first.amount());
        int coins = 0;
        Random random = new Random(2);
        for (int i = 0; i < 2_000; i++) {
            RewardPool.Roll roll = RewardPool.pick(pool, random);
            assertNotEquals("off", roll.entry().id());
            assertTrue(roll.amount() >= roll.entry().min() && roll.amount() <= roll.entry().max());
            if (roll.entry().kind() == RewardPool.Kind.COINS) {
                coins++;
            }
        }
        assertTrue(coins > 900 && coins < 1_300, "coins were picked " + coins + " of 2000 times, weight is 55%");
        assertNull(RewardPool.pick(List.of(), random));
    }

    @Test
    void rewardLineUsesTheCoinSymbolAndGlyphsInTheSameParse() {
        Map<String, String> previous = Glyphs.symbols();
        try {
            Glyphs.updateSymbols(Map.of("coin_gold", "⛃", "logo", "★"));
            Currency.update("<white>:coin_gold:</white>", Currency.DEFAULT_FORMAT, "Coin", "Coins");
            String phrase = ChallengeText.fillReward("%xp% XP and %coins% :logo:", 15, 7, 0, 7);
            String line = ChallengeText.splice("<white><reward></white>", null, phrase);
            String plain = Text.plain(Text.parse(line));
            assertFalse(plain.contains(":coin_gold:"), plain);
            assertFalse(plain.contains(":logo:"), plain);
            assertTrue(plain.contains("⛃"), plain);
            assertTrue(plain.contains("★"), plain);
            assertTrue(plain.contains("15"), plain);
            assertTrue(plain.contains("7"), plain);
            assertTrue(plain.contains("Coins"), plain);
            assertEquals("15 XP and 7 Coins", ChallengeText.plainReward(15, 7, false));
        } finally {
            Glyphs.updateSymbols(previous);
            Currency.update(Currency.DEFAULT_SYMBOL, Currency.DEFAULT_FORMAT, "Coin", "Coins");
        }
    }

    @Test
    void jumpsInLiquidOnALadderOrInAVehicleDoNotCount() {
        assertTrue(ChallengeJumps.counts(false, false, false, false, false), "a jump on land counts");
        assertFalse(ChallengeJumps.counts(true, false, false, false, false), "flight");
        assertFalse(ChallengeJumps.counts(false, true, false, false, false), "elytra");
        assertFalse(ChallengeJumps.counts(false, false, true, false, false), "a minecart or other vehicle");
        assertFalse(ChallengeJumps.counts(false, false, false, true, false), "a ladder");
        assertFalse(ChallengeJumps.counts(false, false, false, false, true), "water or lava");
        assertTrue(ChallengeJumps.firstOfPair(null, 100));
        assertFalse(ChallengeJumps.firstOfPair(100, 100), "the jump event and the statistic on the same tick are one jump");
        assertFalse(ChallengeJumps.firstOfPair(100, 101), "the statistic on the next tick is still that jump");
        assertTrue(ChallengeJumps.firstOfPair(100, 102), "a jump two ticks later counts again");
        assertTrue(ChallengeJumps.firstOfPair(100, 104), "a ceiling tap a few ticks later counts");
    }

    @Test
    void onlyItemsSpawnedForThisChallengeCount() {
        FreshPickup fresh = new FreshPickup();
        UUID alreadyThere = UUID.randomUUID();
        UUID mined = UUID.randomUUID();
        UUID mobDrop = UUID.randomUUID();
        UUID thrown = UUID.randomUUID();
        UUID someoneElses = UUID.randomUUID();
        UUID spilled = UUID.randomUUID();
        UUID dispensed = UUID.randomUUID();
        assertFalse(fresh.counts(alreadyThere), "an item already on the ground was never allowed");
        fresh.allow(mined);
        fresh.allow(mobDrop);
        assertTrue(fresh.counts(mined), "a block broken during the challenge");
        assertTrue(fresh.counts(mobDrop), "a mob drop during the challenge");
        fresh.deny(thrown);
        fresh.deny(someoneElses);
        fresh.deny(spilled);
        fresh.deny(dispensed);
        fresh.allow(thrown);
        assertFalse(fresh.counts(thrown), "a drop and re-pickup stays denied");
        assertFalse(fresh.counts(someoneElses), "another player's drop");
        assertFalse(fresh.counts(spilled), "a chest broken before or during the challenge");
        assertFalse(fresh.counts(dispensed), "a dropper or dispenser");
        fresh.clear();
        assertFalse(fresh.counts(mined), "stopping and starting again forgets items from the last challenge");
    }

    @Test
    void storedItemsAreNotTheBlocksOwnDrop() {
        FreshPickup.Stack cobble = new FreshPickup.Stack("COBBLESTONE", 2);
        FreshPickup.Stack furnace = new FreshPickup.Stack("FURNACE", 1);
        FreshPickup.Stack pot = new FreshPickup.Stack("DECORATED_POT", 1);
        FreshPickup.Stack copperChest = new FreshPickup.Stack("COPPER_CHEST", 1);
        FreshPickup.Stack shelf = new FreshPickup.Stack("OAK_SHELF", 1);
        int[] fromFurnace = FreshPickup.unmatched(List.of(cobble), List.of(cobble, furnace));
        assertEquals(0, fromFurnace[0], "cobblestone that was inside the furnace");
        assertEquals(1, fromFurnace[1], "the furnace item is the block's own drop");
        int[] fromPot = FreshPickup.unmatched(List.of(cobble), List.of(cobble, pot));
        assertEquals(0, fromPot[0]);
        assertEquals(1, fromPot[1]);
        int[] fromChest = FreshPickup.unmatched(List.of(cobble), List.of(cobble, copperChest));
        assertEquals(0, fromChest[0], "a copper chest spills its contents");
        assertEquals(1, fromChest[1]);
        int[] fromShelf = FreshPickup.unmatched(List.of(cobble), List.of(cobble, shelf));
        assertEquals(0, fromShelf[0]);
        assertEquals(1, fromShelf[1]);
        int[] mined = FreshPickup.unmatched(List.of(), List.of(cobble));
        assertEquals(2, mined[0], "cobblestone from the block itself");
        int[] unread = FreshPickup.unmatched(null, List.of(cobble));
        assertEquals(2, unread[0]);
    }

    @Test
    void lootKeepsOnlyTheUnmatchedAmount() {
        FreshPickup.Stack held = new FreshPickup.Stack("ROTTEN_FLESH", 1);
        FreshPickup.Stack natural = new FreshPickup.Stack("ROTTEN_FLESH", 2);
        FreshPickup.Stack one = new FreshPickup.Stack("ROTTEN_FLESH", 1);
        int[] separate = FreshPickup.unmatched(List.of(held), List.of(natural, one));
        assertEquals(2, separate[0], "the natural stack");
        assertEquals(0, separate[1], "the held stack");
        int[] merged = FreshPickup.unmatched(List.of(held), List.of(new FreshPickup.Stack("ROTTEN_FLESH", 3)));
        assertEquals(2, merged[0], "a mixed stack counts only the part that was not held");
        assertEquals(0, FreshPickup.certain(List.of(new FreshPickup.Carried("ROTTEN_FLESH", 1, 0f))).size(),
                "drop chance 0 never falls, so it is not subtracted");
        assertEquals(0, FreshPickup.certain(List.of(new FreshPickup.Carried("ROTTEN_FLESH", 1, 0.085f))).size(),
                "the default chance is not treated as a drop that happened");
        assertEquals(1, FreshPickup.certain(List.of(new FreshPickup.Carried("ROTTEN_FLESH", 1, 2f))).getFirst().amount());
        int[] naturalOnly = FreshPickup.unmatched(FreshPickup.certain(List.of(new FreshPickup.Carried("ROTTEN_FLESH", 1, 0f))),
                List.of(one));
        assertEquals(1, naturalOnly[0], "one natural drop still counts when the held item did not fall");
    }

    @Test
    void aMergedStackCountsOnlyItsAllowedPortion() {
        FreshPickup fresh = new FreshPickup();
        UUID loot = UUID.randomUUID();
        UUID thrown = UUID.randomUUID();
        fresh.allow(loot, 2);
        fresh.deny(thrown);
        fresh.merge(loot, thrown);
        assertEquals(2, fresh.allowed(thrown), "the thrown stack absorbs the loot but only the loot counts");
        assertFalse(fresh.counts(loot));
    }

    @Test
    void aPartialPickupCreditsOnlyWhatEnteredTheInventory() {
        // Paper 26.3 sets the item stack to the amount entering the inventory.
        // getRemaining() is what stays on the ground and is not subtracted again.
        FreshPickup fresh = new FreshPickup();
        UUID oneOfFifteen = UUID.randomUUID();
        fresh.allow(oneOfFifteen, 15);
        assertEquals(1, fresh.take(oneOfFifteen, 1), "stack=1, remaining=14 credits 1");
        assertEquals(14, fresh.allowed(oneOfFifteen));
        UUID tenOfSixteen = UUID.randomUUID();
        fresh.allow(tenOfSixteen, 16);
        assertEquals(10, fresh.take(tenOfSixteen, 10), "stack=10, remaining=6 credits 10");
        assertEquals(6, fresh.allowed(tenOfSixteen));
        assertEquals(6, fresh.take(tenOfSixteen, 6));
        assertEquals(0, fresh.allowed(tenOfSixteen));
        assertFalse(fresh.counts(tenOfSixteen));
    }

    @Test
    void aBlockPlacedDuringTheRoundDoesNotCountWhenBroken() {
        PlacedBlocks placed = new PlacedBlocks();
        UUID world = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID other = UUID.fromString("22222222-2222-2222-2222-222222222222");
        assertFalse(placed.contains(world, 1, 2, 3));
        placed.add(world, 1, 2, 3);
        assertTrue(placed.contains(world, 1, 2, 3));
        assertFalse(placed.contains(other, 1, 2, 3), "the same coordinates in another world are a different block");
        assertTrue(PlacedBlocks.key(world, 1, 2, 3).startsWith(world.toString()));
        assertFalse(placed.contains(world, 1, 2, 4));
        placed.clear();
        assertFalse(placed.contains(world, 1, 2, 3));
        assertEquals(0, placed.size());
        placed.add(world, 4, 5, 6);
        placed.remove(world, 4, 5, 6);
        assertFalse(placed.contains(world, 4, 5, 6), "breaking the block frees the coordinate");
    }

    @Test
    void aStickyPullMovesTheMarkBackAndAChainDoesNotClobber() {
        PlacedBlocks placed = new PlacedBlocks();
        UUID world = UUID.randomUUID();
        placed.add(world, 1, 0, 0);
        int[] push = ChallengeListener.pistonDelta(BlockFace.EAST);
        placed.shift(world, List.of(new int[] {1, 0, 0}), push[0], push[1], push[2]);
        assertFalse(placed.contains(world, 1, 0, 0));
        assertTrue(placed.contains(world, 2, 0, 0));
        // Paper's retract event already reports the pull direction.
        int[] pull = ChallengeListener.pistonDelta(BlockFace.WEST);
        assertArrayEquals(new int[] {-1, 0, 0}, pull);
        placed.shift(world, List.of(new int[] {2, 0, 0}), pull[0], pull[1], pull[2]);
        assertTrue(placed.contains(world, 1, 0, 0), "the placed block is marked where the piston pulled it");
        assertFalse(placed.contains(world, 2, 0, 0), "the cell it was pushed to is free for a natural block");
        assertFalse(placed.contains(world, 3, 0, 0));

        placed.clear();
        placed.add(world, 0, 0, 0);
        placed.add(world, 1, 0, 0);
        placed.add(world, 2, 0, 0);
        placed.shift(world, List.of(new int[] {0, 0, 0}, new int[] {1, 0, 0}, new int[] {2, 0, 0}), 1, 0, 0);
        assertFalse(placed.contains(world, 0, 0, 0));
        assertTrue(placed.contains(world, 1, 0, 0));
        assertTrue(placed.contains(world, 2, 0, 0));
        assertTrue(placed.contains(world, 3, 0, 0));
        assertEquals(3, placed.size());
        placed.shift(world, List.of(new int[] {1, 0, 0}, new int[] {2, 0, 0}, new int[] {3, 0, 0}), -1, 0, 0);
        assertTrue(placed.contains(world, 0, 0, 0));
        assertTrue(placed.contains(world, 1, 0, 0));
        assertTrue(placed.contains(world, 2, 0, 0));
        assertFalse(placed.contains(world, 3, 0, 0));
        assertEquals(3, placed.size());
    }

    @Test
    void aDoorAndABedMarkBothHalves() {
        assertArrayEquals(new int[] {0, 1, 0}, ChallengeListener.otherHalfDelta(Bisected.Half.BOTTOM));
        assertArrayEquals(new int[] {0, -1, 0}, ChallengeListener.otherHalfDelta(Bisected.Half.TOP));
        assertArrayEquals(new int[] {0, 0, 1}, ChallengeListener.bedOtherHalf(Bed.Part.HEAD, BlockFace.NORTH));
        assertArrayEquals(new int[] {0, 0, -1}, ChallengeListener.bedOtherHalf(Bed.Part.FOOT, BlockFace.NORTH));

        PlacedBlocks placed = new PlacedBlocks();
        UUID world = UUID.randomUUID();
        int[] bottom = {4, 64, 8};
        int[] doorTop = ChallengeListener.otherHalfDelta(Bisected.Half.BOTTOM);
        int[] bedFoot = ChallengeListener.bedOtherHalf(Bed.Part.HEAD, BlockFace.NORTH);
        placed.add(world, bottom[0], bottom[1], bottom[2]);
        placed.add(world, bottom[0] + doorTop[0], bottom[1] + doorTop[1], bottom[2] + doorTop[2]);
        placed.add(world, 10, 64, 10);
        placed.add(world, 10 + bedFoot[0], 64 + bedFoot[1], 10 + bedFoot[2]);
        assertTrue(placed.contains(world, 4, 64, 8));
        assertTrue(placed.contains(world, 4, 65, 8), "the upper half of a door is marked too");
        assertTrue(placed.contains(world, 10, 64, 10));
        assertTrue(placed.contains(world, 10, 64, 11), "the other half of a bed is marked too");
        assertFalse(placed.contains(world, 5, 64, 8));
        assertEquals(4, placed.size());
    }

    @Test
    void lootDropsSkipWhatTheMobWasCarrying() {
        FreshPickup.Stack flesh = new FreshPickup.Stack("ROTTEN_FLESH", 1);
        FreshPickup.Stack cobble = new FreshPickup.Stack("COBBLESTONE", 16);
        FreshPickup.Stack feather = new FreshPickup.Stack("FEATHER", 2);
        FreshPickup.Stack chicken = new FreshPickup.Stack("CHICKEN", 1);
        int[] zombie = FreshPickup.unmatched(List.of(cobble), List.of(flesh, cobble));
        assertEquals(1, zombie[0], "rotten flesh is the loot table");
        assertEquals(0, zombie[1], "cobblestone the zombie picked up is equipment");
        int[] bird = FreshPickup.unmatched(List.of(), List.of(feather, chicken));
        assertEquals(2, bird[0]);
        assertEquals(1, bird[1], "a chicken's own drops still count");
        int[] stand = FreshPickup.unmatched(List.of(cobble), List.of(cobble));
        assertEquals(0, stand[0], "an armor stand only drops what it was wearing");
        assertFalse(FreshPickup.livingDropCounts(false, false, false, false), "an item frame");
        assertFalse(FreshPickup.livingDropCounts(true, true, false, false), "an armor stand");
        assertFalse(FreshPickup.livingDropCounts(false, false, true, false), "a chest boat or chest minecart");
        assertFalse(FreshPickup.livingDropCounts(true, false, false, true), "something the mob was holding");
        assertTrue(FreshPickup.livingDropCounts(true, false, false, false), "a chicken laying an egg");
    }

    @Test
    void bundledFileMatchesTheRequestedChallenges() {
        List<String> warnings = new ArrayList<>();
        ChallengeSettings settings = load(warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertTrue(settings.enabled());
        assertEquals(3 * Durations.MINUTE, settings.startDelayMs());
        assertEquals(10 * Durations.MINUTE, settings.minIntervalMs());
        assertEquals(18 * Durations.MINUTE, settings.maxIntervalMs());
        assertEquals(2 * Durations.MINUTE, settings.cooldownMs());
        assertEquals(5 * Durations.MINUTE, settings.durationMs());
        assertEquals(1, settings.minPlayers());
        assertEquals(50, settings.guaranteedXp());
        assertEquals(java.util.Set.of("survival", "adventure"), settings.modes());
        assertTrue(settings.worlds().isEmpty());
        assertFalse(settings.travelVehicles());
        assertEquals(16, settings.travelMaxStep(), 0);
        assertEquals(List.of("coins", "bonus-xp"), settings.rewards().stream().map(RewardPool.Entry::id).toList());
        assertEquals(List.of("jump", "oak-logs", "hunt", "diamond-pickaxe", "cobblestone", "fish", "travel"),
                settings.challenges().stream().map(ChallengeSettings.Def::id).toList());
        assertTrue(settings.challenges().stream().allMatch(ChallengeSettings.Def::enabled));

        Map<String, String> templates = objectiveTemplates();
        assertEquals("jump 20 times", ChallengeText.label("jump", 20, List.of(), templates));
        assertEquals("jump once", ChallengeText.label("jump", 1, List.of(), templates));
        assertEquals("break 10 oak logs", ChallengeText.label("break", 10, List.of("oak_log"), templates));
        assertEquals("kill a hostile mob", ChallengeText.label("kill", 1, List.of("hostile"), templates));
        assertEquals("craft 1 diamond pickaxe", ChallengeText.label("craft", 1, List.of("diamond_pickaxe"), templates));
        assertEquals("pick up 16 cobblestone", ChallengeText.label("collect", 16, List.of("cobblestone"), templates));
        assertEquals("catch a fish", ChallengeText.label("fish", 1,
                List.of("cod", "salmon", "pufferfish", "tropical_fish"), templates));
        assertEquals("travel 100 blocks", ChallengeText.label("travel", 100, List.of(), templates));
        assertEquals("5m", ChallengeText.clock(5 * Durations.MINUTE));
        assertEquals("12s", ChallengeText.clock(12_000));
    }

    @Test
    void brokenEntriesAreSkipped() throws Exception {
        YamlConfiguration bundled = bundled();
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString("""
                enabled: true
                start-delay: 0
                min-interval: 1s
                max-interval: 5m
                cooldown: soon
                duration: 5m
                challenges:
                  "bad name!":
                    type: jump
                    count: 1
                  nope:
                    type: dance
                    count: 1
                  empty:
                    type: break
                    count: 3
                  swapped:
                    type: collect
                    item: cobblestone
                    min: 8
                    max: 2
                  oak:
                    type: break
                    block: not_a_block
                    count: 1
                  logs:
                    type: break
                    blocks: [oak_log, not_a_block]
                    count: 2
                """);
        List<String> warnings = new ArrayList<>();
        ChallengeSettings settings = ChallengeSettings.parse(new Cfg("challenges.yml", user, bundled, warnings::add));
        assertEquals(List.of("swapped", "logs"), settings.challenges().stream().map(ChallengeSettings.Def::id).toList());
        ChallengeSettings.Def swapped = settings.byId("swapped");
        assertEquals(2, swapped.minCount());
        assertEquals(8, swapped.maxCount());
        assertEquals(10 * Durations.SECOND, settings.minIntervalMs());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("bad name")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("dance")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("soon")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("not_a_block")));
    }

    private static ChallengeSettings load(List<String> warnings) {
        YamlConfiguration bundled = bundled();
        return ChallengeSettings.parse(new Cfg("challenges.yml", bundled, bundled, warnings::add));
    }

    private static YamlConfiguration bundled() {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/challenges.yml"));
    }

    private static Map<String, String> objectiveTemplates() {
        YamlConfiguration messages = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages.yml"));
        Map<String, String> templates = new HashMap<>();
        for (String key : messages.getConfigurationSection("challenges").getKeys(false)) {
            if (key.startsWith("objective-")) {
                templates.put(key, messages.getString("challenges." + key));
            }
        }
        return templates;
    }
}
