package com.phuwmc.core.deathmessages;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.projectiles.ProjectileSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Custom death messages (death-messages.yml). Each death is put in one category from its
 * damage type (fall, lava, drowning...) and who caused it (a player or a mob), and one of that
 * category's messages is picked at random. The message replaces Minecraft's own on the death
 * event, so there is exactly one message, the console logs it and chat bridges (DiscordSRV)
 * still see it. Messages are MiniMessage with HEX colours, :glyph: shortcodes from the PHUWMC
 * glyph registry, ordinary Unicode, PHUWMC %placeholders% (for the player who died) and
 * {player} {killer} {weapon} {death_cause}.
 */
public final class DeathMessagesModule extends Module implements Listener {

    public static final String USE = "phuwmc.deathmessages";

    /** One category: the damage types it covers, its display name and its messages. */
    public record Category(String id, String name, Set<String> damageTypes, List<String> messages, List<String> withKiller) {
    }

    public record Settings(boolean vanillaWhenEmpty, String noWeapon, String unknownKiller,
                           Map<String, Category> categories, Map<String, List<String>> mobs) {

        static final List<String> ATTACK = List.of("player", "player-ranged", "mob", "mob-ranged");

        static Settings from(Cfg c) {
            Map<String, Category> categories = new LinkedHashMap<>();
            Set<String> ids = new LinkedHashSet<>();
            ConfigurationSection bundled = c.bundled() == null ? null : c.bundled().getConfigurationSection("categories");
            ConfigurationSection user = c.user().getConfigurationSection("categories");
            if (bundled != null) {
                ids.addAll(bundled.getKeys(false));
            }
            if (user != null) {
                ids.addAll(user.getKeys(false));
            }
            for (String id : ids) {
                ConfigurationSection s = user != null && user.isConfigurationSection(id) ? user.getConfigurationSection(id)
                        : bundled == null ? null : bundled.getConfigurationSection(id);
                if (s == null) {
                    c.warn("categories." + id + " should be a section with name, damage-types and messages.");
                    continue;
                }
                Set<String> types = new LinkedHashSet<>();
                for (String t : s.getStringList("damage-types")) {
                    types.add(t.toLowerCase(Locale.ROOT).replace("minecraft:", "").trim());
                }
                String key = id.toLowerCase(Locale.ROOT);
                categories.put(key, new Category(key, s.getString("name", id), java.util.Collections.unmodifiableSet(types),
                        lines(s, "messages"), lines(s, "with-killer")));
            }
            if (!categories.containsKey("other")) {
                c.warn("death-messages.yml has no \"other\" category; deaths that fit no category keep Minecraft's message.");
            }
            Map<String, List<String>> mobs = new LinkedHashMap<>();
            ConfigurationSection mobSection = c.user().isConfigurationSection("mobs") ? c.user().getConfigurationSection("mobs")
                    : c.bundled() == null ? null : c.bundled().getConfigurationSection("mobs");
            if (mobSection != null) {
                for (String mob : mobSection.getKeys(false)) {
                    List<String> lines = lines(mobSection, mob);
                    if (!lines.isEmpty()) {
                        mobs.put(mob.toLowerCase(Locale.ROOT).replace("minecraft:", ""), List.copyOf(lines));
                    }
                }
            }
            return new Settings(c.bool("vanilla-when-empty"), c.string("no-weapon"), c.string("unknown-killer"),
                    java.util.Collections.unmodifiableMap(categories), java.util.Collections.unmodifiableMap(mobs));
        }

        private static List<String> lines(ConfigurationSection section, String path) {
            List<String> l = Cfg.linesFrom(section, path);
            return l == null ? List.of() : List.copyOf(l);
        }

        /** The category for a damage type, not counting the four attacker categories. */
        Category forDamageType(String type) {
            for (Category cat : categories.values()) {
                if (!ATTACK.contains(cat.id()) && cat.damageTypes().contains(type)) {
                    return cat;
                }
            }
            return null;
        }
    }

    /** What was decided for one death. */
    public record Choice(Category category, List<String> lines, String template) {
    }

    private final ConfigFile file;
    private volatile Settings settings;
    /** Last message used per category, so the same one doesn't come twice in a row. */
    private final Map<String, String> last = new ConcurrentHashMap<>();

