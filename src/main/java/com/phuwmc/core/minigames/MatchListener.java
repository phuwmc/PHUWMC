package com.phuwmc.core.minigames;

import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.MatchState;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Locale;

/**
 * The rules every minigame shares, enforced on the server: nobody in a waiting lobby can be
 * hurt or build; in a match you can only build and fight while it is running and only inside
 * the arena's box; a fatal hit or a fall out of the arena makes you a spectator instead of
 * killing you (no death screen, no dropped items, no death message); other commands are off
 * while you play.
 */
final class MatchListener implements Listener {

    private final MinigamesModule m;
    private final Runtime rt;

    MatchListener(MinigamesModule m, Runtime rt) {
        this.m = m;
        this.rt = rt;
    }

    private Match matchAt(Location l) {
        for (Match match : rt.matches()) {
            Arena a = match.arena();
            if (a.contains(l.getWorld().getName(), l.getX(), l.getY(), l.getZ())) {
                return match;
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) {
            return;
        }
        if (rt.lobbyOf(p.getUniqueId()) != null) {
            event.setCancelled(true);
            if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
                Runtime.Lobby lobby = rt.lobbyOf(p.getUniqueId());
                var waiting = m.waitingPlace(lobby.game);
                Location to = waiting == null ? null : waiting.location();
                m.move(p, to != null ? to : m.hubFor(p));
            }
            return;
        }
        Match match = rt.matchOf(p.getUniqueId());
        if (match == null) {
            return;
        }
        if (!match.isAlive(p.getUniqueId()) || !match.canBeHurt()) {
            event.setCancelled(true);
            if (event.getCause() == EntityDamageEvent.DamageCause.VOID && match.state() == MatchState.STARTING) {
                // Fell out before the start (a broken cage): back to their place.
                Location place = match.startPlace(p.getUniqueId());
                if (place != null) {
                    m.move(p, place);
                }
            }
            return;
        }
        if (match.harmless() && event.getCause() != EntityDamageEvent.DamageCause.VOID) {
            // Only a punch from another living player of this match counts, and it takes no health.
            if (event instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Player puncher && puncher != p
                    && rt.matchOf(puncher.getUniqueId()) == match && match.isAlive(puncher.getUniqueId())
                    && puncher.getInventory().getItemInMainHand().getType().isAir()) {
                event.setDamage(0.0);
                rt.hit(p, puncher);
                match.hit(p, puncher);
            } else {
                event.setCancelled(true);
            }
            return;
        }
        Player attacker = null;
        if (event instanceof EntityDamageByEntityEvent by) {
            Entity d = by.getDamager();
            if (d instanceof Player dp) {
                attacker = dp;
            } else if (d instanceof Projectile proj && proj.getShooter() instanceof Player sp) {
                attacker = sp;
            } else if (d instanceof org.bukkit.entity.TNTPrimed tnt && tnt.getSource() instanceof Player tp) {
                attacker = tp;
            }
            if (attacker != null) {
                Match theirs = rt.matchOf(attacker.getUniqueId());
                if (theirs != match || !match.isAlive(attacker.getUniqueId())) {
                    event.setCancelled(true); // spectators and outsiders can't hurt players
                    return;
                }
                if (attacker != p && !match.mayHurt(p, attacker)) {
                    event.setCancelled(true); // team mates
                    return;
                }
                if (attacker != p) {
                    rt.hit(p, attacker);
                    match.hit(p, attacker);
                }
            }
        }
        seen = event;
        match.damaged(p, attacker, event);
        if (event.isCancelled()) {
            return;
        }
        // Every game's longest bow hit (the server-wide leaderboard): how far apart they were.
        if (attacker != null && attacker != p && event instanceof EntityDamageByEntityEvent by
                && by.getDamager() instanceof org.bukkit.entity.AbstractArrow && attacker.getWorld().equals(p.getWorld())) {
            match.bowHit(attacker.getUniqueId(), attacker.getLocation().distance(p.getLocation()));
        }
        boolean fatal = event.getCause() == EntityDamageEvent.DamageCause.VOID
                || event.getFinalDamage() >= p.getHealth() + p.getAbsorptionAmount()
                && p.getInventory().getItemInMainHand().getType() != org.bukkit.Material.TOTEM_OF_UNDYING
                && p.getInventory().getItemInOffHand().getType() != org.bukkit.Material.TOTEM_OF_UNDYING;
        if (fatal) {
            event.setCancelled(true);
            Player killer = attacker != null && attacker != p ? attacker : rt.lastAttacker(p);
            String reason = event.getCause() == EntityDamageEvent.DamageCause.VOID ? "void" : "killed";
            if (!match.died(p, killer, reason)) {
                match.eliminate(p, killer, reason);
            }
        }
    }

