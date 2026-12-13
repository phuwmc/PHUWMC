package com.phuwmc.core.resourcepack;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Glyphs;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * /glyphs (Admins): every glyph in the server's resource pack, read from the glyph registry
 * that is built from phuwmcpack.zip itself (nothing is listed by hand), so glyphs added in
 * Rank Studio show up after /resourcepack reload. Each one shows the glyph and its :name:;
 * clicking copies :name: to the clipboard, shift-clicking inserts %phuwmc_glyph_name% (for other plugins).
 */
public final class GlyphsCommand extends CoreCommand {

    public static final String USE = "phuwmc.glyphs";
    private static final Pattern USED = Pattern.compile(":([a-z0-9_\\-]{1,32}):|<glyph:([a-z0-9_\\-]{1,32})>");
    private static final int PER_LINE = 3;

    public GlyphsCommand(PHUWMCCore plugin) {
        super(plugin, "glyphs", "List the resource pack's glyphs (click one to copy it)", List.of(), "resourcepack", USE);
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        Map<String, Glyphs.Glyph> all = Glyphs.all();
        if (all.isEmpty()) {
            messages().send(sender, "glyphs.none");
            return;
        }
        // /glyphs [page] or /glyphs <part of a name> [page]
        String filter = "";
        int page = 1;
        for (String arg : args) {
            if (arg.matches("\\d{1,4}")) {
                page = Integer.parseInt(arg);
            } else {
                filter = arg.toLowerCase(Locale.ROOT);
            }
        }
        Map<String, List<String>> groups = categories(all.keySet(), filter);
        int shown = groups.values().stream().mapToInt(List::size).sum();
        if (shown == 0) {
            messages().send(sender, "glyphs.no-match", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("filter", filter));
            return;
        }
        // Every line of the list (a group's title, then its glyphs three to a line), cut into pages.
        record Row(String group, Component line, boolean title) {
        }
        List<Row> rows = new ArrayList<>();
        for (var group : groups.entrySet()) {
            if (group.getValue().isEmpty()) {
                continue;
            }
            String title = group.getKey() + " (" + group.getValue().size() + ")";
            rows.add(new Row(title, Component.text(title, NamedTextColor.GOLD), true));
            Component line = Component.empty();
            int n = 0;
            for (String name : group.getValue()) {
                if (n > 0 && n % PER_LINE == 0) {
                    rows.add(new Row(title, line, false));
                    line = Component.empty();
                }
                line = line.append(n % PER_LINE == 0 ? Component.text("  ") : Component.text("   ")).append(entry(name, all.get(name)));
                n++;
            }
            rows.add(new Row(title, line, false));
        }
        // Players get pages (the console has room for the whole list).
        int perPage = sender instanceof org.bukkit.entity.Player ? LINES_PER_PAGE : Math.max(1, rows.size());
        int pages = Math.max(1, (rows.size() + perPage - 1) / perPage);
        page = Math.max(1, Math.min(pages, page));
        int from = (page - 1) * perPage, to = Math.min(rows.size(), from + perPage);
        messages().send(sender, "glyphs.header", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("count", String.valueOf(shown)));
        if (!rows.get(from).title()) {
            // A page that starts part way through a group says which group it is.
            sender.sendMessage(Component.text(rows.get(from).group() + " (continued)", NamedTextColor.GOLD));
        }
        for (int i = from; i < to; i++) {
            sender.sendMessage(rows.get(i).line());
        }
        if (pages > 1) {
            sender.sendMessage(pager(filter, page, pages));
        }
        messages().send(sender, "glyphs.footer");
    }

    /** How many lines of glyphs (and group titles) one page shows. */
    static final int LINES_PER_PAGE = 10;

    /** « Previous   Page 2 of 5   Next », each arrow clickable. */
    private static Component pager(String filter, int page, int pages) {
        String base = "/glyphs " + (filter.isEmpty() ? "" : filter + " ");
        Component prev = page > 1
                ? Component.text("« Previous", NamedTextColor.YELLOW).clickEvent(ClickEvent.runCommand(base + (page - 1)))
                        .hoverEvent(HoverEvent.showText(Component.text("Page " + (page - 1), NamedTextColor.GRAY)))
                : Component.text("« Previous", NamedTextColor.DARK_GRAY);
        Component next = page < pages
                ? Component.text("Next »", NamedTextColor.YELLOW).clickEvent(ClickEvent.runCommand(base + (page + 1)))
                        .hoverEvent(HoverEvent.showText(Component.text("Page " + (page + 1), NamedTextColor.GRAY)))
                : Component.text("Next »", NamedTextColor.DARK_GRAY);
        return Component.text().append(prev).append(Component.text("   Page " + page + " of " + pages + "   ", NamedTextColor.GRAY)).append(next).build();
    }

