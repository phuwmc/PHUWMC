package com.phuwmc.core.cosmetics;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the particles of a made win or kill effect are, tick by tick: offsets from where the player stood, in blocks.
 * The Studio's preview (studio-web/src/lib/particles.ts) uses the same sums, so what is made there is what is seen here.
 */
final class Shapes {

    /** How long it goes on, in ticks. */
    static int length(String kind) {
        return kind.equals("win") ? 60 : 20;
    }

    private Shapes() {
    }

    /** random gives 0 to 1. */
    static List<double[]> at(String motion, int t, int amount, java.util.function.DoubleSupplier random) {
        List<double[]> out = new ArrayList<>();
        switch (motion) {
            case "BURST" -> {
                int step = t % 20;
                if (step < 12 && step % 2 == 0) {
                    int n = amount * 6;
                    double r = 0.3 + step * 0.17;
                    for (int i = 0; i < n; i++) {
                        double y = 1 - 2 * (i + 0.5) / n, a = i * 2.399963, flat = Math.sqrt(1 - y * y);
                        out.add(new double[]{Math.cos(a) * flat * r, 1 + y * r, Math.sin(a) * flat * r});
                    }
                }
            }
            case "RING" -> {
                int step = t % 20;
                if (step % 2 == 0) {
                    int n = amount * 8;
                    double r = 0.4 + step * 0.13;
                    for (int i = 0; i < n; i++) {
                        double a = i * 2 * Math.PI / n;
                        out.add(new double[]{Math.cos(a) * r, 0.2, Math.sin(a) * r});
                    }
                }
            }
            case "FOUNTAIN" -> {
                for (int i = 0; i < amount * 2; i++) {
                    double a = random.getAsDouble() * 2 * Math.PI, p = random.getAsDouble();
                    out.add(new double[]{Math.cos(a) * p * 1.4, 0.3 + 9 * p * (1 - p), Math.sin(a) * p * 1.4});
                }
            }
            case "SPIRAL" -> {
                int arms = Math.min(4, amount);
                for (int k = 0; k < arms; k++) {
                    for (int s = 0; s < 2; s++) {
                        double step = t % 20 + s / 2.0, a = (t + s / 2.0) * 0.45 + k * 2 * Math.PI / arms;
                        out.add(new double[]{Math.cos(a) * 0.9, step * 0.14, Math.sin(a) * 0.9});
                    }
                }
            }
            case "RAIN" -> {
                for (int i = 0; i < amount * 2; i++) {
                    double a = random.getAsDouble() * 2 * Math.PI, r = Math.sqrt(random.getAsDouble()) * 1.5;
                    out.add(new double[]{Math.cos(a) * r, 0.2 + 2.8 * random.getAsDouble(), Math.sin(a) * r});
                }
            }
            default -> {
                // nothing
            }
        }
        return out;
    }
}
