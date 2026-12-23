package com.phuwmc.core.announcements;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.Sounds;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.logging.Level;

/**
 * Timed announcements (announcements.yml).
 *
 * One task runs once a second and sends at most one announcement: the enabled one that has
 * been due the longest, and only if min-gap has passed since the last. While nobody is
 * online, due announcements are skipped to their next time instead of piling up. Each
 * announcement's next message and last send time are saved in data/announcements.yml, so a
 * restart carries on with the rotation and keeps the intervals (after first-delay).
 *
 * Formatting is the shared message system: an announcement's text is rendered in a style
 * from messages.yml, so announcements look like (and can share prefixes with) everything else.
 */
public final class AnnouncementsModule extends Module {

    public static final String PERMISSION = "phuwmc.announcements";

    record Settings(long firstDelayMs, long minGapMs, String style, boolean spacing, String header, String footer,
                    List<Sounds.Entry> sound, Map<String, Announcement> announcements) {
    }

    /** Where an announcement is in its schedule. */
    private static final class State {
        int next;
        long lastSent;
        long due;
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private final Map<String, State> states = new HashMap<>();
    private final List<Rider> riders = new CopyOnWriteArrayList<>();
    private long nextAllowed;
    private File stateFile;

    /** Another feature on this module's once-a-second clock, so it does not start a second timer. */
    public interface Rider {
        void onSecond(long nowMs);
    }

    /** Registers a rider. Adding the same one twice does nothing. */
    public void addRider(Rider rider) {
        if (rider != null && !riders.contains(rider)) {
            riders.add(rider);
        }
    }

    public void removeRider(Rider rider) {
        riders.remove(rider);
    }

    public AnnouncementsModule(PHUWMCCore plugin) {
        super(plugin, "announcements");
        this.file = new ConfigFile(plugin, "announcements.yml");
    }

    // ---- Settings ---------------------------------------------------------------------------

    private Settings parse(Cfg c) {
        Map<String, Boolean> styles = new HashMap<>();
        plugin.messages().styles().forEach(s -> styles.put(s, true));
        Long first = Durations.parseInterval(c.string("first-delay"));
        if (first == null && !c.string("first-delay").trim().equals("0")) {
            c.warn("first-delay '" + c.string("first-delay") + "' isn't a time like 30s or 2m. Using 2m.");
            first = 2 * Durations.MINUTE;
        }
        Long gap = Durations.parseInterval(c.string("min-gap"));
        if (gap == null && !c.string("min-gap").trim().equals("0")) {
            c.warn("min-gap '" + c.string("min-gap") + "' isn't a time like 30s. Using 30s.");
            gap = 30 * Durations.SECOND;
        }
        String style = c.string("style");
        if (!plugin.messages().hasStyle(style)) {
            c.warn("style '" + style + "' isn't in messages.yml's styles. Using 'announcement'.");
            style = "announcement";
        }
        Map<String, Announcement> list = new LinkedHashMap<>();
        for (Announcement a : Announcement.readAll(c, styles)) {
            list.put(a.id().toLowerCase(Locale.ROOT), a);
        }
        return new Settings(first == null ? 0 : first, gap == null ? 0 : gap, style, c.bool("spacing"),
                c.string("header"), c.string("footer"), Sounds.parse(c, "sound"), java.util.Collections.unmodifiableMap(list));
    }

    private ReloadResult load() {
        ConfigFile.Loaded<Settings> loaded = file.load(this::parse);
        if (loaded.value() != null) {
            settings = loaded.value();
        } else if (settings == null) {
            settings = file.loadBundled(this::parse);
        }
        schedule();
        long on = settings.announcements().values().stream().filter(Announcement::enabled).count();
        plugin.getLogger().info("Announcements: " + on + " of " + settings.announcements().size() + " on.");
        return loaded.result();
    }

    /** Works out every announcement's next time: after first-delay, and not before its interval since the last send. */
    private void schedule() {
        long now = System.currentTimeMillis();
        Settings s = settings;
        // In memory after the first load (the saved file may not be written yet); from the file at startup.
        Map<String, State> saved = states.isEmpty() ? readState() : new HashMap<>(states);
        states.clear();
        for (Announcement a : s.announcements().values()) {
            State st = saved.getOrDefault(a.id().toLowerCase(Locale.ROOT), new State());
            st.next = Math.floorMod(st.next, a.messages().size());
            st.due = Math.max(now + s.firstDelayMs(), st.lastSent + a.intervalMs());
            states.put(a.id().toLowerCase(Locale.ROOT), st);
        }
        nextAllowed = now + s.firstDelayMs();
    }

