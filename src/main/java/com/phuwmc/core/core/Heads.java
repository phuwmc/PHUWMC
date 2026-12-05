package com.phuwmc.core.core;

import com.google.gson.JsonObject;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;

/**
 * {@code <head:Name>}: a player's face drawn inside text (Minecraft 1.21.9+), with no resource
 * pack. Used by leaderboard holograms. Built from Minecraft's own text format
 * ({"type":"object","object":"player",...}); the player's game fetches the skin itself.
 */
public final class Heads {

    public static final TagResolver RESOLVER = TagResolver.resolver("head", (args, ctx) -> {
        String name = args.hasNext() ? args.pop().value() : "";
        return Tag.selfClosingInserting(head(name));
    });

    private Heads() {
    }

    /** The face of a player by name, or nothing for a name that isn't a valid username. */
    public static Component head(String name) {
        if (name == null || !name.matches("[.*]?[A-Za-z0-9_]{1,16}")) {
            return Component.empty();
        }
        JsonObject player = new JsonObject();
        player.addProperty("name", name);
        JsonObject json = new JsonObject();
        json.addProperty("type", "object");
        json.addProperty("object", "player");
        json.add("player", player);
        json.addProperty("hat", true);
        try {
            return GsonComponentSerializer.gson().deserialize(json.toString());
        } catch (RuntimeException e) {
            return Component.empty();
        }
    }
}
