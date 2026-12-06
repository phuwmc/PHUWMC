package com.phuwmc.core.studio;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * Studio Link (studio-link.yml): the Creator Studio sends files straight to the server, and
 * nothing changes until an admin runs /studio apply.
 *
 * <ol>
 *   <li>An admin runs /studio link and gets a one-time code (10 minutes).</li>
 *   <li>The Studio pairs with the code and gets a token (kept in the browser).</li>
 *   <li>The Studio uploads files; they wait in plugins/PHUWMC/studio-inbox/ and admins are told.</li>
 *   <li>/studio apply checks each file, backs up the current one (backups/), puts it in place and
 *       reloads that part of the plugin. /studio discard throws them away.</li>
 * </ol>
 * Only known files are accepted (announcements.yml, hud.yml, holograms/*.json and
 * resourcepack/phuwmcpack.zip), at most max-upload-mb each. Tokens are stored hashed.
 */
public final class StudioLinkModule extends Module {

    public static final String ADMIN = "phuwmc.studio.admin";

    /** file name -> module to reload after applying it */
    static final Map<String, String> TARGETS = new LinkedHashMap<>();

    static {
        TARGETS.put("announcements.yml", "announcements");
        TARGETS.put("hud.yml", "hud");
        TARGETS.put("resourcepack/" + com.phuwmc.core.resourcepack.PackFile.NAME, "resourcepack");
    }

    public record Settings(boolean enabled, String bind, int port, int maxUploadMb) {
        static Settings from(Cfg c) {
            return new Settings(c.bool("enabled"), c.string("bind-address").trim(), c.integer("port", 1, 65535),
                    c.integer("max-upload-mb", 1, 100));
        }
    }

    private final ConfigFile file;
    private volatile Settings settings;
    private HttpServer server;
    private final SecureRandom random = new SecureRandom();
    /** code -> expiry */
    private final Map<String, Long> codes = new ConcurrentHashMap<>();
    /** client address -> failed attempts in the current minute */
    private final Map<String, int[]> failures = new ConcurrentHashMap<>();
    private volatile List<String> tokenHashes = List.of();

    public StudioLinkModule(PHUWMCCore plugin) {
        super(plugin, "studiolink");
        this.file = new ConfigFile(plugin, "studio-link.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(Settings::from);
        loadTokens();
        ReloadResult r = loaded.result();
        if (settings.enabled() && !start()) {
            r = ReloadResult.WARNINGS.and(r);
        }
        repeat(() -> failures.clear(), 1200, 1200);
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        stop();
        settings = loaded.value();
        loadTokens();
        return settings.enabled() && !start() ? ReloadResult.WARNINGS.and(loaded.result()) : loaded.result();
    }

    @Override
    protected void onDisable() {
        stop();
    }

    Path inbox() {
        return plugin.getDataFolder().toPath().resolve("studio-inbox");
    }

    private Path tokenFile() {
        return plugin.getDataFolder().toPath().resolve("data").resolve("studio-link.yml");
    }

    // ---- Tokens -----------------------------------------------------------------------------

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void loadTokens() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(tokenFile().toFile());
        tokenHashes = List.copyOf(y.getStringList("tokens"));
    }

    private synchronized void saveTokens(List<String> hashes) {
        tokenHashes = List.copyOf(hashes);
        YamlConfiguration y = new YamlConfiguration();
        y.set("tokens", hashes);
        y.setComments("tokens", List.of("Hashes of the Creator Studio links allowed to send files. /studio unlink clears them."));
        try {
            Files.createDirectories(tokenFile().getParent());
            y.save(tokenFile().toFile());
        } catch (IOException e) {
            plugin.getLogger().warning("[Studio Link] Could not save data/studio-link.yml: " + e.getMessage());
        }
    }

    private String randomString(int bytes) {
        byte[] b = new byte[bytes];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    /** A new one-time pairing code, e.g. "4F7-2KQ". */
    String newCode() {
        String alphabet = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        String code = sb.substring(0, 3) + "-" + sb.substring(3);
        codes.put(code, System.currentTimeMillis() + 10 * 60_000L);
        return code;
    }

    private boolean validToken(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        byte[] h = hash(token).getBytes(StandardCharsets.UTF_8);
        boolean ok = false;
        for (String known : tokenHashes) {
            ok |= MessageDigest.isEqual(h, known.getBytes(StandardCharsets.UTF_8));
        }
        return ok;
    }

    // ---- Web server -----------------------------------------------------------------------

    private boolean start() {
        Settings s = settings;
        try {
            server = HttpServer.create(s.bind().isEmpty() ? new InetSocketAddress(s.port()) : new InetSocketAddress(s.bind(), s.port()), 8);
            server.setExecutor(Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "PHUWMC-StudioLink");
                t.setDaemon(true);
                return t;
            }));
            server.createContext("/studio/", this::handle);
            server.start();
            plugin.getLogger().info("[Studio Link] Listening on port " + s.port() + ". Pair the Creator Studio with /studio link.");
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("[Studio Link] Could not open port " + s.port() + ": " + e.getMessage());
            server = null;
            return false;
        }
    }

    private void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    public int port() {
        return server == null ? -1 : server.getAddress().getPort();
    }

    private void reply(HttpExchange ex, int status, JsonObject body) throws IOException {
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static JsonObject error(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", message);
        return o;
    }

    private void handle(HttpExchange ex) throws IOException {
        try (ex) {
            // The Studio runs from a file or another site, so it needs CORS.
            ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
            ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Authorization, Content-Type");
            ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
            // Chrome asks this before a page reaches a server on a local network address.
            ex.getResponseHeaders().set("Access-Control-Allow-Private-Network", "true");
            if (ex.getRequestMethod().equals("OPTIONS")) {
                ex.sendResponseHeaders(204, -1);
                return;
            }
            String ip = ex.getRemoteAddress().getAddress().getHostAddress();
            int[] fails = failures.computeIfAbsent(ip, k -> new int[1]);
            if (fails[0] >= 10) {
                reply(ex, 429, error("Too many wrong codes or tokens. Wait a minute."));
                return;
            }
            String path = ex.getRequestURI().getPath();
            switch (path) {
                case "/studio/pair" -> pair(ex, fails);
                case "/studio/upload" -> upload(ex, fails);
                case "/studio/status" -> status(ex, fails);
                default -> reply(ex, 404, error("Unknown request"));
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[Studio Link] Request failed: " + e);
        }
    }

    private String bearer(HttpExchange ex) {
        String h = ex.getRequestHeaders().getFirst("Authorization");
        return h != null && h.startsWith("Bearer ") ? h.substring(7).trim() : null;
    }

    private void pair(HttpExchange ex, int[] fails) throws IOException {
        if (!ex.getRequestMethod().equals("POST")) {
            reply(ex, 405, error("POST only"));
            return;
        }
        String code;
        try (InputStream in = ex.getRequestBody()) {
            code = JsonParser.parseString(new String(in.readNBytes(1024), StandardCharsets.UTF_8)).getAsJsonObject()
                    .get("code").getAsString().trim().toUpperCase(Locale.ROOT);
        } catch (RuntimeException e) {
            reply(ex, 400, error("Send {\"code\": \"...\"}"));
            return;
        }
        Long expires = codes.remove(code);
        if (expires == null || expires < System.currentTimeMillis()) {
            fails[0]++;
            reply(ex, 403, error("That code is wrong or has expired. Run /studio link in game for a new one."));
            return;
        }
        String token = randomString(24);
        List<String> hashes = new ArrayList<>(tokenHashes);
        hashes.add(hash(token));
        saveTokens(hashes);
        plugin.getLogger().info("[Studio Link] A Creator Studio was linked from " + ex.getRemoteAddress().getAddress().getHostAddress() + ".");
        plugin.sync(() -> tellAdmins("studio.linked"));
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("token", token);
        o.addProperty("server", plugin.coreSettings().serverName());
        JsonArray files = new JsonArray();
        TARGETS.keySet().forEach(files::add);
        files.add("holograms/<name>.json");
        o.add("files", files);
        reply(ex, 200, o);
    }

    /** Which files may be sent, and where they go. */
    static String allowed(String name) {
        if (name == null) {
            return null;
        }
        if (TARGETS.containsKey(name)) {
            return name;
        }
        if (name.equals("resourcepack/pack.zip")) {
            // Studio copies from before the pack was always called phuwmcpack.zip.
            return "resourcepack/" + com.phuwmc.core.resourcepack.PackFile.NAME;
        }
        if (name.matches("holograms/[a-z0-9_\\-]{1,32}\\.json")) {
            return name;
        }
        return null;
    }

    private void upload(HttpExchange ex, int[] fails) throws IOException {
        if (!ex.getRequestMethod().equals("POST")) {
            reply(ex, 405, error("POST only"));
            return;
        }
        if (!validToken(bearer(ex))) {
            fails[0]++;
            reply(ex, 401, error("Not linked. Pair again with a code from /studio link."));
            return;
        }
        String query = ex.getRequestURI().getRawQuery();
        String name = null;
        if (query != null) {
            for (String part : query.split("&")) {
                if (part.startsWith("file=")) {
                    name = java.net.URLDecoder.decode(part.substring(5), StandardCharsets.UTF_8);
                }
            }
        }
        String target = allowed(name);
        if (target == null) {
            reply(ex, 400, error("Files that can be sent: " + String.join(", ", TARGETS.keySet()) + ", holograms/<name>.json"));
            return;
        }
        int max = settings.maxUploadMb() * 1024 * 1024;
        byte[] body;
        try (InputStream in = ex.getRequestBody()) {
            body = in.readNBytes(max + 1);
        }
        if (body.length > max) {
            reply(ex, 413, error("Too large (the limit is " + settings.maxUploadMb() + " MB, max-upload-mb in studio-link.yml)."));
            return;
        }
        String problem = check(target, body);
        if (problem != null) {
            reply(ex, 422, error(problem));
            return;
        }
        Path dest = inbox().resolve(target);
        Files.createDirectories(dest.getParent());
        Files.write(dest, body);
        plugin.getLogger().info("[Studio Link] Received " + target + " (" + body.length + " bytes). Waiting for /studio apply.");
        plugin.sync(() -> tellAdmins("studio.received", Placeholder.unparsed("file", target)));
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("staged", target);
        o.addProperty("next", "An admin runs /studio apply in game to use it.");
        reply(ex, 200, o);
    }

    private void status(HttpExchange ex, int[] fails) throws IOException {
        if (!validToken(bearer(ex))) {
            fails[0]++;
            reply(ex, 401, error("Not linked."));
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("server", plugin.coreSettings().serverName());
        JsonArray waiting = new JsonArray();
        staged().forEach(waiting::add);
        o.add("waiting", waiting);
        reply(ex, 200, o);
    }

    /** Why a file can't be used, or null. Also run again by /studio apply. */
    static String check(String target, byte[] body) {
        if (target.endsWith(".yml")) {
            YamlConfiguration y = new YamlConfiguration();
            try {
                y.loadFromString(new String(body, StandardCharsets.UTF_8));
            } catch (Exception e) {
                return target + " isn't valid YAML: " + e.getMessage();
            }
            return null;
        }
        if (target.endsWith(".json")) {
            try {
                JsonParser.parseString(new String(body, StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                return target + " isn't valid JSON: " + e.getMessage();
            }
            return null;
        }
        if (target.endsWith(".zip")) {
            // The same check the pack gets when it loads; refused only if it can't be used at all.
            var result = com.phuwmc.core.resourcepack.PackCheck.check(body, null);
            if (result.fatal()) {
                return result.problems().getFirst().message();
            }
            return null;
        }
        return "Unknown file type.";
    }

    List<String> staged() {
        List<String> out = new ArrayList<>();
        Path in = inbox();
        if (!Files.isDirectory(in)) {
            return out;
        }
        try (var walk = Files.walk(in)) {
            walk.filter(Files::isRegularFile).forEach(p -> out.add(in.relativize(p).toString().replace('\\', '/')));
        } catch (IOException ignored) {
            // empty
        }
        out.sort(null);
        return out;
    }

    private void tellAdmins(String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... tags) {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (p.hasPermission(ADMIN)) {
                plugin.messages().send(p, key, tags);
            }
        }
    }

    // ---- Applying -------------------------------------------------------------------------

    /** @return a line per file saying what happened */
    List<String> apply(String only) {
        List<String> report = new ArrayList<>();
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
        java.util.Set<String> reload = new java.util.LinkedHashSet<>();
        for (String name : staged()) {
            if (only != null && !only.equalsIgnoreCase(name)) {
                continue;
            }
            Path src = inbox().resolve(name);
            String target = allowed(name);
            try {
                byte[] body = Files.readAllBytes(src);
                String problem = target == null ? "not a file Studio Link can apply" : check(target, body);
                if (problem != null) {
                    report.add("<red>" + name + ": " + problem);
                    continue;
                }
                Path dest = plugin.getDataFolder().toPath().resolve(target);
                if (Files.exists(dest)) {
                    Path backup = plugin.getDataFolder().toPath().resolve("backups").resolve(stamp).resolve(target);
                    Files.createDirectories(backup.getParent());
                    Files.copy(dest, backup, StandardCopyOption.REPLACE_EXISTING);
                }
                Files.createDirectories(dest.getParent());
                Files.move(src, dest, StandardCopyOption.REPLACE_EXISTING);
                report.add("<success>" + name + "</success> <gray>applied" + (Files.exists(plugin.getDataFolder().toPath()
                        .resolve("backups").resolve(stamp).resolve(target)) ? " (old one in backups/" + stamp + ")" : ""));
                reload.add(target.startsWith("holograms/") ? "holograms" : TARGETS.get(target));
            } catch (IOException e) {
                report.add("<red>" + name + ": " + e.getMessage());
            }
        }
        for (String module : reload) {
            report.add("<gray>Reloaded " + module + ": <white>" + plugin.reloadModule(module));
        }
        return report;
    }

    int discard() {
        List<String> files = staged();
        for (String f : files) {
            try {
                Files.deleteIfExists(inbox().resolve(f));
            } catch (IOException ignored) {
                // left in place
            }
        }
        return files.size();
    }

    // ---- /studio --------------------------------------------------------------------------

    public static List<CoreCommand> commands(PHUWMCCore plugin, StudioLinkModule m) {
        return List.of(new StudioCommand(plugin, m));
    }

    static final class StudioCommand extends CoreCommand {
        private final StudioLinkModule m;

        StudioCommand(PHUWMCCore plugin, StudioLinkModule m) {
            super(plugin, "studio", "Creator Studio Link: pair, then apply what it sends", List.of(), "studiolink", ADMIN);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "link" -> {
                    if (m.server == null) {
                        messages().send(sender, "studio.not-running");
                        return;
                    }
                    messages().send(sender, "studio.code", Placeholder.unparsed("code", m.newCode()),
                            Placeholder.unparsed("port", String.valueOf(m.port())));
                }
                case "unlink" -> {
                    m.saveTokens(List.of());
                    messages().send(sender, "studio.unlinked");
                }
                case "apply" -> {
                    List<String> report = m.apply(args.length >= 2 ? args[1] : null);
                    if (report.isEmpty()) {
                        messages().send(sender, "studio.nothing");
                        return;
                    }
                    plugin.getLogger().info("[Studio Link] " + sender.getName() + " ran /studio apply.");
                    for (String line : report) {
                        sender.sendMessage(com.phuwmc.core.core.Text.parse(line));
                    }
                }
                case "discard" -> messages().send(sender, "studio.discarded", Placeholder.unparsed("count", String.valueOf(m.discard())));
                default -> {
                    List<String> waiting = m.staged();
                    messages().send(sender, "studio.status", Placeholder.unparsed("state", m.server == null ? "off" : "on, port " + m.port()),
                            Placeholder.unparsed("links", String.valueOf(m.tokenHashes.size())),
                            Placeholder.unparsed("waiting", waiting.isEmpty() ? "nothing" : String.join(", ", waiting)));
                }
            }
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                return List.of("status", "link", "apply", "discard", "unlink");
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("apply")) {
                return m.staged();
            }
            return List.of();
        }
    }
}
