package com.phuwmc.core.minigames.trivia;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Trivia: a Minecraft question, five blocks in the hotbar, place the right one on the floor. A
 * wrong block or no block is out, and so is the slowest right answer. Last one left wins.
 * Settings and the questions are in trivia.yml.
 */
public final class TriviaGame extends SimpleGame<TriviaGame.Settings> {

    public static final String ID = "trivia";

    /** One question: its text, the block that answers it, and (if given) its own wrong blocks. */
    public record Question(String text, Material answer, List<Material> wrong) {
    }

    public record Settings(int startCountdown, int maxSeconds, int spinTicks, int answerSeconds, int minAnswerSeconds,
                           int gapTicks, boolean wrongIsOut, boolean slowestIsOut, boolean lightning, List<Question> questions,
                           List<Material> pool) {

        static Settings from(Cfg c) {
            List<Question> questions = new ArrayList<>();
            List<Material> pool = new ArrayList<>();
            for (Map<?, ?> q : c.mapList("questions")) {
                Object text = q.get("question"), answer = q.get("answer");
                Material m = answer == null ? null : block(String.valueOf(answer));
                if (text == null || String.valueOf(text).isBlank() || m == null) {
                    c.warn("questions: one needs a \"question\" and an \"answer\" that is a block you can hold and place"
                            + (answer == null ? "" : " (\"" + answer + "\" isn't)") + ". Left out.");
                    continue;
                }
                List<Material> wrong = new ArrayList<>();
                if (q.get("wrong") instanceof List<?> list) {
                    for (Object o : list) {
                        Material w = block(String.valueOf(o));
                        if (w == null || w == m) {
                            c.warn("questions: \"" + o + "\" (a wrong answer to \"" + text + "\") isn't a block you can place, or is the answer. Left out.");
                        } else if (!wrong.contains(w)) {
                            wrong.add(w);
                        }
                    }
                }
                questions.add(new Question(String.valueOf(text), m, List.copyOf(wrong)));
                if (!pool.contains(m)) {
                    pool.add(m);
                }
            }
            if (questions.isEmpty()) {
                c.warn("questions: there are none, so Trivia can't be played.");
            }
            return new Settings(c.integer("start-countdown-seconds", 3, 60), c.integer("max-seconds", 60, 3600),
                    (int) Math.round(c.decimal("spin-seconds", 0.0, 10.0) * 20), c.integer("answer-seconds", 3, 120),
                    c.integer("fastest-answer-seconds", 3, 120), (int) Math.round(c.decimal("gap-seconds", 0.5, 20.0) * 20),
                    c.bool("wrong-answer-is-out"), c.bool("slowest-is-out"), c.bool("lightning"), List.copyOf(questions), List.copyOf(pool));
        }

        static Material block(String name) {
            Material m = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
            return m != null && m.isBlock() && m.isItem() && !m.isAir() ? m : null;
        }
    }

    public TriviaGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false)), true);
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new TriviaMatch(minigames, this, arena);
    }
}
