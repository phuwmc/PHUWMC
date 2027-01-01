package com.phuwmc.core.levels;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Durations;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.ranks.RankModule;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** /level and /leveltop. */
public final class LevelCommands {

    private LevelCommands() {
    }

    public static List<CoreCommand> all(PHUWMCCore plugin, LevelsModule module) {
        return List.of(new LevelCommand(plugin, module), new TopCommand(plugin, module));
    }

    static final class LevelCommand extends CoreCommand {
        private final LevelsModule m;

        LevelCommand(PHUWMCCore plugin, LevelsModule m) {
            super(plugin, "level", "Show your level and XP", List.of(), "levels", LevelsModule.USE);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            if (args.length > 0) {
                switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
                    case "curve" -> {
                        curve(sender, args);
                        return;
                    }
                    case "givexp", "setxp" -> {
                        change(sender, args);
                        return;
                    }
                    case "help" -> {
                        messages().sendList(sender, "levels.help");
                        return;
                    }
                    default -> {
                    }
                }
            }
            RankModule.Target target;
            boolean self;
            if (args.length == 0) {
                Player p = requirePlayer(sender);
                if (p == null) {
                    return;
                }
                target = new RankModule.Target(p.getUniqueId(), p.getName());
                self = true;
            } else {
                if (!require(sender, LevelsModule.OTHERS)) {
                    return;
                }
                target = plugin.resolveKnown(args[0]);
                if (target == null) {
                    messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[0]));
                    return;
                }
                self = sender instanceof Player p && p.getUniqueId().equals(target.uuid());
            }
            UUID id = target.uuid();
            LevelsModule.Settings s = m.settings();
            plugin.settle(sender, plugin.flushPlaytime(id).thenCompose(v -> plugin.database().query(c -> XpLedger.get(c, id).xp())))
                    .whenComplete((xp, e) -> plugin.sync(() -> {
                        if (e != null) {
                            messages().send(sender, "storage-error");
                            return;
                        }
                        LevelCurve.Progress p = s.curve().progress(xp);
                        boolean max = p.level() >= s.curve().maxLevel();
                        TagResolver tags = TagResolver.resolver(
                                Placeholder.unparsed("player", target.name()),
                                Placeholder.unparsed("level", String.valueOf(p.level())),
                                Placeholder.component("tag", Text.parse(m.tagFor(p.level()))),
                                Placeholder.unparsed("xp", String.valueOf(p.xp())),
                                Placeholder.unparsed("into", String.valueOf(p.intoLevel())),
                                Placeholder.unparsed("needed", String.valueOf(p.needed())),
                                Placeholder.unparsed("remaining", String.valueOf(p.remaining())),
                                Placeholder.unparsed("percent", String.valueOf((int) Math.floor(p.fraction() * 100))),
                                Placeholder.unparsed("next", String.valueOf(p.level() + 1)),
                                Placeholder.unparsed("hours", s.xpPerHour() <= 0 ? "?"
                                        : Durations.format(p.remaining() * Durations.HOUR / s.xpPerHour())),
                                Placeholder.component("bar", Text.parse(m.bar(p))));
                        messages().sendList(sender, max ? (self ? "levels.self-max" : "levels.other-max")
                                : (self ? "levels.self" : "levels.other"), tags);
                    }));
        }

        private void curve(CommandSender sender, String[] args) {
            LevelsModule.Settings s = m.settings();
            LevelCurve curve = s.curve();
            messages().send(sender, "levels.curve-header", Placeholder.unparsed("max", String.valueOf(curve.maxLevel())),
                    Placeholder.unparsed("per_hour", String.valueOf(s.xpPerHour())));
            List<String> lines = new ArrayList<>();
            // "curve 120": twenty levels from there. Otherwise every level of a short curve, and every tenth of a long one.
            int from = 2;
            if (args.length > 1) {
                try {
                    from = Math.max(2, Math.min(curve.maxLevel(), Integer.parseInt(args[1])));
                } catch (NumberFormatException e) {
                    messages().send(sender, "usage", Placeholder.unparsed("usage", "/phuwmc level curve [level]"));
                    return;
                }
            }
            boolean all = curve.maxLevel() <= 60 || args.length > 1;
            int to = args.length > 1 ? Math.min(curve.maxLevel(), from + 19) : curve.maxLevel();
            for (int level = from; level <= to; level++) {
                if (!all && level != 2 && level % 10 != 0 && level != to) {
                    continue;
                }
                long total = curve.totalFor(level);
                String hours = s.xpPerHour() <= 0 ? "?" : Durations.format(total * Durations.HOUR / s.xpPerHour());
                lines.add(messages().raw("levels.curve-line")
                        .replace("<tag>", m.tagFor(level))
                        .replace("<cost>", String.valueOf(curve.costOf(level)))
                        .replace("<total>", String.valueOf(total))
                        .replace("<hours>", hours));
            }
            // Two levels per chat line, so they fit on a screen or two.
            for (int i = 0; i < lines.size(); i += 2) {
                String line = lines.get(i) + (i + 1 < lines.size() ? "   " + lines.get(i + 1) : "");
                sender.sendMessage(Text.parse(line));
            }
        }

        private void change(CommandSender sender, String[] args) {
            if (!require(sender, LevelsModule.ADMIN)) {
                return;
            }
            boolean set = args[0].equalsIgnoreCase("setxp");
            if (args.length < 3) {
                messages().send(sender, "usage", Placeholder.unparsed("usage", "/phuwmc level " + (set ? "setxp" : "givexp") + " <player> <amount>"));
                return;
            }
            RankModule.Target target = plugin.resolveKnown(args[1]);
            if (target == null) {
                messages().send(sender, "player-not-found", Placeholder.unparsed("input", args[1]));
                return;
            }
            long amount;
            try {
                amount = Long.parseLong(args[2]);
            } catch (NumberFormatException e) {
                messages().send(sender, "levels.bad-amount", Placeholder.unparsed("input", args[2]));
                return;
            }
            if (set && amount < 0 || Math.abs(amount) > 100_000_000L) {
                messages().send(sender, "levels.bad-amount", Placeholder.unparsed("input", args[2]));
                return;
            }
            UUID id = target.uuid();
            Progression.Context ctx = m.context();
            String actor = sender.getName();
            long value = amount;
            plugin.settle(sender, plugin.database().transaction(c -> {
                XpLedger.Change change = set
                        ? XpLedger.set(c, id, value, "set by " + actor, ctx.curve())
                        : XpLedger.add(c, id, value, "admin", "given by " + actor, ctx.curve());
                return Progression.milestones(c, id, change, ctx);
            })).whenComplete((outcome, e) -> plugin.sync(() -> {
                if (e != null) {
                    messages().send(sender, "storage-error");
                    return;
                }
                m.deliver(id, outcome);
                plugin.getLogger().info("[Levels] " + actor + (set ? " set " : " gave ") + target.name() + " "
                        + value + " XP (now " + outcome.change().xpAfter() + ", level " + outcome.change().levelAfter() + ").");
                messages().send(sender, set ? "levels.set" : "levels.given",
                        Placeholder.unparsed("player", target.name()),
                        Placeholder.unparsed("amount", String.valueOf(value)),
                        Placeholder.unparsed("xp", String.valueOf(outcome.change().xpAfter())),
                        Placeholder.unparsed("level", String.valueOf(outcome.change().levelAfter())));
            }));
        }

        @Override
        protected List<String> complete(CommandSender sender, String[] args) {
            if (args.length == 1) {
                List<String> out = new ArrayList<>(List.of("curve", "help"));
                if (sender.hasPermission(LevelsModule.ADMIN)) {
                    out.addAll(List.of("givexp", "setxp"));
                }
                if (sender.hasPermission(LevelsModule.OTHERS)) {
                    out.addAll(plugin.knownNames(sender, true));
                }
                return out;
            }
            if (args.length == 2 && (args[0].equalsIgnoreCase("givexp") || args[0].equalsIgnoreCase("setxp"))
                    && sender.hasPermission(LevelsModule.ADMIN)) {
                return plugin.knownNames(sender, true);
            }
            return List.of();
        }
    }

    static final class TopCommand extends CoreCommand {
        private final LevelsModule m;

        TopCommand(PHUWMCCore plugin, LevelsModule m) {
            super(plugin, "leveltop", "The highest levels", List.of(), "levels", LevelsModule.TOP);
            this.m = m;
        }

        @Override
        protected void run(CommandSender sender, String[] args) {
            // Players get the leaderboard as a menu; the console (and a page number) still gets the text.
            if (args.length == 0 && sender instanceof Player viewer && plugin.menus() != null && plugin.menus().isEnabled()
                    && plugin.menus().open(viewer, "top-levels")) {
                return;
            }
            int page = 1;
            if (args.length > 0) {
                try {
                    page = Math.max(1, Integer.parseInt(args[0]));
                } catch (NumberFormatException e) {
                    messages().send(sender, "usage", Placeholder.unparsed("usage", "/leveltop [page]"));
                    return;
                }
            }
            int size = m.settings().pageSize();
            int offset = (page - 1) * size;
            int shown = page;
            UUID self = sender instanceof Player p ? p.getUniqueId() : null;
            plugin.settle(sender, plugin.flushAllPlaytime().thenCompose(v -> plugin.database().query(c -> {
                List<XpLedger.Entry> top = XpLedger.top(c, offset, size);
                int count;
                try (var rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM levels WHERE xp > 0")) {
                    count = rs.getInt(1);
                }
                return new Object[]{top, count};
            }))).whenComplete((r, e) -> plugin.sync(() -> {
                if (e != null) {
                    messages().send(sender, "storage-error");
                    return;
                }
                @SuppressWarnings("unchecked")
                List<XpLedger.Entry> top = (List<XpLedger.Entry>) r[0];
                int pages = Math.max(1, ((Integer) r[1] + size - 1) / size);
                messages().send(sender, "levels.top-header", Placeholder.unparsed("page", String.valueOf(shown)),
                        Placeholder.unparsed("pages", String.valueOf(pages)));
                if (top.isEmpty()) {
                    messages().send(sender, "levels.top-empty");
                    return;
                }
                LevelCurve curve = m.settings().curve();
                for (XpLedger.Entry entry : top) {
                    int level = curve.levelFor(entry.xp());
                    sender.sendMessage(Text.parse(messages().raw(entry.uuid().equals(self) ? "levels.top-line-you" : "levels.top-line"),
                            Placeholder.unparsed("position", String.valueOf(entry.rank())),
                            Placeholder.unparsed("player", entry.name().equals(entry.uuid().toString())
                                    ? plugin.resolveName(entry.uuid()) : entry.name()),
                            Placeholder.component("tag", Text.parse(m.tagFor(level))),
                            Placeholder.unparsed("xp", String.valueOf(entry.xp()))));
                }
                if (shown < pages) {
                    messages().send(sender, "levels.top-more", Placeholder.unparsed("next", String.valueOf(shown + 1)));
                }
            }));
        }
    }
}
