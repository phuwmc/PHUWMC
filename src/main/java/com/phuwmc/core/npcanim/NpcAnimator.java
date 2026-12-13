package com.phuwmc.core.npcanim;

import com.phuwmc.core.PHUWMCCore;
import de.oliver.fancynpcs.api.FancyNpcsPlugin;
import de.oliver.fancynpcs.api.Npc;
import de.oliver.fancynpcs.api.NpcAttribute;
import de.oliver.fancynpcs.api.NpcData;
import de.oliver.fancynpcs.api.actions.ActionTrigger;
import de.oliver.fancynpcs.api.actions.NpcAction;
import de.oliver.fancynpcs.api.actions.executor.ActionExecutionContext;
import de.oliver.fancynpcs.api.actions.executor.ActionExecutor;
import de.oliver.fancynpcs.api.events.NpcModifyEvent;
import de.oliver.fancynpcs.api.events.NpcSpawnEvent;
import de.oliver.fancynpcs.api.events.NpcsLoadedEvent;
import de.oliver.fancynpcs.api.skins.SkinData;
import kr.toxicity.model.api.BetterModel;
import kr.toxicity.model.api.animation.AnimationIterator;
import kr.toxicity.model.api.animation.AnimationModifier;
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter;
import kr.toxicity.model.api.data.renderer.ModelRenderer;
import kr.toxicity.model.api.manager.ProfileManager;
import kr.toxicity.model.api.platform.PlatformPlayer;
import kr.toxicity.model.api.profile.ModelProfile;
import kr.toxicity.model.api.profile.ModelProfileInfo;
import kr.toxicity.model.api.profile.ModelProfileSkin;
import kr.toxicity.model.api.tracker.DummyTracker;
import kr.toxicity.model.api.tracker.ModelScaler;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Vector;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * The part of the NPC animations that talks to FancyNpcs and BetterModel. Only loaded when both are
 * installed, so PHUWMC runs fine without them.
 *
 * <p>Each animated NPC gets a BetterModel player model (a "dummy" model with no entity under it) at the
 * NPC's place, wearing the NPC's skin, looping its idle animation for everyone. The FancyNpcs NPC is
 * made invisible (not saved: it comes back if PHUWMC is removed) but stays clickable. A greeting is a
 * per-player animation on the same model, so only the player who looked sees it.
 */
final class NpcAnimator implements Listener {

    static final String ACTION = "phuwmc_animation";

    /** An NPC shown as a model. */
    private static final class Animated {
        final String id;
        Npc npc;
        String name;
        NpcAnimSettings.NpcConf conf;
        DummyTracker tracker;
        String skin;
        Location loc;
        String idle;
        float scale = 1;
        /** The scale the model was last given (1 when it is new). */
        float modelScale = 1;
        boolean hidden;
        final Set<UUID> viewers = new HashSet<>();

        Animated(String id) {
            this.id = id;
        }
    }

    /** A greeting that is playing, for its particles: for the one player who looked, or (everyone) for all who see the NPC. */
    private record Playing(UUID player, Animated npc, NpcAnimInfo.Anim anim, double speed, long start, double[] last, boolean everyone) {
    }

    /** Where a player's crosshair has been resting. */
    private static final class Look {
        final String npc;
        final long since;
        boolean done;

        Look(String npc, long since) {
            this.npc = npc;
            this.since = since;
        }
    }

    private final PHUWMCCore plugin;
    private final NpcAnimInfo info;
    private NpcAnimSettings settings;
    private final Map<String, Animated> animated = new HashMap<>();
    private final Map<UUID, Look> looks = new HashMap<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final List<Playing> playing = new ArrayList<>();
    private NpcAction action;
    private long tick;
    private boolean warnedNoModel;
    private boolean askedReload;
    private long nextSync;

    NpcAnimator(PHUWMCCore plugin, NpcAnimInfo info, NpcAnimSettings settings) {
        this.plugin = plugin;
        this.info = info;
        this.settings = settings;
    }

