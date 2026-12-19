package com.phuwmc.core.minigames.sniper;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import com.phuwmc.core.minigames.framework.TeamBalancer;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One match of Sniper Rifles: two teams, rounds, and who is down in the round being played. */
public final class SniperMatch extends SimpleMatch {

    enum Team { RED, BLUE;

        Team other() {
            return this == RED ? BLUE : RED;
        }

        String colour() {
            return this == RED ? "<#FF5555>" : "<#5599FF>";
        }

        String title() {
            return this == RED ? "Red" : "Blue";
        }
    }

    private final SniperGame.Settings settings;
    private final Map<UUID, Team> teams = new HashMap<>();
    private final Map<UUID, Integer> slot = new HashMap<>();
    /** Down in the round being played: watching until the next round. */
    private final Set<UUID> down = new HashSet<>();
    private final Map<Team, Integer> rounds = new HashMap<>();
    private int round;
    private int replays;
    private int roundStarted;
    /** Seconds until the next round starts; -1 while a round is played. */
    private int pause = -1;
    private Team matchWinner;

    SniperMatch(MinigamesModule minigames, SniperGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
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
        return "Red against Blue. One arrow kills. The first team to win " + settings.roundsToWin() + " rounds wins.";
    }

    /** Party Games bets: the team of the winner, or none for a draw. */
    @Override
    public String betWinner() {
        UUID w = winner();
        Team t = w == null ? null : team(w);
        return t == null ? null : t == Team.RED ? "red" : "blue";
    }

    Team team(UUID id) {
        return teams.get(id);
    }

    @Override
    public boolean teamGame() {
        return true;
    }

    @Override
    protected void arrange(List<Player> players) {
        List<UUID> ids = new ArrayList<>();
        for (Player p : players) {
            ids.add(p.getUniqueId());
        }
        var s = minigames.settings();
        Map<UUID, Integer> sides = TeamBalancer.assign(ids, minigames::partyOf, 2, s.keepParties(), s.maxTeamDifference());
        int[] next = new int[2];
        for (UUID id : ids) {
            int side = sides.get(id);
            teams.put(id, side == 0 ? Team.RED : Team.BLUE);
            slot.put(id, ++next[side]);
        }
    }

    @Override
    protected String spawnGroup(UUID id) {
        return team(id) == Team.BLUE ? "blue" : "red";
    }

    @Override
    public Location startPlace(UUID id) {
        return point(spawnGroup(id), slot.getOrDefault(id, 1));
    }

    @Override
    protected void setup() {
        for (Player p : alivePlayers()) {
            Team t = team(p.getUniqueId());
            minigames.plugin().messages().send(p, "minigames.sniper.your-team", Placeholder.parsed("team", t.colour() + t.title()));
        }
    }

    @Override
    protected void equip(Player p) {
        bow(p, 0);
        Team t = team(p.getUniqueId());
        ItemStack chest = new ItemStack(Material.LEATHER_CHESTPLATE);
        chest.editMeta(LeatherArmorMeta.class, m -> {
            m.setColor(t == Team.RED ? Color.fromRGB(0xD03030) : Color.fromRGB(0x3060D0));
            m.setUnbreakable(true);
        });
        p.getInventory().setChestplate(chest);
    }

    @Override
    public boolean mayHurt(Player victim, Player attacker) {
        return team(victim.getUniqueId()) != team(attacker.getUniqueId());
    }

    @Override
    public String value(String key, Player viewer) {
        Team t = viewer == null ? null : team(viewer.getUniqueId());
        return switch (key) {
            case "team" -> t == null ? "" : t.title();
            case "round" -> String.valueOf(Math.max(1, round));
            case "red" -> String.valueOf(rounds.getOrDefault(Team.RED, 0));
            case "blue" -> String.valueOf(rounds.getOrDefault(Team.BLUE, 0));
            case "red_alive" -> String.valueOf(standing(Team.RED).size());
            case "blue_alive" -> String.valueOf(standing(Team.BLUE).size());
            default -> super.value(key, viewer);
        };
    }

