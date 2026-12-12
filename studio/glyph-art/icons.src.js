/* PHUWMC Icons - source art (the original artwork of every icon in the set).

   Each icon is drawn FLAT on a 14x14 grid: one letter per colour region, "." = empty.
   build.js adds the shading (light from the top left) and the dark outline, which is why
   the finished texture is 16x16. See README.md for the full rules.

     I(id, name, category, sub, tags, colours, rows)
       colours  {letter: "ramp"}   ramps are the Glyph Library's (gold, red, blue, ...),
                "ramp-" darker, "ramp+" lighter, "ramp@b" = flat detail inside region b
       fixed    w white, k ink, x dark grey: small details drawn on top, never shaded
       CAPITAL  a region letter in capitals forces the highlight tone on that pixel

     P(id, name, category, sub, tags, palette, rows)   finished pixel art (the minigame icons)
       palette  {letter: "#rrggbb"}   every pixel is used exactly as drawn: no shading is added,
                and the outline is one colour (P_OUTLINE), not a shade of the shape */
"use strict";
const C = { SOC: "Player & Social", ECO: "Economy & Rewards", PRO: "Progression", NAV: "Server & Navigation", GAME: "Gameplay", SEAS: "Seasonal & Special", UI: "Interface" };
const categories = [
  { id: C.SOC, subs: ["Players", "Groups"] },
  { id: C.ECO, subs: ["Coins", "Rewards", "Shop"] },
  { id: C.PRO, subs: ["Levels", "Goals"] },
  { id: C.NAV, subs: ["Places", "Server"] },
  { id: C.GAME, subs: ["Combat", "Resources", "Activities", "Minigames"] },
  { id: C.SEAS, subs: ["Holidays", "Events"] },
  { id: C.UI, subs: ["Controls", "Status"] },
];
const icons = [];
function I(id, name, category, sub, tags, colors, rows) { icons.push({ id: "icon_" + id, name, category, sub, tags, colors, rows }); }
/** The outline of finished pixel art: the yellow line around the minigame icons. */
const P_OUTLINE = "#ffe25a";
function P(id, name, category, sub, tags, palette, rows) { icons.push({ id: "icon_" + id, name, category, sub, tags, pixels: true, palette, outline: P_OUTLINE, rows }); }
const flip = (rows) => rows.map((r) => r.split("").reverse().join(""));
const E14 = "..............";

