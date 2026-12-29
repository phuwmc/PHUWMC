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
 * The public site: the leaderboard anyone can open, and the application forms, each at an address only one player gets
 * from the Discord bot. It is a program of its own on purpose. It has no login, no database and no address of the Studio:
 * the Studio sends it the figures and the open forms, signed with a key only the two know, and takes along what was
 * filled in. It keeps nothing on disk, and an answer only until the Studio has it.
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

    static final int MOST_TYPED = 900;

    /** One open form. Result is empty until the Studio has judged what was sent: "yes" or "no" and what to tell the player. */
    record Form(String title, String player, long until, String result, List<String[]> asks) {
    }

    private static volatile Map<String, Form> forms = Map.of();
    private static final Map<String, List<String>> sent = new java.util.concurrent.ConcurrentHashMap<>();
    private static long lastForms;

    /** What the Studio says is open now: "form, token, title, player, until, result" with an "ask, token, question, more" for each question. */
    static Map<String, Form> parseForms(String text) {
        Map<String, Form> out = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length == 6 && f[0].equals("form") && f[1].matches("[\\w-]{43}") && f[4].matches("\\d{13}")) {
                out.put(f[1], new Form(f[2], f[3], Long.parseLong(f[4]), f[5], new ArrayList<>()));
            } else if (f.length == 4 && f[0].equals("ask") && out.containsKey(f[1])) {
                out.get(f[1]).asks().add(new String[]{f[2], f[3]});
            }
        }
        return out;
    }

    /** Takes the open forms, and gives back what was filled in and not judged yet; null when it is not from the Studio. */
    private static synchronized String takeForms(String key, String time, String sign, byte[] body, long now) {
        if (key.isEmpty() || time == null || sign == null || !time.matches("\\d{13}")
                || !MessageDigest.isEqual(sign.getBytes(StandardCharsets.UTF_8), sign(key + ":forms", time, body).getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        long t = Long.parseLong(time);
        if (Math.abs(now - t) > FRESH_MS || t <= lastForms) {
            return null;
        }
        lastForms = t;
        forms = parseForms(new String(body, StandardCharsets.UTF_8));
        sent.keySet().removeIf(k -> !forms.containsKey(k) || !forms.get(k).result().isEmpty());
        StringBuilder out = new StringBuilder("ok\n");
        sent.forEach((token, answers) -> {
            out.append(token);
            for (String a : answers) {
                out.append('\t').append(java.util.Base64.getEncoder().encodeToString(a.getBytes(StandardCharsets.UTF_8)));
            }
            out.append('\n');
        });
        return out.toString();
    }

    private static String shell(String title, String more, String body) {
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta name=\"robots\" content=\"noindex\">" + more
                + "<title>" + escape(title) + "</title><style>" + STYLE + "</style></head><body><header><h1>" + escape(title) + "</h1><p>Nano Games</p></header><main class=\"one\">" + body + "</main></body></html>";
    }

    private static String said(String title, String text) {
        return shell(title, "", "<p class=\"none\">" + escape(text) + "</p>");
    }

    static String form(Form f, List<String> typed, boolean wrong) {
        StringBuilder b = new StringBuilder("<p class=\"none\">You are applying as <b>" + escape(f.player()) + "</b>. Only you have this page, so don't share its address.</p>");
        if (wrong) {
            b.append("<p class=\"wrong\" role=\"alert\">Please answer every question, each in up to ").append(MOST_TYPED).append(" characters.</p>");
        }
        b.append("<form method=\"post\">");
        for (int i = 0; i < f.asks().size(); i++) {
            String[] q = f.asks().get(i);
            b.append("<label for=\"q").append(i).append("\">").append(escape(q[0])).append("</label>");
            if (!q[1].isEmpty()) {
                b.append("<p id=\"m").append(i).append("\">").append(escape(q[1])).append("</p>");
            }
            b.append("<textarea id=\"q").append(i).append("\" name=\"q").append(i).append("\" rows=\"4\" maxlength=\"").append(MOST_TYPED).append("\" required")
                    .append(q[1].isEmpty() ? "" : " aria-describedby=\"m" + i + "\"").append(">").append(i < typed.size() ? "\n" + escape(typed.get(i)) : "").append("</textarea>");
        }
        return shell(f.title(), "", b.append("<button>Send application</button></form>").toString());
    }

    /** What a browser sends for a form. */
    static List<String> typed(String body, int questions) {
        String[] out = new String[questions];
        java.util.Arrays.fill(out, "");
        for (String part : body.split("&")) {
            int at = part.indexOf('=');
            if (at > 1 && part.substring(0, at).matches("q\\d") && part.charAt(1) - '0' < questions) {
                try {
                    out[part.charAt(1) - '0'] = java.net.URLDecoder.decode(part.substring(at + 1), StandardCharsets.UTF_8).replace("\r\n", "\n").strip();
                } catch (IllegalArgumentException e) {
                    // not from a browser: stays empty and is asked for again
                }
            }
        }
        return List.of(out);
    }

    private static void apply(HttpExchange ex, String token, long now) throws IOException {
        Form f = forms.get(token);
        boolean post = ex.getRequestMethod().equals("POST");
        if (f == null || f.until() < now) {
            answer(ex, 404, "text/html", said("This link has ended", "It was used already or is too old. On Discord, /apply shows how your application is doing and gives you a new link."));
        } else if (!f.result().isEmpty()) {
            boolean yes = f.result().startsWith("yes ");
            answer(ex, 200, "text/html", said(yes ? "Thank you!" : "Not sent", f.result().substring(f.result().indexOf(' ') + 1)));
        } else if (sent.containsKey(token)) {
            answer(ex, 200, "text/html", shell("Sending", "<meta http-equiv=\"refresh\" content=\"2\">", "<p class=\"none\">Your application is on its way. This page tells you when it has arrived.</p>"));
        } else if (!post) {
            answer(ex, 200, "text/html", form(f, List.of(), false));
        } else {
            byte[] body = ex.getRequestBody().readNBytes(MOST_BYTES + 1);
            List<String> typed = body.length > MOST_BYTES ? List.of() : typed(new String(body, StandardCharsets.UTF_8), f.asks().size());
            if (typed.isEmpty() || typed.stream().anyMatch(t -> t.isEmpty() || t.length() > MOST_TYPED)) {
                answer(ex, 422, "text/html", form(f, typed, true));
                return;
            }
            sent.putIfAbsent(token, typed);
            ex.getResponseHeaders().set("Location", "/apply/" + token);
            answer(ex, 303, "text/plain", "Sent");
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
            main.append("<p class=\"none\">Nothing to show here yet. Look again in a minute.</p>");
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
            + ".top li:nth-child(-n+3) span{font-size:20px}.top li:first-child span{color:#ffc94d}.none{font-size:18px}"
            + "main.one{display:block;max-width:720px}.one p{margin:0 0 20px}.wrong{background:#5c1a12;padding:12px 16px;border-radius:6px}form{display:block}label{display:block;margin:28px 0 6px;font-size:18px;font-weight:600}"
            + "form p{margin:0 0 8px;color:#d9c79c}textarea{display:block;width:100%;padding:12px;border:1px solid #6b5733;border-radius:6px;background:#0f0b05;color:inherit;font:inherit;resize:vertical}"
            + "button{margin-top:32px;min-height:48px;padding:0 24px;border:0;border-radius:6px;background:#ffaa00;color:#1d1300;font:inherit;font-weight:700;cursor:pointer}:focus-visible{outline:3px solid #ffc94d;outline-offset:2px}";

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
        boolean mine = ex.getRequestURI().getPath().startsWith("/apply/") || ex.getRequestMethod().equals("POST");
        h.set("Cache-Control", status == 200 && !mine ? "public, max-age=30" : "no-store");
        h.set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action " + (mine ? "'self'" : "'none'"));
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
            } else if (ex.getRequestMethod().equals("POST") && path.equals("/forms")) {
                byte[] body = ex.getRequestBody().readNBytes(MOST_BYTES * 8 + 1);
                String out = body.length > MOST_BYTES * 8 ? null
                        : takeForms(key, ex.getRequestHeaders().getFirst("X-Time"), ex.getRequestHeaders().getFirst("X-Sign"), body, System.currentTimeMillis());
                answer(ex, out == null ? 403 : 200, "text/plain", out == null ? "refused" : out);
            } else if ((ex.getRequestMethod().equals("GET") || ex.getRequestMethod().equals("POST")) && path.startsWith("/apply/")) {
                apply(ex, path.substring(7), System.currentTimeMillis());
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
        System.out.println("Leaderboard is on" + (key.isEmpty() ? ", but BOARD_KEY is not set, so it takes nothing." : "."));
    }
}
