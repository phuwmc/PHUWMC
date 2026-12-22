package com.phuwmc.core.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

/**
 * The 18 game files (sumo.yml, murder.yml...) live in plugins/PHUWMC/games/, apart from the server's
 * other files. A game file found in plugins/PHUWMC/ itself (from before 3.24, or dropped there from
 * the Creator Studio) is moved into games/ when the plugin starts or the game is reloaded. When both
 * exist, the newer one is kept and the other is saved next to it as &lt;name&gt;.old.
 */
public final class GameFiles {

    public static final String FOLDER = "games";

    public static final List<String> NAMES = List.of("pillars.yml", "sumo.yml", "turfwars.yml", "buildbattle.yml", "ctw.yml", "tag.yml",
            "blockparty.yml", "ladder.yml", "sniper.yml", "murder.yml", "hunters.yml", "hide.yml", "colourrun.yml", "territory.yml",
            "trivia.yml", "trytodeath.yml", "slimewalls.yml", "snowdown.yml", "sabotage.yml");

    private static final Set<String> SET = Set.copyOf(NAMES);

    private GameFiles() {
    }

    /** Where a config file lives, relative to the plugin folder (and inside the jar): games/ for game files. */
    public static String path(String name) {
        return SET.contains(name) ? FOLDER + "/" + name : name;
    }

    /** Moves every game file still in the plugin folder into games/. */
    public static void adoptAll(File dataFolder, Logger log) {
        for (String name : NAMES) {
            adopt(dataFolder, name, log);
        }
    }

    /** Moves this game file from the plugin folder into games/ (see the class comment). True when something moved. */
    public static boolean adopt(File dataFolder, String name, Logger log) {
        if (!SET.contains(name)) {
            return false;
        }
        File loose = new File(dataFolder, name);
        if (!loose.isFile()) {
            return false;
        }
        File dir = new File(dataFolder, FOLDER);
        File target = new File(dir, name);
        try {
            Files.createDirectories(dir.toPath());
            if (!target.exists()) {
                Files.move(loose.toPath(), target.toPath());
                log.info(name + " moved into " + FOLDER + "/ (game settings live there now).");
            } else if (loose.lastModified() >= target.lastModified()) {
                Files.move(target.toPath(), new File(dir, name + ".old").toPath(), StandardCopyOption.REPLACE_EXISTING);
                Files.move(loose.toPath(), target.toPath());
                log.info(name + " in the plugin folder is newer: it is now " + FOLDER + "/" + name + " (the one it replaced is "
                        + FOLDER + "/" + name + ".old).");
            } else {
                Files.move(loose.toPath(), new File(dir, name + ".old").toPath(), StandardCopyOption.REPLACE_EXISTING);
                log.warning(name + " in the plugin folder is older than " + FOLDER + "/" + name + ", which is kept. The old one is now "
                        + FOLDER + "/" + name + ".old.");
            }
            return true;
        } catch (IOException e) {
            log.warning("Couldn't move " + name + " into " + FOLDER + "/: " + e.getMessage() + ". It is still read from the plugin folder.");
            return false;
        }
    }
}
