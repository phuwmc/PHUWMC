package com.phuwmc.core.core;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

/**
 * The one way PHUWMC writes to the action bar. The hotbar HUD is drawn on that same line, so
 * a message sent straight to the player would be wiped by the HUD's next redraw; sent through
 * here, the HUD shows the message in its usual place together with the HUD for a few seconds.
 */
public final class ActionBars {

    /** Something that owns the action bar line (the hotbar HUD). */
    public interface Owner {
        /** Shows the message with the HUD. Returns false when this player has no HUD, so it is sent normally. */
        boolean show(Player player, Component message);
    }

    private static volatile Owner owner;

    private ActionBars() {
    }

    public static void owner(Owner next) {
        owner = next;
    }

    public static void send(Player player, Component message) {
        Owner o = owner;
        if (o == null || !o.show(player, message)) {
            player.sendActionBar(message);
        }
    }
}
