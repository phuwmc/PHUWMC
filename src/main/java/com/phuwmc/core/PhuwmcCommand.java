package com.phuwmc.core;

import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.CoreSettings;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** /phuwmc: help, info and reloading. */
final class PhuwmcCommand extends CoreCommand {

    static final String RELOAD = "phuwmc.reload";
    static final String INFO = "phuwmc.info";
    /** /phuwmc reward: pays coins and XP, for other plugins' reward commands (e.g. CustomVoting). */
    static final String REWARD = "phuwmc.reward";
    /** /phuwmc resetdata: wipes coins, levels, cosmetics... for every player at the next start. */
    static final String RESET = "phuwmc.resetdata";

    /** A reset that was shown and waits for "confirm": who asked (their name), what, and until when. */
    private record Asked(String parts, long until) {
    }

    private final Map<String, Asked> asked = new java.util.concurrent.ConcurrentHashMap<>();

    PhuwmcCommand(PHUWMCCore plugin) {
        super(plugin, "phuwmc", "PHUWMC Core: the admin menu, reload and staff tools", List.of(), null, null);
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        // /phuwmc on its own is a menu: the admin menu for those who run the plugin, the server menu for everyone else.
        if (args.length == 0 && sender instanceof org.bukkit.entity.Player viewer && plugin.menus() != null && plugin.menus().isEnabled()
                && plugin.menus().open(viewer, viewer.hasPermission(RELOAD) ? "admin" : "main")) {
            return;
        }
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        // Staff tools that used to be commands of their own: /phuwmc level ..., /phuwmc challenge ...
        com.phuwmc.core.core.CoreCommand tool = plugin.tools().get(sub);
        if (tool != null) {
            tool.runFor(sender, java.util.Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        switch (sub) {
            case "reload" -> reload(sender, args);
            case "info" -> info(sender);
            case "parse" -> parse(sender, args);
            case "integrations" -> integrations(sender, args);
            case "reward" -> reward(sender, args);
            case "resetdata" -> resetData(sender, args);
            case "economy", "coins" -> economy(sender);
            case "backup" -> backup(sender);
            case "settings" -> {
                if (require(sender, RELOAD)) {
                    if (sender instanceof org.bukkit.entity.Player viewer) {
                        com.phuwmc.core.core.SettingsMenu.open(plugin, viewer);
                    } else {
                        sender.sendMessage(Text.parse("<gray>/phuwmc settings is a menu: open it in game."));
                    }
                }
            }
            case "discord" -> {
                if (require(sender, RELOAD)) {
                    if (!plugin.coreSettings().discord().on()) {
                        sender.sendMessage(Text.parse("<gray>Discord alerts are off: no webhook is set. In Discord, open the channel's settings, Integrations, Webhooks,"
                                + " make one and copy its URL into <white>config.yml</white> under <white>discord: webhook</white>, then <white>/phuwmc reload</white>."
                                + " <red>Keep the URL to yourself: anyone who has it can post in that channel."));
                    } else {
                        plugin.discord().post(":bell: test message from " + sender.getName() + ". Discord alerts work.");
                        sender.sendMessage(Text.parse("<green>Sent a test message to your Discord channel. <gray>If nothing arrives, the console says why."));
                    }
                }
            }
            case "restart" -> {
                if (require(sender, RELOAD)) {
                    var when = plugin.restarts().target();
                    if (args.length >= 2 && args[1].equalsIgnoreCase("now")) {
                        sender.sendMessage(Text.parse("<red>Restarting now."));
                        plugin.restarts().restart(plugin.coreSettings().restarts());
                    } else {
                        sender.sendMessage(Text.parse(when == null ? "<gray>No restart is scheduled (config.yml <white>restarts: enabled</white>). <white>/phuwmc restart now</white> restarts at once."
                                : "<gray>Next scheduled restart: <white>" + when.toLocalDate() + " " + when.toLocalTime().withSecond(0).withNano(0)
                                + "</white> (" + when.getZone() + "). <white>/phuwmc restart now</white> restarts at once."));
                    }
                }
            }
            case "status" -> {
                if (require(sender, INFO)) {
                    status(sender);
                }
            }
            case "check" -> {
                if (require(sender, RELOAD)) {
                    check(sender);
                }
            }
            case "shared" -> {
                if (!require(sender, RELOAD)) {
                    return;
                }
                if (args.length >= 2 && args[1].equalsIgnoreCase("undo")) {
                    if (args.length < 3) {
                        sender.sendMessage(Text.parse("<gray>/phuwmc shared undo <file>: puts a shared settings file back as it was before its last change,"
                                + " on every server. For example <white>/phuwmc shared undo ranks</white>."));
                    } else {
                        plugin.sharedSettings().undo(sender, args[2]);
                    }
                } else {
                    plugin.sharedSettings().status(sender);
                }
            }
            default -> messages().sendList(sender, "phuwmc.help");
        }
    }

    /**
     * /phuwmc reward <player> <coins> <xp> [reason...]: pays coins and XP in one step, for other
     * plugins' reward commands (CustomVoting: "phuwmc reward %PLAYER% 15 50 vote"). Works for
     * offline players who have joined before; the player is told if online. A reason with its own
     * message (rewards.for-<reason> in messages.yml, e.g. for-vote) uses that message.
     */
    private void reward(CommandSender sender, String[] args) {
        if (!require(sender, REWARD)) {
            return;
        }
        if (args.length < 4) {
            messages().send(sender, "usage", Placeholder.unparsed("usage", "/phuwmc reward <player> <coins> <xp> [reason]"));
            return;
        }
        com.phuwmc.core.ranks.RankModule.Target to = plugin.resolveKnown(args[1]);
        if (to == null) {
            messages().send(sender, "rewards.unknown-player", Placeholder.unparsed("input", args[1]));
            return;
        }
        long coins, xp;
        try {
            coins = Long.parseLong(args[2].replace(",", ""));
            xp = Long.parseLong(args[3].replace(",", ""));
        } catch (NumberFormatException e) {
            messages().send(sender, "rewards.bad-amount");
            return;
        }
        if (coins < 0 || xp < 0 || coins > 1_000_000_000L || xp > 100_000_000L || (coins == 0 && xp == 0)) {
            messages().send(sender, "rewards.bad-amount");
            return;
        }
        String reason = args.length > 4 ? String.join(" ", java.util.Arrays.copyOfRange(args, 4, args.length)) : "reward";
        String kind = reason.split(" ")[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        java.util.UUID id = to.uuid();
        var ctx = plugin.rewardContext();
        String actor = sender.getName();
        plugin.settle(sender, plugin.database().transaction(c ->
                com.phuwmc.core.levels.Progression.reward(c, id, coins, xp, kind.isEmpty() ? "reward" : kind, reason + " (by " + actor + ")", ctx)))
                .whenComplete((paid, e) -> plugin.sync(() -> {
                    if (e != null) {
                        plugin.getLogger().warning("[Rewards] Could not pay " + to.name() + ": " + e);
                        messages().send(sender, "storage-error");
                        return;
                    }
                    var eco = plugin.economy();
                    if (eco != null && paid.balance() >= 0) {
                        eco.cached(id, paid.balance());
                    }
                    plugin.deliverLevels(id, paid.levels());
                    var tags = net.kyori.adventure.text.minimessage.tag.resolver.TagResolver.resolver(
                            Placeholder.unparsed("player", to.name()),
                            Placeholder.unparsed("reason", reason),
                            Placeholder.unparsed("coins", String.valueOf(paid.coins())),
                            com.phuwmc.core.economy.EconomyModule.amountTag("coins_amount", paid.coins()),
                            Placeholder.unparsed("xp", String.valueOf(paid.xp())));
                    plugin.getLogger().info("[Rewards] " + actor + " paid " + to.name() + " " + paid.coins() + " coins and " + paid.xp()
                            + " XP (" + reason + ").");
                    org.bukkit.entity.Player receiver = plugin.getServer().getPlayer(id);
                    if (receiver != null) {
                        String own = "rewards.for-" + kind;
                        messages().send(receiver, messages().keys().contains(own) ? own : "rewards.received", tags);
                    }
                    if (receiver != sender) {
                        messages().send(sender, receiver != null ? "rewards.given" : "rewards.given-offline", tags);
                    }
                }));
    }

    /**
     * /phuwmc resetdata [all | part...] [confirm] | cancel: wipes what every player has earned, at the
     * next server start (see {@link com.phuwmc.core.core.DataReset}). Naming the parts shows what would
     * go; the same command with "confirm" within a minute sets it up.
     */
    private void resetData(CommandSender sender, String[] args) {
        if (!require(sender, RESET)) {
            return;
        }
        java.nio.file.Path dataDir = plugin.getDataFolder().toPath().resolve("data");
        List<String> words = new ArrayList<>(java.util.Arrays.asList(args).subList(1, args.length));
        if (words.size() == 1 && words.get(0).equalsIgnoreCase("cancel")) {
            asked.remove(sender.getName());
            try {
                boolean was = com.phuwmc.core.core.DataReset.cancel(dataDir);
                sender.sendMessage(Text.parse(was ? "<green>The waiting reset is called off: nothing will be wiped."
                        : "<gray>No reset was waiting."));
            } catch (java.io.IOException e) {
                sender.sendMessage(Text.parse("<red>Could not delete data/reset-pending.txt: " + Text.escape(e.getMessage())
                        + ". Delete it by hand before the next start."));
            }
            return;
        }
        boolean confirm = !words.isEmpty() && words.get(words.size() - 1).equalsIgnoreCase("confirm");
        if (confirm) {
            words.remove(words.size() - 1);
        }
        if (words.isEmpty()) {
            List<String> pending = com.phuwmc.core.core.DataReset.pending(dataDir);
            sender.sendMessage(Text.parse("<gold>Reset player data</gold> <gray>(every player, at the next server start; a copy of the database is saved first)"));
            for (var part : com.phuwmc.core.core.DataReset.PARTS) {
                boolean inAll = com.phuwmc.core.core.DataReset.ALL.contains(part.id());
                sender.sendMessage(Text.parse("<white>" + part.id() + "</white><gray>: " + Text.escape(part.description())
                        + (inAll ? "" : " <dark_gray>(not in all)")));
            }
            sender.sendMessage(Text.parse("<gray>Use <white>/phuwmc resetdata all</white> or name the parts, e.g. "
                    + "<white>/phuwmc resetdata coins levels</white>. Not touched: ranks, punishments, homes, teams, votes, verification."));
            sender.sendMessage(Text.parse(pending.isEmpty() ? "<gray>No reset is waiting."
                    : "<yellow>Waiting for the next start: <white>" + String.join(", ", pending)
                    + "</white>. <white>/phuwmc resetdata cancel</white> calls it off."));
            String last = com.phuwmc.core.core.DataReset.last(dataDir);
            if (last != null) {
                sender.sendMessage(Text.parse("<gray>The last reset: <white>" + Text.escape(last) + "</white>"));
            }
            return;
        }
        List<String> parts = com.phuwmc.core.core.DataReset.parse(words);
        if (parts == null || parts.isEmpty()) {
            sender.sendMessage(Text.parse("<red>Unknown part. Use all, or: " + String.join(", ", com.phuwmc.core.core.DataReset.ids()) + "."));
            return;
        }
        String key = String.join(",", parts);
        String what = String.join(" ", parts);
        if (confirm) {
            Asked a = asked.remove(sender.getName());
            if (a == null || !a.parts().equals(key) || a.until() < System.currentTimeMillis()) {
                sender.sendMessage(Text.parse("<red>Run <white>/phuwmc resetdata " + what + "</white> first to see what goes, then confirm within a minute."));
                return;
            }
            try {
                com.phuwmc.core.core.DataReset.schedule(dataDir, parts, sender.getName());
            } catch (java.io.IOException e) {
                sender.sendMessage(Text.parse("<red>Could not save the reset: " + Text.escape(e.getMessage())));
                return;
            }
            plugin.getLogger().warning("[Reset] " + sender.getName() + " set up a reset of " + String.join(", ", parts)
                    + " for every player, at the next server start.");
            sender.sendMessage(Text.parse("<green>Done. <white>" + String.join(", ", parts) + "</white> will be wiped for every player "
                    + "when this server next starts</green><gray>" + (plugin.network() != null && plugin.network().active()
                    ? ". <yellow>Stop every server first, then start this one before the others.</yellow>" : " (restart it when you're ready).") + " A copy of the database is saved to "
                    + "data/backups/ first. <white>/phuwmc resetdata cancel</white> calls it off until then."));
            return;
        }
        plugin.settle(sender, plugin.database().query(c -> com.phuwmc.core.core.DataReset.counts(c, parts)))
                .whenComplete((counts, e) -> plugin.sync(() -> {
                    if (e != null) {
                        plugin.getLogger().warning("[Reset] Could not read the database: " + e);
                        messages().send(sender, "storage-error");
                        return;
                    }
                    sender.sendMessage(Text.parse("<red><bold>This wipes, for every player:</bold>"));
                    counts.forEach((id, n) -> sender.sendMessage(Text.parse("<white>" + id + "</white><gray>: "
                            + Text.escape(com.phuwmc.core.core.DataReset.part(id).description()) + " <dark_gray>(" + n + " player(s) have some)")));
                    sender.sendMessage(Text.parse("<gray>It happens at the next server start, after a copy of the database is saved. "
                            + "To go ahead, within a minute: <white>/phuwmc resetdata " + what + " confirm"));
                    asked.put(sender.getName(), new Asked(key, System.currentTimeMillis() + 60_000));
                }));
    }

    private void reload(CommandSender sender, String[] args) {
        if (!require(sender, RELOAD)) {
            return;
        }
        if (args.length >= 2) {
            String id = args[1].toLowerCase(Locale.ROOT);
            if (!CoreSettings.MODULE_IDS.contains(id)) {
                messages().send(sender, "phuwmc.unknown-module", Placeholder.unparsed("input", args[1]),
                        Placeholder.unparsed("modules", String.join(", ", CoreSettings.MODULE_IDS)));
                return;
            }
            String result = plugin.reloadModule(id);
            messages().send(sender, "phuwmc.reload-line",
                    Placeholder.unparsed("module", id), Placeholder.unparsed("result", result));
            plugin.sharedSettings().send(sender, result.startsWith("FAILED") ? java.util.Set.of(id) : java.util.Set.of());
            everywhere(sender, id);
            return;
        }
        long start = System.nanoTime();
        Map<String, String> report = plugin.reloadAll();
        messages().send(sender, "phuwmc.reload-header",
                Placeholder.unparsed("ms", String.valueOf((System.nanoTime() - start) / 1_000_000)));
        report.forEach((module, result) -> sender.sendMessage(Text.parse(messages().raw("phuwmc.reload-line"),
                Placeholder.unparsed("module", module), Placeholder.unparsed("result", result))));
        java.util.Set<String> failed = new java.util.HashSet<>();
        report.forEach((module, result) -> {
            if (result.startsWith("FAILED")) {
                failed.add(module);
            }
        });
        plugin.sharedSettings().send(sender, failed);
        everywhere(sender, "");
    }

    /** The other servers of the network reload the same thing (config.yml network: reload-everywhere). */
    private void everywhere(CommandSender sender, String module) {
        var net = plugin.network();
        if (net != null && net.active() && net.settings().reloadEverywhere()) {
            net.publish("reload", null, module);
            messages().send(sender, "network.reloaded-everywhere");
        }
    }

    /** /phuwmc parse <text>: shows text with placeholders filled in (for the sender), to try them out. */
    private void parse(CommandSender sender, String[] args) {
        if (!require(sender, INFO)) {
            return;
        }
        String text = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
        org.bukkit.entity.Player p = sender instanceof org.bukkit.entity.Player pl ? pl : null;
        String applied = plugin.placeholders().apply(text, p);
        sender.sendMessage(Text.parse(applied));
        if (!(sender instanceof org.bukkit.entity.Player)) {
            // The console can't draw heads or glyphs: also show the MiniMessage it became.
            sender.sendMessage(net.kyori.adventure.text.Component.text("= " + applied));
        }
    }

    /**
     * /phuwmc integrations [player | x y z [world]]: which optional plugins PHUWMC works with right now,
     * the WorldGuard regions at a spot, and a balance read back through nightcore.
     */
    private void integrations(CommandSender sender, String[] args) {
        if (!require(sender, INFO)) {
            return;
        }
        var pm = plugin.getServer().getPluginManager();
        org.bukkit.Location at = sender instanceof org.bukkit.entity.Player p ? p.getLocation() : null;
        java.util.UUID who = sender instanceof org.bukkit.entity.Player p ? p.getUniqueId() : null;
        String whoName = sender.getName();
        if (args.length >= 4) {
            try {
                org.bukkit.World world = args.length >= 5 ? plugin.getServer().getWorld(args[4])
                        : at != null ? at.getWorld() : plugin.getServer().getWorlds().getFirst();
                if (world == null) {
                    sender.sendMessage(Text.parse("<red>No world called " + Text.escape(args[4]) + "."));
                    return;
                }
                at = new org.bukkit.Location(world, Double.parseDouble(args[1]), Double.parseDouble(args[2]), Double.parseDouble(args[3]));
            } catch (NumberFormatException e) {
                sender.sendMessage(Text.parse("<red>Use /phuwmc integrations [player | x y z [world]]"));
                return;
            }
        } else if (args.length >= 2) {
            var target = plugin.resolveKnown(args[1]);
            if (target == null) {
                sender.sendMessage(Text.parse("<red>No player called " + Text.escape(args[1]) + " has joined this server."));
                return;
            }
            who = target.uuid();
            whoName = args[1];
            org.bukkit.entity.Player online = plugin.getServer().getPlayer(target.uuid());
            at = online != null ? online.getLocation() : null;
        }
        List<String> lines = new ArrayList<>();
        lines.add("<gold>PHUWMC integrations</gold>");
        lines.add(line("PlaceholderAPI", pm.getPlugin("PlaceholderAPI"),
                plugin.placeholders().hasPapi() ? "<green>hooked</green>: %phuwmc_...% works in other plugins" : "<red>installed but not hooked</red>"));
        String wg;
        if (!com.phuwmc.core.integrations.WorldGuardBridge.active()) {
            wg = "<red>installed but its regions can't be read</red> (see the startup log)";
        } else if (at == null) {
            wg = "<green>hooked</green> (give a player online or x y z to see the regions there)";
        } else {
            List<String> regions = com.phuwmc.core.integrations.WorldGuardBridge.regionsAt(at);
            wg = "<green>hooked</green>: regions at " + at.getWorld().getName() + " " + at.getBlockX() + " " + at.getBlockY() + " "
                    + at.getBlockZ() + ": " + (regions.isEmpty() ? "none" : Text.escape(String.join(", ", regions)));
        }
        lines.add(line("WorldGuard", pm.getPlugin("WorldGuard"), wg));
        String nc;
        String id = com.phuwmc.core.integrations.NightcoreBridge.id();
        if (id == null) {
            nc = plugin.economy() == null || !plugin.economy().isEnabled() ? "<red>coins are off</red> (economy module)"
                    : "<red>coins not added</red> (economy.yml nightcore.enabled, or see the startup log)";
        } else {
            nc = "<green>hooked</green>: coins are the currency '" + id + "'";
            Double bal = who == null ? null : com.phuwmc.core.integrations.NightcoreBridge.balance(who);
            if (bal != null) {
                nc += "; " + Text.escape(whoName) + " has " + Text.escape(com.phuwmc.core.core.Currency.plain(bal.longValue())) + " through nightcore";
            }
        }
        lines.add(line("nightcore", pm.getPlugin("nightcore"), nc));
        lines.add(line("FancyNpcs", pm.getPlugin("FancyNpcs"), "<green>installed</green>: use %phuwmc_...% in NPC text (needs PlaceholderAPI)"));
        lines.add(line("DiscordSRV", pm.getPlugin("DiscordSRV"), "<green>installed</green>: /discord shows its link"));
        lines.forEach(l -> sender.sendMessage(Text.parse(l)));
    }

    /** One line of /phuwmc integrations: "name version: what PHUWMC does with it", or "not installed". */
    private static String line(String name, org.bukkit.plugin.Plugin other, String state) {
        if (other == null) {
            return "<gray>" + name + ": not installed</gray>";
        }
        if (!other.isEnabled()) {
            return "<white>" + name + "</white> <red>installed but not enabled</red>";
        }
        return "<white>" + name + " " + Text.escape(other.getPluginMeta().getVersion()) + "</white><gray>:</gray> " + state;
    }

    /** /phuwmc economy: every way coins are earned and spent, with this server's numbers (also written to economy-overview.txt). */
    /** /phuwmc backup: a complete copy of the player database now, in data/backups/. */
    private void backup(CommandSender sender) {
        if (!require(sender, RELOAD)) {
            return;
        }
        if (plugin.database() == null || !plugin.database().isOpen()) {
            messages().sendText(sender, "error", "The database is not open, so there is nothing to copy.");
            return;
        }
        if (plugin.database().kind() == com.phuwmc.core.core.Database.Kind.MYSQL) {
            if (!plugin.coreSettings().network().isLobby()) {
                messages().sendText(sender, "info", "The network's database is backed up by the lobby: run <white>/phuwmc backup</white> there.");
                return;
            }
            messages().sendText(sender, "info", "Copying the network's database...");
            plugin.networkBackup().run(problem -> plugin.sync(() -> messages().sendText(sender, problem == null ? "success" : "error",
                    problem == null ? "Saved in <white>plugins/PHUWMC/data/backups/</white>. The newest " + plugin.backupsToKeep() + " are kept (config.yml backups.keep)." : problem)));
            return;
        }
        messages().sendText(sender, "info", "Copying the database...");
        com.phuwmc.core.core.Backups.make(plugin.database(), plugin.backupsFolder(), plugin.backupsToKeep())
                .whenComplete((file, error) -> plugin.sync(() -> {
                    if (error != null) {
                        messages().sendText(sender, "error", "The copy failed: " + error.getMessage());
                        plugin.getLogger().warning("[Backups] " + sender.getName() + "'s backup failed: " + error);
                    } else {
                        messages().sendText(sender, "success", "Saved <white>plugins/PHUWMC/data/backups/" + file.getFileName()
                                + "</white>. The newest " + plugin.backupsToKeep() + " are kept (config.yml backups.keep).");
                    }
                }));
    }

    private void economy(CommandSender sender) {
        if (!require(sender, INFO)) {
            return;
        }
        com.phuwmc.core.economy.EconomyOverview overview = new com.phuwmc.core.economy.EconomyOverview(plugin);
        List<String> lines = overview.lines();
        for (String line : lines) {
            sender.sendMessage(com.phuwmc.core.core.Text.parse(line));
        }
        java.io.File f = overview.write(lines);
        if (f != null) {
            messages().sendText(sender, "info", "Also saved as <white>plugins/PHUWMC/" + f.getName() + "</white>, to read on your computer.");
        }
    }

    private void info(CommandSender sender) {
        if (!require(sender, INFO)) {
            return;
        }
        List<String> parts = new ArrayList<>();
        for (Module module : plugin.modules().values()) {
            parts.add((module.isEnabled() ? "<green>" : "<red>") + module.id() + "</" + (module.isEnabled() ? "green" : "red") + ">");
        }
        messages().sendList(sender, "phuwmc.info",
                Placeholder.unparsed("version", plugin.getPluginMeta().getVersion()),
                Placeholder.parsed("modules", String.join("<gray>, ", parts)),
                Placeholder.unparsed("server", plugin.getServer().getVersion()));
        if (plugin.coreSettings().testServer()) {
            sender.sendMessage(com.phuwmc.core.core.Text.parse("<red><bold>TEST SERVER</bold></red> <gray>(config.yml test-server: true): its data stays here, and it is not part of the network."));
        }
        sender.sendMessage(com.phuwmc.core.core.Text.parse("<gray>Storage: <white><storage></white>",
                Placeholder.unparsed("storage", plugin.coreSettings().storage().toString())));
        if (plugin.network() != null) {
            sender.sendMessage(com.phuwmc.core.core.Text.parse("<gray>Network: <white><network></white>",
                    Placeholder.unparsed("network", plugin.network().describe())));
        }
        if (sender instanceof org.bukkit.entity.Player p && plugin.database() != null && plugin.database().isOpen()) {
            // Who this server thinks you are, next to what the database holds: on a network both servers must agree.
            java.util.UUID id = p.getUniqueId();
            String here = plugin.ranks() != null && plugin.ranks().isEnabled() ? plugin.ranks().rankOf(id).id() : "ranks off";
            boolean shared = plugin.database().kind() == com.phuwmc.core.core.Database.Kind.MYSQL;
            plugin.database().query(c -> {
                String rank = "-";
                if (shared) {
                    try (var st = c.prepareStatement("SELECT rank_id FROM player_ranks WHERE uuid = ?")) {
                        st.setString(1, id.toString());
                        try (var rs = st.executeQuery()) {
                            rank = rs.next() ? String.valueOf(rs.getString(1)) : "none";
                        }
                    }
                }
                String coins = "none";
                try (var st = c.prepareStatement("SELECT coins FROM balances WHERE uuid = ?")) {
                    st.setString(1, id.toString());
                    try (var rs = st.executeQuery()) {
                        if (rs.next()) {
                            coins = String.valueOf(rs.getLong(1));
                        }
                    }
                }
                return new String[]{rank, coins};
            }).whenComplete((found, error) -> plugin.sync(() -> p.sendMessage(com.phuwmc.core.core.Text.parse(
                    "<gray>You: <white><uuid></white> rank here: <white><here></white>, in the database: rank <white><rank></white>, coins <white><coins></white>",
                    Placeholder.unparsed("uuid", id.toString()), Placeholder.unparsed("here", here),
                    Placeholder.unparsed("rank", error != null ? "error: " + error.getMessage() : shared ? found[0] : "(not shared)"),
                    Placeholder.unparsed("coins", error != null ? "?" : found[1])))));
        }
    }

    /** /phuwmc status: every server of the network at a glance, the Nano Games session, and whether anything needs fixing. */
    private void status(CommandSender sender) {
        var server = plugin.getServer();
        var net = plugin.network();
        var ns = plugin.coreSettings().network();
        boolean network = net != null && net.active();
        Runtime rt = Runtime.getRuntime();
        String here = network ? ns.display(ns.thisServer()) : plugin.coreSettings().serverName();
        sender.sendMessage(Text.parse("<brand><bold>Status</bold></brand>" + (plugin.coreSettings().testServer() ? " <red><bold>TEST SERVER" : "")));
        sender.sendMessage(Text.parse("<green>● <white><name></white> <gray>(this server): <white><online>/<max></white> players, TPS <white><tps></white>,"
                        + " <white><mspt></white> ms a tick, memory <white><used></white> of <white><memory></white> GB, v<version>",
                Placeholder.unparsed("name", here), Placeholder.unparsed("online", String.valueOf(server.getOnlinePlayers().size())),
                Placeholder.unparsed("max", String.valueOf(server.getMaxPlayers())),
                Placeholder.unparsed("tps", String.format(Locale.ROOT, "%.1f", Math.min(20.0, server.getTPS()[0]))),
                Placeholder.unparsed("mspt", String.format(Locale.ROOT, "%.0f", server.getAverageTickTime())),
                Placeholder.unparsed("used", String.format(Locale.ROOT, "%.1f", (rt.totalMemory() - rt.freeMemory()) / 1073741824.0)),
                Placeholder.unparsed("memory", String.format(Locale.ROOT, "%.1f", rt.maxMemory() / 1073741824.0)),
                Placeholder.unparsed("version", plugin.getPluginMeta().getVersion())));
        if (network) {
            java.util.Set<String> others = new java.util.LinkedHashSet<>(List.of(ns.lobby(), ns.games()));
            others.addAll(ns.names().keySet());
            others.remove(ns.thisServer());
            for (String other : others) {
                var st = net.status(other);
                if (st == null || !st.online()) {
                    sender.sendMessage(Text.parse("<red>✖ <white><name></white><gray>: not answering (off, restarting, or not on the network yet)",
                            Placeholder.unparsed("name", ns.display(other))));
                    continue;
                }
                var d = st.data();
                sender.sendMessage(Text.parse("<green>● <white><name></white><gray>: <white><online>/<max></white> players, TPS <white><tps></white>,"
                                + " <white><mspt></white> ms a tick, v<version>",
                        Placeholder.unparsed("name", ns.display(other)), Placeholder.unparsed("online", String.valueOf(st.players().size())),
                        Placeholder.unparsed("max", d.getOrDefault("server.max", "?")), Placeholder.unparsed("tps", d.getOrDefault("server.tps", "?")),
                        Placeholder.unparsed("mspt", d.getOrDefault("server.mspt", "?")), Placeholder.unparsed("version", d.getOrDefault("server.version", "?"))));
                String theirs = d.get("server.version");
                if (theirs != null && !theirs.equals(plugin.getPluginMeta().getVersion())) {
                    sender.sendMessage(Text.parse("   <yellow>→ It runs a different version of the plugin. Put the same jar on every server."));
                }
            }
        }
        if (sender instanceof org.bukkit.entity.Player p) {
            sender.sendMessage(Text.parse(plugin.placeholders().apply("<gray>Nano Games: <white>%minigame_party_status%</white>, <white>%minigame_party_players%</white> playing,"
                    + " <white>%minigame_party_waiting%</white> waiting", p)));
        }
        int problems = 0, todo = 0;
        for (var f : com.phuwmc.core.core.Checkup.run(plugin)) {
            problems += f.level() == com.phuwmc.core.core.Checkup.Level.PROBLEM ? 1 : 0;
            todo += f.level() == com.phuwmc.core.core.Checkup.Level.TODO ? 1 : 0;
        }
        sender.sendMessage(Text.parse(problems == 0 && todo == 0 ? "<green>✔ <gray>Setup: nothing to fix."
                : "<gray>Setup: " + (problems > 0 ? "<red>" + problems + " to fix</red>" : "<green>nothing broken</green>")
                + (todo > 0 ? ", <yellow>" + todo + " still to set up</yellow>" : "") + " <gray>→ <white>/phuwmc check"));
    }

    /** /phuwmc check: what is wrong, what is still to set up, and what is fine. */
    private void check(CommandSender sender) {
        List<com.phuwmc.core.core.Checkup.Finding> found = com.phuwmc.core.core.Checkup.run(plugin);
        int problems = 0, todo = 0;
        for (var level : com.phuwmc.core.core.Checkup.Level.values()) {
            for (var f : found) {
                if (f.level() != level) {
                    continue;
                }
                String mark = switch (level) {
                    case PROBLEM -> "<red>✖ ";
                    case TODO -> "<yellow>● ";
                    case FINE -> "<green>✔ <gray>";
                };
                sender.sendMessage(Text.parse(mark + "<what>", Placeholder.unparsed("what", f.what())));
                if (!f.fix().isEmpty()) {
                    // In the game, a fix that is a command can be clicked: it is put in the chat box, ready to send.
                    boolean click = sender instanceof org.bukkit.entity.Player && !f.command().isEmpty();
                    var cmd = Placeholder.unparsed("cmd", f.command());
                    sender.sendMessage(Text.parse(com.phuwmc.core.core.Messages.fillClickValues("   <gray>→ <fix>"
                                    + (click ? " <click:suggest_command:'<cmd>'><yellow>[Do it]</yellow></click>" : ""), cmd),
                            Placeholder.unparsed("fix", f.fix()), cmd));
                }
                problems += level == com.phuwmc.core.core.Checkup.Level.PROBLEM ? 1 : 0;
                todo += level == com.phuwmc.core.core.Checkup.Level.TODO ? 1 : 0;
            }
        }
        sender.sendMessage(Text.parse(problems == 0 && todo == 0 ? "<green>Everything checked is fine."
                : "<gray>" + (problems > 0 ? "<red>" + problems + " to fix</red>" : "<green>Nothing broken</green>")
                + (todo > 0 ? ", <yellow>" + todo + " still to set up</yellow>." : ".")));
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("help"));
            if (sender.hasPermission(RELOAD)) {
                options.add("reload");
                options.add("backup");
                options.add("shared");
                options.add("check");
                options.add("discord");
                options.add("restart");
                options.add("settings");
            }
            if (sender.hasPermission(INFO)) {
                options.add("info");
                options.add("status");
                options.add("parse");
                options.add("integrations");
                options.add("economy");
            }
            if (sender.hasPermission(REWARD)) {
                options.add("reward");
            }
            if (sender.hasPermission(RESET)) {
                options.add("resetdata");
            }
            plugin.tools().forEach((name, tool) -> {
                if (tool.permission() == null || sender.hasPermission(tool.permission())) {
                    options.add(name);
                }
            });
            return options;
        }
        if (args.length >= 2 && plugin.tools().containsKey(args[0].toLowerCase(Locale.ROOT))) {
            return plugin.tools().get(args[0].toLowerCase(Locale.ROOT)).completeFor(sender, java.util.Arrays.copyOfRange(args, 1, args.length));
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("reward") && sender.hasPermission(REWARD)) {
            return plugin.knownNames(sender, true);
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("resetdata") && sender.hasPermission(RESET)) {
            List<String> out = new ArrayList<>(List.of("all", "confirm"));
            if (args.length == 2) {
                out.add("cancel");
            }
            out.addAll(com.phuwmc.core.core.DataReset.ids());
            return out;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("reload") && sender.hasPermission(RELOAD)) {
            return CoreSettings.MODULE_IDS;
        }
        return List.of();
    }
}
