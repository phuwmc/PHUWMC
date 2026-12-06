package com.phuwmc.core.integrations;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** What the nightcore currency needs from PHUWMC's coins (EconomyModule provides it; tests use a fake). */
public interface CoinAccess {

    /** The balance in memory for an online player, or null. */
    Long cachedBalance(UUID id);

    /** A balance from the database. */
    CompletableFuture<Long> balance(UUID id);

    /** Adds coins; completes with the new balance, or fails (e.g. over max-balance). */
    CompletableFuture<Long> deposit(UUID id, long amount, String kind, String actor, String note);

    /** Takes coins; completes with the new balance, or fails if there aren't enough (nothing changes). */
    CompletableFuture<Long> withdraw(UUID id, long amount, String kind, String note);

    /** "Coins". */
    String pluralName();
}
