package com.phuwmc.core.resourcepack;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Glyphs;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * /resourcepack: players re-download the pack; staff reload, resend, inspect it
 * and list its glyphs.
 */
public final class ResourcePackCommand extends CoreCommand {

    public static final String USE = "phuwmc.resourcepack";
    public static final String ADMIN = "phuwmc.resourcepack.admin";

    private final ResourcePackModule packs;

    public ResourcePackCommand(PHUWMCCore plugin, ResourcePackModule packs) {
        super(plugin, "resourcepack", "Download the server resource pack", List.of("pack"), "resourcepack", USE);
        this.packs = packs;
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "" -> {
                Player player = requirePlayer(sender);
                if (player != null) {
                    messages().send(sender, packs.send(player) ? "resourcepack.sent" : "resourcepack.none");
                }
            }
            case "reload" -> {
                if (require(sender, ADMIN)) {
                    messages().send(sender, switch (packs.reload()) {
                        case SUCCESS -> "reload-success";
                        case WARNINGS -> "reload-warnings";
                        case FAILED -> "reload-failed";
                    }, Placeholder.unparsed("what", "resource pack"));
                }
            }
            case "send" -> send(sender, args);
            case "info" -> {
                if (require(sender, ADMIN)) {
                    info(sender);
                }
            }
            case "glyphs" -> {
                if (require(sender, ADMIN)) {
                    glyphs(sender);
                }
            }
            case "check" -> {
                if (require(sender, ADMIN)) {
                    check(sender, args);
                }
            }
            case "combine" -> {
                if (require(sender, ADMIN)) {
                    combine(sender);
                }
            }
            default -> messages().sendList(sender, "resourcepack.help");
        }
    }

    private void send(CommandSender sender, String[] args) {
        if (!require(sender, ADMIN)) {
            return;
        }
        if (args.length != 2) {
            messages().send(sender, "usage", Placeholder.unparsed("usage", "/resourcepack send <player|all>"));
            return;
        }
        if (packs.pack() == null) {
            messages().send(sender, "resourcepack.none");
            return;
        }
        if (args[1].equalsIgnoreCase("all")) {
            plugin.getServer().getOnlinePlayers().forEach(packs::send);
            messages().send(sender, "resourcepack.sent-all");
            return;
        }
        Player target = plugin.getServer().getPlayerExact(args[1]);
        if (target == null) {
            messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[1]));
            return;
        }
        packs.send(target);
        messages().send(sender, "resourcepack.sent-other", Placeholder.unparsed("player", target.getName()));
    }

    private void info(CommandSender sender) {
        PackFile pack = packs.pack();
        ResourcePackModule.Settings s = packs.settings();
        String url = packs.urlFor(sender instanceof Player p ? p : null);
        messages().sendList(sender, "resourcepack.info",
                Placeholder.unparsed("file", "plugins/PHUWMC/resourcepack/" + PackFile.NAME),
                Placeholder.unparsed("status", pack == null ? "no pack file found" : "loaded"),
                Placeholder.unparsed("size", pack == null ? "-" : (pack.bytes().length / 1024) + " KB"),
                Placeholder.unparsed("sha1", pack == null ? "-" : pack.sha1()),
                Placeholder.unparsed("glyphs", String.valueOf(Glyphs.names().size())),
                Placeholder.unparsed("hosting", packs.mode() + (s.mode().equals("auto") ? " (auto)" : "") + (packs.mode().equals("self-host")
                        ? (packs.isServing() ? " (port " + s.port() + ", running)" : " (NOT running, see console)") : "")),
                Placeholder.unparsed("url", url == null ? "-" : url),
                Placeholder.unparsed("required", String.valueOf(s.required())));
    }

    /**
     * /resourcepack check [player]: the pack's check results, the exact link and checksum players
     * get, and a real download of that link compared with the checksum.
     */
    private void check(CommandSender sender, String[] args) {
        Player who = sender instanceof Player p ? p : null;
        if (args.length >= 2) {
            who = plugin.getServer().getPlayerExact(args[1]);
            if (who == null) {
                messages().send(sender, "player-not-online", Placeholder.unparsed("input", args[1]));
                return;
            }
        }
        ResourcePackModule.Settings s = packs.settings();
        ResourcePackModule.Status st = packs.status();
        PackFile pack = packs.pack();
        List<String> out = new ArrayList<>();
        out.add("<gold>Resource pack check</gold>");
        out.add("<gray>File:</gray> resourcepack/" + PackFile.NAME + " <dark_gray>-</dark_gray> " + esc(st.local())
                + (st.localSha1() == null ? "" : " <dark_gray>(SHA-1 " + st.localSha1() + ")</dark_gray>"));
        out.add("<gray>This server's pack format:</gray> " + (packs.serverFormat() == null ? "unknown" : packs.serverFormat())
                + (pack == null ? "" : " <gray>| pack says:</gray> " + esc(pack.check().formats())));
        if (pack == null) {
            out.add("<red>" + (packs.mode().equals("external") ? "PHUWMC couldn't read the pack your host sends:" : "No pack is being sent.")
                    + (st.error() == null ? "" : " " + esc(st.error())) + "</red>");
        } else {
            out.add("<gray>Glyphs:</gray> " + pack.glyphs().size() + " <dark_gray>(from " + esc(pack.check().glyphSource()) + ")</dark_gray>");
            out.add("<gray>Sent by:</gray> " + esc(st.source()));
        }
        long errors = st.problems().stream().filter(p -> p.level() == PackCheck.Level.ERROR).count();
        out.add(st.problems().isEmpty() ? "<green>Pack check: no problems.</green>"
                : "<yellow>Pack check: " + errors + " error(s), " + (st.problems().size() - errors) + " warning(s):</yellow>");
        for (PackCheck.Problem p : st.problems()) {
            out.add((p.level() == PackCheck.Level.ERROR ? " <red>• " : " <yellow>• ") + esc(p.message()));
        }
        String logoWhy = packs.logoProblem();
        out.add(logoWhy == null
                ? "<gray>Logo:</gray> " + esc(packs.logoSource()) + " <dark_gray>→</dark_gray> <green>in the pack</green> <gray>as %logo% and %logo_hud%</gray>"
                : "<gray>Logo:</gray> <red>%logo% is empty:</red> " + esc(logoWhy));
        PackFile faces = packs.extrasPack();
        if (faces != null) {
            out.add(packs.extrasCovered()
                    ? "<gray>Faces (locator heads):</gray> <green>in your host's pack (/resourcepack combine): " + packs.facesCoverage()[0] + " face(s)</green>"
                            + (packs.facesCoverage()[1] > 0 ? " <yellow>" + packs.facesCoverage()[1] + " newer face(s) show after another /resourcepack combine and upload</yellow>" : "")
                    : "<gray>Faces pack (locator heads):</gray> sent as well, SHA-1 " + faces.sha1() + " <dark_gray>" + esc(String.valueOf(packs.extrasUrl(who))));
        }
        String bm = packs.betterModelLine();
        if (bm != null) {
            out.add((bm.contains(" file(s) from ") ? "<gray>" : "<yellow>") + esc(bm) + (bm.contains(" file(s) from ") ? "</gray>" : "</yellow>"));
        }
        String vanilla = packs.vanillaPackUrl();
        boolean external = packs.mode().equals("external");
        if (external) {
            out.add("<gray>Your host sends the pack;</gray> PHUWMC reads it from " + esc(String.valueOf(packs.externalUrl())));
        } else if (vanilla != null) {
            out.add("<yellow>server.properties also sends a pack (" + esc(vanilla) + "), without the logo. Clear resource-pack= there.</yellow>");
        }
        if (who != null) {
            String answer = packs.answerOf(who);
            out.add("<gray>" + esc(who.getName()) + "'s game:</gray> " + (answer == null ? (external
                    ? "<gray>can't be seen from here (your host sends the pack itself). If the logo shows in the tab list, it loaded.</gray>"
                    : "<yellow>hasn't answered PHUWMC's pack yet (not sent, or still downloading)</yellow>")
                    : answer.equals("SUCCESSFULLY_LOADED") ? "<green>loaded PHUWMC's pack, so it has the logo</green>"
                    : "<red>" + esc(answer) + ": it doesn't have PHUWMC's pack, so no logo</red>"));
        }
        String url = packs.urlFor(who);
        if (pack != null) {
            out.add("<gray>" + (who == null ? "Players are" : esc(who.getName()) + " is") + " sent:</gray> " + esc(url == null ? "nothing (see above)" : url));
            out.add("<gray>with SHA-1</gray> " + pack.sha1() + (s.required() ? " <dark_gray>(required)</dark_gray>" : ""));
        }
        out.forEach(line -> sender.sendMessage(com.phuwmc.core.core.Text.parse(line)));
        if (pack == null) {
            return;
        }
        // Real downloads, off the main thread; the answers come back as they finish.
        // {label, url, expected SHA-1}
        List<String[]> tests = new ArrayList<>();
        if (packs.isServing() && packs.mode().equals("self-host")) {
            tests.add(new String[]{"The pack web server on this machine", "http://127.0.0.1:" + packs.servingPort() + PackServer.path(pack), pack.sha1()});
        }
        if (url != null) {
            tests.add(new String[]{"The link players get", url, pack.sha1()});
        }
        String facesUrl = faces == null || packs.extrasCovered() ? null : packs.extrasUrl(who);
        if (faces != null && packs.isServing() && !packs.extrasCovered()) {
            tests.add(new String[]{"Faces pack from the web server on this machine (port " + packs.servingPort() + ")",
                    "http://127.0.0.1:" + packs.servingPort() + PackServer.path(faces, ResourcePackModule.EXTRAS_NAME), faces.sha1()});
        }
        if (facesUrl != null) {
            tests.add(new String[]{"Faces pack from its public link", facesUrl, faces.sha1()});
        }
        for (String[] t : tests) {
            String expected = t[2];
            ResourcePackModule.fetch(t[1]).whenComplete((bytes, err) -> plugin.getServer().getScheduler().runTask(plugin, () -> {
                String line;
                if (err != null) {
                    Throwable cause = err.getCause() != null ? err.getCause() : err;
                    line = "<red>✘ " + esc(t[0]) + ": download failed (" + esc(reason(cause)) + ")."
                            + (t[1].startsWith("http://127.0.0.1") ? "" : " <gray>Some hosts can't reach their own public address even when players can,"
                            + " so also try it from your own computer: open the link in a browser.</gray>") + "</red>";
                    if (t[0].startsWith("Faces pack from its public link")) {
                        probe(sender, t[1]);
                    }
                } else {
                    String got = PackFile.sha1(bytes);
                    line = got.equals(expected) ? "<green>✔ " + esc(t[0]) + ": downloaded " + Math.max(1, bytes.length / 1024)
                            + " KB, SHA-1 matches.</green>"
                            : "<red>✘ " + esc(t[0]) + ": downloaded a different file (SHA-1 " + got + "). Players' games will reject it."
                            + " Run /resourcepack reload after changing the pack.</red>";
                }
                var msg = com.phuwmc.core.core.Text.parse(line);
                sender.sendMessage(msg);
                if (!(sender instanceof Player)) {
                    // The console (and RCON, whose reply is already sent) also get it in the log.
                    plugin.getLogger().info("[resource pack check] "
                            + net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(msg));
                }
            }));
        }
    }

    /**
     * When the faces pack's public link fails: connects to that address and port and listens for
     * a moment, to tell "nothing answers" from "a different program answers" (a Minehut TCP port
     * that forwards to NuVotifier greets with "VOTIFIER 2 ...", not a web page).
     */
    private void probe(CommandSender sender, String url) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^http://([^/:]+):(\\d+)/").matcher(url);
        if (!m.find()) {
            return;
        }
        String host = m.group(1);
        int port = Integer.parseInt(m.group(2));
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            String verdict;
            try (java.net.Socket socket = new java.net.Socket()) {
                socket.connect(new java.net.InetSocketAddress(host, port), 4000);
                socket.setSoTimeout(1500);
                byte[] buf = new byte[64];
                int n;
                try {
                    n = socket.getInputStream().read(buf);
                } catch (java.net.SocketTimeoutException e) {
                    n = 0;
                }
                String greeting = n > 0 ? new String(buf, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1).trim() : "";
                if (greeting.startsWith("VOTIFIER")) {
                    verdict = "<red>" + esc(host + ":" + port) + " goes to NuVotifier (the vote listener), not to PHUWMC's pack web server."
                            + " That port can only do one job: give the faces pack its own port that forwards to " + packs.servingPort()
                            + ", or use /resourcepack combine.</red>";
                } else if (!greeting.isEmpty()) {
                    verdict = "<red>" + esc(host + ":" + port) + " answers, but with something else (\"" + esc(greeting.replaceAll("[^ -~]", "?"))
                            + "\"), not PHUWMC's pack web server. Check which internal port it forwards to: it must be " + packs.servingPort() + ".</red>";
                } else {
                    verdict = "<yellow>" + esc(host + ":" + port) + " accepts connections but the download still failed. Check that it forwards to port "
                            + packs.servingPort() + " on this server.</yellow>";
                }
            } catch (java.io.IOException e) {
                verdict = "<red>Nothing answers at " + esc(host + ":" + port) + " (" + esc(reason(e))
                        + "). Check the address in hosting.public-address and that the port forwards to " + packs.servingPort()
                        + ". Without a working port, /resourcepack combine makes one pack to upload to your host instead.</red>";
            }
            String line = verdict;
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                var msg = com.phuwmc.core.core.Text.parse(line);
                sender.sendMessage(msg);
                if (!(sender instanceof Player)) {
                    plugin.getLogger().info("[resource pack check] "
                            + net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(msg));
                }
            });
        });
    }

    /**
     * /resourcepack combine: one zip with the main pack and everyone's locator faces, to upload to
     * your host's resource pack page when the faces pack can't be downloaded on its own.
     */
    private void combine(CommandSender sender) {
        try {
            ResourcePackModule.Combined c = packs.exportCombined();
            sender.sendMessage(com.phuwmc.core.core.Text.parse("<green>Made " + esc(c.path()) + "</green> <gray>(" + Math.max(1, c.bytes() / 1024)
                    + " KB: your pack plus " + c.faces() + " player face(s)).</gray>"));
            sender.sendMessage(com.phuwmc.core.core.Text.parse("<gray>Download it from your server files and upload it on your host's resource pack page"
                    + " (Minehut: Resource Packs) in place of the current pack. Faces of players who join later are added the next time you run"
                    + " /resourcepack combine and upload again. While a port to the faces pack works, you don't need this.</gray>"));
        } catch (Exception e) {
            sender.sendMessage(com.phuwmc.core.core.Text.parse("<red>Could not make the combined pack: " + esc(String.valueOf(e.getMessage())) + "</red>"));
        }
    }

    /** A failure in words ("connection refused"), not a Java class name. */
    private static String reason(Throwable t) {
        if (t instanceof java.net.ConnectException) {
            return "connection refused or timed out";
        }
        if (t instanceof java.net.UnknownHostException) {
            return "unknown address " + t.getMessage();
        }
        if (t instanceof java.net.http.HttpTimeoutException || t instanceof java.net.SocketTimeoutException) {
            return "timed out";
        }
        String m = t.getMessage();
        return m == null || m.isBlank() ? t.getClass().getSimpleName().replace("Exception", " error") : m;
    }

    private static String esc(String s) {
        return com.phuwmc.core.core.Text.escape(s == null ? "-" : s);
    }

    /** Lists every glyph with a preview; click one to put its tag in the chat box. */
    private void glyphs(CommandSender sender) {
        if (Glyphs.names().isEmpty()) {
            messages().send(sender, "resourcepack.no-glyphs");
            return;
        }
        messages().send(sender, "resourcepack.glyphs-header",
                Placeholder.unparsed("count", String.valueOf(Glyphs.names().size())));
        Component line = Component.empty();
        for (String name : new TreeSet<>(Glyphs.names())) {
            line = line.append(Component.text(" "))
                    .append(Glyphs.component(name))
                    .append(Component.text(" " + name, NamedTextColor.GRAY)
                            .hoverEvent(HoverEvent.showText(Component.text("Click to type <glyph:" + name + ">")))
                            .clickEvent(ClickEvent.suggestCommand("<glyph:" + name + ">")));
        }
        sender.sendMessage(line);
    }

    @Override
    protected List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("help"));
            if (sender.hasPermission(ADMIN)) {
                options.addAll(List.of("reload", "send", "info", "glyphs", "check", "combine"));
            }
            return options;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("check") && sender.hasPermission(ADMIN)) {
            return visiblePlayers(sender);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("send") && sender.hasPermission(ADMIN)) {
            List<String> options = new ArrayList<>(visiblePlayers(sender));
            options.add("all");
            return options;
        }
        return List.of();
    }
}
