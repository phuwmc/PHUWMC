package com.phuwmc.core.quests;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Currency;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Calm;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.economy.EconomyModule;
import com.phuwmc.core.levels.Progression;
import com.phuwmc.core.minigames.framework.Results;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import net.kyori.adventure.title.Title;
import org.bukkit.Sound;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Three quests a day, daily rewards with a streak, a gift for coming back, and achievements (quests.yml, /quests, /rewards). Everything is in the shared database, so it
 * counts on every server of a network together: whichever server sees a new day first picks its quests for all.
 */
public final class QuestsModule extends Module implements Listener {

    static final String USE = "phuwmc.quests";
    /** A server without arenas of its own (the lobby) leaves the picking to one that has them, but not for longer than this. */
    private static final long WAIT_FOR_GAMES = 10 * 60_000L;

    /** What is known of a player who is online. */
    /** ready: the days of the streak whose reward waits. gift: the days of the welcome back gift that waits, or 0. */
    private record Seen(List<QuestStore.Step> steps, QuestStore.Streak streak, Set<String> earned, Goals.Facts facts, Set<Integer> ready, int gift, long active, Set<Integer> claimed) {

        int waits() {
            return ready.size() + (gift > 0 ? 1 : 0);
        }

        /** The playtime rewards that are reached and not claimed. */
        List<QuestSettings.PlayReward> played(QuestSettings s) {
            return s.playtime().stream().filter(r -> active >= r.hours() * HOUR && !claimed.contains(r.hours())).toList();
        }

        Seen with(long nowActive, Set<Integer> nowClaimed) {
            return new Seen(steps, streak, earned, facts, ready, gift, nowActive, nowClaimed);
        }
    }

    private static final long HOUR = 3_600_000L;

    private final ConfigFile file;
    private volatile QuestSettings settings;
    private volatile String day = "";
    private volatile QuestStore.Day today;
    /** The games that can be played, by id with their names. */
    private volatile Map<String, String> games = Map.of();
    private volatile List<Goals.Goal> goals = List.of();
    private long dayless;
    private final Map<UUID, Seen> seen = new ConcurrentHashMap<>();
    /** Who was counted today by this server. */
    private final Set<UUID> visited = ConcurrentHashMap.newKeySet();

    public QuestsModule(PHUWMCCore plugin) {
        super(plugin, "quests");
        this.file = new ConfigFile(plugin, "quests.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Quests need the database, which isn't available (" + plugin.databaseProblem() + "). The quests module is OFF.");
            return ReloadResult.FAILED;
        }
        ConfigFile.Loaded<QuestSettings> loaded = file.load(QuestSettings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(QuestSettings::from);
        listen(this);
        dayless = System.currentTimeMillis();
        plugin.placeholders().register("streak", p -> p == null || !seen.containsKey(p.getUniqueId()) ? "0" : String.valueOf(seen.get(p.getUniqueId()).streak().days()));
        plugin.placeholders().register("rewards_ready", p -> {
            Seen s = p == null ? null : seen.get(p.getUniqueId());
            int n = s == null ? 0 : s.waits() + s.played(settings).size();
            return n == 0 ? "" : n + " to claim";
        });
        plugin.placeholders().register("quests_done", p -> {
            Seen s = p == null ? null : seen.get(p.getUniqueId());
            return (s == null ? 0 : s.steps().stream().filter(QuestStore.Step::done).count()) + "/" + (today == null ? 0 : today.quests().size());
        });
        // Today's quests, one a line, for the profile.
        plugin.placeholders().register("quests_today", p -> {
            Seen s = p == null ? null : seen.get(p.getUniqueId());
            QuestStore.Day d = today;
            if (s == null || d == null) {
                return "";
            }
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < d.quests().size(); i++) {
                boolean done = i < s.steps().size() && s.steps().get(i).done();
                out.append(i == 0 ? "" : "\n").append(done ? "<green>✔ " : "<gray>○ <white>").append(Text.escape(d.quests().get(i).text()));
            }
            return out.toString();
        });
        plugin.placeholders().register("achievements", p -> {
            Seen s = p == null ? null : seen.get(p.getUniqueId());
            return String.valueOf(s == null ? 0 : goals.stream().filter(g -> s.earned().contains(g.id())).count());
        });
        plugin.placeholders().register("achievements_total", p -> String.valueOf(goals.size()));
        // A little after the start, when the arenas are loaded.
        repeat(this::tick, 100, 200);
        repeat(this::watchPlaytime, 1_200, 1_200);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<QuestSettings> loaded = file.load(QuestSettings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        day = ""; // read again: another time zone is another day
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        for (String key : List.of("streak", "rewards_ready", "quests_done", "quests_today", "achievements", "achievements_total")) {
            plugin.placeholders().unregister(key);
        }
        seen.clear();
        visited.clear();
        today = null;
        day = "";
    }

    // ---- The day ----------------------------------------------------------------------------

    private String now() {
        return LocalDate.now(settings.zone()).toString();
    }

