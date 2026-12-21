package com.phuwmc.core.tools;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.boards.BoardsModule;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Forms;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.holograms.Hologram;
import com.phuwmc.core.holograms.HologramModule;
import com.phuwmc.core.launchpads.LaunchPadsModule;
import com.phuwmc.core.particleareas.ParticleAreasModule;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The placement wand (/wand): click a block and pick what goes there (a hologram, a leaderboard, a
 * launch pad or a particle area), then line it up by hand: left-click another block to move it there,
 * sneak and scroll to nudge it a tenth of a block the way you look, sneak and right-click to turn it.
 * It only drives what the modules' own commands do, so everything it places is an ordinary hologram,
 * board, pad or area afterwards.
 */
public final class PlacementWand implements Listener {

    public static final String USE = "phuwmc.wand";
    private static final TagResolver NONE = TagResolver.empty();
    /** How far from the clicked spot something already placed is offered for picking up. */
    private static final double NEAR = 3.0;

    /** What the wand is holding on to: a hologram or a board, by name. */
    record Picked(String kind, String name) {
    }

    private final PHUWMCCore plugin;
    private final Map<UUID, Picked> picked = new HashMap<>();
    private final Map<UUID, Location> areaCorner = new HashMap<>();
    private final Map<UUID, Long> lastUse = new HashMap<>();

    public PlacementWand(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    // ---- Pure parts (tested without a server) --------------------------------------------------

    /** The way a look points, as one step along the axis it is closest to (looking mostly up nudges up). */
    static double[] axis(double x, double y, double z) {
        double ax = Math.abs(x), ay = Math.abs(y), az = Math.abs(z);
        if (ay >= ax && ay >= az) {
            return new double[]{0, Math.signum(y), 0};
        }
        return ax >= az ? new double[]{Math.signum(x), 0, 0} : new double[]{0, 0, Math.signum(z)};
    }

    /** Whether a change of hotbar slot was a scroll "away" (to the slot before, wrapping round). */
    static boolean scrolledAway(int from, int to) {
        int diff = ((to - from) % 9 + 9) % 9;
        return diff > 4;
    }

    /** The first of prefix1, prefix2... that isn't taken. */
    static String freeName(String prefix, java.util.function.Predicate<String> taken) {
        for (int i = 1; ; i++) {
            if (!taken.test(prefix + i)) {
                return prefix + i;
            }
        }
    }

    // ---- The modules it drives -----------------------------------------------------------------

    private <T extends Module> T module(Class<T> type) {
        for (Module m : plugin.modules().values()) {
            if (type.isInstance(m) && m.isEnabled()) {
                return type.cast(m);
            }
        }
        return null;
    }

    private Location whereIs(Picked it) {
        if (it.kind().equals("hologram")) {
            HologramModule holograms = module(HologramModule.class);
            Hologram h = holograms == null ? null : holograms.get(it.name());
            return h == null ? null : holograms.locationOf(h);
        }
        BoardsModule boards = module(BoardsModule.class);
        BoardsModule.Board b = boards == null ? null : boards.boards().get(it.name());
        org.bukkit.World w = b == null ? null : plugin.getServer().getWorld(b.world());
        return w == null ? null : new Location(w, b.x(), b.y(), b.z());
    }

    /** Moves what is picked by this much, or to this place. False if it is gone. */
    private boolean move(Picked it, Location to, double dx, double dy, double dz) {
        if (it.kind().equals("hologram")) {
            HologramModule holograms = module(HologramModule.class);
            Hologram h = holograms == null ? null : holograms.get(it.name());
            Location now = h == null ? null : holograms.locationOf(h);
            if (h == null || (to == null && now == null)) {
                return false;
            }
            // A hologram's place is its top line: over a block it sits a little above head height.
            holograms.moveTo(h, to != null ? to.clone().add(0, 1.2, 0) : now.add(dx, dy, dz));
            return true;
        }
        BoardsModule boards = module(BoardsModule.class);
        if (boards == null) {
            return false;
        }
        return boards.change(it.name(), b -> to != null
                ? new BoardsModule.Board(b.id(), b.stat(), to.getWorld().getName(), to.getX(), to.getY(), to.getZ(), b.yaw())
                : new BoardsModule.Board(b.id(), b.stat(), b.world(), b.x() + dx, b.y() + dy, b.z() + dz, b.yaw())) != null;
    }

    private boolean turn(Picked it, float by) {
        if (it.kind().equals("hologram")) {
            HologramModule holograms = module(HologramModule.class);
            Hologram h = holograms == null ? null : holograms.get(it.name());
            if (h == null) {
                return false;
            }
            holograms.setFacing(h, HologramModule.normalizeYaw((holograms.isFixed(h) ? holograms.yawOf(h) : 0) + by), null);
            return true;
        }
        BoardsModule boards = module(BoardsModule.class);
        return boards != null && boards.change(it.name(), b -> new BoardsModule.Board(b.id(), b.stat(), b.world(), b.x(), b.y(), b.z(),
                HologramModule.normalizeYaw(b.yaw() + by))) != null;
    }

    private boolean remove(Picked it) {
        if (it.kind().equals("hologram")) {
            HologramModule holograms = module(HologramModule.class);
            Hologram h = holograms == null ? null : holograms.get(it.name());
            if (h == null) {
                return false;
            }
            holograms.delete(h);
            return true;
        }
        BoardsModule boards = module(BoardsModule.class);
        return boards != null && boards.remove(it.name());
    }

    /** Holograms and boards within a few blocks of a spot, nearest first. */
    private List<Picked> near(Location spot) {
        Map<Picked, Double> found = new HashMap<>();
        HologramModule holograms = module(HologramModule.class);
        if (holograms != null) {
            for (Hologram h : holograms.all()) {
                Location l = holograms.locationOf(h);
                if (l != null && l.getWorld() == spot.getWorld() && l.distance(spot) <= NEAR + 1.5) {
                    found.put(new Picked("hologram", h.name()), l.distance(spot));
                }
            }
        }
        BoardsModule boards = module(BoardsModule.class);
        if (boards != null) {
            for (BoardsModule.Board b : boards.boards().values()) {
                if (b.world().equals(spot.getWorld().getName())) {
                    double d = new Vector(b.x(), b.y(), b.z()).distance(spot.toVector());
                    if (d <= NEAR) {
                        found.put(new Picked("board", b.id()), d);
                    }
                }
            }
        }
        List<Picked> out = new ArrayList<>(found.keySet());
        out.sort(java.util.Comparator.comparingDouble(found::get));
        return out;
    }

    // ---- The wand itself -----------------------------------------------------------------------

    private NamespacedKey key() {
        return new NamespacedKey(plugin, "placement_wand");
    }

    private boolean isWand(ItemStack stack) {
        return stack != null && stack.getType() == Material.BREEZE_ROD && stack.hasItemMeta()
                && stack.getItemMeta().getPersistentDataContainer().has(key(), PersistentDataType.BYTE);
    }

    private boolean takeWand(Player p) {
        boolean had = false;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (isWand(inv.getItem(i))) {
                inv.setItem(i, null);
                had = true;
            }
        }
        return had;
    }

