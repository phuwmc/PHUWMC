package com.phuwmc.core.minigames.buildbattle;

import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.Sessions;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * One game of Build Battle. After the start countdown the running game has three parts: the
 * theme vote, the build (Creative mode, each player inside their own plot) and the tour, where
 * everyone visits each plot in turn and rates it. The best average rating wins.
 *
 * The framework ends a match when one player is left, so the result is told to it that way:
 * after the last rating the builders are taken out worst first, which also puts the first
 * three on the shared results podium in the right order.
 */
final class BuildBattleMatch extends Match {

    enum Phase { THEME, BUILD, TOUR, DONE }

    private final BuildBattleGame.Settings settings;
    private int countdown;
    private Phase phase = Phase.THEME;
    private int left;
    private List<String> options = List.of();
    private final Map<UUID, Integer> themeVotes = new HashMap<>();
    private String theme = "";
    /** The builders whose plots are visited, in the order of the tour. */
    private List<UUID> tour = List.of();
    private int stop = -1;
    /** builder -> voter -> 0..5 */
    private final Map<UUID, Map<UUID, Integer>> ratings = new HashMap<>();
    private final Map<UUID, Double> scores = new LinkedHashMap<>();

    BuildBattleMatch(MinigamesModule minigames, BuildBattleGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
    }

    // ---- What the framework asks --------------------------------------------------------------

    @Override
    public boolean canBuild() {
        return state() == MatchState.RUNNING && phase == Phase.BUILD;
    }

    @Override
    public boolean canBeHurt() {
        return false;
    }

    @Override
    public boolean eliminatesOutside() {
        return false;
    }

    @Override
    public boolean allowsItemsOut() {
        return false;
    }

    @Override
    public boolean wild() {
        return false;
    }

    /** Up to plot.max-entities armour stands, frames, paintings, boats and minecarts per plot. */
    @Override
    public boolean mayPlaceEntity(Player p, Block at) {
        Pos plot = plot(p.getUniqueId());
        if (plot == null) {
            return false;
        }
        Scores.Area area = area(places().get(p.getUniqueId()));
        org.bukkit.util.BoundingBox box = new org.bukkit.util.BoundingBox(area.minX(), area.floorY(), area.minZ(),
                area.maxX() + 1, area.floorY() + settings.plotHeight(), area.maxZ() + 1);
        long there = at.getWorld().getNearbyEntities(box, e -> !(e instanceof Player)).size();
        if (there >= settings.maxEntities()) {
            minigames.plugin().messages().send(p, "minigames.buildbattle.too-many-entities",
                    net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("max", String.valueOf(settings.maxEntities())));
            return false;
        }
        return true;
    }

    @Override
    public double score(UUID id) {
        Double s = scores.get(id);
        return s == null ? Double.NaN : s;
    }

    @Override
    public com.phuwmc.core.showcase.ShowcaseModule.Piece winningBuild() {
        UUID w = winner();
        Scores.Area a = w == null || names().size() < 2 ? null : area(places().get(w));
        return a == null ? null : new com.phuwmc.core.showcase.ShowcaseModule.Piece(world(), a.minX(), a.floorY() - 1, a.minZ(), a.maxX(), a.floorY() + settings.plotHeight() - 1, a.maxZ(),
                w, names().get(w), theme, scores.getOrDefault(w, 0.0));
    }

    @Override
    public Location startPlace(UUID id) {
        Pos plot = plot(id);
        return plot == null ? null : plot.location();
    }

    private Pos plot(UUID id) {
        Integer place = places().get(id);
        return place == null ? null : arena.points("plot").get(place);
    }

    /**
     * Plot n's floor: the floor selected for it with /minigames setplot when the plot point is on that
     * floor, otherwise plot.size around the plot point. Null when the plot has no point.
     */
    private Scores.Area area(Integer n) {
        Pos p = n == null ? null : arena.points("plot").get(n);
        if (p == null) {
            return null;
        }
        Pos a = arena.points(BuildBattleGame.FLOOR_FROM).get(n), b = arena.points(BuildBattleGame.FLOOR_TO).get(n);
        if (a != null && b != null) {
            Scores.Area sel = new Scores.Area(Math.min(a.blockX(), b.blockX()), Math.max(a.blockX(), b.blockX()),
                    Math.min(a.blockZ(), b.blockZ()), Math.max(a.blockZ(), b.blockZ()), p.blockY());
            if (p.blockX() >= sel.minX() && p.blockX() <= sel.maxX() && p.blockZ() >= sel.minZ() && p.blockZ() <= sel.maxZ()) {
                return sel;
            }
        }
        return Scores.Area.around(p.blockX(), p.blockY(), p.blockZ(), settings.plotSize());
    }

