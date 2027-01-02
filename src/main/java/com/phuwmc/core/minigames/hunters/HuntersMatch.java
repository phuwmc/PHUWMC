package com.phuwmc.core.minigames.hunters;

import com.phuwmc.core.core.Moments;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** One match of Hunters vs Runners: who hunts, where the gold is, and how much has been found. */
public final class HuntersMatch extends SimpleMatch {

    private final HuntersGame.Settings settings;
    /** The Stalker's settings; {@code on()} = nobody hunts, a mob does. */
    private final HuntersGame.Stalker stalker;
    private final List<Chaser> chasers = new ArrayList<>();
    /** Where the Stalker walks to when it chases nobody: the gold places and the start points. */
    private final List<Location> haunts = new ArrayList<>();
    private final Map<UUID, Location> lastAt = new HashMap<>();
    private org.bukkit.scheduler.BukkitTask thinking;
    private org.bukkit.scheduler.BukkitTask posing;
    private org.bukkit.event.Listener healing;
    private boolean stalkerWon;
    /** The Runner the Stalker is hitting at this very moment (the only damage that counts). */
    private UUID struck;
    private boolean lastTold;
    private int players;
    private int respawns;
    /** When the far-away sound of each Runner ends (0 = it is not playing). */
    private final Map<UUID, Long> padUntil = new HashMap<>();
    private final Map<UUID, String> padPlaying = new HashMap<>();
    /** The gold blocks each Runner has already come close to (the scare plays once for each). */
    private final Map<UUID, Set<Block>> scared = new HashMap<>();

    /** One moving wall: its blocks as they were built, and when it next opens or closes. */
    private static final class Wall {
        MovingWalls.Box box;
        final List<Block> blocks = new ArrayList<>();
        final List<org.bukkit.block.data.BlockData> built = new ArrayList<>();
        boolean open;
        boolean warned;
        int at;
    }

    private final List<Wall> walls = new ArrayList<>();
    /** The outlines shown on the gold blocks while they glow. */
    private final List<org.bukkit.entity.Entity> glows = new ArrayList<>();
    private int goldGlows;

    /** One Stalker: the mob, who it is after, and when it last knew where they were. */
    private static final class Chaser {
        org.bukkit.entity.Mob mob;
        /** What the players see of it. */
        org.bukkit.entity.ArmorStand body;
        /** Its own model, when the server has BetterModel and the model (else the suit of armour above). */
        StalkerModel model;
        boolean moving;
        long busyUntil, lostAt, growlAt;
        Location was;
        double stride;
        long struckAt;
        long steppedAt;
        UUID target;
        long noticedAt;
        long pausedUntil;
        /** Where it last heard or saw the Runner it chases: it runs there, not to where they really are. */
        Location seenAt;
        Location goal;
        long goalSince;
        int thoughts;
    }
    private final Random random = new Random();
    private final Set<UUID> hunters = new HashSet<>();
    /** The gold blocks of this match that are still to be found. */
    private final Set<Block> gold = new HashSet<>();
    private final Map<UUID, Integer> found = new HashMap<>();
    private int collected;
    private int needed;
    private boolean runnersWon;
    private boolean released;
    /** How many times the Runners have glowed so far. */
    private int reveals;

    HuntersMatch(MinigamesModule minigames, HuntersGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
        this.stalker = settings.stalker();
    }

    /** With a Stalker the Runners are one side against the game: the last one plays on alone. */
    @Override
    protected boolean lastOneWins() {
        return !stalker.on();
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
        return stalker.on() ? "Find the gold blocks in the maze together. Don't let the Stalker catch you."
                : "Runners: find the gold blocks in the maze. Hunter: catch every Runner first.";
    }

    @Override
    public boolean hidesNames() {
        return true;
    }

    boolean hunter(UUID id) {
        return hunters.contains(id);
    }

    /** The Hunters are picked before anyone is placed, so they can start at the arena's hunter points. */
    @Override
    protected void arrange(List<Player> players) {
        if (stalker.on()) {
            return; // nobody hunts
        }
        List<UUID> ids = new ArrayList<>();
        for (Player p : players) {
            ids.add(p.getUniqueId());
        }
        Collections.shuffle(ids, random);
        int count = Math.max(1, Math.min(ids.size() - 1, ids.size() / settings.playersPerHunter()));
        hunters.addAll(ids.subList(0, Math.max(1, Math.min(count, ids.size()))));
    }

    /** Hunters start at the hunter points when the arena has any; everyone else (and Hunters without them) at spawn. */
    @Override
    protected String spawnGroup(UUID id) {
        return hunter(id) && !arena.points("hunter").isEmpty() ? "hunter" : "spawn";
    }

    @Override
    protected void setup() {
        players = alive().size();
        if (hunters.isEmpty() && !stalker.on()) {
            List<UUID> ids = new ArrayList<>(alive());
            Collections.shuffle(ids, random);
            int count = Math.max(1, Math.min(ids.size() - 1, ids.size() / settings.playersPerHunter()));
            hunters.addAll(ids.subList(0, Math.max(1, count)));
        }
        // This match's gold: so many of the gold places, picked at random. The places are the blocks
        // on top of every marker block (yellow concrete) in the arena; the ones that get no gold are
        // covered (stone). An arena with gold points set uses those instead, and clears the others.
        List<Block> places = markerPlaces();
        boolean markers = !places.isEmpty();
        if (!markers) {
            for (Pos p : new TreeMap<>(arena.points("gold")).values()) {
                Location l = p.location();
                if (l != null) {
                    places.add(l.getBlock());
                }
            }
        }
        Collections.shuffle(places, random);
        needed = Math.min(settings.goldFor(names().size()), places.size());
        places = Spread.first(places, needed, settings.goldApart(), (a, b) -> a.getLocation().distance(b.getLocation()));
        if (places.isEmpty()) {
            minigames.plugin().getLogger().warning("[Hunters vs Runners] " + arena.name() + " has no " + settings.marker().name().toLowerCase(java.util.Locale.ROOT)
                    + " and no gold points: there is no gold to find. Put the marker blocks where gold can be, then /minigames save " + arena.name() + ".");
        }
        for (int i = 0; i < places.size(); i++) {
            Block b = places.get(i);
            if (i < needed) {
                b.setType(Material.GOLD_BLOCK, false);
                gold.add(b);
            } else if (markers) {
                b.setType(settings.cover(), false);
            } else if (b.getType() == Material.GOLD_BLOCK) {
                b.setType(Material.AIR, false);
            }
        }
        prepareWalls();
        if (stalker.on()) {
            for (Block b : places) {
                haunts.add(b.getLocation().add(0.5, 0.0, 0.5));
            }
            for (String group : List.of("spawn", "hunter")) {
                for (Pos p : arena.points(group).values()) {
                    if (p.location() != null) {
                        haunts.add(p.location());
                    }
                }
            }
            for (Player p : alivePlayers()) {
                minigames.plugin().messages().send(p, "minigames.hunters.all-runners", Placeholder.unparsed("gold", String.valueOf(needed)),
                        Placeholder.unparsed("seconds", String.valueOf(settings.headStart())));
                Moments.play(p, "hunters.runner", Moments.tag("gold", needed));
            }
            return;
        }
        for (Player p : alivePlayers()) {
            boolean h = hunter(p.getUniqueId());
            minigames.plugin().messages().send(p, h ? "minigames.hunters.you-hunter" : "minigames.hunters.you-runner",
                    Placeholder.unparsed("gold", String.valueOf(needed)), Placeholder.unparsed("seconds", String.valueOf(settings.headStart())));
            Moments.play(p, h ? "hunters.hunter" : "hunters.runner-players", Moments.tag("gold", needed));
        }
    }

