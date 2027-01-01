package com.phuwmc.core.minigames.hunters;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleBiFunction;

/** Picks places at random that are not close to each other. */
final class Spread {

    private Spread() {
    }

    /**
     * The same places with {@code count} of them first that are at least {@code far} apart from each other. When there are
     * none so far apart, the distance is made smaller until there are, so the count is always reached.
     *
     * @param shuffled the places in a random order, which decides what is picked
     */
    static <T> List<T> first(List<T> shuffled, int count, double far, ToDoubleBiFunction<T, T> distance) {
        if (count < 2 || count >= shuffled.size()) {
            return shuffled;
        }
        for (double d = far; d >= 1.0; d *= 0.9) {
            for (int start = 0; start < shuffled.size(); start++) {
                List<T> picked = new ArrayList<>();
                for (int i = 0; i < shuffled.size() && picked.size() < count; i++) {
                    T place = shuffled.get((start + i) % shuffled.size());
                    double apart = d;
                    if (picked.stream().allMatch(p -> distance.applyAsDouble(p, place) >= apart)) {
                        picked.add(place);
                    }
                }
                if (picked.size() == count) {
                    List<T> out = new ArrayList<>(picked);
                    shuffled.stream().filter(p -> !picked.contains(p)).forEach(out::add);
                    return out;
                }
            }
        }
        return shuffled;
    }
}
