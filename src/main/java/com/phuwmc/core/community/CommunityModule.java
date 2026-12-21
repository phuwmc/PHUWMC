package com.phuwmc.core.community;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.antispam.SpamFilter;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.economy.EconomyModule;
import com.phuwmc.core.levels.Progression;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Community rewards: every N public chat messages that were actually sent (MONITOR,
 * not cancelled, so anti-spam and mutes already had their say) pay a small reward.
 * The counter and the reward are saved in one transaction.
 */
public final class CommunityModule extends Module implements Listener {

    public record Settings(int needed, long coins, long xp, List<String> message, List<Sounds.Entry> sound,
                           int minLength, long gapMs, int progressEvery, String progress) {
    }

    /** What was last counted for an online player (to ignore repeats and rapid fire). */
    private static final class Last {
        long time;
        String normalized = "";
        volatile int progress;
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final Map<UUID, Last> last = new ConcurrentHashMap<>();

    public CommunityModule(PHUWMCCore plugin) {
        super(plugin, "community");
        this.file = new ConfigFile(plugin, "community-rewards.yml");
    }

    static Settings parse(Cfg c) {
        return new Settings(c.integer("messages-needed", 1, 100_000), c.integer("reward.coins", 0, 1_000_000),
                c.integer("reward.xp", 0, 1_000_000), c.lines("reward.message"), Sounds.parse(c, "reward.sound"),
                c.integer("min-length", 0, 256), (long) (c.decimal("seconds-between-counted", 0, 3600) * 1000),
                c.integer("progress-every", 0, 100_000), c.string("progress"));
    }

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Community rewards need the database, which isn't available (" + plugin.databaseProblem() + "). The community module is OFF.");
            return ReloadResult.FAILED;
        }
        ConfigFile.Loaded<Settings> loaded = file.load(CommunityModule::parse);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(CommunityModule::parse);
        listen(this);
        plugin.getServer().getOnlinePlayers().forEach(this::load);
        plugin.placeholders().register("community_progress", p -> {
            Last l = p == null ? null : last.get(p.getUniqueId());
            return l == null ? "0" : String.valueOf(l.progress % Math.max(1, settings.needed()));
        });
        plugin.placeholders().register("community_goal", p -> String.valueOf(settings.needed()));
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(CommunityModule::parse);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        plugin.placeholders().unregister("community_progress");
        plugin.placeholders().unregister("community_goal");
        last.clear();
    }

    private void load(Player p) {
        UUID id = p.getUniqueId();
        Last l = last.computeIfAbsent(id, k -> new Last());
        plugin.database().query(c -> progress(c, id)).thenAccept(n -> l.progress = n);
    }

    static int progress(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT progress FROM community WHERE uuid=?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /**
     * Counts one message. When the counter reaches the goal it starts again from the
     * remainder and the reward is paid, all in this transaction.
     *
     * @return [new progress, rewards earned now]
     */
    public static int[] count(Connection c, UUID id, int needed) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO community(uuid) VALUES(?)")) {
            s.setString(1, id.toString());
            s.executeUpdate();
        }
        int progress = progress(c, id) + 1;
        int rewards = 0;
        while (progress >= needed) {
            progress -= needed;
            rewards++;
        }
        try (PreparedStatement s = c.prepareStatement(
                "UPDATE community SET progress=?, total=total+1, rewards=rewards+? WHERE uuid=?")) {
            s.setInt(1, progress);
            s.setInt(2, rewards);
            s.setString(3, id.toString());
            s.executeUpdate();
        }
        return new int[]{progress, rewards};
    }

    /** Only messages that were really sent: anti-spam and mutes cancel theirs earlier. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player p = event.getPlayer();
        Settings s = settings;
        String raw = PlainTextComponentSerializer.plainText().serialize(event.message());
        String normalized = SpamFilter.normalize(raw);
        if (normalized.length() < s.minLength()) {
            return;
        }
        Last l = last.computeIfAbsent(p.getUniqueId(), k -> new Last());
        long now = System.currentTimeMillis();
        synchronized (l) {
            if (now - l.time < s.gapMs() || normalized.equals(l.normalized)) {
                return;
            }
            l.time = now;
            l.normalized = normalized;
        }
        UUID id = p.getUniqueId();
        // Settings for the transaction are read on the main thread (economy and levels state).
        plugin.sync(() -> record(p, id, s));
    }

    private void record(Player p, UUID id, Settings s) {
        Progression.Context ctx = plugin.rewardContext();
        String name = p.getName();
        plugin.database().transaction(c -> {
            int[] r = count(c, id, s.needed());
            Progression.Paid paid = null;
            for (int i = 0; i < r[1]; i++) {
                paid = Progression.earn(c, id, s.coins(), s.xp(), "community", s.needed() + " chat messages", ctx);
            }
            return new Object[]{r[0], r[1], paid};
        }).whenComplete((res, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("Could not save " + name + "'s community progress: " + e.getMessage());
                return;
            }
            int progress = (Integer) res[0];
            int rewards = (Integer) res[1];
            Last l = last.get(id);
            if (l != null) {
                l.progress = progress;
            }
            if (rewards > 0) {
                Progression.Paid paid = (Progression.Paid) res[2];
                plugin.getLogger().info("[Community] Gave " + name + " " + paid.coins() + " coins and " + paid.xp()
                        + " XP for " + s.needed() + " chat messages.");
                EconomyModule eco = plugin.economy();
                if (eco != null && paid.balance() >= 0) {
                    eco.cached(id, paid.balance());
                }
                if (p.isOnline()) {
                    boolean pack = plugin.packLoaded(p);
                    TagResolver tags = TagResolver.resolver(
                            Placeholder.unparsed("coins", eco != null ? eco.number(paid.coins()) : String.valueOf(paid.coins())),
                            com.phuwmc.core.economy.EconomyModule.amountTag("coins_amount", paid.coins(), pack),
                            Placeholder.unparsed("xp", String.valueOf(paid.xp())),
                            Placeholder.unparsed("goal", String.valueOf(s.needed())));
                    for (String line : s.message()) {
                        p.sendMessage(Text.parse(line, pack, tags));
                    }
                    Sounds.play(p, s.sound());
                }
                plugin.deliverLevels(id, paid.levels());
            } else if (s.progressEvery() > 0 && progress % s.progressEvery() == 0 && p.isOnline() && !s.progress().isEmpty()) {
                com.phuwmc.core.core.ActionBars.send(p, Text.parse(s.progress(), plugin.packLoaded(p), Placeholder.unparsed("progress", String.valueOf(progress)),
                        Placeholder.unparsed("goal", String.valueOf(s.needed()))));
            }
        }));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        load(event.getPlayer());
    }
}
