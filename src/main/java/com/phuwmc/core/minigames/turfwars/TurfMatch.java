package com.phuwmc.core.minigames.turfwars;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.turfwars.Turf.Team;
import com.phuwmc.core.minigames.turfwars.TurfWarsGame.Kit;
import com.phuwmc.core.minigames.turfwars.TurfWarsGame.KitId;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One match of Turf Wars. */
public final class TurfMatch extends Match {

    enum Phase { BUILD, COMBAT }

    /** Hotbar places. */
    static final int BOW = 0, WOOL = 1, SWORD = 2, ARROWS = 7, KITS = 8;

    private final TurfWarsGame type;
    private final TurfWarsGame.Settings settings;
    private final Turf turf;
    private final int floorY, otherMin, otherMax;
    private final NamespacedKey arrowKit;
    private final Map<UUID, Team> teams = new HashMap<>();
    private final Map<UUID, KitId> kits = new HashMap<>();
    private final Map<UUID, Integer> arrowClock = new HashMap<>(), woolClock = new HashMap<>(), onEnemyTurf = new HashMap<>();
    private final Set<UUID> barShown = new HashSet<>();
    private final Killstreaks streaks;
    /** Each player's longest bow hit in this match, in blocks. */
    private final Map<UUID, Double> longestHit = new HashMap<>();
    /** The bow hit a player has just taken: who shot it and from how far, for the kill line if it killed them. */
    private final Map<UUID, BowHit> lastHit = new HashMap<>();

    private record BowHit(UUID shooter, double distance, int tick) {
    }

    /** Lives each player has left (only counted when the lives setting is above 0). */
    private final Map<UUID, Integer> lives = new HashMap<>();
    /** Seconds a respawned player still has to get back onto their own turf. */
    private final Map<UUID, Integer> returnLeft = new HashMap<>();
    /** The server tick of each player's last death, so one death is never counted twice. */
    private final Map<UUID, Integer> lastDeath = new HashMap<>();
    /** Which of their team's spawn points a player uses. */
    private final Map<UUID, Integer> spawnSlot = new HashMap<>();
    private boolean wonByElimination;

