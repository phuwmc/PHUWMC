package com.phuwmc.core.holograms.animated;

import com.phuwmc.core.holograms.animated.HoloModel.Clip;
import com.phuwmc.core.holograms.animated.HoloModel.Element;
import com.phuwmc.core.holograms.animated.HoloModel.Key;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Java port of studio/shared/holo-anim.js. The two must give identical results:
 * HoloAnimatorTest checks this class against studio/spec/animation-cases.json,
 * which is generated from the JavaScript version.
 */
public final class HoloAnimator {

    private static final double TAU = Math.PI * 2;
    private static final Pattern TOKEN = Pattern.compile("<[^<>]*>|\\\\.|[\\s\\S]");
    private static final String[] RAINBOW = {"#ff0000", "#ffff00", "#00ff00", "#00ffff", "#0000ff", "#ff00ff", "#ff0000"};

    private HoloAnimator() {
    }

    /** The animated state of an element: offsets in blocks, rotation in degrees, scale, opacity 0..1, text. */
    public record State(double[] offset, double[] rotation, double[] scale, double opacity, String text) {
    }

    static double ease(String name, double t) {
        switch (name) {
            case "sine": return 0.5 - 0.5 * Math.cos(Math.PI * t);
            case "ease-in": return t * t;
            case "ease-out": return 1 - (1 - t) * (1 - t);
            case "ease-in-out": return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
            case "back": {
                double c1 = 1.70158, c3 = c1 + 1;
                return 1 + c3 * Math.pow(t - 1, 3) + c1 * Math.pow(t - 1, 2);
            }
            case "bounce": {
                double n = 7.5625, d = 2.75;
                if (t < 1 / d) return n * t * t;
                if (t < 2 / d) { t -= 1.5 / d; return n * t * t + 0.75; }
                if (t < 2.5 / d) { t -= 2.25 / d; return n * t * t + 0.9375; }
                t -= 2.625 / d;
                return n * t * t + 0.984375;
            }
            case "elastic":
                if (t == 0) return 0;
                if (t == 1) return 1;
                return Math.pow(2, -10 * t) * Math.sin((t * 10 - 0.75) * (TAU / 3)) + 1;
            default: return t;
        }
    }

    static double clamp01(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    /** Clip progress 0..1, before easing. */
    public static double progress(Clip clip, double local) {
        double d = Math.max(1, clip.duration()) / Math.max(0.01, clip.speed());
        if (local <= 0) return 0;
        if (clip.loop().equals("once")) return clamp01(local / d);
        double cycle = d + Math.max(0, clip.gap());
        double c = Math.floor(local / cycle), w = local - c * cycle;
        double p = w >= d ? 1 : w / d;
        if (clip.loop().equals("pingpong") && ((long) c) % 2 == 1) p = 1 - p;
        return p;
    }

    private static int axis(String a) {
        return switch (a) {
            case "x" -> 0;
            case "z" -> 2;
            default -> 1;
        };
    }

    private static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(text);
        while (m.find()) out.add(m.group());
        return out;
    }

    private static boolean isTag(String t) {
        return t.length() > 1 && t.charAt(0) == '<' && !t.regionMatches(true, 0, "<glyph:", 0, 7);
    }

    public static int visibleLength(String text) {
        int n = 0;
        for (String t : tokens(text)) if (!isTag(t)) n++;
        return n;
    }

    public static String reveal(String text, int n) {
        StringBuilder out = new StringBuilder();
        int seen = 0;
        for (String t : tokens(text)) {
            if (isTag(t)) { out.append(t); continue; }
            if (seen < n) out.append(t);
            seen++;
        }
        return out.toString();
    }

    public static String fmt(double v) {
        double r = Math.round(v * 1000) / 1000.0 + 0.0;
        return String.format(Locale.ROOT, "%.3f", r);
    }

    private static String hex2(double v) {
        long r = Math.round(Math.max(0, Math.min(255, v)));
        return String.format(Locale.ROOT, "%02x", r);
    }

    private static String lerpColor(String a, String b, double t) {
        int pa = Integer.parseInt(a.replace("#", ""), 16), pb = Integer.parseInt(b.replace("#", ""), 16);
        StringBuilder s = new StringBuilder("#");
        for (int shift : new int[]{16, 8, 0}) {
            int ca = (pa >> shift) & 255, cb = (pb >> shift) & 255;
            s.append(hex2(ca + (cb - ca) * t));
        }
        return s.toString();
    }

