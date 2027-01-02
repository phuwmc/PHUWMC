package com.phuwmc.core.cosmetics;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.cosmetics.CosmeticsSettings.Kind;
import com.phuwmc.core.cosmetics.CosmeticsSettings.PetSpec;
import com.phuwmc.core.minigames.framework.Pos;
import com.phuwmc.core.minigames.framework.Sessions;
import com.phuwmc.core.moderation.Vanish;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The wardrobe (/wardrobe): the player stands still at the stand while a copy of them (a mannequin with
 * their skin, seen by them only) turns slowly in front of them, wearing the hat and with the pet they
 * are looking at. Everyone else is hidden from them, and they from everyone, one viewer at a time: nobody
 * outside the wardrobe notices anything. Their items are saved to data/wardrobe-sessions first, so a
 * crash gives them back at the next join; the hotbar opens the cosmetics pages; SHIFT leaves.
 */
final class Wardrobe implements Listener {

    static final String TAG = "phuwmc_wardrobe";

    /** Wardrobe options from cosmetics.yml. */
    record Options(boolean enabled, double distance, float spin, double petSide, String actionBar, Set<String> allowedCommands,
                   double walkIn, boolean doll, String dollText, boolean bright) {
    }

    private static final class Inside {
        Mannequin copy;
        float yaw;
        Location copyAt;
        Hats.Worn hat;
        String petKey;
        Mob pet;
        PetBody petBody;
        int ticks;
    }

    private final PHUWMCCore plugin;
    private final CosmeticsModule module;
    private final Hats hats;
    private final Pets pets;
    private final Sessions sessions;
    private final File standFile;
    private final NamespacedKey button;
    private final Map<UUID, Inside> inside = new HashMap<>();
    private Options options = new Options(true, 3.0, 2f, 1.3, "", Set.of("wardrobe"), 0, false, "", true);
    private Pos stand;
    /** Set while the wardrobe moves a player itself, so that teleport isn't taken for someone else's. */
    private boolean moving;

    Wardrobe(PHUWMCCore plugin, CosmeticsModule module, Hats hats, Pets pets) {
        this.plugin = plugin;
        this.module = module;
        this.hats = hats;
        this.pets = pets;
        this.sessions = new Sessions(new File(plugin.getDataFolder(), "data/wardrobe-sessions"), plugin.getLogger());
        this.standFile = new File(plugin.getDataFolder(), "data/wardrobe.yml");
        this.button = new NamespacedKey(plugin, "wardrobe_button");
        loadStand();
    }

    void options(Options o) {
        this.options = o;
        removeDoll(); // put there again, as the new settings say
    }

    Options options() {
        return options;
    }

    boolean isInside(UUID id) {
        return inside.containsKey(id);
    }