    private List<UUID> standing(Team t) {
        List<UUID> out = new ArrayList<>();
        for (UUID id : alive()) {
            if (team(id) == t && !down.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    @Override
    protected void begun() {
        startRound();
    }

    private void startRound() {
        round++;
        down.clear();
        pause = -1;
        roundStarted = played();
        boolean last = rounds.getOrDefault(Team.RED, 0) == settings.roundsToWin() - 1 && rounds.getOrDefault(Team.BLUE, 0) == settings.roundsToWin() - 1;
        for (Player p : alivePlayers()) {
            p.setGameMode(GameMode.ADVENTURE);
            p.setHealth(20.0);
            p.setFireTicks(0);
            p.setArrowsInBody(0);
            Location at = startPlace(p.getUniqueId());
            if (at != null) {
                minigames.move(p, at);
            }
            p.getInventory().clear();
            equip(p);
            p.removePotionEffect(PotionEffectType.SPEED);
            if (last && settings.finalSpeed() > 0 && settings.roundsToWin() > 1) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, settings.finalSpeed() - 1, true, false, false));
            }
            title(p, "<white><bold>ROUND " + round, last && settings.roundsToWin() > 1 ? "<yellow>Deciding round: speed boost!" : "<gray>Last team standing wins it", 40);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
        }
        tell(last && settings.roundsToWin() > 1 ? "minigames.sniper.final-round" : "minigames.sniper.round",
                Placeholder.unparsed("round", String.valueOf(round)));
    }

    @Override
    protected void running() {
        if (pause >= 0) {
            if (--pause <= 0) {
                startRound();
            }
            return;
        }
        if (played() - roundStarted >= settings.roundSeconds()) {
            int red = standing(Team.RED).size(), blue = standing(Team.BLUE).size();
            tell("minigames.sniper.round-time-up");
            endRound(red == blue ? null : red > blue ? Team.RED : Team.BLUE);
        }
    }

    /** The one-hit arrow, from the other team. */
    @Override
    public void projectileHit(Player shooter, ProjectileHitEvent event) {
        if (pause >= 0) {
            event.setCancelled(true);
            event.getEntity().remove();
            return;
        }
        if (event.getHitEntity() instanceof Player victim && (team(victim.getUniqueId()) == team(shooter.getUniqueId())
                || down.contains(victim.getUniqueId()) || down.contains(shooter.getUniqueId()))) {
            event.setCancelled(true);
            return;
        }
        if (!arrowKill(shooter, event) && event.getHitBlock() != null) {
            event.getEntity().remove();
        }
    }

    @Override
    public void shot(Player p, org.bukkit.event.entity.EntityShootBowEvent event) {
        if (down.contains(p.getUniqueId()) || pause >= 0) {
            event.setCancelled(true);
            return;
        }
        if (settings.shotCooldown() > 0) {
            p.setCooldown(Material.BOW, settings.shotCooldown());
        }
    }

