package com.phuwmc.core.minigames.ladder;

import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.SimpleMatch;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** One match of King of the Ladder: the climb, the snowballs and the bell. */
public final class LadderMatch extends SimpleMatch {

    private final LadderGame.Settings settings;
    /** The bell block at the top: the bell nearest the "bell" point. */
    private final Block bell;

    LadderMatch(MinigamesModule minigames, LadderGame game, Arena arena) {
        super(minigames, game, arena);
        this.settings = game.settings();
        Pos point = arena.points("bell").values().iterator().next();
        Location l = point.location();
        Block found = null;
        if (l != null) {
            double best = Double.MAX_VALUE;
            for (int dx = -3; dx <= 3; dx++) {
                for (int dy = -3; dy <= 3; dy++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        Block b = l.getBlock().getRelative(dx, dy, dz);
                        double d = dx * dx + dy * dy + dz * dz;
                        if (b.getType() == Material.BELL && d < best) {
                            best = d;
                            found = b;
                        }
                    }
                }
            }
        }
        this.bell = found;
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
        return "Climb the ladder and ring the bell at the top. 3 snowballs to knock the others off.";
    }

    @Override
    protected void setup() {
        if (bell == null) {
            minigames.plugin().getLogger().warning("[King of the Ladder] There is no bell within 3 blocks of the bell point of "
                    + arena.name() + ": nobody can win by ringing it. Put a bell there and /minigames save " + arena.name() + ".");
        }
    }

    @Override
    protected void equip(Player p) {
        if (settings.snowballs() > 0) {
            p.getInventory().setItem(0, new ItemStack(Material.SNOWBALL, settings.snowballs()));
        }
    }

    @Override
    public String value(String key, Player viewer) {
        if (key.equals("height") && viewer != null && bell != null) {
            return String.valueOf(Math.max(0, bell.getY() - viewer.getLocation().getBlockY()));
        }
        return super.value(key, viewer);
    }

    /** Ringing the bell: a click on it, from close by. The first one wins, once. */
    @Override
    public boolean clicked(Player p, Block block, boolean left) {
        if (bell == null || !block.equals(bell)) {
            return false;
        }
        if (state() != MatchState.RUNNING || !isAlive(p.getUniqueId())) {
            return true;
        }
        Location eye = p.getEyeLocation();
        if (!eye.getWorld().equals(block.getWorld()) || eye.distance(block.getLocation().add(0.5, 0.5, 0.5)) > settings.reach()) {
            return true; // too far away: no ringing it from below
        }
        block.getWorld().playSound(block.getLocation(), Sound.BLOCK_BELL_USE, 2f, 1f);
        finish(p.getUniqueId());
        return true;
    }

    /** Snowballs and punches push; falls, lava and fire hurt if ladder.yml says so; nothing else does. */
    @Override
    public void damaged(Player victim, Player attacker, EntityDamageEvent event) {
        if (event.getDamageSource().getDamageType() == org.bukkit.damage.DamageType.THROWN
                || event instanceof org.bukkit.event.entity.EntityDamageByEntityEvent by && by.getDamager() instanceof org.bukkit.entity.Snowball) {
            event.setDamage(0.0);
            return;
        }
        switch (event.getCause()) {
            case VOID -> { }
            case FALL -> {
                if (!settings.fallDamage()) {
                    event.setCancelled(true);
                }
            }
            case LAVA, FIRE, FIRE_TICK, HOT_FLOOR -> {
                if (!settings.fireDamage()) {
                    event.setCancelled(true);
                    victim.setFireTicks(0);
                }
            }
            case PROJECTILE -> event.setDamage(0.0);
            case ENTITY_ATTACK, ENTITY_SWEEP_ATTACK -> {
                if (!settings.pvp() || attacker == null) {
                    event.setCancelled(true);
                }
            }
            default -> event.setCancelled(true);
        }
    }

    /** Snowballs aren't picked up again. */
    @Override
    public boolean pickingUp(Player p, org.bukkit.entity.Item item) {
        return false;
    }

    /** Time is up: whoever is highest wins. */
    @Override
    protected void timeUp() {
        List<Player> up = new ArrayList<>(alivePlayers());
        up.sort(Comparator.comparingDouble((Player p) -> p.getLocation().getY()).reversed());
        finish(up.isEmpty() ? null : up.get(0).getUniqueId());
    }

    /**
     * The winner, then everyone still climbing by how high they got (each their own place), then
     * whoever fell, the last one to fall first.
     */
    @Override
    public List<List<UUID>> standings() {
        List<List<UUID>> out = new ArrayList<>();
        UUID w = winner();
        if (w != null && !left(w)) {
            out.add(List.of(w));
        }
        List<Player> up = new ArrayList<>(alivePlayers());
        up.removeIf(p -> p.getUniqueId().equals(w));
        up.sort(Comparator.comparingDouble((Player p) -> p.getLocation().getY()).reversed());
        for (Player p : up) {
            out.add(List.of(p.getUniqueId()));
        }
        List<UUID> gone = eliminatedInOrder();
        for (int i = gone.size() - 1; i >= 0; i--) {
            if (!left(gone.get(i)) && !gone.get(i).equals(w)) {
                out.add(List.of(gone.get(i)));
            }
        }
        return out;
    }

    @Override
    protected void announce() {
        UUID w = winner();
        if (w != null) {
            tell("minigames.ladder.rang", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("player", names().getOrDefault(w, "?")));
        }
        super.announce();
    }
}