    @Override
    protected ReloadResult onEnable() {
        stateFile = new File(plugin.getDataFolder(), "data/announcements.yml");
        ReloadResult r = load();
        // One task for every announcement; nothing else is scheduled.
        repeat(this::tick, 20, 20);
        if (plugin.network() != null) {
            plugin.network().on("announce", e -> fromStudio(e.data()));
        }
        return r;
    }

    /**
     * An announcement written in the Network Studio: "id|all or calm|text". Shown like the announcements here
     * (header, footer, sound); "calm" leaves out everyone in a game, whatever calm.yml says: it was chosen for this one. The Studio
     * is told how many players saw it.
     */
    private void fromStudio(String data) {
        String[] parts = data == null ? new String[0] : data.split("\\|", 3);
        if (parts.length < 3 || !isEnabled()) {
            return;
        }
        boolean everyone = parts[1].equals("all");
        int sent = broadcastBody("studio " + parts[0], parts[2], p -> everyone || !com.phuwmc.core.core.Calm.playing(p));
        plugin.network().publish("announced", null, parts[0] + ":" + sent);
    }

    @Override
    protected ReloadResult onReload() {
        return load();
    }

    @Override
    protected void onDisable() {
        saveState();
    }

    public Settings settings() {
        return settings;
    }

    // ---- Timer ------------------------------------------------------------------------------

    private void tick() {
        long now = System.currentTimeMillis();
        for (Rider rider : riders) {
            try {
                rider.onSecond(now);
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "An announcements rider failed", e);
            }
        }
        if (now < nextAllowed) {
            return;
        }
        Settings s = settings;
        boolean anyone = !plugin.getServer().getOnlinePlayers().isEmpty();
        Announcement pick = null;
        long earliest = Long.MAX_VALUE;
        for (Announcement a : s.announcements().values()) {
            State st = states.get(a.id().toLowerCase(Locale.ROOT));
            if (!a.enabled() || st == null || st.due > now) {
                continue;
            }
            if (!anyone) {
                // Nobody to tell: skip this one to its next time rather than building up a queue.
                st.due = now + a.intervalMs();
                continue;
            }
            if (st.due < earliest) {
                earliest = st.due;
                pick = a;
            }
        }
        if (pick != null) {
            broadcast(pick, -1);
        }
    }

