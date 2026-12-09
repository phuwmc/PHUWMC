package com.phuwmc.core.challenges;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.announcements.AnnouncementsModule;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Messages;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.economy.EconomyModule;
import com.phuwmc.core.levels.Progression;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Random event challenges. The clock is the announcements module's once-a-second task.
 * One challenge is open at a time. The first eligible player to finish it is paid once,
 * through the same coin and XP path as the other rewards.
 */
public final class ChallengesModule extends Module {

    public static final String PERMISSION = "phuwmc.challenge";
    public static final String ADMIN = "phuwmc.challenge.admin";

    private final ConfigFile file;
    private final ChallengeClock clock = new ChallengeClock();
    private final AnnouncementsModule.Rider rider = this::onSecond;
    private volatile ChallengeSettings settings;
    private volatile Running active;
    /** One bar per viewer, so the coin glyph matches whether that player has the pack. */
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private ChallengeListener gameplay;

    public ChallengesModule(PHUWMCCore plugin) {
        super(plugin, "challenges");
        this.file = new ConfigFile(plugin, "challenges.yml");
    }

    static final class Running {
        final String eventId;
        final Objectives.Objective objective;
        final ChallengeProgress progress = new ChallengeProgress();
        final long endsAt;

        Running(String eventId, Objectives.Objective objective, long endsAt) {
            this.eventId = eventId;
            this.objective = objective;
            this.endsAt = endsAt;
        }
    }

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Random challenges need the database (data/phuwmc.db), which isn't available."
                    + " The challenges module is OFF.");
            return ReloadResult.FAILED;
        }
        ReloadResult result = apply(true);
        if (result == ReloadResult.FAILED) {
            return result;
        }
        listen(gameplay = new ChallengeListener(this));
        AnnouncementsModule announcements = plugin.announcements();
        if (announcements != null) {
            announcements.addRider(rider);
        } else {
            plugin.getLogger().warning("Challenges: the announcements module is not loaded, so challenges will not run.");
        }
        plugin.placeholders().register("challenge", p -> {
            Running running = active;
            return running == null ? "" : running.objective.label();
        });
        plugin.placeholders().register("challenge_time", p -> {
            Running running = active;
            return running == null ? "" : ChallengeText.clock(Math.max(0, running.endsAt - System.currentTimeMillis()));
        });
        return result;
    }

    @Override
    protected ReloadResult onReload() {
        return apply(false);
    }

    @Override
    protected void onDisable() {
        AnnouncementsModule announcements = plugin.announcements();
        if (announcements != null) {
            announcements.removeRider(rider);
        }
        hideBar();
        active = null;
        resetRound();
        plugin.placeholders().unregister("challenge");
        plugin.placeholders().unregister("challenge_time");
    }

    private ReloadResult apply(boolean first) {
        ConfigFile.Loaded<ChallengeSettings> loaded = file.load(ChallengeSettings::parse);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        if (first || !clock.running()) {
            clock.arm(System.currentTimeMillis(), settings.startDelayMs());
        }
        plugin.getLogger().info("Challenges: " + settings.enabledChallenges().size() + " on.");
        return loaded.result();
    }

    ChallengeSettings settings() {
        return settings;
    }

    Running running() {
        return active;
    }

    List<String> ids() {
        return settings.challenges().stream().map(ChallengeSettings.Def::id).toList();
    }

    // ---- Clock ------------------------------------------------------------------------------

    private void onSecond(long now) {
        try {
            tick(now);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Random challenges tick failed", e);
        }
    }

    private void tick(long now) {
        ChallengeSettings current = settings;
        if (current == null) {
            return;
        }
        refreshBar(now);
        boolean canStart = current.enabled() && !current.enabledChallenges().isEmpty() && eligibleCount() >= current.minPlayers();
        ChallengeClock.Action action = clock.tick(now, canStart, current.durationMs(), this::gapAfter);
        if (action == ChallengeClock.Action.START) {
            if (!open(pick(current.enabledChallenges()), clock.endsAt())) {
                clock.end(now, gapAfter());
            }
        } else if (action == ChallengeClock.Action.EXPIRE) {
            timeout();
        }
    }

    private long gapAfter() {
        ChallengeSettings current = settings;
        return current.cooldownMs() + ChallengeClock.between(current.minIntervalMs(), current.maxIntervalMs(), ThreadLocalRandom.current());
    }

    /** @return false when there was nothing to open */
    private boolean open(ChallengeSettings.Def def, long endsAt) {
        if (def == null || active != null) {
            return false;
        }
        int count = def.minCount();
        if (def.maxCount() > def.minCount()) {
            count += ThreadLocalRandom.current().nextInt(def.maxCount() - def.minCount() + 1);
        }
        Objectives.Objective objective = new Objectives.Objective(def.id(), def.type(),
                ChallengeText.label(def.type(), count, def.targets(), templates()), count, def.targets());
        resetRound();
        active = new Running(UUID.randomUUID().toString(), objective, endsAt);
        plugin.getLogger().info("[Challenges] Started '" + def.id() + "': " + objective.label());
        announce("challenges.started", objective.label(), null,
                Placeholder.unparsed("time", ChallengeText.clock(Math.max(0, endsAt - System.currentTimeMillis()))),
                Placeholder.unparsed("id", def.id()));
        refreshBar(System.currentTimeMillis());
        return true;
    }

    private static ChallengeSettings.Def pick(List<ChallengeSettings.Def> enabled) {
        int total = 0;
        for (ChallengeSettings.Def def : enabled) {
            total += Math.max(0, def.weight());
        }
        if (total <= 0 || enabled.isEmpty()) {
            return null;
        }
        int roll = ThreadLocalRandom.current().nextInt(total);
        int cursor = 0;
        for (ChallengeSettings.Def def : enabled) {
            cursor += Math.max(0, def.weight());
            if (roll < cursor) {
                return def;
            }
        }
        return enabled.getLast();
    }

    private void timeout() {
        Running running = active;
        if (running == null || running.progress.closed()) {
            return;
        }
        active = null;
        hideBar();
        resetRound();
        plugin.getLogger().info("[Challenges] Ended '" + running.objective.id() + "' with no winner.");
        announce("challenges.nobody", running.objective.label(), null);
    }

    // ---- Play -------------------------------------------------------------------------------

    /** A game event that might move the open challenge forward. Ignored unless this player can compete. */
    void offer(Player player, Objectives.Signal signal) {
        if (player == null || signal == null || !eligible(player)) {
            return;
        }
        Running running = active;
        if (running == null) {
            return;
        }
        double amount = Objectives.progress(running.objective, signal);
        if (amount <= 0) {
            return;
        }
        UUID id = player.getUniqueId();
        double before = running.progress.score(id);
        switch (running.progress.add(id, amount, running.objective.goal())) {
            case ADVANCED -> actionBar(player, running, before);
            case WON -> win(player, running);
            case IGNORED -> {
                // already won, or nothing to add
            }
        }
    }

    void remind(Player player) {
        Running running = active;
        if (running == null || player == null) {
            return;
        }
        String text = ChallengeText.splice(raw("challenges.joined"), running.objective.label(), null);
        if (text.isEmpty()) {
            return;
        }
        player.sendMessage(plugin.messages().render("announcement", text, plugin.packLoaded(player),
                Placeholder.unparsed("time", ChallengeText.clock(Math.max(0, running.endsAt - System.currentTimeMillis())))));
    }

    private void win(Player player, Running running) {
        if (active != running) {
            return;
        }
        active = null;
        hideBar();
        resetRound();
        clock.end(System.currentTimeMillis(), gapAfter());
        RewardPool.Roll roll = RewardPool.pick(settings.rewards(), ThreadLocalRandom.current());
        long bonusCoins = roll != null && roll.entry().kind() == RewardPool.Kind.COINS ? roll.amount() : 0;
        long bonusXp = roll != null && roll.entry().kind() == RewardPool.Kind.BONUS_XP ? roll.amount() : 0;
        String command = roll != null && roll.entry().kind() == RewardPool.Kind.COMMAND ? roll.entry().command() : "";
        long commandAmount = command.isEmpty() ? 0 : roll.amount();
        String rewardText = roll == null ? "" : roll.entry().text();
        Progression.Context ctx = plugin.rewardContext();
        String name = player.getName();
        UUID id = player.getUniqueId();
        String objective = running.objective.label();
        String challengeId = running.objective.id();
        long guaranteed = settings.guaranteedXp();
        plugin.database().transaction(c -> ChallengeRewards.pay(c, id, running.eventId, guaranteed, bonusCoins, bonusXp, ctx))
                .whenComplete((result, error) -> plugin.sync(() ->
                        paid(result, error, id, name, objective, challengeId, command, commandAmount, bonusXp, rewardText)));
    }

    private void paid(ChallengeRewards.Result result, Throwable error, UUID id, String name, String objective,
                      String challengeId, String command, long commandAmount, long bonusXp, String customReward) {
        if (error != null) {
            Throwable cause = error.getCause() != null ? error.getCause() : error;
            plugin.getLogger().warning("[Challenges] Could not pay " + name + " for '" + challengeId + "': "
                    + cause.getMessage() + ". That challenge is closed and was not paid.");
            announce("challenges.pay-failed", objective, null, Placeholder.unparsed("player", name));
            return;
        }
        if (result == null || !result.paid()) {
            plugin.getLogger().warning("[Challenges] '" + challengeId + "' was already paid. " + name + " was not paid again.");
            return;
        }
        EconomyModule economy = plugin.economy();
        if (economy != null && result.balance() >= 0) {
            economy.cached(id, result.balance());
        }
        plugin.deliverLevels(id, result.levels());
        boolean commandBonus = !command.isEmpty();
        long shownAmount = result.coins() > 0 ? result.coins() : (bonusXp > 0 ? bonusXp : commandAmount);
        String reward = rewardSentence(result, bonusXp, commandBonus, customReward, shownAmount);
        plugin.getLogger().info("[Challenges] " + name + " won '" + challengeId + "' (" + objective + "): "
                + ChallengeText.plainReward(result.xp(), result.coins(), commandBonus));
        announce("challenges.winner", objective, reward, Placeholder.unparsed("player", name));
        if (commandBonus) {
            String safeName = name.replace('\n', ' ').replace('\r', ' ');
            String cmd = command.replace("%player%", safeName)
                    .replace("%uuid%", id.toString())
                    .replace("%amount%", String.valueOf(commandAmount))
                    .replace("%challenge%", challengeId)
                    .replace("%objective%", objective.replace('\n', ' '));
            plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), cmd);
        }
    }

    private String rewardSentence(ChallengeRewards.Result result, long bonusXp, boolean commandBonus, String custom, long amount) {
        boolean bonusPaid = bonusXp > 0 && result.xp() > settings.guaranteedXp();
        String key;
        if (custom != null && !custom.isBlank()) {
            key = null;
        } else if (result.coins() > 0 && result.xp() > 0) {
            key = "challenges.reward-both";
        } else if (bonusPaid) {
            key = "challenges.reward-xp-bonus";
        } else if (commandBonus && result.xp() > 0) {
            key = "challenges.reward-command";
        } else if (result.xp() > 0) {
            key = "challenges.reward-xp";
        } else if (result.coins() > 0) {
            key = "challenges.reward-coins";
        } else if (commandBonus) {
            key = "challenges.reward-command-only";
        } else {
            key = "challenges.reward-none";
        }
        String template = key == null ? custom : raw(key);
        return ChallengeText.fillReward(template, result.xp(), result.coins(), bonusXp, amount);
    }

    boolean eligible(Player player) {
        ChallengeSettings current = settings;
        if (current == null || player == null) {
            return false;
        }
        if (!current.modes().contains(player.getGameMode().name().toLowerCase(java.util.Locale.ROOT))) {
            return false;
        }
        if (current.worlds().isEmpty()) {
            return true;
        }
        String world = player.getWorld().getName();
        for (String allowed : current.worlds()) {
            if (allowed.equalsIgnoreCase(world)) {
                return true;
            }
        }
        return false;
    }

    private int eligibleCount() {
        int count = 0;
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (eligible(player)) {
                count++;
            }
        }
        return count;
    }

    // ---- Telling people ---------------------------------------------------------------------

    private void announce(String key, String objective, String reward, TagResolver... extra) {
        String body = ChallengeText.splice(raw(key), objective, reward);
        if (body.isEmpty()) {
            return;
        }
        AnnouncementsModule announcements = plugin.announcements();
        if (announcements != null && announcements.isEnabled()) {
            announcements.broadcastBody("challenge", body, null, extra);
            return;
        }
        int sent = 0;
        String plain = "";
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            Component component = plugin.messages().render("announcement", body, plugin.packLoaded(player), extra);
            player.sendMessage(component);
            sent++;
            if (plain.isEmpty()) {
                plain = PlainTextComponentSerializer.plainText().serialize(component).replace('\n', ' ').trim();
            }
        }
        if (plain.isEmpty()) {
            plain = PlainTextComponentSerializer.plainText().serialize(
                    plugin.messages().render("announcement", body, false, extra)).replace('\n', ' ').trim();
        }
        plugin.getLogger().info("[Challenges] (announcements off) to " + sent + ": "
                + (plain.length() > 120 ? plain.substring(0, 117) + "..." : plain));
    }

    private void actionBar(Player player, Running running, double before) {
        if (!settings.actionBar()) {
            return;
        }
        double now = running.progress.score(player.getUniqueId());
        double goal = running.objective.goal();
        if (running.objective.type().equals("travel") && (int) now / 10 == (int) before / 10 && now + 0.01 < goal) {
            return;
        }
        String text = ChallengeText.splice(raw("challenges.progress"), running.objective.label(), null);
        if (text.isEmpty()) {
            return;
        }
        com.phuwmc.core.core.ActionBars.send(player, Text.parse(text, plugin.packLoaded(player),
                Placeholder.unparsed("progress", String.valueOf((int) Math.floor(now))),
                Placeholder.unparsed("goal", String.valueOf((int) Math.round(goal)))));
    }

    private void refreshBar(long now) {
        Running running = active;
        ChallengeSettings current = settings;
        if (running == null || current == null || !current.bossBar()) {
            hideBar();
            return;
        }
        long left = Math.max(0, running.endsAt - now);
        long total = Math.max(1, current.durationMs());
        float progress = (float) Math.min(1.0, Math.max(0.0, left / (double) total));
        String title = ChallengeText.splice(raw("challenges.bossbar"), running.objective.label(), null);
        String time = ChallengeText.clock(left);
        java.util.Set<UUID> online = new java.util.HashSet<>();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            online.add(player.getUniqueId());
            BossBar bar = bars.computeIfAbsent(player.getUniqueId(),
                    id -> BossBar.bossBar(Component.empty(), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS));
            bar.progress(progress);
            bar.name(Text.parse(title, plugin.packLoaded(player), Placeholder.unparsed("time", time)));
            player.showBossBar(bar);
        }
        bars.entrySet().removeIf(entry -> {
            if (online.contains(entry.getKey())) {
                return false;
            }
            Player gone = plugin.getServer().getPlayer(entry.getKey());
            if (gone != null) {
                gone.hideBossBar(entry.getValue());
            }
            return true;
        });
    }

    private void hideBar() {
        for (Map.Entry<UUID, BossBar> entry : bars.entrySet()) {
            Player player = plugin.getServer().getPlayer(entry.getKey());
            if (player != null) {
                player.hideBossBar(entry.getValue());
            }
        }
        bars.clear();
    }

    private Map<String, String> templates() {
        Map<String, String> out = new HashMap<>();
        for (String key : List.of("objective-jump", "objective-jump-one", "objective-break", "objective-kill-one",
                "objective-kill-hostile", "objective-kill", "objective-craft", "objective-collect",
                "objective-fish-one", "objective-fish-item", "objective-fish", "objective-travel", "objective-travel-one")) {
            out.put(key, raw("challenges." + key));
        }
        return out;
    }

    private void resetRound() {
        if (gameplay != null) {
            gameplay.reset();
        }
    }

    private String raw(String key) {
        String text = plugin.messages().raw(key);
        return text.startsWith("<red>Missing message:") ? "" : text;
    }

    // ---- Command ----------------------------------------------------------------------------

    void sendStatus(CommandSender sender) {
        Messages messages = plugin.messages();
        ChallengeSettings current = settings;
        Running running = active;
        if (running != null) {
            String progress = "-";
            if (sender instanceof Player player) {
                progress = String.valueOf((int) Math.floor(running.progress.score(player.getUniqueId())));
            }
            boolean pack = sender instanceof Player player && plugin.packLoaded(player);
            sender.sendMessage(plugin.messages().render("default",
                    ChallengeText.splice(raw("challenges.status-active"), running.objective.label(), null), pack,
                    Placeholder.unparsed("progress", progress),
                    Placeholder.unparsed("goal", String.valueOf((int) Math.round(running.objective.goal()))),
                    Placeholder.unparsed("time", ChallengeText.clock(Math.max(0, running.endsAt - System.currentTimeMillis())))));
            return;
        }
        if (current != null && !current.enabled()) {
            messages.send(sender, "challenges.status-off");
            return;
        }
        long wait = Math.max(0, clock.nextAt() - System.currentTimeMillis());
        if (current != null && wait == 0 && eligibleCount() < current.minPlayers()) {
            messages.send(sender, "challenges.status-waiting",
                    Placeholder.unparsed("players", String.valueOf(current.minPlayers())));
            return;
        }
        messages.send(sender, "challenges.status-idle", Placeholder.unparsed("time", ChallengeText.clock(wait)));
    }

    void staffStart(CommandSender sender, String id) {
        Messages messages = plugin.messages();
        AnnouncementsModule announcements = plugin.announcements();
        if (announcements == null || !announcements.isEnabled()) {
            messages.send(sender, "challenges.need-announcements");
            return;
        }
        if (active != null) {
            messages.send(sender, "challenges.already", Placeholder.unparsed("id", active.objective.id()));
            return;
        }
        ChallengeSettings.Def def;
        if (id == null || id.isBlank()) {
            def = pick(settings.enabledChallenges());
            if (def == null) {
                messages.send(sender, "challenges.none-enabled");
                return;
            }
        } else {
            def = settings.byId(id);
            if (def == null) {
                messages.send(sender, "challenges.unknown", Placeholder.unparsed("id", id),
                        Placeholder.unparsed("ids", String.join(", ", ids())));
                return;
            }
        }
        long now = System.currentTimeMillis();
        clock.forceStart(now, settings.durationMs());
        if (!open(def, clock.endsAt())) {
            messages.send(sender, "challenges.already", Placeholder.unparsed("id", def.id()));
            return;
        }
        boolean pack = sender instanceof Player viewer && plugin.packLoaded(viewer);
        sender.sendMessage(plugin.messages().render("default",
                ChallengeText.splice(raw("challenges.admin-started"), active.objective.label(), null), pack,
                Placeholder.unparsed("id", active.objective.id())));
    }

    void staffStop(CommandSender sender) {
        Messages messages = plugin.messages();
        Running running = active;
        if (running == null || running.progress.closed()) {
            messages.send(sender, "challenges.not-active");
            return;
        }
        active = null;
        hideBar();
        resetRound();
        clock.end(System.currentTimeMillis(), gapAfter());
        plugin.getLogger().info("[Challenges] Stopped '" + running.objective.id() + "' with no winner.");
        announce("challenges.stopped", running.objective.label(), null);
        messages.send(sender, "challenges.admin-stopped", Placeholder.unparsed("id", running.objective.id()));
    }

    public static List<CoreCommand> commands(PHUWMCCore plugin, ChallengesModule module) {
        return List.of(new ChallengeCommand(plugin, module));
    }
}
