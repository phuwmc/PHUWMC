package com.phuwmc.core.economy;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * /phuwmc economy: every way coins are earned and spent, with the numbers from the server's own
 * files (a setting a file leaves out shows its default), and the file each one is in. Nothing is
 * changed. The same list is written to economy-overview.txt in the plugin folder.
 */
public final class EconomyOverview {

    /** The game files, in the order the games were added. */
    static final List<String> GAME_FILES = List.of("pillars", "sumo", "turfwars", "buildbattle", "ctw", "tag", "blockparty", "ladder",
            "sniper", "murder", "hunters", "hide", "colourrun", "territory", "trivia", "trytodeath", "slimewalls", "snowdown", "sabotage");

    private final PHUWMCCore plugin;

    public EconomyOverview(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    /** A config file as the server has it, with the plugin's own copy underneath for what it leaves out. */
    YamlConfiguration file(String name) {
        YamlConfiguration y = new YamlConfiguration();
        for (File f : new File[]{new File(plugin.getDataFolder(), name), new File(new File(plugin.getDataFolder(), "games"), name)}) {
            if (f.isFile()) {
                y = YamlConfiguration.loadConfiguration(f);
                break;
            }
        }
        for (String res : new String[]{name, "games/" + name}) {
            try (InputStream in = plugin.getResource(res)) {
                if (in != null) {
                    y.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
                    break;
                }
            } catch (java.io.IOException ignored) {
                // no bundled copy
            }
        }
        return y;
    }

    /** The overview as MiniMessage lines. */
    public List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add("<gold><bold>Coins: where they come from and where they go</bold>");
        out.add("<dark_gray>Your numbers, from your files. Each line names the file to change.");

        // ---- Minigames ----
        out.add("");
        out.add("<yellow><bold>Playing minigames</bold> <dark_gray>(minigames.yml, games: <game> rewards:)");
        YamlConfiguration mg = file("minigames.yml");
        ConfigurationSection games = mg.getConfigurationSection("games");
        if (games != null) {
            for (String id : games.getKeys(false)) {
                ConfigurationSection r = games.getConfigurationSection(id + ".rewards");
                if (r == null) {
                    continue;
                }
                String name = Text.plain(Text.parse(games.getString(id + ".name", id)));
                List<String> parts = new ArrayList<>();
                add(parts, "play", r.get("play.coins"));
                add(parts, "win", r.get("win.coins"));
                add(parts, "2nd", r.get("second.coins"));
                add(parts, "3rd", r.get("third.coins"));
                add(parts, "per kill", r.get("kill.coins"));
                if (r.isSet("max-kills-paid")) {
                    parts.add("up to " + r.get("max-kills-paid") + " kills paid");
                }
                if (r.isList("party-coins")) {
                    parts.add("in Nano Games: " + r.getList("party-coins"));
                }
                out.add("<white>" + Text.escape(name) + "<gray>: " + String.join(", ", parts));
            }
        }

        // ---- Game bonuses in each game's own file ----
        out.add("");
        out.add("<yellow><bold>Game bonuses</bold> <dark_gray>(each game's own file)");
        for (String g : GAME_FILES) {
            YamlConfiguration y = file(g + ".yml");
            Map<String, Object> values = new java.util.TreeMap<>();
            if (y.getDefaults() != null) {
                values.putAll(y.getDefaults().getValues(true));
            }
            values.putAll(y.getValues(true));
            List<String> parts = new ArrayList<>();
            for (Map.Entry<String, Object> e : values.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.ROOT);
                if (k.contains("coin") && !k.contains("price") && e.getValue() instanceof Number) {
                    parts.add(e.getKey() + " " + e.getValue());
                }
            }
            if (!parts.isEmpty()) {
                out.add("<white>" + g + ".yml<gray>: " + String.join(", ", parts));
            }
        }

        // ---- Nano Games ----
        out.add("");
        out.add("<yellow><bold>Nano Games sessions</bold> <dark_gray>(party.yml)");
        YamlConfiguration party = file("party.yml");
        out.add("<gray>Start with <white>" + party.get("coins.starting") + "</white> session coins; at the end they turn into real coins at <white>"
                + party.get("coins.pay-out-rate") + "</white> each (" + party.getString("betting.coins", "session") + " coins for bets)");
        out.add("<gray>Bets pay <white>x" + party.get("betting.payout") + "</white> (teams and sides <white>x" + party.get("betting.team-game-payout")
                + "</white>), stakes " + party.getList("betting.amounts") + ", broke players get <white>" + party.get("betting.broke-coins")
                + "</white>, rejoining <white>" + party.get("betting.rejoin-coins") + "</white>, bet on yourself: <white>" + party.get("betting.bet-on-yourself"));
        ConfigurationSection pr = party.getConfigurationSection("rewards");
        if (pr != null) {
            List<String> parts = new ArrayList<>();
            for (String k : pr.getKeys(false)) {
                add(parts, k, pr.get(k + ".coins"));
            }
            if (!parts.isEmpty()) {
                out.add("<gray>End of session: " + String.join(", ", parts));
            }
        }

