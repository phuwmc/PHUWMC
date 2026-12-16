package com.phuwmc.core.minigames.trivia;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * One match of Trivia. Each round: the slot-machine spin, the question, five blocks in everyone's
 * hotbar (the same five, the answer always among them), and a timer. Placing a block on the floor
 * answers; only the one who placed it sees it, so nobody can copy. Wrong or no answer is out, and
 * so is the slowest right answer.
 */
public final class TriviaMatch extends SimpleMatch {

    private enum Phase { SPIN, ANSWER, GAP }

    private final TriviaGame.Settings settings;
    private final Random random = new Random();
    private final Rounds rounds;
    private BukkitTask task;
    private Phase phase = Phase.GAP;
    private int ticks, round, answerTicks;
    private TriviaGame.Question question;
    private List<Material> choices = List.of();
    /** Who answered this round, in order, and whether they were right. */
    private final Map<UUID, Boolean> answers = new LinkedHashMap<>();
    /** The blocks each player sees they placed (only they see them). */
    private final Map<UUID, Block> shown = new HashMap<>();

    TriviaMatch(MinigamesModule minigames, TriviaGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
        this.rounds = new Rounds(settings.questions(), random);
    }

    @Override
    protected int startCountdown() {
        return settings.startCountdown();
    }

    @Override
    protected int maxSeconds() {
        return settings.maxSeconds();
    }

    @Override
    protected String rule() {
        return "Place the block that answers the question! Wrong, too slow or last: you're out.";
    }

    @Override
    protected void begun() {
        for (Player p : alivePlayers()) {
            p.getInventory().clear();
        }
        ticks = Math.max(0, settings.gapTicks() - 20);
        task = Bukkit.getScheduler().runTaskTimer(minigames.plugin(), this::everyTick, 1L, 1L);
    }