    /** Arrows kill; punches, falls and the rest don't hurt. */
    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
            return;
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.PROJECTILE && attacker != null && !down.contains(victim.getUniqueId())) {
            event.setDamage(1000.0);
            return;
        }
        event.setCancelled(true);
    }

    /** Down for this round, not out of the match: they watch and are back for the next round. */
    @Override
    public boolean died(Player p, Player killer, String reason) {
        UUID id = p.getUniqueId();
        if (down.contains(id) || pause >= 0) {
            Location at = startPlace(id);
            if (at != null) {
                minigames.move(p, at);
            }
            return true;
        }
        down.add(id);
        if (killer != null && killer != p) {
            addKill(killer, p);
        }
        Team t = team(id);
        tell("minigames.sniper.down", Placeholder.parsed("player", t.colour() + Text.escape(p.getName())),
                Placeholder.unparsed("killer", killer == null ? "the fall" : killer.getName()),
                Placeholder.unparsed("left", String.valueOf(standing(t).size())));
        p.getInventory().clear();
        p.setGameMode(GameMode.SPECTATOR);
        p.setHealth(20.0);
        title(p, "<red><bold>DOWN", "<gray>Back next round", 40);
        checkRound();
        return true;
    }

    /** Leaving the arena's box: down for the round, or put back while watching. */
    @Override
    public boolean eliminatesOutside() {
        return false;
    }

    @Override
    public void strayed(Player p) {
        if (down.contains(p.getUniqueId()) || pause >= 0) {
            minigames.move(p, centre());
        } else {
            died(p, minigames.lastAttacker(p), "void");
        }
    }

    private void checkRound() {
        if (pause >= 0 || state() != MatchState.RUNNING) {
            return;
        }
        boolean red = !standing(Team.RED).isEmpty(), blue = !standing(Team.BLUE).isEmpty();
        if (red && blue) {
            return;
        }
        endRound(red ? Team.RED : blue ? Team.BLUE : null);
    }

    private void endRound(Team won) {
        if (won == null) {
            if (replays < settings.replays()) {
                replays++;
                round--;
                tell("minigames.sniper.round-level");
                pause = settings.between();
                return;
            }
            finishMatch(null);
            return;
        }
        int score = rounds.merge(won, 1, Integer::sum);
        tell("minigames.sniper.round-won", Placeholder.parsed("team", won.colour() + won.title()), Placeholder.unparsed("round", String.valueOf(round)),
                Placeholder.unparsed("red", String.valueOf(rounds.getOrDefault(Team.RED, 0))),
                Placeholder.unparsed("blue", String.valueOf(rounds.getOrDefault(Team.BLUE, 0))));
        for (Player p : online()) {
            p.playSound(p.getLocation(), team(p.getUniqueId()) == won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
        }
        if (score >= settings.roundsToWin()) {
            finishMatch(won);
            return;
        }
        pause = settings.between();
    }

    private void finishMatch(Team won) {
        matchWinner = won;
        if (won == null) {
            finish(null);
            return;
        }
        List<UUID> order = podiumOrder();
        finish(order == null || order.isEmpty() ? null : order.get(0));
    }

    @Override
    protected void timeUp() {
        int red = rounds.getOrDefault(Team.RED, 0), blue = rounds.getOrDefault(Team.BLUE, 0);
        finishMatch(red == blue ? null : red > blue ? Team.RED : Team.BLUE);
    }

    /** A player left: their team may have nobody standing any more. */
    @Override
    protected void gone(Player p, String reason) {
        down.remove(p.getUniqueId());
        if (state() == MatchState.RUNNING) {
            Team t = team(p.getUniqueId());
            boolean anyLeft = alive().stream().anyMatch(id -> team(id) == t);
            if (!anyLeft) {
                finishMatch(t.other());
            } else {
                checkRound();
            }
        }
    }

    @Override
    public boolean won(UUID id) {
        return matchWinner != null && matchWinner == team(id);
    }

    @Override
    public int place(UUID id) {
        return won(id) ? 1 : 0;
    }

    /** The winning team, most kills first, then the others. */
    @Override
    public List<UUID> podiumOrder() {
        if (matchWinner == null) {
            return null;
        }
        List<UUID> order = new ArrayList<>(names().keySet());
        order.removeIf(this::left);
        order.sort(Comparator.comparing((UUID id) -> team(id) != matchWinner).thenComparing(id -> -kills(id)));
        return order;
    }

    @Override
    public List<List<UUID>> standings() {
        List<UUID> winners = new ArrayList<>(), others = new ArrayList<>();
        for (UUID id : names().keySet()) {
            if (left(id) || team(id) == null) {
                continue;
            }
            (matchWinner == null || team(id) == matchWinner ? winners : others).add(id);
        }
        List<List<UUID>> out = new ArrayList<>();
        if (!winners.isEmpty()) {
            out.add(winners);
        }
        if (!others.isEmpty()) {
            out.add(others);
        }
        return out;
    }

    @Override
    protected void cleanup() {
        for (Player p : online()) {
            p.removePotionEffect(PotionEffectType.SPEED);
        }
    }

    @Override
    protected void announce() {
        if (matchWinner == null) {
            super.announce();
            return;
        }
        Team t = matchWinner;
        tell("minigames.round.team-winner", Placeholder.parsed("team", t.colour() + t.title()), Placeholder.parsed("game", gameName()));
        for (Player p : online()) {
            Team theirs = team(p.getUniqueId());
            title(p, theirs == null ? "<gold><bold>GAME OVER" : theirs == t ? "<gold><bold>VICTORY" : "<red><bold>DEFEAT",
                    t.colour() + t.title() + "<gray> team wins " + rounds.getOrDefault(t, 0) + "-" + rounds.getOrDefault(t.other(), 0), 60);
        }
    }

    @Override
    public boolean pickingUp(Player p, org.bukkit.entity.Item item) {
        return false;
    }
}