    public DeathMessagesModule(PHUWMCCore plugin) {
        super(plugin, "deathmessages");
        this.file = new ConfigFile(plugin, "death-messages.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        listen(this);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        last.clear();
        return loaded.result();
    }

    public Settings settings() {
        return settings;
    }

    // ---- Deciding ---------------------------------------------------------------------------

    private static String id(org.bukkit.Keyed keyed) {
        return keyed.getKey().getKey().toLowerCase(Locale.ROOT);
    }

    /** The entity behind the death: the shooter of a projectile, else the entity that hit. */
    private static Entity attacker(DamageSource source) {
        Entity causing = source.getCausingEntity();
        Entity direct = source.getDirectEntity();
        if (causing == null && direct instanceof Projectile projectile) {
            ProjectileSource shooter = projectile.getShooter();
            if (shooter instanceof Entity e) {
                causing = e;
            }
        }
        return causing != null ? causing : direct;
    }

    /**
     * Picks the category and its message list. An attack by a player or mob (melee or ranged)
     * uses the attacker categories (a mob's own list from "mobs:" first); anything else uses the
     * damage type's category, with its "with-killer" lines when someone is to blame.
     */
    Choice choose(String damageType, Entity attacker, Player killer) {
        Settings s = settings;
        String type = damageType.toLowerCase(Locale.ROOT).replace("minecraft:", "");
        Entity blamed = attacker != null ? attacker : killer;
        Category cat = null;
        List<String> lines = List.of();
        if (blamed instanceof Player) {
            Category melee = s.categories().get("player");
            Category ranged = s.categories().get("player-ranged");
            if (melee != null && melee.damageTypes().contains(type)) {
                cat = melee;
            } else if (ranged != null && ranged.damageTypes().contains(type)) {
                cat = ranged;
            }
        } else if (blamed instanceof LivingEntity mob) {
            List<String> own = s.mobs().get(id(mob.getType()));
            Category melee = s.categories().get("mob");
            Category ranged = s.categories().get("mob-ranged");
            if (melee != null && melee.damageTypes().contains(type)) {
                cat = melee;
            } else if (ranged != null && ranged.damageTypes().contains(type)) {
                cat = ranged;
            }
            if (own != null) {
                // A mob's own lines win for anything it caused (a creeper's explosion too).
                Category base = cat != null ? cat : s.forDamageType(type);
                if (base == null) {
                    base = melee != null ? melee : s.categories().get("other");
                }
                if (base != null) {
                    return new Choice(base, own, pick(base.id() + "/" + id(mob.getType()), own));
                }
            }
        }
        if (cat != null) {
            lines = cat.messages();
        } else {
            cat = s.forDamageType(type);
            if (cat == null) {
                cat = s.categories().get("other");
            }
            if (cat != null) {
                lines = blamed != null && !cat.withKiller().isEmpty() ? cat.withKiller() : cat.messages();
            }
        }
        if (cat == null || lines.isEmpty()) {
            return new Choice(cat, List.of(), null);
        }
        return new Choice(cat, lines, pick(cat.id(), lines));
    }

    private String pick(String key, List<String> lines) {
        if (lines.size() == 1) {
            return lines.get(0);
        }
        String before = last.get(key);
        String chosen;
        int tries = 0;
        do {
            chosen = lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
        } while (chosen.equals(before) && ++tries < 8);
        last.put(key, chosen);
        return chosen;
    }

    // ---- Rendering --------------------------------------------------------------------------

    /** The killer's name: a player's name, a mob's custom name, or the mob type in the viewer's language. */
    static Component killerName(Entity attacker, Player killer, String unknown) {
        Entity e = attacker != null ? attacker : killer;
        if (e == null) {
            return Text.parse(unknown);
        }
        if (e instanceof Player p) {
            return Component.text(p.getName());
        }
        Component custom = e.customName();
        return custom != null ? custom : Component.translatable(e.getType().translationKey());
    }

    /** The killer's weapon (held item, or the bow behind an arrow), with its tooltip on hover. */
    static Component weapon(Entity attacker, Player killer, String noWeapon) {
        Entity e = attacker != null ? attacker : killer;
        ItemStack item = null;
        if (e instanceof LivingEntity living) {
            EntityEquipment eq = living.getEquipment();
            if (eq != null) {
                item = eq.getItemInMainHand();
                if (item.getType() == Material.AIR) {
                    item = eq.getItemInOffHand();
                }
            }
        }
        if (item == null || item.getType() == Material.AIR) {
            return Text.parse(noWeapon);
        }
        return item.effectiveName().hoverEvent(item.asHoverEvent());
    }

    Component render(String template, Player victim, String victimName, Component killer, Component weapon,
                     String cause, boolean packLoaded) {
        String text = template.replace("{player}", "<dm_player>").replace("{killer}", "<dm_killer>")
                .replace("{weapon}", "<dm_weapon>").replace("{death_cause}", "<dm_cause>");
        if (victim != null) {
            text = plugin.placeholders().apply(text, victim);
        }
        return Text.parse(text, packLoaded, TagResolver.resolver(
                Placeholder.unparsed("dm_player", victimName),
                Placeholder.component("dm_killer", killer),
                Placeholder.component("dm_weapon", weapon),
                Placeholder.unparsed("dm_cause", cause)));
    }

    // ---- The event --------------------------------------------------------------------------

    // HIGH: before Vanish (HIGHEST), which removes the message for vanished staff.
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        if (event.deathMessage() == null) {
            return; // the death message gamerule is off, or another plugin removed it
        }
        Player victim = event.getPlayer();
        if (plugin.isVanished(victim) || Boolean.FALSE.equals(victim.getWorld().getGameRuleValue(org.bukkit.GameRule.SHOW_DEATH_MESSAGES))) {
            return; // vanished staff die quietly (Vanish removes the message); the gamerule turns them all off
        }
        DamageSource source = event.getDamageSource();
        Entity attacker = attacker(source);
        Player killer = victim.getKiller();
        if (attacker == victim) {
            attacker = null;
        }
        Choice choice = choose(id(source.getDamageType()), attacker, killer);
        Settings s = settings;
        if (choice.template() == null) {
            if (!s.vanillaWhenEmpty()) {
                event.deathMessage(null);
            }
            return;
        }
        Component killerName = killerName(attacker, killer, s.unknownKiller());
        Component weapon = weapon(attacker, killer, s.noWeapon());
        String cause = choice.category().name();
        Component withPack = render(choice.template(), victim, victim.getName(), killerName, weapon, cause, true);
        List<Player> withoutPack = new ArrayList<>();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (!plugin.packLoaded(p)) {
                withoutPack.add(p);
            }
        }
        if (withoutPack.isEmpty()) {
            event.deathMessage(withPack);
            return;
        }
        // Someone has no resource pack: they get the same message with glyphs.yml symbols instead
        // of pack glyphs. One message per player, and the console logs it once.
        event.deathMessage(null);
        Component plain = render(choice.template(), victim, victim.getName(), killerName, weapon, cause, false);
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            p.sendMessage(withoutPack.contains(p) ? plain : withPack);
        }
        plugin.getServer().getConsoleSender().sendMessage(plain);
    }

    // ---- /deathmessages -----------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, DeathMessagesModule module) {
        return List.of(new Command(plugin, module));
    }

    static final class Command extends CoreCommand {
        private final DeathMessagesModule m;

        Command(PHUWMCCore plugin, DeathMessagesModule m) {
            super(plugin, "deathmessages", "Custom death messages: test, list, reload", List.of(), "deathmessages", USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            Settings s = m.settings();
            switch (sub) {
                case "reload" -> {
                    ReloadResult r = m.reload();
                    messages().send(sender, r == ReloadResult.FAILED ? "death-messages.reload-failed" : "death-messages.reloaded",
                            Placeholder.unparsed("count", String.valueOf(s == null ? 0 : m.settings().categories().size())));
                }
                case "list" -> {
                    messages().send(sender, "death-messages.list-header");
                    for (Category c : s.categories().values()) {
                        messages().send(sender, "death-messages.list-line", Placeholder.unparsed("category", c.id()),
                                Placeholder.unparsed("name", c.name()),
                                Placeholder.unparsed("count", String.valueOf(c.messages().size() + c.withKiller().size())),
                                Placeholder.unparsed("types", String.join(", ", c.damageTypes())));
                    }
                    if (!s.mobs().isEmpty()) {
                        messages().send(sender, "death-messages.list-mobs", Placeholder.unparsed("mobs", String.join(", ", s.mobs().keySet())));
                    }
                }
                case "test" -> {
                    if (args.length < 2) {
                        messages().send(sender, "usage", Placeholder.unparsed("usage", "/deathmessages test <category|all> [killer]"));
                        return;
                    }
                    List<Category> which = new ArrayList<>();
                    if (args[1].equalsIgnoreCase("all")) {
                        which.addAll(s.categories().values());
                    } else {
                        Category c = s.categories().get(args[1].toLowerCase(Locale.ROOT));
                        if (c == null) {
                            messages().send(sender, "death-messages.unknown-category", Placeholder.unparsed("category", args[1]),
                                    Placeholder.unparsed("categories", String.join(", ", s.categories().keySet())));
                            return;
                        }
                        which.add(c);
                    }
                    Player self = sender instanceof Player p ? p : null;
                    String victim = self != null ? self.getName() : "Steve";
                    Component killer = Component.text(args.length > 2 ? args[2] : (args[1].startsWith("mob") ? "Zombie" : "Alex"));
                    Component weapon = self != null && self.getInventory().getItemInMainHand().getType() != Material.AIR
                            ? weapon(self, null, s.noWeapon()) : Component.text("Diamond Sword");
                    boolean pack = self == null || plugin.packLoaded(self);
                    for (Category c : which) {
                        List<String> lines = new ArrayList<>(c.messages());
                        lines.addAll(c.withKiller());
                        if (lines.isEmpty()) {
                            messages().send(sender, "death-messages.test-empty", Placeholder.unparsed("category", c.id()));
                            continue;
                        }
                        String template = which.size() == 1 ? m.pick("test/" + c.id(), lines) : lines.get(0);
                        messages().send(sender, "death-messages.test-line", Placeholder.unparsed("category", c.id()));
                        sender.sendMessage(m.render(template, self, victim, killer, weapon, c.name(), pack));
                    }
                }
                default -> messages().send(sender, "usage", Placeholder.unparsed("usage", "/deathmessages <test|list|reload>"));
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                return List.of("test", "list", "reload");
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("test")) {
                List<String> out = new ArrayList<>(m.settings().categories().keySet());
                out.add("all");
                return out;
            }
            return List.of();
        }
    }
}