    private void everyTick() {
        if (state() != MatchState.RUNNING) {
            return;
        }
        ticks++;
        switch (phase) {
            case GAP -> {
                if (ticks >= settings.gapTicks()) {
                    startRound();
                }
            }
            case SPIN -> spin();
            case ANSWER -> {
                int left = answerTicks - ticks;
                if (left % 20 == 0 && left > 0) {
                    for (Player p : alivePlayers()) {
                        if (!answers.containsKey(p.getUniqueId())) {
                            p.sendActionBar(Text.parse("<yellow>⏱ <white>" + left / 20 + "s</white> <gray>Place the right block on the floor!"));
                            if (left <= 60) {
                                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.6f);
                            }
                        }
                    }
                }
                if (ticks >= answerTicks) {
                    endRound();
                }
            }
        }
    }

    private void startRound() {
        question = rounds.next();
        if (question == null) {
            finish(null);
            return;
        }
        round++;
        choices = Rounds.choices(question, settings.pool(), random);
        answers.clear();
        phase = Phase.SPIN;
        ticks = 0;
        if (settings.spinTicks() == 0) {
            ask();
        }
    }

    /** The slot machine: block names flick past, slowing down, before the question lands. */
    private void spin() {
        int total = settings.spinTicks();
        double done = (double) ticks / total;
        int every = done < 0.5 ? 2 : done < 0.75 ? 4 : done < 0.9 ? 6 : 8;
        if (ticks % every == 0) {
            Material m = settings.pool().get(random.nextInt(settings.pool().size()));
            Component name = Component.translatable(m.translationKey());
            for (Player p : online()) {
                p.showTitle(net.kyori.adventure.title.Title.title(Text.parse("<gold><bold>❓ ROUND " + round),
                        Component.text("» ", net.kyori.adventure.text.format.NamedTextColor.DARK_GRAY).append(name.color(net.kyori.adventure.text.format.NamedTextColor.YELLOW))
                                .append(Component.text(" «", net.kyori.adventure.text.format.NamedTextColor.DARK_GRAY)),
                        net.kyori.adventure.title.Title.Times.times(java.time.Duration.ZERO, java.time.Duration.ofMillis(600), java.time.Duration.ZERO)));
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.5f, 0.6f + (float) done);
            }
        }
        if (ticks >= total) {
            ask();
        }
    }

    private void ask() {
        int seconds = Rounds.answerSeconds(settings.answerSeconds(), settings.minAnswerSeconds(), round);
        answerTicks = seconds * 20;
        phase = Phase.ANSWER;
        ticks = 0;
        tell("minigames.trivia.question", Placeholder.unparsed("round", String.valueOf(round)), Placeholder.unparsed("question", question.text()),
                Placeholder.unparsed("seconds", String.valueOf(seconds)));
        for (Player p : online()) {
            title(p, "<gold><bold>ROUND " + round, "<white>" + Text.escape(question.text()), Math.min(answerTicks, 100));
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
        }
        for (Player p : alivePlayers()) {
            p.getInventory().clear();
            for (int i = 0; i < choices.size(); i++) {
                p.getInventory().setItem(2 + i, new ItemStack(choices.get(i)));
            }
            p.getInventory().setHeldItemSlot(4);
        }
    }

    /** A right-click on the floor with one of the five blocks is the answer. Nothing else is placed or broken. */
    @Override
    public boolean clicked(Player p, Block block, boolean left) {
        UUID id = p.getUniqueId();
        if (left || phase != Phase.ANSWER || !isAlive(id) || answers.containsKey(id)) {
            return true;
        }
        Material held = p.getInventory().getItemInMainHand().getType();
        if (!choices.contains(held)) {
            return true;
        }
        Block on = block.getRelative(org.bukkit.block.BlockFace.UP);
        if (!on.getType().isAir() || !arena.contains(on.getWorld().getName(), on.getX(), on.getY(), on.getZ())) {
            return true;
        }
        boolean right = held == question.answer();
        answers.put(id, right);
        p.sendBlockChange(on.getLocation(), held.createBlockData());
        shown.put(id, on);
        p.getInventory().clear();
        if (right) {
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.5f);
            p.sendActionBar(Text.parse("<green>Locked in! <gray>Waiting for the others..."));
        } else if (settings.wrongIsOut()) {
            Bukkit.getScheduler().runTask(minigames.plugin(), () -> strike(p, "wrong"));
        } else {
            p.sendActionBar(Text.parse("<gray>Answer locked in."));
        }
        // Everyone still in has answered: no need to wait out the timer.
        boolean all = alive().stream().allMatch(answers::containsKey);
        if (all && answerTicks - ticks > 10) {
            answerTicks = ticks + 10;
        }
        return true;
    }

    private void strike(Player p, String reason) {
        if (!p.isOnline() || !isAlive(p.getUniqueId()) || state() != MatchState.RUNNING) {
            return;
        }
        if (settings.lightning()) {
            p.getWorld().strikeLightningEffect(p.getLocation());
        }
        eliminate(p, null, reason);
    }

    /** Time is up: no answer is out, and the slowest right answer too. If that would leave nobody, nobody is out. */
    private void endRound() {
        phase = Phase.GAP;
        ticks = 0;
        List<UUID> none = new ArrayList<>(), right = new ArrayList<>();
        for (UUID id : alive()) {
            Boolean a = answers.get(id);
            if (a == null || !a && !settings.wrongIsOut()) {
                none.add(id);
            }
        }
        for (Map.Entry<UUID, Boolean> e : answers.entrySet()) {
            if (e.getValue() && isAlive(e.getKey())) {
                right.add(e.getKey());
            }
        }
        UUID slowest = settings.slowestIsOut() && right.size() >= 2 ? right.get(right.size() - 1) : null;
        int out = none.size() + (slowest == null ? 0 : 1);
        tell("minigames.trivia.answer", Placeholder.component("answer", Component.translatable(question.answer().translationKey())));
        if (out >= alive().size()) {
            // Everyone would be out: this round doesn't count.
            tell("minigames.trivia.nobody-out");
            clearShown();
            return;
        }
        for (UUID id : none) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                strike(p, "none");
            }
        }
        if (slowest != null) {
            Player p = Bukkit.getPlayer(slowest);
            if (p != null) {
                strike(p, "slowest");
            }
        }
        clearShown();
    }

    private void clearShown() {
        for (Map.Entry<UUID, Block> e : shown.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) {
                p.sendBlockChange(e.getValue().getLocation(), e.getValue().getBlockData());
            }
        }
        shown.clear();
        for (Player p : alivePlayers()) {
            p.getInventory().clear();
        }
    }

    @Override
    protected void out(Player p, Player killer, String reason) {
        String key = switch (reason) {
            case "wrong" -> "minigames.trivia.out-wrong";
            case "none" -> "minigames.trivia.out-none";
            case "slowest" -> "minigames.trivia.out-slowest";
            default -> null;
        };
        if (key == null) {
            super.out(p, killer, reason);
            return;
        }
        tell(key, Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("left", String.valueOf(alive().size())));
        if (p.isOnline()) {
            title(p, "<red><bold>OUT!", reason.equals("wrong") ? "<gray>Wrong block" : reason.equals("none") ? "<gray>Too late" : "<gray>Slowest answer", 50);
        }
        gone(p, reason);
    }

    @Override
    protected void gone(Player p, String reason) {
        Block b = shown.remove(p.getUniqueId());
        if (b != null && p.isOnline()) {
            p.sendBlockChange(b.getLocation(), b.getBlockData());
        }
        if (p.isOnline()) {
            p.getInventory().clear();
        }
    }

    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.VOID) {
            event.setCancelled(true);
        }
    }

    @Override
    public boolean breaking(Player p, Block block) {
        return false;
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "round" -> String.valueOf(round);
            case "answer_time" -> phase == Phase.ANSWER ? String.valueOf(Math.max(0, (answerTicks - ticks) / 20)) : "-";
            default -> super.value(key, viewer);
        };
    }

    @Override
    protected void cleanup() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        clearShown();
    }
}