    /** The block on top of every marker block in the arena's box, read from chunk snapshots (quick even for a big maze). */
    private List<Block> markerPlaces() {
        List<Block> out = new ArrayList<>();
        org.bukkit.World w = world();
        if (w == null || !arena.hasBounds()) {
            return out;
        }
        Material marker = settings.marker();
        int minY = Math.max(arena.minY(), w.getMinHeight()), maxY = Math.min(arena.maxY() - 1, w.getMaxHeight() - 2);
        for (int cx = arena.minX() >> 4; cx <= arena.maxX() >> 4; cx++) {
            for (int cz = arena.minZ() >> 4; cz <= arena.maxZ() >> 4; cz++) {
                org.bukkit.ChunkSnapshot chunk = w.getChunkAt(cx, cz).getChunkSnapshot(false, false, false);
                for (int x = Math.max(arena.minX(), cx << 4); x <= Math.min(arena.maxX(), (cx << 4) + 15); x++) {
                    for (int z = Math.max(arena.minZ(), cz << 4); z <= Math.min(arena.maxZ(), (cz << 4) + 15); z++) {
                        for (int y = minY; y <= maxY; y++) {
                            if (chunk.getBlockType(x & 15, y, z & 15) == marker) {
                                out.add(w.getBlockAt(x, y + 1, z));
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "role" -> viewer == null ? "-" : hunter(viewer.getUniqueId()) ? "Hunter" : "Runner";
            case "found" -> collected + "/" + needed;
            case "runners" -> String.valueOf(alive().stream().filter(id -> !hunter(id)).count());
            default -> super.value(key, viewer);
        };
    }

    /** The maze is dark: who only watches gets night vision. */
    @Override
    protected void watching(Player p) {
        if (settings.watchersSeeInTheDark() && !p.hasPotionEffect(org.bukkit.potion.PotionEffectType.NIGHT_VISION)) {
            p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.NIGHT_VISION,
                    org.bukkit.potion.PotionEffect.INFINITE_DURATION, 0, false, false, false));
        }
    }

    @Override
    protected void equip(Player p) {
        if (!settings.locatorBar()) {
            com.phuwmc.core.minigames.framework.Locator.hide(p); // nobody is pointed at on the locator bar
        }
        if (settings.nightTime() >= 0) {
            p.setPlayerTime(settings.nightTime(), false); // night for the players of this game only
        }
        if (!hunter(p.getUniqueId())) {
            return;
        }
        p.getInventory().setItem(0, unbreakable(Material.DIAMOND_SWORD));
        p.getInventory().setHelmet(unbreakable(Material.IRON_HELMET));
        p.getInventory().setChestplate(unbreakable(Material.IRON_CHESTPLATE));
        p.getInventory().setLeggings(unbreakable(Material.IRON_LEGGINGS));
        p.getInventory().setBoots(unbreakable(Material.IRON_BOOTS));
        if (settings.hunterSpeed() > 0) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, settings.hunterSpeed() - 1, true, false, false));
        }
    }

    private static ItemStack unbreakable(Material m) {
        ItemStack i = new ItemStack(m);
        i.editMeta(meta -> meta.setUnbreakable(true));
        return i;
    }

