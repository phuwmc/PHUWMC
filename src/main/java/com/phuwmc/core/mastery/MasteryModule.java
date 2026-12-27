package com.phuwmc.core.mastery;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.CoreCommand;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import com.phuwmc.core.cosmetics.CosmeticsSettings;
import com.phuwmc.core.cosmetics.Made;
import com.phuwmc.core.minigames.framework.GameInfo;
import com.phuwmc.core.minigames.framework.Results;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Game Mastery (mastery.yml, /mastery): levels for each game, worked out from how often a player has played and won it.
 * Nothing of it is saved but who has a tag, which is a cosmetic like any other; its colour follows the level.
 */
public final class MasteryModule extends Module implements Listener {

    static final String USE = "phuwmc.mastery";
    /** The keys of the tags start with this: "mastery-sumo". */
    static final String TAG = "mastery-";

    /** How often a player has played and won one game. */
    record Played(int played, int won) {
    }

    private final ConfigFile file;
    private volatile MasterySettings settings;
    private final Map<UUID, Map<String, Played>> known = new ConcurrentHashMap<>();

    public MasteryModule(PHUWMCCore plugin) {
        super(plugin, "mastery");
        this.file = new ConfigFile(plugin, "mastery.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        if (!plugin.database().isOpen()) {
            plugin.getLogger().severe("Game Mastery needs the database, which isn't available (" + plugin.databaseProblem() + "). The mastery module is OFF.");
            return ReloadResult.FAILED;
        }
        ConfigFile.Loaded<MasterySettings> loaded = file.load(MasterySettings::from);
        settings = loaded.value() != null ? loaded.value() : file.loadBundled(MasterySettings::from);
        listen(this);
        plugin.placeholders().register("mastered", p -> String.valueOf(p == null ? 0 : mastered(p.getUniqueId())));
        plugin.placeholders().register("mastery_games", p -> String.valueOf(games().size()));
        addTags();
        // A little after the start, when the cosmetics are loaded: the players who are on already (a reload).
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (isEnabled()) {
                plugin.getServer().getOnlinePlayers().forEach(this::look);
            }
        }, 60L);
        return loaded.result();
    }

    @Override
    protected ReloadResult onReload() {
        ConfigFile.Loaded<MasterySettings> loaded = file.load(MasterySettings::from);
        if (loaded.value() == null) {
            return ReloadResult.FAILED;
        }
        settings = loaded.value();
        addTags();
        plugin.getServer().getOnlinePlayers().forEach(this::look);
        return loaded.result();
    }

    @Override
    protected void onDisable() {
        plugin.placeholders().unregister("mastered");
        plugin.placeholders().unregister("mastery_games");
        known.clear();
        settings = null;
        addTags();
    }

    private void addTags() {
        if (plugin.cosmetics() != null) {
            plugin.cosmetics().addMade();
        }
    }

    // ---- The games and their tags -----------------------------------------------------------------

    /** Every game of minigames.yml that is on and in this build, by id. */
    private Map<String, GameInfo> games() {
        Map<String, GameInfo> out = new LinkedHashMap<>();
        var minigames = plugin.minigames();
        if (minigames != null && minigames.isEnabled() && minigames.settings() != null) {
            minigames.settings().games().forEach((id, info) -> {
                if (info.enabled() && minigames.registry().get(id) != null) {
                    out.put(id, info);
                }
            });
        }
        return out;
    }

    private static String name(GameInfo info) {
        return Text.plain(Text.parse(info.name()));
    }

    /** A tag for each game, for the cosmetics: only given, never sold. How one looks depends on the player: {@link #part}. */
    public List<Made> tags() {
        var minigames = plugin.minigames();
        if (settings == null || minigames == null || minigames.settings() == null) {
            return List.of();
        }
        List<Made> out = new ArrayList<>();
        minigames.settings().games().forEach((id, info) -> out.add(new Made("tag", TAG + id, name(info), info.material(), 0, "gift", List.of("For your level in " + name(info) + "."), null, null,
                name(info), List.of("#FFFFFF"), false, "both")));
        return out;
    }

    /** A player's tag for a game, in the colour of their level; null while they have none (or are not known yet). Any thread. */
    public com.phuwmc.core.core.Pictures.Part part(UUID id, String game) {
        MasterySettings s = settings;
        Map<String, Played> all = known.get(id);
        var minigames = plugin.minigames();
        GameInfo info = minigames == null || minigames.settings() == null ? null : minigames.settings().games().get(game);
        if (s == null || all == null || info == null) {
            return null;
        }
        int level = s.level(points(all.get(game)));
        String tier = s.tier(level);
        if (tier == null) {
            return null;
        }
        String colour = MasterySettings.TIERS.get(tier), words = "<" + colour + ">" + Text.escape(s.tag(game, name(info), level)) + "</" + colour + ">";
        return new com.phuwmc.core.core.Pictures.Part(com.phuwmc.core.core.Pictures.mastery(game, tier), words, words + "<newline><gray>Level " + level + " of " + s.top() + " in " + Text.escape(name(info)));
    }

    /**
     * How far a player is in one game, for the tag collection. look: their tag, or the first one there is. points and need
     * count towards next, the tag that comes after; need 0: there is none.
     */
    public record Progress(String game, String name, String look, int level, int top, int points, int need, String next) {
    }

    /** Every game that can be played, for a player who is online. */
    public List<Progress> progress(UUID id) {
        MasterySettings s = settings;
        List<Progress> out = new ArrayList<>();
        if (s == null) {
            return out;
        }
        Map<String, Played> all = known.getOrDefault(id, Map.of());
        for (GameInfo info : games().values()) {
            int points = points(all.get(info.id())), level = s.level(points), next = level + 1;
            while (next <= s.top() && (s.tier(next) == null || s.tier(next).equals(s.tier(level)))) {
                next++;
            }
            boolean more = next <= s.top();
            out.add(new Progress(info.id(), name(info), sample(s, info, s.tier(level) != null || !more ? level : next), level, s.top(), points, more ? s.levels().get(next - 1) : 0, more ? sample(s, info, next) : ""));
        }
        return out;
    }

    private static String sample(MasterySettings s, GameInfo info, int level) {
        String tier = s.tier(level);
        if (tier == null) {
            return "";
        }
        String colour = MasterySettings.TIERS.get(tier), words = "<" + colour + ">" + Text.escape(s.tag(info.id(), name(info), level)) + "</" + colour + ">";
        return com.phuwmc.core.core.Pictures.row(List.of(new com.phuwmc.core.core.Pictures.Part(com.phuwmc.core.core.Pictures.mastery(info.id(), tier), words, words)), false);
    }

    // ---- What players have done ---------------------------------------------------------------------

    private static Map<String, Played> read(Connection c, UUID id) throws SQLException {
        Map<String, Played> out = new HashMap<>();
        try (PreparedStatement st = c.prepareStatement("SELECT game, played, wins FROM minigame_stats WHERE uuid = ?")) {
            st.setString(1, id.toString());
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    out.put(rs.getString(1), new Played(rs.getInt(2), rs.getInt(3)));
                }
            }
        }
        return out;
    }

    private int points(Played r) {
        return r == null ? 0 : settings.points(r.played(), r.won());
    }

    private int mastered(UUID id) {
        MasterySettings s = settings;
        Map<String, Played> all = known.get(id);
        return s == null || all == null ? 0 : (int) games().keySet().stream().filter(g -> s.level(points(all.get(g))) >= s.top()).count();
    }

    /** Reads a player's numbers and gives the tags they have earned and not got yet. then runs with the numbers, on the server thread. */
    private void check(UUID id, java.util.function.BiConsumer<Map<String, Played>, List<String>> then) {
        MasterySettings s = settings;
        List<String> ids = List.copyOf(games().keySet());
        if (s == null) {
            return;
        }
        plugin.database().transaction(c -> {
            Map<String, Played> all = read(c, id);
            List<String> fresh = new ArrayList<>();
            for (String game : ids) {
                Played r = all.get(game);
                if (r != null && s.tier(s.level(s.points(r.played(), r.won()))) != null && RewardFlags.claim(c, id, flag(game))) {
                    fresh.add(game);
                }
            }
            return new Object[]{all, fresh};
        }).whenComplete((r, e) -> plugin.sync(() -> {
            if (e != null) {
                plugin.getLogger().warning("[Mastery] Could not read the games of " + id + ": " + e.getMessage());
                return;
            }
            if (!isEnabled()) {
                return;
            }
            @SuppressWarnings("unchecked") Map<String, Played> all = (Map<String, Played>) r[0];
            @SuppressWarnings("unchecked") List<String> fresh = (List<String>) r[1];
            if (plugin.getServer().getPlayer(id) != null) {
                known.put(id, all);
                fresh.forEach(game -> own(id, game));
            }
            then.accept(all, fresh);
        }));
    }

    private static CosmeticsSettings.Cosmetic cosmetic(String game) {
        return new CosmeticsSettings.Cosmetic(CosmeticsSettings.Kind.TAG, TAG + game, game, Material.PAPER, null, 1, List.of());
    }

    private static String flag(String game) {
        return com.phuwmc.core.cosmetics.CosmeticsModule.ownedFlag(cosmetic(game));
    }

    private void own(UUID id, String game) {
        if (plugin.cosmetics() != null) {
            plugin.cosmetics().markOwned(id, cosmetic(game));
        }
    }

    /** Someone came online: tags they earned before (or while the other server was busy) are given now. */
    private void look(Player p) {
        check(p.getUniqueId(), (all, fresh) -> {
            if (fresh.isEmpty() || !p.isOnline()) {
                return;
            }
            Map<String, GameInfo> games = games();
            if (fresh.size() > 3) {
                plugin.messages().send(p, "mastery.tags", Placeholder.unparsed("count", String.valueOf(fresh.size())));
                return;
            }
            fresh.forEach(game -> plugin.messages().send(p, "mastery.tag", Placeholder.unparsed("tag", settings.tag(game, name(games.get(game)), settings.level(points(all.get(game)))))));
        });
    }

    /** A game is over and its statistics are saved. */
    public void finished(Results.MatchResult result) {
        GameInfo info = isEnabled() ? games().get(result.game()) : null;
        if (info == null) {
            return;
        }
        for (Results.PlayerResult r : result.players()) {
            check(r.id(), (all, fresh) -> {
                MasterySettings s = settings;
                Played now = all.getOrDefault(result.game(), new Played(0, 0));
                int points = points(now), before = s.level(points(new Played(now.played() - 1, now.won() - (r.won() ? 1 : 0)))), level = s.level(points);
                Player p = plugin.getServer().getPlayer(r.id());
                if (p == null || level <= before) {
                    return;
                }
                String tag = s.tag(info.id(), name(info), level);
                boolean top = level >= s.top();
                TagResolver[] with = {Placeholder.parsed("game", info.name()), Placeholder.unparsed("level", String.valueOf(level)), Placeholder.unparsed("top", String.valueOf(s.top())),
                        Placeholder.unparsed("left", top ? "0" : String.valueOf(s.levels().get(level) - points)), Placeholder.unparsed("tag", tag), Placeholder.unparsed("player", p.getName())};
                plugin.messages().send(p, top ? "mastery.mastered" : "mastery.level", with);
                if (!top && !tag.isEmpty() && !java.util.Objects.equals(s.tier(level), s.tier(before))) {
                    plugin.messages().send(p, "mastery.tag", with);
                }
                p.playSound(p.getLocation(), top ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.2f);
                if (top && s.tellEveryone()) {
                    for (Player other : plugin.getServer().getOnlinePlayers()) {
                        if (other != p) {
                            plugin.messages().send(other, "mastery.mastered-by", with);
                        }
                    }
                }
                plugin.refreshNametag(p);
            });
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        // After the join messages, and once their cosmetics have been read.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && isEnabled()) {
                look(p);
            }
        }, 100L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        known.remove(event.getPlayer().getUniqueId());
    }

    // ---- The menu ---------------------------------------------------------------------------------

    /** The inside of a six-row menu: four rows of seven. */
    private static final int[] INSIDE = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

    public void open(Player p) {
        check(p.getUniqueId(), (all, fresh) -> {
            if (p.isOnline()) {
                show(p, all);
            }
        });
    }

    private void show(Player p, Map<String, Played> all) {
        MasterySettings s = settings;
        Map<String, GameInfo> games = games();
        Menu menu = new Menu(p, 6, Text.parse("<primary>Game Mastery"));
        menu.set(4, Items.item(Material.NETHER_STAR, "<primary><bold>" + mastered(p.getUniqueId()) + " of " + games.size() + " mastered", List.of(
                "<gray>Play a game: <white>+" + s.play() + "<gray>. Win it: <white>+" + s.win() + "<gray> more.", "<gray>Every game has a tag, and its colour", "<gray>goes up with your level."), TagResolver.empty()), (who, click) -> { });
        int i = 0;
        for (GameInfo info : games.values()) {
            if (i >= INSIDE.length) {
                break;
            }
            Played r = all.getOrDefault(info.id(), new Played(0, 0));
            int points = s.points(r.played(), r.won()), level = s.level(points);
            boolean top = level >= s.top();
            int from = level == 0 ? 0 : s.levels().get(level - 1), to = top ? points : s.levels().get(level);
            List<String> lore = new ArrayList<>();
            lore.add("<gray>Level <white>" + level + "<gray> of " + s.top());
            lore.add(top ? "<gold>★ Mastered" : bar(points - from, to - from) + " <white>" + points + "<gray>/" + to);
            lore.add("");
            lore.add("<gray>Played <white>" + r.played() + "</white>  Won <white>" + r.won());
            lore.add("");
            var mine = part(p.getUniqueId(), info.id());
            if (mine != null) {
                lore.add("<gray>Your tag: " + com.phuwmc.core.core.Pictures.row(List.of(mine), false));
            }
            int next = level + 1;
            while (next < s.top() && (s.tier(next) == null || s.tier(next).equals(s.tier(level)))) {
                next++;
            }
            if (!top && s.tier(next) != null) {
                lore.add("<gray>At level " + next + ": <" + MasterySettings.TIERS.get(s.tier(next)) + ">" + Text.escape(s.tag(info.id(), name(info), next)));
            }
            if (mine != null) {
                lore.add("<highlight>» Click to choose your tags");
            }
            ItemStack item = Items.item(Items.material(info.material(), Material.BOW), info.name(), lore, TagResolver.empty());
            item.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, top);
            menu.set(INSIDE[i++], item, (who, click) -> {
                if (mine != null) {
                    who.performCommand("tags");
                }
            });
        }
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        menu.open(p);
    }

    static String bar(int have, int need) {
        int full = need <= 0 ? 10 : Math.max(0, Math.min(10, have * 10 / need));
        return "<green>" + "■".repeat(full) + "<dark_gray>" + "■".repeat(10 - full);
    }

    public static List<CoreCommand> commands(PHUWMCCore plugin, MasteryModule module) {
        return List.of(new CoreCommand(plugin, "mastery", "Your level in every game", List.of("masteries"), "mastery", USE) {
            @Override
            protected void run(CommandSender sender, String[] args) {
                Player p = requirePlayer(sender);
                if (p != null) {
                    module.open(p);
                }
            }
        });
    }
}