    /** The number of the plot this block is in, or 0. */
    private int plotAt(Block b) {
        if (!b.getWorld().getName().equals(arena.world())) {
            return 0;
        }
        for (Integer n : arena.points("plot").keySet()) {
            Scores.Area area = area(n);
            if (area != null && area.contains(b.getX(), b.getY(), b.getZ(), settings.plotHeight())) {
                return n;
            }
        }
        return 0;
    }

    @Override
    public boolean mayBuild(Player p, Block block) {
        Integer place = places().get(p.getUniqueId());
        if (place == null || plotAt(block) != place) {
            return false;
        }
        if (settings.banned(block.getType())) {
            minigames.plugin().messages().send(p, "minigames.buildbattle.banned");
            return false;
        }
        return true;
    }

    @Override
    public boolean mayUse(Player p, Material item) {
        if (phase != Phase.BUILD || state() != MatchState.RUNNING) {
            return true; // vote items are handled before this
        }
        if (settings.banned(item)) {
            minigames.plugin().messages().send(p, "minigames.buildbattle.banned");
            return false;
        }
        return true;
    }

    /** Water, lava, fire and pistons stay inside the plot they start in. */
    @Override
    public boolean mayFlow(Block from, Block to) {
        int plot = plotAt(from);
        return plot != 0 && plot == plotAt(to);
    }

    @Override
    public void strayed(Player p) {
        // During the tour the viewing spot may itself be outside the box; the once-a-second check keeps people there.
        if (phase == Phase.BUILD) {
            back(p);
        }
    }

