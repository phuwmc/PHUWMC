package com.phuwmc.core.music;

import java.util.List;
import java.util.Locale;

/**
 * Turns a Note Block Studio note into a Minecraft sound and pitch.
 *
 * Note Block Studio's 16 instruments are Minecraft's own note block sounds, in this order. Keys
 * are piano keys 0..87; a note block plays two octaves, F#3 (key 33, pitch 0.5) to F#5 (key 57,
 * pitch 2.0), and Minecraft can't play a sound outside 0.5..2.0. A note outside that range is moved
 * by whole octaves into it, so it keeps its note name (what Note Block Studio's own
 * "Minecraft range" export does too).
 */
public final class NoteSounds {

    /** The vanilla instruments, by Note Block Studio's index: the end of their sound name (block.note_block.*). */
    public static final List<String> VANILLA = List.of("harp", "bass", "basedrum", "snare", "hat", "guitar", "flute", "bell",
            "chime", "xylophone", "iron_xylophone", "cow_bell", "didgeridoo", "bit", "banjo", "pling");

    private NoteSounds() {
    }

    /**
     * The sound for an instrument: a vanilla note block sound, or for a custom instrument its sound
     * file when that names a Minecraft sound (like "entity.cat.ambient" or "minecraft:block.bell.use"),
     * and otherwise the harp (custom .ogg files would need a resource pack).
     */
    public static String sound(NbsSong song, int instrument) {
        if (instrument < song.vanillaInstruments() && instrument < VANILLA.size()) {
            return "minecraft:block.note_block." + VANILLA.get(instrument);
        }
        int c = instrument - song.vanillaInstruments();
        if (c >= 0 && c < song.custom().size()) {
            String named = minecraftSound(song.custom().get(c).file());
            if (named != null) {
                return named;
            }
            named = minecraftSound(song.custom().get(c).name());
            if (named != null) {
                return named;
            }
        }
        return "minecraft:block.note_block.harp";
    }

    /** A custom instrument's file or name as a Minecraft sound id, or null when it is an .ogg file. */
    static String minecraftSound(String raw) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replace('\\', '/');
        if (s.endsWith(".ogg") || s.contains("/") || !s.matches("([a-z0-9_.-]+:)?[a-z0-9_.-]+") || !s.contains(".")) {
            return null;
        }
        return s.contains(":") ? s : "minecraft:" + s;
    }

    /** True when the custom instrument at this index could not be played as itself (it falls back to the harp). */
    public static boolean replaced(NbsSong song, int instrument) {
        if (instrument < song.vanillaInstruments()) {
            return instrument >= VANILLA.size();
        }
        int c = instrument - song.vanillaInstruments();
        return c < 0 || c >= song.custom().size()
                || minecraftSound(song.custom().get(c).file()) == null && minecraftSound(song.custom().get(c).name()) == null;
    }

    /**
     * The pitch to play a key at (0.5..2.0). @param key 0..87, @param fine cents,
     * @param customKey for custom instruments the key their sound is recorded at (45 for the vanilla ones)
     */
    public static float pitch(int key, int fine, int customKey) {
        double semis = key - customKey + fine / 100.0;
        while (semis < -12) {
            semis += 12;
        }
        while (semis > 12) {
            semis -= 12;
        }
        return (float) Math.pow(2, semis / 12.0);
    }

    /** The pitch of one note of a song. */
    public static float pitch(NbsSong song, int note) {
        int instrument = song.inst()[note] & 0xFF;
        int c = instrument - song.vanillaInstruments();
        int base = c >= 0 && c < song.custom().size() ? song.custom().get(c).key() : 45;
        return pitch(song.key()[note], song.fine()[note], base);
    }
}
