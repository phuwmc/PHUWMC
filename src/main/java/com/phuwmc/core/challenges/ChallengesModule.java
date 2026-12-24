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
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Chat challenges. At random intervals a question is asked in chat (a written one from
 * challenges.yml, or a made-up sum); the first eligible player to type a correct answer in chat
 * wins and is paid once, through the same coin and XP path as the other rewards. The clock is
 * the announcements module's once-a-second task. One question is open at a time.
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
    public ChallengesModule(PHUWMCCore plugin) {
        super(plugin, "challenges");
        this.file = new ConfigFile(plugin, "challenges.yml");
    }

    /** The question that is open now. */
    static final class Running {
        final String eventId = UUID.randomUUID().toString();
        final String id;
        final String question;
        final Set<String> answers;
        final String shown;
        final long endsAt;
        /** Set once, by the first correct answer (or when it ends): nobody can win it after that. */
        final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();

        Running(String id, String question, Set<String> answers, String shown, long endsAt) {
            this.id = id;
            this.question = question;
            this.answers = answers;
            this.shown = shown;
            this.endsAt = endsAt;
        }
    }

    /** Reads chat for the answer, and tells someone who joins that a question is open. */
    private final class ChatListener implements Listener {

        // Async: only compares text and flips the flag; the win itself runs on the server thread.
        // A message PHUWMC itself stopped (a muted player, the spam filter: both run before this) is
        // not an answer. This runs before other plugins' later handlers on purpose: a chat plugin
        // that cancels every message to send its own formatted copy must not hide the answers.
        @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
        public void onChat(AsyncChatEvent event) {
            Running running = active;
            if (running == null || running.closed.get()) {
                return;
            }
            String said = PlainTextComponentSerializer.plainText().serialize(event.message());
            if (!Answers.correct(said, running.answers)) {
                return;
            }
            Player player = event.getPlayer();
            if (!eligible(player)) {
                plugin.getLogger().info("[Challenges] " + player.getName() + " answered '" + running.id + "' correctly, but their world ("
                        + player.getWorld().getName() + ") is not in challenges.yml worlds, so it doesn't count.");
                return;
            }
            if (!running.closed.compareAndSet(false, true)) {
                return;
            }
            plugin.sync(() -> win(player, running));
        }

        @EventHandler
        public void onJoin(PlayerJoinEvent event) {
            Player player = event.getPlayer();
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    remind(player);
                }
            }, 60L);
        }
    }

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Random challenges need the database, which isn't available (" + plugin.databaseProblem() + ")."
                    + " The challenges module is OFF.");
            return ReloadResult.FAILED;
        }
        ChallengesUpgrade.addQuestions(plugin, file);
        ReloadResult result = apply(true);
        if (result == ReloadResult.FAILED) {
            return result;
        }
        listen(new ChatListener());
        AnnouncementsModule announcements = plugin.announcements();
        if (announcements != null) {
            announcements.addRider(rider);
        } else {
            plugin.getLogger().warning("Challenges: the announcements module is not loaded, so challenges will not run.");
        }
        plugin.placeholders().register("challenge", p -> {
            Running running = active;
            return running == null ? "" : running.question;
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
        active = null;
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
        plugin.getLogger().info("Challenges: " + settings.enabledQuestions().size() + " question(s) on"
                + (settings.math().enabled() && settings.math().weight() > 0 ? ", and made-up sums." : "."));
        return loaded.result();
    }

    ChallengeSettings settings() {
        return settings;
    }

    Running running() {
        return active;
    }

    List<String> ids() {
        List<String> ids = new java.util.ArrayList<>(settings.questions().stream().map(ChallengeSettings.Question::id).toList());
        ids.add("math");
        return ids;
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
        boolean canStart = current.enabled() && current.pool() > 0 && eligibleCount() >= current.minPlayers();
        ChallengeClock.Action action = clock.tick(now, canStart, current.durationMs(), this::gapAfter);
        if (action == ChallengeClock.Action.START) {
            if (!open(pick(current), now, false)) {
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

    /** A written question, or a freshly made-up sum for the id "math". */
    private Running make(ChallengeSettings.Question q, long now) {
        ChallengeSettings current = settings;
        if (q == null) {
            return null;
        }
        if (q == MATH) {
            MathQuestions.Sum sum = MathQuestions.make(current.math(), ThreadLocalRandom.current());
            String text = raw("challenges.math-question").replace("%a%", String.valueOf(sum.a()))
                    .replace("%b%", String.valueOf(sum.b())).replace("%op%", sum.symbol());
            if (text.isEmpty()) {
                text = "What is " + sum.a() + " " + sum.symbol() + " " + sum.b() + "?";
            }
            String answer = String.valueOf(sum.answer());
            return new Running("math", text, Set.of(answer), answer, now + current.durationMs());
        }
        return new Running(q.id(), q.text(), q.answers(), q.shown(), now + (q.timeMs() > 0 ? q.timeMs() : current.durationMs()));
    }

    /** Stands for "make up a sum" where a question is picked. */
    private static final ChallengeSettings.Question MATH = new ChallengeSettings.Question("math", true, "math", 0, "", Set.of(), "", 0);

    /** @return false when there was nothing to open */
    private boolean open(ChallengeSettings.Question q, long now, boolean forced) {
        if (q == null || active != null) {
            return false;
        }
        Running running = make(q, now);
        if (running == null) {
            return false;
        }
        // A question with its own time limit ends when that runs out, not at the general one.
        clock.forceStart(now, running.endsAt - now);
        active = running;
        plugin.getLogger().info("[Challenges] Asked '" + running.id + "': " + running.question);
        announce("challenges.question", running.question, null,
                Placeholder.unparsed("time", ChallengeText.clock(Math.max(0, running.endsAt - System.currentTimeMillis()))),
                Placeholder.unparsed("id", running.id));
        return true;
    }

    /** One of the questions that are on, by weight; made-up sums take part with math.weight. */
    private static ChallengeSettings.Question pick(ChallengeSettings current) {
        List<ChallengeSettings.Question> enabled = current.enabledQuestions();
        int mathWeight = current.math().enabled() ? Math.max(0, current.math().weight()) : 0;
        int total = mathWeight;
        for (ChallengeSettings.Question q : enabled) {
            total += Math.max(0, q.weight());
        }
        if (total <= 0) {
            return null;
        }
        int roll = ThreadLocalRandom.current().nextInt(total);
        if (roll < mathWeight) {
            return MATH;
        }
        int cursor = mathWeight;
        for (ChallengeSettings.Question q : enabled) {
            cursor += Math.max(0, q.weight());
            if (roll < cursor) {
                return q;
            }
        }
        return enabled.getLast();
    }

    private void timeout() {
        Running running = active;
        if (running == null || !running.closed.compareAndSet(false, true)) {
            return;
        }
        active = null;
        plugin.getLogger().info("[Challenges] '" + running.id + "' ended with no correct answer.");
        announce("challenges.timeout", running.question, null, Placeholder.unparsed("answer", running.shown));
    }

    // ---- Play -------------------------------------------------------------------------------

    void remind(Player player) {
        Running running = active;
        if (running == null || player == null) {
            return;
        }
        String text = ChallengeText.splice(raw("challenges.question-open"), running.question, null);
        if (text.isEmpty()) {
            return;
        }
        player.sendMessage(plugin.messages().render("announcement", text, plugin.packLoaded(player),
                Placeholder.unparsed("time", ChallengeText.clock(Math.max(0, running.endsAt - System.currentTimeMillis())))));
    }

    /** The first correct answer. Called once per question (the closed flag was won by this player). */
    private void win(Player player, Running running) {
        if (active != running) {
            return;
        }
        active = null;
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
        String objective = running.question;
        String challengeId = running.id;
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
        if (plugin.quests() != null) {
            plugin.quests().challengeWon(id);
        }
        boolean commandBonus = !command.isEmpty();
        long shownAmount = result.coins() > 0 ? result.coins() : (bonusXp > 0 ? bonusXp : commandAmount);
        String reward = rewardSentence(result, bonusXp, commandBonus, customReward, shownAmount);
        plugin.getLogger().info("[Challenges] " + name + " won '" + challengeId + "' (" + objective + "): "
                + ChallengeText.plainReward(result.xp(), result.coins(), commandBonus));
        announce("challenges.correct", objective, reward, Placeholder.unparsed("player", name));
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

    /** Anyone can answer, whatever their game mode; only the worlds list (when there is one) limits it. */
    boolean eligible(Player player) {
        ChallengeSettings current = settings;
        if (current == null || player == null) {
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
            boolean pack = sender instanceof Player player && plugin.packLoaded(player);
            sender.sendMessage(plugin.messages().render("default",
                    ChallengeText.splice(raw("challenges.status-question"), running.question, null), pack,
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
            messages.send(sender, "challenges.already", Placeholder.unparsed("id", active.id));
            return;
        }
        ChallengeSettings.Question def;
        if (id == null || id.isBlank()) {
            def = pick(settings);
            if (def == null) {
                messages.send(sender, "challenges.none-enabled");
                return;
            }
        } else {
            def = id.equalsIgnoreCase("math") ? MATH : settings.byId(id);
            if (def == null) {
                messages.send(sender, "challenges.unknown", Placeholder.unparsed("id", id),
                        Placeholder.unparsed("ids", String.join(", ", ids())));
                return;
            }
        }
        long now = System.currentTimeMillis();
        if (!open(def, now, true)) {
            messages.send(sender, "challenges.already", Placeholder.unparsed("id", def.id()));
            return;
        }
        boolean pack = sender instanceof Player viewer && plugin.packLoaded(viewer);
        sender.sendMessage(plugin.messages().render("default",
                ChallengeText.splice(raw("challenges.admin-started"), active.question, null), pack,
                Placeholder.unparsed("id", active.id)));
    }

    void staffStop(CommandSender sender) {
        Messages messages = plugin.messages();
        Running running = active;
        if (running == null || !running.closed.compareAndSet(false, true)) {
            messages.send(sender, "challenges.not-active");
            return;
        }
        active = null;
        clock.end(System.currentTimeMillis(), gapAfter());
        plugin.getLogger().info("[Challenges] Stopped '" + running.id + "' with no winner.");
        announce("challenges.question-stopped", running.question, null);
        messages.send(sender, "challenges.admin-stopped", Placeholder.unparsed("id", running.id));
    }

    public static List<CoreCommand> commands(PHUWMCCore plugin, ChallengesModule module) {
        return List.of(new ChallengeCommand(plugin, module));
    }
}
