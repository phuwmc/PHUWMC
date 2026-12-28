package com.phuwmc.core.verify;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.economy.EconomyModule;
import com.phuwmc.core.levels.Progression;
import com.phuwmc.core.ranks.RankModule;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rules and verification: /rules, the accept button, the green check in chat, the
 * one-time reward, reminders, and commands that need verification (/casino, /claw).
 *
 * Verified players are kept in memory (loaded from data/phuwmc.db when the module starts),
 * so the chat thread can check them instantly. Accepting is written to the database in one
 * transaction with the once-only reward flag and the reward itself.
 */
public final class VerificationModule extends Module implements Listener {

    public static final String RULES = "phuwmc.rules", CHECK = "phuwmc.verify.check", RESET = "phuwmc.verify.reset";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
            .withZone(ZoneId.systemDefault());

    public record Settings(List<String> header, List<String> rules, List<String> acceptFooter, List<String> verifiedFooter,
                           long coins, long xp, List<String> rewardMessage, List<String> noRewardMessage,
                           List<Sounds.Entry> sound, String symbol, String unverifiedSymbol, int reminderDelay,
                           int reminderRepeat, List<String> reminder, Set<String> blockedCommands, String blockedMessage) {
    }

    private final ConfigFile rulesFile;
    private final ConfigFile file;
    private volatile Settings settings;
    /** uuid -> when they accepted (ms). Everyone verified, online or not. */
    private final Map<UUID, Long> verified = new ConcurrentHashMap<>();
    /** Players who opened /rules this session (needed before /rules accept). */
    private final Set<UUID> viewed = ConcurrentHashMap.newKeySet();
    /** What a player was refused until they accept the rules (a command). */
    private final Map<UUID, String> wanted = new ConcurrentHashMap<>();
    /** Accepts in progress, so a double click pays nothing twice and sends one message. */
    private final Set<UUID> accepting = ConcurrentHashMap.newKeySet();
    private volatile boolean loaded;
    private BukkitTask reminderTask;

    public VerificationModule(PHUWMCCore plugin) {
        super(plugin, "verification");
        this.rulesFile = new ConfigFile(plugin, "rules.yml");
        this.file = new ConfigFile(plugin, "verification.yml");
    }

    // ---- Settings ---------------------------------------------------------------------

    private ReloadResult load() {
        ConfigFile.Loaded<String[][]> rules = rulesFile.load(c -> new String[][]{
                c.lines("header").toArray(String[]::new), c.lines("rules").toArray(String[]::new),
                c.lines("accept-footer").toArray(String[]::new), c.lines("verified-footer").toArray(String[]::new)});
        String[][] r = rules.value() != null ? rules.value()
                : settings != null ? new String[][]{settings.header().toArray(String[]::new), settings.rules().toArray(String[]::new),
                settings.acceptFooter().toArray(String[]::new), settings.verifiedFooter().toArray(String[]::new)}
                : rulesFile.loadBundled(c -> new String[][]{c.lines("header").toArray(String[]::new), c.lines("rules").toArray(String[]::new),
                c.lines("accept-footer").toArray(String[]::new), c.lines("verified-footer").toArray(String[]::new)});
        ConfigFile.Loaded<Settings> loadedSettings = file.load(c -> parse(c, r));
        if (loadedSettings.value() != null) {
            settings = loadedSettings.value();
        } else if (settings == null) {
            settings = file.loadBundled(c -> parse(c, r));
        }
        return rules.result().and(loadedSettings.result());
    }

    private static Settings parse(Cfg c, String[][] rules) {
        Set<String> blocked = ConcurrentHashMap.newKeySet();
        for (String s : c.lines("blocked-commands")) {
            String label = s.trim().toLowerCase(Locale.ROOT);
            if (label.startsWith("/")) {
                label = label.substring(1);
            }
            if (!label.isEmpty()) {
                blocked.add(label);
            }
        }
        return new Settings(List.of(rules[0]), List.of(rules[1]), List.of(rules[2]), List.of(rules[3]),
                c.integer("reward.coins", 0, 1_000_000), c.integer("reward.xp", 0, 1_000_000),
                c.lines("reward.message"), c.lines("reward.message-no-reward"), Sounds.parse(c, "reward.sound"),
                c.string("symbol"), c.string("unverified-symbol"), c.integer("reminder.delay-seconds", 0, 600),
                c.integer("reminder.repeat-minutes", 0, 1440), c.lines("reminder.message"), Set.copyOf(blocked),
                c.string("blocked-message"));
    }

