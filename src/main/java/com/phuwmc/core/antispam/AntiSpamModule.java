package com.phuwmc.core.antispam;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.ranks.Rank;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Anti-spam for public chat (antispam.yml). Runs after the mute check and before chat is
 * formatted; a blocked message is cancelled, so it is never sent and never counted for
 * community rewards.
 */
public final class AntiSpamModule extends Module implements Listener {

    public static final String BYPASS = "phuwmc.antispam.bypass";

    public record Settings(SpamFilter.Rules rules, long cooldownMs, Map<String, Long> rankCooldownMs,
                           boolean autoMute, int autoMuteBlocks, long autoMuteWindowMs, String autoMuteDuration,
                           String autoMuteReason, Map<SpamFilter.Kind, String> messages, String staffMessage) {
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final Map<UUID, SpamFilter.History> histories = new ConcurrentHashMap<>();

    public AntiSpamModule(PHUWMCCore plugin) {
        super(plugin, "antispam");
        this.file = new ConfigFile(plugin, "antispam.yml");
    }

    static Settings parse(Cfg c) {
        SpamFilter.Rules rules = new SpamFilter.Rules(
                c.bool("cooldown.enabled"),
                c.bool("duplicates.enabled"), (long) (c.decimal("duplicates.window-seconds", 1, 3600) * 1000),
                c.integer("duplicates.allowed", 1, 100),
                c.bool("flood.enabled"), c.integer("flood.max-messages", 1, 100), (long) (c.decimal("flood.per-seconds", 1, 600) * 1000),
                c.bool("repeated-characters.enabled"), c.integer("repeated-characters.max-in-a-row", 2, 100),
                c.bool("repeated-characters.shorten"),
                c.bool("caps.enabled"), c.integer("caps.min-letters", 1, 256), c.integer("caps.max-percent", 1, 100),
                c.bool("caps.lowercase"),
                c.bool("formatting.enabled"), c.integer("formatting.max-codes", 0, 256));
        Map<String, Long> byRank = new HashMap<>();
        ConfigurationSection ranks = c.section("cooldown.by-rank");
        if (ranks != null) {
            for (String key : ranks.getKeys(false)) {
                Object v = ranks.get(key);
                if (v instanceof Number n && n.doubleValue() >= 0 && n.doubleValue() <= 3600) {
                    byRank.put(key.toLowerCase(Locale.ROOT), (long) (n.doubleValue() * 1000));
                } else {
                    c.warn("cooldown.by-rank." + key + " should be a number of seconds. Skipped.");
                }
            }
        }
        long autoMuteWindow = (long) (c.decimal("auto-mute.within-seconds", 5, 3600) * 1000);
        String duration = c.string("auto-mute.duration");
        Long parsed = Durations.parse(duration);
        if (parsed == null || parsed <= 0) {
            c.warn("auto-mute.duration '" + duration + "' isn't a time such as 5min or 1h. Using 5min.");
            duration = "5min";
        }
        Map<SpamFilter.Kind, String> messages = new EnumMap<>(SpamFilter.Kind.class);
        for (SpamFilter.Kind k : SpamFilter.Kind.values()) {
            messages.put(k, c.string("messages." + k.name().toLowerCase(Locale.ROOT).replace('_', '-')));
        }
        return new Settings(rules, (long) (c.decimal("cooldown.seconds", 0, 3600) * 1000), Map.copyOf(byRank),
                c.bool("auto-mute.enabled"), c.integer("auto-mute.blocked-messages", 2, 100), autoMuteWindow, duration,
                c.string("auto-mute.reason"), Map.copyOf(messages), c.string("messages.auto-muted-staff"));
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(AntiSpamModule::parse);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(AntiSpamModule::parse);
        listen(this);
        // Forget players who left more than 10 minutes ago (kept until then, so rejoining resets nothing).
        repeat(() -> {
            histories.keySet().removeIf(id -> plugin.getServer().getPlayer(id) == null
                    && System.currentTimeMillis() - lastSeen.getOrDefault(id, 0L) > 10 * Durations.MINUTE);
            lastSeen.keySet().removeIf(id -> !histories.containsKey(id));
        }, 6000, 6000);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(AntiSpamModule::parse);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        histories.clear();
        lastSeen.clear();
    }

    private long cooldownFor(Player p) {
        Settings s = settings;
        Rank rank = plugin.rankOf(p.getUniqueId());
        if (rank != null) {
            Long ms = s.rankCooldownMs().get(rank.id().toLowerCase(Locale.ROOT));
            if (ms != null) {
                return ms;
            }
        }
        return s.cooldownMs();
    }

    /** After the mute check (LOWEST), before formatting (NORMAL) and community rewards (MONITOR). */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player p = event.getPlayer();
        if (p.hasPermission(BYPASS)) {
            return;
        }
        Settings s = settings;
        String raw = PlainTextComponentSerializer.plainText().serialize(event.message());
        SpamFilter.History h = histories.computeIfAbsent(p.getUniqueId(), k -> new SpamFilter.History());
        long now = System.currentTimeMillis();
        SpamFilter.Verdict v;
        int blocks = 0;
        synchronized (h) {
            v = SpamFilter.check(h, raw, now, cooldownFor(p), s.rules());
            if (!v.allowed()) {
                blocks = SpamFilter.recordBlock(h, now, s.autoMuteWindowMs());
                if (s.autoMute() && blocks >= s.autoMuteBlocks()) {
                    SpamFilter.clearBlocks(h);
                }
            }
        }
        if (v.allowed()) {
            if (!v.message().equals(raw)) {
                event.message(Component.text(v.message()));
            }
            return;
        }
        event.setCancelled(true);
        String text = s.messages().getOrDefault(v.blocked(), "");
        if (!text.isEmpty()) {
            String seconds = String.format(Locale.ROOT, "%.1f", Math.max(0.1, v.waitMs() / 1000.0));
            p.sendMessage(Text.parse(text, Placeholder.unparsed("seconds", seconds)));
        }
        if (s.autoMute() && blocks >= s.autoMuteBlocks()) {
            String name = p.getName();
            plugin.sync(() -> autoMute(name, s));
        }
    }

    private void autoMute(String name, Settings s) {
        if (!plugin.isModuleEnabled("moderation")) {
            return;
        }
        plugin.getLogger().info("[Anti-spam] Muting " + name + " for " + s.autoMuteDuration() + " (kept spamming).");
        plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(),
                "phuwmc:mute " + name + " " + s.autoMuteDuration() + " " + s.autoMuteReason());
        if (!s.staffMessage().isEmpty()) {
            Component line = Text.parse(s.staffMessage(), Placeholder.unparsed("player", name),
                    Placeholder.unparsed("duration", s.autoMuteDuration()));
            plugin.getServer().getOnlinePlayers().stream()
                    .filter(o -> o.hasPermission("phuwmc.moderation.notify"))
                    .forEach(o -> o.sendMessage(line));
        }
    }

    private final Map<UUID, Long> lastSeen = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        lastSeen.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }
}