    /** The damage event the game itself has looked at (so a cancelled one it never saw is another plugin's doing). */
    private Object seen;
    private long warnedCancel;

    /**
     * Another plugin stopped one player of a match hurting another before the game saw it (a WorldGuard
     * region with pvp deny, a protection plugin): said in the console, at most once every 10 seconds.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamageCancelledElsewhere(EntityDamageByEntityEvent event) {
        if (!event.isCancelled() || seen == event || !(event.getEntity() instanceof Player victim)) {
            seen = null;
            return;
        }
        Entity d = event.getDamager();
        Player attacker = d instanceof Player dp ? dp : d instanceof Projectile proj && proj.getShooter() instanceof Player sp ? sp : null;
        Match match = rt.matchOf(victim.getUniqueId());
        if (attacker == null || attacker == victim || match == null || rt.matchOf(attacker.getUniqueId()) != match
                || !match.isAlive(victim.getUniqueId()) || !match.isAlive(attacker.getUniqueId()) || !match.canBeHurt()
                || match.harmless() || !match.mayHurt(victim, attacker)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - warnedCancel > 10_000) {
            warnedCancel = now;
            m.plugin().getLogger().warning("[Minigames] " + attacker.getName() + " hit " + victim.getName() + " in " + match.arena().name()
                    + " but another plugin cancelled the damage before PHUWMC saw it (a WorldGuard region with pvp deny?)."
                    + " Players can't hurt each other there until that is changed.");
        }
    }

    /** Leaving the arena's box (sideways or below) while alive is a fall into the void. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        Location from = event.getFrom();
        if (to.getBlockX() == from.getBlockX() && to.getBlockY() == from.getBlockY() && to.getBlockZ() == from.getBlockZ()) {
            return;
        }
        Player p = event.getPlayer();
        Match match = rt.matchOf(p.getUniqueId());
        if (match == null || !match.isAlive(p.getUniqueId())) {
            return;
        }
        Arena a = match.arena();
        if (to.getWorld() == null || !to.getWorld().getName().equals(a.world())) {
            return; // not in the arena's world (still on the way there): its box means nothing here
        }
        boolean below = to.getY() < a.minY();
        boolean outside = to.getX() < a.minX() || to.getX() >= a.maxX() + 1 || to.getZ() < a.minZ() || to.getZ() >= a.maxZ() + 1;
        if (!below && !outside) {
            if (match.state() == MatchState.RUNNING) {
                match.moved(p, to);
            }
            return;
        }
        if (match.state() == MatchState.RUNNING && !match.eliminatesOutside()) {
            match.strayed(p);
        } else if (match.state() == MatchState.RUNNING) {
            Player killer = rt.lastAttacker(p);
            if (!match.died(p, killer, "void")) {
                match.eliminate(p, killer, "void");
            }
        } else if (match.state() == MatchState.STARTING) {
            Location place = match.startPlace(p.getUniqueId());
            if (place != null) {
                m.move(p, place);
            }
        }
    }

    private boolean mayBuild(Player p, Block b) {
        if (rt.lobbyOf(p.getUniqueId()) != null) {
            return false;
        }
        Match match = rt.matchOf(p.getUniqueId());
        if (match == null) {
            // Someone who isn't playing can't touch an arena while a match uses it (admins setting up can, when it is free).
            return matchAt(b.getLocation()) == null;
        }
        return match.isAlive(p.getUniqueId()) && match.canBuild()
                && match.arena().contains(b.getWorld().getName(), b.getX(), b.getY(), b.getZ()) && match.mayBuild(p, b);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(org.bukkit.event.entity.EntityShootBowEvent event) {
        if (event.getEntity() instanceof Player p) {
            Match match = rt.matchOf(p.getUniqueId());
            if (match != null && match.isAlive(p.getUniqueId()) && match.state() == MatchState.RUNNING) {
                match.shot(p, event);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onProjectileHit(org.bukkit.event.entity.ProjectileHitEvent event) {
        if (event.getEntity().getShooter() instanceof Player p) {
            Match match = rt.matchOf(p.getUniqueId());
            if (match != null && match.isAlive(p.getUniqueId()) && match.state() == MatchState.RUNNING) {
                match.projectileHit(p, event);
            }
        }
    }

    /** Armour stands, boats, minecarts, end crystals: placed like blocks. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(org.bukkit.event.entity.EntityPlaceEvent event) {
        if (event.getPlayer() != null && (!mayBuild(event.getPlayer(), event.getBlock()) || !mayPlaceEntity(event.getPlayer(), event.getBlock()))) {
            event.setCancelled(true);
        }
    }

    private boolean mayPlaceEntity(Player p, Block at) {
        Match match = rt.matchOf(p.getUniqueId());
        return match == null || match.mayPlaceEntity(p, at);
    }

    /** Paintings and item frames. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHang(org.bukkit.event.hanging.HangingPlaceEvent event) {
        Block at = event.getEntity().getLocation().getBlock();
        if (event.getPlayer() != null && (!mayBuild(event.getPlayer(), at) || !mayPlaceEntity(event.getPlayer(), at))) {
            event.setCancelled(true);
        }
    }

    /** Vote items and other things a game puts in the hotbar; items a game doesn't allow. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(org.bukkit.event.player.PlayerInteractEvent event) {
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND && event.getHand() != org.bukkit.inventory.EquipmentSlot.OFF_HAND) {
            return;
        }
        Player p = event.getPlayer();
        Match match = rt.matchOf(p.getUniqueId());
        if (match == null || !match.isAlive(p.getUniqueId())) {
            return;
        }
        boolean right = event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                || event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK;
        if (!right && event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND && match.state() == MatchState.RUNNING) {
            match.swung(p); // a left click is a swing too (in case the swing itself isn't reported)
        }
        // A click on a block the game cares about (Capture the Wool: the wool at its base).
        if (event.getClickedBlock() != null && event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND
                && match.state() == MatchState.RUNNING && (event.getAction() == org.bukkit.event.block.Action.LEFT_CLICK_BLOCK
                || event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK)
                && match.clicked(p, event.getClickedBlock(), !right)) {
            event.setCancelled(true);
            return;
        }
        if (right && event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND && match.use(p, p.getInventory().getHeldItemSlot())) {
            event.setCancelled(true);
            return;
        }
        if (event.getItem() != null && !match.mayUse(p, event.getItem().getType())) {
            event.setCancelled(true);
        }
    }

    /** Chests, ender chests and the like stay shut in a game that keeps its items in. PHUWMC's own menus still open. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOpen(org.bukkit.event.inventory.InventoryOpenEvent event) {
        Match match = rt.matchOf(event.getPlayer().getUniqueId());
        if (match == null || match.allowsItemsOut() || event.getInventory().getHolder(false) instanceof com.phuwmc.core.core.gui.Menu
                || event.getInventory().getHolder(false) instanceof BetMenu.Holder) {
            return;
        }
        switch (event.getInventory().getType()) {
            case PLAYER, CREATIVE, CRAFTING -> { }
            case WORKBENCH -> {
                if (!match.allowsCrafting()) {
                    event.setCancelled(true);
                }
            }
            default -> event.setCancelled(true);
        }
    }

    /** A game's own marked item (Capture the Wool's carried wool) stays put: no moving it, no crafting with it. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLockedClick(org.bukkit.event.inventory.InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) {
            return;
        }
        Match match = rt.matchOf(p.getUniqueId());
        if (match == null) {
            return;
        }
        boolean locked = match.locked(event.getCurrentItem()) || match.locked(event.getCursor())
                || event.getHotbarButton() >= 0 && match.locked(p.getInventory().getItem(event.getHotbarButton()))
                || event.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND && match.locked(p.getInventory().getItemInOffHand());
        if (locked) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLockedDrag(org.bukkit.event.inventory.InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player p) {
            Match match = rt.matchOf(p.getUniqueId());
            if (match != null && match.locked(event.getOldCursor())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(org.bukkit.event.entity.CreatureSpawnEvent event) {
        if (event.getEntity() instanceof org.bukkit.entity.ArmorStand) {
            return;
        }
        Match match = matchAt(event.getLocation());
        if (match != null && !match.wild() && !match.spawningOwn()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpread(org.bukkit.event.block.BlockSpreadEvent event) {
        Match match = matchAt(event.getBlock().getLocation());
        boolean isFire = event.getSource().getType() == org.bukkit.Material.FIRE;
        if (match != null && (isFire && (!match.fire() || !match.mayBurn(event.getBlock()))
                || !match.mayFlow(event.getSource(), event.getBlock()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(org.bukkit.event.block.BlockBurnEvent event) {
        Match match = matchAt(event.getBlock().getLocation());
        if (match != null && (!match.fire() || !match.mayBurn(event.getBlock()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(org.bukkit.event.block.BlockIgniteEvent event) {
        Match match = matchAt(event.getBlock().getLocation());
        if (match != null && (!match.fire() || !match.mayBurn(event.getBlock()))) {
            event.setCancelled(true);
        }
    }

    /** A piston moves blocks only where water could flow: not across a plot's edge, not out of the arena. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonOut(org.bukkit.event.block.BlockPistonExtendEvent event) {
        piston(event, event.getBlocks(), event.getDirection());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonIn(org.bukkit.event.block.BlockPistonRetractEvent event) {
        piston(event, event.getBlocks(), event.getDirection());
    }

    private void piston(org.bukkit.event.block.BlockPistonEvent event, java.util.List<Block> moved, org.bukkit.block.BlockFace way) {
        Match match = matchAt(event.getBlock().getLocation());
        if (match == null) {
            return;
        }
        Arena a = match.arena();
        Block head = event.getBlock().getRelative(event.getDirection());
        java.util.List<Block> ends = new java.util.ArrayList<>(java.util.List.of(head));
        for (Block b : moved) {
            ends.add(b);
            ends.add(b.getRelative(way));
        }
        for (Block b : ends) {
            if (!a.contains(b.getWorld().getName(), b.getX(), b.getY(), b.getZ()) || !match.mayFlow(event.getBlock(), b)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEat(org.bukkit.event.player.PlayerItemConsumeEvent event) {
        Player p = event.getPlayer();
        Match match = rt.matchOf(p.getUniqueId());
        if (match != null && match.state() == MatchState.RUNNING && match.isAlive(p.getUniqueId())) {
            match.ate(p, event.getItem());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!mayBuild(event.getPlayer(), event.getBlock())) {
            event.setCancelled(true);
            return;
        }
        Match match = rt.matchOf(event.getPlayer().getUniqueId());
        if (match != null && !match.placing(event.getPlayer(), event.getBlock(), event.getItemInHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (!mayBuild(event.getPlayer(), event.getBlock())) {
            event.setCancelled(true);
            return;
        }
        Match match = rt.matchOf(event.getPlayer().getUniqueId());
        if (match != null && !match.breaking(event.getPlayer(), event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        if (!mayBuild(event.getPlayer(), event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** Water and lava stop at the edge of the arena's box. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        Match match = matchAt(event.getBlock().getLocation());
        if (match != null) {
            Block to = event.getToBlock();
            if (!match.arena().contains(to.getWorld().getName(), to.getX(), to.getY(), to.getZ()) || !match.mayFlow(event.getBlock(), to)) {
                event.setCancelled(true);
            }
        }
    }

    /** Explosions only break blocks inside the arena they happen in. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        Match match = matchAt(event.getLocation());
        if (match != null) {
            Arena a = match.arena();
            event.blockList().removeIf(b -> !match.explosions() || !a.contains(b.getWorld().getName(), b.getX(), b.getY(), b.getZ())
                    || !match.mayExplode(b));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        Match match = matchAt(event.getBlock().getLocation());
        if (match != null) {
            Arena a = match.arena();
            event.blockList().removeIf(b -> !match.explosions() || !a.contains(b.getWorld().getName(), b.getX(), b.getY(), b.getZ())
                    || !match.mayExplode(b));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        Player p = event.getPlayer();
        Match match = rt.matchOf(p.getUniqueId());
        if (rt.lobbyOf(p.getUniqueId()) != null || match != null && (match.state() != MatchState.RUNNING || !match.allowsDrops()
                || match.locked(event.getItemDrop().getItemStack()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwing(io.papermc.paper.event.player.PlayerArmSwingEvent event) {
        Player p = event.getPlayer();
        Match match = rt.matchOf(p.getUniqueId());
        if (match != null && match.isAlive(p.getUniqueId()) && match.state() == MatchState.RUNNING
                && event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) {
            match.swung(p);
        }
    }

    /** Items on the ground in a match: only its living players pick them up, and only what the game lets them. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(org.bukkit.event.entity.EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p) {
            Match match = rt.matchOf(p.getUniqueId());
            if (match != null && (!match.isAlive(p.getUniqueId()) || match.state() != MatchState.RUNNING || !match.pickingUp(p, event.getItem()))) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player p) {
            Match match = rt.matchOf(p.getUniqueId());
            if (rt.lobbyOf(p.getUniqueId()) != null || match != null && (match.state() != MatchState.RUNNING || match.harmless())) {
                event.setCancelled(true);
            }
        }
    }

    /** While you play, only the commands in minigames.yml work (and /leave, /game, /bet, /scores, /music). Admins are not limited. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (rt.lobbyOf(p.getUniqueId()) == null && rt.matchOf(p.getUniqueId()) == null || p.hasPermission(MinigamesModule.ADMIN)) {
            return;
        }
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (label.contains(":")) {
            label = label.substring(label.indexOf(':') + 1);
        }
        if (label.equals("leave") || label.equals("join") || label.equals("game") || label.equals("partygames") || label.equals("scores") || label.equals("bet") || label.equals("music") || label.equals("minigames") || label.equals("mg") || label.equals("games")
                || m.settings().allowedCommands().contains(label)) {
            return;
        }
        // In a waiting lobby (not in a match) a few more work: /cosmetics, to change your look while you wait.
        if (rt.matchOf(p.getUniqueId()) == null && (m.settings().lobbyCommands().contains(label)
                || m.settings().lobbyCommands().contains(m.plugin().commandName(label)))) {
            return;
        }
        event.setCancelled(true);
        m.plugin().messages().send(p, "minigames.command-blocked", Placeholder.unparsed("command", "/" + label));
    }

    /** Players in a match stay in its arena: no teleporting out by other means than leaving. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player p = event.getPlayer();
        Match match = rt.matchOf(p.getUniqueId());
        if (match == null || event.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN
                || match.state() == MatchState.ENDING || match.state() == MatchState.RESETTING) {
            return;
        }
        Location to = event.getTo();
        if (match.isAlive(p.getUniqueId())
                ? !match.arena().contains(to.getWorld().getName(), to.getX(), to.getY(), to.getZ()) : !match.near(to, 12)) {
            event.setCancelled(true);
        }
    }

    /**
     * Match chat stays in the match: players in a lobby or a match talk to each other (staff
     * watching hear it too), and the rest of the server's chat doesn't reach people in a match.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(io.papermc.paper.event.player.AsyncChatEvent event) {
        java.util.UUID sender = event.getPlayer().getUniqueId();
        // A game that keeps its own talk (Sabotage): only its own players hear its players, the living
        // don't hear those who are out, and nobody in it hears the rest of the server.
        Match own = rt.matchOf(sender);
        boolean keeps = own != null && own.ownChat();
        event.viewers().removeIf(viewer -> {
            if (!(viewer instanceof Player p)) {
                return false;
            }
            Match theirs = rt.matchOf(p.getUniqueId());
            if (keeps) {
                return theirs != own ? rt.watched(p.getUniqueId()) != own : !own.hears(p.getUniqueId(), sender);
            }
            return theirs != null && theirs.ownChat() && theirs != own;
        });
        if (keeps || !m.settings().separateChat()) {
            return;
        }
        Object group = rt.lobbyOf(sender) != null ? rt.lobbyOf(sender) : rt.matchOf(sender);
        Match in = rt.matchOf(sender);
        String prefix = m.settings().chatFormat();
        if (in != null && !in.isAlive(sender) && prefix != null && !prefix.isBlank()) {
            // Someone who is out still talks to their match, marked so the players left know.
            net.kyori.adventure.text.Component mark = com.phuwmc.core.core.Text.parse(prefix);
            io.papermc.paper.chat.ChatRenderer before = event.renderer();
            event.renderer((source, name, message, viewer) -> mark.append(before.render(source, name, message, viewer)));
        }
        event.viewers().removeIf(viewer -> {
            if (!(viewer instanceof Player p)) {
                return false; // the console sees everything
            }
            java.util.UUID id = p.getUniqueId();
            Object theirs = rt.lobbyOf(id) != null ? rt.lobbyOf(id) : rt.matchOf(id) != null ? rt.matchOf(id) : rt.watched(id);
            if (group != null) {
                return theirs != group;
            }
            // Someone outside any game: people in a match don't hear them; staff who are watching still do.
            return theirs != null && rt.watched(id) == null && rt.lobbyOf(id) == null;
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        rt.quit(event.getPlayer());
    }

    // A real death should not happen (fatal hits are caught above), but if something kills a
    // player anyway they lose nothing and are out, not sent to their bed.
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getPlayer();
        Match match = rt.matchOf(p.getUniqueId());
        if (match == null && rt.lobbyOf(p.getUniqueId()) == null) {
            return;
        }
        event.getDrops().clear();
        event.setDroppedExp(0);
        event.setKeepInventory(true);
        event.setKeepLevel(true);
        event.deathMessage(null);
        if (match != null) {
            match.eliminate(p, rt.lastAttacker(p), "killed");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        Match match = rt.matchOf(p.getUniqueId());
        if (match != null && match.state() != MatchState.RESETTING) {
            event.setRespawnLocation(match.watchPlace());
            m.plugin().getServer().getScheduler().runTask(m.plugin(), () -> {
                if (p.isOnline() && rt.matchOf(p.getUniqueId()) == match) {
                    match.spectate(p);
                }
            });
        }
    }
}
