package com.phuwmc.studio;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordTest {

    private static final ZoneId BRISBANE = ZoneId.of("Australia/Brisbane");

    private static long at(String time) {
        return Instant.parse(time).toEpochMilli();
    }

    @Test
    void whatPlayersWriteIsShownAsWritten() {
        assertEquals("\\*\\*hi\\*\\* \\@everyone \\[x\\]\\(https\\://bad.example\\)", Discord.escape("**hi** @everyone [x](https://bad.example)"));
        assertEquals("see https://nano.example/a_b?c=1 ok", Discord.escape("see https://nano.example/a_b?c=1 ok"));
    }

    @Test
    void aDiscordMessageIsOneSafeLine() {
        var d = JsonParser.parseString("""
                {"content":"a\\nb <@!12> <:cube:99> <#5> \u00a7c<red>","mentions":[{"id":"12","username":"ana","global_name":"Ana $1"}],"attachments":[{}]}""").getAsJsonObject();
        assertEquals("a b @Ana $1 :cube: #channel c<red> [picture or file]", Discord.line(d));
        assertEquals("Someone", Discord.called(null, JsonParser.parseString("{\"username\":\"\u200b\"}").getAsJsonObject()));
    }

    @Test
    void manyLinesShareMessagesWithinDiscordsLimit() {
        List<Map<String, Object>> lines = new ArrayList<>();
        for (long i = 0; i < 40; i++) {
            lines.add(Map.of("id", i, "name", "P" + i, "body", "x".repeat(200)));
        }
        List<Discord.Bundle> out = Discord.bundles(lines);
        assertTrue(out.size() < 8 && out.stream().allMatch(b -> b.text().length() <= 2000));
        assertEquals(40, out.stream().mapToInt(b -> b.ids().size()).sum());
        assertTrue(Discord.bundles(List.of()).isEmpty());
    }

    @Test
    void serversAreOnlyNewsWhenSomethingChanges() {
        long now = 10_000_000;
        assertEquals(Discord.State.STOPPED, Discord.state(-now, now));
        assertEquals(Discord.State.SILENT, Discord.state(now - 91_000, now));
        assertNull(Discord.change(null, Discord.State.ON, "1"), "nothing is said about how things were before the bot looked");
        assertNull(Discord.change(Discord.State.ON, Discord.State.ON, "1"));
        assertEquals("✅ is up (PHUWMC Core 3.79.0).", Discord.change(Discord.State.STOPPED, Discord.State.ON, "3.79.0"));
        assertTrue(Discord.change(Discord.State.ON, Discord.State.STOPPED, "").contains("stopping"));
        assertTrue(Discord.change(Discord.State.ON, Discord.State.SILENT, "").contains("stopped answering"));
    }

    @Test
    void onlyRankRolesAreTouchedAndNoneWithPowers() {
        var swap = Discord.swap(Set.of("friend", "guest"), Set.of("guest", "patron"), "patron");
        assertEquals(Set.of("guest"), swap.getKey());
        assertEquals("patron", swap.getValue());
        assertEquals("", Discord.swap(Set.of("patron"), Set.of("guest", "patron"), "patron").getValue());
        assertEquals("", Discord.whyNot(0, false, 2, 5));
        for (long power : new long[]{1L << 3, 1L << 5, 1L << 28, 1L << 1, 1L << 2}) {
            assertFalse(Discord.whyNot(power, false, 2, 5).isEmpty());
        }
        assertFalse(Discord.whyNot(0, false, 5, 5).isEmpty());
        assertFalse(Discord.whyNot(0, true, 1, 5).isEmpty());
        assertEquals(0, Discord.NEEDS & 1L << 3, "the bot never asks to be an administrator");
    }

    @Test
    void theSummaryIsDueOnceAWeekInTheOwnersTime() {
        // Monday 9 am in Brisbane is Sunday 11 pm in London.
        long monday = at("2026-12-27T23:00:00Z");
        assertEquals(monday, Discord.due(1, 9, BRISBANE, monday));
        assertEquals(monday, Discord.due(1, 9, BRISBANE, monday + 3 * 86_400_000L));
        assertEquals(monday - 7 * 86_400_000L, Discord.due(1, 9, BRISBANE, monday - 1));
    }

    @Test
    void savedSettingsKeepWorkingWhenNewOnesAreAdded() {
        var c = Discord.merged("{\"guild\":\"5\",\"chat\":{\"on\":true,\"channel\":\"7\"}}");
        assertEquals("5", c.get("guild").getAsString());
        assertTrue(c.getAsJsonObject("chat").get("toGame").getAsBoolean());
        assertEquals("post", c.getAsJsonObject("staff").get("punishments").getAsString());
        assertFalse(Discord.merged("").getAsJsonObject("chat").get("on").getAsBoolean());
    }

    @Test
    void ranksAreReadFromAServersWord() {
        assertEquals(List.of(new Discord.Rank("admin", "Admin", 0xFF5555), new Discord.Rank("guest", "Guest", 0)), Discord.ranks("admin|Admin|#ff5555;guest|Guest|;broken"));
    }

    @Test
    void theGameOfTheWeekIsNotTheSameTwice() {
        var random = new java.util.Random(1);
        List<String> games = List.of("sumo", "murder", "pillars");
        for (int i = 0; i < 50; i++) {
            assertEquals("pillars", Week.choose(games, List.of("murder", "sumo"), random));
            assertEquals("sumo", Week.choose(List.of("sumo"), List.of("sumo"), random));
        }
        assertNull(Week.choose(List.of(), List.of(), random));
    }

    @Test
    void onlyStaffHandleTickets() {
        var cfg = Discord.merged("{\"guild\":\"5\",\"staff\":{\"role\":\"77\"}}");
        assertTrue(Club.staff(cfg, JsonParser.parseString("{\"roles\":[\"1\",\"77\"],\"permissions\":\"0\"}").getAsJsonObject()));
        assertTrue(Club.staff(cfg, JsonParser.parseString("{\"roles\":[],\"permissions\":\"8\"}").getAsJsonObject()));
        assertFalse(Club.staff(cfg, JsonParser.parseString("{\"roles\":[\"1\"],\"permissions\":\"1024\"}").getAsJsonObject()));
        assertFalse(Club.staff(Discord.merged(""), JsonParser.parseString("{\"roles\":[\"\"],\"permissions\":\"\"}").getAsJsonObject()));
    }

    @Test
    void whatTheBotLacksIsSaid() {
        assertTrue(Discord.lacking(Discord.NEEDS).isEmpty());
        assertTrue(Discord.lacking(1L << 3).isEmpty());
        assertTrue(Discord.lacking(0).contains("manage events"));
    }

    @Test
    void aRoleChangedOnDiscordAsksForARank() {
        var ranks = java.util.List.of("admin", "mod", "patron", "guest");
        var map = java.util.Map.of("admin", "1", "mod", "2", "patron", "3", "guest", "4");
        java.util.function.BiFunction<String, java.util.Set<String>, String> to = (rank, has) -> Discord.fromDiscord(ranks, map, "guest", rank, has);
        assertEquals("mod", to.apply("patron", java.util.Set.of("2", "3", "99")));
        assertEquals("patron", to.apply("mod", java.util.Set.of("3")));
        assertEquals("guest", to.apply("mod", java.util.Set.of("99")));
        assertNull(to.apply("patron", java.util.Set.of("3", "4")));
        assertNull(to.apply("guest", java.util.Set.of()));
        // The highest rank is neither given nor taken.
        assertNull(to.apply("guest", java.util.Set.of("1", "4")));
        assertNull(to.apply("admin", java.util.Set.of("3")));
        // A rank without a role of its own is left alone.
        assertNull(Discord.fromDiscord(ranks, java.util.Map.of("patron", "3"), "guest", "mod", java.util.Set.of("3")));
        assertEquals("patron", Discord.fromDiscord(ranks, java.util.Map.of("patron", "3"), "guest", "guest", java.util.Set.of("3")));
    }

    @Test
    void newPeopleGetTheFirstRole() {
        java.util.function.Predicate<String> yes = m -> Discord.newcomer(JsonParser.parseString(m).getAsJsonObject(), java.util.Set.of("3", "4"), java.util.Set.of("1"));
        assertTrue(yes.test("{\"user\":{\"id\":\"9\"},\"roles\":[\"99\"]}"));
        assertFalse(yes.test("{\"user\":{\"id\":\"9\"},\"roles\":[\"3\"]}"));
        assertFalse(yes.test("{\"user\":{\"id\":\"9\"},\"roles\":[\"1\"]}"));
        assertFalse(yes.test("{\"user\":{\"id\":\"9\",\"bot\":true},\"roles\":[]}"));
        assertFalse(yes.test("{\"user\":{\"id\":\"9\"},\"pending\":true,\"roles\":[]}"));
    }
}