    /** One glyph: the picture, then :name:, hover explains, click copies :name:. */
    static Component entry(String name, Glyphs.Glyph g) {
        String code = ":" + name + ":";
        Component hover = Component.text()
                .append(Glyphs.component(name)).append(Component.text("  " + code, NamedTextColor.WHITE))
                .append(Component.newline())
                .append(Component.text("Click to copy " + code + " to your clipboard,", NamedTextColor.GRAY))
                .append(Component.newline())
                .append(Component.text("then paste it into chat or a config (Ctrl+V).", NamedTextColor.GRAY))
                .append(Component.newline())
                .append(Component.text("Shift-click to put %phuwmc_glyph_" + name + "% in your chat box:", NamedTextColor.GRAY))
                .append(Component.newline())
                .append(Component.text("that works in FancyNpcs names, holograms and dialogue.", NamedTextColor.GRAY))
                .append(Component.newline())
                .append(Component.text("Font " + g.font().asString() + ", " + codepoints(g.chars()), NamedTextColor.DARK_GRAY))
                .build();
        return Component.text()
                .append(Glyphs.component(name))
                .append(Component.text(" " + code, NamedTextColor.GRAY))
                .hoverEvent(HoverEvent.showText(hover))
                .clickEvent(ClickEvent.copyToClipboard(code))
                .insertion("%phuwmc_glyph_" + name + "%")
                .build();
    }

    private static String codepoints(String s) {
        StringBuilder b = new StringBuilder();
        s.codePoints().forEach(c -> b.append(b.isEmpty() ? "" : " ").append(String.format("U+%04X", c)));
        return b.toString();
    }

    /**
     * Groups: glyphs the ranks use (prefixes and tags in ranks.yml), what PHUWMC adds to the pack
     * (the logo), then every other glyph, families kept together (trophy_gold, trophy_silver...).
     */
    Map<String, List<String>> categories(Set<String> names, String filter) {
        Set<String> rankGlyphs = new TreeSet<>();
        var ranks = plugin.ranks();
        if (ranks != null && ranks.isEnabled() && ranks.registry() != null) {
            for (var r : ranks.registry().all()) {
                collect(r.prefix(), rankGlyphs);
            }
            for (var t : ranks.tags().values()) {
                collect(t.display(), rankGlyphs);
            }
        }
        Map<String, List<String>> out = new LinkedHashMap<>();
        out.put("Ranks and tags", new ArrayList<>());
        out.put("Added by PHUWMC", new ArrayList<>());
        out.put("Icons", new ArrayList<>());
        out.put("PHUWMC Icons", new ArrayList<>());
        for (String name : new TreeMap<String, Boolean>(names.stream().collect(java.util.stream.Collectors.toMap(n -> n, n -> true))).keySet()) {
            if (!filter.isEmpty() && !name.contains(filter)) {
                continue;
            }
            // The icon set of PHUWMC's own interface font (menus, the hotbar HUD) is listed apart from the owner's glyphs.
            Glyphs.Glyph glyph = Glyphs.all().get(name);
            boolean own = glyph != null && glyph.font().equals(com.phuwmc.core.core.ui.Ui.FONT);
            String group = rankGlyphs.contains(name) ? "Ranks and tags" : (name.equals("logo") || name.equals(ResourcePackModule.HUD_LOGO)) ? "Added by PHUWMC"
                    : own ? "PHUWMC Icons" : "Icons";
            out.get(group).add(name);
        }
        return out;
    }

    private static void collect(String text, Set<String> into) {
        if (text == null) {
            return;
        }
        Matcher m = USED.matcher(text);
        while (m.find()) {
            into.add(m.group(1) != null ? m.group(1) : m.group(2));
        }
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? new ArrayList<>(Glyphs.all().keySet()) : List.of();
    }
}
