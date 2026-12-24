package com.phuwmc.core.quests;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Every achievement there is, and how far a player is with each. */
final class Goals {

    /** What a player did in one game. */
    record Game(long played, long wins, long kills, long playMs) {
        static final Game NONE = new Game(0, 0, 0, 0);
    }

    /** Everything achievements look at. games: by id, with "party" for whole Nano Games sessions. */
    record Facts(Map<String, Game> games, long playtimeMs, int level, int bestStreak, long quests) {

        private long sum(java.util.function.ToLongFunction<Game> what) {
            return games.entrySet().stream().filter(e -> !e.getKey().equals("party")).mapToLong(e -> what.applyAsLong(e.getValue())).sum();
        }

        Game game(String id) {
            return games.getOrDefault(id, Game.NONE);
        }
    }

    /** One achievement. id is what is saved; game is "" for those about the whole server. */
    record Goal(String id, String game, String icon, String name, String text, long need, long coins, long xp) {

        String flag() {
            return "achievement:" + id;
        }
    }

    static final long HOUR = 3_600_000;

    private Goals() {
    }

    /** games: the ones that can be played, with their names. */
    static List<Goal> all(QuestSettings s, Map<String, String> games) {
        List<Goal> out = new ArrayList<>();
        for (QuestSettings.Achievement a : s.achievements()) {
            if (a.type().equals("every-game") && games.isEmpty()) {
                continue; // no server has said yet which there are
            }
            out.add(new Goal(a.id(), "", a.icon(), a.name(), a.text(), a.type().equals("every-game") ? games.size() : a.amount(), a.coins(), a.xp()));
        }
        games.forEach((game, name) -> {
            for (QuestSettings.Tier t : s.tiers()) {
                for (int i = 0; i < t.needs().size(); i++) {
                    long need = t.needs().get(i);
                    out.add(new Goal("game:" + game + ":" + t.type() + ":" + (i + 1), game, "", t.text().replace("<game>", name).replace("<amount>", String.valueOf(need)), "",
                            need, at(t.coins(), i), at(t.xp(), i)));
                }
            }
        });
        return out;
    }

    private static long at(List<Long> list, int i) {
        return i < list.size() ? Math.max(0, list.get(i)) : 0;
    }

    /** How far: never more than is needed. */
    static long have(Goal g, QuestSettings s, Facts f, java.util.Set<String> playable) {
        long n;
        if (!g.game().isEmpty()) {
            Game game = f.game(g.game());
            String type = g.id().split(":")[2];
            n = type.equals("play") ? game.played() : type.equals("win") ? game.wins() : game.playMs() / HOUR;
        } else {
            String type = s.achievements().stream().filter(a -> a.id().equals(g.id())).map(QuestSettings.Achievement::type).findFirst().orElse("");
            n = switch (type) {
                case "games" -> f.sum(Game::played);
                case "wins" -> f.sum(Game::wins);
                case "kills" -> f.sum(Game::kills);
                case "every-game" -> playable.stream().filter(id -> f.game(id).played() > 0).count();
                case "sessions" -> f.game("party").played();
                case "session-wins" -> f.game("party").wins();
                case "hours" -> f.playtimeMs() / HOUR;
                case "level" -> f.level();
                case "streak" -> f.bestStreak();
                case "quests" -> f.quests();
                default -> 0;
            };
        }
        return Math.max(0, Math.min(g.need(), n));
    }
}
