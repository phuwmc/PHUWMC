package com.phuwmc.core.network;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Which events of the other servers were handled already. An event can become visible after one with a higher number (two
 * servers write at the same moment), so the last {@link #LOOK_BACK} numbers are read again each time and only the new ones
 * are taken: every event is handled once, and none is skipped.
 */
final class Inbox {

    static final int LOOK_BACK = 50;

    private final long start;
    private long newest;
    private final TreeSet<Long> taken = new TreeSet<>();

    /** @param start the newest event when this server started: what came before is not for it */
    Inbox(long start) {
        this.start = start;
        this.newest = start;
    }

    /** Read the events with a higher number than this. */
    synchronized long after() {
        return Math.max(start, newest - LOOK_BACK);
    }

    /** The ones of a reading that were not handled yet, in order. */
    synchronized List<Network.Event> take(List<Network.Event> read) {
        List<Network.Event> out = new ArrayList<>();
        for (Network.Event e : read) {
            if (e.id() > start && taken.add(e.id())) {
                out.add(e);
                newest = Math.max(newest, e.id());
            }
        }
        taken.headSet(newest - LOOK_BACK, true).clear();
        return out;
    }
}
