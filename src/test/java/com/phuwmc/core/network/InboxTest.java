package com.phuwmc.core.network;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Events between the servers: each is handled once, also one that shows up after a later one. */
class InboxTest {

    private static List<Long> take(Inbox inbox, long... ids) {
        long after = inbox.after();
        List<Network.Event> read = new ArrayList<>();
        LongStream.of(ids).filter(i -> i > after).sorted().forEach(i -> read.add(new Network.Event(i, "nano1", "chat", null, "")));
        return inbox.take(read).stream().map(Network.Event::id).toList();
    }

    @Test
    void aLateOneIsNotSkippedAndNoneComesTwice() {
        Inbox inbox = new Inbox(10);
        assertEquals(List.of(), take(inbox, 8, 9, 10));
        assertEquals(List.of(11L, 13L), take(inbox, 10, 11, 13));
        assertEquals(List.of(12L), take(inbox, 11, 12, 13));
        assertEquals(List.of(14L), take(inbox, 11, 12, 13, 14));
        assertEquals(List.of(), take(inbox, 11, 12, 13, 14));
    }

    @Test
    void aLongBacklogIsReadToItsEndOnce() {
        Inbox inbox = new Inbox(0);
        int got = 0;
        for (int round = 0; round < 6; round++) {
            long after = inbox.after();
            got += take(inbox, LongStream.rangeClosed(after + 1, Math.min(1200, after + 500)).toArray()).size();
        }
        assertEquals(1200, got);
    }
}
