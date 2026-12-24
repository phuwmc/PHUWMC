package com.phuwmc.core.minigames;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.framework.GameInfo;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /game: Nano Games. For players: join the queue (/game) and the scores (leaving is /leave). For admins:
 * start, stop, skip, restart, status, enable and disable games, test one game, reset.
 */
final class PartyCommand extends CoreCommand {

    private static final List<String> ADMIN_SUBS = List.of("start", "stop", "skip", "restart", "restart-game", "status", "enable", "disable", "test", "reset");

    private final MinigamesModule m;

    PartyCommand(PHUWMCCore plugin, MinigamesModule m) {
        super(plugin, "game", "Nano Games: every minigame back to back", List.of("partygames"), "minigames", MinigamesModule.USE);
        this.m = m;
    }

    private void say(CommandSender to, String style, String text) {
        messages().sendText(to, style, text);
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        PartyGames party = m.party();
        String sub = args.length == 0 ? "join" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "join" -> {
                // The console and admins can put someone else in: /game join <player>
                boolean forOther = args.length > 1 && (!(sender instanceof Player) || sender.hasPermission(MinigamesModule.ADMIN));
                Player target = forOther ? Bukkit.getPlayerExact(args[1]) : sender instanceof Player p ? p : null;
                if (target == null) {
                    say(sender, "error", "Usage: <white>/game join" + (sender instanceof Player ? "" : " <player>") + "</white>");
                    return;
                }
                party.join(target);
                // A party goes together: when its leader joins, the members who are here and not in a game come too.
                var teams = plugin.teams();
                if (!forOther && teams != null) {
                    for (java.util.UUID id : teams.followers(target.getUniqueId())) {
                        Player member = Bukkit.getPlayer(id);
                        if (member != null && !m.inSession(id) && !plugin.isAfk(id)) {
                            messages().send(member, "minigames.party-follows", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("player", target.getName()));
                            party.join(member);
                        }
                    }
                }
            }
            case "bet" -> {
                Player p = requirePlayer(sender);
                if (p != null) {
                    party.bet(p, args.length > 1 ? args[1] : null, args.length > 2 ? args[2] : null);
                }
            }
            case "vote" -> {
                Player p = requirePlayer(sender);
                if (p != null) {
                    party.vote(p, args.length > 1 ? args[1] : null);
                }
            }
            default -> {
                if (!ADMIN_SUBS.contains(sub)) {
                    say(sender, "info", "Usage: <white>/game</white> to join, <white>/leave</white> to leave, <white>/scores</white>, <white>/game bet</white>, <white>/game vote</white>"
                            + (sender.hasPermission(MinigamesModule.ADMIN) ? ". Admin: <white>/game start | stop | skip | restart | restart-game | status"
                            + " | enable <game> | disable <game> | test <game> | reset</white>" : ""));
                    return;
                }
                if (!sender.hasPermission(MinigamesModule.ADMIN)) {
                    messages().send(sender, "no-permission");
                    return;
                }
                admin(sender, party, sub, args);
            }
        }
    }

    private void admin(CommandSender sender, PartyGames party, String sub, String[] args) {
        switch (sub) {
            case "status" -> {
                for (String line : party.statusLines()) {
                    say(sender, "plain", line);
                }
            }
            case "start" -> {
                String why = party.begin();
                say(sender, why == null ? "success" : "error", why == null ? "Nano Games started with the players who were waiting." : why);
            }
            case "stop" -> {
                boolean stopped = party.stop(false);
                say(sender, stopped ? "success" : "error", stopped
                        ? "Stopped the Nano Games session: everyone is back at the hub, with no results or rewards."
                        : "There is no session to stop.");
            }
            case "restart" -> {
                if (party.session() == null) {
                    say(sender, "error", "There is no session to restart. <white>/game start</white> starts one with the players waiting.");
                    return;
                }
                party.stop(true);
                say(sender, "success", "Restarted Nano Games: the scores are wiped and the same players start again from the first game.");
            }
            case "skip" -> {
                String game = party.skip();
                say(sender, game == null ? "error" : "success", game == null ? "There is no session being played."
                        : game.isEmpty() ? "There is no game left to skip." : "Skipped <white>" + game + "</white>: nobody gets coins for it, and bets on it are given back.");
            }
            case "restart-game" -> {
                boolean again = party.replay();
                say(sender, again ? "success" : "error", again ? "The game being played starts again: nobody gets coins for the first try, and bets on it are given back."
                        : "No game is being played right now (between two games, use <white>/game skip</white> or wait).");
            }
            case "reset" -> {
                int sent = party.reset();
                say(sender, "success", "Nano Games is cleared: no session, nobody waiting. " + sent + " player(s) went back to the hub."
                        + " Arenas are put back by themselves; <white>/minigames arenas</white> shows them.");
            }
            case "enable", "disable" -> {
                String id = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
                if (m.registry().get(id) == null) {
                    say(sender, "error", "Usage: <white>/game " + sub + " <game></white>. Games: " + String.join(", ", ids()));
                    return;
                }
                try {
                    String line = party.setGame(id, sub.equals("enable"));
                    if (line == null) {
                        say(sender, "info", "<white>" + id + "</white> is already " + (sub.equals("enable") ? "part of" : "left out of") + " Nano Games.");
                    } else {
                        say(sender, "success", "<white>" + id + "</white> is " + (sub.equals("enable") ? "part of" : "left out of")
                                + " Nano Games from the next session. party.yml now has <white>" + Text.escape(line) + "</white>."
                                + (sub.equals("enable") && party.problem(id) != null ? " <yellow>It can't be played yet: " + Text.escape(party.problem(id)) + "." : ""));
                    }
                } catch (IOException e) {
                    say(sender, "error", "Could not write party.yml: " + Text.escape(String.valueOf(e.getMessage())));
                }
            }
            case "test" -> {
                // One game on its own, alone or with an alt, counting for nothing: for trying an arena after building it.
                Player p = requirePlayer(sender);
                String id = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
                if (p == null) {
                    return;
                }
                if (m.registry().get(id) == null) {
                    say(sender, "error", "Usage: <white>/game test <game></white>. Games: " + String.join(", ", ids()));
                    return;
                }
                m.runtime().joinTest(p, id, args.length > 2 ? args[2] : null);
            }
            default -> { }
        }
    }

    private List<String> ids() {
        List<String> out = new ArrayList<>();
        for (GameInfo g : m.settings().games().values()) {
            if (m.registry().get(g.id()) != null) {
                out.add(g.id());
            }
        }
        return out;
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        boolean admin = sender.hasPermission(MinigamesModule.ADMIN);
        if (args.length <= 1) {
            List<String> out = new ArrayList<>(List.of("join", "bet", "vote"));
            if (admin) {
                out.addAll(ADMIN_SUBS);
            }
            return out;
        }
        if (admin && args.length == 2 && List.of("enable", "disable", "test").contains(args[0].toLowerCase(Locale.ROOT))) {
            return ids();
        }
        return List.of();
    }

    /**
     * /bet: the same as /game bet, for everyone. Alone it opens the BET menu; /bet <player or side>
     * [amount|all] bets straight away.
     */
    static final class BetCommand extends CoreCommand {
        private final MinigamesModule m;

        BetCommand(PHUWMCCore plugin, MinigamesModule m) {
            super(plugin, "bet", "Bet on who wins Nano Games", List.of(), "minigames", MinigamesModule.USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p != null) {
                m.party().bet(p, args.length > 0 ? args[0] : null, args.length > 1 ? args[1] : null);
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (!(sender instanceof Player p)) {
                return List.of();
            }
            PartyGames party = m.party();
            if (args.length <= 1) {
                List<String> out = new ArrayList<>();
                var sides = party.betSides();
                if (!sides.isEmpty()) {
                    for (var side : sides) {
                        out.add(side.key());
                    }
                } else {
                    out.addAll(party.betTargets(p).values());
                }
                return out;
            }
            if (args.length == 2) {
                List<String> out = new ArrayList<>();
                for (int a : party.betAmounts()) {
                    out.add(String.valueOf(a));
                }
                out.add("all");
                return out;
            }
            return List.of();
        }
    }

    /** /scores: the scores of the Nano Games session being played. Works during a game too. */
    static final class ScoresCommand extends CoreCommand {
        private final MinigamesModule m;

        ScoresCommand(PHUWMCCore plugin, MinigamesModule m) {
            super(plugin, "scores", "The scores of the Nano Games session", List.of(), "minigames", MinigamesModule.USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            PartyGames party = m.party();
            List<String[]> scores = party.scores();
            if (scores == null) {
                messages().sendText(sender, "info", "No Nano Games session is being played right now.");
                return;
            }
            var se = party.session();
            messages().sendText(sender, "plain", "<brand><bold>Nano Games scores</bold></brand> <gray>game " + Math.min(se.order.size(), se.index + 1)
                    + " of " + se.order.size());
            for (String[] row : scores) {
                messages().sendText(sender, "plain", "<gray>" + row[0] + ". <white>" + Text.escape(row[1]) + "</white> <dark_gray>-</dark_gray> <highlight>"
                        + row[2] + "</highlight>" + (row[3].isEmpty() ? "" : " <dark_gray>(" + row[3] + ")"));
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return List.of();
        }
    }
}