    /**
     * Sends an announcement to everyone allowed to see it, and moves its schedule on.
     *
     * @param message which message (0-based), or -1 for the next one by its mode
     * @return how many players received it
     */
    int broadcast(Announcement a, int message) {
        Settings s = settings;
        State st = states.computeIfAbsent(a.id().toLowerCase(Locale.ROOT), k -> new State());
        int index;
        if (message >= 0) {
            index = Math.min(message, a.messages().size() - 1);
        } else {
            index = switch (a.mode()) {
                case FIXED -> 0;
                case RANDOM -> ThreadLocalRandom.current().nextInt(a.messages().size());
                case ROTATE -> Math.floorMod(st.next, a.messages().size());
            };
        }
        int sent = 0;
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (canSee(p, a) && !com.phuwmc.core.core.Calm.quiet(p)) {
                p.sendMessage(render(a, index, p));
                Sounds.play(p, s.sound());
                sent++;
            }
        }
        long now = System.currentTimeMillis();
        if (a.mode() == Announcement.Mode.ROTATE && message < 0) {
            st.next = (index + 1) % a.messages().size();
        }
        st.lastSent = now;
        st.due = now + a.intervalMs();
        nextAllowed = now + s.minGapMs();
        String plain = PlainTextComponentSerializer.plainText().serialize(render(a, index, null)).replace('\n', ' ').trim();
        plugin.getLogger().info("[Announcements] '" + a.id() + "' (" + (index + 1) + "/" + a.messages().size() + ") to "
                + sent + " player(s): " + (plain.length() > 120 ? plain.substring(0, 117) + "..." : plain));
        saveState();
        return sent;
    }

    private static boolean canSee(Player p, Announcement a) {
        if (!a.permission().isBlank() && !p.hasPermission(a.permission())) {
            return false;
        }
        return a.worlds().isEmpty() || a.worlds().stream().anyMatch(w -> w.equalsIgnoreCase(p.getWorld().getName()));
    }

    /** The finished announcement for one player (placeholders filled in), or for the console when player is null. */
    Component render(Announcement a, int index, Player player) {
        Settings s = settings;
        List<String> parts = new ArrayList<>();
        boolean spacing = a.spacing() != null ? a.spacing() : s.spacing();
        if (spacing) {
            parts.add("");
        }
        if (!s.header().isEmpty()) {
            parts.add(s.header());
        }
        parts.add(a.messages().get(Math.max(0, Math.min(index, a.messages().size() - 1))));
        if (!s.footer().isEmpty()) {
            parts.add(s.footer());
        }
        if (spacing) {
            parts.add("");
        }
        String text = String.join("\n", parts);
        if (player != null) {
            text = plugin.placeholders().apply(text, player);
        }
        return plugin.messages().render(a.style() != null ? a.style() : s.style(), text,
                player != null && plugin.packLoaded(player));
    }

    // ---- Saved schedule ---------------------------------------------------------------------

    private Map<String, State> readState() {
        Map<String, State> out = new HashMap<>();
        if (stateFile == null || !stateFile.exists()) {
            return out;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(stateFile);
        for (String id : y.getKeys(false)) {
            State st = new State();
            st.next = y.getInt(id + ".next", 0);
            st.lastSent = y.getLong(id + ".last-sent", 0);
            out.put(id.toLowerCase(Locale.ROOT), st);
        }
        return out;
    }

    private void saveState() {
        if (stateFile == null) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Where each announcement is in its rotation and when it was last sent. Managed by PHUWMC."));
        states.forEach((id, st) -> {
            y.set(id + ".next", st.next);
            y.set(id + ".last-sent", st.lastSent);
        });
        plugin.writer().write(stateFile.toPath(), y.saveToString());
    }

    /**
     * Sends one message in the announcement style (header, footer, spacing, sound) without
     * moving the saved rotation or waiting for min-gap. Used by features that announce
     * through this module instead of starting their own broadcast loop.
     *
     * @return how many players received it
     */
    public int broadcastBody(String logId, String body, Predicate<Player> audience, TagResolver... tags) {
        Settings s = settings;
        if (s == null || body == null || body.isEmpty()) {
            return 0;
        }
        int sent = 0;
        Component sample = null;
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (audience != null && !audience.test(p)) {
                continue;
            }
            Component message = renderBody(s, body, p, tags);
            sample = message;
            p.sendMessage(message);
            Sounds.play(p, s.sound());
            sent++;
        }
        if (sample == null) {
            sample = renderBody(s, body, null, tags);
        }
        String plain = PlainTextComponentSerializer.plainText().serialize(sample).replace('\n', ' ').trim();
        plugin.getLogger().info("[Announcements] '" + logId + "' to " + sent + " player(s): "
                + (plain.length() > 120 ? plain.substring(0, 117) + "..." : plain));
        return sent;
    }

    private Component renderBody(Settings s, String body, Player player, TagResolver... tags) {
        List<String> parts = new ArrayList<>();
        if (s.spacing()) {
            parts.add("");
        }
        if (!s.header().isEmpty()) {
            parts.add(s.header());
        }
        parts.add(body);
        if (!s.footer().isEmpty()) {
            parts.add(s.footer());
        }
        if (s.spacing()) {
            parts.add("");
        }
        String text = String.join("\n", parts);
        if (player != null) {
            text = plugin.placeholders().apply(text, player);
        }
        return plugin.messages().render(s.style(), text, player != null && plugin.packLoaded(player), tags);
    }

    // ---- For the command ----------------------------------------------------------------------

    Announcement find(String id) {
        return id == null ? null : settings.announcements().get(id.toLowerCase(Locale.ROOT));
    }

    /** Milliseconds until it is next sent (0 = due now), or -1 if it's off. */
    long nextIn(Announcement a) {
        State st = states.get(a.id().toLowerCase(Locale.ROOT));
        if (!a.enabled() || st == null) {
            return -1;
        }
        return Math.max(0, Math.max(st.due, nextAllowed) - System.currentTimeMillis());
    }

    /** The enabled announcement that will be sent next, or null. */
    Announcement next() {
        Announcement best = null;
        long when = Long.MAX_VALUE;
        for (Announcement a : settings.announcements().values()) {
            State st = states.get(a.id().toLowerCase(Locale.ROOT));
            if (a.enabled() && st != null && st.due < when) {
                when = st.due;
                best = a;
            }
        }
        return best;
    }

    int nextIndex(Announcement a) {
        State st = states.get(a.id().toLowerCase(Locale.ROOT));
        return a.mode() == Announcement.Mode.ROTATE && st != null ? Math.floorMod(st.next, a.messages().size()) : 0;
    }

    /**
     * Switches one on or off in announcements.yml and reloads. Only that announcement's
     * "enabled:" line is changed (or added), so the rest of the file stays exactly as written.
     *
     * @return the new state, or null if the file couldn't be changed
     */
    Boolean toggle(Announcement a) {
        File f = file.file();
        try {
            boolean on = !a.enabled();
            List<String> lines = new ArrayList<>(java.nio.file.Files.readAllLines(f.toPath()));
            List<String> changed = setEnabled(lines, a.id(), on);
            if (changed == null) {
                return null;
            }
            com.phuwmc.core.core.AsyncWriter.atomicWrite(f.toPath(), String.join("\n", changed) + "\n");
            load();
            return on;
        } catch (Exception e) {
            plugin.getLogger().warning("Could not change announcements.yml: " + e.getMessage());
            return null;
        }
    }

    /** The file's lines with announcements.<id>.enabled set; null if the announcement isn't found. */
    static List<String> setEnabled(List<String> lines, String id, boolean on) {
        int section = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).matches("announcements:\\s*(#.*)?")) {
                section = i;
                break;
            }
        }
        if (section < 0) {
            return null;
        }
        java.util.regex.Pattern header = java.util.regex.Pattern.compile("^(\\s+)[\"']?" + java.util.regex.Pattern.quote(id)
                + "[\"']?:\\s*(#.*)?$");
        for (int i = section + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!line.isBlank() && !line.startsWith(" ") && !line.startsWith("#")) {
                break; // past the announcements section
            }
            java.util.regex.Matcher m = header.matcher(line);
            if (!m.matches()) {
                continue;
            }
            int indent = m.group(1).length();
            String childIndent = null;
            for (int j = i + 1; j < lines.size(); j++) {
                String l = lines.get(j);
                if (l.isBlank() || l.trim().startsWith("#")) {
                    continue;
                }
                int ind = l.length() - l.stripLeading().length();
                if (ind <= indent) {
                    break;
                }
                if (childIndent == null) {
                    childIndent = l.substring(0, ind);
                }
                if (ind == childIndent.length() && l.stripLeading().startsWith("enabled:")) {
                    String comment = l.contains("#") ? "  " + l.substring(l.indexOf('#')) : "";
                    lines.set(j, childIndent + "enabled: " + on + comment);
                    return lines;
                }
            }
            lines.add(i + 1, (childIndent != null ? childIndent : " ".repeat(indent + 2)) + "enabled: " + on);
            return lines;
        }
        return null;
    }

    public static List<CoreCommand> commands(PHUWMCCore plugin, AnnouncementsModule module) {
        return List.of(new AnnouncementsCommand(plugin, module));
    }

    /** /announcements */
    static final class AnnouncementsCommand extends CoreCommand {
        private final AnnouncementsModule m;

        AnnouncementsCommand(PHUWMCCore plugin, AnnouncementsModule m) {
            super(plugin, "announcements", "Manage the timed announcements", List.of("announce"), "announcements", PERMISSION);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "reload" -> {
                    ReloadResult r = m.reload();
                    messages().send(sender, r == ReloadResult.FAILED ? "announcements.reload-failed" : "announcements.reloaded",
                            Placeholder.unparsed("count", String.valueOf(m.settings().announcements().size())),
                            Placeholder.unparsed("warnings", r == ReloadResult.SUCCESS ? "" : " (with warnings, see the console)"));
                }
                case "list" -> list(sender);
                case "toggle" -> {
                    Announcement a = need(sender, args, "toggle");
                    if (a != null) {
                        Boolean on = m.toggle(a);
                        if (on == null) {
                            messages().send(sender, "storage-error");
                        } else {
                            messages().send(sender, on ? "announcements.toggled-on" : "announcements.toggled-off",
                                    Placeholder.unparsed("id", a.id()));
                        }
                    }
                }
                case "broadcast", "send" -> {
                    Announcement a = need(sender, args, "broadcast");
                    if (a != null) {
                        Integer index = which(sender, a, args);
                        if (index != null) {
                            int n = m.broadcast(a, index);
                            messages().send(sender, "announcements.sent", Placeholder.unparsed("id", a.id()),
                                    Placeholder.unparsed("players", String.valueOf(n)));
                        }
                    }
                }
                case "preview" -> {
                    Announcement a = need(sender, args, "preview");
                    if (a != null) {
                        Integer index = which(sender, a, args);
                        if (index != null) {
                            sender.sendMessage(m.render(a, index < 0 ? m.nextIndex(a) : index,
                                    sender instanceof Player p ? p : null));
                        }
                    }
                }
                case "next" -> {
                    Announcement a = m.next();
                    if (a == null) {
                        messages().send(sender, "announcements.none-on");
                        return;
                    }
                    if (args.length > 1 && args[1].equalsIgnoreCase("send")) {
                        int n = m.broadcast(a, -1);
                        messages().send(sender, "announcements.sent", Placeholder.unparsed("id", a.id()),
                                Placeholder.unparsed("players", String.valueOf(n)));
                    } else {
                        messages().send(sender, "announcements.next", Placeholder.unparsed("id", a.id()),
                                Placeholder.unparsed("in", time(m.nextIn(a))),
                                Placeholder.unparsed("message", (m.nextIndex(a) + 1) + "/" + a.messages().size()));
                    }
                }
                default -> messages().sendList(sender, "announcements.help");
            }
        }

        private static String time(long ms) {
            return ms <= 0 ? "now" : Durations.format(Math.max(1000, ms));
        }

        private void list(CommandSender sender) {
            var all = m.settings().announcements().values();
            messages().send(sender, "announcements.list-header", Placeholder.unparsed("count", String.valueOf(all.size())));
            if (all.isEmpty()) {
                messages().send(sender, "announcements.list-empty");
                return;
            }
            for (Announcement a : all) {
                long in = m.nextIn(a);
                sender.sendMessage(Text.parse(messages().raw(a.enabled() ? "announcements.list-line-on" : "announcements.list-line-off"),
                        Placeholder.unparsed("id", a.id()),
                        Placeholder.unparsed("interval", Durations.format(a.intervalMs())),
                        Placeholder.unparsed("mode", a.mode().name().toLowerCase(Locale.ROOT)),
                        Placeholder.unparsed("messages", String.valueOf(a.messages().size())),
                        Placeholder.unparsed("next", in < 0 ? "-" : time(in))));
            }
        }

        private Announcement need(CommandSender sender, String[] args, String sub) {
            if (args.length < 2) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/announcements " + sub + " <id>"));
                return null;
            }
            Announcement a = m.find(args[1]);
            if (a == null) {
                messages().send(sender, "announcements.unknown", Placeholder.unparsed("id", args[1]),
                        Placeholder.unparsed("ids", String.join(", ", m.settings().announcements().keySet())));
            }
            return a;
        }

        /** Optional message number (1-based) as the third word; -1 = the next one. Null = invalid (already told). */
        private Integer which(CommandSender sender, Announcement a, String[] args) {
            if (args.length < 3) {
                return -1;
            }
            try {
                int n = Integer.parseInt(args[2]);
                if (n >= 1 && n <= a.messages().size()) {
                    return n - 1;
                }
            } catch (NumberFormatException ignored) {
                // fall through
            }
            messages().send(sender, "announcements.bad-number", Placeholder.unparsed("input", args[2]),
                    Placeholder.unparsed("count", String.valueOf(a.messages().size())));
            return null;
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                return List.of("list", "toggle", "broadcast", "preview", "next", "reload");
            }
            if (args.length == 2 && List.of("toggle", "broadcast", "send", "preview").contains(args[0].toLowerCase(Locale.ROOT))) {
                return new ArrayList<>(m.settings().announcements().keySet());
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("next")) {
                return List.of("send");
            }
            if (args.length == 3) {
                Announcement a = m.find(args[1]);
                if (a != null) {
                    List<String> out = new ArrayList<>();
                    for (int i = 1; i <= a.messages().size(); i++) {
                        out.add(String.valueOf(i));
                    }
                    return out;
                }
            }
            return List.of();
        }
    }
}
