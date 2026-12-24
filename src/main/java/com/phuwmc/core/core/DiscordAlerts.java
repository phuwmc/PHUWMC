package com.phuwmc.core.core;

import com.google.gson.JsonObject;
import com.phuwmc.core.PHUWMCCore;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;

/**
 * Alerts to a Discord channel through a webhook (config.yml discord): no bot. The webhook URL is a
 * secret, pasted into config.yml by the owner; it is never written to the console or sent anywhere
 * but Discord.
 */
public final class DiscordAlerts {

    /** config.yml discord. */
    public record Settings(String webhook, String name, boolean startStop, boolean problems, boolean restarts, boolean maintenance,
                           boolean serverOffline) {
        public static Settings from(Cfg cfg) {
            String url = cfg.string("discord.webhook").trim();
            if (!url.isEmpty() && !valid(url)) {
                cfg.warn("discord.webhook is not a Discord webhook address (it starts with https://discord.com/api/webhooks/). Discord alerts are off.");
                url = "";
            }
            return new Settings(url, cfg.string("discord.name"), cfg.bool("discord.alerts.server-start-stop"), cfg.bool("discord.alerts.problems"),
                    cfg.bool("discord.alerts.restarts"), cfg.bool("discord.alerts.maintenance"), cfg.bool("discord.alerts.server-offline"));
        }

        public boolean on() {
            return !webhook.isEmpty();
        }
    }

    public static boolean valid(String url) {
        String u = url.toLowerCase(Locale.ROOT);
        return u.startsWith("https://discord.com/api/webhooks/") || u.startsWith("https://discordapp.com/api/webhooks/")
                || u.startsWith("https://ptb.discord.com/api/webhooks/") || u.startsWith("https://canary.discord.com/api/webhooks/");
    }

    /** What is posted: the server's name in front, Discord's own formatting left alone, at most 1,900 characters. */
    public static String body(String name, String server, String text) {
        String content = "**" + server + "** " + text;
        if (content.length() > 1900) {
            content = content.substring(0, 1897) + "...";
        }
        JsonObject o = new JsonObject();
        if (name != null && !name.isBlank()) {
            o.addProperty("username", name.length() > 80 ? name.substring(0, 80) : name);
        }
        o.addProperty("content", content);
        // Nobody is pinged by an alert, whatever its text holds.
        JsonObject none = new JsonObject();
        none.add("parse", new com.google.gson.JsonArray());
        o.add("allowed_mentions", none);
        return o.toString();
    }

    private final PHUWMCCore plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private volatile boolean warned;

    public DiscordAlerts(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    private Settings settings() {
        return plugin.coreSettings().discord();
    }

    private String server() {
        var net = plugin.coreSettings().network();
        return net.enabled() ? net.display(net.thisServer()) : plugin.coreSettings().serverName();
    }

    /** Posts a line, off the main thread. Does nothing while no webhook is set. */
    public void post(String text) {
        send(text, false);
    }

    /**
     * News for players, in the Discord chat channel, by the bot that runs in the Network Studio (it says by itself when a
     * server is up or stopping). about: whose news it is, "" = this server's.
     */
    public void say(boolean good, String about, String text) {
        var net = plugin.network();
        if (net != null && net.active()) {
            net.publish("studio", "server-said", null, (good ? "good|" : "bad|") + about + "|" + text);
        }
    }

    /** Posts and waits up to three seconds: for the server's last words while it stops. */
    public void postNow(String text) {
        send(text, true);
    }

    private void send(String text, boolean wait) {
        Settings s = settings();
        if (s == null || !s.on()) {
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(s.webhook())).timeout(Duration.ofSeconds(wait ? 3 : 10))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body(s.name(), server(), text))).build();
            var sent = http.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
                if ((error != null || response.statusCode() >= 400) && !warned) {
                    warned = true;
                    // Never the address itself: it is a secret.
                    plugin.getLogger().warning("[Discord] An alert could not be posted (" + (error != null ? error.getClass().getSimpleName()
                            : "Discord answered " + response.statusCode()) + "). Check discord: webhook in config.yml; a deleted webhook answers 404.");
                }
            });
            if (wait) {
                sent.orTimeout(3, java.util.concurrent.TimeUnit.SECONDS).exceptionally(e -> null).join();
            }
        } catch (RuntimeException e) {
            if (!warned) {
                warned = true;
                plugin.getLogger().warning("[Discord] An alert could not be posted (" + e.getClass().getSimpleName() + ").");
            }
        }
    }
}
