package com.phuwmc.core.minigames.sabotage;

import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** One match of Sabotage: who the Saboteurs are, and which side has won. */
public final class SabotageMatch extends SimpleMatch {

    private final SabotageGame.Settings settings;
    private final Random random = new Random();
    private final Set<UUID> saboteurs = new HashSet<>();
    /** Everyone who started, so the result can count both sides even after people are out. */
    private final Set<UUID> started = new HashSet<>();
    private Roles.Side won;

    SabotageMatch(MinigamesModule minigames, SabotageGame game, Arena arena) {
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
        return "Do your work. Trust nobody.";
    }

    @Override
    public boolean hidesNames() {
        return true;
    }

    /** The two sides play until one has won: the last player is not the winner by being last. */
    @Override
    protected boolean lastOneWins() {
        return false;
    }

    /** What is said in a match stays in it, whatever the server's chat setting. */
    @Override
    public boolean ownChat() {
        return true;
    }

    /** The living don't hear those who are out. Those who are out hear everyone. */
    @Override
    public boolean hears(UUID listener, UUID speaker) {
        return isAlive(speaker) || !isAlive(listener);
    }

    boolean saboteur(UUID id) {
        return saboteurs.contains(id);
    }

    /** The roles are dealt while everyone is held for the countdown, and each player is told theirs alone. */
    @Override
    protected void setup() {
        List<UUID> ids = new ArrayList<>(alive());
        started.addAll(ids);
        saboteurs.addAll(Roles.pick(ids, Roles.saboteurs(ids.size(), settings.oneUpTo(), settings.twoUpTo()), random));
        for (Player p : alivePlayers()) {
            if (saboteur(p.getUniqueId())) {
                String others = saboteurs.stream().filter(id -> !id.equals(p.getUniqueId())).map(id -> names().get(id)).collect(Collectors.joining(", "));
                minigames.plugin().messages().send(p, others.isEmpty() ? "minigames.sabotage.you-saboteur-alone" : "minigames.sabotage.you-saboteur",
                        Placeholder.unparsed("others", others));
                title(p, "<#FFAA00><bold>SABOTEUR", others.isEmpty() ? "<gray>You work alone" : "<gray>With <white>" + others, 80);
            } else {
                minigames.plugin().messages().send(p, "minigames.sabotage.you-personnel", Placeholder.unparsed("saboteurs", String.valueOf(saboteurs.size())));
                title(p, "<white><bold>PERSONNEL", "<gray>" + saboteurs.size() + (saboteurs.size() == 1 ? " Saboteur is" : " Saboteurs are") + " among you", 80);
            }
        }
    }

    @Override
    protected void equip(Player p) {
        if (!settings.locatorBar()) {
            com.phuwmc.core.minigames.framework.Locator.hide(p);
        }
        if (settings.nightTime() >= 0) {
            p.setPlayerTime(settings.nightTime(), false);
        }
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "role" -> viewer == null ? "-" : saboteur(viewer.getUniqueId()) ? "Saboteur" : "Personnel";
            case "personnel" -> String.valueOf(count(false));
            case "alive" -> String.valueOf(alive().size());
            default -> super.value(key, viewer);
        };
    }

    private int count(boolean saboteursWanted) {
        int n = 0;
        for (UUID id : alive()) {
            if (saboteur(id) == saboteursWanted) {
                n++;
            }
        }
        return n;
    }

    /** Nobody is hurt by anything here (eliminations are the game's own, in a later version); only the void counts. */
    @Override
    public boolean mayHurt(Player victim, Player attacker) {
        return false;
    }

    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.VOID) {
            event.setCancelled(true);
        }
    }

    @Override
    protected void running() {
        check(false);
    }

    @Override
    protected void gone(Player p, String reason) {
        if (state() == MatchState.RUNNING) {
            check(false);
        }
    }

    @Override
    protected void timeUp() {
        check(true);
    }

    /** Ends the match when a side has won. */
    private void check(boolean timeUp) {
        if (won != null) {
            return;
        }
        Roles.Side side = Roles.winner(count(false), count(true), false, false, timeUp);
        if (side == null) {
            return;
        }
        won = side;
        UUID one = null;
        for (UUID id : alive()) {
            if (saboteur(id) == (side == Roles.Side.SABOTEURS)) {
                one = id;
                break;
            }
        }
        finish(one);
    }

    @Override
    public String betWinner() {
        return won == null ? null : won == Roles.Side.PERSONNEL ? "personnel" : "saboteurs";
    }

    /** Everyone on the winning side has won, in or out. */
    @Override
    public boolean won(UUID id) {
        return won != null && started.contains(id) && saboteur(id) == (won == Roles.Side.SABOTEURS);
    }

    /** The winning side shares first place, the other side second. */
    @Override
    public List<List<UUID>> standings() {
        List<UUID> first = new ArrayList<>(), second = new ArrayList<>();
        for (UUID id : names().keySet()) {
            if (!left(id) && started.contains(id)) {
                (won(id) ? first : second).add(id);
            }
        }
        List<List<UUID>> out = new ArrayList<>();
        if (!first.isEmpty()) {
            out.add(first);
        }
        if (!second.isEmpty()) {
            out.add(second);
        }
        return out;
    }

    @Override
    public boolean teamGame() {
        return true;
    }

    @Override
    protected void announce() {
        boolean personnel = won == Roles.Side.PERSONNEL;
        if (won != null) {
            tell(personnel ? "minigames.sabotage.personnel-win" : "minigames.sabotage.saboteurs-win");
        }
        if (settings.revealOnEnd() && !saboteurs.isEmpty()) {
            tell("minigames.sabotage.saboteurs-were", Placeholder.unparsed("names",
                    saboteurs.stream().map(id -> names().getOrDefault(id, "?")).sorted().collect(Collectors.joining(", "))));
        }
        for (Player p : online()) {
            boolean mine = won(p.getUniqueId());
            title(p, mine ? "<#FFAA00><bold>VICTORY" : "<white><bold>DEFEAT", won == null ? "<gray>Nobody won" : personnel ? "<gray>The Personnel win" : "<gray>The Saboteurs win", 70);
            p.playSound(p.getLocation(), mine ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1f);
        }
    }

    Set<UUID> saboteurs() {
        return saboteurs;
    }
}