    /**
     * The first time rules.yml is created: if spawn.yml still has rules an owner wrote
     * (/rules used to live there), carry them over so nothing is lost.
     * Called from startup before the bundled files are copied, and again when this module starts.
     */
    public static void migrateRules(PHUWMCCore plugin) {
        ConfigFile rulesFile = new ConfigFile(plugin, "rules.yml");
        File rulesYml = rulesFile.file();
        if (rulesYml.exists()) {
            return;
        }
        rulesFile.saveDefault();
        File spawn = new File(plugin.getDataFolder(), "spawn.yml");
        if (!spawn.exists()) {
            return;
        }
        try {
            YamlConfiguration spawnYaml = YamlConfiguration.loadConfiguration(spawn);
            List<String> lines = spawnYaml.getStringList("rules.lines");
            if (lines.isEmpty() || isDefaultRules(plugin, lines)) {
                return;
            }
            YamlConfiguration rules = new YamlConfiguration();
            rules.load(rulesYml);
            rules.set("header", List.of());
            rules.set("rules", lines);
            com.phuwmc.core.core.AsyncWriter.atomicWrite(rulesYml.toPath(), rules.saveToString());
            plugin.getLogger().info("rules.yml: copied your rules from spawn.yml (rules now live in rules.yml).");
        } catch (Exception e) {
            plugin.getLogger().warning("Could not copy the rules from spawn.yml into rules.yml: " + e.getMessage());
        }
    }

