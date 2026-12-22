package com.phuwmc.core.minigames.sabotage;

import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.MatchState;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bodies, reports, the emergency button, and the meeting they lead to: everyone alive is brought
 * together and held, talks, votes in a menu, and the player with the most votes is ejected.
 */
final class Meetings implements Listener {

    private enum Phase { INTRO, DISCUSSION, VOTING, RESULT }

    /** Where someone fell: what marks it, what is clicked to report it, who it was and when. */
    private record Body(UUID victim, String name, ItemDisplay marker, Interaction touch, long at) {
    }

    private static final Material BALLOT = Material.PAPER;

    private final SabotageMatch match;
    private final MinigamesModule minigames;
    private final SabotageGame.Meeting cfg;
    private final List<Body> bodies = new ArrayList<>();
    private final Map<UUID, Integer> called = new HashMap<>();
    private final Map<UUID, UUID> votes = new HashMap<>();
    private final BossBar bar = BossBar.bossBar(Text.parse("<white>Meeting"), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
    private Phase phase;
    private int left;
    private int phaseLength = 1;
    /** The match second before which no meeting can be called. */
    private int quietUntil;
    private boolean listening;

    Meetings(SabotageMatch match, MinigamesModule minigames, SabotageGame.Meeting cfg) {
        this.match = match;
        this.minigames = minigames;
        this.cfg = cfg;
    }

    void start() {
        if (!listening) {
            listening = true;
            Bukkit.getPluginManager().registerEvents(this, minigames.plugin());
        }
        quietUntil = cfg.firstAfter();
    }

    boolean on() {
        return phase != null;
    }

    // ---- Bodies ---------------------------------------------------------------------------

    /** Someone was eliminated here: their head lies on the floor, and a click on it reports them. */
    void fell(Player victim) {
        Location at = victim.getLocation().clone();
        at.setPitch(0f);
        if (at.getWorld() == null) {
            return;
        }
        String name = match.names().getOrDefault(victim.getUniqueId(), victim.getName());
        ItemStack head = Items.head(victim.getUniqueId(), name, "<white>" + name, List.of(), TagResolver.empty());
        ItemDisplay marker = at.getWorld().spawn(at.clone().add(0, 0.28, 0), ItemDisplay.class, d -> {
            d.setItemStack(head);
            d.setPersistent(false);
            d.addScoreboardTag("phuwmc_sabotage_body");
            d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.Quaternionf().rotateX((float) Math.toRadians(90)),
                    new org.joml.Vector3f(1.1f, 1.1f, 1.1f), new org.joml.Quaternionf()));
        });
        Interaction touch = at.getWorld().spawn(at, Interaction.class, i -> {
            i.setInteractionWidth(1.3f);
            i.setInteractionHeight(0.9f);
            i.setResponsive(true);
            i.setPersistent(false);
            i.addScoreboardTag("phuwmc_sabotage_body");
        });
        bodies.add(new Body(victim.getUniqueId(), name, marker, touch, System.currentTimeMillis()));
    }

    private void clearBodies() {
        for (Body b : bodies) {
            b.marker().remove();
            b.touch().remove();
        }
        bodies.clear();
    }

    // TEMPORARY (finding a test failure): what the server is told of clicks in a Sabotage match.
    @EventHandler(priority = EventPriority.MONITOR)
    public void debugBlock(org.bukkit.event.player.PlayerInteractEvent event) {
        if (match.names().containsKey(event.getPlayer().getUniqueId())) {
            minigames.plugin().getLogger().info("[sabdebug] block " + event.getPlayer().getName() + " " + event.getAction() + " " + event.getHand()
                    + " " + (event.getClickedBlock() == null ? null : event.getClickedBlock().getLocation().toVector()) + " item=" + event.getItem()
                    + " ghost=" + com.phuwmc.core.minigames.framework.Ghosts.is(event.getPlayer()) + " alive=" + match.isAlive(event.getPlayer().getUniqueId())
                    + " state=" + match.state() + " used=" + minigames.wasClickUsed(event.getPlayer().getUniqueId()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void debugEntity(PlayerInteractEntityEvent event) {
        if (match.names().containsKey(event.getPlayer().getUniqueId())) {
            minigames.plugin().getLogger().info("[sabdebug] entity " + event.getPlayer().getName() + " " + event.getHand() + " " + event.getRightClicked().getType()
                    + " bodies=" + bodies.size() + " alive=" + match.isAlive(event.getPlayer().getUniqueId()) + " state=" + match.state() + " on=" + on());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTouch(PlayerInteractEntityEvent event) {
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) {
            return;
        }
        Entity clicked = event.getRightClicked();
        for (Body b : bodies) {
            if (b.touch().equals(clicked)) {
                event.setCancelled(true);
                Player p = event.getPlayer();
                if (match.isAlive(p.getUniqueId()) && match.state() == MatchState.RUNNING && !on()) {
                    long ago = (System.currentTimeMillis() - b.at()) / 1000L;
                    call(p, b.name(), Votes.evidence(ago, cfg.fresh(), cfg.recent()));
                }
                return;
            }
        }
    }

    /** A click on the emergency button. True = it was the button. */
    boolean button(Player p, int second) {
        if (on() || !match.isAlive(p.getUniqueId())) {
            return true;
        }
        if (second < quietUntil) {
            p.sendActionBar(Text.parse("<gray>The button can be used in <white>" + (quietUntil - second) + "s"));
            return true;
        }
        if (called.getOrDefault(p.getUniqueId(), 0) >= cfg.callsEach()) {
            p.sendActionBar(Text.parse("<gray>You have already used the button."));
            return true;
        }
        called.merge(p.getUniqueId(), 1, Integer::sum);
        call(p, null, null);
        return true;
    }

    // ---- The meeting ----------------------------------------------------------------------

    private void call(Player by, String body, Votes.Evidence evidence) {
        votes.clear();
        clearBodies();
        for (Player p : match.online()) {
            p.closeInventory();
            p.showBossBar(bar);
            match.title(p, body == null ? "<#FF5555><bold>EMERGENCY MEETING" : "<#FF5555><bold>BODY REPORTED",
                    "<gray>" + (body == null ? "Called by " + by.getName() : by.getName() + " found " + body), 60);
            p.playSound(p.getLocation(), Sound.BLOCK_BELL_USE, 1f, 0.6f);
        }
        if (body == null) {
            match.tell("minigames.sabotage.meeting-called", Placeholder.unparsed("player", by.getName()));
        } else {
            match.tell("minigames.sabotage.body-reported", Placeholder.unparsed("player", by.getName()), Placeholder.unparsed("body", body),
                    Placeholder.unparsed("evidence", evidence.words));
        }
        int seat = 0;
        for (Player p : match.alivePlayers()) {
            Location to = match.seat(++seat);
            if (to != null) {
                minigames.move(p, to);
            }
            match.freeze(p, cfg.intro() + cfg.discussion() + cfg.voting() + cfg.result() + 2);
        }
        match.meetingBegan();
        enter(Phase.INTRO, cfg.intro());
    }

    private void enter(Phase next, int seconds) {
        phase = next;
        left = Math.max(1, seconds);
        phaseLength = left;
        if (next == Phase.DISCUSSION) {
            match.tell("minigames.sabotage.discuss", Placeholder.unparsed("seconds", String.valueOf(seconds)));
        } else if (next == Phase.VOTING) {
            match.tell("minigames.sabotage.vote", Placeholder.unparsed("seconds", String.valueOf(seconds)));
            for (Player p : match.alivePlayers()) {
                p.getInventory().setItem(4, Items.item(BALLOT, "<white>Vote", List.of("<gray>Right-click to choose"), TagResolver.empty()));
                ballot(p);
            }
        }
        paint();
    }

    private void paint() {
        String what = switch (phase) {
            case INTRO -> "Meeting";
            case DISCUSSION -> "Talk it over";
            case VOTING -> "Vote";
            case RESULT -> "The result";
        };
        bar.name(Text.parse("<white>" + what + " <gray>" + left + "s"));
        bar.progress(Math.max(0f, Math.min(1f, left / (float) phaseLength)));
    }

    /** Once a second while a meeting is on. */
    void tick() {
        if (phase == null) {
            return;
        }
        left--;
        if (phase == Phase.VOTING && votes.size() >= match.alive().size()) {
            left = 0; // everyone has voted
        }
        if (left > 0) {
            paint();
            return;
        }
        switch (phase) {
            case INTRO -> enter(Phase.DISCUSSION, cfg.discussion());
            case DISCUSSION -> enter(Phase.VOTING, cfg.voting());
            case VOTING -> result();
            case RESULT -> end();
        }
    }

    /** The ballot: the heads of everyone alive, and a way to skip. */
    private void ballot(Player p) {
        if (phase != Phase.VOTING || !match.isAlive(p.getUniqueId()) || votes.containsKey(p.getUniqueId())) {
            return;
        }
        List<UUID> alive = new ArrayList<>(match.alive());
        alive.sort(java.util.Comparator.comparing(id -> match.names().getOrDefault(id, "")));
        int rows = Math.max(2, (alive.size() + 8) / 9 + 1);
        Menu menu = new Menu(p, rows, Text.parse("<dark_gray>Who is the Saboteur?"));
        for (int i = 0; i < alive.size(); i++) {
            UUID target = alive.get(i);
            String name = match.names().getOrDefault(target, "?");
            menu.set(i, Items.head(target, name, "<white>" + name, List.of(target.equals(p.getUniqueId()) ? "<gray>This is you" : "<gray>Click to vote for them"),
                    TagResolver.empty()), (who, click) -> cast(who, target));
        }
        menu.set(rows * 9 - 1, Items.item(Material.BARRIER, "<white>Skip", List.of("<gray>Vote for nobody"), TagResolver.empty()), (who, click) -> cast(who, null));
        menu.open(p);
    }

    /** One vote each, by someone alive, for someone alive (or nobody), while the vote is open: checked here, whatever the menu showed. */
    private void cast(Player voter, UUID target) {
        UUID id = voter.getUniqueId();
        if (phase != Phase.VOTING || !match.isAlive(id) || votes.containsKey(id) || target != null && !match.isAlive(target)) {
            return;
        }
        votes.put(id, target);
        voter.closeInventory();
        voter.getInventory().remove(BALLOT);
        voter.playSound(voter.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
        minigames.plugin().messages().send(voter, target == null ? "minigames.sabotage.voted-skip" : "minigames.sabotage.voted",
                Placeholder.unparsed("player", target == null ? "" : match.names().getOrDefault(target, "?")));
        match.tell("minigames.sabotage.votes-in", Placeholder.unparsed("done", String.valueOf(votes.size())),
                Placeholder.unparsed("total", String.valueOf(match.alive().size())));
    }

    /** The ballot item reopens the menu. True = it was the ballot. */
    boolean used(Player p) {
        if (p.getInventory().getItemInMainHand().getType() != BALLOT || phase != Phase.VOTING) {
            return false;
        }
        ballot(p);
        return true;
    }

    private void result() {
        for (Player p : match.alivePlayers()) {
            p.closeInventory();
            p.getInventory().remove(BALLOT);
        }
        UUID out = Votes.ejected(votes);
        if (cfg.votesPublic()) {
            for (Map.Entry<UUID, UUID> v : votes.entrySet()) {
                match.tell("minigames.sabotage.vote-shown", Placeholder.unparsed("voter", match.names().getOrDefault(v.getKey(), "?")),
                        Placeholder.unparsed("player", v.getValue() == null ? "nobody" : match.names().getOrDefault(v.getValue(), "?")));
            }
        }
        if (out == null) {
            match.tell("minigames.sabotage.nobody-ejected");
        } else {
            String name = match.names().getOrDefault(out, "?");
            match.tell(cfg.revealsRole() ? (match.saboteur(out) ? "minigames.sabotage.ejected-saboteur" : "minigames.sabotage.ejected-personnel")
                    : "minigames.sabotage.ejected", Placeholder.unparsed("player", name), Placeholder.unparsed("votes", String.valueOf(Votes.votesFor(votes, out))));
        }
        for (Player p : match.online()) {
            match.title(p, out == null ? "<white><bold>NOBODY" : "<white><bold>" + match.names().getOrDefault(out, "?"),
                    out == null ? "<gray>was ejected" : "<gray>was ejected", 50);
        }
        enter(Phase.RESULT, cfg.result());
        ejecting = out;
    }

    private UUID ejecting;

    private void end() {
        phase = null;
        for (Player p : match.online()) {
            p.hideBossBar(bar);
        }
        for (Player p : match.alivePlayers()) {
            match.thaw(p);
        }
        quietUntil = match.secondsPlayed() + cfg.cooldown();
        UUID out = ejecting;
        ejecting = null;
        match.meetingEnded();
        if (out != null) {
            Player p = Bukkit.getPlayer(out);
            if (p != null && match.isAlive(out)) {
                match.eject(p);
            }
        }
    }

    /** Once a second outside a meeting: a little dust over each body, so it is noticed. */
    void dust() {
        for (Body b : bodies) {
            Location at = b.touch().getLocation();
            if (at.getWorld() != null) {
                at.getWorld().spawnParticle(Particle.DUST, at.clone().add(0, 0.5, 0), 4, 0.3, 0.2, 0.3, 0, new Particle.DustOptions(org.bukkit.Color.fromRGB(0x8A, 0x10, 0x10), 1.1f));
            }
        }
    }

    void close() {
        if (listening) {
            HandlerList.unregisterAll(this);
            listening = false;
        }
        clearBodies();
        phase = null;
        for (Player p : match.online()) {
            p.hideBossBar(bar);
            p.getInventory().remove(BALLOT);
        }
    }
}
