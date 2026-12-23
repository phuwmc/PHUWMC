import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The public leaderboard: one page anyone can open. It is a program of its own on purpose. It has no login, no
 * database, no address of the Studio and nothing to steal: the Studio sends it the figures now and then, signed with
 * a key only the two know, and it shows the last ones it got. It keeps nothing on disk.
 *
 * Settings (environment): BOARD_KEY (the key the Studio shows), PORT.
 */
public final class Leaderboard {

    static final int MOST_BYTES = 64 * 1024;
    static final long FRESH_MS = 120_000;

    /** The figures: lines of "part TAB name TAB value". Parts keep their order. */
    record Board(Map<String, List<String[]>> parts, long at) {
        static Board parse(String text, long now) {
            Map<String, List<String[]>> parts = new LinkedHashMap<>();
            for (String line : text.split("\n")) {
                String[] f = line.split("\t", -1);
                if (f.length == 3 && parts.size() <= 40) {
                    parts.computeIfAbsent(f[0], k -> new ArrayList<>()).add(new String[]{f[1], f[2]});
                }
            }
            return new Board(parts, now);
        }
    }

    private static volatile Board board = new Board(Map.of(), 0);
    private static long lastTime;

    static String sign(String key, String time, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((time + "\n").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    static String table(String title, List<String[]> rows, String cls) {
        StringBuilder sb = new StringBuilder("<section class=\"" + cls + "\"><h2>" + escape(title) + "</h2><ol>");
        for (String[] r : rows) {
            sb.append("<li><span>").append(escape(r[0])).append("</span><b>").append(escape(r[1])).append("</b></li>");
        }
        return sb.append("</ol></section>").toString();
    }

    static String page(Board b) {
        StringBuilder main = new StringBuilder();
        String title = "Nano Games";
        for (Map.Entry<String, List<String[]>> p : b.parts().entrySet()) {
            if (p.getKey().equals("title")) {
                title = p.getValue().get(0)[0];
            } else if (p.getKey().startsWith("top:")) {
                main.append(table(p.getKey().substring(4), p.getValue(), "top"));
            } else if (p.getKey().startsWith("last:")) {
                main.append(table(p.getKey().substring(5), p.getValue(), "last"));
            } else if (p.getKey().startsWith("game:")) {
                main.append(table(p.getKey().substring(5), p.getValue(), "game"));
            }
        }
        if (main.isEmpty()) {
            main.append("<p class=\"none\">The leaderboard is on its way. Look again in a minute.</p>");
        }
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<meta http-equiv=\"refresh\" content=\"60\"><title>" + escape(title) + " leaderboard</title><style>" + STYLE + "</style></head><body><header><h1>"
                + escape(title) + "</h1><p>Leaderboard</p></header><main>" + main + "</main></body></html>";
    }

    private static final String STYLE = "*{box-sizing:border-box}body{margin:0;background:#17120a;color:#fff6e0;font:16px/1.5 system-ui,-apple-system,Segoe UI,Roboto,sans-serif}"
            + "header{background:#ffaa00;color:#1d1300;padding:40px max(5vw,16px) 28px}h1{margin:0;font-size:clamp(34px,7vw,56px);line-height:1.05;font-weight:800;letter-spacing:-.02em}"
            + "header p{margin:6px 0 0;font-size:18px;font-weight:600}main{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(260px,100%),1fr));gap:36px 40px;max-width:1180px;margin:0 auto;padding:36px max(5vw,16px) 64px}"
            + "section{min-width:0}.top{grid-row:span 2}h2{margin:0 0 8px;font-size:18px;color:#ffc94d}.top h2{font-size:24px}ol{list-style:none;margin:0;padding:0;counter-reset:n}"
            + "li{counter-increment:n;display:flex;gap:12px;align-items:baseline;padding:9px 0;border-top:1px solid #3a2e18}li::before{content:counter(n);width:1.6em;color:#a8946a;font-variant-numeric:tabular-nums}"
            + ".last li::before{content:none}li span{flex:1;min-width:0;overflow-wrap:anywhere;font-weight:600}li b{color:#d9c79c;font-weight:500;font-variant-numeric:tabular-nums;text-align:right}"
            + ".top li:nth-child(-n+3) span{font-size:20px}.top li:first-child span{color:#ffc94d}.none{font-size:18px}";

    private static synchronized int take(String key, String time, String sign, byte[] body, long now) {
        if (key.isEmpty() || time == null || sign == null || !time.matches("\\d{13}")
                || !MessageDigest.isEqual(sign.getBytes(StandardCharsets.UTF_8), sign(key, time, body).getBytes(StandardCharsets.UTF_8))) {
            return 403;
        }
        long t = Long.parseLong(time);
        // Neither an old message nor the same one twice.
        if (Math.abs(now - t) > FRESH_MS || t <= lastTime) {
            return 409;
        }
        lastTime = t;
        board = Board.parse(new String(body, StandardCharsets.UTF_8), now);
        return 200;
    }

    private static void answer(HttpExchange ex, int status, String type, String text) throws IOException {
        byte[] out = text.getBytes(StandardCharsets.UTF_8);
        var h = ex.getResponseHeaders();
        h.set("Content-Type", type + "; charset=utf-8");
        h.set("X-Content-Type-Options", "nosniff");
        h.set("Referrer-Policy", "no-referrer");
        h.set("Cache-Control", status == 200 ? "public, max-age=30" : "no-store");
        h.set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'");
        ex.sendResponseHeaders(status, out.length);
        try (var os = ex.getResponseBody()) {
            os.write(out);
        }
    }

    public static void main(String[] args) throws IOException {
        String key = System.getenv().getOrDefault("BOARD_KEY", "").trim();
        HttpServer http = HttpServer.create(new InetSocketAddress(Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"))), 64);
        http.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            if (ex.getRequestMethod().equals("POST") && path.equals("/push")) {
                byte[] body = ex.getRequestBody().readNBytes(MOST_BYTES + 1);
                int status = body.length > MOST_BYTES ? 413
                        : take(key, ex.getRequestHeaders().getFirst("X-Time"), ex.getRequestHeaders().getFirst("X-Sign"), body, System.currentTimeMillis());
                answer(ex, status, "text/plain", status == 200 ? "ok" : "refused");
            } else if (ex.getRequestMethod().equals("GET") && path.equals("/")) {
                answer(ex, 200, "text/html", page(board));
            } else if (ex.getRequestMethod().equals("GET") && path.equals("/health")) {
                answer(ex, 200, "text/plain", "ok");
            } else {
                answer(ex, 404, "text/plain", "Not found");
            }
        });
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        http.start();
        System.out.println("Leaderboard is on" + (key.isEmpty() ? ", but BOARD_KEY is not set, so it takes no figures." : "."));
    }
}