    // ---- The scoreboard -----------------------------------------------------------------------

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "countdown" -> state() == MatchState.STARTING ? String.valueOf(Math.max(0, countdown)) : "";
            case "time_left" -> state() == MatchState.RUNNING && phase != Phase.DONE ? clock(left) : "-";
            case "theme" -> theme.isEmpty() ? "?" : theme;
            case "phase" -> state() != MatchState.RUNNING ? "Starting" : switch (phase) {
                case THEME -> "Theme vote";
                case BUILD -> "Build!";
                case TOUR -> "Rating";
                case DONE -> "Results";
            };
            case "plot" -> phase == Phase.TOUR && stop >= 0 ? (stop + 1) + "/" + tour.size() : "-";
            default -> null;
        };
    }

    private static String clock(int seconds) {
        int s = Math.max(0, seconds);
        return String.format("%d:%02d", s / 60, s % 60);
    }

    // ---- Start --------------------------------------------------------------------------------

    @Override
    protected void prepare(Player p, int place) {
        Location at = startPlace(p.getUniqueId());
        if (at != null) {
            minigames.move(p, at);
        }
        p.setGameMode(GameMode.ADVENTURE);
    }

    /** A late player gets a free plot, while themes are being chosen or builds are going up (not once the tour has begun). */
    @Override
    protected int latePlace(Player p) {
        return state() == MatchState.STARTING || phase == Phase.THEME || phase == Phase.BUILD ? freePoint("plot") : 0;
    }

    @Override
    protected void joinedRunning(Player p) {
        if (phase == Phase.THEME) {
            themePapers(p);
        } else if (phase == Phase.BUILD) {
            p.setGameMode(GameMode.CREATIVE);
            title(p, "<highlight><bold>" + Text.escape(theme), "<gray>Build it on your plot. You have " + clock(left), 80);
        }
    }

    /** Back as they were; the game mode is the one this part of the game needs (they may have left in another). */
    @Override
    protected void cameBack(Player p) {
        if (state() != MatchState.RUNNING) {
            return;
        }
        switch (phase) {
            case THEME -> {
                p.setGameMode(GameMode.ADVENTURE);
                themePapers(p);
            }
            case BUILD -> {
                p.setGameMode(GameMode.CREATIVE);
                if (!inOwnPlot(p)) {
                    back(p);
                }
            }
            default -> {
                // Rating the builds: no building tools, and at the plot being visited.
                Sessions.clean(p);
                p.setGameMode(GameMode.ADVENTURE);
                back(p);
            }
        }
    }

    @Override
    protected void prepared() {
        countdown = settings.startCountdown();
        tell("minigames.buildbattle.starting", Placeholder.unparsed("seconds", String.valueOf(countdown)),
                Placeholder.unparsed("arena", arena.name()), Placeholder.unparsed("players", String.valueOf(alive().size())));
    }

    @Override
    protected void started() {
        // Up to five themes to choose from, never the same one twice.
        List<String> all = new ArrayList<>(settings.themes());
        Collections.shuffle(all, ThreadLocalRandom.current());
        options = List.copyOf(all.subList(0, Math.min(settings.themeChoices(), all.size())));
        phase = Phase.THEME;
        left = settings.themeVoteSeconds();
        tell("minigames.buildbattle.theme-vote", Placeholder.unparsed("seconds", String.valueOf(left)));
        for (Player p : alivePlayers()) {
            Sessions.clean(p);
            p.setGameMode(GameMode.ADVENTURE);
            themePapers(p);
        }
    }

    /** The theme papers in the hotbar and the clickable list in chat. */
    private void themePapers(Player p) {
        for (int i = 0; i < options.size(); i++) {
            p.getInventory().setItem(first(options.size()) + i, Items.item(Material.PAPER, "<highlight><bold>" + Text.escape(options.get(i)),
                    List.of("<gray>Right-click to vote for this theme"), TagResolver.empty()));
            p.sendMessage(Text.parse("<dark_gray> » <highlight>[" + (i + 1) + "] <white>" + Text.escape(options.get(i)))
                    .clickEvent(ClickEvent.runCommand("/minigames pick " + (i + 1)))
                    .hoverEvent(HoverEvent.showText(Component.text("Click to vote for this theme"))));
        }
        title(p, "<highlight><bold>Vote for a theme", "<gray>Click one in chat, or use the papers in your hotbar", 60);
    }

    // ---- Once a second ------------------------------------------------------------------------

    @Override
    protected void second() {
        if (state() == MatchState.STARTING) {
            countdown--;
            countdownSound(countdown);
            if (countdown <= 0) {
                run();
                return;
            }
            for (Player p : online()) {
                title(p, "<yellow>" + countdown, "<gray>Get ready", 22);
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
            }
            return;
        }
        left--;
        switch (phase) {
            case THEME -> {
                if (left <= 0) {
                    startBuild();
                }
            }
            case BUILD -> {
                for (Player p : alivePlayers()) {
                    if (!inOwnPlot(p)) {
                        back(p);
                    }
                }
                if (left <= 0) {
                    startTour();
                } else if (left == 60 || left == 30 || left == 10 || left <= 5) {
                    tell("minigames.buildbattle.time-left", Placeholder.unparsed("seconds", String.valueOf(left)));
                    for (Player p : alivePlayers()) {
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, left <= 5 ? 1.6f : 1f);
                    }
                }
            }
            case TOUR -> {
                for (Player p : online()) {
                    if (!nearStop(p.getLocation())) {
                        minigames.move(p, view(tour.get(stop)));
                    }
                }
                if (left <= 0) {
                    closeStop();
                    nextStop();
                }
            }
            case DONE -> {
            }
        }
    }

    // ---- The theme and the build --------------------------------------------------------------

    private void startBuild() {
        theme = options.isEmpty() ? "Anything" : options.get(Scores.winningTheme(options.size(), themeVotes.values()));
        phase = Phase.BUILD;
        left = settings.buildSeconds();
        tell("minigames.buildbattle.build", Placeholder.unparsed("theme", theme), Placeholder.unparsed("time", clock(left)));
        for (Player p : alivePlayers()) {
            Sessions.clean(p);
            back(p);
            p.setGameMode(GameMode.CREATIVE);
            title(p, "<highlight><bold>" + Text.escape(theme), "<gray>Build it on your plot. You have " + clock(left), 80);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        }
    }

    /** Inside their own plot, with a little room above and around it so flying along its edge is not punished. */
    private boolean inOwnPlot(Player p) {
        Pos plot = plot(p.getUniqueId());
        Location l = p.getLocation();
        if (plot == null || !l.getWorld().getName().equals(arena.world())) {
            return false;
        }
        if (settings.flyRoom() < 0) {
            return true; // plot.fly-room: -1, the arena's walls (barriers) keep builders in
        }
        Scores.Area area = area(places().get(p.getUniqueId()));
        double room = 1.0 + settings.flyRoom();
        return Math.abs(l.getX() - area.middleX()) <= area.halfX() + room && Math.abs(l.getZ() - area.middleZ()) <= area.halfZ() + room
                && l.getY() >= plot.blockY() - 1 && l.getY() <= plot.blockY() + settings.plotHeight() + 3 + settings.flyRoom();
    }

    private void back(Player p) {
        Location at = phase == Phase.TOUR && stop >= 0 && stop < tour.size() ? view(tour.get(stop)) : startPlace(p.getUniqueId());
        if (at != null) {
            p.setFallDistance(0f);
            minigames.move(p, at);
        }
    }

    // ---- The tour -----------------------------------------------------------------------------

    private void startTour() {
        phase = Phase.TOUR;
        tour = new ArrayList<>(alive());
        stop = -1;
        tell("minigames.buildbattle.time-up");
        List<BuildBattleGame.Rating> r = settings.ratings();
        for (Player p : alivePlayers()) {
            // What was in the Creative inventory goes; the hotbar becomes the six ratings.
            Sessions.clean(p);
            p.setGameMode(GameMode.ADVENTURE);
            p.setAllowFlight(true);
            p.setFlying(true);
            for (int i = 0; i < r.size(); i++) {
                p.getInventory().setItem(first(r.size()) + i, Items.item(r.get(i).item(), "<highlight><bold>" + Text.escape(r.get(i).name()),
                        List.of("<gray>Right-click to give this build", "<gray>" + i + " of 5"), TagResolver.empty()));
            }
        }
        nextStop();
    }

    private void nextStop() {
        stop++;
        // A builder who has left is not visited.
        while (stop < tour.size() && !isAlive(tour.get(stop))) {
            stop++;
        }
        if (stop >= tour.size()) {
            results();
            return;
        }
        UUID builder = tour.get(stop);
        ratings.put(builder, new HashMap<>());
        left = settings.voteSeconds();
        Location view = view(builder);
        for (Player p : online()) {
            minigames.move(p, view);
            if (!isAlive(p.getUniqueId())) {
                continue;
            }
            p.setAllowFlight(true);
            p.setFlying(true);
            if (p.getUniqueId().equals(builder)) {
                minigames.plugin().messages().send(p, "minigames.buildbattle.your-plot");
                title(p, "<highlight><bold>Your build", "<gray>The others are rating it now", 50);
                continue;
            }
            minigames.plugin().messages().send(p, "minigames.buildbattle.rate", Placeholder.unparsed("plot", String.valueOf(stop + 1)),
                    Placeholder.unparsed("plots", String.valueOf(tour.size())), Placeholder.unparsed("theme", theme));
            Component line = Component.empty();
            List<BuildBattleGame.Rating> r = settings.ratings();
            for (int i = 0; i < r.size(); i++) {
                line = line.append(Text.parse(" <highlight>[" + Text.escape(r.get(i).name()) + "]")
                        .clickEvent(ClickEvent.runCommand("/minigames pick " + i))
                        .hoverEvent(HoverEvent.showText(Component.text(i + " of 5"))));
            }
            p.sendMessage(line);
            title(p, "<highlight><bold>Rate this build", "<gray>Theme: " + Text.escape(theme), 50);
        }
    }

    /** Where everyone stands to look at a plot: outside its front edge, a little above the floor, facing it. */
    private Location view(UUID builder) {
        Pos plot = plot(builder);
        Scores.Area area = area(places().get(builder));
        return new Location(world(), area.middleX(), plot.blockY() + Math.min(settings.plotHeight() - 1, 5),
                area.minZ() + 0.5 - 4, 0f, 15f);
    }

    private boolean nearStop(Location l) {
        if (stop < 0 || stop >= tour.size() || !l.getWorld().getName().equals(arena.world())) {
            return true;
        }
        Pos plot = plot(tour.get(stop));
        Scores.Area area = area(places().get(tour.get(stop)));
        return Math.abs(l.getX() - area.middleX()) <= area.halfX() + 12 && Math.abs(l.getZ() - area.middleZ()) <= area.halfZ() + 12
                && l.getY() >= plot.blockY() - 3 && l.getY() <= plot.blockY() + settings.plotHeight() + 12;
    }

    /** The ratings for the plot being visited are counted, and its builder is named. */
    private void closeStop() {
        UUID builder = tour.get(stop);
        List<UUID> voters = new ArrayList<>(alive());
        voters.remove(builder);
        scores.put(builder, Scores.score(ratings.getOrDefault(builder, Map.of()), voters));
        tell("minigames.buildbattle.was-by", Placeholder.component("player", nameOf(builder)));
    }

    @Override
    public boolean use(Player p, int slot) {
        if (state() != MatchState.RUNNING) {
            return false;
        }
        if (phase == Phase.THEME) {
            int i = slot - first(options.size());
            return i >= 0 && i < options.size() && vote(p, i + 1);
        }
        if (phase == Phase.TOUR) {
            int i = slot - first(settings.ratings().size());
            return i >= 0 && i < settings.ratings().size() && vote(p, i);
        }
        return false;
    }

    /** The hotbar slot (0-8) of the first of this many vote items, so the row sits in the middle of the hotbar. */
    static int first(int count) {
        return Math.max(0, (9 - Math.min(9, count)) / 2);
    }

    @Override
    public boolean vote(Player p, int n) {
        if (state() != MatchState.RUNNING) {
            return false;
        }
        if (phase == Phase.THEME) {
            if (n < 1 || n > options.size()) {
                return false;
            }
            themeVotes.put(p.getUniqueId(), n - 1);
            minigames.plugin().messages().send(p, "minigames.buildbattle.theme-voted", Placeholder.unparsed("theme", options.get(n - 1)));
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            return true;
        }
        if (phase == Phase.TOUR && stop >= 0 && stop < tour.size()) {
            if (n < 0 || n >= settings.ratings().size()) {
                return false;
            }
            UUID builder = tour.get(stop);
            if (builder.equals(p.getUniqueId())) {
                minigames.plugin().messages().send(p, "minigames.buildbattle.own-plot");
                return true;
            }
            ratings.computeIfAbsent(builder, k -> new HashMap<>()).put(p.getUniqueId(), n);
            minigames.plugin().messages().send(p, "minigames.buildbattle.rated", Placeholder.unparsed("rating", settings.ratings().get(n).name()));
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 0.8f + n * 0.15f);
            return true;
        }
        return false;
    }

    // ---- The result ---------------------------------------------------------------------------

    private void results() {
        phase = Phase.DONE;
        List<UUID> builders = new ArrayList<>();
        for (UUID id : tour) {
            if (isAlive(id)) {
                builders.add(id);
            }
        }
        // Someone who came back after the tour began had no build rated: they place below everyone rated.
        for (UUID id : new ArrayList<>(alive())) {
            Player p = builders.contains(id) ? null : Bukkit.getPlayer(id);
            if (p != null && state() == MatchState.RUNNING) {
                eliminate(p, null, "score");
            }
        }
        List<UUID> ranking = Scores.ranking(builders, scores);
        tell("minigames.buildbattle.results", Placeholder.unparsed("theme", theme));
        for (int i = 0; i < Math.min(3, ranking.size()); i++) {
            tell("minigames.buildbattle.place", Placeholder.unparsed("place", String.valueOf(i + 1)),
                    Placeholder.component("player", nameOf(ranking.get(i))),
                    Placeholder.unparsed("score", String.format(java.util.Locale.ROOT, "%.1f", scores.getOrDefault(ranking.get(i), 0.0))));
        }
        if (ranking.size() <= 1) {
            finish(ranking.isEmpty() ? null : ranking.get(0));
            return;
        }
        // Worst first, so the last one left is the winner and the podium has second and third right.
        for (int i = ranking.size() - 1; i >= 1; i--) {
            Player p = Bukkit.getPlayer(ranking.get(i));
            if (p != null) {
                eliminate(p, null, "score");
            }
        }
        if (state() == MatchState.RUNNING) {
            finish(ranking.get(0));
        }
    }

    @Override
    protected void out(Player p, Player killer, String reason) {
        if (reason.equals("left")) {
            tell("minigames.buildbattle.out-left", Placeholder.unparsed("player", p.getName()),
                    Placeholder.unparsed("left", String.valueOf(alive().size())));
        }
    }

    @Override
    protected void ended() {
        UUID w = winner();
        Component name = w == null ? Component.text("nobody") : nameOf(w);
        Double score = w == null ? null : scores.get(w);
        tell(w == null ? "minigames.buildbattle.draw" : "minigames.buildbattle.winner", Placeholder.component("player", name),
                Placeholder.unparsed("theme", theme.isEmpty() ? "?" : theme),
                Placeholder.unparsed("score", score == null ? "-" : String.format(java.util.Locale.ROOT, "%.1f", score)),
                Placeholder.unparsed("arena", arena.name()));
        // Everyone ends on the winning build, with a celebration around that plot (not around the player).
        Location at = w == null || plot(w) == null ? null : view(w);
        if (at != null) {
            Pos plot = plot(w);
            Scores.Area area = area(places().get(w));
            WinnerEffect.play(minigames.plugin(), this, new Location(world(), area.middleX(), plot.blockY(), area.middleZ()),
                    Math.max(area.maxX() - area.minX(), area.maxZ() - area.minZ()) + 1, settings.plotHeight(), settings.winnerEffect());
        }
        for (Player p : online()) {
            boolean won = p.getUniqueId().equals(w);
            if (at != null) {
                minigames.move(p, at);
            }
            title(p, won ? "<gold><bold>VICTORY!" : "<red><bold>GAME OVER", w == null ? "<gray>Nobody won"
                    : "<gray>Best build: <white>" + names().get(w), 70);
            p.playSound(p.getLocation(), won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1f);
        }
    }
}
