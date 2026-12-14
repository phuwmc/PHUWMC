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

    @Override
    protected void setup() {
        List<UUID> ids = new ArrayList<>(alive());
        Collections.shuffle(ids, random);
        int count = Math.max(1, Math.min(ids.size() - 1, ids.size() / settings.playersPerHunter()));
        hunters.addAll(ids.subList(0, Math.max(1, count)));
        // This match's gold: so many of the gold points, picked at random; the others are cleared.
        List<Pos> points = new ArrayList<>(new TreeMap<>(arena.points("gold")).values());
        Collections.shuffle(points, random);
        needed = Math.min(settings.goldNeeded(), points.size());
        for (int i = 0; i < points.size(); i++) {
            Location l = points.get(i).location();
            if (l == null) {
                continue;
            }
            Block b = l.getBlock();
            if (i < needed) {
                b.setType(Material.GOLD_BLOCK, false);
                gold.add(b);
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
        if (t == settings.headStart() && settings.headStart() > 0) {
            for (Player p : alivePlayers()) {
                if (hunter(p.getUniqueId())) {
                    release(p);
                }
            }
            tell("minigames.hunters.released");
            for (Player p : online()) {
                p.playSound(p.getLocation(), Sound.ENTITY_WOLF_HOWL, 0.8f, 1f);
            }
        }
        // Every so often the Runners glow for a moment, so the Hunter knows where they are.
        if (t > settings.headStart() && (t - settings.headStart()) % settings.revealEvery() == 0) {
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
        b.setType(Material.AIR, false);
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
        if (attacker != null && hunter(attacker.getUniqueId()) && event instanceof EntityDamageByEntityEvent by && by.getDamager() == attacker) {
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
        }
    }

    /** The time is up and the gold wasn't all found: the Hunter wins. */
    @Override
    protected void timeUp() {
        UUID h = alive().stream().filter(this::hunter).findFirst().orElse(null);
        finish(h);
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
