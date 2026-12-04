package com.phuwmc.core;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.CachedServerIcon;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.awt.image.BufferedImage;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Temporary: checks that every API the plugin relies on exists in Paper 26.3. */
final class ApiProbe {
    static void probe(JavaPlugin plugin, Player p, Location loc, PaperServerListPingEvent ping,
                      AsyncChatEvent chat, PlayerRespawnEvent respawn, EntitiesLoadEvent ents,
                      EntityDamageEvent dmg) throws Exception {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, e ->
                e.registrar().register("x", "d", List.of("y"), new BasicCommand() {
                    @Override public void execute(CommandSourceStack s, String[] a) { s.getSender(); }
                    @Override public Collection<String> suggest(CommandSourceStack s, String[] a) { return List.of(); }
                    @Override public String permission() { return null; }
                }));
        chat.renderer(ChatRenderer.viewerUnaware((src, name, msg) -> msg));
        p.sendPlayerListHeaderAndFooter(Component.empty(), Component.empty());
        p.playerListName(Component.empty());
        p.playerListName(null);
        p.setPlayerListOrder(5);
        p.hidePlayer(plugin, p);
        p.showPlayer(plugin, p);
        p.updateCommands();
        p.addAttachment(plugin).setPermission("a", true);
        p.teleportAsync(loc).thenAccept(ok -> {});
        int tick = Bukkit.getCurrentTick();
        double tps = Bukkit.getTPS()[0];
        boolean wl = Bukkit.hasWhitelist();

        ping.motd(Component.empty());
        ping.setHidePlayers(true);
        ping.setMaxPlayers(ping.getNumPlayers() + 1);
        ping.getListedPlayers().add(new PaperServerListPingEvent.ListedPlayerInfo("n", new UUID(0, 0)));
        ping.setVersion("v");
        ping.setProtocolVersion(-1);
        CachedServerIcon icon = Bukkit.loadServerIcon(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB));
        ping.setServerIcon(icon);

        TextDisplay d = loc.getWorld().spawn(loc, TextDisplay.class, t -> {
            t.setPersistent(false);
            t.text(Component.empty());
            t.setBillboard(Display.Billboard.CENTER);
            t.setAlignment(TextDisplay.TextAlignment.CENTER);
            t.setShadowed(true);
            t.setSeeThrough(false);
            t.setLineWidth(1000);
            t.setDefaultBackground(true);
            t.setBackgroundColor(Color.fromARGB(0x40000000));
            t.setViewRange(1.0f);
            t.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                    new Vector3f(1, 1, 1), new AxisAngle4f()));
        });
        Component c = d.text();
        boolean bed = respawn.isBedSpawn() || respawn.isAnchorSpawn();
        respawn.setRespawnLocation(loc);
        ents.getEntities().size();
        boolean isVoid = dmg.getCause() == EntityDamageEvent.DamageCause.VOID;
        loc.getWorld().isChunkLoaded(0, 0);
    }
}
