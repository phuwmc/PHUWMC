package com.phuwmc.core.minigames.hunters;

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
import org.bukkit.Sound;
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
        return "Runners: find the gold blocks in the maze. Hunter: catch every Runner first.";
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
        if (hunters.isEmpty()) {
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
        needed = Math.min(settings.goldNeeded(), places.size());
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
        for (Player p : alivePlayers()) {
            boolean h = hunter(p.getUniqueId());
            minigames.plugin().messages().send(p, h ? "minigames.hunters.you-hunter" : "minigames.hunters.you-runner",
                    Placeholder.unparsed("gold", String.valueOf(needed)), Placeholder.unparsed("seconds", String.valueOf(settings.headStart())));
            title(p, h ? "<red><bold>HUNTER" : "<green><bold>RUNNER", h ? "<gray>Catch every Runner" : "<gray>Find " + needed + " gold blocks", 60);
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
        // ">=" and a flag: a busy server can skip a second, and the Hunter must still be let go.
        if (!released && t >= settings.headStart() && settings.headStart() > 0) {
            released = true;
            for (Player p : alivePlayers()) {
                if (hunter(p.getUniqueId())) {
                    release(p);
                }
            }
            tell("minigames.hunters.released");
            for (Player p : online()) {
                p.playSound(p.getLocation(), Sound.EVENT_RAID_HORN, 0.8f, 1f);
            }
        }
        // Creepy sounds for Runners near a Hunter, once the Hunters are let go (hunters.yml creepy-sounds).
        if (released || settings.headStart() <= 0) {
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
            p.sendActionBar(Text.parse("<gold>Gold <white>" + collected + "/" + needed + "</white> <dark_gray>·</dark_gray> <gray>next glow in <white>"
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
        for (Block b : new ArrayList<>(gold)) {
            if (b.getWorld().equals(to.getWorld()) && b.getLocation().add(0.5, 0.5, 0.5).distanceSquared(to) <= 2.6) {
                collect(p, b);
            }
        }
    }

    private void collect(Player p, Block b) {
        if (hunter(p.getUniqueId()) || !isAlive(p.getUniqueId()) || state() != MatchState.RUNNING || !gold.remove(b)) {
            return;
        }
        // A found gold block turns into the cover block (stone), like the places that never had gold.
        b.setType(settings.cover(), false);
        collected++;
        found.merge(p.getUniqueId(), 1, Integer::sum);
        tell("minigames.hunters.found", Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("found", String.valueOf(collected)),
                Placeholder.unparsed("needed", String.valueOf(needed)));
        for (Player o : online()) {
            o.playSound(o.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, hunter(o.getUniqueId()) ? 0.6f : 1.4f);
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
        UUID h = alive().stream().filter(this::hunter).findFirst().orElse(null);
        finish(h);
    }

    /** Nano Games bets: the Runners or the Hunters. */
    @Override
    public String betWinner() {
        return runnersWon ? "runners" : winner() != null ? "hunters" : null;
    }

    @Override
    public boolean won(UUID id) {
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
        return runnersWon || hunters.size() > 1;
    }

    @Override
    public long bonusCoins(UUID id) {
        return found.getOrDefault(id, 0) * settings.goldCoins();
    }

    @Override
    protected void cleanup() {
        for (Player p : online()) {
            p.removePotionEffect(PotionEffectType.GLOWING);
            p.removePotionEffect(PotionEffectType.SPEED);
            p.removePotionEffect(PotionEffectType.BLINDNESS);
        }
    }

    @Override
    protected void announce() {
        tell(runnersWon ? "minigames.hunters.runners-win" : "minigames.hunters.hunter-wins",
                Placeholder.unparsed("found", String.valueOf(collected)), Placeholder.unparsed("needed", String.valueOf(needed)));
        for (Player p : online()) {
            boolean won = won(p.getUniqueId());
            title(p, won ? "<gold><bold>VICTORY" : "<red><bold>GAME OVER", runnersWon ? "<green>The Runners win" : "<red>The Hunter wins", 60);
            p.playSound(p.getLocation(), won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1f);
        }
    }

    Set<UUID> hunters() {
        return hunters;
    }

    Set<Block> gold() {
        return gold;
    }
}
