package com.phuwmc.core.minigames.pillars;

import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.MatchState;
import com.phuwmc.core.minigames.framework.Pos;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** One match of Pillars of Fortune: cages, the start, the item timer, and the announcements. */
public final class PillarsMatch extends Match {

    private final PillarsGame pillars;
    private final PillarsGame.Settings settings;
    /** Each cage block placed, and what it was made of (players' cages can differ: cosmetics). */
    private final java.util.Map<Block, Material> cageBlocks = new java.util.LinkedHashMap<>();
    private int countdown;
    private int nextLoot;
    private int rounds;

    PillarsMatch(MinigamesModule minigames, PillarsGame game, Arena arena) {
        super(minigames, game, arena);
        this.pillars = game;
        this.settings = game.settings();
    }

    /** Seconds until the next item, for the scoreboard. */
    public int nextLoot() {
        return nextLoot;
    }

    public int rounds() {
        return rounds;
    }

    public int countdown() {
        return countdown;
    }

    @Override
    public String value(String key, Player viewer) {
        return switch (key) {
            case "next_item" -> state() == MatchState.RUNNING ? nextLoot + "s" : "-";
            case "countdown" -> state() == MatchState.STARTING ? String.valueOf(Math.max(0, countdown)) : "";
            case "round" -> String.valueOf(rounds);
            case "event" -> "None";
            default -> null;
        };
    }

    @Override
    public Location startPlace(UUID id) {
        Integer place = places().get(id);
        Pos pillar = place == null ? null : arena.points("pillar").get(place);
        return pillar == null ? null : pillar.location();
    }

    @Override
    protected void prepare(Player p, int place) {
        Pos pillar = arena.points("pillar").get(place);
        Pos cage = arena.points("cage").getOrDefault(place, pillar);
        Location at = cage.location();
        var cosmetics = minigames.plugin().cosmetics();
        buildCage(at, cosmetics == null ? settings.cage() : cosmetics.cage(p.getUniqueId(), settings.cage()));
        minigames.move(p, at);
    }