    /** The players in the wardrobe now. */
    List<Player> players() {
        List<Player> out = new ArrayList<>();
        for (UUID id : inside.keySet()) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    Pos stand() {
        return stand;
    }

    // ---- The doll, and walking in ----------------------------------------------------------

    /** Stands where the copy will be while you are outside, and shows another hat every few seconds. */
    private Mannequin doll;
    private org.bukkit.entity.TextDisplay words;
    private int dollTicks;
    /** Who is at the doll already: they have been in, or couldn't go in, and have to step away first. */
    private final Set<UUID> near = new java.util.HashSet<>();
    private static final int NEXT_HAT = 80;
    private static final double AWAY = 1.0, DOLL_SEEN = 64;

    /** Where the copy stands, turned to who looks at it; null without a stand. */
    private Location copyPlace() {
        Location at = stand == null ? null : stand.location();
        if (at == null) {
            return null;
        }
        Location copy = at.clone().add(at.getDirection().setY(0).normalize().multiply(options.distance()));
        copy.setYaw(at.getYaw() + 180f);
        copy.setPitch(0f);
        return copy;
    }

    /** The wardrobe's own entities that wear hats: the copies and the doll. */
    Set<UUID> copies() {
        Set<UUID> out = new java.util.HashSet<>();
        for (Inside in : inside.values()) {
            if (in.copy != null) {
                out.add(in.copy.getUniqueId());
            }
        }
        if (doll != null) {
            out.add(doll.getUniqueId());
        }
        return out;
    }

    private void removeDoll() {
        if (doll != null) {
            doll.remove();
            doll = null;
        }
        if (words != null) {
            words.remove();
            words = null;
        }
    }

    /** Every tick: the doll stands there and changes hats, and who walks up to it goes in. */
    private void outside(Map<String, String> hatModels) {
        dollTicks++;
        Location place = options.enabled() && dollTicks % 2 == 0 ? copyPlace() : null;
        if (place == null) {
            if (!options.enabled() || stand == null) {
                removeDoll();
            }
            return;
        }
        boolean there = place.getWorld().isChunkLoaded(place.getBlockX() >> 4, place.getBlockZ() >> 4);
        if (dollTicks % 20 == 0 && options.doll() && there) {
            boolean seen = place.getWorld().getPlayers().stream().anyMatch(p -> p.getLocation().distanceSquared(place) < DOLL_SEEN * DOLL_SEEN);
            if (!seen) {
                removeDoll();
            } else if (doll == null || !doll.isValid() || doll.getLocation().distanceSquared(place) > 0.01) {
                removeDoll();
                putDoll(place);
            }
        }
        if (doll != null && dollTicks % NEXT_HAT == 0 && !hatModels.isEmpty()) {
            List<String> models = List.copyOf(hatModels.values());
            module.modelHats().wear(doll, models.get(dollTicks / NEXT_HAT % models.size()), "Hat", false);
        }
        if (doll != null && dollTicks % 20 == 0) {
            for (Player p : plugin.getServer().getOnlinePlayers()) {
                hideDoll(p, inside.containsKey(p.getUniqueId()));
            }
        }
        if (options.walkIn() <= 0) {
            return;
        }
        for (Player p : place.getWorld().getPlayers()) {
            UUID id = p.getUniqueId();
            Location l = p.getLocation();
            double dx = l.getX() - place.getX(), dz = l.getZ() - place.getZ(), far = Math.sqrt(dx * dx + dz * dz);
            boolean height = Math.abs(l.getY() - place.getY()) < 2;
            if (inside.containsKey(id)) {
                near.add(id);
            } else if (far > options.walkIn() + AWAY || !height) {
                near.remove(id);
            } else if (far <= options.walkIn() && p.getGameMode() != org.bukkit.GameMode.SPECTATOR && !plugin.isVanished(p) && near.add(id)) {
                module.openWardrobe(p);
            }
        }
    }

    private void putDoll(Location place) {
        doll = place.getWorld().spawn(place, Mannequin.class, a -> {
            a.addScoreboardTag(TAG);
            a.addScoreboardTag(TAG + "_doll");
            a.setPersistent(false);
            a.setInvulnerable(true);
            a.setGravity(false);
            a.setSilent(true);
            a.setImmovable(true);
            a.setCollidable(false);
            a.setCustomNameVisible(false);
            // Its skin is in the resource pack (pack/cosmetics), so only who has that sees it.
            a.setVisibleByDefault(false);
            a.setProfile(ResolvableProfile.resolvableProfile().skinPatch(s -> s.body(net.kyori.adventure.key.Key.key("nano", "entity/doll"))
                    .model(org.bukkit.profile.PlayerTextures.SkinModel.CLASSIC)).build());
        });
        if (!options.dollText().isBlank()) {
            words = place.getWorld().spawn(place.clone().add(0, 2.75, 0), org.bukkit.entity.TextDisplay.class, t -> {
                t.addScoreboardTag(TAG);
                t.setPersistent(false);
                t.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
                t.setBrightness(new org.bukkit.entity.Display.Brightness(15, 15));
                t.setBackgroundColor(org.bukkit.Color.fromARGB(0));
                t.text(Text.parse(options.dollText()));
            });
        }
        dollTicks = NEXT_HAT - 20; // its first hat in a second
    }

    private void hideDoll(Player p, boolean hide) {
        for (org.bukkit.entity.Entity e : new org.bukkit.entity.Entity[]{doll, words}) {
            if (e != null) {
                if (hide || e == doll && !module.seesModels(p)) {
                    p.hideEntity(plugin, e);
                } else {
                    p.showEntity(plugin, e);
                }
            }
        }
    }

    // ---- The stand --------------------------------------------------------------------------

    private void loadStand() {
        if (!standFile.isFile()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(standFile);
        stand = Pos.read(y.getConfigurationSection("stand"));
    }

    void setStand(Location at) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Where players stand in the wardrobe (/wardrobe setstand). Their copy stands in front of them."));
        if (at == null) {
            stand = null;
        } else {
            Location l = at.clone();
            l.setX(l.getBlockX() + 0.5);
            l.setZ(l.getBlockZ() + 0.5);
            l.setPitch(0f);
            // Faces one of the four sides, so the copy is square to the room.
            l.setYaw(Math.round(l.getYaw() / 90f) * 90f);
            stand = Pos.of(l);
            stand.write(y.createSection("stand"));
        }
        removeDoll();
        // Who sets it stands right there: they walk in once they have stepped away.
        plugin.getServer().getOnlinePlayers().forEach(p -> near.add(p.getUniqueId()));
        standFile.getParentFile().mkdirs();
        com.phuwmc.core.core.AsyncWriter.atomicWrite(standFile.toPath(), y.saveToString());
    }

    // ---- In and out -------------------------------------------------------------------------

    enum Entered { OK, OFF, NOT_SET, BUSY, FAILED }

    Entered enter(Player p) {
        if (!options.enabled()) {
            return Entered.OFF;
        }
        Location at = stand == null ? null : stand.location();
        if (at == null) {
            return Entered.NOT_SET;
        }
        if (inside.containsKey(p.getUniqueId())) {
            return Entered.OK;
        }
        var minigames = plugin.minigames();
        if (minigames != null && minigames.inSession(p.getUniqueId()) || p.isDead()) {
            return Entered.BUSY;
        }
        if (!sessions.begin(p)) {
            return Entered.FAILED;
        }
        Inside in = new Inside();
        inside.put(p.getUniqueId(), in);
        moving = true;
        try {
            p.teleport(at);
        } finally {
            moving = false;
        }
        for (Player o : plugin.getServer().getOnlinePlayers()) {
            if (o != p) {
                p.hidePlayer(plugin, o);
                o.hidePlayer(plugin, p);
            }
        }
        module.hideWornFrom(p);
        hideDoll(p, true);
        near.add(p.getUniqueId());
        if (options.bright()) {
            p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.NIGHT_VISION, org.bukkit.potion.PotionEffect.INFINITE_DURATION, 0, false, false, false));
        }
        in.copyAt = copyPlace();
        in.yaw = in.copyAt.getYaw();
        PlayerProfile profile = p.getPlayerProfile();
        try {
            in.copy = at.getWorld().spawn(in.copyAt, Mannequin.class, m -> {
                m.addScoreboardTag(TAG);
                m.setPersistent(false);
                m.setInvulnerable(true);
                m.setImmovable(true);
                m.setGravity(false);
                m.setSilent(true);
                m.setCollidable(false);
                m.setVisibleByDefault(false);
                m.setProfile(ResolvableProfile.resolvableProfile(profile));
                m.setCustomNameVisible(false);
            });
            p.showEntity(plugin, in.copy);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[Cosmetics] The wardrobe copy of " + p.getName() + " could not be placed: " + e);
        }
        giveButtons(p);
        com.phuwmc.core.core.Moments.play(p, "lobby.wardrobe-in");
        p.spawnParticle(org.bukkit.Particle.POOF, in.copyAt.clone().add(0, 1, 0), 14, 0.3, 0.6, 0.3, 0.02);
        return Entered.OK;
    }

    /**
     * Takes a player out: the copy goes, their items and state come back, and they see everyone again.
     *
     * @param back teleport them to where they were before (false when something else is moving them)
     */
    void leave(Player p, boolean back) {
        Inside in = inside.remove(p.getUniqueId());
        if (in == null) {
            return;
        }
        clear(in);
        p.removePotionEffect(org.bukkit.potion.PotionEffectType.NIGHT_VISION); // (one they had themselves comes back with the rest)
        Pos where = sessions.end(p);
        hideDoll(p, false);
        if (back) {
            com.phuwmc.core.core.Moments.play(p, "lobby.wardrobe-out");
        }
        if (back && where != null && where.location() != null) {
            moving = true;
            try {
                p.teleport(where.location());
            } finally {
                moving = false;
            }
        }
        for (Player o : plugin.getServer().getOnlinePlayers()) {
            if (o == p) {
                continue;
            }
            if (!inside.containsKey(o.getUniqueId())) {
                if (!plugin.isVanished(o) || p.hasPermission(Vanish.SEE)) {
                    p.showPlayer(plugin, o);
                }
                if (!plugin.isVanished(p) || o.hasPermission(Vanish.SEE)) {
                    o.showPlayer(plugin, p);
                }
            }
        }
        module.showWornTo(p);
    }

    private void clear(Inside in) {
        if (in.copy != null) {
            in.copy.remove();
        }
        if (in.hat != null) {
            in.hat.remove();
        }
        takePet(in);
    }

    private static void takePet(Inside in) {
        if (in.petBody != null) {
            in.petBody.remove();
            in.petBody = null;
        }
        if (in.pet != null) {
            in.pet.remove();
            in.pet = null;
        }
    }

    /** Everyone out (the plugin stops or the module reloads). */
    void leaveAll() {
        for (Player p : players()) {
            leave(p, true);
        }
        inside.values().forEach(this::clear);
        inside.clear();
        removeDoll();
    }

    // ---- Every tick: turn the copy, dress it ------------------------------------------------

    void tick(Map<String, List<CosmeticsSettings.HatPart>> hatParts, Map<String, PetSpec> petSpecs, Map<String, String> hatModels) {
        outside(hatModels);
        for (Map.Entry<UUID, Inside> e : new ArrayList<>(inside.entrySet())) {
            Player p = plugin.getServer().getPlayer(e.getKey());
            Inside in = e.getValue();
            if (p == null) {
                continue;
            }
            in.ticks++;
            if (in.copy != null && in.copy.isValid()) {
                in.yaw = (in.yaw + options.spin()) % 360f;
                in.copy.setRotation(in.yaw, 0f);
                String hat = module.shownKey(p.getUniqueId(), Kind.HAT);
                List<CosmeticsSettings.HatPart> parts = hat == null ? null : hatParts.get(hat);
                if (in.hat == null || !in.hat.key.equals(String.valueOf(hat)) || !in.hat.valid()) {
                    if (in.hat != null) {
                        in.hat.remove();
                    }
                    in.hat = new Hats.Worn(String.valueOf(hat), parts == null ? new ArrayList<>() : hats.build(in.copy, parts, p));
                }
                hats.follow(in.hat, in.copy, in.yaw);
                module.modelHats().wear(in.copy, hat == null ? null : hatModels.get(hat), "Hat", false);
            }
            String pet = module.shownKey(p.getUniqueId(), Kind.PET);
            if (!String.valueOf(pet).equals(in.petKey) || in.pet != null && !in.pet.isValid()) {
                takePet(in);
                in.petKey = String.valueOf(pet);
                PetSpec spec = pet == null ? null : petSpecs.get(pet);
                if (spec != null && in.copyAt != null) {
                    Vector toward = p.getLocation().toVector().subtract(in.copyAt.toVector()).setY(0);
                    Vector side = new Vector(-toward.getZ(), 0, toward.getX());
                    if (side.lengthSquared() > 1e-4) {
                        side.normalize().multiply(options.petSide());
                    }
                    Location petAt = in.copyAt.clone().add(side);
                    petAt.setDirection(p.getLocation().toVector().subtract(petAt.toVector()).setY(0));
                    in.pet = pets.spawn(petAt, spec, null, p);
                    if (in.pet != null) {
                        in.pet.addScoreboardTag(TAG); // the copy's pet, not one following a player
                        in.petBody = pets.body(spec, in.pet);
                        if (in.petBody != null) {
                            in.petBody.show(o -> o == p && module.seesModels(p));
                        }
                    }
                }
            }
            if (in.petBody != null && in.ticks % PetBody.EVERY == 0) {
                in.petBody.move(p.getLocation());
            }
            if (in.ticks % 20 == 1 && !options.actionBar().isBlank()) {
                p.sendActionBar(Text.parse(options.actionBar()));
            }
        }
    }

    // ---- The hotbar -------------------------------------------------------------------------

    private record Button(int slot, String id, Material icon, String name, Kind kind) {
    }

    private static final List<Button> BUTTONS = List.of(
            new Button(0, "hats", Material.LEATHER_HELMET, "<yellow><bold>Hats", Kind.HAT),
            new Button(1, "pets", Material.LEAD, "<green><bold>Pets", Kind.PET),
            new Button(2, "trails", Material.BLAZE_POWDER, "<light_purple><bold>Trails", Kind.TRAIL),
            new Button(3, "arrows", Material.SPECTRAL_ARROW, "<gold><bold>Arrow Trails", Kind.ARROW),
            new Button(4, "win", Material.FIREWORK_ROCKET, "<yellow><bold>Win effects", Kind.WIN),
            new Button(5, "kill", Material.GRAY_DYE, "<red><bold>Kill effects", Kind.KILL),
            new Button(6, "cages", Material.GLASS, "<aqua><bold>Cages", Kind.CAGE),
            new Button(7, "chat", Material.LIGHT_BLUE_DYE, "<aqua><bold>Chat Colours", Kind.CHAT),
            new Button(8, "leave", Material.OAK_DOOR, "<red><bold>Leave the wardrobe", null));

    private void giveButtons(Player p) {
        for (Button b : BUTTONS) {
            if (b.kind() == Kind.CHAT && module.settings().chatColors().isEmpty()) {
                continue;
            }
            ItemStack item = Items.item(b.icon(), b.name(), List.of(b.kind() == null ? "<gray>Or press SHIFT." : "<highlight>» Click to open"),
                    TagResolver.empty());
            item.editMeta(meta -> meta.getPersistentDataContainer().set(button, PersistentDataType.STRING, b.id()));
            p.getInventory().setItem(b.slot(), item);
        }
        p.getInventory().setHeldItemSlot(0);
    }

    private String buttonOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(button, PersistentDataType.STRING);
    }

    private void press(Player p, String id) {
        if (id.equals("leave")) {
            leave(p, true);
            return;
        }
        for (Button b : BUTTONS) {
            if (b.id().equals(id) && b.kind() != null) {
                module.openPage(p, b.kind());
                return;
            }
        }
    }

    // ---- Keeping them in place --------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(PlayerMoveEvent event) {
        if (inside.containsKey(event.getPlayer().getUniqueId()) && event.hasChangedPosition()) {
            Location to = event.getFrom().clone();
            to.setYaw(event.getTo().getYaw());
            to.setPitch(event.getTo().getPitch());
            event.setTo(to);
        }
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        Player p = event.getPlayer();
        if (event.isSneaking() && inside.containsKey(p.getUniqueId())) {
            plugin.getServer().getScheduler().runTask(plugin, () -> leave(p, true));
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        if (!inside.containsKey(p.getUniqueId())) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() == org.bukkit.event.block.Action.PHYSICAL) {
            return;
        }
        String id = buttonOf(event.getItem());
        if (id != null) {
            press(p, id);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (inside.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteractAt(PlayerInteractAtEntityEvent event) {
        if (inside.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p) || !inside.containsKey(p.getUniqueId())) {
            return;
        }
        if (event.getClickedInventory() == p.getInventory() || event.getClick() == org.bukkit.event.inventory.ClickType.NUMBER_KEY
                || event.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND || event.isShiftClick()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player p && inside.containsKey(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrop(PlayerDropItemEvent event) {
        if (inside.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (inside.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && inside.containsKey(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && inside.containsKey(p.getUniqueId())) {
            event.setCancelled(true);
        }
        if (event instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Player d && inside.containsKey(d.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onHunger(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player p && inside.containsKey(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (!inside.containsKey(p.getUniqueId())) {
            return;
        }
        String label = event.getMessage().length() > 1 ? event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT) : "";
        int colon = label.indexOf(':');
        if (colon >= 0) {
            label = label.substring(colon + 1);
        }
        if (!options.allowedCommands().contains(label)) {
            event.setCancelled(true);
            plugin.messages().send(p, "cosmetics.wardrobe-blocked");
        }
    }

    /** Someone else moves a player who is in the wardrobe (a /tp, a game): they leave it first, with their items back. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!moving && inside.containsKey(event.getPlayer().getUniqueId())) {
            leave(event.getPlayer(), false);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        leave(event.getPlayer(), true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        // The server stopped (or crashed) while they were in the wardrobe: their items and place come back.
        if (sessions.has(p.getUniqueId())) {
            Pos where = sessions.end(p);
            if (where != null && where.location() != null) {
                p.teleport(where.location());
            }
        }
        for (ItemStack item : p.getInventory().getContents()) {
            if (buttonOf(item) != null) {
                p.getInventory().remove(item);
            }
        }
        for (Player in : players()) {
            in.hidePlayer(plugin, p);
            p.hidePlayer(plugin, in);
        }
    }
}
