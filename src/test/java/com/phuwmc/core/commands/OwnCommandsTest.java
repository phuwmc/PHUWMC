package com.phuwmc.core.commands;

import com.phuwmc.core.core.Cfg;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnCommandsTest {

    private static OwnCommands.Settings read(String own, List<String> warnings) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(own);
        return OwnCommands.Settings.from(new Cfg("commands.yml", y, YamlConfiguration.loadConfiguration(new File("src/main/resources/commands.yml")), warnings::add));
    }

    @Test
    void nothingIsChangedByTheShippedFile() throws Exception {
        List<String> warnings = new ArrayList<>();
        assertEquals(OwnCommands.Settings.NONE, read("", warnings));
        assertEquals(List.of(), warnings);
    }

    @Test
    void theWayBackCantBeSwitchedOff() throws Exception {
        List<String> warnings = new ArrayList<>();
        assertEquals(Set.of("casino", "claw"), read("manage: {turned-off: [/Casino, claw, phuwmc, /leave]}", warnings).off());
        assertEquals(2, warnings.size());
    }

    @Test
    void namesAndCommandsOfOnesOwn() throws Exception {
        List<String> warnings = new ArrayList<>();
        OwnCommands.Settings s = read("""
                manage:
                  other-names:
                    game: [play, "/Join", "bad name"]
                    spawn: home
                  own:
                    store: {about: Our store, does: message, message: "<gold>Store"}
                    tops: {does: menu, menu: main, for: staff}
                    fun: {does: command, command: /game sumo}
                    nothing: {does: command}
                    odd: {does: console, command: stop}
                    resting: {does: message, message: hi, enabled: false}
                """, warnings);
        assertEquals(Map.of("play", "game", "join", "game", "home", "spawn"), s.names());
        assertEquals(Set.of("store", "tops", "fun"), s.own().keySet());
        assertEquals(List.of("<gold>Store"), s.own().get("store").message());
        assertEquals("game sumo", s.own().get("fun").value());
        assertTrue(s.own().get("tops").staff());
        assertFalse(s.own().get("fun").staff());
        assertEquals(3, warnings.size(), warnings.toString());
    }
}
