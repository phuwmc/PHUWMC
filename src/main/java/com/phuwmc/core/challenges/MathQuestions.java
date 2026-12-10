package com.phuwmc.core.challenges;

import java.util.List;
import java.util.Random;

/** Sums made up on the spot, so the maths questions never run out or repeat in order. */
public final class MathQuestions {

    /**
     * @param weight      how often a made-up sum is asked, next to the weights of the written questions (0 = never)
     * @param operations  any of add, subtract, multiply
     * @param addMax      the largest number in an addition or subtraction
     * @param multiplyMax the largest number in a multiplication
     */
    public record Rules(boolean enabled, int weight, List<String> operations, int addMax, int multiplyMax) {
    }

    public record Sum(int a, String symbol, int b, long answer) {
    }

    private MathQuestions() {
    }

    public static Sum make(Rules rules, Random random) {
        List<String> ops = rules.operations().isEmpty() ? List.of("add") : rules.operations();
        String op = ops.get(random.nextInt(ops.size()));
        switch (op) {
            case "multiply" -> {
                int a = 2 + random.nextInt(Math.max(1, rules.multiplyMax() - 1));
                int b = 2 + random.nextInt(Math.max(1, rules.multiplyMax() - 1));
                return new Sum(a, "x", b, (long) a * b);
            }
            case "subtract" -> {
                int a = 1 + random.nextInt(Math.max(1, rules.addMax()));
                int b = 1 + random.nextInt(Math.max(1, rules.addMax()));
                // Never a negative answer: the larger number goes first.
                return new Sum(Math.max(a, b), "-", Math.min(a, b), Math.abs(a - b));
            }
            default -> {
                int a = 1 + random.nextInt(Math.max(1, rules.addMax()));
                int b = 1 + random.nextInt(Math.max(1, rules.addMax()));
                return new Sum(a, "+", b, (long) a + b);
            }
        }
    }
}