    /**
     * @param tick     ticks since the hologram started
     * @param triggers clip index -> tick it was triggered (approach / click clips)
     */
    public static State evaluate(Element el, double tick, Map<Integer, Long> triggers) {
        double[] offset = {0, 0, 0}, rotation = {0, 0, 0}, scale = {1, 1, 1};
        double opacity = 1;
        String text = el.type().equals("text") ? el.text() : null;
        List<Clip> clips = el.animations();
        for (int i = 0; i < clips.size(); i++) {
            Clip clip = clips.get(i);
            if (!clip.enabled()) continue;
            double base = clip.start();
            boolean triggered = clip.trigger().equals("approach") || clip.trigger().equals("click");
            boolean waiting = false;
            if (triggered) {
                Long t = triggers == null ? null : triggers.get(i);
                if (t == null) waiting = true; else base += t;
            }
            double local = waiting ? 0 : tick - base;
            double e = ease(clip.easing(), progress(clip, local));
            int ax = axis(clip.axis());
            switch (clip.type()) {
                case "float" -> offset[ax] += (clip.amplitude() == null ? 0.1 : clip.amplitude()) * Math.sin(TAU * e);
                case "spin" -> rotation[ax] += (clip.degrees() == null ? 360 : clip.degrees()) * e;
                case "bounce" -> offset[1] += (clip.height() == null ? 0.25 : clip.height()) * 4 * e * (1 - e);
                case "pulse" -> {
                    double from = clip.from() == null ? 1 : clip.from(), to = clip.to() == null ? 1.2 : clip.to();
                    double f = from + (to - from) * (0.5 - 0.5 * Math.cos(TAU * e));
                    for (int k = 0; k < 3; k++) scale[k] *= f;
                }
                case "grow" -> {
                    double from = clip.from() == null ? 0 : clip.from(), to = clip.to() == null ? 1 : clip.to();
                    double f = from + (to - from) * e;
                    for (int k = 0; k < 3; k++) scale[k] *= f;
                }
                case "fade" -> {
                    double from = clip.from() == null ? 0 : clip.from(), to = clip.to() == null ? 255 : clip.to();
                    opacity *= (from + (to - from) * e) / 255;
                }
                case "move" -> {
                    List<double[]> pts = clip.points().isEmpty() ? List.of(new double[]{0, 0, 0}) : clip.points();
                    if (pts.size() == 1) {
                        for (int k = 0; k < 3; k++) offset[k] += pts.get(0)[k];
                    } else {
                        double f = e * (pts.size() - 1);
                        int j = (int) Math.min(pts.size() - 2, Math.floor(f));
                        double t = f - j;
                        for (int k = 0; k < 3; k++) offset[k] += pts.get(j)[k] + (pts.get(j + 1)[k] - pts.get(j)[k]) * t;
                    }
                }
                case "keyframes" -> {
                    List<Key> keys = new ArrayList<>(clip.keys());
                    keys.sort((a, b) -> Double.compare(a.t(), b.t()));
                    double[] pos = interpolate(keys, e, 0);
                    if (pos != null) for (int k = 0; k < 3; k++) offset[k] += pos[k];
                    double[] rot = interpolate(keys, e, 1);
                    if (rot != null) for (int k = 0; k < 3; k++) rotation[k] += rot[k];
                    double[] sc = interpolate(keys, e, 2);
                    if (sc != null) for (int k = 0; k < 3; k++) scale[k] *= sc[k];
                    double[] op = interpolate(keys, e, 3);
                    if (op != null) opacity *= op[0] / 255;
                }
                case "typewriter" -> {
                    if (text != null) text = reveal(text, (int) Math.floor(e * visibleLength(text) + 1e-9));
                }
                case "rainbow" -> {
                    if (text != null) text = "<gradient:" + String.join(":", RAINBOW) + ":" + fmt(e * 2 - 1) + ">" + text + "</gradient>";
                }
                case "colorcycle" -> {
                    if (text != null) {
                        List<String> cols = clip.colors().isEmpty() ? List.of("#55e6ff", "#aa55ff") : clip.colors();
                        double f = e * cols.size();
                        int j = (int) (Math.floor(f) % cols.size());
                        double t = f - Math.floor(f);
                        text = "<color:" + lerpColor(cols.get(j), cols.get((j + 1) % cols.size()), t) + ">" + text + "</color>";
                    }
                }
                default -> {
                }
            }
        }
        return new State(offset, rotation, scale, clamp01(opacity), text);
    }

    /** prop: 0 position, 1 rotation, 2 scale, 3 opacity. Null when no key sets the property. */
    private static double[] interpolate(List<Key> keys, double e, int prop) {
        List<Key> ks = new ArrayList<>();
        for (Key k : keys) if (value(k, prop) != null) ks.add(k);
        if (ks.isEmpty()) return null;
        if (e <= ks.get(0).t()) return value(ks.get(0), prop);
        if (e >= ks.get(ks.size() - 1).t()) return value(ks.get(ks.size() - 1), prop);
        int j = 0;
        while (ks.get(j + 1).t() < e) j++;
        Key a = ks.get(j), b = ks.get(j + 1);
        double t = (e - a.t()) / Math.max(1e-9, b.t() - a.t());
        double[] va = value(a, prop), vb = value(b, prop), out = new double[va.length];
        for (int k = 0; k < va.length; k++) out[k] = va[k] + (vb[k] - va[k]) * t;
        return out;
    }

    private static double[] value(Key k, int prop) {
        return switch (prop) {
            case 0 -> k.position();
            case 1 -> k.rotation();
            case 2 -> k.scale();
            default -> k.opacity() == null ? null : new double[]{k.opacity()};
        };
    }
}