        // ---- Everything else ----
        out.add("");
        out.add("<yellow><bold>Other ways to earn</bold>");
        YamlConfiguration casino = file("casino.yml");
        List<String> bets = new ArrayList<>();
        ConfigurationSection cb = casino.getConfigurationSection("bets");
        if (cb != null) {
            for (String k : cb.getKeys(false)) {
                bets.add(String.valueOf(cb.get(k + ".amount")));
            }
        }
        out.add("<white>Casino<gray>: bets " + bets + ", win chance <white>" + casino.get("win-chance") + "</white>, a gamble every <white>"
                + casino.get("cooldown-seconds") + "</white>s <dark_gray>(casino.yml)");
        YamlConfiguration cp = file("coinparty.yml");
        out.add("<white>Coin party<gray>: <white>" + cp.get("ingots") + "</white> gold ingots worth <white>" + cp.get("coins.min") + "-" + cp.get("coins.max")
                + "</white> each <dark_gray>(coinparty.yml)");
        YamlConfiguration ch = file("challenges.yml");
        out.add("<white>Chat challenges<gray>: <white>" + ch.get("reward-pool.coins.min") + "-" + ch.get("reward-pool.coins.max") + "</white> coins <dark_gray>(challenges.yml)");
        YamlConfiguration afk = file("afk.yml");
        out.add("<white>AFK Pool<gray>: <white>" + afk.get("pool.reward.coins") + "</white> every <white>" + afk.get("pool.reward.interval-seconds")
                + "</white>s in the pool <dark_gray>(afk.yml, pool.reward)");
        YamlConfiguration pt = file("playtime.yml");
        out.add("<white>Playtime<gray>: <white>" + pt.get("rewards.amount") + "</white> (AFK <white>" + pt.get("rewards.afk-amount") + "</white>) every <white>"
                + pt.get("rewards.interval-minutes") + "</white> min <dark_gray>(playtime.yml)");
        ConfigurationSection lr = file("level-rewards.yml").getConfigurationSection("rewards");
        if (lr != null) {
            List<String> parts = new ArrayList<>();
            for (String lvl : lr.getKeys(false)) {
                if (lr.isSet(lvl + ".coins")) {
                    parts.add(lvl + ": " + lr.get(lvl + ".coins"));
                }
            }
            out.add("<white>Level rewards<gray>: " + String.join(", ", parts) + " <dark_gray>(level-rewards.yml)");
        }
        out.add("<white>Community rewards<gray>: <white>" + file("community-rewards.yml").get("reward.coins") + "</white> <dark_gray>(community-rewards.yml)");
        out.add("<white>First join<gray>: <white>" + file("first-join.yml").get("reward.coins") + "</white>, accepting the rules: <white>"
                + file("verification.yml").get("reward.coins") + "</white> <dark_gray>(first-join.yml, verification.yml)");
        out.add("<white>Votes<gray>: whatever CustomVoting runs with /phuwmc reward <dark_gray>(CustomVoting's own config)");

        // ---- Rank boosts ----
        ConfigurationSection ranks = file("ranks.yml").getConfigurationSection("ranks");
        if (ranks != null) {
            List<String> parts = new ArrayList<>();
            for (String id : ranks.getKeys(false)) {
                Object m = ranks.get(id + ".coin-multiplier");
                if (m instanceof Number n && n.doubleValue() != 1.0) {
                    parts.add(id + " x" + m);
                }
            }
            out.add("");
            out.add("<yellow><bold>Rank boosts</bold> <dark_gray>(ranks.yml, coin-multiplier)<gray>: " + (parts.isEmpty() ? "none" : String.join(", ", parts)));
        }

        // ---- Spending ----
        out.add("");
        out.add("<yellow><bold>Where coins go</bold>");
        YamlConfiguration cos = file("cosmetics.yml");
        for (String kind : List.of("win-effects", "kill-effects", "cages", "trails", "arrow-trails", "chat-colors")) {
            ConfigurationSection s = cos.getConfigurationSection(kind);
            if (s == null) {
                continue;
            }
            int n = 0;
            long min = Long.MAX_VALUE, max = 0;
            for (String k : s.getKeys(false)) {
                long price = s.getLong(k + ".price", -1);
                if (price > 0) {
                    n++;
                    min = Math.min(min, price);
                    max = Math.max(max, price);
                }
            }
            if (n > 0) {
                out.add("<white>Cosmetics, " + kind.replace('-', ' ') + "<gray>: " + n + " for sale, <white>" + min + "-" + max + "</white> <dark_gray>(cosmetics.yml)");
            }
        }
        ConfigurationSection kits = file("turfwars.yml").getConfigurationSection("kits");
        if (kits != null) {
            List<String> parts = new ArrayList<>();
            for (String k : kits.getKeys(false)) {
                add(parts, k, kits.get(k + ".price"));
            }
            out.add("<white>Turf Wars kits<gray>: " + String.join(", ", parts) + " <dark_gray>(turfwars.yml)");
        }
        out.add("<white>Casino bets<gray>: " + bets + " a gamble; the claw costs <white>" + casino.get("claw.cost") + "</white> stars <dark_gray>(casino.yml)");
        out.add("<white>/back<gray>: <white>" + file("back.yml").get("cost") + "</white>, /tpa: <white>" + file("tpa.yml").get("cost")
                + "</white>, team teleport: <white>" + file("teams.yml").get("teleport.cost") + "</white> <dark_gray>(back.yml, tpa.yml, teams.yml)");
        return out;
    }

    private static void add(List<String> parts, String label, Object value) {
        if (value != null) {
            parts.add(label + " " + value);
        }
    }

    /** Writes the overview as plain text to economy-overview.txt; returns the file, or null if it couldn't. */
    public File write(List<String> lines) {
        File f = new File(plugin.getDataFolder(), "economy-overview.txt");
        List<String> plain = new ArrayList<>();
        for (String l : lines) {
            plain.add(Text.plain(Text.parse(l)));
        }
        try {
            Files.write(f.toPath(), plain, StandardCharsets.UTF_8);
            return f;
        } catch (java.io.IOException e) {
            return null;
        }
    }
}