    private final BossBar bar = BossBar.bossBar(net.kyori.adventure.text.Component.empty(), 1f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
    private Phase phase = Phase.BUILD;
    private int round = 0, phaseLeft, phaseLength, countdown;
    private Team winningTeam;

    TurfMatch(MinigamesModule minigames, TurfWarsGame game, Arena arena) {
        super(minigames, game, arena);
        this.type = game;
        this.settings = game.settings();
        this.streaks = new Killstreaks(settings.streakKills());
        this.arrowKit = new NamespacedKey(minigames.plugin(), "turfwars_kit");
        Pos f1 = arena.points("floor").values().stream().findFirst().orElseThrow();
        Pos f2 = arena.points("floor").values().stream().skip(1).findFirst().orElseThrow();
        Pos red = first("red"), blue = first("blue");
        this.turf = Turf.of(f1.blockX(), f1.blockZ(), f2.blockX(), f2.blockZ(), red.x(), red.z(), blue.x(), blue.z());
        // The points are where someone stands on the floor: the floor is the block under their feet.
        this.floorY = Math.min(f1.blockY(), f2.blockY()) - 1;
        boolean x = turf.axis() == Turf.Axis.X;
        this.otherMin = Math.min(x ? f1.blockZ() : f1.blockX(), x ? f2.blockZ() : f2.blockX());
        this.otherMax = Math.max(x ? f1.blockZ() : f1.blockX(), x ? f2.blockZ() : f2.blockX());
    }

    private Pos first(String group) {
        return arena.points(group).values().stream().findFirst().orElseThrow();
    }

    // ---- Teams, kits ------------------------------------------------------------------------

    /** Nano Games bets: the team of the winner, or none for a draw. */
    @Override
    public String betWinner() {
        UUID w = winner();
        Team t = w == null ? null : team(w);
        return t == null ? null : t == Team.RED ? "red" : "blue";
    }

    Team team(UUID id) {
        return teams.get(id);
    }

    private Kit kit(UUID id) {
        return settings.kits().get(kits.getOrDefault(id, KitId.MARKSMAN));
    }

    private Location spawn(UUID id) {
        Team t = team(id);
        List<Pos> points = new ArrayList<>(arena.points(t == Team.RED ? "red" : "blue").values());
        Integer place = places().get(id);
        int slot = spawnSlot.getOrDefault(id, ((place == null ? 1 : place) - 1) / 2);
        return points.get(slot % points.size()).location();
    }

    private static String colour(Team t) {
        return t == Team.RED ? "<#FF5555>" : "<#5599FF>";
    }

    private static String name(Team t) {
        return t == Team.RED ? "Red" : "Blue";
    }

    private Material wool(Team t) {
        return t == Team.RED ? Material.RED_WOOL : Material.BLUE_WOOL;
    }

    private int axisCoord(double x, double z) {
        return (int) Math.floor(turf.axis() == Turf.Axis.X ? x : z);
    }

    private int lineAt(Location l) {
        return turf.line(axisCoord(l.getX(), l.getZ()));
    }

    // ---- Start ------------------------------------------------------------------------------

    /**
     * The teams: players who came as a party (the same PHUWMC team) are kept on one side when the
     * sides can still be even, and split evenly when they can't (minigames.yml, team-balance).
     */
    @Override
    protected void arrange(List<Player> players) {
        List<UUID> ids = new ArrayList<>();
        for (Player p : players) {
            ids.add(p.getUniqueId());
        }
        var s = minigames.settings();
        Map<UUID, Integer> sides = com.phuwmc.core.minigames.framework.TeamBalancer.assign(ids, minigames::partyOf, 2,
                s.keepParties(), s.maxTeamDifference());
        int[] next = new int[2];
        for (UUID id : ids) {
            int side = sides.get(id);
            teams.put(id, side == 0 ? Team.RED : Team.BLUE);
            spawnSlot.put(id, next[side]++);
        }
    }

    @Override
    protected void prepare(Player p, int place) {
        UUID id = p.getUniqueId();
        teams.putIfAbsent(id, place % 2 == 1 ? Team.RED : Team.BLUE);
        lives.put(id, settings.lives());
        kits.put(id, KitId.MARKSMAN);
        minigames.move(p, spawn(id));
        equip(p, 0);
        // The kit they picked last time (saved), once the database has answered.
        type.loadOwned(id, () -> {
            KitId k = type.chosen(id);
            if (k != KitId.MARKSMAN && type.owns(id, k) && isAlive(id) && kits.get(id) == KitId.MARKSMAN
                    && (state() == MatchState.STARTING || phase == Phase.BUILD)) {
                kits.put(id, k);
                if (p.isOnline()) {
                    equip(p, count(p, wool(team(id))));
                }
            }
        });
    }

    @Override
    protected void prepared() {
        paint(0, turf.count() - 1);
        countdown = settings.startCountdown();
        for (Player p : alivePlayers()) {
            Team t = team(p.getUniqueId());
            minigames.plugin().messages().send(p, "minigames.turfwars.your-team", Placeholder.parsed("team", colour(t) + name(t)));
        }
        tell("minigames.turfwars.starting", Placeholder.unparsed("seconds", String.valueOf(countdown)),
                Placeholder.unparsed("arena", arena.name()), Placeholder.unparsed("players", String.valueOf(alive().size())));
    }

    @Override
    protected void started() {
        for (Player p : alivePlayers()) {
            p.setGameMode(GameMode.SURVIVAL);
            equip(p, 0);
        }
        nextRound();
    }

    @Override
    public Location startPlace(UUID id) {
        return teams.containsKey(id) ? spawn(id) : null;
    }

    @Override
    public String roleOf(UUID id) {
        Team t = team(id);
        return t == null ? "" : name(t);
    }

    /** A late player goes on the side with fewer players (an odd place is Red, an even one Blue; see prepare). */
    @Override
    protected int latePlace(Player p) {
        Team side = smallerSide(this::team, Team.RED, Team.BLUE);
        return freePlace(200, side == Team.RED);
    }

    @Override
    protected void joinedRunning(Player p) {
        p.setGameMode(GameMode.SURVIVAL);
        Team t = team(p.getUniqueId());
        minigames.plugin().messages().send(p, "minigames.turfwars.your-team", Placeholder.parsed("team", colour(t) + name(t)));
    }

    /** Back with their lives, kit and team as they were; the bar comes back with the next second. */
    @Override
    protected void cameBack(Player p) {
        if (state() == MatchState.RUNNING) {
            p.setGameMode(GameMode.SURVIVAL);
        }
    }

    // ---- The floor --------------------------------------------------------------------------

    /** Colours lines first..last (inclusive) for whoever owns them now. Only real floor blocks change. */
    private void paint(int first, int last) {
        World w = world();
        if (w == null) {
            return;
        }
        for (int line = Math.max(0, first); line <= Math.min(turf.count() - 1, last); line++) {
            Team owner = turf.owner(line);
            Material m = owner == null ? settings.neutral() : owner == Team.RED ? settings.red() : settings.blue();
            int a = turf.coordinate(line);
            for (int o = otherMin; o <= otherMax; o++) {
                Block b = turf.axis() == Turf.Axis.X ? w.getBlockAt(a, floorY, o) : w.getBlockAt(o, floorY, a);
                if (!b.getType().isAir() && b.getType() != m) {
                    b.setType(m, false);
                }
            }
        }
    }

    // ---- Rounds -----------------------------------------------------------------------------

    private void nextRound() {
        round++;
        phase = Phase.BUILD;
        phaseLength = phaseLeft = round == 1 ? settings.firstBuild() : settings.laterBuild();
        int wool = round == 1 ? settings.woolFirst() : settings.woolLater();
        for (Player p : alivePlayers()) {
            give(p, wool(team(p.getUniqueId())), wool, WOOL);
            title(p, "<#7CC46A><bold>BUILD TIME", "<gray>Build your defences: <white>" + phaseLeft + "s", 40);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.2f);
        }
        tell("minigames.turfwars.build", Placeholder.unparsed("round", String.valueOf(round)),
                Placeholder.unparsed("seconds", String.valueOf(phaseLeft)), Placeholder.unparsed("wool", String.valueOf(wool)));
    }