    private void tick() {
        String now = now();
        if (!now.equals(day) || today == null) {
            if (!now.equals(day)) {
                day = now;
                today = null;
                dayless = System.currentTimeMillis();
                visited.clear();
                seen.clear();
            }
            readDay(now);
            return;
        }
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            visit(p);
        }
    }

    private void readDay(String now) {
        QuestSettings s = settings;
        var minigames = plugin.minigames();
        Map<String, String> names = new HashMap<>();
        List<String> ready = List.of();
        if (minigames != null && minigames.isEnabled()) {
            minigames.settings().games().values().forEach(g -> names.put(g.id(), Text.plain(Text.parse(g.name()))));
            ready = minigames.readyGames();
        }
        List<String> mine = ready;
        boolean waited = System.currentTimeMillis() - dayless > WAIT_FOR_GAMES;
        plugin.database().transaction(c -> {
            QuestStore.Day d = QuestStore.day(c, now);
            if (d == null && (!mine.isEmpty() || waited)) {
                QuestStore.Day before = QuestStore.day(c, LocalDate.parse(now).minusDays(1).toString());
                Set<String> yesterday = before == null ? Set.of() : before.quests().stream().map(QuestStore.Daily::id).collect(Collectors.toSet());
                Map<String, String> playable = named(mine, names);
                d = QuestStore.begin(c, now, new QuestStore.Day(QuestStore.pick(s, now, yesterday, playable), mine));
            }
            return new Object[]{d, d == null || d.games().isEmpty() ? QuestStore.lastGames(c) : d.games()};
        }).whenComplete((r, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Quests] Could not read today's quests: " + e.getMessage());
            } else if (r[0] != null && now.equals(day) && today == null) {
                @SuppressWarnings("unchecked") List<String> playable = (List<String>) r[1];
                games = named(playable, names);
                goals = Goals.all(settings, games);
                today = (QuestStore.Day) r[0];
                plugin.getLogger().info("[Quests] Today: " + today.quests().stream().map(QuestStore.Daily::text).collect(Collectors.joining(", ")) + ". " + goals.size() + " achievements.");
                plugin.getServer().getOnlinePlayers().forEach(this::visit);
            }
        }));
    }

    private static Map<String, String> named(List<String> ids, Map<String, String> names) {
        Map<String, String> out = new LinkedHashMap<>();
        ids.stream().sorted(java.util.Comparator.comparing(id -> names.getOrDefault(id, id))).forEach(id -> out.put(id, names.getOrDefault(id, id)));
        return out;
    }

    // ---- What players do ----------------------------------------------------------------------

    /** Counts today's visit, and reads where they are. */
    private void visit(Player p) {
        UUID id = p.getUniqueId();
        QuestStore.Day d = today;
        String now = day;
        if (d == null || !visited.add(id)) {
            return;
        }
        QuestSettings s = settings;
        Progression.Context ctx = plugin.rewardContext();
        List<Goals.Goal> all = goals;
        Set<String> playable = games.keySet();
        plugin.database().transaction(c -> {
            QuestStore.Visit v = QuestStore.visit(c, id, now, s);
            List<QuestStore.Done> done = QuestStore.achieve(c, id, all, playable, s, ctx);
            return new Object[]{v, done, look(c, id, now, d)};
        }).whenComplete((r, e) -> plugin.sync(() -> {
            if (e != null) {
                visited.remove(id);
                plugin.getLogger().warning("[Quests] Could not count the visit of " + p.getName() + ": " + e.getMessage());
                return;
            }
            if (!p.isOnline() || !now.equals(day)) {
                return;
            }
            QuestStore.Visit v = (QuestStore.Visit) r[0];
            Seen at = (Seen) r[2];
            seen.put(id, at);
            if (v.first()) {
                streakTitle(p, v.streak().days(), at.ready().contains(v.streak().days()) ? s.streakPay(v.streak().days()) : 0, 60);
            }
            if (v.first() && s.greet()) {
                long left = at.steps().stream().filter(x -> !x.done()).count();
                if (v.gift() != null) {
                    plugin.messages().send(p, "quests.back", tags(p, new Progression.Paid(v.gift().coins(), -1, v.gift().xp(), Progression.Outcome.none()), "days", String.valueOf(v.away())));
                }
                long coins = at.ready().contains(v.streak().days()) ? s.streakPay(v.streak().days()) : 0;
                plugin.messages().send(p, coins > 0 ? "quests.daily" : "quests.today", tags(p, new Progression.Paid(coins, -1, 0, Progression.Outcome.none()), "days", String.valueOf(v.streak().days()), "left", String.valueOf(left)));
            }
            int played = at.played(s).size();
            if (v.first() && played > 0) {
                plugin.messages().send(p, "quests.playtime-waiting", tags(p, null, "count", String.valueOf(played)));
            }
            @SuppressWarnings("unchecked") List<QuestStore.Done> done = (List<QuestStore.Done>) r[1];
            tell(p, id, done);
        }));
    }

    /** Every minute: who reached another playtime reward is told once. Not in the middle of a game: then it waits. */
    private void watchPlaytime() {
        if (settings.playtime().isEmpty()) {
            return;
        }
        List<UUID> ids = plugin.getServer().getOnlinePlayers().stream().filter(p -> seen.containsKey(p.getUniqueId()) && !Calm.playing(p)).map(Player::getUniqueId).toList();
        if (ids.isEmpty()) {
            return;
        }
        plugin.database().query(c -> {
            Map<UUID, Long> out = new HashMap<>();
            for (UUID id : ids) {
                out.put(id, QuestStore.active(c, id));
            }
            return out;
        }).thenAccept(times -> plugin.sync(() -> times.forEach((id, active) -> {
            Player p = plugin.getServer().getPlayer(id);
            Seen was = seen.get(id);
            if (p == null || was == null || active <= was.active()) {
                return;
            }
            Seen now = was.with(active, was.claimed());
            seen.put(id, now);
            settings.playtime().stream().filter(r -> r.hours() * HOUR > was.active() && r.hours() * HOUR <= active && !was.claimed().contains(r.hours())).reduce((a, b) -> b).ifPresent(r -> {
                plugin.messages().send(p, "quests.playtime", tags(p, new Progression.Paid(r.coins(), -1, r.xp(), Progression.Outcome.none()), "hours", hours(r.hours())));
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.8f);
            });
        })));
    }

    private static String hours(long h) {
        return h + (h == 1 ? " hour" : " hours");
    }

    private Seen look(java.sql.Connection c, UUID id, String now, QuestStore.Day d) throws SQLException {
        return new Seen(QuestStore.steps(c, id, now, d.quests().size()), QuestStore.streak(c, id, now), QuestStore.earned(c, id), QuestStore.facts(c, id),
                QuestStore.ready(c, id, now), QuestStore.waiting(c, id, QuestStore.BACK).stream().mapToInt(Integer::parseInt).max().orElse(0),
                QuestStore.active(c, id), QuestStore.claimedHours(c, id));
    }

    /** A game is over and its statistics are saved. */
    public void finished(Results.MatchResult r) {
        if (!isEnabled() || today == null) {
            return;
        }
        boolean session = r.game().equals("party");
        if (r.players().size() < 2 || !session && r.playedMs() < settings.minSeconds() * 1000L) {
            return;
        }
        for (Results.PlayerResult p : r.players()) {
            Map<String, Integer> did = new HashMap<>();
            if (session) {
                did.put("session", 1);
            } else {
                did.put("play", p.left() ? 0 : 1);
                did.put("win", p.won() ? 1 : 0);
                did.put("podium", !p.left() && (p.won() || p.place() >= 1 && p.place() <= 3 && r.players().size() > 3) ? 1 : 0);
                did.put("kills", Math.max(0, p.kills()));
                did.put("minutes", (int) Math.min(7200, Math.max(0, p.playedMs()) / 1000));
            }
            count(p.id(), did, r.game());
        }
    }

    /** Someone was first to answer a chat challenge. */
    public void challengeWon(UUID id) {
        if (isEnabled() && today != null) {
            count(id, Map.of("challenge", 1), "");
        }
    }

    private void count(UUID id, Map<String, Integer> did, String game) {
        QuestStore.Day d = today;
        String now = day;
        QuestSettings s = settings;
        Progression.Context ctx = plugin.rewardContext();
        List<Goals.Goal> all = goals;
        Set<String> playable = games.keySet();
        plugin.database().transaction(c -> {
            List<QuestStore.Done> done = new ArrayList<>(QuestStore.count(c, id, now, d.quests(), did, game, s, ctx));
            done.addAll(QuestStore.achieve(c, id, all, playable, s, ctx));
            return new Object[]{done, look(c, id, now, d)};
        }).whenComplete((r, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Quests] Could not save the progress of " + id + ": " + e.getMessage());
                return;
            }
            Player p = plugin.getServer().getPlayer(id);
            if (p != null && now.equals(day)) {
                seen.put(id, (Seen) r[1]);
            }
            @SuppressWarnings("unchecked") List<QuestStore.Done> done = (List<QuestStore.Done>) r[0];
            tell(p, id, done);
        }));
    }

    private void paid(UUID id, Progression.Paid paid) {
        EconomyModule eco = plugin.economy();
        if (eco != null && paid.balance() >= 0) {
            eco.cached(id, paid.balance());
        }
        plugin.deliverLevels(id, paid.levels());
    }

    /** Coins and XP of everything are paid already; this shows them. Many achievements at once are one line. */
    private void tell(Player p, UUID id, List<QuestStore.Done> done) {
        if (done.isEmpty()) {
            return;
        }
        done.forEach(x -> paid(id, x.paid()));
        if (p == null) {
            return;
        }
        List<QuestStore.Done> achieved = done.stream().filter(x -> x.goal() != null).toList();
        for (QuestStore.Done x : done) {
            if (x.all()) {
                plugin.messages().send(p, "quests.all-done", tags(p, x.paid()));
            } else if (x.goal() == null) {
                plugin.messages().send(p, "quests.done", tags(p, x.paid(), "quest", today != null && x.quest() < today.quests().size() ? today.quests().get(x.quest()).text() : ""));
            } else if (achieved.size() <= 3) {
                plugin.messages().send(p, "quests.achievement", tags(p, x.paid(), "name", x.goal().name(), "text", x.goal().text()));
            }
        }
        if (achieved.size() > 3) {
            long coins = achieved.stream().mapToLong(x -> x.paid().coins()).sum(), xp = achieved.stream().mapToLong(x -> x.paid().xp()).sum();
            plugin.messages().send(p, "quests.achievements", tags(p, new Progression.Paid(coins, -1, xp, Progression.Outcome.none()), "count", String.valueOf(achieved.size())));
        }
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);
    }

    /** <coins>, <xp>, <reward> (both in words, "+15 coins, +30 XP") and the pairs given. */
    private TagResolver[] tags(Player p, Progression.Paid paid, String... pairs) {
        List<TagResolver> out = new ArrayList<>();
        out.add(Placeholder.component("reward", Text.parse(reward(paid == null ? 0 : paid.coins(), paid == null ? 0 : paid.xp()))));
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            out.add(Placeholder.unparsed(pairs[i], pairs[i + 1]));
        }
        return out.toArray(TagResolver[]::new);
    }

    /**
     * "Day 3 streak" in the middle of the screen with a ping, once a day. Someone with a menu open, in a game, or still being
     * welcomed for the first time sees it as soon as that is over; after a minute it is left out.
     */
    private void streakTitle(Player p, int days, long coins, int tries) {
        QuestSettings s = settings;
        if (!p.isOnline() || !isEnabled() || tries <= 0 || days < 1 || s.title().isBlank() && s.subtitle().isBlank() && s.sound().isEmpty()) {
            return;
        }
        boolean welcomed = !p.hasPlayedBefore() && System.currentTimeMillis() - p.getLastLogin() < 6500;
        if (welcomed || Calm.playing(p) || !Set.of(InventoryType.CRAFTING, InventoryType.CREATIVE).contains(p.getOpenInventory().getType())) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> streakTitle(p, days, coins, tries - 1), 20L);
            return;
        }
        TagResolver tags = TagResolver.resolver(tags(p, new Progression.Paid(coins, -1, 0, Progression.Outcome.none()), "days", String.valueOf(days)));
        boolean pack = plugin.packLoaded(p);
        // Nothing to claim: no small line that says so.
        String small = coins > 0 || !s.subtitle().contains("<reward>") ? s.subtitle() : "";
        if (!s.title().isBlank() || !small.isBlank()) {
            p.showTitle(Title.title(Text.parse(s.title(), pack, tags), Text.parse(small, pack, tags), Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2500), Duration.ofMillis(500))));
        }
        Sounds.play(p, s.sound());
    }

    private String reward(long coins, long xp) {
        List<String> parts = new ArrayList<>();
        if (coins > 0) {
            parts.add("<gold>+" + Currency.number(coins) + " " + Text.escape(Currency.name(coins).toLowerCase(java.util.Locale.ROOT)) + "</gold>");
        }
        if (xp > 0) {
            parts.add("<aqua>+" + xp + " XP</aqua>");
        }
        return parts.isEmpty() ? "" : String.join("<gray>, </gray>", parts);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        // After the join messages, so that this is not lost between them.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && isEnabled()) {
                visit(p);
            }
        }, 80L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        seen.remove(event.getPlayer().getUniqueId());
        visited.remove(event.getPlayer().getUniqueId());
    }

    // ---- Menus --------------------------------------------------------------------------------

    /** Reads where the player is, then shows a page. */
    private void show(Player p, java.util.function.BiConsumer<Player, Seen> page) {
        QuestStore.Day d = today;
        if (d == null) {
            plugin.messages().send(p, "quests.not-yet");
            return;
        }
        UUID id = p.getUniqueId();
        String now = day;
        plugin.database().query(c -> look(c, id, now, d)).whenComplete((s, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.messages().send(p, "quests.failed");
            } else if (p.isOnline() && now.equals(day)) {
                seen.put(id, s);
                page.accept(p, s);
            }
        }));
    }

    static String bar(long have, long need) {
        int full = need <= 0 ? 10 : (int) Math.min(10, have * 10 / need);
        return "<green>" + "■".repeat(full) + "<dark_gray>" + "■".repeat(10 - full);
    }

    private static ItemStack shine(ItemStack item, boolean on) {
        item.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, on);
        return item;
    }

    public void openQuests(Player p) {
        show(p, this::quests);
    }

    public void openAchievements(Player p) {
        show(p, (who, s) -> achievements(who, s, 0));
    }

    public void openRewards(Player p) {
        show(p, this::rewards);
    }

    /** The time of the last minute is saved first, so that the menu is right to the minute. */
    public void openPlaytime(Player p) {
        var time = plugin.playtime();
        if (time == null || !time.isEnabled()) {
            show(p, (who, s) -> playtime(who, s, 0));
            return;
        }
        time.flush(p.getUniqueId()).whenComplete((v, e) -> plugin.sync(() -> show(p, (who, s) -> playtime(who, s, -1))));
    }

    /** A page of playtime rewards, 28 on each. Page -1: the one with the next thing to do. */
    private void playtime(Player p, Seen s, int wanted) {
        List<QuestSettings.PlayReward> all = settings.playtime(), ready = s.played(settings);
        int pages = Math.max(1, (all.size() + 27) / 28), at = 0;
        while (wanted < 0 && at < all.size() - 1 && s.claimed().contains(all.get(at).hours())) {
            at++;
        }
        int page = Math.min(pages - 1, wanted < 0 ? at / 28 : wanted);
        Menu menu = new Menu(p, 6, Text.parse("<primary>Playtime rewards" + (pages > 1 ? " " + (page + 1) + "/" + pages : "")));
        long got = all.stream().filter(r -> s.claimed().contains(r.hours())).count();
        menu.set(4, Items.item(Material.RECOVERY_COMPASS, "<gold><bold>" + s.active() / HOUR + "h " + s.active() / 60_000 % 60 + "m played",
                List.of("<gray>Time on every server counts.", "<gray>Time away from your keyboard doesn't.", "", "<gray>Claimed <white>" + got + "<gray>/" + all.size()), TagResolver.empty()), (who, click) -> { });
        for (int i = page * 28; i < Math.min(all.size(), page * 28 + 28); i++) {
            QuestSettings.PlayReward r = all.get(i);
            boolean done = s.claimed().contains(r.hours()), open = ready.contains(r);
            long need = r.hours() * HOUR, left = Math.max(1, (need - s.active() + 59_999) / 60_000);
            List<String> lore = new ArrayList<>(List.of("<gray>Play for <white>" + hours(r.hours()) + "</white> in all"));
            if (!done && !open) {
                lore.add(bar(s.active(), need) + " <gray>" + (left >= 60 ? left / 60 + "h " : "") + left % 60 + "m to go");
            }
            lore.addAll(List.of("", orNothing(reward(r.coins(), r.xp())), "", done ? "<green>✔ Claimed" : open ? "<highlight>» Click to claim" : "<gray>Keep playing to unlock it"));
            menu.set(9 + i % 28 / 7 * 9 + 1 + i % 7, shine(Items.item(done ? Material.LIME_DYE : open ? Material.CHEST_MINECART : Material.CLOCK,
                    (done ? "<green><bold>" : open ? "<gold><bold>" : "<white><bold>") + "Level " + (i + 1), lore, TagResolver.empty()), open), (who, click) -> {
                if (open) {
                    claimPlaytime(who, r.hours(), page);
                }
            });
        }
        if (page > 0) {
            menu.set(45, Items.item(Material.ARROW, "<gray>Previous page", List.of(), TagResolver.empty()), (who, click) -> playtime(who, s, page - 1));
        }
        menu.set(49, Items.item(Material.ARROW, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> openRewards(who));
        if (ready.size() > 1) {
            menu.set(50, shine(Items.item(Material.GOLD_INGOT, "<gold><bold>Claim all " + ready.size(), List.of(orNothing(reward(ready.stream().mapToLong(QuestSettings.PlayReward::coins).sum(), ready.stream().mapToLong(QuestSettings.PlayReward::xp).sum())),
                    "", "<highlight>» Click to claim"), TagResolver.empty()), true), (who, click) -> claimPlaytime(who, 0, page));
        }
        if (page < pages - 1) {
            menu.set(53, Items.item(Material.ARROW, "<gray>Next page", List.of(), TagResolver.empty()), (who, click) -> playtime(who, s, page + 1));
        }
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    /** One of them, or with 0 hours all that are ready. */
    private void claimPlaytime(Player p, int hours, int page) {
        UUID id = p.getUniqueId();
        QuestSettings s = settings;
        Progression.Context ctx = plugin.rewardContext();
        plugin.database().transaction(c -> new Object[]{QuestStore.claimPlaytime(c, id, hours, s, ctx), QuestStore.active(c, id), QuestStore.claimedHours(c, id)}).whenComplete((r, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Quests] Could not pay the playtime reward of " + p.getName() + ": " + e.getMessage());
                plugin.messages().send(p, "quests.failed");
                return;
            }
            Progression.Paid got = (Progression.Paid) r[0];
            if (got != null) {
                paid(id, got);
            }
            Seen was = seen.get(id);
            if (!p.isOnline() || was == null) {
                return;
            }
            @SuppressWarnings("unchecked") Set<Integer> claimed = (Set<Integer>) r[2];
            Seen now = was.with((Long) r[1], claimed);
            seen.put(id, now);
            if (got != null) {
                plugin.messages().send(p, "quests.playtime-claimed", tags(p, got));
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.6f);
            }
            playtime(p, now, page);
        }));
    }

    /** How many days in a row a player who is online is at. */
    public int streakOf(UUID id) {
        Seen s = seen.get(id);
        return s == null ? 0 : s.streak().days();
    }

    /** The week of the streak, the welcome back gift, and the way to the quests and the tags. */
    private void rewards(Player p, Seen s) {
        Menu menu = new Menu(p, 5, Text.parse("<primary>Rewards"));
        int days = s.streak().days(), week = days == 0 ? 0 : (days - 1) / 7 * 7;
        menu.set(4, shine(Items.item(Material.BLAZE_POWDER, "<gold><bold>" + days + (days == 1 ? " day" : " days in a row"),
                List.of("<gray>Come online every day: it pays more", "<gray>each day, and a bonus every week.", "", "<gray>Best <white>" + s.streak().best()), TagResolver.empty()), days >= 7), (who, click) -> { });
        for (int i = 1; i <= 7; i++) {
            int day = week + i;
            boolean ready = s.ready().contains(day), done = day <= days && !ready;
            menu.set(9 + i, shine(Items.item(ready ? Material.CHEST_MINECART : done ? Material.LIME_DYE : i == 7 ? Material.ENDER_CHEST : Material.GRAY_DYE, (ready ? "<gold><bold>" : done ? "<green><bold>" : "<white><bold>") + "Day " + day,
                    List.of(orNothing(reward(settings.streakPay(day), 0)), "", ready ? "<highlight>» Click to claim" : done ? "<green>✔ Claimed" : day == days + 1 ? "<gray>" + (days == 0 ? "Next" : "Tomorrow") : "<gray>In " + (day - days) + " days"), TagResolver.empty()), ready),
                    (who, click) -> {
                        if (ready) {
                            claim(who, false);
                        }
                    });
        }
        if (!s.ready().isEmpty()) {
            long coins = s.ready().stream().mapToLong(settings::streakPay).sum();
            menu.set(22, shine(Items.item(Material.GOLD_INGOT, "<gold><bold>Claim your daily reward", List.of(reward(coins, 0), "", "<highlight>» Click to claim"), TagResolver.empty()), true), (who, click) -> claim(who, false));
        } else {
            boolean wait = days > 0 && visited.contains(p.getUniqueId());
            long minutes = java.time.Duration.between(java.time.ZonedDateTime.now(settings.zone()), LocalDate.now(settings.zone()).plusDays(1).atStartOfDay(settings.zone())).toMinutes() + 1;
            menu.set(22, Items.item(Material.CLOCK, "<white><bold>" + (wait ? "Come back tomorrow" : "Nothing to claim yet"),
                    List.of("<gray>Next in <white>" + minutes / 60 + "h " + minutes % 60 + "m", orNothing(reward(settings.streakPay(days + 1), 0))), TagResolver.empty()), (who, click) -> { });
        }
        QuestSettings.Gift gift = s.gift() == 0 ? null : settings.gift(s.gift());
        if (gift != null) {
            menu.set(29, shine(Items.item(Material.CAKE, "<gold><bold>Welcome back!", List.of("<gray>We missed you. This is for you:", reward(gift.coins(), gift.xp()), "", "<highlight>» Click to open it"), TagResolver.empty()), true), (who, click) -> claim(who, true));
        } else if (!settings.gifts().isEmpty()) {
            menu.set(29, Items.item(Material.CAKE, "<gray><bold>Welcome back gift", List.of("<gray>Waits here for who comes back", "<gray>after <white>" + settings.gifts().get(0).days() + "</white> days or more."), TagResolver.empty()), (who, click) -> { });
        }
        if (!settings.playtime().isEmpty()) {
            int played = s.played(settings).size();
            menu.set(30, shine(Items.item(Material.CLOCK, "<aqua><bold>Playtime rewards", List.of("<gray>You played <white>" + hours(s.active() / HOUR), played > 0 ? "<gold>" + played + " to claim" : "<gray>More the longer you play", "", "<highlight>» Click to open"), TagResolver.empty()), played > 0),
                    (who, click) -> openPlaytime(who));
        }
        long done = s.steps().stream().filter(QuestStore.Step::done).count();
        menu.set(32, Items.item(Material.NETHER_STAR, "<primary><bold>Quests", List.of("<gray>Today <white>" + done + "<gray>/" + s.steps().size(), "", "<highlight>» Click to open"), TagResolver.empty()), (who, click) -> openQuests(who));
        if (plugin.cosmetics() != null && plugin.cosmetics().isEnabled()) {
            menu.set(33, Items.item(Material.NAME_TAG, "<yellow><bold>Tag collection", List.of("<gray>Every tag, and how to get it.", "", "<highlight>» Click to open"), TagResolver.empty()), (who, click) -> plugin.cosmetics().tags().openAll(who, 0));
        }
        menu.set(40, Items.item(Material.GOLD_NUGGET, "<gray>Other ways to earn", List.of("<highlight>» Click to see them"), TagResolver.empty()), (who, click) -> who.performCommand("menu rewards"));
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private void claim(Player p, boolean gift) {
        UUID id = p.getUniqueId();
        String now = day;
        QuestStore.Day d = today;
        QuestSettings s = settings;
        Progression.Context ctx = plugin.rewardContext();
        if (d == null) {
            plugin.messages().send(p, "quests.not-yet");
            return;
        }
        plugin.database().transaction(c -> new Object[]{gift ? QuestStore.claimGift(c, id, s, ctx) : QuestStore.claimDays(c, id, now, s, ctx), look(c, id, now, d)}).whenComplete((r, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Quests] Could not pay the reward of " + p.getName() + ": " + e.getMessage());
                plugin.messages().send(p, "quests.failed");
                return;
            }
            Progression.Paid got = (Progression.Paid) r[0];
            if (got != null) {
                paid(id, got);
            }
            if (!p.isOnline() || !now.equals(day)) {
                return;
            }
            Seen at = (Seen) r[1];
            seen.put(id, at);
            if (got != null) {
                plugin.messages().send(p, gift ? "quests.back-claimed" : "quests.daily-claimed", tags(p, got));
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.6f);
            }
            rewards(p, at);
        }));
    }

    private void quests(Player p, Seen s) {
        Menu menu = new Menu(p, 5, Text.parse("<primary>Quests"));
        int days = s.streak().days();
        List<String> lore = new ArrayList<>(List.of("<gray>Come online every day to keep it going.", "", "<gray>Best <white>" + s.streak().best(), "<gray>Tomorrow " + orNothing(reward(settings.streakPay(days + 1), 0)), ""));
        List<String> after = List.of("", s.waits() > 0 ? "<highlight>» Click to claim your reward" : "<highlight>» Click for your rewards");
        int inWeek = days == 0 ? 0 : (days - 1) % 7 + 1;
        lore.add("<gold>" + "■".repeat(inWeek) + "<dark_gray>" + "■".repeat(7 - inWeek) + " <gray>to the week's bonus");
        lore.addAll(after);
        menu.set(4, shine(Items.item(Material.BLAZE_POWDER, "<gold><bold>" + days + (days == 1 ? " day" : " days in a row"), lore, TagResolver.empty()), days >= 7 || s.waits() > 0), (who, click) -> openRewards(who));
        List<QuestStore.Daily> quests = today == null ? List.of() : today.quests();
        int[] slots = quests.size() == 1 ? new int[]{22} : quests.size() == 2 ? new int[]{21, 23} : new int[]{20, 22, 24};
        for (int i = 0; i < Math.min(slots.length, quests.size()); i++) {
            QuestStore.Daily q = quests.get(i);
            QuestStore.Step step = i < s.steps().size() ? s.steps().get(i) : new QuestStore.Step(0, false);
            int scale = q.type().equals("minutes") ? 60 : 1;
            menu.set(slots[i], shine(Items.item(step.done() ? Material.LIME_DYE : icon(q), (step.done() ? "<green><bold>" : "<white><bold>") + Text.escape(q.text()),
                    List.of(bar(step.done() ? q.need() : step.have(), q.need()) + " <white>" + (step.done() ? q.amount() : step.have() / scale) + "<gray>/" + q.amount(), "", reward(q.coins(), q.xp()),
                            step.done() ? "<green>✔ Done" : "<gray>Until midnight"), TagResolver.empty()), step.done()), (who, click) -> { });
        }
        boolean all = !s.steps().isEmpty() && s.steps().stream().allMatch(QuestStore.Step::done);
        menu.set(31, Items.item(all ? Material.LIME_STAINED_GLASS : Material.CHEST, "<yellow><bold>All of them", List.of("<gray>For doing every quest of a day", "", reward(settings.allCoins(), settings.allXp()), all ? "<green>✔ Done" : "<gray>On top of the quests themselves"), TagResolver.empty()),
                (who, click) -> { });
        long have = goals.stream().filter(g -> s.earned().contains(g.id())).count();
        menu.set(40, Items.item(Material.NETHER_STAR, "<primary><bold>Achievements", List.of("<white>" + have + "<gray>/" + goals.size(), "", "<highlight>» Click to see them"), TagResolver.empty()), (who, click) -> openAchievements(who));
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private static String orNothing(String reward) {
        return reward.isEmpty() ? "<white>nothing extra" : reward;
    }

    private Material icon(QuestStore.Daily q) {
        var minigames = plugin.minigames();
        var info = q.game().isEmpty() || minigames == null || minigames.settings() == null ? null : minigames.settings().games().get(q.game());
        return switch (q.type()) {
            case "play-game" -> info == null ? Material.BOW : Items.material(info.material(), Material.BOW);
            case "win", "podium" -> Material.GOLD_INGOT;
            case "kills" -> Material.IRON_SWORD;
            case "minutes" -> Material.CLOCK;
            case "session" -> Material.SLIME_BALL;
            case "different" -> Material.COMPASS;
            case "challenge" -> Material.WRITABLE_BOOK;
            default -> Material.BOW;
        };
    }

    /** The inside of a six-row menu: four rows of seven. */
    private static final int[] INSIDE = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

    /** Those about the whole server on the first page, then a button for each game. */
    private void achievements(Player p, Seen s, int page) {
        List<Goals.Goal> general = goals.stream().filter(g -> g.game().isEmpty()).toList();
        List<String> perGame = page == 0 ? List.of() : List.copyOf(games.keySet());
        Menu menu = new Menu(p, 6, Text.parse("<primary>Achievements" + (page == 0 ? "" : " <dark_gray>·</dark_gray> Games")));
        for (int i = 0; page == 0 && i < Math.min(INSIDE.length, general.size()); i++) {
            menu.set(INSIDE[i], goal(general.get(i), s), (who, click) -> { });
        }
        for (int i = 0; i < Math.min(INSIDE.length, perGame.size()); i++) {
            String game = perGame.get(i);
            List<Goals.Goal> of = goals.stream().filter(g -> g.game().equals(game)).toList();
            long have = of.stream().filter(g -> s.earned().contains(g.id())).count();
            var info = plugin.minigames() == null || plugin.minigames().settings() == null ? null : plugin.minigames().settings().games().get(game);
            menu.set(INSIDE[i], shine(Items.item(info == null ? Material.BOW : Items.material(info.material(), Material.BOW), "<white><bold>" + Text.escape(games.getOrDefault(game, game)),
                    List.of(bar(have, of.size()) + " <white>" + have + "<gray>/" + of.size(), "", "<highlight>» Click to see them"), TagResolver.empty()), have == of.size()), (who, click) -> show(who, (x, now) -> game(x, now, game)));
        }
        menu.set(49, Items.item(Material.ARROW, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> openQuests(who));
        if (page == 0 && !games.isEmpty() && !settings.tiers().isEmpty()) {
            menu.set(50, Items.item(Material.BOW, "<primary><bold>By game", List.of("<gray>Achievements of every game.", "", "<highlight>» Click to choose a game"), TagResolver.empty()), (who, click) -> show(who, (x, now) -> achievements(x, now, 1)));
        } else if (page > 0) {
            menu.set(48, Items.item(Material.NETHER_STAR, "<primary><bold>Server", List.of("<highlight>» Click for the general ones"), TagResolver.empty()), (who, click) -> openAchievements(who));
        }
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    /** One game: a row for each sort, in steps. */
    private void game(Player p, Seen s, String game) {
        Menu menu = new Menu(p, 5, Text.parse("<primary>" + Text.escape(games.getOrDefault(game, game))));
        int row = 1;
        for (QuestSettings.Tier t : settings.tiers()) {
            List<Goals.Goal> steps = goals.stream().filter(g -> g.game().equals(game) && g.id().startsWith("game:" + game + ":" + t.type() + ":")).toList();
            int first = row * 9 + Math.max(0, 4 - (steps.size() - 1));
            for (int i = 0; i < Math.min(steps.size(), 5); i++) {
                menu.set(first + i * 2, goal(steps.get(i), s), (who, click) -> { });
            }
            row++;
        }
        menu.set(40, Items.item(Material.ARROW, "<gray>Back", List.of(), TagResolver.empty()), (who, click) -> show(who, (x, now) -> achievements(x, now, 1)));
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    private ItemStack goal(Goals.Goal g, Seen s) {
        boolean done = s.earned().contains(g.id());
        long have = done ? g.need() : Goals.have(g, settings, s.facts(), games.keySet());
        Material icon = !g.icon().isEmpty() ? Items.material(g.icon(), Material.PAPER) : g.id().contains(":win:") ? Material.GOLD_INGOT : g.id().contains(":hours:") ? Material.CLOCK : Material.IRON_SWORD;
        List<String> lore = new ArrayList<>();
        if (!g.text().isEmpty()) {
            lore.add("<gray>" + Text.escape(g.text()));
        }
        lore.add(bar(have, g.need()) + " <white>" + have + "<gray>/" + g.need());
        lore.add("");
        lore.add(orNothing(reward(g.coins(), g.xp())));
        if (done) {
            lore.add("<green>✔ Yours");
        }
        return shine(Items.item(done ? icon : Material.GRAY_DYE, (done ? "<green><bold>" : "<white><bold>") + Text.escape(g.name()), lore, TagResolver.empty()), done);
    }

    public static List<CoreCommand> commands(PHUWMCCore plugin, QuestsModule module) {
        return List.of(new Open(plugin, module, "quests", "Today's quests", List.of("quest")),
                new Open(plugin, module, "rewards", "Claim your daily reward and gifts", List.of("daily", "streak", "gifts")),
                new Open(plugin, module, "playtimerewards", "Claim rewards for the time you played", List.of("playtimereward", "ptrewards")),
                new Open(plugin, module, "achievements", "Your achievements", List.of("achievement")));
    }

    private static final class Open extends CoreCommand {
        private final QuestsModule module;

        Open(PHUWMCCore plugin, QuestsModule module, String name, String description, List<String> aliases) {
            super(plugin, name, description, aliases, "quests", USE);
            this.module = module;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p != null) {
                if (name().equals("rewards")) {
                    module.openRewards(p);
                } else if (name().equals("playtimerewards")) {
                    module.openPlaytime(p);
                } else if (name().equals("achievements")) {
                    module.openAchievements(p);
                } else {
                    module.openQuests(p);
                }
            }
        }
    }
}