/* ================= Player & Social ================= */
const BUST = ["....hhhhhh....", "...hhhhhhhh...", "...hhssssss...", "...ssksskss...", "...ssssssss...", "....ssssss....", ".....ssss.....", "...bbbssbbb...", "..bbbbbbbbbb..", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb."];
I("profile", "Player profile", C.SOC, "Players", ["player", "profile", "account", "me"], { h: "brown", s: "skin", b: "brand" }, BUST);
I("friends", "Friends", C.SOC, "Groups", ["friends", "social", "two players"], { h: "brown", g: "yellow", s: "skin", b: "blue", c: "green" },
  [E14, "..hhh....ggg..", ".hhhhh..ggggg.", ".sssss..sssss.", ".sksks..sksks.", ".sssss..sssss.", "..sss....sss..", ".bbbbb..ccccc.", "bbbbbbbccccccc", "bbbbbbbccccccc", "bbbbbbbccccccc", "bbbbbbbccccccc", "bbbbbbbccccccc", E14]);
I("team", "Team", C.SOC, "Groups", ["team", "banner", "flag", "clan", "guild"], { g: "gold", p: "brown", a: "brand" },
  [".gg...........", ".ppaaaaaaaaaa.", ".ppaaaaaaaaaa.", ".ppaaawwaaaa..", ".ppaawwwwaa...", ".ppaaawwaaaa..", ".ppaaaaaaaaaa.", ".ppaaaaaaaaaa.", ".pp...........", ".pp...........", ".pp...........", ".pp...........", ".pp...........", ".pp..........."]);
I("party", "Party", C.SOC, "Groups", ["party", "balloons", "group", "celebrate"], { a: "red", b: "blue" },
  ["..aaaa........", ".aaaaaa..bbbb.", ".aAaaaa.bbbbbb", ".aaaaaa.bBbbbb", ".aaaaaa.bbbbbb", "..aaaa..bbbbbb", "...aa....bbbb.", "...x......bb..", "....x.....x...", "....x....x....", ".....x..x.....", "......xx......", "......xx......", "......xx......"]);
I("player_settings", "Player settings", C.SOC, "Players", ["settings", "preferences", "options", "player"], { h: "brown", s: "skin", b: "blue", g: "silver" },
  ["..hhhh........", ".hhhhhh.......", ".hhssss.......", ".skssks.......", ".ssssss.......", "..ssss........", ".bbssbb.......", "bbbbbbg.ggg.g.", "bbbbbb.ggggg..", "bbbbbbggg.ggg.", "bbbbbbgg...gg.", "bbbbbbggg.ggg.", "bbbbbb.ggggg..", "bbbbbbg.ggg.g."]);
I("online", "Online players", C.SOC, "Players", ["online", "status", "players", "count"], { h: "dark", s: "skin", b: "cyan", g: "green" },
  ["....hhhhhh....", "...hhhhhhhh...", "...hhssssss...", "...ssksskss...", "...ssssssss...", "....ssssss....", ".....ssss.....", "...bbbssbbb...", "..bbbbbbbbbb..", ".bbbbbbb..ggg.", ".bbbbbbb.ggggg", ".bbbbbbb.ggggg", ".bbbbbbb.ggggg", ".bbbbbbb..ggg."]);
I("stats", "Player statistics", C.SOC, "Players", ["stats", "statistics", "chart", "graph", "bars"], { a: "blue", b: "green", c: "gold", d: "stone" },
  [E14, "..........ccc.", "..........ccc.", "..........ccc.", "......bbb.ccc.", "......bbb.ccc.", "......bbb.ccc.", "..aaa.bbb.ccc.", "..aaa.bbb.ccc.", "..aaa.bbb.ccc.", "..aaa.bbb.ccc.", "..aaa.bbb.ccc.", "dddddddddddddd", E14]);
I("chat", "Chat", C.SOC, "Groups", ["chat", "message", "talk", "speech"], { b: "cyan" },
  [E14, "..bbbbbbbbbb..", ".bbbbbbbbbbbb.", "bbbbbbbbbbbbbb", "bbbbbbbbbbbbbb", "bbwwbbwwbbwwbb", "bbwwbbwwbbwwbb", "bbbbbbbbbbbbbb", "bbbbbbbbbbbbbb", ".bbbbbbbbbbbb.", "..bbbbbbbbbb..", "...bbb........", "..bb..........", E14]);
I("mail", "Mail", C.SOC, "Groups", ["mail", "message", "letter", "inbox", "msg"], { e: "bone" },
  [E14, E14, "eeeeeeeeeeeeee", "exeeeeeeeeeexe", "eexeeeeeeeexee", "eeexeeeeeexeee", "eeeexeeeexeeee", "eeeeexxxxeeeee", "eeeeeeeeeeeeee", "eeeeeeeeeeeeee", "eeeeeeeeeeeeee", "eeeeeeeeeeeeee", E14, E14]);

/* ================= Economy & Rewards ================= */
const COIN = ["....aaaaaa....", "..aaaaaaaaaa..", ".aaabbbbbbaaa.", ".aabbbbbbbbaa.", "aabbbcccbbbbaa", "aabbbcbbcbbbaa", "aabbbcbbcbbbaa", "aabbbcccbbbbaa", "aabbbcbbbbbbaa", "aabbbcbbbbbbaa", ".aabbbbbbbbaa.", ".aaabbbbbbaaa.", "..aaaaaaaaaa..", "....aaaaaa...."];
I("coin_gold", "Gold coin", C.ECO, "Coins", ["coin", "coins", "money", "gold", "balance"], { a: "gold", b: "gold", c: "gold-@b" }, COIN);
I("coin_silver", "Silver coin", C.ECO, "Coins", ["coin", "coins", "money", "silver"], { a: "silver", b: "silver", c: "silver-@b" }, COIN);
I("currency", "Currency", C.ECO, "Coins", ["money", "cash", "banknote", "currency", "pay"], { a: "green-", b: "green", c: "leaf+" },
  [E14, E14, E14, "aaaaaaaaaaaaaa", "abbbbbbbbbbbba", "abbbbccccbbbba", "abcbccccccbcba", "abcbccccccbcba", "abbbbccccbbbba", "abbbbbbbbbbbba", "aaaaaaaaaaaaaa", E14, E14, E14]);
I("chest", "Treasure chest", C.ECO, "Rewards", ["chest", "treasure", "loot", "crate"], { a: "brown", g: "gold" },
  [E14, "..aaaaaaaaaa..", ".agaaaaaaaaga.", ".agaaaaaaaaga.", ".agaaaaaaaaga.", ".gggggggggggg.", ".agaaggggaaga.", ".agaagkkgaaga.", ".agaaggggaaga.", ".agaaaaaaaaga.", ".agaaaaaaaaga.", ".agaaaaaaaaga.", ".aaaaaaaaaaaa.", E14]);
I("shop", "Shop", C.ECO, "Shop", ["shop", "store", "market", "buy", "stall"], { r: "red", e: "bone", p: "paper", d: "brown", c: "cyan", s: "stone" },
  [E14, "..rreerreerr..", ".rrreerreerrr.", "rrrreerreerrrr", "rrrreerreerrrr", ".pppppppppppp.", ".pdddppcccccp.", ".pdddppcccccp.", ".pdddppcccccp.", ".pdddpppppppp.", ".pdddpppppppp.", ".pdddpppppppp.", "ssssssssssssss", E14]);
I("gift", "Rewards", C.ECO, "Rewards", ["gift", "reward", "present", "prize", "box"], { g: "gold", q: "red", r: "red-" },
  ["..gg......gg..", ".gggg....gggg.", "..gggg..gggg..", "....gggggg....", "qqqqqqggqqqqqq", "qqqqqqggqqqqqq", "qqqqqqggqqqqqq", ".rrrrrggrrrrr.", ".rrrrrggrrrrr.", ".rrrrrggrrrrr.", ".rrrrrggrrrrr.", ".rrrrrggrrrrr.", ".rrrrrggrrrrr.", E14]);
I("daily", "Daily rewards", C.ECO, "Rewards", ["daily", "calendar", "streak", "day", "reward"], { r: "red", p: "bone", g: "gold" },
  ["...x......x...", ".rrxrrrrrrxrr.", ".rrrrrrrrrrrr.", ".rrrrrrrrrrrr.", ".pppppppppppp.", ".ppppppgppppp.", ".pppppgggpppp.", ".pppgggggggpp.", ".ppppgggggppp.", ".ppppggpggppp.", ".pppgpppppgpp.", ".pppppppppppp.", ".pppppppppppp.", E14]);
I("vote", "Voting rewards", C.ECO, "Rewards", ["vote", "ballot", "voting", "poll"], { p: "bone", g: "green@p", c: "blue+", b: "blue" },
  ["....pppppp....", "....ppppgp....", "....pgpgpp....", "....ppgppp....", "....pppppp....", ".ccckkkkkkccc.", ".cccccccccccc.", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb.", E14]);

/* ================= Progression ================= */
I("xp", "XP", C.PRO, "Levels", ["xp", "experience", "orb", "exp"], { o: "brown", g: "ice", l: "green", y: "yellow+@l" },
  ["..............", ".....oooo.....", ".....oooo.....", "....gggggg....", ".....gggg.....", ".....gggg.....", "....gggggg....", "...gggggggg...", "..gllllllllg..", "..gllyllllyg..", "..gllllllllg..", "..glllylyllg..", "...gggggggg...", ".............."]);
I("level", "Level", C.PRO, "Levels", ["level", "rank", "badge", "tier"], { g: "gold" },
  ["..............", "......gg......", "....gggggg....", "..gggg..gggg..", ".ggg......ggg.", "......gg......", "....gggggg....", "..gggg..gggg..", ".ggg......ggg.", "......gg......", "....gggggg....", "..gggg..gggg..", ".ggg......ggg.", ".............."]);
I("level_up", "Level up", C.PRO, "Levels", ["level up", "upgrade", "promote", "arrow", "up"], { a: "green" },
  ["......aa......", ".....aaaa.....", "....aaaaaa....", "...aaaaaaaa...", "..aaaaaaaaaa..", ".aaaaaaaaaaaa.", "aaaaaaaaaaaaaa", "....aaaaaa....", "....aaaaaa....", "....aaaaaa....", "....aaaaaa....", "....aaaaaa....", "....aaaaaa....", E14]);
I("achievement", "Achievement", C.PRO, "Goals", ["achievement", "medal", "award", "badge"], { b: "blue", r: "red", g: "gold", h: "orange" },
  ["..bbb....rrr..", "..bbbb..rrrr..", "...bbbbrrrr...", "....bbbrrr....", "....gggggg....", "...gggggggg...", "..gggggggggg..", "..ggghhhhggg..", "..gghhhhhhgg..", "..gghhhhhhgg..", "..ggghhhhggg..", "...gggggggg...", "....gggggg....", E14]);
I("trophy", "Trophy", C.PRO, "Goals", ["trophy", "cup", "winner", "first", "champion"], { g: "gold", b: "brown" },
  [E14, "...gggggggg...", ".gggggggggggg.", "g..gggggggg..g", "g..gggggggg..g", ".g.gggggggg.g.", "..gggggggggg..", "....gggggg....", ".....gggg.....", "......gg......", "......gg......", "....gggggg....", "...bbbbbbbb...", "...bbbbbbbb..."]);
I("challenge", "Challenge", C.PRO, "Goals", ["challenge", "target", "goal", "bullseye", "aim"], { r: "red", e: "bone@r" },
  ["....rrrrrr....", "..rrrrrrrrrr..", ".rrreeeeeerrr.", ".rreeeeeeeerr.", "rreeerrrreeerr", "rreerrrrrreerr", "rreerreerreerr", "rreerreerreerr", "rreerrrrrreerr", "rreeerrrreeerr", ".rreeeeeeeerr.", ".rrreeeeeerrr.", "..rrrrrrrrrr..", "....rrrrrr...."]);
I("quest", "Quest", C.PRO, "Goals", ["quest", "scroll", "mission", "task", "letter"], { p: "paper", r: "red" },
  [E14, "..pppppppppp..", ".pppppppppppp.", ".ppxxxxxxxxpp.", ".pppppppppppp.", ".ppxxxxxxpppp.", ".pppppppppppp.", ".ppxxxxxxxxpp.", ".pppppppppppp.", ".ppxxxxprrrpp.", ".pppppprrrrrp.", ".pppppprrrrrp.", "..ppppppprrr..", E14]);
I("leaderboard", "Leaderboard", C.PRO, "Goals", ["leaderboard", "podium", "top", "ranking", "places"], { t: "yellow", g: "gold", s: "silver", b: "bronze" },
  ["......tt......", ".....tttt.....", E14, ".....gggg.....", ".....gggg.....", ".ssssgggg.....", ".ssssgggg.....", ".ssssggggbbbb.", ".ssssggggbbbb.", ".ssssggggbbbb.", ".ssssggggbbbb.", ".ssssggggbbbb.", ".ssssggggbbbb.", E14]);

/* ================= Server & Navigation ================= */
I("home", "Home", C.NAV, "Places", ["home", "house", "base", "sethome"], { r: "red", p: "paper", c: "cyan", d: "brown" },
  ["......rr......", ".....rrrr.....", "....rrrrrr....", "...rrrrrrrr...", "..rrrrrrrrrr..", ".rrrrrrrrrrrr.", "rrrrrrrrrrrrrr", "..pppppppppp..", "..pccpppdddp..", "..pccpppdddp..", "..ppppppdddp..", "..ppppppdddp..", "..ppppppdddp..", E14]);
I("spawn", "Spawn", C.NAV, "Places", ["spawn", "pin", "marker", "location", "hub"], { r: "brand" },
  ["....rrrrrr....", "...rrrrrrrr...", "..rrrrrrrrrr..", "..rrrwwwwrrr..", "..rrwwwwwwrr..", "..rrwwwwwwrr..", "..rrrwwwwrrr..", "..rrrrrrrrrr..", "...rrrrrrrr...", "....rrrrrr....", ".....rrrr.....", ".....rrrr.....", "......rr......", "......rr......"]);
I("compass", "Compass", C.NAV, "Places", ["compass", "navigate", "direction", "menu"], { g: "gold", e: "bone", r: "red", b: "stone" },
  [E14, "....gggggg....", "..gggggggggg..", ".ggeeeeeerrgg.", ".geeeeeerrreg.", ".geeeeerrreeg.", ".geeeexxeeeeg.", ".geeeexxeeeeg.", ".geebbbeeeeeg.", ".gebbbeeeeeeg.", ".ggbbeeeeeegg.", "..gggggggggg..", "....gggggg....", E14]);
I("teleport", "Teleport", C.NAV, "Places", ["teleport", "portal", "tp", "tpa", "warp"], { p: "purple-", q: "purple", r: "pink+" },
  ["....pppppp....", "..pppppppppp..", ".pppqqqqqqppp.", ".ppqqqqqqqqpp.", "ppqqqrrrrqqqpp", "ppqqrrrrrrqqpp", "ppqqrrwwrrqqpp", "ppqqrrwwrrqqpp", "ppqqrrrrrrqqpp", "ppqqqrrrrqqqpp", ".ppqqqqqqqqpp.", ".pppqqqqqqppp.", "..pppppppppp..", "....pppppp...."]);
I("world", "World", C.NAV, "Places", ["world", "globe", "earth", "map", "overworld"], { b: "cyan", g: "green@b" },
  ["....bbbbbb....", "..bbggggbbbb..", ".bbgggggbbbbb.", ".bggggggbbggb.", "bbgggggbbbgggb", "bbbgggbbbbgggb", "bbbbggbbbbbggb", "bbbbbgbbbbbbbb", "bbbbbggbbbbbbb", "bbbbggggbbbgbb", ".bbbggggbbggb.", ".bbbbgggbbbbb.", "..bbbbgbbbbb..", "....bbbbbb...."]);
I("warp", "Warps", C.NAV, "Places", ["warp", "signpost", "sign", "directions", "travel"], { b: "brown", a: "paper", c: "brown+" },
  ["......bb......", ".aaaaaaaaaaa..", ".aaaaaaaaaaaa.", ".aaaaaaaaaaa..", "......bb......", "..ccccccccccc.", ".cccccccccccc.", "..ccccccccccc.", "......bb......", "......bb......", "......bb......", "......bb......", "......bb......", ".....bbbb....."]);
I("settings", "Settings", C.NAV, "Server", ["settings", "gear", "cog", "options", "config"], { s: "silver" },
  [".....ssss.....", "..ss.ssss.ss..", ".ssssssssssss.", ".ssssssssssss.", "..ssssssssss..", "ssssss..ssssss", "sssss....sssss", "sssss....sssss", "ssssss..ssssss", "..ssssssssss..", ".ssssssssssss.", ".ssssssssssss.", "..ss.ssss.ss..", ".....ssss....."]);
const DISC = (inner) => [E14, "....aaaaaa....", "..aaaaaaaaaa..", ...inner, "..aaaaaaaaaa..", "....aaaaaa....", E14];
I("info", "Information", C.NAV, "Server", ["info", "information", "about", "server"], { a: "blue" },
  DISC([".aaaaawwaaaaa.", ".aaaaawwaaaaa.", ".aaaaaaaaaaaa.", ".aaaawwwaaaaa.", ".aaaaawwaaaaa.", ".aaaaawwaaaaa.", ".aaaaawwaaaaa.", ".aaaawwwwaaaa."]));
I("help", "Help", C.NAV, "Server", ["help", "question", "commands", "faq", "support"], { a: "orange" },
  DISC([".aaaawwwwaaaa.", ".aaawwaawwaaa.", ".aaaaaaawwaaa.", ".aaaaaawwaaaa.", ".aaaaawwaaaaa.", ".aaaaaaaaaaaa.", ".aaaaawwaaaaa.", ".aaaaaaaaaaaa."]));
I("rules", "Rules", C.NAV, "Server", ["rules", "book", "law", "guide", "handbook"], { p: "bone", b: "red" },
  ["..............", ".ppppp..ppppp.", "bpppppbbpppppb", "bpxxxpbbpxxxpb", "bpppppbbpppppb", "bpxxxpbbpxxxpb", "bpppppbbpppppb", "bpxxxpbbpxxxpb", "bpppppbbpppppb", "bpxxxpbbpxxxpb", "bpppppbbpppppb", "bbbbbbbbbbbbbb", ".bbbbbbbbbbbb.", ".............."]);

/* ================= Gameplay ================= */
I("sword", "Sword", C.GAME, "Combat", ["sword", "pvp", "fight", "weapon", "combat"], { s: "diamond", g: "gold", b: "brown" },
  ["...........sss", "..........ssss", ".........ssss.", "........ssss..", ".......ssss...", "......ssss....", ".g...ssss.....", ".gg.ssss......", "..gggss.......", "...ggg........", "..bbggg.......", ".bbb..gg......", "bbb....g......", "bb............"]);
I("pickaxe", "Pickaxe", C.GAME, "Resources", ["pickaxe", "mine", "tool", "dig"], { d: "diamond", b: "brown", g: "gold" },
  ["..............", "....dddddd....", "..dddddddddd..", ".dddddddddddd.", "ddd..gbbg..ddd", "dd....bb....dd", "d.....bb.....d", "......bb......", "......bb......", "......bb......", "......bb......", "......bb......", "......bb......", "......bb......"]);
I("diamond", "Diamond", C.GAME, "Resources", ["diamond", "gem", "rare", "premium"], { e: "diamond+", d: "diamond" },
  [E14, E14, "...eeeeeeee...", "..eeeeeeeeee..", ".eeeeeeeeeeee.", "dddddddddddddd", ".dddddddddddd.", "..dddddddddd..", "...dddddddd...", "....dddddd....", ".....dddd.....", "......dd......", E14, E14]);
I("emerald", "Emerald", C.GAME, "Resources", ["emerald", "gem", "trade", "villager"], { g: "green", h: "green+" },
  [E14, "....gggggg....", "...gggggggg...", "..gghhhhhhgg..", "..ghhwwhhhhg..", "..ghhwhhhhhg..", "..ghhhhhhhhg..", "..ghhhhhhhhg..", "..ghhhhhhhhg..", "..ghhhhhhhhg..", "..gghhhhhhgg..", "...gggggggg...", "....gggggg....", E14]);
const HEART = [E14, "..rrrr..rrrr..", ".rrrrrrrrrrrr.", "rrwwrrrrrrrrrr", "rrwrrrrrrrrrrr", "rrrrrrrrrrrrrr", "rrrrrrrrrrrrrr", ".rrrrrrrrrrrr.", "..rrrrrrrrrr..", "...rrrrrrrr...", "....rrrrrr....", ".....rrrr.....", "......rr......", E14];
I("heart", "Heart", C.GAME, "Combat", ["heart", "health", "life", "hp", "love"], { r: "red" }, HEART);
I("shield", "Shield", C.GAME, "Combat", ["shield", "defence", "protect", "guard", "safe"], { b: "blue", g: "gold" },
  [".bbbbbbbbbbbb.", "bbbbbbbbbbbbbb", "bbbbbbggbbbbbb", "bbbbbbggbbbbbb", "bbbbbbggbbbbbb", "bbggggggggggbb", "bbggggggggggbb", "bbbbbbggbbbbbb", ".bbbbbggbbbbb.", ".bbbbbggbbbbb.", "..bbbbggbbbb..", "...bbbggbbb...", "....bbbbbb....", "......bb......"]);
I("armor", "Armour", C.GAME, "Combat", ["armour", "armor", "chestplate", "gear", "equipment"], { s: "silver", d: "diamond" },
  [".sss......sss.", "sssss....sssss", "ssssssssssssss", "ssssssssssssss", "ss.ssssssss.ss", "ss.ssssssss.ss", "...sssddsss...", "...sssddsss...", "...ssssssss...", "...ssssssss...", "...ssssssss...", "...ssssssss...", E14, E14]);
I("fishing", "Fishing", C.GAME, "Activities", ["fish", "fishing", "catch", "rod"], { o: "orange", y: "yellow@o" },
  [E14, E14, "......ooo.....", "o...oooooo....", "oo.oooooooooo.", "oooooooooookoo", "ooooyyyyyyyooo", "oo.ooyyyyyooo.", "o...oooooo....", "......oo......", E14, E14, E14, E14]);
I("mining", "Mining", C.GAME, "Resources", ["mining", "ore", "block", "stone", "dig"], { s: "stone", t: "stone-@s", d: "diamond" },
  [E14, ".ssssssssssss.", ".sssssssstsss.", ".ssddsssssdds.", ".ssddsssssdds.", ".stssssssssss.", ".sssssddsssss.", ".sssssddsssts.", ".ssssssssssss.", ".sddsssssddss.", ".sddsstssddss.", ".ssssssssssss.", ".ssssssssssss.", E14]);
I("farming", "Farming", C.GAME, "Activities", ["farming", "carrot", "crop", "harvest", "food"], { g: "leaf", o: "orange" },
  ["..........gg..", ".......gg.gg.g", "........ggggg.", ".......oogg...", "......ooooggg.", ".....ooooo....", "....oooooo....", "...oooooo.....", "..oooooo......", "..ooooo.......", ".oooo.........", ".ooo..........", "oo............", E14]);

/* ================= Seasonal & Special ================= */
I("christmas", "Christmas", C.SEAS, "Holidays", ["christmas", "xmas", "tree", "winter", "december"], { y: "yellow", g: "green", r: "red@g", b: "cyan@g", t: "brown" },
  ["......yy......", "......gg......", ".....gggg.....", "....gggggg....", "...ggrggggg...", "....gggggg....", "...gggggggg...", "..ggggggbggg..", "...gggggggg...", "..gggggggggg..", ".ggrgggggggbg.", "gggggggggggggg", "......tt......", "......tt......"]);
I("halloween", "Halloween", C.SEAS, "Holidays", ["halloween", "pumpkin", "spooky", "october", "jack"], { g: "leaf", o: "orange" },
  ["......gg......", ".....gg.......", "..oooooooooo..", ".oooooooooooo.", "oooooooooooooo", "ooookooookoooo", "oookkkookkkooo", "oooooooooooooo", "oooooooooooooo", "ookkokkkkokkoo", "oookkkkkkkkooo", ".oooooooooooo.", "..oooooooooo..", E14]);
I("easter", "Easter", C.SEAS, "Holidays", ["easter", "egg", "spring", "hunt"], { p: "pink", c: "cyan@p", y: "yellow@p" },
  [".....pppp.....", "....pppppp....", "...pppppppp...", "..cccccccccc..", "..cccccccccc..", ".pppppppppppp.", ".ppyppyppyppy.", ".pppppppppppp.", ".cccccccccccc.", ".cccccccccccc.", ".pppppppppppp.", "..pppppppppp..", "...pppppppp...", ".....pppp....."]);
I("valentine", "Valentine's Day", C.SEAS, "Holidays", ["valentine", "love", "letter", "february", "heart"], { e: "bone", r: "red" },
  [E14, E14, "eeeeeeeeeeeeee", "exeeeeeeeeeexe", "eexeeeeeeeexee", "eeexrreerrxeee", "eeeerrrrrreeee", "eeeerrrrrreeee", "eeeeerrrreeeee", "eeeeeerreeeeee", "eeeeeeeeeeeeee", "eeeeeeeeeeeeee", E14, E14]);
I("pride", "Pride", C.SEAS, "Holidays", ["pride", "rainbow", "heart", "june"], { r: "red", o: "orange@r", y: "yellow@r", g: "green@r", b: "blue@r", p: "purple@r" },
  [E14, "..rrrr..rrrr..", ".rrrrrrrrrrrr.", "oooooooooooooo", "oooooooooooooo", "yyyyyyyyyyyyyy", "yyyyyyyyyyyyyy", ".gggggggggggg.", "..gggggggggg..", "...bbbbbbbb...", "....bbbbbb....", ".....pppp.....", "......pp......", E14]);
I("birthday", "Birthday", C.SEAS, "Events", ["birthday", "cake", "anniversary", "celebrate"], { y: "fire", c: "cyan", p: "pink", b: "paper", r: "red@b", e: "bone" },
  ["......yy......", "......cc......", "......cc......", "..pppppppppp..", ".pppppppppppp.", ".pppppppppppp.", ".bpbbpbbbpbbp.", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb.", ".rrrrrrrrrrrr.", ".bbbbbbbbbbbb.", ".bbbbbbbbbbbb.", "eeeeeeeeeeeeee", E14]);
I("sale", "Sale", C.SEAS, "Events", ["sale", "discount", "tag", "price", "offer", "percent"], { r: "red" },
  [E14, "....rrrrrrrrrr", "...rrrrrrrrrrr", "..rrrrrrrrrrrr", ".rrrrrwwrrwrrr", "rr.rrrwwrwrrrr", "rr.rrrrrwrrrrr", ".rrrrrrwrwwrrr", "..rrrrwrrwwrrr", "...rrrrrrrrrrr", "....rrrrrrrrrr", E14, E14, E14]);
I("event", "Special event", C.SEAS, "Events", ["event", "star", "special", "featured", "limited"], { y: "gold" },
  ["......yy......", "......yy......", ".....yyyy.....", ".....yyyy.....", "yyyyyyyyyyyyyy", ".yyyyyyyyyyyy.", "..yyyyyyyyyy..", "...yyyyyyyy...", "...yyyyyyyy...", "..yyyyyyyyyy..", "..yyyy..yyyy..", ".yyy......yyy.", ".yy........yy.", E14]);

/* ================= Interface ================= */
I("clock", "Playtime", C.UI, "Status", ["clock", "time", "playtime", "hours"], { b: "blue", e: "bone" },
  [E14, "....bbbbbb....", "..bbbbbbbbbb..", ".bbeeeeeeeebb.", ".beeeeekeeeeb.", ".beeeeekeeeeb.", ".beeeeekeeeeb.", ".beeeeekkkeeb.", ".beeeeeeeeeeb.", ".beeeeeeeeeeb.", ".bbeeeeeeeebb.", "..bbbbbbbbbb..", "....bbbbbb....", E14]);
I("afk", "AFK", C.UI, "Status", ["afk", "away", "sleep", "idle", "moon"], { y: "yellow" },
  ["..........www.", "...yyyy.....w.", "..yyyy.....w..", ".yyyy.....www.", ".yyy..........", "yyyy...www....", "yyyy.....w....", "yyyy....w.....", "yyyyy..www....", ".yyyyy........", ".yyyyyyy..yyy.", "..yyyyyyyyyy..", "...yyyyyyyy...", ".....yyyy....."]);
I("pool", "AFK Pool", C.UI, "Status", ["pool", "water", "drop", "afk pool"], { c: "cyan", l: "ice@c" },
  ["..............", "..............", "..cc....cc....", ".cccc..cccc..c", "cccccccccccccc", "cccccccccccccc", "ccllccccllcccc", "cccccccccccccc", "cccccllccccllc", "cccccccccccccc", "ccllccccllcccc", "cccccccccccccc", ".cccccccccccc.", ".............."]);
const ARROW = [E14, E14, "......ss......", ".....sss......", "....ssss......", "...sssssssssss", "..ssssssssssss", "..ssssssssssss", "...sssssssssss", "....ssss......", ".....sss......", "......ss......", E14, E14];
I("arrow_left", "Back", C.UI, "Controls", ["back", "previous", "arrow", "left", "return"], { s: "silver" }, ARROW);
I("arrow_right", "Next", C.UI, "Controls", ["next", "forward", "arrow", "right", "page"], { s: "silver" }, flip(ARROW));
I("close", "Close", C.UI, "Controls", ["close", "cancel", "no", "exit", "cross"], { r: "red" },
  [E14, ".rr........rr.", "rrrr......rrrr", ".rrrr....rrrr.", "..rrrr..rrrr..", "...rrrrrrrr...", "....rrrrrr....", "....rrrrrr....", "...rrrrrrrr...", "..rrrr..rrrr..", ".rrrr....rrrr.", "rrrr......rrrr", ".rr........rr.", E14]);
I("confirm", "Confirm", C.UI, "Controls", ["confirm", "yes", "ok", "check", "tick", "accept"], { g: "green" },
  [E14, E14, "...........gg.", "..........gggg", ".........gggg.", "........gggg..", ".gg....gggg...", "gggg..gggg....", ".gggggggg.....", "..gggggg......", "...gggg.......", "....gg........", E14, E14]);
I("rank", "Rank", C.UI, "Status", ["rank", "crown", "ranks", "vip", "king"], { g: "gold", h: "gold-", r: "red@g", b: "cyan@g" },
  [E14, E14, "g.....gg.....g", "gg...gggg...gg", "ggg.gggggg.ggg", "gggggggggggggg", "gggggggggggggg", "ggrgggbbgggrgg", "gggggggggggggg", "hhhhhhhhhhhhhh", "hhhhhhhhhhhhhh", E14, E14, E14]);
I("patron", "Patron", C.UI, "Status", ["patron", "supporter", "donor", "star", "premium"], { p: "purple", y: "gold" },
  [E14, "....pppppp....", "..pppppppppp..", ".pppppyyppppp.", ".pppppyyppppp.", ".pyyyyyyyyyyp.", ".ppyyyyyyyypp.", ".pppyyyyyyppp.", ".pppyyyyyyppp.", ".ppyyyppyyypp.", ".ppyyppppyypp.", "..pppppppppp..", "....pppppp....", E14]);
I("staff", "Staff", C.UI, "Status", ["staff", "hammer", "mod", "moderation", "admin", "ban"], { s: "stone", g: "gold", b: "brown" },
  ["..............", ".gssssssssssg.", ".gssssssssssg.", ".gssssssssssg.", ".gssssssssssg.", ".gssssssssssg.", ".....bbbb.....", ".....bbbb.....", ".....bbbb.....", ".....bbbb.....", ".....bbbb.....", ".....bbbb.....", ".....bbbb.....", ".............."]);
I("vanish", "Vanish", C.UI, "Status", ["vanish", "eye", "view", "visible", "watch"], { e: "bone", b: "blue" },
  [E14, E14, E14, "....eeeeee....", "..eeebbbbeee..", ".eeebbkkbbeee.", "eeeebbkkbbeeee", ".eeebbkkbbeee.", "..eeebbbbeee..", "....eeeeee....", E14, E14, E14, E14]);
I("bell", "Notifications", C.UI, "Status", ["bell", "notification", "alert", "announcement"], { g: "gold", h: "orange" },
  ["......gg......", ".....gggg.....", "....gggggg....", "...gggggggg...", "...gggggggg...", "...gggggggg...", "..gggggggggg..", "..gggggggggg..", ".gggggggggggg.", "gggggggggggggg", "gggggggggggggg", ".....hhhh.....", "......hh......", E14]);
I("lock", "Locked", C.UI, "Status", ["lock", "locked", "private", "secure", "padlock"], { s: "silver", g: "gold" },
  ["....ssssss....", "...ss....ss...", "...ss....ss...", "...ss....ss...", "...ss....ss...", ".gggggggggggg.", ".gggggggggggg.", ".gggggkkggggg.", ".gggggkkggggg.", ".gggggkkggggg.", ".gggggggggggg.", ".gggggggggggg.", ".gggggggggggg.", E14]);
I("grave", "Grave", C.UI, "Status", ["grave", "death", "tombstone", "rip"], { s: "stone", g: "leaf" },
  ["....ssssss....", "...ssssssss...", "..ssssssssss..", "..ssssxxssss..", "..ssssxxssss..", "..ssxxxxxxss..", "..ssssxxssss..", "..ssssxxssss..", "..ssssxxssss..", "..ssssssssss..", "..ssssssssss..", "..ssssssssss..", "gggggggggggggg", E14]);
I("cosmetics", "Cosmetics", C.UI, "Status", ["cosmetics", "palette", "paint", "style", "customise", "colour"], { a: "brown+", r: "red@a", y: "yellow@a", g: "green@a", b: "blue@a" },
  [E14, "....aaaaaa....", "..aaaaaaaaaa..", ".aarraaayyaaa.", ".aarraaayyaaa.", "aaaaaaaaaaggaa", "aabbaaaaaaggaa", "aabbaaaaaaaaaa", "aaaaaaaaaaa...", ".aaaaaaaaaa...", ".aaaaaaaaaaa..", "..aaaaaaaaaa..", "....aaaaaa....", E14]);

/* Staff tools (the /mod menus and /report). */
I("search", "Search", C.UI, "Controls", ["search", "find", "magnifier", "lookup"], { g: "silver", l: "ice", h: "brown" },
  ["...ggggg......", "..gglllgg.....", ".gglllllgg....", ".glllllllg....", ".glllllllg....", ".glllllllg....", ".gglllllgg....", "..gglllggg....", "...ggggghh....", "........hhh...", ".........hhh..", "..........hhh.", "...........hh.", ".............."]);
I("ban", "Ban", C.UI, "Status", ["ban", "banned", "blocked", "no entry", "forbidden"], { r: "red" },
  ["....rrrrrr....", "..rrrrrrrrrr..", ".rrrrrrrrrrrr.", ".rrrrrrrrrrrr.", "rrrrrrrrrrrrrr", "rrrrrrrrrrrrrr", "rwwwwwwwwwwwwr", "rwwwwwwwwwwwwr", "rrrrrrrrrrrrrr", "rrrrrrrrrrrrrr", ".rrrrrrrrrrrr.", ".rrrrrrrrrrrr.", "..rrrrrrrrrr..", "....rrrrrr...."]);
I("mute", "Mute", C.UI, "Status", ["mute", "muted", "silence", "quiet", "chat off"], { b: "silver", r: "red@b" },
  ["..............", ".bbbbbbbbbbbb.", "bbbbbbbbbbbbbb", "bbbrrbbbbrrbbb", "bbbbrrbbrrbbbb", "bbbbbrrrrbbbbb", "bbbbbrrrrbbbbb", "bbbbrrbbrrbbbb", "bbbrrbbbbrrbbb", "bbbbbbbbbbbbbb", ".bbbbbbbbbbbb.", "...bbb........", "..bbb.........", "..b..........."]);
I("warning", "Warning", C.UI, "Status", ["warning", "warn", "caution", "alert", "danger"], { y: "yellow" },
  ["......yy......", "......yy......", ".....yyyy.....", ".....yyyy.....", "....yykkyy....", "....yykkyy....", "...yyykkyyy...", "...yyykkyyy...", "..yyyykkyyyy..", "..yyyyyyyyyy..", ".yyyyykkyyyyy.", ".yyyyykkyyyyy.", "yyyyyyyyyyyyyy", "yyyyyyyyyyyyyy"]);
I("freeze", "Freeze", C.UI, "Status", ["freeze", "frozen", "snowflake", "ice", "cold"], { c: "ice" },
  ["......cc......", "...c..cc..c...", "....c.cc.c....", ".c...cccc...c.", "..c...cc...c..", "...cc.cc.cc...", "cccccccccccccc", "cccccccccccccc", "...cc.cc.cc...", "..c...cc...c..", ".c...cccc...c.", "....c.cc.c....", "...c..cc..c...", "......cc......"]);
I("kick", "Kick", C.UI, "Status", ["kick", "boot", "remove", "disconnect"], { b: "brown", d: "dark" },
  ["...bbbb.......", "...bbbb.......", "...bbbb.......", "...bbbb.......", "...bbbb.......", "...bbbb.......", "...bbbbb......", "...bbbbbbb....", "...bbbbbbbbb..", "...bbbbbbbbbb.", "...bbbbbbbbbb.", "..dddddddddddd", "..dddddddddddd", ".............."]);
I("report", "Report", C.UI, "Status", ["report", "flag", "complaint", "alert", "speech"], { r: "red" },
  ["..............", ".rrrrrrrrrrrr.", "rrrrrrrrrrrrrr", "rrrrrrwwrrrrrr", "rrrrrrwwrrrrrr", "rrrrrrwwrrrrrr", "rrrrrrwwrrrrrr", "rrrrrrrrrrrrrr", "rrrrrrwwrrrrrr", "rrrrrrrrrrrrrr", ".rrrrrrrrrrrr.", "...rrr........", "..rrr.........", "..r..........."]);
I("refresh", "Refresh", C.UI, "Controls", ["refresh", "reload", "again", "update", "cycle"], { g: "green" },
  ["....ggggg.....", "..ggggggggg.g.", ".ggg.....ggggg", ".gg.......gggg", "gg.......ggggg", "gg............", "gg............", "............gg", "............gg", "ggggg.......gg", "gggg.......gg.", "ggggg.....ggg.", ".g.ggggggggg..", ".....ggggg...."]);

/* ================= Minigames =================
   One icon per game (minigames.yml "icon"): the menus, /stats and each game's own pages show it.
   Finished pixel art with a yellow outline, so they are told apart from the menu's other icons. */
// Five stone pillars of different heights.
P("pillars", "Pillars of Fortune", C.GAME, "Minigames", ["pillars", "pillars of fortune", "minigame", "game"], { c: "#969aaa", l: "#e2e4ec", k: "#b0b4c4", L: "#c4c7d4", K: "#8c90a2", n: "#343644" },
  ["......cc......",
   "......lk......",
   "...ccnlk......",
   "...lknlkncc...",
   "...lknLKnlk...",
   "ccnlknlknlk...",
   "lknLKnlknlkncc",
   "lknlknlknLKnlk",
   "lknlknLKnlknlk",
   "LKnlknlknlknlk",
   "lknLKnlknlknLK",
   "lknlknlknLKnlk",
   "lknlknLKnlk...",
   "...lknlknlk..."]);
// The round platform.
P("sumo", "Sumo", C.GAME, "Minigames", ["sumo", "platform", "minigame", "game"], { w: "#f4f2ec", W: "#bec0cc", t: "#d6ac68", s: "#8c90a0", S: "#606474" },
  ["..............",
   "..............",
   "...wwwwwwww...",
   ".wwwttttttwww.",
   "wwttttttttttww",
   "wwttttttttttww",
   "wwttttttttttww",
   "WwwwttttttwwwW",
   "sWWwwwwwwwwWWs",
   "SsssWWWWWWsssS",
   ".SSssssssssSS.",
   "...SSSSSSSS...",
   "..............",
   ".............."]);
// A floating island, half blue and half red, with a flag on each side.
P("turfwars", "Turf Wars", C.GAME, "Minigames", ["turf wars", "turf", "red", "blue", "minigame", "game"], { b: "#346ee6", B: "#2148a0", r: "#e2303e", R: "#961c2c", w: "#f0f0f6", W: "#b0b4c4", d: "#865834", D: "#603e26", s: "#70727c", S: "#4e505c", p: "#4a3222", f: "#82cdff", g: "#ffa0a0" },
  ["..pff....pgg..",
   "..pff....pgg..",
   "..p.bbwwrp....",
   "..pbbbwwrprr..",
   ".bpbbbwwrprrr.",
   "bbbbbbwwrrrrrr",
   "bbbbbbwwrrrrrr",
   "BbbbbbwwrrrrrR",
   "dBBbbbwwrrrRRd",
   "DddBBBWWRRRddD",
   ".DddddddddddD.",
   "..SDDddddDDS..",
   "...SSssssSS...",
   ".....SssS....."]);
// A floating island with a plot and a small house on it.
P("buildbattle", "Build Battle", C.GAME, "Minigames", ["build battle", "build", "plot", "house", "minigame", "game"], { g: "#6ab23a", G: "#488228", q: "#eeece2", t: "#dec484", h: "#cea262", H: "#a07846", m: "#c4483a", M: "#8c2e26", c: "#96d6fa", k: "#462c1c", d: "#865834", D: "#603e26", s: "#70727c", S: "#4e505c" },
  ["......mm......",
   ".....mmmm.....",
   "....mmmmmm....",
   "..gMMMMMMMMg..",
   ".ggqhhhhhhqgg.",
   "ggqthchhkhtqgg",
   "ggqthhhhkhtqgg",
   "GgqttttttttqgG",
   "dGGqqqqqqqqGGd",
   "DddGGGGGGGGddD",
   ".DddddddddddD.",
   "..SDDddddDDS..",
   "...SSssssSS...",
   ".....SssS....."]);

module.exports = { categories, icons };