    private void combat() {
        phase = Phase.COMBAT;
        phaseLength = phaseLeft = settings.combat();
        int lines = settings.linesPerKill(round);
        for (Player p : alivePlayers()) {
            Kit k = kit(p.getUniqueId());
            setCount(p, Material.ARROW, k.maxArrows(), ARROWS);
            arrowClock.put(p.getUniqueId(), 0);
            title(p, "<#E85A50><bold>COMBAT", "<gray>A kill takes <white>" + lines + "</white> line" + (lines == 1 ? "" : "s"), 40);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.4f, 1.6f);
        }
        tell("minigames.turfwars.combat", Placeholder.unparsed("seconds", String.valueOf(phaseLeft)),
                Placeholder.unparsed("lines", String.valueOf(lines)));
    }

    @Override
    public boolean canBeHurt() {
        return state() == MatchState.RUNNING && phase == Phase.COMBAT;
    }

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
                title(p, "<yellow>" + countdown, "<gray>Turf Wars", 22);
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
            }
            return;
        }
        if (playedMs() / 1000 >= settings.maxSeconds()) {
            timeUp();
            return;
        }
        if (--phaseLeft <= 0) {
            if (phase == Phase.BUILD) {
                combat();
            } else {
                nextRound();
            }
        }
        int tick = (int) (playedMs() / 1000);
        for (Player p : alivePlayers()) {
            UUID id = p.getUniqueId();
            Kit k = kit(id);
            // Arrows come back over time, per kit.
            if (phase == Phase.COMBAT && count(p, Material.ARROW) < k.maxArrows()) {
                int clock = arrowClock.merge(id, 1, Integer::sum);
                if (clock >= k.arrowEvery()) {
                    give(p, Material.ARROW, 1, ARROWS);
                    arrowClock.put(id, 0);
                } else {
                    p.sendActionBar(Text.parse("<#FFAA00>Next arrow in " + (k.arrowEvery() - clock) + "s"));
                }
            } else {
                arrowClock.put(id, 0);
            }
            // Out of wool: a little comes back.
            Material wool = wool(team(id));
            if (count(p, wool) < settings.woolRegenUpTo()) {
                if (woolClock.merge(id, 1, Integer::sum) >= settings.woolRegenEvery()) {
                    give(p, wool, 1, WOOL);
                    woolClock.put(id, 0);
                }
            } else {
                woolClock.put(id, 0);
            }
            Location at = p.getLocation();
            Team owner = turf.owner(lineAt(at));
            boolean onEnemy = owner != null && owner != team(id);
            if (onEnemy && k.entersEnemyTurf() && phase == Phase.COMBAT) {
                // Infiltrators may cross, but get slower the longer they stay.
                int secs = onEnemyTurf.merge(id, 1, Integer::sum);
                int level = Math.min(4, (secs - 1) / settings.slowEvery());
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, level, true, false, true));
            } else {
                if (onEnemyTurf.remove(id) != null) {
                    p.removePotionEffect(PotionEffectType.SLOWNESS);
                }
                if (onEnemy) {
                    pushHome(p, at);
                }
            }
            // Hanging around the other team's spawn hurts.
            if (phase == Phase.COMBAT && settings.spawnRadius() > 0 && settings.spawnDamage() > 0 && tick % settings.spawnDamageEvery() == 0) {
                for (Pos s : arena.points(team(id) == Team.RED ? "blue" : "red").values()) {
                    if (s.world().equals(at.getWorld().getName()) && s.location().distanceSquared(at) <= settings.spawnRadius() * settings.spawnRadius()) {
                        p.damage(settings.spawnDamage());
                        break;
                    }
                }
            }
            returning(p);
            if (state() != MatchState.RUNNING) {
                return; // that was the last life of the last player on a team
            }
        }
        bar();
    }

    private void bar() {
        int lines = settings.linesPerKill(round);
        bar.name(Text.parse(phase == Phase.BUILD
                ? "<#7CC46A><bold>BUILD</bold> <white>" + clock(phaseLeft) + "</white> <gray>· round " + round + " · no fighting"
                : "<#E85A50><bold>COMBAT</bold> <white>" + clock(phaseLeft) + "</white> <gray>· a kill takes <white>" + lines + "</white> line" + (lines == 1 ? "" : "s")));
        bar.color(phase == Phase.BUILD ? BossBar.Color.GREEN : BossBar.Color.RED);
        bar.progress(Math.max(0f, Math.min(1f, phaseLeft / (float) Math.max(1, phaseLength))));
        Set<UUID> now = new HashSet<>();
        for (Player p : online()) {
            now.add(p.getUniqueId());
            if (barShown.add(p.getUniqueId())) {
                p.showBossBar(bar);
            }
        }
        for (UUID id : new ArrayList<>(barShown)) {
            if (!now.contains(id)) {
                barShown.remove(id);
                Player p = org.bukkit.Bukkit.getPlayer(id);
                if (p != null) {
                    p.hideBossBar(bar);
                }
            }
        }
    }

    private void hideBar() {
        for (UUID id : barShown) {
            Player p = org.bukkit.Bukkit.getPlayer(id);
            if (p != null) {
                p.hideBossBar(bar);
            }
        }
        barShown.clear();
    }

    private static String clock(int secs) {
        secs = Math.max(0, secs);
        return String.format("%d:%02d", secs / 60, secs % 60);
    }

    // ---- Back to your turf -------------------------------------------------------------------

    /** Standing on (or above) a line of the floor that belongs to this player's team. */
    private boolean onOwnTurf(UUID id, Location at) {
        if (at.getWorld() == null || !at.getWorld().getName().equals(arena.world()) || at.getY() < floorY) {
            return false;
        }
        int other = (int) Math.floor(turf.axis() == Turf.Axis.X ? at.getZ() : at.getX());
        int line = lineAt(at);
        return other >= otherMin && other <= otherMax && line >= 0 && line < turf.count() && turf.owner(line) == team(id);
    }

    /** After a respawn away from the turf: the clock for getting back onto it starts. */
    private void startReturn(Player p) {
        UUID id = p.getUniqueId();
        returnLeft.remove(id);
        if (settings.returnSeconds() <= 0 || onOwnTurf(id, spawn(id))) {
            return;
        }
        returnLeft.put(id, settings.returnSeconds());
        minigames.plugin().messages().send(p, "minigames.turfwars.return", Placeholder.unparsed("seconds", String.valueOf(settings.returnSeconds())));
    }

    private void returned(Player p) {
        if (returnLeft.remove(p.getUniqueId()) != null) {
            p.sendActionBar(Text.parse("<green>Back on your turf"));
        }
    }

    /** Once a second for a player who still has to get back: counts down, warns, and takes a life at zero. */
    private void returning(Player p) {
        UUID id = p.getUniqueId();
        Integer left = returnLeft.get(id);
        if (left == null || !isAlive(id)) {
            return;
        }
        if (onOwnTurf(id, p.getLocation())) {
            returned(p);
            return;
        }
        left--;
        if (left <= 0) {
            returnLeft.remove(id);
            Team t = team(id);
            tell("minigames.turfwars.away", Placeholder.parsed("player", colour(t) + Text.escape(p.getName())));
            streaks.death(id);
            loseLife(p);
            return;
        }
        returnLeft.put(id, left);
        boolean low = left <= settings.returnWarn();
        p.sendActionBar(Text.parse((low ? "<red><bold>" : "<yellow>") + "Get back to your turf: " + left + "s"));
        if (low) {
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, left <= 3 ? 1.6f : 1f);
            if (left == settings.returnWarn() || left <= 3) {
                title(p, "<red><bold>" + left, "<gray>Get back to your turf or lose a life", 22);
            }
        }
    }

    // ---- The border -------------------------------------------------------------------------

    @Override
    public void moved(Player p, Location to) {
        UUID id = p.getUniqueId();
        if (returnLeft.containsKey(id) && onOwnTurf(id, to)) {
            returned(p);
        }
        Team owner = turf.owner(lineAt(to));
        if (owner == null || owner == team(id) || kit(id).entersEnemyTurf() && phase == Phase.COMBAT) {
            return;
        }
        pushHome(p, to);
    }

    /** Thrown back towards their own side; someone deep in enemy turf (the line moved under them) goes to their spawn. */
    private void pushHome(Player p, Location at) {
        Team t = team(p.getUniqueId());
        int line = lineAt(at);
        int depth = t == Team.RED ? line - (turf.count() - turf.blue()) + 1 : turf.red() - line;
        if (depth > 3) {
            minigames.move(p, spawn(p.getUniqueId()));
            return;
        }
        double home = turf.homeward(t) * settings.push();
        p.setVelocity(turf.axis() == Turf.Axis.X ? new Vector(home, 0.45, 0) : new Vector(0, 0.45, home));
        p.sendActionBar(Text.parse("<red>That's " + name(t.other()) + "'s turf!"));
    }

    // ---- Building ---------------------------------------------------------------------------

    /** Only wool, only above your own turf, never the floor itself. */
    @Override
    public boolean mayBuild(Player p, Block block) {
        if (!Tag.WOOL.isTagged(block.getType()) || block.getY() <= floorY) {
            return false;
        }
        return turf.owner(turf.line(axisCoord(block.getX(), block.getZ()))) == team(p.getUniqueId());
    }

    @Override
    public boolean allowsItemsOut() {
        return false;
    }

    @Override
    public boolean wild() {
        return false;
    }

    // ---- Fighting ---------------------------------------------------------------------------

    @Override
    public boolean mayHurt(Player victim, Player attacker) {
        return team(victim.getUniqueId()) != team(attacker.getUniqueId());
    }

    @Override
    public void shot(Player p, EntityShootBowEvent event) {
        if (phase != Phase.COMBAT) {
            event.setCancelled(true);
            return;
        }
        Kit k = kit(p.getUniqueId());
        tag(event.getProjectile(), k.id());
        if (k.barrage() > 0 && event.getForce() >= 0.95f && event.getProjectile() instanceof AbstractArrow main) {
            double speed = main.getVelocity().length();
            for (int i = 0; i < k.barrage(); i++) {
                Arrow extra = p.getWorld().spawnArrow(p.getEyeLocation(), p.getEyeLocation().getDirection(), (float) speed, 12f);
                extra.setShooter(p);
                tag(extra, k.id());
            }
            p.playSound(p.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.8f, 1.3f);
        }
    }

    private void tag(Entity projectile, KitId kit) {
        projectile.getPersistentDataContainer().set(arrowKit, PersistentDataType.STRING, kit.key());
        if (projectile instanceof AbstractArrow a) {
            a.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        }
    }

    /** Arrows tear through wool; every arrow is gone once it lands. A one-hit-kill arrow kills here. */
    @Override
    public void projectileHit(Player shooter, ProjectileHitEvent event) {
        if (oneShot(shooter, event)) {
            return;
        }
        Block b = event.getHitBlock();
        if (b != null && phase == Phase.COMBAT && Tag.WOOL.isTagged(b.getType()) && b.getY() > floorY
                && arena.contains(b.getWorld().getName(), b.getX(), b.getY(), b.getZ())) {
            b.getWorld().spawnParticle(Particle.BLOCK, b.getLocation().add(0.5, 0.5, 0.5), 16, 0.3, 0.3, 0.3, b.getBlockData());
            b.getWorld().playSound(b.getLocation(), Sound.BLOCK_WOOL_BREAK, 1f, 1f);
            b.setType(Material.AIR);
        }
        if (event.getHitBlock() != null && event.getEntity() instanceof AbstractArrow) {
            event.getEntity().remove();
        }
    }

    /**
     * An arrow of a one-hit-kill kit (arrow-damage: 0) that hits a player of the other team kills them
     * right here, when it hits, instead of through Minecraft's damage. That damage can come out lower:
     * the hurt cooldown after an earlier hit (half a second in which a second hit only counts for the
     * difference), armour and the faster arrows of arrows.yml all change it, and another plugin can
     * change or cancel it. Arrows that do set damage (the Shredder) still go through Minecraft.
     */
    @Override
    public String debugOf(Player p) {
        Kit kit = kit(p.getUniqueId());
        return "kit " + (kit == null ? "none" : kit.id().key() + " arrow-damage " + kit.arrowDamage() + (kit.arrowDamage() <= 0 ? " (one hit kills)" : ""))
                + ", team " + team(p.getUniqueId()) + ", phase " + phase;
    }

    private boolean oneShot(Player shooter, ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof AbstractArrow arrow) || !(event.getHitEntity() instanceof Player victim)
                || victim.equals(shooter) || state() != MatchState.RUNNING || phase != Phase.COMBAT
                || !isAlive(victim.getUniqueId()) || !isAlive(shooter.getUniqueId())
                || team(victim.getUniqueId()) == null || team(victim.getUniqueId()) == team(shooter.getUniqueId())) {
            return false;
        }
        KitId k = KitId.of(arrow.getPersistentDataContainer().getOrDefault(arrowKit, PersistentDataType.STRING, ""));
        Kit kit = settings.kits().get(k == null ? kits.getOrDefault(shooter.getUniqueId(), KitId.MARKSMAN) : k);
        if (kit == null || kit.arrowDamage() > 0) {
            return false;
        }
        if (event.isCancelled()) {
            // Another plugin has already called this hit off: said in the console, so it can be found.
            minigames.plugin().getLogger().warning("[Turf Wars] " + shooter.getName() + "'s arrow hit " + victim.getName()
                    + " but another plugin cancelled the hit, so it didn't kill.");
            return false;
        }
        event.setCancelled(true);
        arrow.remove();
        if (victim.getWorld().equals(shooter.getWorld())) {
            double distance = shooter.getLocation().distance(victim.getLocation());
            longestHit.merge(shooter.getUniqueId(), distance, Math::max);
            lastHit.put(victim.getUniqueId(), new BowHit(shooter.getUniqueId(), distance, org.bukkit.Bukkit.getCurrentTick()));
        }
        hit(victim, shooter);
        if (!died(victim, shooter, "killed")) {
            eliminate(victim, shooter, "killed");
        }
        return true;
    }

    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL && !settings.fallDamage()) {
            event.setCancelled(true); // turfwars.yml fall-damage: false
            return;
        }
        if (attacker == null || attacker == victim || !(event instanceof EntityDamageByEntityEvent by)) {
            return;
        }
        if (by.getDamager() instanceof AbstractArrow arrow) {
            KitId k = KitId.of(arrow.getPersistentDataContainer().getOrDefault(arrowKit, PersistentDataType.STRING, ""));
            Kit kit = settings.kits().get(k == null ? kits.getOrDefault(attacker.getUniqueId(), KitId.MARKSMAN) : k);
            event.setDamage(kit.arrowDamage() <= 0 ? 1000.0 : kit.arrowDamage());
            arrow.remove();
            bowHit(victim, attacker, arrow, event);
        } else if (by.getDamager() == attacker && attacker.getInventory().getItemInMainHand().getType() == Material.IRON_SWORD) {
            Kit kit = kit(attacker.getUniqueId());
            if (kit.swordDamage() > 0) {
                event.setDamage(kit.swordDamage());
            }
        }
    }

    /**
     * An arrow a player shot has hit another player: how far apart they were at that moment. Only real
     * hits get here (an arrow from a player's bow, on the other team, in combat), so misses, arrows in
     * blocks and other damage never count. A hit that doesn't kill is announced when it was a long one.
     */
    private void bowHit(Player victim, Player shooter, AbstractArrow arrow, EntityDamageEvent event) {
        if (state() != MatchState.RUNNING || phase != Phase.COMBAT || event.isCancelled()
                || !(arrow.getShooter() instanceof Player owner) || !owner.getUniqueId().equals(shooter.getUniqueId())
                || team(victim.getUniqueId()) == null || team(victim.getUniqueId()) == team(shooter.getUniqueId())
                || !victim.getWorld().equals(shooter.getWorld())) {
            return;
        }
        double distance = shooter.getLocation().distance(victim.getLocation());
        longestHit.merge(shooter.getUniqueId(), distance, Math::max);
        lastHit.put(victim.getUniqueId(), new BowHit(shooter.getUniqueId(), distance, org.bukkit.Bukkit.getCurrentTick()));
        boolean kills = event.getFinalDamage() >= victim.getHealth();
        if (!kills && settings.longShot() > 0 && distance >= settings.longShot()) {
            tell("minigames.turfwars.long-hit", Placeholder.parsed("killer", colour(team(shooter.getUniqueId())) + Text.escape(shooter.getName())),
                    Placeholder.parsed("player", colour(team(victim.getUniqueId())) + Text.escape(victim.getName())),
                    Placeholder.unparsed("distance", String.valueOf(Killstreaks.blocks(distance))));
        }
    }

    @Override
    public int bestKillstreak(UUID id) {
        return streaks.best(id);
    }

    @Override
    public double longestHit(UUID id) {
        return longestHit.getOrDefault(id, 0.0);
    }

    @Override
    public double xpBonus(UUID id) {
        return streaks.bonus(id) ? settings.streakXpBonus() : 0;
    }

    /**
     * A kill moves the front line. The dead player loses a life and is back at their spawn at once;
     * with no lives left they are out and watch the rest (lives: 0 in turfwars.yml = nobody is ever out).
     */
    @Override
    public boolean died(Player p, Player killer, String reason) {
        if (state() != MatchState.RUNNING) {
            return false;
        }
        UUID id = p.getUniqueId();
        // One death is one death: a second fatal hit in the same moment (two arrows of one spray, a
        // repeated event) takes no second life, gives no second kill and moves the line only once.
        int now = org.bukkit.Bukkit.getCurrentTick();
        Integer last = lastDeath.put(id, now);
        if (last != null && now - last >= 0 && now - last < 3) {
            return true;
        }
        Team t = team(id);
        // Dying ends a killstreak, whatever the cause. (The XP bonus a streak unlocked is kept.)
        streaks.death(id);
        BowHit hit = lastHit.remove(id);
        if (killer != null && team(killer.getUniqueId()) == t.other() && phase == Phase.COMBAT) {
            int before = kills(killer.getUniqueId());
            addKill(killer, p);
            boolean counted = kills(killer.getUniqueId()) > before;
            int lines = settings.linesPerKill(round);
            int[] changed = turf.take(t.other(), lines);
            if (changed != null) {
                paint(changed[0], changed[1]);
            }
            // The arrow that killed them: the hit they took this very moment, from this killer.
            boolean byBow = hit != null && hit.shooter().equals(killer.getUniqueId()) && org.bukkit.Bukkit.getCurrentTick() - hit.tick() <= 1;
            tell(byBow ? "minigames.turfwars.kill-bow" : "minigames.turfwars.kill",
                    Placeholder.parsed("killer", colour(t.other()) + Text.escape(killer.getName())),
                    Placeholder.parsed("player", colour(t) + Text.escape(p.getName())),
                    Placeholder.parsed("team", colour(t.other()) + name(t.other())), Placeholder.unparsed("lines", String.valueOf(lines)),
                    Placeholder.unparsed("distance", byBow ? String.valueOf(Killstreaks.blocks(hit.distance())) : ""),
                    Placeholder.unparsed("red_lines", String.valueOf(turf.red())), Placeholder.unparsed("blue_lines", String.valueOf(turf.blue())));
            if (byBow && settings.longShot() > 0 && hit.distance() >= settings.longShot()) {
                tell("minigames.turfwars.long-shot", Placeholder.parsed("killer", colour(t.other()) + Text.escape(killer.getName())),
                        Placeholder.unparsed("distance", String.valueOf(Killstreaks.blocks(hit.distance()))));
            }
            killer.playSound(killer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.4f);
            if (counted) {
                killReward(killer);
                if (streaks.kill(killer.getUniqueId())) {
                    tell("minigames.turfwars.killstreak", Placeholder.parsed("player", colour(t.other()) + Text.escape(killer.getName())),
                            Placeholder.unparsed("kills", String.valueOf(settings.streakKills())),
                            Placeholder.unparsed("bonus", Killstreaks.bonusText(settings.streakXpBonus())));
                    for (Player online : online()) {
                        online.playSound(online.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
                    }
                }
            }
            if (turf.wiped(t)) {
                respawn(p);
                win(t.other());
                return true;
            }
        } else {
            tell("minigames.turfwars.died", Placeholder.parsed("player", colour(t) + Text.escape(p.getName())));
        }
        loseLife(p);
        return true;
    }

    /** Lives a player has left; -1 when lives aren't counted. */
    int livesLeft(UUID id) {
        return settings.lives() <= 0 ? -1 : isAlive(id) ? Math.max(0, lives.getOrDefault(id, settings.lives())) : 0;
    }

    /**
     * Takes one life. With lives left the player respawns (and has to get back to their turf); on the
     * last one they are out for the rest of the match and become a spectator. A whole team out ends the
     * match at once (see {@link #out}).
     */
    private void loseLife(Player p) {
        UUID id = p.getUniqueId();
        returnLeft.remove(id);
        if (settings.lives() > 0) {
            int left = lives.merge(id, -1, Integer::sum);
            if (left <= 0) {
                lives.put(id, 0);
                onEnemyTurf.remove(id);
                eliminate(p, null, "lives");
                return;
            }
            minigames.plugin().messages().send(p, "minigames.turfwars.life-lost", Placeholder.unparsed("lives", String.valueOf(left)));
            title(p, "<red>" + "❤".repeat(left) + "<dark_gray>" + "❤".repeat(Math.max(0, settings.lives() - left)),
                    "<gray>" + left + " " + (left == 1 ? "life" : "lives") + " left", 30);
        }
        respawn(p);
        startReturn(p);
    }

    /**
     * Tells the killer what this kill is worth. The coins are paid with the match's other rewards when
     * it ends (once per match, in one transaction), so a kill can't be paid twice and a match that
     * doesn't count pays nothing; kills past the game's paid limit are not announced as paid.
     */
    private void killReward(Player killer) {
        var info = minigames.settings().games().get(TurfWarsGame.ID);
        if (info == null || info.rewards().killCoins() <= 0 || kills(killer.getUniqueId()) > info.rewards().maxKillsPaid()) {
            return;
        }
        minigames.plugin().messages().send(killer, "minigames.turfwars.kill-coins",
                com.phuwmc.core.economy.EconomyModule.amountTag("coins_amount", info.rewards().killCoins(), minigames.plugin().packLoaded(killer)),
                Placeholder.unparsed("coins", String.valueOf(info.rewards().killCoins())));
    }

    private void respawn(Player p) {
        p.setFireTicks(0);
        p.setFallDistance(0f);
        p.setArrowsInBody(0);
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20.0 : max.getValue());
        p.setFoodLevel(20);
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) {
            p.removePotionEffect(e.getType());
        }
        onEnemyTurf.remove(p.getUniqueId());
        equip(p, settings.woolRespawn());
        minigames.move(p, spawn(p.getUniqueId()));
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT, 1f, 1f);
    }

    // ---- Items ------------------------------------------------------------------------------

    /** The kit's items, team-coloured leather, the kit picker; wool set to this much. */
    private void equip(Player p, int wool) {
        UUID id = p.getUniqueId();
        Kit k = kit(id);
        Team t = team(id);
        PlayerInventory inv = p.getInventory();
        inv.clear();
        Color c = t == Team.RED ? Color.fromRGB(0xC8463F) : Color.fromRGB(0x3D74C9);
        inv.setHelmet(leather(Material.LEATHER_HELMET, c));
        inv.setChestplate(leather(Material.LEATHER_CHESTPLATE, c));
        inv.setLeggings(leather(Material.LEATHER_LEGGINGS, c));
        inv.setBoots(leather(Material.LEATHER_BOOTS, c));
        inv.setItem(BOW, tool(Material.BOW, "<white>" + k.name() + "'s bow"));
        if (k.swordDamage() > 0) {
            inv.setItem(SWORD, tool(Material.IRON_SWORD, "<white>Infiltrator's sword"));
        }
        if (wool > 0) {
            inv.setItem(WOOL, new ItemStack(wool(t), Math.min(64, wool)));
            if (wool > 64) {
                inv.addItem(new ItemStack(wool(t), wool - 64));
            }
        }
        if (phase == Phase.COMBAT && k.maxArrows() > 0) {
            inv.setItem(ARROWS, new ItemStack(Material.ARROW, k.maxArrows()));
        }
        inv.setItem(KITS, Items.item(Material.NETHER_STAR, "<highlight><bold>Kits</bold> <gray>(right-click)",
                List.of("<gray>Pick your kit: Marksman, Infiltrator", "<gray>or Shredder."), TagResolver.empty()));
    }

    private static ItemStack leather(Material m, Color c) {
        ItemStack item = new ItemStack(m);
        if (item.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setColor(c);
            meta.setUnbreakable(true);
            item.setItemMeta(meta);
        }
        return item;
    }

    private static ItemStack tool(Material m, String name) {
        ItemStack item = Items.item(m, name, List.of(), TagResolver.empty());
        ItemMeta meta = item.getItemMeta();
        meta.setUnbreakable(true);
        item.setItemMeta(meta);
        return item;
    }

    private static int count(Player p, Material m) {
        int n = 0;
        for (ItemStack i : p.getInventory().getContents()) {
            if (i != null && i.getType() == m) {
                n += i.getAmount();
            }
        }
        return n;
    }

    /** Adds items, in their usual hotbar place when it is free. */
    private static void give(Player p, Material m, int amount, int slot) {
        if (amount <= 0) {
            return;
        }
        PlayerInventory inv = p.getInventory();
        ItemStack there = inv.getItem(slot);
        if (there == null || there.getType().isAir()) {
            inv.setItem(slot, new ItemStack(m, Math.min(64, amount)));
            amount -= Math.min(64, amount);
        } else if (there.getType() == m && there.getAmount() < 64) {
            int add = Math.min(64 - there.getAmount(), amount);
            there.setAmount(there.getAmount() + add);
            amount -= add;
        }
        if (amount > 0) {
            inv.addItem(new ItemStack(m, amount));
        }
    }

    private static void setCount(Player p, Material m, int amount, int slot) {
        p.getInventory().remove(m);
        give(p, m, amount, slot);
    }

    // ---- The kit menu -----------------------------------------------------------------------

    @Override
    public boolean use(Player p, int slot) {
        if (slot != KITS) {
            return false;
        }
        openKits(p);
        return true;
    }

    void openKits(Player p) {
        UUID id = p.getUniqueId();
        Menu menu = new Menu(p, 3, Text.parse(settings.menuTitle()));
        int slot = 11;
        var economy = minigames.plugin().economy();
        for (Kit k : type.kits()) {
            boolean owns = type.owns(id, k.id());
            boolean current = kits.getOrDefault(id, KitId.MARKSMAN) == k.id();
            List<String> lore = new ArrayList<>(k.lore());
            lore.add("");
            if (current) {
                lore.add("<green>✔ Your kit");
            } else if (owns) {
                lore.add("<highlight>» Click to use it");
            } else {
                String price = economy != null ? economy.amount(k.price()) : k.price() + " coins";
                lore.add("<gray>Costs <gold>" + price);
                lore.add("<highlight>» Click to buy it");
            }
            ItemStack icon = Items.item(k.icon(), (current ? "<green>" : owns ? "<white>" : "<gray>") + "<bold>" + k.name(), lore, TagResolver.empty());
            menu.set(slot, icon, (who, click) -> pick(who, k));
            slot += 2;
        }
        menu.open(p);
    }

    private void pick(Player p, Kit k) {
        UUID id = p.getUniqueId();
        if (!has(id) || !isAlive(id)) {
            p.closeInventory();
            return;
        }
        if (type.owns(id, k.id())) {
            apply(p, k);
            return;
        }
        p.closeInventory();
        type.buy(id, k.id()).thenAccept(result -> minigames.plugin().sync(() -> {
            switch (result) {
                case BOUGHT, ALREADY -> {
                    minigames.plugin().messages().send(p, "minigames.turfwars.kit-bought", Placeholder.unparsed("kit", k.name()));
                    if (isAlive(id)) {
                        apply(p, k);
                    }
                }
                case NOT_ENOUGH -> minigames.plugin().messages().send(p, "minigames.turfwars.kit-not-enough",
                        Placeholder.unparsed("kit", k.name()), Placeholder.unparsed("price", String.valueOf(k.price())));
                case NO_COINS -> minigames.plugin().messages().send(p, "minigames.turfwars.kit-no-coins");
                default -> minigames.plugin().messages().send(p, "minigames.turfwars.kit-failed");
            }
        }));
    }

    private void apply(Player p, Kit k) {
        UUID id = p.getUniqueId();
        p.closeInventory();
        kits.put(id, k.id());
        type.choose(id, k.id());
        if (state() == MatchState.RUNNING && phase == Phase.BUILD) {
            equip(p, count(p, wool(team(id))));
            minigames.plugin().messages().send(p, "minigames.turfwars.kit-now", Placeholder.unparsed("kit", k.name()));
        } else {
            minigames.plugin().messages().send(p, "minigames.turfwars.kit-next", Placeholder.unparsed("kit", k.name()));
        }
    }

    // ---- The end ----------------------------------------------------------------------------

    private void timeUp() {
        tell("minigames.turfwars.time-up");
        if (turf.red() == turf.blue()) {
            finish(null);
        } else {
            win(turf.red() > turf.blue() ? Team.RED : Team.BLUE);
        }
    }

    private void win(Team t) {
        winningTeam = t;
        List<UUID> order = podiumOrder();
        finish(order.isEmpty() ? null : order.get(0));
    }

    @Override
    public boolean teamGame() {
        return true;
    }

    /** The winning team shares first place and the other team second; a draw is one group. */
    @Override
    public List<List<UUID>> standings() {
        List<UUID> winners = new ArrayList<>(), others = new ArrayList<>();
        for (UUID id : names().keySet()) {
            if (left(id) || team(id) == null) {
                continue;
            }
            (winningTeam == null || team(id) == winningTeam ? winners : others).add(id);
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

    /** A team game: no second or third place (the whole winning team wins). */
    @Override
    public int place(UUID id) {
        return won(id) ? 1 : 0;
    }

    @Override
    public boolean won(UUID id) {
        return winningTeam != null && winningTeam == team(id);
    }

    /** The winning team, best killers first, then the others. */
    @Override
    public List<UUID> podiumOrder() {
        if (winningTeam == null) {
            return null;
        }
        List<UUID> order = new ArrayList<>(names().keySet());
        order.removeIf(id -> left(id));
        order.sort(Comparator.comparing((UUID id) -> team(id) != winningTeam).thenComparing(id -> -kills(id)));
        return order;
    }

    @Override
    protected void out(Player p, Player killer, String reason) {
        boolean lastLife = reason.equals("lives");
        returnLeft.remove(p.getUniqueId());
        if (!lastLife) {
            hideFrom(p); // they left; a player who is out of lives stays and watches, with the bar
        }
        Team t = team(p.getUniqueId());
        if (t != null) {
            long teamLeft = alive().stream().filter(id -> team(id) == t).count();
            if (lastLife) {
                tell("minigames.turfwars.eliminated", Placeholder.parsed("player", colour(t) + Text.escape(p.getName())),
                        Placeholder.parsed("team", colour(t) + name(t)), Placeholder.unparsed("left", String.valueOf(teamLeft)));
                minigames.plugin().messages().send(p, "minigames.turfwars.you-are-out");
            } else {
                tell("minigames.turfwars.left", Placeholder.parsed("player", colour(t) + Text.escape(p.getName())));
            }
            // The second way to win: nobody is left on the other team.
            if (teamLeft == 0 && state() == MatchState.RUNNING) {
                wonByElimination = true;
                win(t.other());
            }
        }
    }

    private void hideFrom(Player p) {
        if (barShown.remove(p.getUniqueId())) {
            p.hideBossBar(bar);
        }
    }

    @Override
    protected void ended() {
        hideBar();
        if (winningTeam == null) {
            tell("minigames.turfwars.draw", Placeholder.unparsed("red_lines", String.valueOf(turf.red())),
                    Placeholder.unparsed("blue_lines", String.valueOf(turf.blue())));
            return;
        }
        Team t = winningTeam;
        tell(wonByElimination ? "minigames.turfwars.winner-eliminated" : "minigames.turfwars.winner", Placeholder.parsed("team", colour(t) + name(t)),
                Placeholder.parsed("other_team", colour(t.other()) + name(t.other())),
                Placeholder.unparsed("lines", String.valueOf(turf.lines(t))), Placeholder.unparsed("other", String.valueOf(turf.lines(t.other()))),
                Placeholder.unparsed("arena", arena.name()));
        for (Player p : online()) {
            Team theirs = team(p.getUniqueId());
            // Someone only watching (/spectate) is on neither team.
            title(p, theirs == null ? "<gold><bold>GAME OVER" : theirs == t ? "<gold><bold>VICTORY" : "<red><bold>DEFEAT",
                    colour(t) + name(t) + "<gray> team wins", 60);
        }
    }

    // ---- The scoreboard ---------------------------------------------------------------------

    @Override
    public String value(String key, Player viewer) {
        Team t = viewer == null ? null : team(viewer.getUniqueId());
        return switch (key) {
            case "team" -> t == null ? "" : name(t);
            case "kit" -> viewer == null ? "" : kit(viewer.getUniqueId()).name();
            case "red" -> String.valueOf(turf.red());
            case "blue" -> String.valueOf(turf.blue());
            case "red_bar" -> "▮".repeat(Math.round(12f * turf.red() / turf.count()));
            case "blue_bar" -> "▮".repeat(Math.round(12f * turf.blue() / turf.count()));
            case "round" -> String.valueOf(Math.max(1, round));
            case "phase" -> state() == MatchState.STARTING ? "Starting" : phase == Phase.BUILD ? "Build" : "Combat";
            case "phase_time" -> state() == MatchState.STARTING ? countdown + "s" : clock(phaseLeft);
            case "time_left" -> clock(settings.maxSeconds() - (int) (playedMs() / 1000));
            case "lines_per_kill" -> String.valueOf(settings.linesPerKill(Math.max(1, round)));
            case "streak" -> viewer == null ? "" : String.valueOf(streaks.current(viewer.getUniqueId()));
            case "red_percent" -> String.valueOf(turf.percent(Team.RED));
            case "blue_percent" -> String.valueOf(turf.percent(Team.BLUE));
            case "red_alive" -> String.valueOf(alive().stream().filter(id -> team(id) == Team.RED).count());
            case "blue_alive" -> String.valueOf(alive().stream().filter(id -> team(id) == Team.BLUE).count());
            case "lives" -> {
                int left = viewer == null ? -1 : livesLeft(viewer.getUniqueId());
                yield left < 0 ? "∞" : t == null ? "-" : String.valueOf(left);
            }
            case "lives_bar" -> {
                int left = viewer == null ? -1 : livesLeft(viewer.getUniqueId());
                yield left < 0 ? "∞" : t == null ? "-" : left == 0 ? "out" : "❤".repeat(Math.min(10, left));
            }
            case "return" -> {
                Integer back = viewer == null ? null : returnLeft.get(viewer.getUniqueId());
                yield back == null ? "" : back + "s";
            }
            case "countdown" -> state() == MatchState.STARTING ? String.valueOf(Math.max(0, countdown)) : "";
            default -> null;
        };
    }
}
