package com.phuwmc.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.player.TabList;
import com.velocitypowered.api.proxy.player.TabListEntry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.slf4j.Logger;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PHUWMC's add-on for the Velocity proxy: one tab list for the whole network. A Paper server can only
 * list the players who are on it; the proxy knows everyone. Each server running PHUWMC Core tells the
 * proxy how its players' lines look (name, rank tag, order); the proxy adds the players of the other
 * servers to every player's list, and takes them out again when they leave or arrive on the same server.
 * <p>
 * It has no settings: the look comes from PHUWMC Core's tab.yml. Vanished staff are never sent by their
 * server, so they are in nobody's list.
 */
public final class PhuwmcVelocity {

    static final MinecraftChannelIdentifier CHANNEL = MinecraftChannelIdentifier.create("phuwmc", "tab");

    private final ProxyServer proxy;
    private final Logger logger;
    private final TabData data = new TabData();
    /** viewer -> the players this add-on put in their list, with the line shown. */
    private final Map<UUID, Map<UUID, TabData.Line>> added = new ConcurrentHashMap<>();
    private boolean heard;

    @Inject
    public PhuwmcVelocity(ProxyServer proxy, Logger logger) {
        this.proxy = proxy;
        this.logger = logger;
    }

    @Subscribe
    public void onStart(ProxyInitializeEvent event) {
        proxy.getChannelRegistrar().register(CHANNEL);
        proxy.getScheduler().buildTask(this, this::sync).repeat(Duration.ofSeconds(1)).schedule();
        logger.info("The network tab list is on: players on every server running PHUWMC Core show in one list.");
    }

    @Subscribe
    public void onMessage(PluginMessageEvent event) {
        if (!CHANNEL.equals(event.getIdentifier())) {
            return;
        }
        // Never passed on to a player, and only ever taken from a server: a player can't send it.
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (!(event.getSource() instanceof ServerConnection from)) {
            return;
        }
        String server = from.getServerInfo().getName();
        if (!data.accept(server, event.getData())) {
            logger.warn("A tab-list message from {} could not be read. Is its PHUWMC Core the same version as this add-on?", server);
        } else if (!heard) {
            heard = true;
            logger.info("Hearing from PHUWMC Core on {}.", server);
        }
    }

    @Subscribe
    public void onLeave(DisconnectEvent event) {
        UUID gone = event.getPlayer().getUniqueId();
        moving.remove(gone);
        data.forget(gone);
        added.remove(gone);
        remove(gone, null);
    }

    /** player -> the server they are on their way to, and since when: nobody there is given this add-on's line for them meanwhile. */
    private final Map<UUID, Object[]> moving = new ConcurrentHashMap<>();

    /**
     * A player is about to go to a server. That server will list them itself, so this add-on's line for
     * them is taken out of its players' lists now, before the server adds its own: taking it out
     * afterwards would remove the server's line.
     */
    @Subscribe(order = PostOrder.LAST)
    public void onPreConnect(ServerPreConnectEvent event) {
        event.getResult().getServer().ifPresent(target -> {
            String name = target.getServerInfo().getName();
            moving.put(event.getPlayer().getUniqueId(), new Object[]{name, System.currentTimeMillis()});
            remove(event.getPlayer().getUniqueId(), name);
        });
    }

    /** A player has arrived on a server: their list started again there, so nothing in it is this add-on's any more. */
    @Subscribe
    public void onArrived(ServerPostConnectEvent event) {
        added.remove(event.getPlayer().getUniqueId());
        moving.remove(event.getPlayer().getUniqueId());
        sync();
    }

    /** Takes a player out of the lists this add-on put them in: of the viewers on one server, or (null) of everyone. */
    private synchronized void remove(UUID player, String onServer) {
        for (Player viewer : proxy.getAllPlayers()) {
            Map<UUID, TabData.Line> mine = added.get(viewer.getUniqueId());
            if (mine == null || !mine.containsKey(player)) {
                continue;
            }
            String theirs = viewer.getCurrentServer().map(s -> s.getServerInfo().getName()).orElse(null);
            if (onServer == null || onServer.equals(theirs)) {
                mine.remove(player);
                viewer.getTabList().removeEntry(player);
            }
        }
    }

    /** Every second, and when someone arrives: each player's list gets who it is missing and loses who has gone. */
    private synchronized void sync() {
        Map<UUID, String> online = new HashMap<>();
        Map<UUID, Player> players = new HashMap<>();
        for (Player p : proxy.getAllPlayers()) {
            online.put(p.getUniqueId(), p.getCurrentServer().map(s -> s.getServerInfo().getName()).orElse(null));
            players.put(p.getUniqueId(), p);
        }
        for (Player viewer : players.values()) {
            String server = online.get(viewer.getUniqueId());
            if (server == null) {
                continue;
            }
            try {
                Map<UUID, TabData.Line> wanted = data.wanted(viewer.getUniqueId(), server, online);
                Map<UUID, TabData.Line> mine = added.computeIfAbsent(viewer.getUniqueId(), k -> new ConcurrentHashMap<>());
                TabList list = viewer.getTabList();
                Set<UUID> stale = TabData.stale(mine.keySet(), wanted.keySet());
                for (UUID id : stale) {
                    mine.remove(id);
                    // On the viewer's own server now: the line there is that server's, not this add-on's.
                    if (!server.equals(online.get(id))) {
                        list.removeEntry(id);
                    }
                }
                for (Map.Entry<UUID, TabData.Line> e : wanted.entrySet()) {
                    Player shown = players.get(e.getKey());
                    TabData.Line line = e.getValue();
                    Object[] going = moving.get(e.getKey());
                    if (going != null && System.currentTimeMillis() - (long) going[1] > 15_000) {
                        moving.remove(e.getKey());
                        going = null;
                    }
                    if (shown == null || going != null && server.equals(going[0])) {
                        continue; // on their way here: this server lists them itself
                    }
                    Component display = display(line);
                    int ping = (int) Math.max(0, Math.min(Integer.MAX_VALUE, shown.getPing()));
                    Optional<TabListEntry> there = list.getEntry(e.getKey());
                    if (there.isPresent() && mine.containsKey(e.getKey())) {
                        if (!line.equals(mine.get(e.getKey()))) {
                            there.get().setDisplayName(display);
                            there.get().setListOrder(line.order());
                            mine.put(e.getKey(), line);
                        }
                        there.get().setLatency(ping);
                    } else if (there.isEmpty()) {
                        list.addEntry(TabListEntry.builder().tabList(list).profile(shown.getGameProfile()).displayName(display)
                                .latency(ping).gameMode(0).listed(true).listOrder(line.order()).build());
                        mine.put(e.getKey(), line);
                    }
                }
            } catch (RuntimeException e) {
                logger.warn("The tab list of {} could not be updated: {}", viewer.getUsername(), e.toString());
            }
        }
    }

    private static Component display(TabData.Line line) {
        try {
            return GsonComponentSerializer.gson().deserialize(line.display());
        } catch (RuntimeException e) {
            return Component.text(line.name());
        }
    }
}