    /** /wand: gives the wand, or takes it back. */
    void toggle(Player p) {
        if (takeWand(p)) {
            picked.remove(p.getUniqueId());
            areaCorner.remove(p.getUniqueId());
            say(p, "info", "The placement wand is put away.");
            return;
        }
        ItemStack wand = new ItemStack(Material.BREEZE_ROD);
        ItemMeta meta = wand.getItemMeta();
        meta.displayName(Text.parse("<aqua><bold>Placement wand").decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        for (String line : List.of("<gray>Right-click a block: place something there,", "<gray>or pick up what is already there",
                "<gray>Left-click a block: move what you hold there", "<gray>Sneak + scroll: nudge it 0.1 the way you look",
                "<gray>Sneak + right-click: turn it 15\u00b0")) {
            lore.add(Text.parse(line).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lore);
        meta.getPersistentDataContainer().set(key(), PersistentDataType.BYTE, (byte) 1);
        wand.setItemMeta(meta);
        if (!p.getInventory().addItem(wand).isEmpty()) {
            say(p, "error", "Your inventory is full: make room for the wand first.");
            return;
        }
        say(p, "success", "You have the placement wand. <white>Right-click a block</white> to place a hologram, leaderboard, launch pad or particle area there."
                + " <gray>/wand again puts it away.");
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !isWand(event.getItem())) {
            return;
        }
        event.setCancelled(true);
        Player p = event.getPlayer();
        if (!p.hasPermission(USE)) {
            takeWand(p);
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastUse.put(p.getUniqueId(), now);
        if (last != null && now - last < 250) {
            return; // one click can arrive twice
        }
        Action action = event.getAction();
        Block block = event.getClickedBlock();
        Picked held = picked.get(p.getUniqueId());
        boolean right = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        if (right && p.isSneaking() && held != null) {
            if (turn(held, 15f)) {
                p.sendActionBar(Text.parse("<gray>Turned <white>" + Text.escape(held.name()) + "</white> 15\u00b0"));
            } else {
                gone(p, held);
            }
            return;
        }
        if (block == null) {
            return;
        }
        Location spot = block.getLocation().add(0.5, 1.0, 0.5);
        if (action == Action.LEFT_CLICK_BLOCK) {
            if (held == null) {
                say(p, "info", "Nothing picked up. <white>Right-click a block</white> to place something, or one near a hologram or board to pick it up.");
            } else if (move(held, spot, 0, 0, 0)) {
                p.sendActionBar(Text.parse("<gray>Moved <white>" + Text.escape(held.name()) + "</white> here"));
            } else {
                gone(p, held);
            }
            return;
        }
        if (action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Location first = areaCorner.remove(p.getUniqueId());
        if (first != null) {
            finishArea(p, first, block.getLocation());
            return;
        }
        openMenu(p, block, spot);
    }

    private void gone(Player p, Picked held) {
        picked.remove(p.getUniqueId());
        say(p, "error", "<white>" + Text.escape(held.name()) + "</white> isn't there any more.");
    }

    private void pick(Player p, Picked it) {
        picked.put(p.getUniqueId(), it);
        say(p, "success", "Holding the " + it.kind() + " <white>" + Text.escape(it.name()) + "</white>. <gray>Left-click a block: move it there."
                + " Sneak + scroll: nudge it. Sneak + right-click: turn it 15\u00b0.");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onScroll(PlayerItemHeldEvent event) {
        Player p = event.getPlayer();
        Picked held = picked.get(p.getUniqueId());
        if (held == null || !p.isSneaking() || !isWand(p.getInventory().getItem(event.getPreviousSlot()))) {
            return;
        }
        event.setCancelled(true); // the wand stays in hand: the scroll is the nudge
        Vector look = p.getLocation().getDirection();
        double[] d = axis(look.getX(), look.getY(), look.getZ());
        double step = scrolledAway(event.getPreviousSlot(), event.getNewSlot()) ? 0.1 : -0.1;
        if (move(held, null, d[0] * step, d[1] * step, d[2] * step)) {
            Location at = whereIs(held);
            p.sendActionBar(Text.parse("<gray>Nudged <white>" + Text.escape(held.name()) + "</white>" + (at == null ? ""
                    : String.format(Locale.ROOT, " <dark_gray>(%.1f %.1f %.1f)", at.getX(), at.getY(), at.getZ()))));
        } else {
            gone(p, held);
        }
    }

    // ---- The menu ------------------------------------------------------------------------------

    private void openMenu(Player p, Block block, Location spot) {
        Menu menu = new Menu(p, 3, Text.parse("<dark_gray>Place here"));
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        HologramModule holograms = module(HologramModule.class);
        BoardsModule boards = module(BoardsModule.class);
        LaunchPadsModule pads = module(LaunchPadsModule.class);
        ParticleAreasModule areas = module(ParticleAreasModule.class);
        menu.set(1, option(Material.OAK_SIGN, "Hologram", holograms != null, "Floating text over this block.", "You are asked for its text."), (who, click) -> {
            who.closeInventory();
            if (holograms != null) {
                askHologram(who, spot);
            }
        });
        menu.set(3, option(Material.GOLD_BLOCK, "Leaderboard", boards != null, "A board of the top players,", "facing you."), (who, click) -> {
            who.closeInventory();
            if (boards != null) {
                String name = freeName("board", n -> boards.boards().containsKey(n));
                Location at = spot.clone();
                at.setYaw(who.getLocation().getYaw() + 180f); // it faces whoever placed it
                if (boards.create(name, BoardsModule.STATS.get(0), at)) {
                    pick(who, new Picked("board", name));
                }
            }
        });
        menu.set(5, option(Material.LIGHT_WEIGHTED_PRESSURE_PLATE, "Launch pad", pads != null, "A pad that throws players forward", "and up when they step on it."), (who, click) -> {
            who.closeInventory();
            if (pads != null) {
                placePad(who, block, pads);
            }
        });
        menu.set(7, option(Material.BLAZE_POWDER, "Particle area", areas != null, "A box of particles. This block is one corner;", "you click the opposite corner next."), (who, click) -> {
            who.closeInventory();
            if (areas != null) {
                areaCorner.put(who.getUniqueId(), block.getLocation());
                say(who, "info", "One corner set. Now <white>right-click the block at the opposite corner</white> of the area.");
            }
        });
        int slot = 18;
        for (Picked it : near(spot)) {
            if (slot > 26) {
                break;
            }
            menu.set(slot++, Items.item(it.kind().equals("hologram") ? Material.NAME_TAG : Material.PAINTING,
                    "<white>" + Text.escape(it.name()) + " <gray>(" + it.kind() + ")",
                    List.of("<gray>Already here.", "", "<gray>Click: <white>pick it up</white> to move, nudge or turn it", "<gray>Shift + right-click: <red>remove it"), NONE), (who, click) -> {
                who.closeInventory();
                if (click == ClickType.SHIFT_RIGHT) {
                    if (remove(it)) {
                        picked.remove(who.getUniqueId(), it);
                        say(who, "success", "Removed the " + it.kind() + " <white>" + Text.escape(it.name()) + "</white>.");
                    }
                } else {
                    pick(who, it);
                }
            });
        }
        menu.open(p);
    }

    private static ItemStack option(Material icon, String name, boolean available, String... about) {
        List<String> lore = new ArrayList<>();
        for (String line : about) {
            lore.add("<gray>" + line);
        }
        if (!available) {
            lore.add("");
            lore.add("<red>Its module is switched off (/phuwmc settings).");
        }
        return Items.item(available ? icon : Material.BARRIER, (available ? "<aqua>" : "<red>") + name, lore, NONE);
    }

    private void askHologram(Player p, Location spot) {
        HologramModule holograms = module(HologramModule.class);
        Forms.show(plugin, p, Component.text("New hologram"), List.of(Component.text("What should it say? (More lines later: /hologram addline)")),
                List.of(Forms.text("text", Component.text("Text"), "", 200)), Component.text("Place it"), Component.text("Cancel"), (who, view) -> {
                    String text = view.getText("text");
                    if (holograms == null || text == null || text.isBlank()) {
                        return;
                    }
                    String name = freeName("holo", n -> holograms.get(n) != null);
                    holograms.create(name, spot.clone().add(0, 1.2, 0), text.trim());
                    pick(who, new Picked("hologram", name));
                }, null);
    }

    private void placePad(Player p, Block block, LaunchPadsModule pads) {
        var s = pads.settings();
        Block above = block.getRelative(0, 1, 0);
        if (!above.getType().isAir()) {
            say(p, "error", "There is no room for a pad on top of that block.");
            return;
        }
        if (s.below() != null && block.getType() != s.below()) {
            block.setType(s.below()); // launchpads.yml block-below: only plates on this block launch
        }
        above.setType(s.plate());
        say(p, "success", "Launch pad placed. Step on it to try it. <gray>(Break the plate to remove it; its strength is in launchpads.yml.)");
    }

    private void finishArea(Player p, Location a, Location b) {
        ParticleAreasModule areas = module(ParticleAreasModule.class);
        if (areas == null || a.getWorld() != b.getWorld()) {
            say(p, "error", "Both corners have to be in the same world. Start again with a right click.");
            return;
        }
        String name = freeName("area", n -> areas.fileName(n) != null);
        String problem = areas.create(name, a.getWorld(), new int[]{a.getBlockX(), a.getBlockY(), a.getBlockZ()},
                new int[]{b.getBlockX(), b.getBlockY(), b.getBlockZ()});
        if (problem != null) {
            say(p, "error", Text.escape(problem));
            return;
        }
        say(p, "success", "Particle area <white>" + name + "</white> made between the two corners. Its look: <white>/particlearea set " + name
                + " <particle> [#colour] [density]</white>.");
    }

    // ---- Keeping the wand a wand ---------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (isWand(event.getPlayer().getInventory().getItemInMainHand())) {
            event.setCancelled(true); // in Creative a left click would break the block
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrop(PlayerDropItemEvent event) {
        if (isWand(event.getItemDrop().getItemStack())) {
            event.getItemDrop().remove(); // dropping it puts it away
            picked.remove(event.getPlayer().getUniqueId());
            areaCorner.remove(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        picked.remove(id);
        areaCorner.remove(id);
        lastUse.remove(id);
    }

    private void say(Player to, String style, String text) {
        plugin.messages().sendText(to, style, text);
    }

    /** /wand */
    public static final class Command extends CoreCommand {
        private final PlacementWand wand;

        public Command(PHUWMCCore plugin, PlacementWand wand) {
            super(plugin, "wand", "The placement wand: place and line up holograms, boards, pads and particle areas", List.of(), null, USE);
            this.wand = wand;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            Player p = requirePlayer(sender);
            if (p != null) {
                wand.toggle(p);
            }
        }
    }
}
