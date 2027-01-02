package com.phuwmc.core.friends;

import com.phuwmc.core.core.Moments;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Forms;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.friends.FriendStore.Friend;
import com.phuwmc.core.friends.FriendStore.Link;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Friends, for the whole network: ask someone (from the menu that opens when you right-click them, or /friend add), see
 * who is online and where, and go to them. A friend who comes online is told.
 */
public final class FriendsModule extends Module implements Listener {

    static final String USE = "phuwmc.friends";
    private static final int[] INSIDE = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

    /** The friends and requests of everyone who is online here. */
    private final Map<UUID, Map<UUID, Friend>> links = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastAsk = new ConcurrentHashMap<>();

    public FriendsModule(PHUWMCCore plugin) {
        super(plugin, "friends");
    }

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Friends need the database, which isn't available (" + plugin.databaseProblem() + "). The friends module is OFF.");
            return ReloadResult.FAILED;
        }
        listen(this);
        var net = plugin.network();
        if (net != null) {
            net.on("friends", this::fromElsewhere);
        }
        plugin.placeholders().register("friends_online", p -> p == null ? "0" : String.valueOf(all(p.getUniqueId(), Link.FRIEND).stream().filter(f -> where(p, f.id()) != null).count()));
        plugin.placeholders().register("friends", p -> p == null ? "0" : String.valueOf(all(p.getUniqueId(), Link.FRIEND).size()));
        plugin.placeholders().register("friend_requests", p -> p == null || all(p.getUniqueId(), Link.ASKED).isEmpty() ? "" : String.valueOf(all(p.getUniqueId(), Link.ASKED).size()));
        plugin.getServer().getOnlinePlayers().forEach(p -> load(p.getUniqueId(), null));
        return ReloadResult.SUCCESS;
    }

    @Override
    protected ReloadResult onReload() {
        return ReloadResult.SUCCESS;
    }

    @Override
    protected void onDisable() {
        for (String key : List.of("friends", "friends_online", "friend_requests")) {
            plugin.placeholders().unregister(key);
        }
        links.clear();
    }

    private List<Friend> all(UUID me, Link link) {
        return links.getOrDefault(me, Map.of()).values().stream().filter(f -> f.link() == link).toList();
    }

    /** For the player menu: self, can, sent, asked (they asked you) or friends. "" when friends are off. */
    public String state(Player viewer, Player subject) {
        if (!isEnabled()) {
            return "";
        }
        if (viewer.getUniqueId().equals(subject.getUniqueId())) {
            return "self";
        }
        Friend f = links.getOrDefault(viewer.getUniqueId(), Map.of()).get(subject.getUniqueId());
        return f == null ? "can" : switch (f.link()) {
            case FRIEND -> "friends";
            case SENT -> "sent";
            case ASKED -> "asked";
        };
    }

    private void load(UUID id, Runnable then) {
        plugin.database().query(c -> FriendStore.of(c, id)).whenComplete((all, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Friends] Could not read the friends of " + id + ": " + e.getMessage());
            } else if (plugin.getServer().getPlayer(id) != null) {
                Map<UUID, Friend> before = links.put(id, all);
                if (before != null && !before.equals(all) && plugin.menus() != null && plugin.menus().isEnabled()) {
                    plugin.menus().redraw(plugin.getServer().getPlayer(id));
                }
                if (then != null) {
                    then.run();
                }
            }
        }));
    }

    // ---- Coming online ------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        var net = plugin.network();
        boolean moving = net != null && net.active() && net.comesFromElsewhere(p);
        load(id, () -> {
            if (moving || plugin.isVanished(p)) {
                return;
            }
            // After the join messages. Vanish can also be put back on in that time.
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || !isEnabled() || plugin.isVanished(p)) {
                    return;
                }
                int asked = all(id, Link.ASKED).size();
                if (asked > 0) {
                    plugin.messages().send(p, "friends.waiting", Placeholder.unparsed("count", String.valueOf(asked)));
                }
                cameOnline(id, p.getName());
                if (net != null && net.active()) {
                    net.publish("friends", id, "online:" + p.getName());
                }
            }, 60L);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        links.remove(event.getPlayer().getUniqueId());
    }

    private void cameOnline(UUID who, String name) {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            Friend f = links.getOrDefault(p.getUniqueId(), Map.of()).get(who);
            if (f != null && f.link() == Link.FRIEND && !com.phuwmc.core.core.Calm.quiet(p)) {
                plugin.messages().send(p, "friends.online", Placeholder.unparsed("name", name));
            }
        }
    }

    /** "online:name" about the player of the event; "asked:", "yes:" or "changed:" and the name of the one who did it, for the player of the event. */
    private void fromElsewhere(com.phuwmc.core.network.Network.Event e) {
        String[] parts = e.data() == null ? new String[0] : e.data().split(":", 2);
        if (!isEnabled() || e.uuid() == null || parts.length != 2) {
            return;
        }
        if (parts[0].equals("online")) {
            cameOnline(e.uuid(), parts[1]);
        } else {
            tell(e.uuid(), parts[0], parts[1]);
        }
    }

    private void tell(UUID who, String what, String by) {
        Player p = plugin.getServer().getPlayer(who);
        if (p == null) {
            return;
        }
        load(who, () -> {
            if (what.equals("asked")) {
                plugin.messages().send(p, "friends.asked", com.phuwmc.core.core.Messages.literal("name", by));
                Moments.play(p, "lobby.friend-request");
            } else if (what.equals("yes")) {
                plugin.messages().send(p, "friends.now", Placeholder.unparsed("name", by));
            }
        });
    }

    /** Both players' lists are read again, wherever they are, and the other one is told. */
    private void changed(Player me, UUID them, String what, Runnable then) {
        load(me.getUniqueId(), then);
        if (plugin.getServer().getPlayer(them) != null) {
            tell(them, what, me.getName());
        } else if (plugin.network() != null && plugin.network().active()) {
            plugin.network().publish("friends", them, what + ":" + me.getName());
        }
    }

    // ---- Asking and ending ----------------------------------------------------------------------

    void add(Player p, UUID them, String name) {
        ask(p, them, name, false);
    }

    void accept(Player p, UUID them, String name) {
        ask(p, them, name, true);
    }

    private void ask(Player p, UUID them, String name, boolean answer) {
        UUID me = p.getUniqueId();
        if (me.equals(them)) {
            plugin.messages().send(p, "friends.self");
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastAsk.put(me, now);
        if (last != null && now - last < 1500) {
            plugin.messages().send(p, "friends.slow");
            return;
        }
        plugin.database().transaction(c -> answer ? FriendStore.accept(c, me, them, now) : FriendStore.add(c, me, them, now)).whenComplete((r, e) -> plugin.sync(() -> {
            if (!p.isOnline()) {
                return;
            }
            if (e != null) {
                plugin.messages().send(p, "friends.failed");
                return;
            }
            String key = switch (r) {
                case ASKED -> "friends.sent";
                case FRIENDS -> "friends.now";
                case ALREADY -> "friends.already";
                case ALREADY_ASKED -> "friends.already-asked";
                case FULL -> "friends.full";
                case THEY_ARE_FULL -> "friends.they-full";
                case GONE -> "friends.gone";
            };
            plugin.messages().send(p, key, Placeholder.unparsed("name", name), Placeholder.unparsed("most", String.valueOf(FriendStore.MOST)));
            if (r == FriendStore.Result.ASKED || r == FriendStore.Result.FRIENDS) {
                changed(p, them, r == FriendStore.Result.ASKED ? "asked" : "yes", null);
            } else if (r == FriendStore.Result.GONE) {
                load(me, null);
            }
        }));
    }

    void remove(Player p, UUID them, String name, Runnable then) {
        Friend was = links.getOrDefault(p.getUniqueId(), Map.of()).get(them);
        // In a menu "take it back" comes where "ask" was: the second click of a double click must not undo the first.
        Long asked = lastAsk.get(p.getUniqueId());
        if (was != null && was.link() == Link.SENT && asked != null && System.currentTimeMillis() - asked < 1500) {
            return;
        }
        plugin.database().transaction(c -> FriendStore.remove(c, p.getUniqueId(), them)).whenComplete((any, e) -> plugin.sync(() -> {
            if (!p.isOnline()) {
                return;
            }
            // The other one is not told: that would only hurt.
            plugin.messages().send(p, e != null ? "friends.failed" : !any ? "friends.not" : was != null && was.link() == Link.ASKED ? "friends.said-no" : was != null && was.link() == Link.SENT ? "friends.taken-back" : "friends.removed", Placeholder.unparsed("name", name));
            if (e == null && any) {
                changed(p, them, "changed", then);
            }
        }));
    }

    /** Anyone who was ever here, by name, then the action; or a line that there is no such player. */
    private void find(Player p, String name, java.util.function.BiConsumer<UUID, String> then) {
        if (!name.matches("[A-Za-z0-9_.*-]{1,32}")) {
            plugin.messages().send(p, "friends.unknown", Placeholder.unparsed("name", name));
            return;
        }
        plugin.database().query(c -> {
            try (var s = c.prepareStatement("SELECT uuid, name FROM players WHERE name_lower = ? ORDER BY last_seen DESC LIMIT 1")) {
                s.setString(1, name.toLowerCase(Locale.ROOT));
                try (var rs = s.executeQuery()) {
                    return rs.next() ? new String[]{rs.getString(1), rs.getString(2)} : null;
                }
            }
        }).whenComplete((r, e) -> plugin.sync(() -> {
            if (!p.isOnline()) {
                return;
            }
            if (e != null || r == null) {
                plugin.messages().send(p, e != null ? "friends.failed" : "friends.unknown", Placeholder.unparsed("name", name));
            } else {
                then.accept(UUID.fromString(r[0]), r[1]);
            }
        }));
    }

    // ---- Where they are ---------------------------------------------------------------------------

    /** The server a player is on as this player may see it, or null when they are offline (or vanished). */
    private String where(Player viewer, UUID id) {
        Player here = plugin.getServer().getPlayer(id);
        var net = plugin.network();
        if (here != null) {
            return plugin.canFind(viewer, here) ? net == null ? "" : net.settings().thisServer() : null;
        }
        var there = net == null || !net.active() ? null : net.elsewhere(id);
        return there == null ? null : there.server();
    }

    private void go(Player p, Friend f) {
        String at = where(p, f.id());
        var net = plugin.network();
        if (at == null) {
            plugin.messages().send(p, "friends.offline", Placeholder.unparsed("name", f.name()));
        } else if (net == null || !net.active() || at.equals(net.settings().thisServer())) {
            plugin.messages().send(p, "friends.here", Placeholder.unparsed("name", f.name()));
        } else if (at.equals(net.settings().lobby())) {
            p.performCommand("lobby");
        } else if (at.equals(net.settings().games())) {
            p.performCommand("game"); // into the same session, the way everyone gets there
        } else {
            net.send(p, at);
        }
    }

    // ---- Menus ----------------------------------------------------------------------------------

    public void open(Player p) {
        load(p.getUniqueId(), () -> page(p, 0));
    }

    private void page(Player p, int page) {
        UUID me = p.getUniqueId();
        List<Friend> friends = new ArrayList<>(all(me, Link.FRIEND));
        friends.sort(Comparator.comparing((Friend f) -> where(p, f.id()) == null).thenComparing(f -> f.name().toLowerCase(Locale.ROOT)));
        List<Friend> asked = all(me, Link.ASKED);
        int pages = Math.max(1, (friends.size() + INSIDE.length - 1) / INSIDE.length), pg = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(p, 6, Text.parse("<primary>Friends" + (pages > 1 ? " <dark_gray>(" + (pg + 1) + "/" + pages + ")" : "")));
        for (int i = 0; i < INSIDE.length && pg * INSIDE.length + i < friends.size(); i++) {
            Friend f = friends.get(pg * INSIDE.length + i);
            menu.set(INSIDE[i], Items.head(f.id(), f.name(), "<white><bold>" + Text.escape(f.name()), List.of(place(p, f), "", "<highlight>» Click for more"), TagResolver.empty()), (who, click) -> one(who, f));
        }
        if (friends.isEmpty()) {
            menu.set(22, Items.item(Material.POPPY, "<white><bold>No friends here yet", List.of("<gray>Right-click a player in the lobby,", "<gray>or add someone by name below."), TagResolver.empty()), (who, click) -> { });
        }
        menu.set(48, Items.item(Material.LIME_DYE, "<green><bold>Add a friend", List.of("<gray>Type their name.", "", "<highlight>» Click to type"), TagResolver.empty()), (who, click) ->
                Forms.show(plugin, who, Text.parse("<primary>Add a friend"), List.of(), List.of(Forms.text("name", Component.text("Their name"), "", 32)), Component.text("Ask them"), Component.text("Cancel"), (x, view) -> {
                    String typed = view.getText("name");
                    if (typed != null && !typed.isBlank()) {
                        find(x, typed.trim(), (id, name) -> add(x, id, name));
                    }
                }, null));
        menu.set(50, Items.item(asked.isEmpty() ? Material.PAPER : Material.WRITABLE_BOOK, asked.isEmpty() ? "<gray><bold>No requests" : "<yellow><bold>" + asked.size() + (asked.size() == 1 ? " request" : " requests"),
                asked.isEmpty() ? List.of("<gray>Nobody is waiting for an answer.") : List.of("<gray>They would like to be your friend.", "", "<highlight>» Click to answer"), TagResolver.empty()), (who, click) -> {
            if (!asked.isEmpty()) {
                requests(who);
            }
        });
        if (pg > 0) {
            menu.set(45, Items.item(Material.ARROW, "<gray>Previous page", List.of(), TagResolver.empty()), (who, click) -> page(who, pg - 1));
        }
        if (pg < pages - 1) {
            menu.set(53, Items.item(Material.ARROW, "<gray>Next page", List.of(), TagResolver.empty()), (who, click) -> page(who, pg + 1));
        }
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private String place(Player p, Friend f) {
        String at = where(p, f.id());
        var net = plugin.network();
        return at == null ? "<gray>Offline" : "<green>Online" + (net == null || !net.active() ? "" : "<gray>, " + (at.equals(net.settings().thisServer()) ? "here with you" : "in " + Text.escape(net.settings().display(at))));
    }

    private void requests(Player p) {
        Menu menu = new Menu(p, 6, Text.parse("<primary>Friend requests"));
        List<Friend> asked = all(p.getUniqueId(), Link.ASKED);
        for (int i = 0; i < Math.min(INSIDE.length, asked.size()); i++) {
            Friend f = asked.get(i);
            menu.set(INSIDE[i], Items.head(f.id(), f.name(), "<white><bold>" + Text.escape(f.name()), List.of("<green>» Left-click: yes", "<red>» Right-click: no"), TagResolver.empty()), (who, click) -> {
                who.closeInventory();
                if (click.isRightClick()) {
                    remove(who, f.id(), f.name(), null);
                } else {
                    accept(who, f.id(), f.name());
                }
            });
        }
        menu.set(49, Items.item(Material.ARROW, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> page(who, 0));
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private void one(Player p, Friend f) {
        Player here = plugin.getServer().getPlayer(f.id());
        boolean seen = here != null && plugin.canFind(p, here);
        String at = where(p, f.id());
        var net = plugin.network();
        Menu menu = new Menu(p, 3, Text.parse("<primary>" + Text.escape(f.name())));
        menu.set(4, Items.head(f.id(), f.name(), "<white><bold>" + Text.escape(f.name()), List.of(place(p, f)), TagResolver.empty()), (who, click) -> { });
        if (seen) {
            menu.set(11, Items.item(Material.BOOK, "<primary><bold>Profile", List.of("<highlight>» Click to open"), TagResolver.empty()), (who, click) -> { who.closeInventory(); who.performCommand("menu profile " + f.name()); });
            menu.set(13, Items.item(Material.LIME_BANNER, "<success><bold>Invite to your party", List.of("<highlight>» Click to invite"), TagResolver.empty()), (who, click) -> { who.closeInventory(); who.performCommand("party invite " + f.name()); });
        } else if (at != null && net != null && net.active()) {
            var teams = plugin.teams();
            if (teams != null && teams.canInvite(p.getUniqueId(), f.id())) {
                menu.set(11, Items.item(Material.LIME_BANNER, "<success><bold>Invite to your party", List.of("<highlight>» Click to invite"), TagResolver.empty()), (who, click) -> { who.closeInventory(); who.performCommand("party invite " + f.name()); });
            }
            menu.set(13, Items.item(Material.ENDER_PEARL, "<primary><bold>Go to them", List.of("<gray>They are in <white>" + Text.escape(net.settings().display(at)) + "</white>.", "", "<highlight>» Click to go"), TagResolver.empty()), (who, click) -> { who.closeInventory(); go(who, f); });
        }
        menu.set(15, Items.item(Material.RED_DYE, "<red><bold>Remove", List.of("<gray>They are not told.", "", "<highlight>» Click to choose"), TagResolver.empty()), (who, click) ->
                Forms.show(plugin, who, Text.parse("<red>Remove " + Text.escape(f.name()) + "?"), List.of(Component.text("You are not friends any more. They are not told.")), List.of(), Component.text("Remove"), Component.text("Keep"), (x, view) -> remove(x, f.id(), f.name(), null), null));
        menu.set(22, Items.item(Material.ARROW, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> page(who, 0));
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    public static List<CoreCommand> commands(PHUWMCCore plugin, FriendsModule module) {
        return List.of(new Friends(plugin, module));
    }

    private static final class Friends extends CoreCommand {
        private final FriendsModule m;

        Friends(PHUWMCCore plugin, FriendsModule m) {
            super(plugin, "friends", "Your friends: who is online, and requests", List.of("friend"), "friends", USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p == null) {
                return;
            }
            String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            boolean named = args.length >= 2;
            switch (sub) {
                case "accept" -> {
                    if (named) {
                        m.find(p, args[1], (id, name) -> m.accept(p, id, name));
                    } else {
                        messages().send(p, "usage", Placeholder.unparsed("usage", "/friend accept <player>"));
                    }
                }
                case "add" -> {
                    if (named) {
                        m.find(p, args[1], (id, name) -> m.add(p, id, name));
                    } else {
                        messages().send(p, "usage", Placeholder.unparsed("usage", "/friend add <player>"));
                    }
                }
                case "deny", "remove" -> {
                    if (named) {
                        m.find(p, args[1], (id, name) -> m.remove(p, id, name, null));
                    } else {
                        messages().send(p, "usage", Placeholder.unparsed("usage", "/friend " + sub + " <player>"));
                    }
                }
                default -> {
                    // /friend Zed is what people type when they mean to add Zed.
                    if (args.length == 1 && !sub.equals("list")) {
                        m.find(p, args[0], (id, name) -> m.add(p, id, name));
                    } else {
                        m.open(p);
                    }
                }
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (!(sender instanceof Player p)) {
                return List.of();
            }
            if (args.length == 1) {
                return List.of("add", "accept", "deny", "remove", "list");
            }
            if (args.length != 2) {
                return List.of();
            }
            return switch (args[0].toLowerCase(Locale.ROOT)) {
                case "add" -> plugin.getServer().getOnlinePlayers().stream().filter(x -> x != p && plugin.canFind(p, x)).map(Player::getName).map(String::valueOf).toList();
                case "accept", "deny" -> m.all(p.getUniqueId(), Link.ASKED).stream().map(Friend::name).toList();
                case "remove" -> m.all(p.getUniqueId(), Link.FRIEND).stream().map(Friend::name).toList();
                default -> List.of();
            };
        }
    }
}
