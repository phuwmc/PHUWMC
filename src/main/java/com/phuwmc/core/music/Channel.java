package com.phuwmc.core.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * One stream of music that a group of players hears together: the lobby, a world, a region, or one
 * match. It keeps its own place in its playlist and in the current song, so a player who walks in
 * hears the song from where it is, not from the start.
 *
 * Time is kept in song ticks as a fraction: every server tick (1/20 s) moves it on by tempo / 20, and
 * the notes of every song tick passed are played. Songs faster than 20 ticks a second play several
 * song ticks in one server tick; notes can't be closer together than a server tick (50 ms).
 */
final class Channel {

    /** What to play: the songs (ids) and whether to shuffle them. */
    record Playlist(List<String> songs, boolean shuffle) {
        static final Playlist NONE = new Playlist(List.of(), false);

        boolean empty() {
            return songs.isEmpty();
        }
    }

    /** One note to play now. */
    record Note(String sound, float volume, float pitch, float pan) {
    }

    final String key;
    Playlist playlist;
    private List<String> order = new ArrayList<>();
    private int index = -1;
    NbsSong song;
    double position;
    private int nextNote;
    /** The current song's sound per instrument, worked out once. */
    private String[] sounds = new String[256];
    /** Server ticks of quiet left before the next song. */
    private int gap;
    boolean paused;
    /** Stopped by an admin: quiet until /music resume, skip or play. */
    boolean stopped;
    /** Server ticks since anyone listened (a match's channel goes when it has been empty a while). */
    int idle;

    Channel(String key, Playlist playlist) {
        this.key = key;
        this.playlist = playlist;
    }

    /** A new playlist (after a reload): the current song keeps playing if it is still in it. */
    void playlist(Playlist next) {
        if (next.equals(playlist)) {
            return;
        }
        playlist = next;
        order = new ArrayList<>();
        index = -1;
        if (song != null && !next.songs().contains(song.id())) {
            song = null;
        }
    }

    /** Moves on one server tick; the notes that start in it go to {@code out}. */
    void tick(MusicLibrary library, int gapTicks, List<Note> out) {
        if (paused || stopped) {
            return;
        }
        if (song == null) {
            if (gap > 0) {
                gap--;
                return;
            }
            next(library);
            if (song == null) {
                return;
            }
        }
        // Every song tick up to where the song is now sounds (all of them, if the song is faster than 20 a second).
        int upTo = (int) Math.floor(position);
        int[] ticks = song.ticks();
        while (nextNote < ticks.length && ticks[nextNote] <= upTo) {
            int n = nextNote++;
            int instrument = song.inst()[n] & 0xFF;
            String sound = sounds[instrument];
            if (sound == null) {
                sound = sounds[instrument] = NoteSounds.sound(song, instrument);
            }
            out.add(new Note(sound, song.volume()[n], NoteSounds.pitch(song, n), song.pan()[n]));
        }
        position += song.tempo() / 20.0;
        if (position >= song.length() && nextNote >= ticks.length) {
            song = null;
            gap = gapTicks;
        }
    }

    /** The next song of the playlist (skipping files that are gone), or none. */
    void next(MusicLibrary library) {
        song = null;
        position = 0;
        nextNote = 0;
        List<String> songs = playlist.songs();
        if (songs.isEmpty()) {
            return;
        }
        for (int tries = 0; tries <= songs.size(); tries++) {
            index++;
            if (index >= order.size()) {
                String last = order.isEmpty() ? null : order.getLast();
                order = new ArrayList<>(songs);
                if (playlist.shuffle()) {
                    Collections.shuffle(order, ThreadLocalRandom.current());
                    // Don't play the same song twice in a row across a reshuffle.
                    if (order.size() > 1 && order.getFirst().equals(last)) {
                        Collections.swap(order, 0, 1 + ThreadLocalRandom.current().nextInt(order.size() - 1));
                    }
                }
                index = 0;
            }
            NbsSong found = library.get(order.get(index));
            if (found != null && found.notes() > 0) {
                song = found;
                sounds = new String[256];
                return;
            }
        }
    }

    /** Plays this song now, from the start (it stays in the playlist's place). */
    void play(NbsSong s) {
        song = s;
        sounds = new String[256];
        position = 0;
        nextNote = 0;
        gap = 0;
        stopped = false;
        paused = false;
    }

    /** Jumps to a point of the current song (used in tests and by /music info). */
    void seek(double tick) {
        if (song == null) {
            return;
        }
        position = Math.max(0, Math.min(tick, song.length()));
        nextNote = song.firstNoteAt((int) Math.ceil(position));
    }

    /** Seconds into the current song. */
    double seconds() {
        return song == null ? 0 : position / song.tempo();
    }
}
