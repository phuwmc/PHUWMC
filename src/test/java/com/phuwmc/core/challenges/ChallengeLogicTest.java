package com.phuwmc.core.challenges;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Currency;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Glyphs;
import com.phuwmc.core.core.Text;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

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
    void answersForgiveCapitalsSpacesAndPunctuation() {
        Set<String> end = Answers.accepted(List.of("The End", "end", " ", "END"));
        assertEquals(Set.of("the end", "end"), end);
        assertTrue(Answers.correct("the end", end));
        assertTrue(Answers.correct("  THE   End.  ", end));
        assertTrue(Answers.correct("\"The End\"!", end));
        assertFalse(Answers.correct("the ender", end));
        assertFalse(Answers.correct("it is the end", end), "the whole message has to be the answer");
        assertFalse(Answers.correct("", end));
        assertFalse(Answers.correct(null, end));
        assertFalse(Answers.correct("/end", end), "a command is never an answer");
        assertFalse(Answers.correct("  /the end", end));
    }

    @Test
    void numbersMatchHoweverTheyAreWritten() {
        Set<String> a = Answers.accepted(List.of("120"));
        assertTrue(Answers.correct("120", a));
        assertTrue(Answers.correct(" 120. ", a));
        assertTrue(Answers.correct("120.0", a));
        assertTrue(Answers.correct("+120", a));
        assertFalse(Answers.correct("1200", a));
        assertFalse(Answers.correct("12", a));
        assertTrue(Answers.correct("1,000", Answers.accepted(List.of("1000"))));
        assertTrue(Answers.correct("0", Answers.accepted(List.of("0"))));
        assertEquals("-5", Answers.normalise("-5"));
        assertEquals("2.5", Answers.normalise("2.50"));
    }

    @Test
    void madeUpSumsAreRightAndNeverNegative() {
        MathQuestions.Rules rules = new MathQuestions.Rules(true, 5, List.of("add", "subtract", "multiply"), 100, 12);
        Random random = new Random(7);
        Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < 500; i++) {
            MathQuestions.Sum s = MathQuestions.make(rules, random);
            seen.add(s.symbol());
            long expected = switch (s.symbol()) {
                case "+" -> s.a() + s.b();
                case "-" -> s.a() - s.b();
                default -> (long) s.a() * s.b();
            };
            assertEquals(expected, s.answer(), s.a() + " " + s.symbol() + " " + s.b());
            assertTrue(s.answer() >= 0, "no negative answers");
            if (s.symbol().equals("x")) {
                assertTrue(s.a() >= 2 && s.a() <= 12 && s.b() >= 2 && s.b() <= 12, s.a() + " x " + s.b());
            } else {
                assertTrue(s.a() >= 1 && s.a() <= 100 && s.b() >= 1 && s.b() <= 100);
            }
        }
        assertEquals(Set.of("+", "-", "x"), seen);
        assertEquals("+", MathQuestions.make(new MathQuestions.Rules(true, 1, List.of(), 10, 10), random).symbol());
    }

    @Test
    void bundledFileHasQuestionsAnyoneCanWin() {
        List<String> warnings = new ArrayList<>();
        ChallengeSettings settings = load(warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertTrue(settings.enabled());
        assertEquals(3 * Durations.MINUTE, settings.startDelayMs());
        assertEquals(10 * Durations.MINUTE, settings.minIntervalMs());
        assertEquals(18 * Durations.MINUTE, settings.maxIntervalMs());
        assertEquals(2 * Durations.MINUTE, settings.cooldownMs());
        assertEquals(Durations.MINUTE, settings.durationMs());
        assertEquals(1, settings.minPlayers());
        assertEquals(50, settings.guaranteedXp());
        assertEquals(Set.of("survival", "adventure", "creative"), settings.modes());
        assertTrue(settings.worlds().isEmpty());
        assertEquals(List.of("coins", "bonus-xp"), settings.rewards().stream().map(RewardPool.Entry::id).toList());
        assertTrue(settings.math().enabled());
        assertEquals(List.of("add", "subtract", "multiply"), settings.math().operations());
        assertTrue(settings.questions().size() >= 20, "a real pool of questions");
        assertEquals(settings.questions().size() + 1, settings.pool());
        for (ChallengeSettings.Question q : settings.questions()) {
            assertTrue(q.enabled(), q.id());
            assertFalse(q.text().isBlank(), q.id());
            assertFalse(q.answers().isEmpty(), q.id());
            assertTrue(Answers.correct(q.shown().toUpperCase() + " ", q.answers()), q.id() + ": the answer shown wins it");
        }
        ChallengeSettings.Question dragon = settings.byId("ender-dragon");
        assertTrue(Answers.correct("The End", dragon.answers()));
        assertTrue(Answers.correct("end", dragon.answers()));
        assertEquals("5m", ChallengeText.clock(5 * Durations.MINUTE));
        assertEquals("12s", ChallengeText.clock(12_000));
        YamlConfiguration messages = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages.yml"));
        for (String key : List.of("question", "correct", "timeout", "question-stopped", "question-open", "math-question", "status-question")) {
            assertTrue(messages.isSet("challenges." + key), "messages.yml has challenges." + key);
        }
    }

    @Test
    void brokenQuestionsAreSkippedAndAnOldFileStillWorks() throws Exception {
        YamlConfiguration bundled = bundled();
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString("""
                enabled: true
                start-delay: 0
                min-interval: 1s
                max-interval: 5m
                cooldown: soon
                time-limit: 30s
                math:
                  enabled: true
                  weight: 3
                  operations: [add, divide]
                questions:
                  "bad name!":
                    question: "x?"
                    answers: ["y"]
                  no-question:
                    answers: ["y"]
                  no-answers:
                    question: "Why?"
                    answers: []
                  one:
                    question: "What is 1 + 1?"
                    answer: 2
                    time-limit: 45s
                  many:
                    question: "Colour of grass?"
                    answers: [Green, " GREEN ", lime]
                    weight: 4
                    enabled: false
                  short:
                    question: "Quick?"
                    answers: [yes]
                    time-limit: 2s
                """);
        List<String> warnings = new ArrayList<>();
        ChallengeSettings settings = ChallengeSettings.parse(new Cfg("challenges.yml", user, bundled, warnings::add));
        assertEquals(List.of("one", "many", "short"), settings.questions().stream().map(ChallengeSettings.Question::id).toList());
        ChallengeSettings.Question one = settings.byId("ONE");
        assertEquals(Set.of("2"), one.answers());
        assertEquals(45_000, one.timeMs());
        ChallengeSettings.Question many = settings.byId("many");
        assertEquals(Set.of("green", "lime"), many.answers());
        assertEquals("Green", many.shown());
        assertEquals(4, many.weight());
        assertFalse(many.enabled());
        assertEquals(0, settings.byId("short").timeMs(), "a time limit under 10s falls back to the general one");
        assertEquals(List.of("one", "short"), settings.enabledQuestions().stream().map(ChallengeSettings.Question::id).toList());
        assertEquals(3, settings.pool());
        assertEquals(List.of("add"), settings.math().operations());
        assertEquals(30_000, settings.durationMs());
        assertEquals(10 * Durations.SECOND, settings.minIntervalMs());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("bad name")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("no-question")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("no-answers")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("divide")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("soon")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("short.time-limit")));

        // A challenges.yml from before the change: its action challenges are ignored, the built-in questions are used.
        YamlConfiguration old = new YamlConfiguration();
        old.loadFromString("""
                enabled: true
                duration: 5m
                boss-bar: true
                challenges:
                  jump:
                    type: jump
                    count: 20
                """);
        List<String> oldWarnings = new ArrayList<>();
        ChallengeSettings fromOld = ChallengeSettings.parse(new Cfg("challenges.yml", old, bundled, oldWarnings::add));
        assertTrue(fromOld.questions().size() >= 20);
        assertEquals(Durations.MINUTE, fromOld.durationMs(), "the old 5-minute duration is not a time limit for answering");
        assertTrue(oldWarnings.stream().anyMatch(w -> w.contains("no longer used")), oldWarnings.toString());
    }

    @Test
    void anOldFileGetsTheQuestionsAppendedOnce() throws Exception {
        String bundled = java.nio.file.Files.readString(new File("src/main/resources/challenges.yml").toPath());
        String old = "enabled: true\nduration: 5m\nchallenges:\n  jump:\n    type: jump\n    count: 20\n";
        String updated = ChallengesUpgrade.withQuestions(old, bundled);
        assertNotNull(updated);
        assertTrue(updated.startsWith(old), "nothing already in the file changes");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(updated);
        assertEquals("60s", y.getString("time-limit"));
        assertTrue(y.getBoolean("math.enabled"));
        assertTrue(y.getConfigurationSection("questions").getKeys(false).size() >= 20);
        assertNull(ChallengesUpgrade.withQuestions(updated, bundled), "only once");
        assertNull(ChallengesUpgrade.withQuestions(bundled, bundled), "a current file is left alone");
        assertNull(ChallengesUpgrade.withQuestions("a: [", bundled), "broken YAML is not touched");
    }

    private static ChallengeSettings load(List<String> warnings) {
        YamlConfiguration bundled = bundled();
        return ChallengeSettings.parse(new Cfg("challenges.yml", bundled, bundled, warnings::add));
    }

    private static YamlConfiguration bundled() {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/challenges.yml"));
    }
}