    void start() {
        action = new NpcAction(ACTION, true) {
            @Override
            public void execute(ActionExecutionContext context, String value) {
                // FancyNpcs runs actions on its own thread.
                Player player = context.getPlayer();
                Npc npc = context.getNpc();
                if (player == null || value == null || value.isBlank()) {
                    return;
                }
                String[] parts = value.trim().split("\\s+");
                Double speed = null;
                if (parts.length > 1) {
                    try {
                        speed = Double.parseDouble(parts[1]);
                    } catch (NumberFormatException ignored) {
                        // the animation's own speed
                    }
                }
                Double s = speed;
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        play(player, npc, parts[0], s, false);
                    }
                });
            }
        };
        FancyNpcsPlugin.get().getActionManager().registerAction(action);
    }

    void settings(NpcAnimSettings settings) {
        this.settings = settings;
        nextSync = 0;
    }

    void stop() {
        if (action != null) {
            try {
                FancyNpcsPlugin.get().getActionManager().unregisterAction(action);
            } catch (RuntimeException | LinkageError ignored) {
                // FancyNpcs is stopping too
            }
        }
        for (Animated a : List.copyOf(animated.values())) {
            drop(a);
        }
        animated.clear();
        playing.clear();
        looks.clear();
    }

    /** Every tick. */
    void tick() {
        tick++;
        if (tick >= nextSync) {
            nextSync = tick + 40;
            try {
                sync();
            } catch (RuntimeException | LinkageError e) {
                plugin.getLogger().log(Level.WARNING, "[NPC animations] Could not update the NPC models", e);
            }
        }
        if (tick % 20 == 0) {
            try {
                viewers();
            } catch (RuntimeException | LinkageError e) {
                plugin.getLogger().log(Level.WARNING, "[NPC animations] Could not show the NPC models", e);
            }
        }
        if (!settings.enabled()) {
            return;
        }
        if (tick % 2 == 0) {
            looks();
        }
        effects();
    }

    // ---- Which NPCs are animated ----

    private void sync() {
        if (!modelLoaded()) {
            noModel();
        } else if (warnedNoModel) {
            warnedNoModel = false;
            plugin.getLogger().info("[NPC animations] BetterModel has loaded the NPC model.");
        }
        Set<String> seen = new HashSet<>();
        if (settings.enabled()) {
            for (Npc npc : FancyNpcsPlugin.get().getNpcManager().getAllNpcs()) {
                NpcData data = npc.getData();
                if (data.getType() != EntityType.PLAYER || data.getLocation() == null || data.getLocation().getWorld() == null) {
                    continue;
                }
                NpcAnimSettings.NpcConf conf = settings.npcs().get(data.getName().toLowerCase(Locale.ROOT));
                if (conf == null && !hasAction(data)) {
                    continue;
                }
                if (conf == null) {
                    conf = new NpcAnimSettings.NpcConf(data.getName(), "guard", List.of(), Double.NaN);
                }
                seen.add(data.getId());
                update(npc, data, conf);
            }
        }
        for (Iterator<Animated> it = animated.values().iterator(); it.hasNext(); ) {
            Animated a = it.next();
            if (!seen.contains(a.id)) {
                drop(a);
                it.remove();
            }
        }
    }

    private static boolean hasAction(NpcData data) {
        Map<ActionTrigger, List<NpcAction.NpcActionData>> all = data.getActions();
        if (all == null) {
            return false;
        }
        for (List<NpcAction.NpcActionData> list : all.values()) {
            for (NpcAction.NpcActionData d : list) {
                if (d.action() != null && isOurs(d.action())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isOurs(NpcAction a) {
        // Actions loaded before PHUWMC registered its type show as "phuwmc_animation (unknown)" and still run it.
        String name = a.getName();
        return name != null && (name.equals(ACTION) || name.startsWith(ACTION + " "));
    }

    private void update(Npc npc, NpcData data, NpcAnimSettings.NpcConf conf) {
        Animated a = animated.computeIfAbsent(data.getId(), Animated::new);
        a.conf = conf;
        a.name = data.getName();
        String skin = skinOf(data);
        Location loc = data.getLocation().clone();
        loc.setPitch(0);
        float scale = data.getScale() > 0 ? data.getScale() : 1;
        boolean rebuild = a.tracker == null || a.tracker.isClosed() || a.npc != npc || !Objects.equals(a.skin, skin)
                || a.loc == null || a.loc.getWorld() != loc.getWorld();
        if (a.npc != npc) {
            a.hidden = false;
        }
        a.npc = npc;
        a.scale = scale;
        if (rebuild) {
            close(a);
            ModelRenderer renderer = BetterModel.limb(info.model()).orElse(null);
            if (renderer == null) {
                noModel();
                return;
            }
            a.skin = skin;
            a.loc = loc;
            ModelProfileSkin profileSkin = ModelProfileSkin.EMPTY;
            if (skin != null) {
                try {
                    profileSkin = BetterModel.platform().manager(ProfileManager.class).skin(skin);
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("[NPC animations] The skin of NPC " + a.name + " could not be read (" + e.getMessage() + "); it shows as Steve.");
                }
            }
            UUID profileId = UUID.nameUUIDFromBytes(("phuwmc-npc:" + a.id).getBytes(StandardCharsets.UTF_8));
            a.tracker = renderer.create(BukkitAdapter.adapt(loc), ModelProfile.of(new ModelProfileInfo(profileId, "phuwmcnpc"), profileSkin));
            a.idle = null;
            a.modelScale = 1;
            a.viewers.clear();
        } else if (!sameSpot(a.loc, loc)) {
            a.loc = loc;
            a.tracker.location(BukkitAdapter.adapt(loc));
        }
        if (a.modelScale != scale) {
            // The NPC's own size (/npc scale): the model is drawn as big as the NPC was.
            a.modelScale = scale;
            a.tracker.scaler(ModelScaler.value(scale));
        }
        if (!Objects.equals(a.idle, conf.idle())) {
            a.idle = conf.idle();
            if (a.idle != null) {
                double speed = settings.speedFor(a.idle, conf, null);
                a.tracker.animate(a.idle, AnimationModifier.builder().type(AnimationIterator.Type.LOOP).speed((float) speed)
                        .start(blendTicks()).end(blendTicks()).build());
            }
        }
        if (!a.hidden) {
            setInvisible(npc, true);
            a.hidden = true;
        }
    }

    private static boolean sameSpot(Location a, Location b) {
        return a != null && a.getWorld() == b.getWorld() && a.distanceSquared(b) < 1.0E-6 && Math.abs(a.getYaw() - b.getYaw()) < 0.01;
    }

    private static String skinOf(NpcData data) {
        SkinData skin = data.getSkinData();
        if (skin == null || !skin.hasTexture()) {
            return null;
        }
        String value = skin.getTextureValue();
        return value == null || value.isBlank() ? null : value;
    }

    boolean modelLoaded() {
        return BetterModel.limb(info.model()).isPresent();
    }

    private void noModel() {
        if (!warnedNoModel) {
            warnedNoModel = true;
            plugin.getLogger().warning("[NPC animations] BetterModel has no player model called " + info.model()
                    + " yet. PHUWMC put it in plugins/BetterModel/players/; check that module.player-animation is true in"
                    + " plugins/BetterModel/config.yml.");
        }
        if (!askedReload && NpcAnimationsModule.modelFile(plugin) != null) {
            // The file arrived after BetterModel had loaded its models (the first start with PHUWMC's model): load it now.
            askedReload = true;
            plugin.getLogger().info("[NPC animations] Asking BetterModel to reload so it loads the NPC model.");
            plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), "bettermodel reload");
        }
    }

    private int blendTicks() {
        return Math.max(1, (int) Math.round(settings.blend() * 20));
    }

    /** Shows each model to players near it, and takes it away from players who left. */
    private void viewers() {
        double range = settings.viewRange() * settings.viewRange();
        for (Animated a : animated.values()) {
            if (a.tracker == null || a.tracker.isClosed() || a.loc == null) {
                continue;
            }
            Set<UUID> now = new HashSet<>();
            for (Player p : a.loc.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(a.loc) <= range) {
                    now.add(p.getUniqueId());
                    if (!a.viewers.contains(p.getUniqueId())) {
                        PlatformPlayer pp = BukkitAdapter.adapt(p);
                        if (!a.tracker.isSpawned(pp)) {
                            a.tracker.spawn(pp);
                        }
                        a.viewers.add(p.getUniqueId());
                    }
                }
            }
            for (Iterator<UUID> it = a.viewers.iterator(); it.hasNext(); ) {
                UUID id = it.next();
                if (!now.contains(id)) {
                    it.remove();
                    Player p = plugin.getServer().getPlayer(id);
                    if (p != null) {
                        a.tracker.remove(BukkitAdapter.adapt(p));
                    }
                }
            }
        }
    }

    private void close(Animated a) {
        if (a.tracker != null) {
            try {
                if (!a.tracker.isClosed()) {
                    a.tracker.close();
                }
            } catch (RuntimeException | LinkageError ignored) {
                // BetterModel is stopping
            }
            a.tracker = null;
        }
        a.viewers.clear();
        playing.removeIf(p -> p.npc() == a);
    }

    private void drop(Animated a) {
        close(a);
        if (a.hidden && a.npc != null) {
            setInvisible(a.npc, false);
        }
        a.hidden = false;
    }

    /** Hides or shows the FancyNpcs NPC, without saving it (unless the NPC was set invisible in FancyNpcs itself). */
    private void setInvisible(Npc npc, boolean invisible) {
        try {
            NpcAttribute attr = FancyNpcsPlugin.get().getAttributeManager().getAttributeByName(EntityType.PLAYER, "invisible");
            if (attr == null) {
                return;
            }
            String value = String.valueOf(invisible);
            if (!invisible) {
                for (Map.Entry<NpcAttribute, String> e : npc.getData().getAttributes().entrySet()) {
                    if ("invisible".equals(e.getKey().getName())) {
                        value = e.getValue();
                    }
                }
            }
            attr.apply(npc, value);
            npc.updateForAll();
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().warning("[NPC animations] Could not " + (invisible ? "hide" : "show") + " the FancyNpcs NPC: " + e);
        }
    }

    @EventHandler
    public void onNpcSpawn(NpcSpawnEvent event) {
        // FancyNpcs may spawn NPCs off the main thread: look at it on the main thread, a moment later.
        Npc npc = event.getNpc();
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Animated a = animated.get(npc.getData().getId());
            if (a == null || !a.hidden || a.npc != npc || !player.isOnline()) {
                return;
            }
            // The NPC may have been made again since it was hidden: hide it for this player.
            try {
                NpcAttribute attr = FancyNpcsPlugin.get().getAttributeManager().getAttributeByName(EntityType.PLAYER, "invisible");
                if (attr != null) {
                    attr.apply(npc, "true");
                    npc.update(player);
                }
            } catch (RuntimeException | LinkageError ignored) {
                // shown as it is
            }
        }, 2);
    }

    @EventHandler
    public void onNpcModify(NpcModifyEvent event) {
        Animated a = animated.get(event.getNpc().getData().getId());
        if (a != null) {
            a.hidden = false; // hide again after the change
        }
        nextSync = Math.min(nextSync, tick + 3);
    }

    @EventHandler
    public void onNpcsLoaded(NpcsLoadedEvent event) {
        nextSync = Math.min(nextSync, tick + 3);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        looks.remove(id);
        playing.removeIf(p -> p.player().equals(id));
        cooldowns.keySet().removeIf(k -> k.startsWith(id + "|"));
        for (Animated a : animated.values()) {
            a.viewers.remove(id);
        }
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        for (Animated a : animated.values()) {
            if (a.viewers.remove(id) && a.tracker != null && !a.tracker.isClosed()) {
                a.tracker.remove(BukkitAdapter.adapt(event.getPlayer()));
            }
        }
    }

    // ---- Looking at an NPC ----

    private void looks() {
        long lookTicks = Math.round(settings.lookTime() * 20);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            Animated target = lookedAt(p);
            UUID id = p.getUniqueId();
            Look look = looks.get(id);
            if (target == null) {
                looks.remove(id);
                continue;
            }
            if (look == null || !look.npc.equals(target.id)) {
                look = new Look(target.id, tick);
                looks.put(id, look);
            }
            if (look.done && settings.lookAway()) {
                continue;
            }
            if (tick - look.since < lookTicks) {
                continue;
            }
            String key = id + "|" + (settings.cooldownPerNpc() ? target.id : "*");
            Long until = cooldowns.get(key);
            if (until != null && tick < until) {
                continue;
            }
            look.done = true;
            if (greet(p, target)) {
                cooldowns.put(key, tick + Math.round(settings.cooldown() * 20));
            }
        }
    }

    /** The animated NPC under the player's crosshair within reach, or null. */
    private Animated lookedAt(Player p) {
        if (animated.isEmpty() || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
            return null;
        }
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        Animated best = null;
        double bestT = settings.reach();
        for (Animated a : animated.values()) {
            if (a.tracker == null || a.loc == null || a.loc.getWorld() != eye.getWorld()
                    || a.loc.distanceSquared(eye) > (settings.reach() + 3) * (settings.reach() + 3)) {
                continue;
            }
            double half = 0.3 * a.scale;
            double t = NpcLook.ray(eye.getX(), eye.getY(), eye.getZ(), dir.getX(), dir.getY(), dir.getZ(),
                    a.loc.getX() - half, a.loc.getY(), a.loc.getZ() - half, a.loc.getX() + half, a.loc.getY() + 1.8 * a.scale, a.loc.getZ() + half);
            if (t >= 0 && t <= bestT) {
                bestT = t;
                best = a;
            }
        }
        return best;
    }

    /** A player looked at an NPC: its "custom" actions run, or its greeting plays. */
    private boolean greet(Player p, Animated a) {
        List<NpcAction.NpcActionData> custom = a.npc.getData().getActions(ActionTrigger.CUSTOM);
        boolean ours = false;
        if (custom != null) {
            for (NpcAction.NpcActionData d : custom) {
                ours |= d.action() != null && isOurs(d.action());
            }
        }
        if (custom != null && !custom.isEmpty()) {
            ActionExecutor.execute(ActionTrigger.CUSTOM, a.npc, p);
        }
        if (ours) {
            return true;
        }
        List<String> greetings = a.conf.greetings();
        if (greetings.isEmpty()) {
            return custom != null && !custom.isEmpty();
        }
        String pick = greetings.get(ThreadLocalRandom.current().nextInt(greetings.size()));
        return play(p, a.npc, pick, null, false);
    }

    // ---- Playing ----

    /** Plays an animation on an NPC's model for one player. False when it can't (not animated, unknown name). */
    boolean play(Player p, Npc npc, String name, Double speed, boolean force) {
        Animated a = npc == null ? null : animated.get(npc.getData().getId());
        return play(p, a, name, speed, force);
    }

    /** /npcanim play: the nearest animated NPC (within 16 blocks) plays it for the player. */
    String playNearest(Player p, String name, Double speed) {
        Animated best = null;
        double bestD = 16 * 16;
        for (Animated a : animated.values()) {
            if (a.loc != null && a.loc.getWorld() == p.getWorld() && a.tracker != null) {
                double d = a.loc.distanceSquared(p.getLocation());
                if (d < bestD) {
                    bestD = d;
                    best = a;
                }
            }
        }
        if (best == null) {
            return null;
        }
        return play(p, best, name, speed, true) ? best.name : "";
    }

    List<String> animatedNames() {
        List<String> out = new ArrayList<>();
        animated.values().forEach(a -> out.add(a.name + (a.tracker == null ? " (waiting for the model)" : "")));
        return out;
    }

    private boolean play(Player p, Animated a, String name, Double speed, boolean force) {
        NpcAnimInfo.Anim anim = info.get(name);
        if (a == null || a.tracker == null || a.tracker.isClosed() || anim == null) {
            return false;
        }
        UUID id = p.getUniqueId();
        if (!force) {
            for (Playing x : playing) {
                if (x.player().equals(id) && x.npc() == a) {
                    return false; // one greeting at a time
                }
            }
        }
        PlatformPlayer pp = BukkitAdapter.adapt(p);
        if (!a.tracker.isSpawned(pp)) {
            return false;
        }
        boolean everyone = settings.greetEveryone(betterModelVersion());
        if (everyone && !force) {
            for (Playing x : playing) {
                if (x.npc() == a) {
                    return false; // everyone sees this NPC's greeting: it finishes before the next one starts
                }
            }
        }
        double s = settings.speedFor(anim.name(), a.conf, speed);
        AnimationModifier.Builder modifier = AnimationModifier.builder().type(AnimationIterator.Type.PLAY_ONCE)
                .speed((float) s).start(blendTicks()).end(blendTicks());
        if (!everyone) {
            modifier = modifier.player(pp);
        }
        boolean ok = a.tracker.animate(anim.name(), modifier.build());
        if (ok) {
            playing.removeIf(x -> x.npc() == a && (everyone || x.everyone() || x.player().equals(id)));
            playing.add(new Playing(id, a, anim, s, tick, new double[]{-1}, everyone));
        }
        return ok;
    }

    /** The installed BetterModel's version, e.g. "3.8.0". */
    private String betterModelVersion() {
        org.bukkit.plugin.Plugin bm = plugin.getServer().getPluginManager().getPlugin("BetterModel");
        return bm == null ? null : bm.getPluginMeta().getVersion();
    }

    // ---- Particles, for whoever sees the greeting ----

    private void effects() {
        for (Iterator<Playing> it = playing.iterator(); it.hasNext(); ) {
            Playing x = it.next();
            Player p = plugin.getServer().getPlayer(x.player());
            double t = (tick - x.start()) / 20.0 * x.speed();
            boolean gone = x.everyone() ? x.npc().loc == null : p == null || x.npc().loc == null || p.getWorld() != x.npc().loc.getWorld();
            if (gone || t > x.anim().length() + 0.5) {
                it.remove();
                continue;
            }
            double prev = x.last()[0];
            x.last()[0] = t;
            if (x.everyone()) {
                for (UUID viewer : x.npc().viewers) {
                    Player v = plugin.getServer().getPlayer(viewer);
                    if (v != null && v.getWorld() == x.npc().loc.getWorld()) {
                        effects(v, x.npc(), x.anim(), prev, t);
                    }
                }
            } else {
                effects(p, x.npc(), x.anim(), prev, t);
            }
        }
    }

    private static boolean crossed(double at, double prev, double now) {
        return at > prev && at <= now;
    }

    private static boolean within(double[] window, double now) {
        return window != null && now >= window[0] && now <= window[1];
    }

    private void effects(Player p, Animated a, NpcAnimInfo.Anim anim, double prev, double now) {
        Location base = a.loc;
        BlockData ground = groundUnder(base);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (settings.chips()) {
            for (NpcAnimInfo.Hit hit : anim.hits()) {
                if (crossed(hit.time(), prev, now)) {
                    int count = (int) Math.round((hit.points().size() == 1 ? 16 : 12) * hit.power());
                    for (double[] pt : hit.points()) {
                        p.spawnParticle(Particle.BLOCK, at(base, pt[0], Math.max(0.05, pt[1]), pt[2]), count, 0.12, 0.02, 0.12, 0.15, ground);
                    }
                }
            }
        }
        if (settings.slash() && anim.slash() != null && crossed((anim.slash()[0] + anim.slash()[1]) / 2, prev, now)) {
            p.spawnParticle(Particle.SWEEP_ATTACK, at(base, 0.05, 0.8, 0.6), 1, 0, 0, 0, 0);
            p.spawnParticle(Particle.CRIT, at(base, 0.05, 0.8, 0.6), 8, 0.3, 0.3, 0.3, 0.2);
        }
        if (settings.levitation() && within(anim.aura(), now) && (tick & 1) == 0) {
            for (int i = 0; i < 2; i++) {
                particle(p, "ENTITY_EFFECT", at(base, r.nextDouble(-0.35, 0.35), r.nextDouble(0.3, 2.4), r.nextDouble(-0.3, 0.3)), Color.fromRGB(0xCE, 0xFF, 0xFF));
            }
        }
        if (settings.leaves() && within(anim.leaves(), now) && (tick & 1) == 0) {
            for (int i = 0; i < 2; i++) {
                double ang = r.nextDouble(Math.PI * 2), rad = r.nextDouble(0.7, 1.1);
                particle(p, "TINTED_LEAVES", at(base, Math.cos(ang) * rad, r.nextDouble(1.4, 2.1), Math.sin(ang) * rad),
                        Color.fromRGB(0x59 + r.nextInt(-12, 13), 0xAE + r.nextInt(-16, 17), 0x30 + r.nextInt(-8, 9)));
            }
        }
        if (settings.rebuild() && anim.rebuildGone() >= 0) {
            if (crossed(anim.rebuildGone(), prev, now)) {
                p.spawnParticle(Particle.BLOCK, at(base, 0, 1.1, 0), 40, 0.3, 0.5, 0.3, 0.3, ground);
                p.spawnParticle(Particle.POOF, at(base, 0, 1.1, 0), 10, 0.25, 0.4, 0.25, 0.02);
            }
            if (crossed(anim.rebuildGone() + 0.48, prev, now)) {
                for (int i = 0; i < 10; i++) {
                    double ang = r.nextDouble(Math.PI * 2), rad = r.nextDouble(0.3, 1.2);
                    p.spawnParticle(Particle.BLOCK, at(base, Math.cos(ang) * rad, 0.05, Math.sin(ang) * rad), 4, 0.05, 0.02, 0.05, 0.1, ground);
                }
            }
            double[] heights = {0.4, 1.0, 1.2, 1.6};
            for (int i = 0; i < anim.rebuildBack().length; i++) {
                if (crossed(anim.rebuildBack()[i], prev, now)) {
                    p.spawnParticle(Particle.BLOCK, at(base, 0, heights[Math.min(i, heights.length - 1)], 0), 10, 0.2, 0.15, 0.2, 0.1, ground);
                }
            }
        }
    }

    /** A point next to the NPC: blocks to its right, up, and in front of it. */
    private static Location at(Location base, double right, double up, double forward) {
        double yaw = Math.toRadians(base.getYaw());
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);
        double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
        return base.clone().add(rx * right + fx * forward, up, rz * right + fz * forward);
    }

    private static BlockData groundUnder(Location loc) {
        Block b = loc.clone().add(0, -0.05, 0).getBlock();
        if (!b.getType().isSolid()) {
            b = b.getRelative(0, -1, 0);
        }
        return b.getType().isSolid() ? b.getBlockData() : Material.STONE.createBlockData();
    }

    /** Particles that need a colour, looked up by name so an older server just skips them. */
    private static void particle(Player p, String name, Location at, Color color) {
        Particle particle = org.bukkit.Registry.PARTICLE_TYPE.get(org.bukkit.NamespacedKey.minecraft(name.toLowerCase(Locale.ROOT)));
        if (particle == null) {
            return;
        }
        Class<?> type = particle.getDataType();
        if (type == Color.class) {
            p.spawnParticle(particle, at, 1, 0, 0, 0, 0, color);
        } else if (type == Void.class) {
            p.spawnParticle(particle, at, 1, 0, 0, 0, 0);
        }
    }
}