    private static boolean isDefaultRules(PHUWMCCore plugin, List<String> lines) {
        for (String resource : List.of("upgrades/branding/spawn.yml")) {
            try (var in = plugin.getResource(resource)) {
                if (in != null && YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8))
                        .getStringList("rules.lines").equals(lines)) {
                    return true;
                }
            } catch (Exception ignored) {
                // treat as custom
            }
        }
        // The branded default (if spawn.yml was upgraded first).
        List<String> branded = new ArrayList<>(lines);
        return !branded.isEmpty() && (branded.get(0).contains("PHUWMC Rules") || branded.get(0).contains("Nano Games Rules")) && branded.size() == 6
                && branded.get(1).contains("Be respectful to everyone");
    }

    // ---- Lifecycle --------------------------------------------------------------------

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Verification needs the database, which isn't available (" + plugin.databaseProblem() + "). The verification module is OFF.");
            return ReloadResult.FAILED;
        }
        migrateRules(plugin);
        file.saveDefault();
        ReloadResult result = load();
        // Loaded before the module counts as ready, so chat never shows a wrong state for long.
        try {
            Map<UUID, Long> all = plugin.database().query(c -> {
                Map<UUID, Long> out = new HashMap<>();
                try (ResultSet rs = c.createStatement().executeQuery("SELECT uuid, verified_at FROM verification")) {
                    while (rs.next()) {
                        out.put(UUID.fromString(rs.getString(1)), rs.getLong(2));
                    }
                }
                return out;
            }).get(10, java.util.concurrent.TimeUnit.SECONDS);
            verified.clear();
            verified.putAll(all);
            loaded = true;
        } catch (Exception e) {
            plugin.getLogger().severe("Could not read who is verified: " + e + ". The verification module is OFF.");
            return ReloadResult.FAILED;
        }
        listen(this);
        scheduleReminders();
        plugin.placeholders().register("verified", p -> p == null ? "" : symbolFor(p.getUniqueId()));
        plugin.placeholders().register("verified_status", p -> p == null ? "" : isVerified(p.getUniqueId()) ? "yes" : "no");
        return result;
    }

    @Override
    protected ReloadResult onReload() {
        ReloadResult r = load();
        scheduleReminders();
        return r;
    }

    @Override
    protected void onDisable() {
        plugin.placeholders().unregister("verified");
        plugin.placeholders().unregister("verified_status");
        loaded = false;
    }

    private void scheduleReminders() {
        cancelTask(reminderTask);
        reminderTask = null;
        int minutes = settings.reminderRepeat();
        if (minutes > 0) {
            long ticks = minutes * 60L * 20L;
            reminderTask = repeat(() -> plugin.getServer().getOnlinePlayers().forEach(p -> {
                if (!isVerified(p.getUniqueId())) {
                    remind(p);
                }
            }), ticks, ticks);
        }
    }

    public Settings settings() {
        return settings;
    }

    // ---- State ------------------------------------------------------------------------

    public boolean isVerified(UUID id) {
        return verified.containsKey(id);
    }

    /** The chat/tab symbol for a player (MiniMessage text). Safe from any thread. */
    public String symbolFor(UUID id) {
        Settings s = settings;
        return isVerified(id) ? s.symbol() : s.unverifiedSymbol();
    }

    /** chat.yml's <verified> tag. */
    public Component chatSymbol(UUID id) {
        String s = symbolFor(id);
        return s.isEmpty() ? Component.empty() : Text.parse(s);
    }

    private TagResolver rewardTags() {
        EconomyModule eco = plugin.economy();
        Settings s = settings;
        return TagResolver.resolver(
                Placeholder.unparsed("coins", eco != null ? eco.number(s.coins()) : String.valueOf(s.coins())),
                            com.phuwmc.core.economy.EconomyModule.amountTag("coins_amount", s.coins()),
                Placeholder.unparsed("xp", String.valueOf(s.xp())));
    }

    private void remind(Player p) {
        TagResolver tags = rewardTags();
        for (String line : settings.reminder()) {
            p.sendMessage(Text.parse(line, plugin.packLoaded(p), tags));
        }
    }

    /** /rules */
    void showRules(CommandSender sender) {
        Settings s = settings;
        boolean pack = sender instanceof Player player && plugin.packLoaded(player);
        for (String line : s.header()) {
            sender.sendMessage(Text.parse(line, pack));
        }
        for (String line : s.rules()) {
            sender.sendMessage(Text.parse(line, pack));
        }
        if (sender instanceof Player p) {
            viewed.add(p.getUniqueId());
            Long at = verified.get(p.getUniqueId());
            List<String> footer = at == null ? s.acceptFooter() : s.verifiedFooter();
            TagResolver date = Placeholder.unparsed("date", at == null ? "" : DATE.format(Instant.ofEpochMilli(at)));
            for (String line : footer) {
                sender.sendMessage(Text.parse(line, pack, date));
            }
        }
    }

    /** The player has the rules in front of them (the rules menu is open): accepting is allowed now. */
    public void markViewed(Player player) {
        viewed.add(player.getUniqueId());
    }

    /** /rules accept, and the Read and accept button of the rules menu. */
    void accept(Player player) {
        UUID id = player.getUniqueId();
        if (isVerified(id)) {
            plugin.messages().send(player, "verify.already");
            return;
        }
        if (!viewed.contains(id)) {
            plugin.messages().send(player, "verify.read-first");
            return;
        }
        if (!accepting.add(id)) {
            return; // a click is already being saved
        }
        Settings s = settings;
        String name = player.getName();
        Progression.Context ctx = plugin.rewardContext();
        long now = System.currentTimeMillis();
        plugin.database().transaction(c -> {
            try (PreparedStatement st = c.prepareStatement("INSERT OR IGNORE INTO verification(uuid, name, verified_at) VALUES(?,?,?)")) {
                st.setString(1, id.toString());
                st.setString(2, name);
                st.setLong(3, now);
                if (st.executeUpdate() != 1) {
                    return null; // already verified
                }
            }
            if (!RewardFlags.claim(c, id, "verification")) {
                return new Progression.Paid(0, -1, 0, Progression.Outcome.none());
            }
            return Progression.reward(c, id, s.coins(), s.xp(), "verification", "accepted the rules", ctx);
        }).whenComplete((paid, e) -> plugin.sync(() -> {
            accepting.remove(id);
            if (e != null) {
                plugin.getLogger().warning("Could not save " + name + "'s verification: " + e.getMessage());
                plugin.messages().send(player, "storage-error");
                return;
            }
            verified.put(id, now);
            if (paid == null) {
                return;
            }
            boolean rewarded = paid.coins() > 0 || paid.xp() > 0;
            plugin.getLogger().info("[Verification] " + name + " accepted the rules"
                    + (rewarded ? " (reward: " + paid.coins() + " coins, " + paid.xp() + " XP)." : " (no reward: paid before)."));
            EconomyModule eco = plugin.economy();
            if (eco != null && paid.balance() >= 0) {
                eco.cached(id, paid.balance());
            }
            if (player.isOnline()) {
                TagResolver tags = TagResolver.resolver(
                        Placeholder.unparsed("coins", eco != null ? eco.number(paid.coins()) : String.valueOf(paid.coins())),
                            com.phuwmc.core.economy.EconomyModule.amountTag("coins_amount", paid.coins()),
                        Placeholder.unparsed("xp", String.valueOf(paid.xp())));
                for (String line : rewarded ? s.rewardMessage() : s.noRewardMessage()) {
                    player.sendMessage(Text.parse(line, plugin.packLoaded(player), tags));
                }
                Sounds.play(player, s.sound());
                if (plugin.tab() != null && plugin.tab().isEnabled()) {
                    plugin.tab().refresh(player);
                }
                plugin.refreshNametag(player);
                String then = wanted.remove(id);
                if (then != null) {
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                        if (player.isOnline()) {
                            player.performCommand(then);
                        }
                    }, 10L);
                }
            }
            plugin.deliverLevels(id, paid.levels());
        }));
    }

    /** /verify reset: removes verification. The reward flag stays, so it is never paid twice. */
    void reset(CommandSender sender, RankModule.Target target) {
        UUID id = target.uuid();
        plugin.settle(sender, plugin.database().transaction(c -> {
            try (PreparedStatement st = c.prepareStatement("DELETE FROM verification WHERE uuid=?")) {
                st.setString(1, id.toString());
                return st.executeUpdate() == 1;
            }
        })).whenComplete((removed, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.messages().send(sender, "storage-error");
                return;
            }
            verified.remove(id);
            viewed.remove(id);
            if (!removed) {
                plugin.messages().send(sender, "verify.not-verified", Placeholder.unparsed("player", target.name()));
                return;
            }
            plugin.getLogger().info("[Verification] " + sender.getName() + " reset " + target.name() + "'s verification.");
            plugin.messages().send(sender, "verify.reset", Placeholder.unparsed("player", target.name()));
            Player online = plugin.getServer().getPlayer(id);
            if (online != null) {
                plugin.messages().send(online, "verify.reset-notify");
                if (plugin.tab() != null && plugin.tab().isEnabled()) {
                    plugin.tab().refresh(online);
                }
                plugin.refreshNametag(online);
            }
        }));
    }

    void check(CommandSender sender, RankModule.Target target) {
        Long at = verified.get(target.uuid());
        if (at == null) {
            plugin.messages().send(sender, "verify.status-no", Placeholder.unparsed("player", target.name()));
        } else {
            plugin.messages().send(sender, "verify.status-yes", Placeholder.unparsed("player", target.name()),
                    Placeholder.unparsed("date", DATE.format(Instant.ofEpochMilli(at))));
        }
    }

    // ---- Events -----------------------------------------------------------------------

    /** On a shared database, a login reads again whether that player accepted the rules (maybe on another server). */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(org.bukkit.event.player.AsyncPlayerPreLoginEvent event) {
        if (!loaded || plugin.database().kind() != com.phuwmc.core.core.Database.Kind.MYSQL) {
            return;
        }
        UUID id = event.getUniqueId();
        try {
            Long at = plugin.database().query(c -> {
                try (PreparedStatement st = c.prepareStatement("SELECT verified_at FROM verification WHERE uuid = ?")) {
                    st.setString(1, id.toString());
                    try (ResultSet rs = st.executeQuery()) {
                        return rs.next() ? rs.getLong(1) : null;
                    }
                }
            }).get(5, java.util.concurrent.TimeUnit.SECONDS);
            if (at != null) {
                verified.put(id, at);
            } else {
                verified.remove(id);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[Verification] Could not read " + event.getName() + " from the shared database: " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (!loaded || isVerified(p.getUniqueId())) {
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && !isVerified(p.getUniqueId())) {
                remind(p);
            }
        }, Math.max(1, settings.reminderDelay() * 20L));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        viewed.remove(event.getPlayer().getUniqueId());
        accepting.remove(event.getPlayer().getUniqueId());
        wanted.remove(event.getPlayer().getUniqueId());
    }

    /** Blocks commands such as /casino until the player has accepted the rules. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Settings s = settings;
        if (s.blockedCommands().isEmpty() || isVerified(event.getPlayer().getUniqueId())) {
            return;
        }
        String label = labelOf(event.getMessage());
        if (s.blockedCommands().contains(label) || s.blockedCommands().contains(plugin.commandName(label))) {
            event.setCancelled(true);
            askFirst(event.getPlayer(), event.getMessage().substring(1));
        }
    }

    /**
     * True (and tells the player) when this command is in blocked-commands and the player hasn't accepted
     * the rules yet. For features that also open from menus, NPCs, holograms or /blockcmd blocks, which
     * don't go through typed commands: the casino and the claw ask this themselves.
     */
    public boolean refuses(Player p, String command) {
        Settings s = settings;
        if (s == null || s.blockedCommands().isEmpty() || isVerified(p.getUniqueId())) {
            return false;
        }
        String label = labelOf(command);
        if (!s.blockedCommands().contains(label) && !s.blockedCommands().contains(plugin.commandName(label))) {
            return false;
        }
        askFirst(p, command);
        return true;
    }

    /** Says that the rules come first and opens them. Once accepted, the player gets what they asked for. */
    private void askFirst(Player p, String command) {
        if (!settings.blockedMessage().isEmpty()) {
            p.sendMessage(Text.parse(settings.blockedMessage(), plugin.packLoaded(p)));
        }
        wanted.put(p.getUniqueId(), command);
        // After the click or command that asked: a menu may just be closing.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            var menus = plugin.menus();
            if (p.isOnline() && !isVerified(p.getUniqueId()) && menus != null && menus.isEnabled()) {
                menus.open(p, "rules");
            }
        });
    }

    /** "/Phuwmc:Pay x 5" -> "pay". */
    public static String labelOf(String message) {
        String m = message.startsWith("/") ? message.substring(1) : message;
        int space = m.indexOf(' ');
        String label = (space < 0 ? m : m.substring(0, space)).toLowerCase(Locale.ROOT);
        int colon = label.lastIndexOf(':');
        return colon >= 0 ? label.substring(colon + 1) : label;
    }

    // ---- Commands ---------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, VerificationModule module) {
        return List.of(new RulesCommand(plugin, module), new VerifyCommand(plugin, module));
    }

    static final class RulesCommand extends CoreCommand {
        private final VerificationModule m;

        RulesCommand(PHUWMCCore plugin, VerificationModule m) {
            super(plugin, "rules", "Read the server rules", List.of(), "verification", RULES);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length > 0 && (args[0].equalsIgnoreCase("accept") || args[0].equalsIgnoreCase("agree"))) {
                Player p = requirePlayer(sender);
                if (p != null) {
                    m.accept(p);
                }
                return;
            }
            // Players read the rules in the rules menu (with its Read and accept button); the console,
            // "/rules chat" and a server without menus get them as text.
            var menus = plugin.menus();
            boolean asText = args.length > 0 && args[0].equalsIgnoreCase("chat");
            if (!asText && sender instanceof Player p && menus != null && menus.isEnabled() && menus.open(p, "rules")) {
                return;
            }
            m.showRules(sender);
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            return args.length == 1 && sender instanceof Player p && !m.isVerified(p.getUniqueId()) ? List.of("accept") : List.of();
        }
    }

    static final class VerifyCommand extends CoreCommand {
        private final VerificationModule m;

        VerifyCommand(PHUWMCCore plugin, VerificationModule m) {
            super(plugin, "verify", "Check or reset whether a player accepted the rules", List.of(), "verification", CHECK);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length == 0) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/verify <player> | /verify reset <player>"));
                return;
            }
            boolean reset = args[0].equalsIgnoreCase("reset");
            boolean check = args[0].equalsIgnoreCase("check");
            if ((reset || check) && args.length < 2) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/verify " + args[0].toLowerCase(Locale.ROOT) + " <player>"));
                return;
            }
            String name = reset || check ? args[1] : args[0];
            if (reset && !require(sender, RESET)) {
                return;
            }
            RankModule.Target target = plugin.resolveKnown(name);
            if (target == null) {
                messages().send(sender, "player-not-found", Placeholder.unparsed("input", name));
                return;
            }
            if (reset) {
                m.reset(sender, target);
            } else {
                m.check(sender, target);
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                List<String> out = new ArrayList<>(plugin.knownNames(sender, true));
                out.add("check");
                if (sender.hasPermission(RESET)) {
                    out.add("reset");
                }
                return out;
            }
            if (args.length == 2 && (args[0].equalsIgnoreCase("reset") || args[0].equalsIgnoreCase("check"))) {
                return plugin.knownNames(sender, true);
            }
            return List.of();
        }
    }
}
