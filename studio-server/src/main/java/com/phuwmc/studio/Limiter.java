package com.phuwmc.studio;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Stops password guessing: after a few wrong tries from one address, sign-in pauses for that address. */
public final class Limiter {

    private final int allowed;
    private final long windowMs;
    private final Map<String, Deque<Long>> failures = new ConcurrentHashMap<>();

    public Limiter(int allowed, long windowMs) {
        this.allowed = allowed;
        this.windowMs = windowMs;
    }

    /** Milliseconds until this address may try again; 0 when it may try now. */
    public long blockedFor(String key, long now) {
        Deque<Long> times = failures.get(key);
        if (times == null) {
            return 0;
        }
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() >= windowMs) {
                times.pollFirst();
            }
            return times.size() < allowed ? 0 : windowMs - (now - times.peekFirst());
        }
    }

    public void failed(String key, long now) {
        Deque<Long> times = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            times.addLast(now);
        }
    }

    public void succeeded(String key) {
        failures.remove(key);
    }
}