    /** A hollow box around the standing spot, only where there is air, so the map itself is never replaced. */
    private void buildCage(Location feet, Material material) {
        World w = feet.getWorld();
        int x = feet.getBlockX(), y = feet.getBlockY(), z = feet.getBlockZ();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -1; dy <= 3; dy++) {
                    boolean shell = dy == -1 || dy == 3 || dx != 0 || dz != 0;
                    if (!shell) {
                        continue;
                    }
                    Block b = w.getBlockAt(x + dx, y + dy, z + dz);
                    if (b.getType().isAir() && arena.contains(w.getName(), b.getX(), b.getY(), b.getZ())) {
                        b.setType(material, false);
                        cageBlocks.put(b, material);
                    }
                }
            }
        }
    }

    private void openCages() {
        for (var e : cageBlocks.entrySet()) {
            if (e.getKey().getType() == e.getValue()) {
                e.getKey().setType(Material.AIR, false);
            }
        }
        cageBlocks.clear();
    }

    @Override
    protected void prepared() {
        countdown = settings.startCountdown();
        tell("minigames.pillars.starting", Placeholder.unparsed("seconds", String.valueOf(countdown)),
                Placeholder.unparsed("arena", arena.name()), Placeholder.unparsed("players", String.valueOf(alive().size())));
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
            if (countdown <= 5 || countdown % 10 == 0) {
                for (Player p : online()) {
                    title(p, "<yellow>" + countdown, "<gray>Get ready", 22);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
                }
            }
            return;
        }
        if (seconds() - settings.startCountdown() >= settings.maxMinutes() * 60) {
            tell("minigames.pillars.time-up");
            finish(null);
            return;
        }
        if (--nextLoot <= 0) {
            nextLoot = settings.lootInterval();
            rounds++;
            for (Player p : alivePlayers()) {
                give(p);
            }
        }
    }

    @Override
    protected void started() {
        openCages();
        nextLoot = settings.lootInterval();
        for (Player p : alivePlayers()) {
            if (settings.startEffect() != null && settings.startEffectSeconds() > 0) {
                p.addPotionEffect(new PotionEffect(settings.startEffect(), settings.startEffectSeconds() * 20,
                        settings.startEffectLevel() - 1, true, false, true));
            }
            p.setGameMode(org.bukkit.GameMode.SURVIVAL);
            title(p, "<green><bold>GO!", "<gray>A random item every " + settings.lootInterval() + " seconds", 30);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        }
        tell("minigames.pillars.started", Placeholder.unparsed("seconds", String.valueOf(settings.lootInterval())));
    }

    /** One random item for one player. A full inventory drops it at their feet: it is never lost. */
    private void give(Player p) {
        LootTable.Roll roll = settings.loot().roll(ThreadLocalRandom.current());
        if (roll == null) {
            return;
        }
        Material m;
        if (roll.item().equals("ANY")) {
            if (settings.anything().isEmpty()) {
                return;
            }
            m = settings.anything().get(ThreadLocalRandom.current().nextInt(settings.anything().size()));
        } else {
            m = Material.matchMaterial(roll.item());
        }
        if (m == null) {
            return;
        }
        int amount = roll.item().equals("ANY") ? Math.min(roll.amount(), m.getMaxStackSize()) : roll.amount();
        while (amount > 0) {
            int n = Math.min(amount, m.getMaxStackSize());
            amount -= n;
            Map<Integer, ItemStack> left = p.getInventory().addItem(ItemStack.of(m, n));
            for (ItemStack rest : left.values()) {
                p.getWorld().dropItem(p.getLocation(), rest);
                minigames.plugin().messages().send(p, "minigames.pillars.inventory-full");
            }
        }
        p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.6f, 1.4f);
    }

    /** Left in their cage and back after the start: they play like everyone else. */
    @Override
    protected void returned(Player p) {
        if (state() == MatchState.RUNNING) {
            p.setGameMode(org.bukkit.GameMode.SURVIVAL);
        }
    }

    /** A late player gets a pillar nobody has. */
    @Override
    protected int latePlace(Player p) {
        return freePoint("pillar");
    }

    /** The cage built for them opens at once, and they get what everyone got at the start. */
    @Override
    protected void joinedRunning(Player p) {
        openCages();
        if (settings.startEffect() != null && settings.startEffectSeconds() > 0) {
            p.addPotionEffect(new PotionEffect(settings.startEffect(), settings.startEffectSeconds() * 20,
                    settings.startEffectLevel() - 1, true, false, true));
        }
        p.setGameMode(org.bukkit.GameMode.SURVIVAL);
        title(p, "<green><bold>GO!", "<gray>A random item every " + settings.lootInterval() + " seconds", 30);
    }

    @Override
    protected void out(Player p, Player killer, String reason) {
        String key = killer != null ? "minigames.pillars.out-killed" : reason.equals("void") ? "minigames.pillars.out-void"
                : reason.equals("left") ? "minigames.pillars.out-left" : "minigames.pillars.out";
        tell(key, Placeholder.unparsed("player", p.getName()),
                Placeholder.unparsed("killer", killer == null ? "" : killer.getName()),
                Placeholder.unparsed("left", String.valueOf(alive().size())));
        if (p.isOnline() && !reason.equals("left")) {
            minigames.plugin().messages().send(p, "minigames.pillars.you-are-out");
            title(p, "<red><bold>ELIMINATED", "<gray>You can watch, or /leave", 50);
        }
    }

    @Override
    protected void ended() {
        openCages();
        UUID w = winner();
        Component name = w == null ? Component.text("nobody") : nameOf(w);
        tell(w == null ? "minigames.pillars.draw" : "minigames.pillars.winner", Placeholder.component("player", name),
                Placeholder.unparsed("kills", String.valueOf(w == null ? 0 : kills(w))),
                Placeholder.unparsed("arena", arena.name()));
        for (Player p : online()) {
            boolean won = p.getUniqueId().equals(w);
            title(p, won ? "<gold><bold>VICTORY!" : "<red><bold>GAME OVER", w == null ? "<gray>Nobody won"
                    : "<gray>Winner: <white>" + names().get(w), 70);
            p.playSound(p.getLocation(), won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_WITHER_DEATH, 0.7f, 1f);
        }
    }

    public PillarsGame pillars() {
        return pillars;
    }
}
