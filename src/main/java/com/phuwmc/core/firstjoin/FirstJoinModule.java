package com.phuwmc.core.firstjoin;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.economy.EconomyModule;
import com.phuwmc.core.levels.Progression;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * A player's very first join: a broadcast, a private welcome and a one-time coin gift.
 *
 * "First" is decided by the database (reward flag "first-join"), claimed in the same
 * transaction as the gift, so it happens once per UUID ever. Players who had joined before
 * this feature existed (Minecraft knows them) only get their flag set, silently.
 */
public final class FirstJoinModule extends Module implements Listener {

    public static final String FLAG = "first-join";

    public record Settings(List<String> broadcast, int welcomeDelay, List<String> welcome, boolean titleOn, String title,
                           String subtitle, long coins, String rewardMessage, List<Sounds.Entry> sound) {
    }

    private final ConfigFile file;
    private volatile Settings settings;

    public FirstJoinModule(PHUWMCCore plugin) {
        super(plugin, "firstjoin");
        this.file = new ConfigFile(plugin, "first-join.yml");
    }

    static Settings parse(Cfg c) {
        return new Settings(c.lines("broadcast"), c.integer("welcome.delay-seconds", 0, 600),
                c.bool("welcome.lines-in-chat") ? c.lines("welcome.lines") : List.of(),
                c.bool("welcome.title.enabled"), c.string("welcome.title.title"), c.string("welcome.title.subtitle"),
                c.integer("reward.coins", 0, 1_000_000), c.string("reward.message"), Sounds.parse(c, "reward.sound"));
    }

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("First-join rewards need the database, which isn't available (" + plugin.databaseProblem() + "). The firstjoin module is OFF.");
            return ReloadResult.FAILED;
        }
        ConfigFile.Loaded<Settings> loaded = file.load(FirstJoinModule::parse);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(FirstJoinModule::parse);
        listen(this);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(FirstJoinModule::parse);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        return loaded.result();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        // Known to the server before (played on this world) = a returning player from before this feature.
        boolean knownBefore = player.hasPlayedBefore();
        Settings s = settings;
        Progression.Context ctx = plugin.rewardContext();
        String name = player.getName();
        plugin.database().transaction(c -> {
            if (!RewardFlags.claim(c, id, FLAG)) {
                return null; // joined before
            }
            if (knownBefore || s.coins() <= 0) {
                return new Progression.Paid(0, -1, 0, Progression.Outcome.none());
            }
            return Progression.reward(c, id, s.coins(), 0, "first-join", "welcome gift", ctx);
        }).whenComplete((paid, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("Could not check whether " + name + " is new: " + e.getMessage());
                return;
            }
            if (paid == null || knownBefore) {
                return;
            }
            welcomeNewPlayer(player, paid, s);
        }));
    }

    private void welcomeNewPlayer(Player player, Progression.Paid paid, Settings s) {
        plugin.getLogger().info("[First join] " + player.getName() + " joined for the first time"
                + (paid.coins() > 0 ? " (welcome gift: " + paid.coins() + " coins)." : "."));
        if (!plugin.isVanished(player)) {
            for (String line : s.broadcast()) {
                String text = plugin.placeholders().apply(line, player);
                plugin.getServer().getConsoleSender().sendMessage(Text.parse(text, false));
                var network = plugin.network();
                if (network != null && network.active()) {
                    network.say(Text.parse(text, false)); // the other servers of the network welcome them too
                }
                for (Player online : plugin.getServer().getOnlinePlayers()) {
                    if (!com.phuwmc.core.core.Calm.quiet(online) || online == player) {
                        online.sendMessage(Text.parse(text, plugin.packLoaded(online)));
                    }
                }
            }
        }
        EconomyModule eco = plugin.economy();
        if (eco != null && paid.balance() >= 0) {
            eco.cached(player.getUniqueId(), paid.balance());
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            for (String line : s.welcome()) {
                player.sendMessage(Text.parse(plugin.placeholders().apply(line, player), plugin.packLoaded(player)));
            }
            if (s.titleOn()) {
                player.showTitle(Title.title(Text.parse(plugin.placeholders().apply(s.title(), player), plugin.packLoaded(player)),
                        Text.parse(plugin.placeholders().apply(s.subtitle(), player), plugin.packLoaded(player)),
                        Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(3), Duration.ofMillis(800))));
            }
            if (paid.coins() > 0 && !s.rewardMessage().isEmpty()) {
                player.sendMessage(Text.parse(s.rewardMessage(), plugin.packLoaded(player), Placeholder.unparsed("coins",
                        eco != null ? eco.number(paid.coins()) : String.valueOf(paid.coins())),
                            com.phuwmc.core.economy.EconomyModule.amountTag("coins_amount", paid.coins())));
                Sounds.play(player, s.sound());
            }
        }, Math.max(1, s.welcomeDelay() * 20L));
    }
}
