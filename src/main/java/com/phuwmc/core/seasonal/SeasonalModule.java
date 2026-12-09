package com.phuwmc.core.seasonal;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.util.CachedServerIcon;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Seasonal server icon (seasonal.yml): the multiplayer list shows a different logo during
 * events (Valentine's Day, Easter, Pride Month, Halloween, Christmas...), then the normal one
 * again. Promotional overlays (a "SALE" banner...) can be layered on top of whichever logo is
 * showing. The image files are only read, never changed: the result is made in memory.
 *
 * <p>The icon is only part of the server-list ping, so players see a change the next time
 * their multiplayer screen refreshes it (opening the list or pressing Refresh). Nobody needs
 * to reconnect, and players already on the server are not affected.
 */
public final class SeasonalModule extends Module implements Listener {

    public static final String USE = "phuwmc.seasonal";
    private static final List<String> BUNDLED = List.of("valentines", "easter", "pride", "halloween", "christmas");
    private static final Pattern DAY = Pattern.compile("^(\\d{1,2})-(\\d{1,2})$");
    private static final Pattern EASTER = Pattern.compile("^easter\\s*([+-]\\s*\\d{1,3})?$");

    /** A day in the year: a fixed month and day, or a number of days from Easter Sunday. */
    record Day(int month, int day, boolean easter, int offset, String text) {
        static Day parse(String raw) {
            String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            Matcher e = EASTER.matcher(s);
            if (e.matches()) {
                int off = e.group(1) == null ? 0 : Integer.parseInt(e.group(1).replace(" ", "").replace("+", ""));
                return new Day(0, 0, true, off, s);
            }
            Matcher m = DAY.matcher(s);
            if (m.matches()) {
                int month = Integer.parseInt(m.group(1));
                int day = Integer.parseInt(m.group(2));
                LocalDate.of(2024, month, day); // throws for a day that never exists (2024 has 29 Feb)
                return new Day(month, day, false, 0, s);
            }
            throw new IllegalArgumentException("\"" + raw + "\" should be MM-DD (like 10-31), easter, or easter-2 / easter+1");
        }

        LocalDate in(int year) {
            if (easter) {
                return easterSunday(year).plusDays(offset);
            }
            // 29 February in a year without one is the 28th.
            return LocalDate.of(year, month, Math.min(day, java.time.YearMonth.of(year, month).lengthOfMonth()));
        }
    }

    /** One event: its image (in icons/seasonal/) and the days it covers, start to end inclusive. */
    public record Event(String id, String name, String image, Day start, Day end, boolean enabled) {
        boolean covers(LocalDate date) {
            for (int year = date.getYear() - 1; year <= date.getYear(); year++) {
                LocalDate from = start.in(year);
                LocalDate to = end.in(year);
                if (to.isBefore(from)) {
                    to = end.in(year + 1); // runs over New Year, e.g. 12-20 to 01-05
                }
                if (!date.isBefore(from) && !date.isAfter(to)) {
                    return true;
                }
            }
            return false;
        }
    }

    public record Settings(ZoneId zone, String defaultIcon, Map<String, Event> events, boolean overlaysEnabled) {
        static Settings from(Cfg c) {
            String zoneName = c.string("timezone");
            ZoneId zone;
            try {
                zone = ZoneId.of(zoneName.isBlank() ? "Australia/Darwin" : zoneName);
            } catch (DateTimeException e) {
                c.warn("timezone \"" + zoneName + "\" is not a time zone (examples: Australia/Darwin, Australia/Sydney, Europe/London). Using Australia/Darwin.");
                zone = ZoneId.of("Australia/Darwin");
            }
            Map<String, Event> events = new LinkedHashMap<>();
            ConfigurationSection section = c.user().isConfigurationSection("events") ? c.user().getConfigurationSection("events")
                    : c.bundled() == null ? null : c.bundled().getConfigurationSection("events");
            if (section != null) {
                for (String id : section.getKeys(false)) {
                    ConfigurationSection e = section.getConfigurationSection(id);
                    if (e == null) {
                        c.warn("events." + id + " should be a section with image, start and end.");
                        continue;
                    }
                    try {
                        Day start = Day.parse(e.getString("start", ""));
                        Day end = Day.parse(e.getString("end", e.getString("start", "")));
                        String key = id.toLowerCase(Locale.ROOT);
                        events.put(key, new Event(key, e.getString("name", id), e.getString("image", key + ".png"),
                                start, end, e.getBoolean("enabled", true)));
                    } catch (RuntimeException ex) {
                        c.warn("events." + id + ": " + ex.getMessage() + ". This event is skipped.");
                    }
                }
            }
            return new Settings(zone, c.string("default-icon"), java.util.Collections.unmodifiableMap(events), c.bool("overlays-enabled"));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    /** What /seasonal set, /seasonal date and /seasonal overlay chose (data/seasonal.yml). */
    private volatile String forced;
    private volatile LocalDate testDate;
    private volatile List<String> overlays = List.of();
    /** Images read on enable and reload: event id or "overlay:name" or "default" -> 64x64 image. */
    private volatile Map<String, BufferedImage> images = Map.of();
    private final List<String> missing = new ArrayList<>();
    private volatile String cachedKey;
    private volatile CachedServerIcon cachedIcon;
    private volatile String lastLogged = "";

    public SeasonalModule(PHUWMCCore plugin) {
        super(plugin, "seasonal");
        this.file = new ConfigFile(plugin, "seasonal.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        saveDefaultImages();
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        loadState();
        boolean ok = loadImages();
        listen(this);
        repeat(this::logChange, 40, 20 * 60);
        return ok ? loaded.result() : ReloadResult.WARNINGS.and(loaded.result());
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        loadState();
        boolean ok = loadImages();
        logChange();
        return ok ? loaded.result() : ReloadResult.WARNINGS.and(loaded.result());
    }

    // ---- Files ------------------------------------------------------------------------------

    private File icons() {
        return new File(plugin.getDataFolder(), "icons");
    }

    /** The example images are written once, only into folders that don't exist yet. Existing files are never replaced. */
    private void saveDefaultImages() {
        File seasonal = new File(icons(), "seasonal");
        if (!seasonal.exists()) {
            for (String id : BUNDLED) {
                plugin.saveResource("icons/seasonal/" + id + ".png", false);
            }
        }
        File overlayFolder = new File(icons(), "overlays");
        if (!overlayFolder.exists()) {
            plugin.saveResource("icons/overlays/sale.png", false);
        }
    }

    private File stateFile() {
        return new File(new File(plugin.getDataFolder(), "data"), "seasonal.yml");
    }

    private void loadState() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(stateFile());
        String f = y.getString("forced-event", "");
        forced = f.isBlank() ? null : f.toLowerCase(Locale.ROOT);
        String d = y.getString("test-date", "");
        try {
            testDate = d.isBlank() ? null : LocalDate.parse(d);
        } catch (DateTimeParseException e) {
            testDate = null;
        }
        overlays = List.copyOf(y.getStringList("overlays"));
    }

    private void saveState() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Set by /seasonal set, /seasonal date and /seasonal overlay. /seasonal reset clears the first two."));
        y.set("forced-event", forced == null ? "" : forced);
        y.set("test-date", testDate == null ? "" : testDate.toString());
        y.set("overlays", overlays);
        try {
            File f = stateFile();
            f.getParentFile().mkdirs();
            y.save(f);
        } catch (IOException e) {
            plugin.getLogger().warning("[Seasonal] Could not save data/seasonal.yml: " + e.getMessage());
        }
    }

    /** Reads every image once (event images, the default logo, overlays), scaled to 64x64. */
    private boolean loadImages() {
        Settings s = settings;
        Map<String, BufferedImage> out = new LinkedHashMap<>();
        List<String> bad = new ArrayList<>();
        for (Event e : s.events().values()) {
            BufferedImage img = read(new File(icons(), "seasonal"), e.image(), bad);
            if (img != null) {
                out.put(e.id(), img);
            }
        }
        if (!s.defaultIcon().isBlank()) {
            BufferedImage img = read(icons(), s.defaultIcon(), bad);
            if (img != null) {
                out.put("default", img);
            }
        }
        File overlayFolder = new File(icons(), "overlays");
        File[] files = overlayFolder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".png"));
        if (files != null) {
            for (File f : files) {
                BufferedImage img = read(overlayFolder, f.getName(), bad);
                if (img != null) {
                    out.put("overlay:" + f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT), img);
                }
            }
        }
        images = Map.copyOf(out);
        synchronized (missing) {
            missing.clear();
            missing.addAll(bad);
        }
        cachedKey = null;
        for (String b : bad) {
            plugin.getLogger().warning("[Seasonal] " + b);
        }
        return bad.isEmpty();
    }

    private static BufferedImage read(File folder, String name, List<String> bad) {
        File f = new File(folder, name);
        Path root = folder.toPath().toAbsolutePath().normalize();
        if (!f.toPath().toAbsolutePath().normalize().startsWith(root)) {
            bad.add("Image '" + name + "' must be inside " + folder.getPath() + ".");
            return null;
        }
        if (!f.isFile()) {
            bad.add("Missing image " + folder.getName() + "/" + name + " (plugins/PHUWMC/icons/...). That logo can't be shown.");
            return null;
        }
        try (var in = Files.newInputStream(f.toPath())) {
            BufferedImage img = ImageIO.read(in);
            if (img == null) {
                bad.add(folder.getName() + "/" + name + " is not a PNG image.");
                return null;
            }
            return scale(img);
        } catch (IOException e) {
            bad.add("Could not read " + folder.getName() + "/" + name + ": " + e.getMessage());
            return null;
        }
    }

    private static BufferedImage scale(BufferedImage source) {
        BufferedImage out = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        boolean exact = source.getWidth() == 64 && source.getHeight() == 64;
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, exact
                ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(source, 0, 0, 64, 64, null);
        g.dispose();
        return out;
    }

    // ---- What is showing --------------------------------------------------------------------

    /** Today in the configured time zone, or the /seasonal date test day. */
    public LocalDate today() {
        LocalDate t = testDate;
        return t != null ? t : LocalDate.now(settings.zone());
    }

    /** The event showing now: the one /seasonal set chose, else the first in the file whose dates cover today. */
    public Event active() {
        Settings s = settings;
        String f = forced;
        if (f != null && s.events().containsKey(f)) {
            return s.events().get(f);
        }
        LocalDate day = today();
        for (Event e : s.events().values()) {
            if (e.enabled() && e.covers(day)) {
                return e;
            }
        }
        return null;
    }

    private List<String> activeOverlays() {
        if (!settings.overlaysEnabled()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String o : overlays) {
            if (images.containsKey("overlay:" + o)) {
                out.add(o);
            }
        }
        return out;
    }

    /** The icon to send, or null to leave the MOTD module's icon alone (no event, no overlay). */
    synchronized CachedServerIcon icon() {
        Event e = active();
        List<String> ov = activeOverlays();
        Map<String, BufferedImage> imgs = images;
        BufferedImage base = e != null ? imgs.get(e.id()) : null;
        if (base == null && ov.isEmpty()) {
            return null;
        }
        if (base == null) {
            base = imgs.get("default");
            if (base == null) {
                return null;
            }
        }
        String key = (e == null || !imgs.containsKey(e.id()) ? "default" : e.id()) + "|" + String.join(",", ov);
        if (key.equals(cachedKey) && cachedIcon != null) {
            return cachedIcon;
        }
        BufferedImage out = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(base, 0, 0, null);
        for (String o : ov) {
            g.drawImage(imgs.get("overlay:" + o), 0, 0, null);
        }
        g.dispose();
        try {
            cachedIcon = Bukkit.loadServerIcon(out);
            cachedKey = key;
        } catch (Exception ex) {
            plugin.getLogger().warning("[Seasonal] Could not make the server icon: " + ex.getMessage());
            return null;
        }
        return cachedIcon;
    }

    /**
     * /seasonal export: saves the icon showing now (event logo + overlays, or the normal logo) as
     * plugins/PHUWMC/current-icon.png, 64x64, for a host panel that wants the icon uploaded by hand.
     */
    File exportCurrent() throws IOException {
        Event e = active();
        Map<String, BufferedImage> imgs = images;
        BufferedImage base = e != null ? imgs.get(e.id()) : null;
        if (base == null) {
            base = imgs.get("default");
        }
        if (base == null) {
            throw new IOException("no image to export (icons/" + settings.defaultIcon() + " is missing)");
        }
        BufferedImage out = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(base, 0, 0, null);
        for (String o : activeOverlays()) {
            g.drawImage(imgs.get("overlay:" + o), 0, 0, null);
        }
        g.dispose();
        File file = new File(plugin.getDataFolder(), "current-icon.png");
        ImageIO.write(out, "png", file);
        return file;
    }

    /** What the server list shows, for /seasonal status and the console. */
    String describe() {
        Event e = active();
        List<String> ov = activeOverlays();
        String base = e != null && images.containsKey(e.id()) ? e.name() + " (icons/seasonal/" + e.image() + ")"
                : ov.isEmpty() ? "the normal logo (motd.yml)" : "the normal logo (icons/" + settings.defaultIcon() + ")";
        return ov.isEmpty() ? base : base + " + overlay " + String.join(", ", ov);
    }

    private void logChange() {
        String now = describe();
        if (!now.equals(lastLogged)) {
            lastLogged = now;
            plugin.getLogger().info("[Seasonal] Server list icon: " + now + ". Players see it the next time their server list refreshes.");
        }
    }

    // HIGH: after the MOTD module (NORMAL) has set its icon, so an event's logo wins.
    @EventHandler(priority = EventPriority.HIGH)
    public void onPing(PaperServerListPingEvent event) {
        CachedServerIcon icon = icon();
        if (icon != null) {
            event.setServerIcon(icon);
        }
    }

    /** The next date an event starts (not counting one running today), within a year. */
    private Object[] next() {
        LocalDate day = today();
        for (int i = 1; i <= 370; i++) {
            LocalDate d = day.plusDays(i);
            for (Event e : settings.events().values()) {
                if (e.enabled() && e.covers(d) && !e.covers(d.minusDays(1))) {
                    return new Object[]{e, d};
                }
            }
        }
        return null;
    }

    /** Easter Sunday (Gregorian calendar, the anonymous algorithm). */
    public static LocalDate easterSunday(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = (h + l - 7 * m + 114) % 31 + 1;
        return LocalDate.of(year, month, day);
    }

    // ---- /seasonal ----------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, SeasonalModule module) {
        return List.of(new Command(plugin, module));
    }

    static final class Command extends CoreCommand {
        private static final DateTimeFormatter NICE = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH);
        private final SeasonalModule m;

        Command(PHUWMCCore plugin, SeasonalModule m) {
            super(plugin, "seasonal", "Seasonal server icon: status, set, reset, date, overlay, reload", List.of(), "seasonal", USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
            Settings s = m.settings;
            switch (sub) {
                case "status" -> status(sender);
                case "reload" -> {
                    ReloadResult r = m.reload();
                    messages().send(sender, r == ReloadResult.FAILED ? "seasonal.reload-failed" : "seasonal.reloaded",
                            Placeholder.unparsed("count", String.valueOf(m.settings.events().size())));
                    status(sender);
                }
                case "set" -> {
                    if (args.length < 2) {
                        messages().send(sender, "usage", Placeholder.unparsed("usage", "/seasonal set <" + String.join("|", s.events().keySet()) + ">"));
                        return;
                    }
                    String id = args[1].toLowerCase(Locale.ROOT);
                    if (!s.events().containsKey(id)) {
                        messages().send(sender, "seasonal.unknown-event", Placeholder.unparsed("event", args[1]),
                                Placeholder.unparsed("events", String.join(", ", s.events().keySet())));
                        return;
                    }
                    m.forced = id;
                    m.saveState();
                    m.logChange();
                    messages().send(sender, "seasonal.set", Placeholder.unparsed("event", s.events().get(id).name()));
                }
                case "reset" -> {
                    m.forced = null;
                    m.testDate = null;
                    m.saveState();
                    m.logChange();
                    messages().send(sender, "seasonal.reset", Placeholder.unparsed("icon", m.describe()));
                }
                case "date" -> {
                    if (args.length < 2) {
                        messages().send(sender, "usage", Placeholder.unparsed("usage", "/seasonal date <yyyy-mm-dd|reset>"));
                        return;
                    }
                    if (args[1].equalsIgnoreCase("reset")) {
                        m.testDate = null;
                    } else {
                        try {
                            m.testDate = LocalDate.parse(args[1]);
                        } catch (DateTimeParseException e) {
                            messages().send(sender, "usage", Placeholder.unparsed("usage", "/seasonal date <yyyy-mm-dd|reset>   e.g. /seasonal date 2027-10-31"));
                            return;
                        }
                    }
                    m.saveState();
                    m.logChange();
                    messages().send(sender, "seasonal.date", Placeholder.unparsed("date", m.today().format(NICE)),
                            Placeholder.unparsed("icon", m.describe()));
                }
                case "overlay" -> overlay(sender, args);
                case "export" -> {
                    try {
                        File f = m.exportCurrent();
                        messages().send(sender, "seasonal.exported", Placeholder.unparsed("icon", m.describe()),
                                Placeholder.unparsed("kb", String.valueOf(Math.max(1, f.length() / 1024))));
                    } catch (IOException e) {
                        messages().send(sender, "seasonal.export-failed", Placeholder.unparsed("reason", String.valueOf(e.getMessage())));
                    }
                }
                default -> messages().send(sender, "usage", Placeholder.unparsed("usage", "/seasonal <status|set|reset|date|overlay|export|reload>"));
            }
        }

        private void overlay(CommandSender sender, String[] args) {
            String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
            List<String> available = new ArrayList<>();
            for (String k : m.images.keySet()) {
                if (k.startsWith("overlay:")) {
                    available.add(k.substring(8));
                }
            }
            switch (action) {
                case "enable" -> {
                    if (args.length < 3) {
                        messages().send(sender, "usage", Placeholder.unparsed("usage", "/seasonal overlay enable <" + String.join("|", available) + ">"));
                        return;
                    }
                    String name = args[2].toLowerCase(Locale.ROOT).replaceAll("\\.png$", "");
                    if (!available.contains(name)) {
                        messages().send(sender, "seasonal.unknown-overlay", Placeholder.unparsed("overlay", name),
                                Placeholder.unparsed("overlays", available.isEmpty() ? "none" : String.join(", ", available)));
                        return;
                    }
                    List<String> list = new ArrayList<>(m.overlays);
                    list.remove(name);
                    list.add(name);
                    m.overlays = List.copyOf(list);
                    m.saveState();
                    m.logChange();
                    messages().send(sender, m.settings.overlaysEnabled() ? "seasonal.overlay-on" : "seasonal.overlays-off",
                            Placeholder.unparsed("overlay", name), Placeholder.unparsed("icon", m.describe()));
                }
                case "disable" -> {
                    String name = args.length > 2 ? args[2].toLowerCase(Locale.ROOT).replaceAll("\\.png$", "") : null;
                    List<String> list = new ArrayList<>(m.overlays);
                    if (name == null) {
                        list.clear();
                    } else {
                        list.remove(name);
                    }
                    m.overlays = List.copyOf(list);
                    m.saveState();
                    m.logChange();
                    messages().send(sender, "seasonal.overlay-off", Placeholder.unparsed("overlay", name == null ? "every overlay" : name),
                            Placeholder.unparsed("icon", m.describe()));
                }
                default -> messages().send(sender, "seasonal.overlay-list",
                        Placeholder.unparsed("overlays", available.isEmpty() ? "none (put PNGs in icons/overlays/)" : String.join(", ", available)),
                        Placeholder.unparsed("active", m.overlays.isEmpty() ? "none" : String.join(", ", m.overlays)));
            }
        }

        private void status(CommandSender sender) {
            Settings s = m.settings;
            Event e = m.active();
            String reason = e == null ? "no event today" : (m.forced != null && m.forced.equals(e.id()) ? "forced with /seasonal set" : "its dates cover today");
            LocalDate today = m.today();
            messages().send(sender, "seasonal.status-icon", Placeholder.unparsed("icon", m.describe()), Placeholder.unparsed("reason", reason));
            messages().send(sender, "seasonal.status-date", Placeholder.unparsed("date", today.format(NICE)),
                    Placeholder.unparsed("zone", s.zone().getId()),
                    Placeholder.unparsed("test", m.testDate == null ? "" : " (test date: /seasonal date reset)"));
            Object[] next = m.next();
            if (next != null) {
                messages().send(sender, "seasonal.status-next", Placeholder.unparsed("event", ((Event) next[0]).name()),
                        Placeholder.unparsed("date", ((LocalDate) next[1]).format(NICE)));
            }
            messages().send(sender, "seasonal.status-easter", Placeholder.unparsed("date", easterSunday(today.getYear()).format(NICE)));
            List<String> events = new ArrayList<>();
            for (Event ev : s.events().values()) {
                events.add(ev.id() + (ev.enabled() ? "" : " (off)") + " " + ev.start().text() + (ev.end().equals(ev.start()) ? "" : " to " + ev.end().text()));
            }
            messages().send(sender, "seasonal.status-events", Placeholder.unparsed("events", String.join("; ", events)));
            messages().send(sender, "seasonal.status-overlays", Placeholder.unparsed("active", m.overlays.isEmpty() ? "none" : String.join(", ", m.overlays)),
                    Placeholder.unparsed("off", s.overlaysEnabled() ? "" : " (overlays-enabled is false in seasonal.yml)"));
            synchronized (m.missing) {
                for (String b : m.missing) {
                    messages().send(sender, "seasonal.status-missing", Placeholder.unparsed("problem", b));
                }
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                return List.of("status", "set", "reset", "date", "overlay", "export", "reload");
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("set")) {
                return new ArrayList<>(m.settings.events().keySet());
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("date")) {
                return List.of("reset", m.today().toString());
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("overlay")) {
                return List.of("enable", "disable", "list");
            }
            if (args.length == 3 && args[0].equalsIgnoreCase("overlay")) {
                List<String> out = new ArrayList<>();
                if (args[1].equalsIgnoreCase("disable")) {
                    return new ArrayList<>(m.overlays);
                }
                for (String k : m.images.keySet()) {
                    if (k.startsWith("overlay:")) {
                        out.add(k.substring(8));
                    }
                }
                return out;
            }
            return List.of();
        }
    }
}