    /** The Runners go; the Hunter is held for the head start, unable to see. */
    @Override
    protected void begun() {
        if (stalker.on()) {
            healing = new Healing();
            Bukkit.getPluginManager().registerEvents(healing, minigames.plugin());
            if (settings.headStart() > 0) {
                tell("minigames.hunters.stalker-head-start", Placeholder.unparsed("seconds", String.valueOf(settings.headStart())));
            }
            return;
        }
        for (Player p : alivePlayers()) {
            if (hunter(p.getUniqueId()) && settings.headStart() > 0) {
                hold(p, settings.headStart());
                p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, settings.headStart() * 20, 0, true, false, false));
            }
        }
        if (settings.headStart() > 0) {
            tell("minigames.hunters.head-start", Placeholder.unparsed("seconds", String.valueOf(settings.headStart())));
        }
    }

    @Override
    protected void running() {
        int t = played();
        if (stalker.on()) {
            runningStalker(t);
        }
        moveWalls(t);
        // Every so often the gold blocks still to be found glow through the walls for a moment.
        if (settings.goldGlowEvery() > 0 && t / settings.goldGlowEvery() > goldGlows) {
            goldGlows = t / settings.goldGlowEvery();
            glowGold();
        }
        // ">=" and a flag: a busy server can skip a second, and the Hunter must still be let go.
        if (!stalker.on() && !released && t >= settings.headStart() && settings.headStart() > 0) {
            released = true;
            for (Player p : alivePlayers()) {
                if (hunter(p.getUniqueId())) {
                    release(p);
                }
            }
            tell("minigames.hunters.released");
            for (Player p : online()) {
                Moments.play(p, "hunters.released");
            }
        }
        // Creepy sounds for Runners near a Hunter, once the Hunters are let go (hunters.yml creepy-sounds).
        if (!stalker.on() && (released || settings.headStart() <= 0)) {
            List<Player> chasers = new ArrayList<>(), chased = new ArrayList<>();
            for (Player p : alivePlayers()) {
                (hunter(p.getUniqueId()) ? chasers : chased).add(p);
            }
            com.phuwmc.core.minigames.framework.Dread.tick(minigames.plugin(), settings.dread(), chasers, chased, random);
        }
        // Every so often the Runners glow for a moment, so the Hunter knows where they are.
        int due = t > settings.headStart() ? (t - settings.headStart()) / settings.revealEvery() : 0;
        if (due > reveals) {
            reveals = due;
            for (Player p : alivePlayers()) {
                if (!hunter(p.getUniqueId())) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, settings.revealFor() * 20, 0, true, false, false));
                }
            }
            tell("minigames.hunters.reveal", Placeholder.unparsed("seconds", String.valueOf(settings.revealFor())));
        }
        for (Player p : online()) {
            p.sendActionBar(Text.parse("<gold>Gold <white>" + collected + "/" + needed + "</white>"
                    + (settings.goldGlowEvery() > 0 ? " <dark_gray>·</dark_gray> <gray>gold glows in <white>" + (settings.goldGlowEvery() - t % settings.goldGlowEvery()) + "s</white>" : "")
                    + " <dark_gray>·</dark_gray> <gray>" + (stalker.on() ? "you glow in" : "next glow in") + " <white>"
                    + (settings.revealEvery() - Math.max(0, t - settings.headStart()) % settings.revealEvery()) + "s"));
        }
    }

    /** A Runner clicks a gold block of this match: found. */
    @Override
    public boolean clicked(Player p, Block block, boolean left) {
        if (!gold.contains(block)) {
            return false;
        }
        collect(p, block);
        return true;
    }

    /** ...or walks right up to it. */
    @Override
    public void moved(Player p, Location to) {
        if (hunter(p.getUniqueId()) || gold.isEmpty()) {
            return;
        }
        double scare = settings.goldScare() * settings.goldScare();
        for (Block b : new ArrayList<>(gold)) {
            if (!b.getWorld().equals(to.getWorld())) {
                continue;
            }
            double d = b.getLocation().add(0.5, 0.5, 0.5).distanceSquared(to);
            // Coming close to a gold block for the first time: a sound, for that Runner alone.
            if (d <= scare && scared.computeIfAbsent(p.getUniqueId(), k -> new HashSet<>()).add(b)) {
                sound(p, "near-gold", 1f, 1f);
            }
            if (d <= 2.6) {
                collect(p, b);
            }
        }
    }

    private void collect(Player p, Block b) {
        if (hunter(p.getUniqueId()) || !isAlive(p.getUniqueId()) || state() != MatchState.RUNNING || !gold.remove(b)) {
            return;
        }
        unglow();
        // A found gold block turns into the cover block (stone), like the places that never had gold.
        b.setType(settings.cover(), false);
        collected++;
        found.merge(p.getUniqueId(), 1, Integer::sum);
        tell("minigames.hunters.found", Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("found", String.valueOf(collected)),
                Placeholder.unparsed("needed", String.valueOf(needed)));
        for (Player o : online()) {
            if (stalker.on() && !stalker.sound("gold-found").isEmpty()) {
                sound(o, "gold-found", 0.9f, 1.2f);
            } else {
                Moments.play(o, hunter(o.getUniqueId()) ? "hunters.gold-hunter" : "hunters.gold");
            }
        }
        if (collected >= needed) {
            runnersWon = true;
            finish(p.getUniqueId());
        }
    }

    /** Only a Hunter hurts, and only Runners; the rest of the damage is off (the void still counts). */
    @Override
    public boolean mayHurt(Player victim, Player attacker) {
        return hunter(attacker.getUniqueId()) && !hunter(victim.getUniqueId());
    }

    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
            return;
        }
        if (stalker.on()) {
            // Only the Stalker hurts, and never the whole of a full health bar in one hit.
            if (released && victim.getUniqueId().equals(struck)) {
                org.bukkit.attribute.AttributeInstance max = victim.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
                event.setDamage(StalkerBrain.hit(stalker.damage(), max == null ? 20.0 : max.getValue()));
            } else {
                event.setCancelled(true);
            }
            return;
        }
        // The Hunter can't catch anyone during the Runners' head start (they may start side by side).
        if (attacker != null && hunter(attacker.getUniqueId()) && event instanceof EntityDamageByEntityEvent by && by.getDamager() == attacker
                && played() >= settings.headStart()) {
            event.setDamage(settings.damage());
            return;
        }
        event.setCancelled(true);
    }

    @Override
    protected void gone(Player p, String reason) {
        p.removePotionEffect(PotionEffectType.GLOWING);
        if (state() != MatchState.RUNNING) {
            return;
        }
        if (stalker.on()) {
            lastAt.remove(p.getUniqueId());
            quiet(p);
            if (!reason.equals("left")) {
                for (Player o : online()) {
                    sound(o, "runner-caught", 0.7f, 1f);
                }
            }
            if (alive().isEmpty()) {
                stalkerWon = true; // the framework ends the match
            } else if (alive().size() == 1 && players > 1 && !lastTold) {
                lastTold = true;
                Player last = Bukkit.getPlayer(alive().iterator().next());
                if (last != null) {
                    minigames.plugin().messages().send(last, "minigames.hunters.last-runner");
                    sound(last, "last-runner", 0.8f, 1f);
                }
            }
            return;
        }
        // Every Hunter gone: the Runners win.
        if (alive().stream().noneMatch(this::hunter)) {
            runnersWon = true;
            UUID any = alive().isEmpty() ? null : alive().iterator().next();
            finish(any);
        } else if (alive().stream().allMatch(this::hunter) && alive().size() > 1) {
            // Every Runner caught with two or more Hunters still in (one left is ended by the framework).
            finish(alive().iterator().next());
        }
    }

    /** The time is up and the gold wasn't all found: the Hunter wins. */
    @Override
    protected void timeUp() {
        if (stalker.on()) {
            stalkerWon = true;
            finish(null);
            return;
        }
        UUID h = alive().stream().filter(this::hunter).findFirst().orElse(null);
        finish(h);
    }

    /** Nano Games bets: the Runners or the Hunters. */
    @Override
    public String betWinner() {
        if (stalker.on()) {
            return runnersWon ? "runners" : stalkerWon ? "hunters" : null;
        }
        return runnersWon ? "runners" : winner() != null ? "hunters" : null;
    }

    @Override
    public boolean won(UUID id) {
        if (stalker.on()) {
            return runnersWon && isAlive(id);
        }
        return runnersWon ? !hunter(id) && isAlive(id) : hunter(id) && winner() != null;
    }

    /**
     * The Runners won: the Runners still in share first place, then the Runners caught (the last
     * caught first), then the Hunters. The Hunters won: the Hunters, then the Runners still in, then
     * the Runners caught, the last caught first.
     */
    @Override
    public List<List<UUID>> standings() {
        List<List<UUID>> out = new ArrayList<>();
        if (stalker.on()) {
            // By gold found; with the same gold, those still in share a place ahead of those caught,
            // and of the caught the one who lasted longest is first.
            List<UUID> gone = eliminatedInOrder();
            List<UUID> all = new ArrayList<>();
            for (UUID id : names().keySet()) {
                if (!left(id)) {
                    all.add(id);
                }
            }
            all.sort(java.util.Comparator.<UUID>comparingInt(id -> -found.getOrDefault(id, 0))
                    .thenComparingInt(id -> isAlive(id) ? 0 : 1).thenComparingInt(id -> -gone.indexOf(id)));
            for (UUID id : all) {
                List<UUID> lastPlace = out.isEmpty() ? null : out.get(out.size() - 1);
                if (lastPlace != null && isAlive(id) && isAlive(lastPlace.get(0))
                        && found.getOrDefault(id, 0).equals(found.getOrDefault(lastPlace.get(0), 0))) {
                    lastPlace.add(id);
                } else {
                    out.add(new ArrayList<>(List.of(id)));
                }
            }
            return out;
        }
        List<UUID> hunting = new ArrayList<>(), running = new ArrayList<>();
        for (UUID id : names().keySet()) {
            if (left(id)) {
                continue;
            }
            if (hunter(id)) {
                hunting.add(id);
            } else if (isAlive(id)) {
                running.add(id);
            }
        }
        if (!runnersWon && !hunting.isEmpty()) {
            out.add(hunting);
        }
        if (!running.isEmpty()) {
            out.add(running);
        }
        List<UUID> gone = eliminatedInOrder();
        for (int i = gone.size() - 1; i >= 0; i--) {
            UUID id = gone.get(i);
            if (!left(id) && !hunter(id)) {
                out.add(List.of(id));
            }
        }
        if (runnersWon && !hunting.isEmpty()) {
            out.add(hunting);
        }
        return out;
    }

    @Override
    public boolean teamGame() {
        return stalker.on() || runnersWon || hunters.size() > 1;
    }

    @Override
    public long bonusCoins(UUID id) {
        return found.getOrDefault(id, 0) * settings.goldCoins();
    }

    @Override
    protected void cleanup() {
        if (thinking != null) {
            thinking.cancel();
            thinking = null;
        }
        if (posing != null) {
            posing.cancel();
            posing = null;
        }
        if (healing != null) {
            org.bukkit.event.HandlerList.unregisterAll(healing);
            healing = null;
        }
        for (Chaser c : chasers) {
            if (c.mob != null && c.mob.isValid()) {
                c.mob.remove();
            }
            if (c.body != null && c.body.isValid()) {
                c.body.remove();
            }
            if (c.model != null) {
                c.model.close();
                c.model = null;
            }
        }
        chasers.clear();
        unglow();
        for (Player p : online()) {
            quiet(p);
        }
        padUntil.clear();
        padPlaying.clear();
        scared.clear();
        for (Wall wall : walls) {
            if (wall.open) {
                close(wall); // every wall is left as it was built
            }
        }
        walls.clear();
        for (Player p : online()) {
            p.removePotionEffect(PotionEffectType.GLOWING);
            p.removePotionEffect(PotionEffectType.SPEED);
            p.removePotionEffect(PotionEffectType.BLINDNESS);
        }
    }

    @Override
    protected void announce() {
        tell(runnersWon ? "minigames.hunters.runners-win" : stalker.on() ? "minigames.hunters.stalker-wins" : "minigames.hunters.hunter-wins",
                Placeholder.unparsed("found", String.valueOf(collected)), Placeholder.unparsed("needed", String.valueOf(needed)));
        for (Player p : online()) {
            Moments.play(p, won(p.getUniqueId()) ? "hunters.win" : "hunters.lose", Moments.raw("winners", runnersWon ? "<green>The Runners win" : stalker.on() ? "<red>The Stalker wins" : "<red>The Hunter wins"));
        }
    }

    // ---- The gold glows ----------------------------------------------------------------------

    /** An outline on every gold block still to be found, seen through the walls, for a few seconds. */
    private void glowGold() {
        org.bukkit.World w = world();
        if (w == null || gold.isEmpty()) {
            return;
        }
        unglow();
        for (Block b : gold) {
            // A hair larger than the block, so the two don't flicker into each other.
            org.bukkit.entity.BlockDisplay d = w.spawn(b.getLocation().add(-0.005, -0.005, -0.005), org.bukkit.entity.BlockDisplay.class, e -> {
                e.setBlock(Material.GOLD_BLOCK.createBlockData());
                e.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.Quaternionf(),
                        new org.joml.Vector3f(1.01f, 1.01f, 1.01f), new org.joml.Quaternionf()));
                e.setGlowing(true);
                e.setGlowColorOverride(org.bukkit.Color.fromRGB(0xFF, 0xAA, 0x00));
                e.setPersistent(false);
                e.addScoreboardTag("phuwmc_gold_glow");
            });
            glows.add(d);
        }
        List<org.bukkit.entity.Entity> these = new ArrayList<>(glows);
        Bukkit.getScheduler().runTaskLater(minigames.plugin(), () -> {
            for (org.bukkit.entity.Entity e : these) {
                e.remove();
            }
            glows.removeAll(these);
        }, settings.goldGlowFor() * 20L);
    }

    private void unglow() {
        for (org.bukkit.entity.Entity e : glows) {
            e.remove();
        }
        glows.clear();
    }

    // ---- Moving walls ------------------------------------------------------------------------

    /** Reads the arena's wall points (two corner blocks each) and remembers every section as it is built. */
    private void prepareWalls() {
        org.bukkit.World w = world();
        HuntersGame.Walls cfg = settings.walls();
        if (w == null || !cfg.enabled() || arena.points("wall").isEmpty()) {
            return;
        }
        Map<Integer, int[]> corners = new HashMap<>();
        for (Map.Entry<Integer, Pos> e : arena.points("wall").entrySet()) {
            Pos at = e.getValue();
            corners.put(e.getKey(), new int[]{(int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z())});
        }
        String problem = MovingWalls.problem(corners);
        if (!problem.isEmpty()) {
            minigames.plugin().getLogger().warning("[Hunters vs Runners] " + arena.name() + ": " + problem + ". That wall stays shut.");
        }
        for (MovingWalls.Box box : MovingWalls.boxes(corners)) {
            Wall wall = new Wall();
            wall.box = box;
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                        Block b = w.getBlockAt(x, y, z);
                        if (!b.getType().isAir() && !gold.contains(b)) {
                            wall.blocks.add(b);
                            wall.built.add(b.getBlockData());
                        }
                    }
                }
            }
            if (!wall.blocks.isEmpty()) {
                wall.at = between(cfg.closedMin(), cfg.closedMax()) / 2 + random.nextInt(4); // the first ones open early
                walls.add(wall);
            }
        }
    }

    private int between(int min, int max) {
        return Math.min(min, max) + random.nextInt(Math.abs(max - min) + 1);
    }

    /** Once a second: a shut wall opens when its time comes; an open one warns, then shuts when nobody stands in it. */
    private void moveWalls(int t) {
        HuntersGame.Walls cfg = settings.walls();
        for (Wall wall : walls) {
            Location middle = middle(wall);
            if (!wall.open && t >= wall.at) {
                for (Block b : wall.blocks) {
                    b.setType(Material.AIR, false);
                }
                wall.open = true;
                wall.warned = false;
                wall.at = t + between(cfg.openMin(), cfg.openMax());
                soundAt(middle, "wall-opens", 1f, 0.8f);
            } else if (wall.open && !wall.warned && t >= wall.at - cfg.warning()) {
                wall.warned = true;
                if (cfg.warning() > 0) {
                    soundAt(middle, "wall-warning", 1f, 0.6f);
                    middle.getWorld().spawnParticle(org.bukkit.Particle.BLOCK, middle.clone().add(0, (wall.box.maxY() - wall.box.minY() + 1) / 2.0, 0), 40,
                            (wall.box.maxX() - wall.box.minX() + 1) / 2.5, 0.1, (wall.box.maxZ() - wall.box.minZ() + 1) / 2.5, 0.0, wall.built.get(0));
                }
            } else if (wall.open && t >= wall.at) {
                if (occupied(wall)) {
                    continue; // never on top of anyone: it tries again next second
                }
                close(wall);
                wall.at = t + between(cfg.closedMin(), cfg.closedMax());
                soundAt(middle, "wall-closes", 1f, 0.8f);
            }
        }
    }

    private void close(Wall wall) {
        for (int i = 0; i < wall.blocks.size(); i++) {
            wall.blocks.get(i).setBlockData(wall.built.get(i), false);
        }
        wall.open = false;
    }

    private Location middle(Wall wall) {
        MovingWalls.Box b = wall.box;
        return new Location(world(), (b.minX() + b.maxX() + 1) / 2.0, (b.minY() + b.maxY() + 1) / 2.0, (b.minZ() + b.maxZ() + 1) / 2.0);
    }

    /** Whether a living player of the match or a Stalker stands in the wall's space. */
    private boolean occupied(Wall wall) {
        MovingWalls.Box b = wall.box;
        org.bukkit.util.BoundingBox space = new org.bukkit.util.BoundingBox(b.minX(), b.minY(), b.minZ(), b.maxX() + 1.0, b.maxY() + 1.0, b.maxZ() + 1.0);
        for (org.bukkit.entity.Entity e : world().getNearbyEntities(space)) {
            if (e instanceof Player p ? isAlive(p.getUniqueId()) : isStalker(e)) {
                return true;
            }
        }
        return false;
    }

    /** A sound of hunters.yml at a place, for everyone of the match within 24 blocks. */
    private void soundAt(Location at, String event, float volume, float pitch) {
        String s = stalker.sound(event);
        if (s.isEmpty()) {
            return;
        }
        for (Player o : online()) {
            if (o.getWorld() == at.getWorld() && o.getLocation().distanceSquared(at) <= 24 * 24) {
                o.playSound(at, s.contains(":") ? s : "minecraft:" + s,
                        event.startsWith("wall") ? org.bukkit.SoundCategory.BLOCKS : org.bukkit.SoundCategory.HOSTILE, volume, pitch);
            }
        }
    }

    // ---- The Stalker (mode: stalker) ---------------------------------------------------------

    /** Natural healing and hunger are off for the Runners: health only comes back at the game's own slow pace. */
    private final class Healing implements org.bukkit.event.Listener {

        @org.bukkit.event.EventHandler(ignoreCancelled = true)
        public void onRegain(org.bukkit.event.entity.EntityRegainHealthEvent event) {
            if (event.getEntity() instanceof Player p && isAlive(p.getUniqueId())) {
                event.setCancelled(true);
            }
        }

        @org.bukkit.event.EventHandler(ignoreCancelled = true)
        public void onHunger(org.bukkit.event.entity.FoodLevelChangeEvent event) {
            if (event.getEntity() instanceof Player p && isAlive(p.getUniqueId())) {
                event.setCancelled(true);
            }
        }
    }

    boolean isStalker(org.bukkit.entity.Entity e) {
        for (Chaser c : chasers) {
            if (c.mob == e) {
                return true;
            }
        }
        return false;
    }

    /** How many Stalkers are in the maze right now. */
    int stalkers() {
        int n = 0;
        for (Chaser c : chasers) {
            if (c.mob != null && c.mob.isValid()) {
                n++;
            }
        }
        return n;
    }

    private void sound(Player p, String event, float volume, float pitch) {
        String s = stalker.sound(event);
        if (!s.isEmpty()) {
            p.playSound(p.getLocation(), s.contains(":") ? s : "minecraft:" + s, org.bukkit.SoundCategory.HOSTILE, volume, pitch);
        }
    }

    /** Once a second in mode stalker: the release, the heartbeat, slow healing, the far-away sounds, a lost Stalker replaced. */
    private void runningStalker(int t) {
        farAway();
        if (!released && t >= settings.headStart()) {
            released = true;
            int count = StalkerBrain.count(players, stalker.onePer());
            for (int i = 0; i < count; i++) {
                Chaser c = new Chaser();
                chasers.add(c);
                spawn(c, i);
            }
            tell("minigames.hunters.stalker-released");
            for (Player p : online()) {
                sound(p, "stalker-released", 0.9f, 1f);
            }
            thinking = Bukkit.getScheduler().runTaskTimer(minigames.plugin(), this::think, 5L, 5L);
            posing = Bukkit.getScheduler().runTaskTimer(minigames.plugin(), this::pose, 1L, 1L);
        }
        if (!released) {
            return;
        }
        List<Location> at = new ArrayList<>();
        for (int i = 0; i < chasers.size(); i++) {
            Chaser c = chasers.get(i);
            if (c.mob != null && c.mob.isValid()) {
                at.add(c.mob.getLocation());
            } else if (respawns < 3) {
                // Something took it away (a Peaceful world, another plugin): it comes back, a few times.
                respawns++;
                spawn(c, i);
            } else if (respawns == 3) {
                respawns++;
                minigames.plugin().getLogger().warning("[Hunters vs Runners] The Stalker keeps disappearing in " + arena.name()
                        + ": another plugin or a region rule is removing it (a mob-spawning rule, a mob limiter).");
            }
        }
        com.phuwmc.core.minigames.framework.Dread.tickAt(minigames.plugin(), settings.dread(), at, alivePlayers(), random);
        // Now and then it creaks or its joints crack, more often while it stands still after a hit.
        long nowMs = System.currentTimeMillis();
        for (Chaser c : chasers) {
            if (c.mob == null || !c.mob.isValid()) {
                continue;
            }
            boolean paused = nowMs < c.pausedUntil;
            if (random.nextInt(100) < (paused ? 45 : 9)) {
                soundAt(c.mob.getLocation(), "stalker-twitch", 0.9f, 0.9f + random.nextFloat() * 0.25f);
            } else if (random.nextInt(100) < 8) {
                soundAt(c.mob.getLocation(), "stalker-creak", 0.8f, 0.55f + random.nextFloat() * 0.2f);
            }
        }
        if (stalker.regenEvery() > 0 && t % stalker.regenEvery() == 0) {
            for (Player p : alivePlayers()) {
                org.bukkit.attribute.AttributeInstance max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
                if (!p.isDead() && p.getHealth() > 0) {
                    p.setHealth(Math.min(max == null ? 20.0 : max.getValue(), p.getHealth() + 1.0));
                }
            }
        }
    }

    /**
     * Far from the Stalker: now and then a Runner with no Stalker near hears one of the far-away sounds (the
     * head start too). When a Stalker comes close the one that is playing stops, and none starts.
     */
    private void farAway() {
        HuntersGame.Pad pad = settings.pad();
        if (pad.sounds().isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Player p : alivePlayers()) {
            double near = Double.MAX_VALUE;
            for (Chaser c : chasers) {
                if (c.mob != null && c.mob.isValid() && c.mob.getWorld() == p.getWorld()) {
                    near = Math.min(near, c.mob.getLocation().distance(p.getLocation()));
                }
            }
            UUID id = p.getUniqueId();
            if (near <= pad.quiet()) {
                quiet(p);
                padUntil.put(id, now + between(pad.everyMin(), pad.everyMax()) * 500L);   // and not straight after it has gone
                continue;
            }
            Long next = padUntil.get(id);
            if (next == null) {
                padUntil.put(id, now + between(pad.everyMin(), pad.everyMax()) * 500L);   // the first one comes a little sooner
            } else if (now >= next) {
                String sound = HuntersGame.Pad.key(pad.sounds().get(random.nextInt(pad.sounds().size())));
                p.playSound(p.getLocation(), sound, org.bukkit.SoundCategory.AMBIENT, (float) pad.volume(), 1f);
                padPlaying.put(id, sound);
                padUntil.put(id, now + between(pad.everyMin(), pad.everyMax()) * 1000L);
            }
        }
    }

    private void quiet(Player p) {
        String playing = padPlaying.remove(p.getUniqueId());
        if (playing != null) {
            p.stopSound(playing, org.bukkit.SoundCategory.AMBIENT);
        }
    }

    /** Puts a Stalker in the maze, at one of the hunter points (or the spawn points when there are none). */
    private void spawn(Chaser c, int index) {
        org.bukkit.World w = world();
        List<Location> starts = new ArrayList<>();
        for (Pos p : new TreeMap<>(arena.points(arena.points("hunter").isEmpty() ? "spawn" : "hunter")).values()) {
            if (p.location() != null) {
                starts.add(p.location());
            }
        }
        if (w == null || starts.isEmpty()) {
            return;
        }
        Location at = starts.get(index % starts.size());
        if (arena.points("hunter").isEmpty()) {
            // No hunter point: never among the Runners. It starts at the gold place furthest from where they start.
            Location runners = starts.get(0);
            double far = 16.0;
            for (Location h : haunts) {
                double d = h.getWorld() == runners.getWorld() ? h.distanceSquared(runners) : 0.0;
                if (d > far) {
                    far = d;
                    at = h.clone().add(0.0, 1.0, 0.0); // on top of the block that stands there
                }
            }
        }
        c.target = null;
        c.goal = null;
        Location where = at;
        // What walks is an unseen mob that a Peaceful world leaves alone; what the players see is the
        // suit of dark armour that follows it (see pose()).
        c.mob = own(() -> w.spawn(where, org.bukkit.entity.WanderingTrader.class, m -> {
            m.setInvisible(true);
            m.setSilent(true);
            m.setInvulnerable(true);
            m.setPersistent(false);
            m.setRemoveWhenFarAway(false);
            m.setCanPickupItems(false);
            m.setDespawnDelay(0);
            m.setRecipes(List.of());
            m.setCustomNameVisible(false);
            m.addScoreboardTag("phuwmc_stalker");
            set(m, org.bukkit.attribute.Attribute.MOVEMENT_SPEED, StalkerBrain.attribute(stalker.speed()));
            set(m, org.bukkit.attribute.Attribute.FOLLOW_RANGE, 96.0);
            set(m, org.bukkit.attribute.Attribute.KNOCKBACK_RESISTANCE, 1.0);
        }));
        if (c.mob == null || !c.mob.isValid()) {
            return;
        }
        Bukkit.getMobGoals().removeAllGoals(c.mob); // it does only what the game tells it
        if (c.body != null && c.body.isValid()) {
            c.body.remove();
        }
        if (c.model != null) {
            c.model.close();
            c.model = null;
        }
        if (!stalker.model().isEmpty()) {
            c.model = StalkerModel.attach(c.mob, stalker.model(), minigames.plugin().getLogger());
        }
        if (c.model != null) {
            // Its own model rides the unseen mob: no suit of armour. It unfolds from a crouch as it appears.
            c.body = null;
            c.stride = 0.0;
            c.was = null;
            c.model.loop("idle");
            c.model.once("rise");
            c.busyUntil = System.currentTimeMillis() + 2200L;
            return;
        }
        c.body = own(() -> w.spawn(where, org.bukkit.entity.ArmorStand.class, a -> {
            a.setInvisible(true);
            a.setMarker(true);
            a.setGravity(false);
            a.setBasePlate(false);
            a.setArms(true);
            a.setSilent(true);
            a.setInvulnerable(true);
            a.setPersistent(false);
            a.addScoreboardTag("phuwmc_stalker_body");
            org.bukkit.inventory.EntityEquipment kit = a.getEquipment();
            kit.setHelmet(new ItemStack(Material.WITHER_SKELETON_SKULL));
            kit.setChestplate(dark(Material.LEATHER_CHESTPLATE));
            kit.setLeggings(dark(Material.LEATHER_LEGGINGS));
            kit.setBoots(dark(Material.LEATHER_BOOTS));
        }));
        c.stride = 0.0;
        c.was = null;
    }

    /** Every tick: the suit of armour is where the unseen mob is, its legs walking and its arms out when it hunts. */
    private void pose() {
        long now = System.currentTimeMillis();
        for (Chaser c : chasers) {
            if (c.mob == null || !c.mob.isValid() || (c.model == null && (c.body == null || !c.body.isValid()))) {
                continue;
            }
            Location at = c.mob.getLocation();
            at.setPitch(0f);
            double moved = c.was != null && c.was.getWorld() == at.getWorld() ? Math.hypot(at.getX() - c.was.getX(), at.getZ() - c.was.getZ()) : 0.0;
            c.was = at.clone();
            double before = c.stride;
            c.stride += moved * 2.6;
            // Each time a foot comes down: a heavy step, heard by everyone within 24 blocks.
            if (Math.floor(c.stride / Math.PI) != Math.floor(before / Math.PI) && now - c.steppedAt > 220L) {
                c.steppedAt = now;
                soundAt(at, "stalker-step", c.target != null ? 1.0f : 0.75f, 0.85f + random.nextFloat() * 0.2f);
            }
            c.moving = moved > 0.02;
            // With nobody in its sights it growls now and then, for whoever is near.
            if (c.target == null && now >= c.growlAt) {
                if (c.growlAt != 0L) {
                    soundAt(at, "stalker-growl", 0.8f, 0.9f + random.nextFloat() * 0.15f);
                }
                c.growlAt = now + 7000L + random.nextInt(8000);
            }
            if (c.model != null) {
                // Its legs are never still while it moves: a moving Stalker only plays the moving animations.
                if (now >= c.busyUntil) {
                    boolean searching = c.target == null && now - c.lostAt < 8000L;
                    c.model.loop(c.moving ? (c.target != null ? "run" : searching ? "walk_search" : "walk") : searching ? "search" : "idle");
                }
                continue;
            }
            double swing = moved > 0.005 ? Math.sin(c.stride) * 0.75 : 0.0;
            c.body.teleport(at);
            c.body.setLeftLegPose(new org.bukkit.util.EulerAngle(swing, 0, 0));
            c.body.setRightLegPose(new org.bukkit.util.EulerAngle(-swing, 0, 0));
            boolean striking = now < c.struckAt + 350L;
            double reach = striking ? -2.4 : c.target != null ? -1.45 : 0.0; // arms out in front while it hunts
            c.body.setLeftArmPose(new org.bukkit.util.EulerAngle(reach - swing * (c.target != null ? 0.12 : 0.6), 0, -0.08));
            c.body.setRightArmPose(new org.bukkit.util.EulerAngle(reach + swing * (c.target != null ? 0.12 : 0.6), 0, 0.08));
            c.body.setHeadPose(new org.bukkit.util.EulerAngle(c.target != null ? 0.18 : 0.0, 0, Math.sin(now / 900.0) * 0.06));
        }
    }

    /** Plays one of the model's event animations once, and holds off changing its loop until it is over. */
    private void act(Chaser c, String animation, long ms) {
        if (c.model != null) {
            c.model.once(animation);
            c.busyUntil = System.currentTimeMillis() + ms;
        }
    }

    private static void set(org.bukkit.entity.LivingEntity e, org.bukkit.attribute.Attribute attribute, double value) {
        org.bukkit.attribute.AttributeInstance a = e.getAttribute(attribute);
        if (a != null) {
            a.setBaseValue(value);
        }
    }

    private static ItemStack dark(Material m) {
        ItemStack i = new ItemStack(m);
        i.editMeta(org.bukkit.inventory.meta.LeatherArmorMeta.class, meta -> meta.setColor(org.bukkit.Color.fromRGB(0x15, 0x12, 0x12)));
        return i;
    }

    /** Four times a second: each Stalker decides who it is after, walks, and hits when it is close enough. */
    private void think() {
        if (state() != MatchState.RUNNING) {
            return;
        }
        long now = System.currentTimeMillis();
        List<Player> runners = alivePlayers();
        Map<UUID, Boolean> still = new HashMap<>();
        for (Player p : runners) {
            Location was = lastAt.put(p.getUniqueId(), p.getLocation());
            still.put(p.getUniqueId(), was != null && was.getWorld() == p.getWorld() && was.distanceSquared(p.getLocation()) < 0.01);
        }
        // (A copy: a hit that ends the match clears the Stalkers while this loop is still going.)
        for (Chaser c : new ArrayList<>(chasers)) {
            if (state() != MatchState.RUNNING) {
                return;
            }
            org.bukkit.entity.Mob mob = c.mob;
            if (mob == null || !mob.isValid()) {
                continue;
            }
            c.thoughts++;
            if (now < c.pausedUntil) {
                mob.getPathfinder().stopPathfinding();
                continue;
            }
            Location here = mob.getLocation();
            Player target = c.target == null ? null : Bukkit.getPlayer(c.target);
            if (target != null && (!isAlive(target.getUniqueId()) || target.getWorld() != here.getWorld())) {
                target = null;
            }
            boolean targetNoticed = false;
            Player other = null;
            double otherAt = Double.MAX_VALUE;
            Player glowing = null;
            for (Player p : runners) {
                if (p.getWorld() != here.getWorld()) {
                    continue;
                }
                double d = p.getLocation().distance(here);
                double hears = StalkerBrain.hearing(stalker, p.isSprinting(), p.isSneaking(), still.getOrDefault(p.getUniqueId(), false));
                boolean inView = d <= stalker.sees() && mob.hasLineOfSight(p);
                if (!StalkerBrain.notices(d, hears, stalker.sees(), inView)) {
                    if (p.hasPotionEffect(PotionEffectType.GLOWING) && (glowing == null
                            || d < glowing.getLocation().distance(here))) {
                        glowing = p;
                    }
                    continue;
                }
                if (p == target) {
                    targetNoticed = true;
                } else if (d < otherAt) {
                    otherAt = d;
                    other = p;
                }
            }
            if (targetNoticed) {
                c.noticedAt = now;
                c.seenAt = target.getLocation();
            }
            if (other != null && (target == null || StalkerBrain.switches(targetNoticed, now - c.noticedAt, stalker.givesUp(),
                    target.getLocation().distance(here), otherAt))) {
                target = other;
                c.target = other.getUniqueId();
                c.noticedAt = now;
                c.seenAt = other.getLocation();
                targetNoticed = true;
                sound(other, "stalker-spots-you", 0.9f, 1f);
                act(c, c.moving ? "run_spot" : "spot", c.moving ? 1200L : 1300L);
            } else if (target != null && !targetNoticed && now - c.noticedAt > stalker.givesUp() * 1000L) {
                sound(target, "stalker-gives-up", 0.7f, 1f);
                c.lostAt = now;
                target = null;
                c.target = null;
                c.goal = null;
            }
            if (target != null) {
                Location to = targetNoticed ? target.getLocation() : c.seenAt;
                if (targetNoticed && to.distanceSquared(here) <= 1.8 * 1.8 && Math.abs(to.getY() - here.getY()) < 2.0) {
                    strike(c, target, now);
                } else if (c.thoughts % 2 == 0 || !mob.getPathfinder().hasPath()) {
                    mob.getPathfinder().moveTo(to, 1.0);
                }
                c.goal = null;
                continue;
            }
            // Nobody to chase, but someone glows: it walks to where they are now, which they have left by then.
            if (glowing != null) {
                if (c.thoughts % 4 == 0) {
                    c.goal = glowing.getLocation();
                    c.goalSince = now;
                    mob.getPathfinder().moveTo(c.goal, 0.75);
                }
                continue;
            }
            // Nobody to chase: it walks from one place of the maze to another.
            if (c.goal == null || c.goal.getWorld() != here.getWorld() || c.goal.distanceSquared(here) < 4.0 || now - c.goalSince > 20_000L
                    || !mob.getPathfinder().hasPath() && c.thoughts % 8 == 0) {
                if (haunts.isEmpty()) {
                    continue;
                }
                c.goal = haunts.get(random.nextInt(haunts.size()));
                c.goalSince = now;
                mob.getPathfinder().moveTo(c.goal, 0.75);
            }
        }
    }

    /** The hit: a lot of health, a throw backwards, and then it stands still for a moment. */
    private void strike(Chaser c, Player p, long now) {
        org.bukkit.entity.Mob mob = c.mob;
        c.pausedUntil = now + stalker.pause() * 1000L;
        mob.getPathfinder().stopPathfinding();
        mob.lookAt(p);
        c.struckAt = now;
        if (c.model != null) {
            // The swipe, then it hunches over where the Runner was until it moves on.
            act(c, c.moving ? "run_attack" : "attack", 700L);
            if (stalker.pause() > 0) {
                Bukkit.getScheduler().runTaskLater(minigames.plugin(), () -> {
                    if (c.model != null && c.mob != null && c.mob.isValid() && state() == MatchState.RUNNING) {
                        act(c, "gloat", Math.min(2000L, stalker.pause() * 1000L));
                    }
                }, 14L);
            }
        }
        Location at = p.getLocation();
        // Not as a mob's attack: a Peaceful world takes all the damage out of those.
        struck = p.getUniqueId();
        try {
            p.damage(stalker.damage());
        } finally {
            struck = null;
        }
        for (Player o : online()) {
            if (o.getWorld() == at.getWorld() && o.getLocation().distanceSquared(at) <= 24 * 24) {
                String s = stalker.sound("stalker-hits");
                if (!s.isEmpty()) {
                    o.playSound(at, s.contains(":") ? s : "minecraft:" + s, org.bukkit.SoundCategory.HOSTILE, 1f, 0.9f);
                }
            }
        }
        if (isAlive(p.getUniqueId()) && p.isOnline()) {
            org.bukkit.util.Vector away = at.toVector().subtract(mob.getLocation().toVector()).setY(0);
            if (away.lengthSquared() < 1.0E-4) {
                away = mob.getLocation().getDirection().setY(0);
            }
            if (away.lengthSquared() > 1.0E-4) {
                p.setVelocity(away.normalize().multiply(0.9).setY(0.38));
            }
        }
    }

    Set<UUID> hunters() {
        return hunters;
    }

    Set<Block> gold() {
        return gold;
    }
}
