package com.phuwmc.core.ranks;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired on the main thread after a player's effective rank changes, whether
 * through /rank or because ranks.yml was reloaded. Other modules (and other
 * plugins) listen to this instead of polling.
 */
public final class PlayerRankChangeEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerId;
    private final String playerName;
    private final Rank oldRank;
    private final Rank newRank;

    public PlayerRankChangeEvent(UUID playerId, String playerName, Rank oldRank, Rank newRank) {
        this.playerId = playerId;
        this.playerName = playerName;
        this.oldRank = oldRank;
        this.newRank = newRank;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public String getPlayerName() {
        return playerName;
    }

    public Rank getOldRank() {
        return oldRank;
    }

    public Rank getNewRank() {
        return newRank;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
