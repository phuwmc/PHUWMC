package com.phuwmc.core.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestartsAndAlertsTest {

    private static Cfg cfg(java.util.function.Consumer<YamlConfiguration> change, List<String> warnings) {
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        YamlConfiguration user = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        change.accept(user);
        return new Cfg("config.yml", user, bundled, warnings::add);
    }

    @Test
    void theNextRestartIsTheNearestTimeOfDay() {
        ZoneId zone = ZoneId.of("Australia/Darwin");
        List<LocalTime> times = List.of(LocalTime.of(5, 0), LocalTime.of(17, 30));
        ZonedDateTime morning = ZonedDateTime.of(2026, 12, 21, 4, 50, 10, 0, zone);
        assertEquals(ZonedDateTime.of(2026, 12, 21, 5, 0, 0, 0, zone), Restarts.next(times, morning));
        ZonedDateTime noon = ZonedDateTime.of(2026, 12, 21, 12, 0, 0, 0, zone);
        assertEquals(ZonedDateTime.of(2026, 12, 21, 17, 30, 0, 0, zone), Restarts.next(times, noon));
        ZonedDateTime night = ZonedDateTime.of(2026, 12, 21, 23, 0, 0, 0, zone);
        assertEquals(ZonedDateTime.of(2026, 12, 22, 5, 0, 0, 0, zone), Restarts.next(times, night), "tomorrow's first");
        assertEquals("1 minute", Restarts.words(1));
        assertEquals("15 minutes", Restarts.words(15));
        assertEquals("1 hour", Restarts.words(60));
        assertEquals("90 minutes", Restarts.words(90));
    }

    @Test
    void restartsAreOffAsShippedAndTheirSettingsAreRead() {
        List<String> warnings = new ArrayList<>();
        Restarts.Settings off = Restarts.Settings.from(cfg(y -> { }, warnings));
        assertFalse(off.enabled(), "nobody's server restarts until they switch it on");
        assertEquals(List.of(15, 5, 1), off.warnMinutes());
        assertTrue(off.waitForSession());
        Restarts.Settings on = Restarts.Settings.from(cfg(y -> {
            y.set("restarts.enabled", true);
            y.set("restarts.times", List.of("05:00", "17:30", "half past nine"));
            y.set("restarts.timezone", "Australia/Darwin");
            y.set("restarts.warn-minutes", List.of(1, 30, 5));
        }, warnings));
        assertTrue(on.enabled());
        assertEquals(List.of(LocalTime.of(5, 0), LocalTime.of(17, 30)), on.times());
        assertEquals(ZoneId.of("Australia/Darwin"), on.zone());
        assertEquals(List.of(30, 5, 1), on.warnMinutes(), "the furthest warning first");
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("half past nine"));
    }

    @Test
    void discordAlertsNeedARealWebhookAndPingNobody() {
        List<String> warnings = new ArrayList<>();
        assertFalse(DiscordAlerts.Settings.from(cfg(y -> { }, warnings)).on(), "off until a webhook is pasted in");
        assertTrue(DiscordAlerts.Settings.from(cfg(y -> y.set("discord.webhook", "https://discord.com/api/webhooks/1/example-not-real"), warnings)).on());
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertFalse(DiscordAlerts.Settings.from(cfg(y -> y.set("discord.webhook", "https://example.com/hook"), warnings)).on(), "only Discord is ever posted to");
        assertEquals(1, warnings.size());
        assertFalse(warnings.get(0).contains("example.com/hook"), "the address is never repeated in a warning");

        JsonObject body = JsonParser.parseString(DiscordAlerts.body("Nano Games", "Lobby", "is up \"now\" @everyone\nsecond line")).getAsJsonObject();
        assertEquals("Nano Games", body.get("username").getAsString());
        assertEquals("**Lobby** is up \"now\" @everyone\nsecond line", body.get("content").getAsString());
        assertEquals(0, body.getAsJsonObject("allowed_mentions").getAsJsonArray("parse").size(), "@everyone in an alert pings nobody");
        assertTrue(JsonParser.parseString(DiscordAlerts.body("", "Lobby", "x".repeat(5000))).getAsJsonObject().get("content").getAsString().length() <= 1900);
    }
}
