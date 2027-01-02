#!/usr/bin/env bash
# A bot player on a real Paper 26.3 server: checks what only a player can trigger
# (first join, accepting the rules, the check mark and level in chat, anti-spam,
# community rewards, hidden commands, rejoining). The bot connects through ViaVersion,
# which lets an older client version join.
set -uo pipefail

ROOT="$(pwd)"
SERVER="$ROOT/bot-server"
LOG="$SERVER/console.log"
mkdir -p "$SERVER/plugins/PHUWMC"
# Every kind of cosmetic on, with hat designs: these tests use trails, hats, pets and the wardrobe,
# which the plugin's own file has as "Coming soon.." (network-test.sh checks that).
cp "$ROOT/.github/fixtures/cosmetics-all-on.yml" "$SERVER/plugins/PHUWMC/cosmetics.yml"
# Everything in chat, as before 3.47 (calm.yml off, the full command list and welcome lines for guests): the
# bots read what happens from chat. party-bot.js switches calm.yml on for its last session and checks it.
python3 "$ROOT/.github/scripts/classic-settings.py" "$ROOT/src/main/resources" "$SERVER/plugins/PHUWMC"
cp build/libs/phuwmc-core-*.jar "$SERVER/plugins/"
cp "$ROOT/test-server/paper.jar" "$SERVER/paper.jar"
cd "$SERVER"

echo "::group::Download ViaVersion and ViaBackwards"
# From Hangar, or from Modrinth when Hangar is down.
for p in ViaVersion ViaBackwards; do
  V=$(curl -fsSL "https://hangar.papermc.io/api/v1/projects/ViaVersion/$p/latestrelease" || true)
  echo "$p $V"
  if ! { [ -n "$V" ] && curl -fsSL -o "plugins/$p.jar" "https://hangar.papermc.io/api/v1/projects/ViaVersion/$p/versions/$V/PAPER/download"; }; then
    mr=$(echo "$p" | tr 'A-Z' 'a-z')
    URL=$(curl -fsSL -A "phuwmc/PHUWMC-ci" "https://api.modrinth.com/v2/project/$mr/version?loaders=%5B%22paper%22%5D" \
      | jq -r '([.[] | select(.version_type=="release")] + .)[0].files | (map(select(.primary)) + .)[0].url')
    echo "$p from Modrinth: $URL"
    curl -fsSL -o "plugins/$p.jar" "$URL"
  fi
done
# The owner runs Multiverse-Core: the bots play with it installed too.
MVJ=$(curl -fsSL -A "phuwmc/PHUWMC-ci" "https://api.modrinth.com/v2/project/multiverse-core/version?loaders=%5B%22paper%22%5D&game_versions=%5B%2226.3%22%5D" || true)
MVURL=$(echo "$MVJ" | jq -r '([.[] | select(.version_type=="release")] + .)[0].files | (map(select(.primary)) + .)[0].url' 2>/dev/null || true)
echo "Multiverse-Core: $MVURL"
[ -n "$MVURL" ] && [ "$MVURL" != "null" ] && curl -fsSL -o plugins/multiverse-core.jar "$MVURL" || echo "could not download Multiverse-Core"
echo "::endgroup::"

# "Staffer" is a Mod (offline-mode UUID, as the server computes it).
STAFF_UUID=$(python3 -c "import hashlib,uuid; h=bytearray(hashlib.md5(b'OfflinePlayer:Staffer').digest()); h[6]=h[6]&0x0f|0x30; h[8]=h[8]&0x3f|0x80; print(uuid.UUID(bytes=bytes(h)))")
mkdir -p plugins/PHUWMC/data
# (The one-time updates that switch the AFK Pool off have been: these tests have it on.)
printf 'applied: [short-sessions, tab-overhaul, custom-hats]\n' > plugins/PHUWMC/data/applied-upgrades.yml
printf 'players:\n  %s:\n    name: Staffer\n    rank: mod\n' "$STAFF_UUID" > plugins/PHUWMC/data/players.yml
# AFK Pool / flyspeed / hideplayers players: "Boss" is an Admin, "Pat" a Patron ("Idler" is a new guest).
for who in Boss:admin Pat:patron; do
  U=$(python3 -c "import hashlib,uuid,sys; h=bytearray(hashlib.md5(b'OfflinePlayer:'+sys.argv[1].encode()).digest()); h[6]=h[6]&0x0f|0x30; h[8]=h[8]&0x3f|0x80; print(uuid.UUID(bytes=bytes(h)))" "${who%%:*}")
  printf '  %s:\n    name: %s\n    rank: %s\n' "$U" "${who%%:*}" "${who##*:}" >> plugins/PHUWMC/data/players.yml
done
# A fast AFK Pool for afk-pool-bot.js: idle after 5 s, a reward every 10 s, re-entry cooldown 8 s,
# 2 rewards per visit and 3 per day, checked every 5 ticks, a 1 s /afkpool countdown.
sed -e 's/^  afk-after-seconds: .*/  afk-after-seconds: 5/' -e 's/^  reentry-cooldown-seconds: .*/  reentry-cooldown-seconds: 8/' \
    -e 's/^  check-interval-ticks: .*/  check-interval-ticks: 5/' -e 's/^    interval-seconds: .*/    interval-seconds: 10/' \
    -e 's/^    max-per-session: .*/    max-per-session: 2/' -e 's/^    max-per-day: .*/    max-per-day: 3/' \
    -e 's/^    countdown-seconds: .*/    countdown-seconds: 1/' -e 's/^  auto-send-after-seconds: .*/  auto-send-after-seconds: 0/' \
    -e '/^pool:/,/^  enabled:/ s/enabled: false/enabled: true/' "$ROOT/src/main/resources/afk.yml" > plugins/PHUWMC/afk.yml

# A fast announcement for the test: first after 5 s, then every 20 s, rotating.
# The hub hotbar items are off for the bots (they compare inventories); ctw-bot.js switches them on for its own check.
sed 's/^enabled: true/enabled: false/' "$ROOT/src/main/resources/hub-items.yml" > plugins/PHUWMC/hub-items.yml
# The bundled world-times keeps "world" at a fixed time; the sleep test needs its day/night back.
sed 's/^  world: 179900/  {}/; s/^world-times:$/world-times: {}/; /^  {}$/d' "$ROOT/src/main/resources/weather-time.yml" > plugins/PHUWMC/weather-time.yml
# Spawn effects (Speed, Jump Boost near spawn) would change how far players move in later tests;
# death-bot.js switches them on for its own check and off again.
sed '/^spawn-effects:/,/^  enabled:/ s/enabled: true/enabled: false/' "$ROOT/src/main/resources/spawn.yml" > plugins/PHUWMC/spawn.yml
# The bots try each game on its own first (a switch only these tests use: on a server, games are only
# played in Nano Games); party-bot.js then plays a session the way players do.
printf 'enabled: false\ntesting:\n  single-games: true\n' > plugins/PHUWMC/party.yml
cat > plugins/PHUWMC/announcements.yml <<'AEOF'
first-delay: 5s
min-gap: 5s
announcements:
  test:
    interval: 20s
    mode: rotate
    messages:
      - "<primary>Announcement one for %player_name%"
      - "<primary>Announcement two"
AEOF


# Ambient sounds: one across the whole world every 2-3 s, one far away (nobody is near it).
cat > plugins/PHUWMC/ambient-sounds.yml <<'AMB'
check-interval-ticks: 5
sounds:
  everywhere:
    world: world
    pool:
      - sound: minecraft:block.note_block.bell
        volume: 0.5
        pitch: [0.9, 1.1]
    interval: 2s-3s
  far-away:
    world: world
    location: [10000, 64, 10000]
    range: 16
    pool:
      - sound: minecraft:block.note_block.harp
    interval: 1s
AMB

# The HUD: the default sidebar, plus the level boss bar switched on.
printf 'boss-bars:\n  level:\n    text: "<gray>Level %%level%% bar"\n    color: red\n    style: notched_10\n    progress: "%%xp_progress%%"\n' > plugins/PHUWMC/hud.yml

# Menus hide the player's own items for everyone here (normally only with PHUWMC's own window, which a bot never gets).
if [ -f plugins/PHUWMC/menus.yml ] && grep -q 'hide-inventory: window' plugins/PHUWMC/menus.yml; then
  sed -i 's/hide-inventory: window/hide-inventory: always/' plugins/PHUWMC/menus.yml
else
  printf 'theme:\n  hide-inventory: always\n' > plugins/PHUWMC/menus.yml
fi

# Chat challenges stay quiet during the other scenes (a long delay). At the end a
# bot answers one in chat.
cat > plugins/PHUWMC/challenges.yml <<'EOF'
enabled: true
start-delay: 60m
min-interval: 60m
max-interval: 60m
cooldown: 60m
time-limit: 2m
min-players: 1

guaranteed-xp: 15
reward-pool:
  coins:
    type: coins
    weight: 1
    min: 7
    max: 7
math:
  enabled: true
  weight: 0
questions:
  whale:
    question: "What is the largest animal on Earth?"
    answers: ["Blue Whale", "whale"]
EOF

# Faster community rewards for the test: 5 messages instead of 50.
cat > plugins/PHUWMC/community-rewards.yml <<'EOF'
messages-needed: 5
reward:
  coins: 5
  xp: 25
min-length: 3
seconds-between-counted: 0
progress-every: 1
EOF

echo "eula=true" > eula.txt
cat > server.properties <<EOF
online-mode=false
white-list=false
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
enforce-secure-profile=false
difficulty=peaceful
spawn-monsters=false
enable-rcon=true
rcon.port=25576
rcon.password=bottest
EOF

java -Xmx2G -jar paper.jar --nogui < /dev/null > "$LOG" 2>&1 &
SERVER_PID=$!
for i in $(seq 1 180); do
  grep -q 'Done (' "$LOG" && break
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then echo "Server exited early"; cat "$LOG"; exit 1; fi
  sleep 1
done
sleep 3


echo "::group::Run the bot"
mkdir -p "$ROOT/.bot" && cd "$ROOT/.bot"
[ -d node_modules/mineflayer ] || npm install --no-audit --no-fund --silent mineflayer > npm.log 2>&1 || cat npm.log
cd "$SERVER"
NODE_PATH="$ROOT/.bot/node_modules" timeout 300 node "$ROOT/.github/scripts/bot-test.js" "$SERVER/bot-log.json" || echo "bot exited with $?"
echo "::endgroup::"

echo "::group::Gameplay, phase A (sleep, homes, /back, /tpa, staff /tp, a grave)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 300 node "$ROOT/.github/scripts/gameplay-bot.js" A "$SERVER/gameplay-a.json" "$LOG" || echo "gameplay bot A exited with $?"
cat gameplay-a.json 2>/dev/null
echo "::endgroup::"

# Restart the server: homes, the /back place and the grave must survive it.
RCON_PORT=25576 python3 "$ROOT/.github/scripts/rcon.py" bottest "stop" || true
for i in $(seq 1 60); do kill -0 "$SERVER_PID" 2>/dev/null || break; sleep 1; done
kill -9 "$SERVER_PID" 2>/dev/null || true
LOG2="$SERVER/console2.log"
java -Xmx2G -jar paper.jar --nogui < /dev/null > "$LOG2" 2>&1 &
SERVER_PID=$!
for i in $(seq 1 180); do
  grep -q 'Done (' "$LOG2" && break
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then echo "Server exited early after the restart"; break; fi
  sleep 1
done
sleep 3
# The pause screen button: its data pack was written on the first start and is loaded now.
RCON_PORT=25576 python3 "$ROOT/.github/scripts/rcon.py" bottest "datapack list enabled" "dialog show @a phuwmc:pause" > pause-button.txt 2>&1 || true
cat pause-button.txt
RCON_PORT=25576 python3 "$ROOT/.github/scripts/rcon.py" bottest "datapack list" || true
find . -maxdepth 4 -type d -name datapacks | head; ls -R world/datapacks 2>/dev/null | head -20; grep -iE "data ?pack|phuwmc:pause|pause button" "$LOG2" | head -20
echo "::group::Gameplay, phase B (after a restart: homes and the grave; custom portals)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 300 node "$ROOT/.github/scripts/gameplay-bot.js" B "$SERVER/gameplay-b.json" "$LOG2" "$SERVER/gameplay-a.json" || echo "gameplay bot B exited with $?"
cat gameplay-b.json 2>/dev/null
echo "::endgroup::"
echo "::group::AFK Pool, /flyspeed and /hideplayers"
NODE_PATH="$ROOT/.bot/node_modules" timeout 480 node "$ROOT/.github/scripts/afk-pool-bot.js" "$SERVER/afk-pool.json" "$LOG2" || echo "AFK Pool bot exited with $?"
cat afk-pool.json 2>/dev/null
echo "::endgroup::"

echo "::group::Death messages (death-bot.js)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 150 node "$ROOT/.github/scripts/death-bot.js" "$SERVER/death-bot.json" "$SERVER" || echo "death bot exited with $?"
cat death-bot.json 2>/dev/null
echo "::endgroup::"

echo "::group::Pillars of Fortune: a whole match (pillars-bot.js)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 470 node "$ROOT/.github/scripts/pillars-bot.js" "$SERVER/pillars-bot.json" "$SERVER" || echo "pillars bot exited with $?"
python3 - <<'PY' || true
import json
try:
    d = json.load(open("pillars-bot.json"))
    cut = lambda v: (v[:400] + "…") if isinstance(v, str) and len(v) > 400 else v
    print(json.dumps({"errors": d.get("errors"), "loadedErrors": d.get("loadedErrors"), "steps": {k: cut(v) for k, v in d.get("steps", {}).items()}}, indent=1, ensure_ascii=False)[:30000])
    for n, c in d.get("chat", {}).items():
        print(n, "heard:", " / ".join(x.strip() for x in c if x.strip())[:3000])
except Exception as e:
    print("no pillars-bot.json to show:", type(e).__name__)
PY
echo "::endgroup::"

echo "::group::Turf Wars: a whole match (turf-bot.js)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 270 node "$ROOT/.github/scripts/turf-bot.js" "$SERVER/turf-bot.json" "$SERVER" || echo "turf bot exited with $?"
python3 - <<'PY' || true
import json
try:
    d = json.load(open("turf-bot.json"))
    print(json.dumps({"errors": d.get("errors"), "steps": d.get("steps")}, indent=1, ensure_ascii=False)[:20000])
    for n, c in d.get("chat", {}).items():
        print(n, "heard:", " / ".join(x.strip() for x in c if x.strip())[:3000])
except Exception as e:
    print("no turf-bot.json to show:", type(e).__name__)
PY
echo "::endgroup::"

echo "::group::Capture the Wool: a whole match (ctw-bot.js)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 440 node "$ROOT/.github/scripts/ctw-bot.js" "$SERVER/ctw-bot.json" "$SERVER" || echo "ctw bot exited with $?"
python3 - <<'PY' || true
import json
try:
    d = json.load(open("ctw-bot.json"))
    print(json.dumps({"errors": d.get("errors"), "steps": d.get("steps")}, indent=1, ensure_ascii=False)[:20000])
    for n, c in d.get("chat", {}).items():
        print(n, "heard:", " / ".join(x.strip() for x in c if x.strip())[:3000])
except Exception as e:
    print("no ctw-bot.json to show:", type(e).__name__)
PY
echo "::endgroup::"

echo "::group::Nano Games: a whole session of five games (party-bot.js)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 640 node "$ROOT/.github/scripts/party-bot.js" "$SERVER/party-bot.json" "$SERVER" || echo "party bot exited with $?"
python3 - <<'PY' || true
import json
try:
    d = json.load(open("party-bot.json"))
    print(json.dumps({"errors": d.get("errors"), "steps": d.get("steps")}, indent=1, ensure_ascii=False)[:30000])
    for n, c in d.get("chat", {}).items():
        print(n, "heard:", " / ".join(x.strip() for x in c if x.strip())[:9000])
except Exception as e:
    print("no party-bot.json to show:", type(e).__name__)
PY
echo "::endgroup::"

echo "::group::Nano Games: a bet on the winner, a vote for the next game, and Game Mastery (vote-bot.js)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 260 node "$ROOT/.github/scripts/vote-bot.js" "$SERVER/vote-bot.json" "$SERVER" || echo "vote bot exited with $?"
python3 - <<'PY' || true
import json
try:
    d = json.load(open("vote-bot.json"))
    print(json.dumps({"errors": d.get("errors"), "steps": d.get("steps")}, indent=1, ensure_ascii=False)[:30000])
    for n, c in d.get("chat", {}).items():
        print(n, "heard:", " / ".join(x.strip() for x in c if x.strip())[:6000])
except Exception as e:
    print("no vote-bot.json to show:", type(e).__name__)
PY
echo "::endgroup::"

echo "::group::The games added with Nano Games, each on its own (games-bot.js)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 2000 node "$ROOT/.github/scripts/games-bot.js" "$SERVER/games-bot.json" "$SERVER" || echo "games bot exited with $?"
python3 - <<'PY' || true
import json
try:
    d = json.load(open("games-bot.json"))
    print(json.dumps({"errors": d.get("errors"), "steps": d.get("steps")}, indent=1, ensure_ascii=False)[:40000])
    for n, c in d.get("chat", {}).items():
        print(n, "heard:", " / ".join(x.strip() for x in c if x.strip())[:4000])
except Exception as e:
    print("no games-bot.json to show:", type(e).__name__)
PY
echo "::endgroup::"

echo "::group::Lobby parkour"
# Once more with another player when the bot itself was kicked (exit 3); any other failure stands.
for RUNNER in Hopper Hopper2; do
  CODE=0
  NODE_PATH="$ROOT/.bot/node_modules" timeout 240 node "$ROOT/.github/scripts/parkour-bot.js" "$SERVER/parkour-bot.json" "$RUNNER" || CODE=$?
  [ "$CODE" = 0 ] || echo "parkour bot ($RUNNER) exited with $CODE"
  [ "$CODE" = 3 ] || break
  sleep 5
done
cat parkour-bot.json 2>/dev/null
echo "::endgroup::"

echo "::group::Chat challenge (a player answers a question in chat)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 150 node "$ROOT/.github/scripts/challenge-bot.js" "$SERVER/challenge-bot.json" "$SERVER" || echo "challenge bot exited with $?"
cat challenge-bot.json 2>/dev/null
echo "::endgroup::"

echo "::group::The arena guide (setup-bot.js)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 265 node "$ROOT/.github/scripts/setup-bot.js" "$SERVER/setup-bot.json" || echo "setup bot exited with $?"
cat setup-bot.json 2>/dev/null
echo "::endgroup::"

echo "::group::Menus (menu-bot.js)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 240 node "$ROOT/.github/scripts/menu-bot.js" "$SERVER/menu-bot.json" || echo "menu bot exited with $?"
python3 -c "import json; d = json.load(open('menu-bot.json')); [v.pop('rawBars', None) for v in d.get('players', {}).values()]; print(json.dumps(d, ensure_ascii=False)[:200000])" 2>/dev/null || cat menu-bot.json 2>/dev/null | head -c 20000
echo "::endgroup::"

echo "::group::Music (music-bot.js)"
NODE_PATH="$ROOT/.bot/node_modules" timeout 150 node "$ROOT/.github/scripts/music-bot.js" "$SERVER/music-bot.json" "$SERVER" || echo "music bot exited with $?"
python3 -c "import json; d = json.load(open('music-bot.json')); d.pop('heard', None); print(json.dumps(d, ensure_ascii=False)[:20000])" 2>/dev/null || head -c 20000 music-bot.json 2>/dev/null
echo "::endgroup::"

kill "$SERVER_PID" 2>/dev/null; sleep 5; kill -9 "$SERVER_PID" 2>/dev/null || true
echo "::group::Bot log"; cat bot-log.json 2>/dev/null; echo "::endgroup::"
echo "::group::Bot server console after the restart"; cat "$LOG2" 2>/dev/null; echo "::endgroup::"
echo "::group::Bot server console"; cat "$LOG"; echo "::endgroup::"

python3 - bot-log.json "$LOG" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception as e:
    print("::error::FAIL: the bot did not produce a log:", e); sys.exit(1)
first = next((s for s in d["sessions"] if s.get("label") == "first"), {"messages": [], "titles": [], "actionbars": []})
again = next((s for s in d["sessions"] if s.get("label") == "rejoin"), {"messages": [], "titles": [], "actionbars": []})
m1 = "\n".join(first["messages"]); m2 = "\n".join(again["messages"])
bars = "\n".join(first["actionbars"])
cmds = d.get("commands", [])
# Chat lines as the server rendered them (the bot library only reports the typed text of player chat).
import re
console = [re.sub(r"^\[[^]]*\]: (\[Not Secure\] )?", "", l.rstrip("\n"))
           for l in open(sys.argv[2], encoding="utf-8", errors="replace") if "Newbie: " in l]
print("chat lines seen by the server:", *console, sep="\n  ")
fail = False
named = 0
def check(ok, what):
    global fail, named
    named += 1
    print(("PASS: " if ok else "::error::FAIL: ") + what)
    fail = fail or not ok
check(not d["errors"], "the bot joined and played without errors " + str(d["errors"]))
check("Announcement one for Newbie" in m1, "timed announcements arrive, with placeholders filled in for each player")
check("Announcement two" in m1, "announcements rotate through their messages")
check("Newbie has joined for the first time!" in m1, "first join: everyone sees 'has joined for the first time!'")
check("+⛃ 10 Coins welcome gift" in m1, "first join: 10 coin welcome gift, with the coin symbol ⛃")
check("Please read our rules" in m1, "unverified players are reminded to read /rules")
check("Unknown or incomplete command" in m1, "/me is hidden from players")
check("Private messages are switched off" in m1, "/minecraft:tell is refused: private messages are off for everyone")
check("accept the rules first" not in m1, "only the casino and the claw need the rules: /pay does not ask for them")
check("Please read the rules first" in m1, "/rules accept only works after /rules")
check(any(l.startswith("[1] Newbie: hello everyone") for l in console), "chat before verifying: level, no check mark")
check("Verified!" in m1 and "25 Coins" in m1, "accepting the rules verifies and pays 25 coins")
# The verified mark is a green ✔ (no resource pack since 3.0).
check(any(re.match(r"^[^\s\[]+ \[3\] Newbie: this is my second message", l) for l in console), "chat after verifying: check mark, then level, then name")
check(any(re.match(r"^[^\s\[]+ \[3\] Newbie: I found some diamonds", l) for l in console), "chat keeps showing the new level (100 XP for the rules: level 3)")
check(not any("Newbie: this is my second message" in l for l in console[console.index(next(l for l in console if "this is my second message" in l)) + 1:]), "the duplicate message was not sent")
check("You just said that" in m1, "anti-spam blocks a duplicate message")
check("Slow down a little" in m1, "anti-spam cooldown")
check("Community Reward!" in m1, "community reward after 5 counted messages (test setting)")
check("Community Rewards" in bars, "community progress in the action bar")
check("LEVEL UP!" in m1 and "Next one in" in m1 and "[3]" in m1, "level-up message, in one line (the XP for the rules: level 3)")
check("balance: ⛃ 40 Coins" in m1 or "balance: ⛃ 45 Coins" in m1, "coins: 10 gift + 25 verification + community rewards, shown with the coin symbol")
check("Reward: ⛃ 25 Coins" in m1, "the verification reward shows the coin symbol")
check(len(cmds) > 5 and "rules" in cmds and "spawn" in cmds, "players see PHUWMC commands in tab completion: " + ",".join(sorted(cmds))[:300])
check(not any(":" in c for c in cmds), "no namespaced commands in tab completion")
check(not any(c in cmds for c in ("me", "teammsg", "gamemode", "tp", "give", "op", "plugins", "version", "list")), "vanilla commands hidden from tab completion")
check("trigger" in cmds and "coins" in cmds, "allowed commands (trigger, /coins) stay visible")
_gone = ("serverinfo", "challenge", "challenges", "games", "phuwmccore", "rp", "reload", "rl", "ranks", "teams", "playtimetop", "toptime", "pt", "pttop", "gui", "menus", "hud", "level", "lvl", "lvltop", "leveltop", "xptop", "bal", "balance")
check(not any(c in cmds for c in _gone) and "topplaytime" in cmds, "the retired commands are gone from the command list, /topplaytime is there: " + str([c for c in _gone if c in cmds]))
check(not any(c in cmds for c in ("msg", "tell", "w", "r", "reply", "whisper", "teammsg", "away", "inventories")), "private message commands, /away and /inventories are gone from the command list: " + str([c for c in ("msg", "tell", "w", "r", "reply", "whisper", "teammsg", "away", "inventories") if c in cmds]))
check("Newbie has joined for the first time" not in m2, "rejoining is not a first join again")
check(d.get("ownTag") is True, "players can see their own rank tag (third-person view)")
bd = d.get("board", {})
print("Board:", json.dumps(bd)[:1500])
bt = " | ".join(bd.get("before", []))
check("Leaderboard will update in" in bt and "Wins" in bt and "Global" in bt and "Near You" not in bt, "/board create: the player sees the interactive leaderboard with its Global button")
check(bd.get("areas", 0) >= 1, "the board has a click area for its button")
at = " | ".join(bd.get("after", []))
check("Party" in at and "Click to Toggle" in at, "clicking the button toggles it to Party for that player")
check("Join a party" in at, "the Party view tells a player with no party how to join one")
check("Party" not in " | ".join(bd.get("othersAfter", [])), "another player's board doesn't change when someone else clicks")
check("bottest" in bd.get("list", "") and "removed" in bd.get("removed", "") and bd.get("gone", 1) == 0, "/board list and /board remove (the board disappears)")
check("moved 1.0 up" in bd.get("up", "") and "moved 2.0 east" in bd.get("nudge", "") and "turned 90.0" in bd.get("rotate", ""), "/board up, nudge and rotate: " + " | ".join([bd.get("up", ""), bd.get("nudge", ""), bd.get("rotate", "")])[:400])
check(bd.get("afterMove", 0) >= 1, "the board is drawn again after it moves")
pa = d.get("parea", {})
check("bottestarea" in pa.get("list", "") and "end_rod" in pa.get("list", ""), "/particlearea create from pos1/pos2 and /particlearea set: " + str(pa)[:300])
check(pa.get("particles", 0) > 0, "a particle area sends particles to a player standing in it: " + str(pa.get("particles")))
check("deleted" in pa.get("deleted", "") and "bottestarea" not in pa.get("listAfter", "x"), "/particlearea delete removes it")
check(d.get("tagRides") is True, "the rank tag rides on the player (moves with them, no lag)")
check(d.get("tagRidesAfterTeleport") is True, "after a teleport (/spawn) the rank tag is back on the player")
menus = d.get("menus", [])
print("menus:", json.dumps(menus, ensure_ascii=False)[:3000])
check(len(menus) >= 1 and "Moderation" in menus[0]["title"], "/mod opens the main menu for a Mod")
main = menus[0]["items"] if menus else {}
check(any("Online Players" in v for v in main.values()) and any("Active Bans" in v for v in main.values()), "the main menu has its buttons")
check(not any("Reload" in v for v in main.values()), "a Mod doesn't get the Admin-only settings button")
check(d.get("itemsTaken", 1) == 0, "items can't be taken out of the menu")
check(len(menus) >= 2 and any("Newbie" in v for v in menus[1]["items"].values()), "Online Players lists Newbie")
page = menus[2]["items"] if len(menus) >= 3 else {}
names = " | ".join(page.values())
print("player page:", names)
check(len(menus) >= 3 and "Newbie" in menus[2]["title"], "clicking a head opens that player's page")
check(all(x in names for x in ("Ban", "Mute", "Freeze", "Warn", "Kick")), "a Mod sees ban, mute, freeze, warn and kick for a Guest")
check("Banish" not in names, "a Mod doesn't see Banish (Admins only)")
tail = m2.split("back again everyone")[-1]
check("Unknown or incomplete command" in tail, "a Guest can't use /mod (hidden command)")
check("Please read our rules" not in m2, "verified players are not reminded again")
check(any(re.match(r"^[^\s\[]+ \[\d+\] Newbie: back again everyone", l) for l in console), "the check mark and new level stay after rejoining")
check(any(l.startswith("✔ [3] Newbie") for l in console), "the verified mark is a plain ✔")
raw = "\n".join(r for r in again.get("rawChat", []) if "back again everyone" in r)
print("raw chat:", raw[:1500])
check("Playtime:" in raw and "Joined:" in raw and "Rank:" in raw, "hovering a name in chat shows rank, playtime and join date")
check("Party:" not in raw, "the Party line is left out for a player without a party")
check("/menu profile Newbie" in raw and "/msg Newbie" not in raw, "clicking a name in chat offers their profile (private messages are off)")
staffm = "\n".join(next((s for s in d["sessions"] if s.get("label") == "staff"), {"messages": []})["messages"])
teamtail = m2.split("back again everyone")[-1]
print("team (Newbie):", teamtail[-2500:])
print("team (Staffer):", staffm[-2500:])
check("Party Phuwers created" in staffm, "/party create makes a party")
check("Staffer invited you to the party Phuwers" in teamtail, "/party invite reaches the player, with accept and deny")
check("Newbie joined the party Phuwers" in staffm, "/party accept joins, and the party is told")
check("Phuwers (2/10)" in teamtail and "Leader: Staffer" in teamtail and "Score:" in teamtail, "/party info shows members, leader and score")
traw = "\n".join(r for r in again.get("rawChat", []) if "team chat check" in r)
check("Party:" in traw and "Phuwers" in traw, "the chat hover shows the player's party once they're in one")
check("Teleporting to Staffer in 3 seconds" in teamtail and "Teleported to Staffer" in teamtail, "/party tp counts down 3 seconds, then teleports")
check("-⛃ 1 Coin" in teamtail, "/party tp costs 1 coin, shown with the coin symbol")
check("Your party leader Staffer joined Nano Games" in teamtail, "when a party's leader joins Nano Games, a member on the same server is put in too and told why")
check("#1 Phuwers" in staffm, "/topparties <page> lists the party as text")
check("Newbie left the party Phuwers" in staffm, "/party leave")
check("Type /party disband confirm" in staffm and "The party Phuwers was disbanded" in staffm, "/party disband asks first, then disbands")
check("You're not in a party" in staffm.split("was disbanded")[-1], "after disbanding, the leader is in no party")
print("tag give:", d.get("tagGive"))
alllog = [re.sub(r"^\[[^]]*\]: (\[Not Secure\] )?", "", l.rstrip("\n")) for l in open(sys.argv[2], encoding="utf-8", errors="replace")]
check(any(re.search(r"Build Team Newbie: team chat check$", l) for l in alllog), "a Guest with the Build Team tag shows it (as words, no pack) before their name")
check(any(re.search(r"Build Team MOD Staffer: build team hello$", l) for l in alllog), "a Mod with the Build Team tag shows it to the left of their rank tag")
hud = d.get("hud", {})
side = "\n".join(hud.get("sidebar", []))
print("hud:", json.dumps({k: (v[:6] if isinstance(v, list) else v) for k, v in hud.items()}, ensure_ascii=False)[:2500])
check(all(w in side for w in ("Now playing", "Coins", "Stars", "Level")) and re.search(r"\[\d+\]", side) and not re.search(r"%[a-z_]+%", side), "the sidebar shows the game now playing, coins, stars and the level in words without the pack, placeholders filled in")
check(any("NANO GAMES" in t for t in hud.get("sidebar", [])[:2]) and "%logo" not in side, "the sidebar title is NANO GAMES in words without the pack")
check(any("Level" in b and "bar" in b for b in hud.get("bossbars", [])), "a boss bar from hud.yml shows, with placeholders")
check(hud.get("sidebarRemoved") is True and any("sidebar" in m and "hidden" in m for m in hud.get("messages", [])), "switching the sidebar off hides it")
own = d.get("ownToggle", {})
print("own tag toggle:", json.dumps(own, ensure_ascii=False))
check(own.get("afterOff") is True and own.get("afterRejoin") is True and any("Unknown or incomplete" in m for m in own.get("messages", [])), "/nametag is gone (an unknown command), and the automatic nametag stays")
otext = own.get("text") or ""
check("MOD" in otext and "Staffer" in otext and otext.index("MOD") < otext.index("Staffer"), "the nametag shows the rank tag, and the player's name under it: " + otext[:120])
check(re.search(r"\[\d+\]", otext) and otext.index("[") < otext.index("MOD") and "Build Team" not in otext, "the nametag has the level before the rank, and no extra tags: " + otext[:120])
teams = [t for s in d["sessions"] for t in (s.get("nameTeam") or [])]
print("name team packets:", teams[:5])
check(any(str(t.get("visibility")).lower() == "never" for t in teams) and any("Staffer" in (t.get("players") or []) or "Newbie" in (t.get("players") or []) for t in teams), "Minecraft's own name is hidden (a 'never' name tag team), so the name isn't shown twice")
flow = d.get("modFlow", [])
print("moderation flow:", json.dumps(flow, ensure_ascii=False)[:4000])
def menu(i):
    return flow[i] if len(flow) > i and isinstance(flow[i], dict) and "items" in flow[i] else {"title": "", "items": {}}
def items(i):
    return " | ".join(menu(i)["items"].values())
check(not any("missing" in f or "error" in f for f in flow), "every button of the mute / unmute / warn flow was found and clicked")
check("1 hour" in items(0) and "Longer" in items(0) and "Shorter" in items(0), "Mute opens the duration picker at 1 hour, with Shorter and Longer")
check("Over your limit" in items(0) and "Permanent" in items(0), "a Mod sees durations over their 7-day mute limit as locked")
check("6 hours" in items(1), "Longer moves the duration up to 6 hours")
check("Spamming" in items(2) and "Type a reason" in items(2), "the reason picker has ready-made reasons and a Type a reason button")
check("6 hours" in items(3) and "Temporary" in items(3) and "Spamming" in items(3) and "Confirm" in items(3), "the review screen shows the duration (temporary) and reason before Confirm")
check("Unmute" in items(4), "after confirming, the player page shows Unmute")
check("Confirm Unmute" in items(5), "Unmute has its own review screen")
check("Mute" in items(6) and "Unmute" not in items(6), "after unmuting, Mute is back")
check("Breaking the rules" in items(7), "Warn goes straight to the reason picker (no duration)")
check("Confirm" in items(8) and "Breaking the rules" in items(8), "the warning is reviewed before it's given")
import sqlite3
try:
    db = sqlite3.connect("plugins/PHUWMC/data/phuwmc.db")
    rows = db.execute("select type, reason, via, expires - created, ended is not null, actor_name from punishments where name='Newbie' order by id").fetchall()
except Exception as e:
    rows = [("error", str(e))]
print("Newbie's punishments:", rows)
check(any(r[0] == "mute" and r[1] == "Spamming" and r[2] == "gui" and r[3] == 6 * 3600 * 1000 and r[4] and r[5] == "Staffer" for r in rows), "the menu mute is in the same history as commands: 6 hours, Spamming, by Staffer, marked 'gui', then lifted")
flow2 = d.get("modFlow2", [])
print("moderation flow 2:", json.dumps(flow2, ensure_ascii=False)[:3000])
check(not any("missing" in f or "error" in f for f in flow2), "freeze, unfreeze, kick, ban and unban were all clicked through the menus")
check("Advertising" in (d.get("expectedKick") or ""), "the menu kick disconnects the player and shows the reason")
check(any(r[0] == "freeze" and r[1] == "Griefing" and r[2] == "gui" and r[4] for r in rows), "menu freeze (then unfreeze) is in the history")
check(any(r[0] == "kick" and r[1] == "Advertising" and r[2] == "gui" for r in rows), "menu kick is in the history")
check(any(r[0] == "ban" and r[1].startswith("Cheating") and r[2] == "gui" and r[3] == 3600 * 1000 and r[4] for r in rows), "menu ban (1 hour, within a Mod's 1-day limit), then unban, is in the history")
check(any(r[0] == "warn" and r[1] == "Breaking the rules" and r[2] == "gui" for r in rows), "the menu warning is in the history, marked 'gui'")
check(any("You were muted" in x or "muted" in x.lower() for x in m2.split("back again everyone")[-1].splitlines()), "Newbie is told about the mute")
heard = d.get("soundPackets", [])
amb = [s for s in heard if s.get("category") in (8, "ambient")]
print("sound categories:", sorted(set(str(s.get("category")) for s in heard)))
print("ambient sound packets:", len(amb), amb[:5], "of", len(heard))
check(sum(1 for s in amb if abs(float(s.get("volume", 0)) - 0.5) < 0.01) >= 3, "an ambient sound plays again and again to a player in its world")
# The far-away one would come from x=10000 (positions are sent x8).
check(not any(abs(float(s.get("x", 0))) > 5000 for s in amb), "an ambient sound at a far-away spot isn't heard")
fly = d.get("fly", {})
print("fly:", json.dumps(fly, ensure_ascii=False))
check(fly.get("before") is False and fly.get("on") is True, "/fly lets a Mod fly in Survival")
check(fly.get("afterTeleport") is True, "flight stays after a teleport (/spawn)")
check(fly.get("kill") is not None, "the test could kill the bot through RCON")
check(fly.get("afterDeath") is True, "flight comes back after dying and respawning")
check(fly.get("afterGamemode") is True, "flight comes back after /gmsp then /gms")
check(fly.get("afterRejoin") is True, "flight is restored after rejoining")
check(any("Flight enabled" in m for m in fly.get("messages", [])), "/fly says flight is enabled (the message used to be missing)")
check(fly.get("off") is False and any("Flight disabled" in m for m in fly.get("messages", [])), "/fly again turns it off (one /fly, not two)")

# ---- Gameplay (gameplay-bot.js) ----
log = open(sys.argv[2], encoding="utf-8", errors="replace").read()
def load(f):
    try:
        return json.load(open(f))
    except Exception as e:
        return {"errors": ["no %s: %s" % (f, e)], "players": {}, "rcon": {}}
ga, gb = load("gameplay-a.json"), load("gameplay-b.json")
log2 = open("console2.log", encoding="utf-8", errors="replace").read() if __import__("os").path.exists("console2.log") else ""
P = lambda d, n: d.get("players", {}).get(n, {"messages": [], "actionbars": [], "commands": []})
msgs = lambda d, n: "\n".join(P(d, n)["messages"])
bars = lambda d, n: "\n".join(P(d, n)["actionbars"])
near = lambda p, x, z, r=1.5: bool(p) and abs(p["x"] - x) <= r and abs(p["z"] - z) <= r
print("gameplay A errors:", ga["errors"], "B errors:", gb["errors"])
for n in ("Sleeper", "Walker", "Staffer"):
    print(n, "messages:", P(ga, n)["messages"][-40:])
    print(n, "action bars:", P(ga, n)["actionbars"][-15:])
print("phase B Walker:", P(gb, "Walker")["messages"][-30:])
print("results A:", {k: v for k, v in ga.items() if k not in ("players", "rcon")})
print("results B:", {k: v for k, v in gb.items() if k not in ("players", "rcon")})
print("rcon A:", ga.get("rcon")); print("rcon B:", gb.get("rcon"))
check(ga.get("slept") is True, "a bot gets into a bed at night")
check(bool(re.search(r"\[Sleep\] Sleeper is sleeping in world: 1 of 1 needed \(3 counted\)", log)), "multiplayer sleep counts the Overworld players: 1 of 3 is enough at 25%")
check(bool(re.search(r"\[Sleep\] The night was skipped in world \(1 of 3 sleeping\); rain and thunder cleared", log)), "1 of 3 players sleeping skips the night, and the rain is cleared")
wt = " ".join(ga.get("rcon", {}).get("weathertime", []))
check("The weather is now cycle" in wt and "The time is now cycle" in wt, "/setweather cycle and /settime cycle give Minecraft its own weather and day back: " + wt[:200])
# (The bot reads a message's pieces out of order, so look for each piece in the same action bar.)
told = lambda n: any("Sleeper" in b and "is sleeping" in b and "(1/1)" in b for b in P(ga, n)["actionbars"])
check(told("Walker") and told("Staffer"), "other players are told who sleeps and how many are needed")
check("Enough players slept" in msgs(ga, "Walker"), "everyone is told the night was skipped")
mw = msgs(ga, "Walker")
check("Home base set" in mw, "/home set saves a home")
check("You already have 1/1 homes" in mw, "a Guest can't have more than 1 home")
check("list is a command word" in mw, "home names can't be command words")
check("Home two set" in mw and "Home three set" in mw and "You already have 3/3 homes" in mw, "a Patron may have 3 homes, and no more")
check(near(ga.get("afterHome"), 3.5, -0.5) and "Welcome home" in mw, "/home <name> teleports to the saved home")
check(bool(re.search(r"Go back to world 40, -60, 40 for .{0,3}5 Coins", mw)), "/back shows the place and its 5-coin cost first")
check("already teleporting" in mw, "confirming twice doesn't start a second teleport")
check(near(ga.get("afterBack"), 40.5, 40.5) and "Back where you were" in mw, "/back confirm returns to where the last teleport started, after the countdown")
cb = re.findall(r"(\d+) Coins?", " ".join(ga.get("rcon", {}).get("back", [])))
print("coins before/after/after cancel:", ga.get("coinsBefore"), "|", ga.get("coinsAfter"), "|", ga.get("coinsAfterCancel"))
nums = lambda s: [int(x) for x in re.findall(r"(\d+) Coins?", s or "")]
before, after, cancel = nums(ga.get("coinsBefore")), nums(ga.get("coinsAfter")), nums(ga.get("coinsAfterCancel"))
check(bool(before and after) and before[0] - after[0] == 5, "/back takes 5 coins when it happens")
check("you moved. No coins were taken" in mw and bool(after and cancel) and after[0] == cancel[0], "moving during the countdown cancels /back, and no coins are taken")
check("wants to teleport to you" in msgs(ga, "Sleeper") and near(ga.get("afterTpa"), (ga.get("sleeperPos") or {}).get("x", 99), (ga.get("sleeperPos") or {}).get("z", 99)), "/tpa + /tpaccept teleports the asker to the other player")
check((ga.get("tpaRequestSounds") or 0) >= 1, "the player who gets a /tpa request hears a sound (tpa.yml request-sound, the XP pickup)")
check(ga.get("tpaBlockedSounds") == 0, "no sound when requests are turned off (/tptoggle)")
check("denied your request" in msgs(ga, "Sleeper"), "/tpdeny tells the asker")
check("isn't taking teleport requests" in mw, "/tptoggle stops requests")
check("tp" not in P(ga, "Walker")["commands"] and "Unknown or incomplete command" in mw, "/tp is hidden from and refused to non-staff")
check("tp" in P(ga, "Staffer")["commands"], "Mods see /tp in their command list")
check(near(ga.get("staffAfterTp"), 20.5, -20.5), "a Mod's /tp works (no countdown, no cost)")
check(ga.get("tpButton") is True and near(ga.get("staffAfterGui"), (ga.get("walkerPos") or {}).get("x", 99), (ga.get("walkerPos") or {}).get("z", 99)), "the moderation profile's Teleport button takes the Mod to the player")
g = ga.get("grave") or {}
check(bool(g) and g.get("items") == 65, "dying makes a grave with all the items (65)")
check("Test passed" in (ga.get("graveBlock") or ""), "the grave is a block where the player died")
check("Only they can open it" in msgs(ga, "Sleeper") and "Test passed" in (ga.get("graveBlockAfterOther") or ""), "another player can't open someone's grave")
check("Your items are safe in a grave at" in mw, "the player is told where their grave is")
mb = msgs(gb, "Walker")
check("Test passed" in (gb.get("graveBlockAfterRestart") or ""), "the grave is still there after a restart")
check(any("Walker's grave" in t for t in gb.get("nameAbove") or []), "the dead player's name shows above the grave (after a restart too)")
check("base" in mb and "two" in mb and "three" in mb, "homes are kept across a restart")
check("Go back to" in mb, "the /back place is kept across a restart")
sw = gb.get("sword") or ""
check("Grave Test Blade" in sw and "sharpness" in sw and "line one" in sw, "collecting the grave gives back the items exactly (name, lore, enchantment)")
check("64" in (gb.get("cobble") or ""), "every item comes back (64 cobblestone)")
check("You got your items back" in mb and "Test passed" not in (gb.get("graveBlockAfterCollect") or "Test passed"), "the grave goes once it's collected")
check(all("Test passed" in (x or "") for x in gb.get("lit") or [None]), "a staircase-shaped frame (with crying obsidian) lights as a Nether portal")
check(not any("Test passed" in (x or "") for x in gb.get("leaky") or []), "a frame with a gap does not light")
st = P(ga, "Staffer").get("sidebarTitles") or []
print("Staffer sidebar titles:", st[:4], "lines:", (P(ga, "Staffer").get("sidebar") or [])[:12])
check(any("NANO GAMES" in t and "\n" not in t for t in st), "the sidebar title is NANO GAMES in words, one line")
th = P(ga, "Staffer").get("tabHeader") or ""
print("Staffer tab header:", repr(th[:200]))
check(th.strip() != "" and "%logo" not in th and not any(0xE000 <= ord(ch) <= 0xF8FF for ch in th), "the tab list header is plain text (no logo picture, no %logo%)")
check("NANOGAMES" in th and "Online" in th and "Now playing" in th and "Welcome" not in th and "%" not in th, "the tab list header: name, online and now playing, in words without the pack: " + repr(th[:200]))
def private_use(text):
    return any((0xE000 <= ord(ch) <= 0xF8FF) or (0xF0000 <= ord(ch) <= 0xFFFFD) or (0x100000 <= ord(ch) <= 0x10FFFD) for ch in text)
nb = P(ga, "Newbie")
declined = "\n".join(nb.get("sidebarTitles") or []) + "\n" + "\n".join(nb.get("sidebar") or []) + "\n" + (nb.get("tabHeader") or "") + "\n" + "\n".join(nb.get("actionbars") or [])
check(not private_use(declined) and ":clock:" not in declined and ":users:" not in declined,
      "nobody gets private-use characters or raw shortcodes in the HUD")
check(any("nano.label_now_playing_6f7787" in l and "Now playing" in l for l in P(ga, "Staffer").get("sidebar") or []), "a label of the sidebar is a picture of the pack with its words behind it")
tn = P(ga, "Walker").get("tabNames") or []
print("tab names Walker saw:", [t[:60] for t in tn[-8:]])
check(any("Staffer" in t and "MOD" in t and re.search(r"\[\d+\]", t) for t in tn) and not any("Build Team" in t for t in tn), "the tab list shows Staffer's level and rank in words, and no extra tags")
check("Test passed" in (gb.get("pigInNether") or ""), "an animal goes through the custom portal to the Nether (vanilla travel)")
check("Test passed" in (gb.get("portalStill") or ""), "the custom portal stays after being used")
check(bool(re.search(r"\[Portals\] Walker lit a 6-block custom Nether portal", log2)), "lighting a custom portal is logged")
check(bool(re.search(r"\[Challenges\] Jumper won 'whale' \(What is the largest animal on Earth\?\): 15 XP and 7 Coins", log2)), "the first correct answer in chat wins the challenge and pays 15 XP and 7 coins")
check(len(re.findall(r"\[Challenges\] Jumper won 'whale'", log2)) == 1, "one question pays one winner once")
check(bool(re.search(r"\[Announcements\] 'challenge'", log2)), "the question and the winner are announced through the announcements module")
try:
    su = json.load(open("setup-bot.json"))
except Exception as e:
    su = {"error": str(e)}
check(su.get("guestRefused") is True, "arena guide: /minigames setup is refused for a player who isn't an admin")
check(su.get("started") is True and su.get("step1") is True and su.get("stickGiven") is True and su.get("heldStick") is True,
      "arena guide: /minigames setup sumo <name> creates the arena, gives the setup stick and asks for the first corner")
check(su.get("nextNeedsCorners") is True and su.get("nextNeedsPoints") is True, "arena guide: it does not go on without the corners, or without the points the game needs")
check(su.get("corner1") is True and su.get("step2") is True and su.get("box") is True and su.get("step3") is True,
      "arena guide: two corners make the box (11 x 7 x 11 here) and the next step asks for where player 1 starts")
check(su.get("stickSetsPoint") is True, "arena guide: a right click with the setup stick sets the point where the admin stands")
check(su.get("point2") is True and su.get("offersNext") is True, "arena guide: with the points the game needs set, it offers the next step and still takes more")
check(su.get("undone") is True and "spawn points: 1" in (su.get("afterUndo") or "") and su.get("point2Again") is True,
      "arena guide: back undoes the last point: " + str(su.get("afterUndo"))[:160])
check(su.get("saved") is True and su.get("ready") is True and "open for matches" in (su.get("info") or ""),
      "arena guide: the last step saves the blocks and opens the arena: " + str(su.get("info"))[-200:])
check(su.get("stickGone") is True and su.get("stickGoneAfterCancel") is True, "arena guide: the setup stick is taken back when the guide ends or is cancelled")
check(su.get("cancelled") is True and "guide2" in (su.get("info2") or ""), "arena guide: cancel keeps what was set")
check(su.get("stickAgain") is True, "arena guide: /minigames setup stick gives a lost stick again")
check(su.get("resumed") is True and su.get("jumped") is True, "arena guide: an unfinished arena is carried on with where it was left, and a step can be gone to by name")
check(su.get("ringBox") is True and su.get("clickPoint") is True and "spawn points: 1" in (su.get("clickInfo") or ""),
      "map tools: a right click on a block with the setup stick puts the point on that block: " + str(su.get("clickInfo"))[-160:])
check(su.get("ring") is True and "spawn points: 4" in (su.get("ringInfo") or "") and su.get("ringTooTight") is True,
      "map tools: /minigames setup ring 4 4 places four spawn points; a radius under one block is refused: " + str(su.get("ringInfo"))[-160:])
check(su.get("ringUndone") is True and "spawn points: 1" in (su.get("ringUndoInfo") or "") and su.get("ringReady") is True,
      "map tools: back undoes the whole ring (the point that was there before is back), and the arena finishes: " + str(su.get("ringUndoInfo"))[-160:])
check(su.get("changedTold") is True and "not saved" in (su.get("arenasUnsaved") or "") and "Test passed" in (su.get("blockGone") or ""),
      "map tools: breaking a block in a saved arena tells the builder and takes the arena out of the games: " + str(su.get("arenasUnsaved"))[-200:])
check(su.get("putBack") is True and "Test passed" in (su.get("blockBack") or "") and "not saved" not in (su.get("arenasSavedAgain") or "not saved"),
      "map tools: /minigames reset puts the saved blocks back and the arena is in the games again")
check(su.get("editing") is True and "not saved" in (su.get("arenasEditing") or "") and su.get("done") is True,
      "map tools: /minigames edit takes the arena out of the games, /minigames done saves it and puts it back")
check(su.get("undo") is True and "Test passed" in (su.get("undoBlock") or ""), "map tools: /minigames undo goes back to the save before the last one, in the world too")
check(su.get("wandGiven") is True and su.get("wandMenu") is True, "placement wand: /wand gives it, and a right click on a block opens the menu of what to place: slot " + str(su.get("wandSlot")))
check(su.get("boardPlaced") is True and "board1" in (su.get("boards1") or "") and "305 -60 305" in (su.get("boards1") or ""),
      "placement wand: picking Leaderboard places a board on the clicked block: " + str(su.get("boards1"))[-120:])
check("303 -60 304" in (su.get("boards2") or ""), "placement wand: a left click on another block moves the board there: " + str(su.get("boards2"))[-120:])
check(su.get("padPlaced") is True and "Test passed" in (su.get("padBlock") or ""), "placement wand: picking Launch pad puts the plate on the clicked block")
check(su.get("wandAway") is True and su.get("wandGone") is True, "placement wand: /wand again puts it away")
print("setup bot errors:", su.get("errors"), su.get("error"))
try:
    pk = json.load(open("parkour-bot.json"))
except Exception as e:
    pk = {"errors": [str(e)], "checks": {}, "seen": {}}
PKC = pk["checks"]
print("parkour bot:", pk["errors"], pk["seen"])
check(PKC.get("stick") and PKC.get("setup") and PKC.get("done"), "parkour: /parkour setup gives a stick, plates are clicked in order, and it opens")
check(PKC.get("labels") and PKC.get("removed"), "parkour: words float above every plate, and go when it is removed")
check(PKC.get("startFirst") and PKC.get("missed"), "parkour: it begins at the start, and no checkpoint can be left out")
check(PKC.get("items") and PKC.get("itemsGone") and PKC.get("bar"), "parkour: the clock and the items while running, and only the bed afterwards")
check(PKC.get("checkpoints") and PKC.get("finish"), "parkour: every checkpoint has its time, and the first finish pays")
check(PKC.get("fell"), "parkour: falling brings back to the last checkpoint: " + str(pk["seen"].get("fell")))
check(PKC.get("faster") and PKC.get("record"), "parkour: a faster run is the new best, compared at each checkpoint, and a record is announced: " + str(pk["seen"].get("times")))
check(PKC.get("bed") and PKC.get("bedGone"), "parkour: the red bed leaves for spawn, and goes with them: " + str(pk["seen"].get("bed")))
check(PKC.get("noCheating"), "parkour: a teleport ends the run")
check(PKC.get("top") and PKC.get("board") and PKC.get("reset"), "parkour: /parkour and the leaderboard show the fastest runs, and staff can remove a time")
try:
    ch = json.load(open("challenge-bot.json"))
except Exception as e:
    ch = {"error": str(e), "messages": []}
print("challenge bot:", {k: v for k, v in ch.items() if k != "messages"})
print("challenge messages:", ch.get("messages"))
check(ch.get("saw") is True and any("largest animal" in m for m in ch.get("messages") or []), "the question is asked in chat")
check(ch.get("bossBars") == 0, "the challenge is not shown on a boss bar")
check("largest animal" in (ch.get("status") or ""), "/phuwmc challenge shows the open question")
check(ch.get("wrongIgnored") is True, "a wrong answer, or the answer inside a longer sentence, does not win")
check(ch.get("mutedIgnored") is True, "a muted player's answer does not win: " + str(ch.get("muted"))[:80])
check(ch.get("wonIt") is True, "the right answer wins whatever its capitals, spacing and full stop (BLUE   Whale.), and in any game mode (creative here)")
check(ch.get("winsAfterRepeat") == 1, "answering again after the win does nothing")
check(ch.get("coinGlyph") is True, "the coin reward in the winner line uses the coin symbol ⛃, like /coins")
check(ch.get("coinFallback") is True, "the coin symbol is the plain ⛃, never a private-use character")
check(ch.get("denied") is True, "a Guest is refused /phuwmc challenge start, stop and reload")
check(ch.get("autoStarted") is True, "a question is asked on its own after the configured delay")
check(ch.get("timedOut") is True, "when nobody answers in time the challenge ends and the answer is shown")
check(bool(re.search(r"What is \d+ [+x-] \d+\?", ch.get("mathAsked") or "")), "/phuwmc challenge start math asks a made-up sum: " + str(ch.get("mathAsked"))[:80])
check(ch.get("commandRan") is True or "won the command reward" in log2, "a command reward runs once, as console, for the winner")
# ---- Music (music-bot.js) ----
try:
    mu = json.load(open("music-bot.json"))
except Exception as e:
    mu = {"errors": ["no music-bot.json: %s" % e]}
print("music bot errors:", mu.get("errors"))
check("2 song" in (mu.get("reload") or "") and "could not be read" in (mu.get("reload") or ""), "/music reload reads the .nbs files in plugins/PHUWMC/music/ and counts the broken one: " + (mu.get("reload") or "")[:200])
check("bot_song_one" in (mu.get("list") or "") and "Bot Song One" in (mu.get("list") or "") and "broken.nbs" in (mu.get("list") or ""), "/music list shows each song (id, title, author, length) and why a file can't be read: " + (mu.get("list") or "")[:400])
check((mu.get("alphaCount") or 0) > 50, "lobby music plays to a player as note block sounds (record category): %s notes in 9 s" % mu.get("alphaCount"))
mg = mu.get("medianGapMs")
check(mg is not None and 70 <= mg <= 130, "notes keep the song's tempo (10 ticks a second = 100 ms apart): median gap %s ms" % mg)
check((mu.get("inStepOf") or 0) > 20 and mu.get("inStep") == mu.get("inStepOf"), "two players in the lobby hear the same notes in step: %s of %s" % (mu.get("inStep"), mu.get("inStepOf")))
check(mu.get("gammaInStep") is True, "a player who joins mid-song hears it from where it is, in step with the others (joined after %s ms, first notes %s)" % (mu.get("gammaJoinedAfterMs"), (mu.get("gammaFirst") or [])[:2]))
check(mu.get("betaWhileOff") == 0 and (mu.get("alphaWhileBetaOff") or 0) > 10, "/music off stops it for that player only (%s heard while off, the other player %s)" % (mu.get("betaWhileOff"), mu.get("alphaWhileBetaOff")))
check(mu.get("betaHalfVolume") is not None and abs(mu.get("betaHalfVolume") - 0.5) < 0.02 and abs((mu.get("alphaVolume") or 0) - 1.0) < 0.02, "/music volume 50 halves it for that player only: %s vs %s" % (mu.get("betaHalfVolume"), mu.get("alphaVolume")))
check(mu.get("netherPitches") == [2.0], "in a world with its own music (music.yml worlds), that song plays and the lobby's doesn't: %s" % mu.get("netherPitches"))
check((mu.get("netherBursts") or 0) >= 2, "when a song ends, the playlist plays the next one after the gap: %s plays in 6 s" % mu.get("netherBursts"))
check((mu.get("backInLobby") or 0) > 5, "back in the lobby, its music plays again: %s notes" % mu.get("backInLobby"))
check("0 song" in (mu.get("reloadAfter") or ""), "the test songs are removed again: " + (mu.get("reloadAfter") or "")[:120])

# ---- Menus (menu-bot.js) ----
try:
    mb_ = json.load(open("menu-bot.json"))
except Exception as e:
    mb_ = {"errors": ["no menu-bot.json: %s" % e], "plain": {}, "artist": {}}
MP, MA = mb_.get("plain") or {}, mb_.get("artist") or {}
def items(snap):
    return (snap or {}).get("items") or {}
def has(snap, text):
    return any(text in v for v in items(snap).values())
def pua(text):
    return any(0xE000 <= ord(ch) <= 0xF8FF for ch in text or "")
check(not mb_.get("errors"), "the menu bots ran without errors " + str(mb_.get("errors")))
main = MP.get("main") or {}
check("Nano Games" in main.get("title", "") and "Menu" in main.get("title", ""), "/menu opens the main menu")
check(not pua(main.get("title", "")) and not pua(" ".join(items(main).values())), "a player without the pack gets no private-use characters in a menu (plain symbols instead)")
check(all(has(main, t) for t in ("Play Nano Games", "Games", "Cosmetics", "Friends", "Party", "Leaderboards", "Settings")) and not any(has(main, t) for t in ("Travel", "Homes", "AFK", "Statistics")), "the main menu is short: play first, and one button for each thing players use " + str(items(main))[:300])
check("Plain" in items(main).get("4", "") and re.search(r"Coins [45]0\b", items(main).get("4", "")) is not None and "Playtime" in items(main).get("4", ""), "the profile button shows the viewer's own name, coins and playtime")
check("Party" not in items(main).get("4", ""), "a line whose value is empty is left out (no 'Party' line without a party)")
check("stained_glass_pane" in ((main.get("raw") or {}).get("0") or ""), "without the pack, the menu is framed with glass panes")
check(not has(main, "Staff"), "the Staff button is hidden from a Guest")
check("Settings" in (MP.get("travel") or {}).get("title", "") and all(has(MP.get("travel"), t) for t in ("Sidebar", "Rules", "Help", "Server", "Back")), "a button opens its menu, which has a Back button; the rules, help and server are in Settings")
check("Menu" in (MP.get("backToMain") or {}).get("title", ""), "Back returns to the menu you came from")
check("Richest" in (MP.get("richest") or {}).get("title", "") and has(MP.get("richest"), "#1") and has(MP.get("richest"), "Artist"), "the coins leaderboard lists real balances (Artist first)")
check(has(MP.get("settings"), "Now ON") and has(MP.get("sidebarOff"), "Now OFF") and has(MP.get("sidebarOff"), "Click to switch on") and has(MP.get("sidebarOn"), "Now ON"),
      "settings: a click switches the setting, and its picture and switch show ON or OFF")
sc_ = [m for m in MP.get("settingsChat") or [] if "Announcement" not in m and m.strip()]   # the test server's timed announcements can land here
check(MP.get("settingsChat") is not None and sc_ == [], "settings are switched without chat messages: " + str(sc_)[:200])
check("Artist" in (MP.get("profileOther") or {}).get("title", "") and has(MP.get("profileOther"), "Pay") and not has(MP.get("profileOther"), "Teleport request") and not has(MP.get("profileOther"), "Message") and not has(MP.get("profileOther"), "all your statistics"), "/profile <player> shows that player, with the buttons for someone else")
check(has(MP.get("profileSelf"), "all your statistics") and has(MP.get("profileSelf"), "Minigame stats") and not has(MP.get("profileSelf"), "Message"), "your own profile has your buttons, not Message or Pay")
check("Statistics" in (MP.get("stats") or {}).get("title", "") and has(MP.get("stats"), "Deaths"), "the statistics menu opens from the profile")
check(len(items(MP.get("rules"))) >= 3 and has(MP.get("rules"), "Read and accept"), "the rules menu lists the rules from rules.yml")
cp_ = MP.get("clickProfile") or {}
check("Artist" in cp_.get("title", "") and has(cp_, "Minigame stats") and not has(cp_, "AFK score") and has(cp_, "Games played") and has(cp_, "Create a party first"),
      "right-clicking a player opens their profile, with their statistics: " + str(cp_.get("title") or cp_)[:120])
ca_ = MP.get("clickArena") or ["", {}, ""]
check("Artist" in (ca_[1] or {}).get("title", ""), "right-clicking a player opens their profile in a world with an arena in it too: " + str([ca_[0], (ca_[1] or {}).get("title"), ca_[2]])[:300])
check((MP.get("clickHit") or {}).get("closed") is True, "a left click (a hit) opens nothing: " + str(MP.get("clickHit"))[:120])
check(has(MP.get("inviteCan"), "Invite to your party") and has(MP.get("inviteSent"), "Invite sent") and not has(MP.get("inviteSent"), "Invite to your party")
      and any("Invited Artist" in m for m in MP.get("inviteChat") or []),
      "a party leader gets an Invite button on another player's profile; clicking it sends the invite")
check(any("already has an invite" in m for m in MP.get("inviteChat") or []), "a second invite to the same player is refused")
check(has(MP.get("inviteSame"), "In your party") and not has(MP.get("inviteSame"), "Invite to your party"), "once they have joined, the profile shows them as in your party")
_fc = MP.get("friendChat") or {}
check(has(MP.get("friendAdd"), "Add as a friend") and has(MP.get("friendSent"), "Asked to be friends") and any("Plain wants to be your friend" in m for m in _fc.get("artist") or []) and has(MP.get("friendRequests"), "1 request"),
      "friends: asked from a player's menu, which then says so; the other player is told and finds the request in /friends: " + str(_fc)[:300])
check(has(MP.get("friendYes"), "Your friend") and has(MP.get("friendList"), "Artist") and has(MP.get("friendOne"), "Remove") and any("You and Artist are friends now" in m for m in _fc.get("plain") or [])
      and any("You and Plain are friends now" in m for m in _fc.get("artist") or []) and has(MP.get("friendGone"), "No friends here yet"),
      "friends: once accepted both are told, they are on each other's list, and either can end it: " + str((MP.get("friendList") or {}).get("items"))[:300])
tn_, tm_, tg_ = MP.get("teamNone") or {}, MP.get("teamMine") or {}, MP.get("teamGone") or {}
check("Parties" in tn_.get("title", "") and has(tn_, "No party yet") and has(tn_, "Create a party") and not has(tn_, "Disband"),
      "/party opens the parties menu: without a party it offers to create one")
check("Parties" in tm_.get("title", "") and has(tm_, "Menuers") and has(tm_, "Leader") and has(tm_, "Invite a player") and has(tm_, "Disband the party") and not has(tm_, "Create a party"),
      "/party as a leader shows the party, its members with their role, and the leader's buttons")
check(has(tg_, "No party yet") and not has(tg_, "Menuers"), "after disbanding, the parties menu is back to having no party")
check("Rules" in (MP.get("rulesCommand") or {}).get("title", "") and has(MP.get("rulesStillOpen"), "Read and accept"),
      "/rules opens the rules menu, and opening it does not accept the rules")
tl_ = lambda k: (MP.get(k) or {}).get("title", "")
check("Longest played" in tl_("cmdTopTime") and "Top parties" in tl_("cmdTopTeams"),
      "/topplaytime and /topteams open their leaderboard menus: " + " | ".join([tl_("cmdTopTime"), tl_("cmdTopTeams")])[:200])
check("Settings" not in tl_("cmdOptions"), "/options is gone: settings are in /menu: " + tl_("cmdOptions")[:80])
check(MP.get("rulesClosed") is True, "accepting the rules closes the rules menu")
check(has(MP.get("rulesAfter"), "Rules accepted") and not has(MP.get("rulesAfter"), "Read and accept") and any("Verified!" in m for m in MP.get("acceptChat") or []),
      "the Read and accept button verifies the player and the menu then shows the rules as accepted: " + str(MP.get("acceptChat"))[:160])
check(not has(main, "Ranks"), "the main menu has no Ranks button")
check("join" in cmds and not any(c in cmds for c in ("minigames hub",)), "/join is a command")
_sl = MP.get("statsList") or {}
check("Minigame stats" in _sl.get("title", "") and has(_sl, "Pillars of Fortune") and has(_sl, "Sumo") and has(_sl, "Build Battle"),
      "/stats lists every minigame: " + str(_sl.get("title")))
check("Pillars stats" in (MP.get("statsPillars") or {}).get("title", "") and has(MP.get("statsPillars"), "Win rate") and has(MP.get("statsPillars"), "Kills"),
      "clicking a game shows its own stats page: " + str((MP.get("statsPillars") or {}).get("title")))
check("Minigame stats" in (MP.get("statsBack") or {}).get("title", "") and "Sumo stats" in (MP.get("statsSumo") or {}).get("title", "") and has(MP.get("statsSumo"), "Knock-outs"),
      "Back returns to the list, and Sumo's page calls kills knock-outs")
check("Minigame stats" in (MP.get("profileStats") or {}).get("title", ""), "Minigame stats on the profile opens the same list")
_rc, _rs = " | ".join(MP.get("reportChat") or []), " | ".join(MP.get("reportStaff") or [])
check(has(MP.get("reportList"), "Artist") and not has(MP.get("reportList"), "Plain") and "Report a player" in (MP.get("reportList") or {}).get("title", ""), "/report opens the list of the other players online")
check("You reported Artist" in _rc and "Try again in" in _rc and "can't report yourself" in _rc, "a report is confirmed to the reporter; a second one straight away and reporting yourself are refused: " + _rc[:200])
check("REPORT" in _rs and "Plain" in _rs and "he broke my house and took the door" in _rs, "staff are told about a new report at once: " + _rs[:200])
check(has(MP.get("modMain"), "Player Reports") and has(MP.get("modMain"), "1 waiting"), "/mod shows the reports waiting")
check(has(MP.get("modReports"), "he broke my house") and has(MP.get("modReports"), "Reported by: Plain"), "the report is listed in /mod with who sent it and what they wrote")
check(has(MP.get("modReportsHandled"), "No open reports"), "a right click marks a report handled and it leaves the list")
check(MP.get("itemsBefore", 0) > 0 and MP.get("hiddenOpen") == 0 and MP.get("hiddenAfterClick") == 0 and MP.get("itemsBack", 0) == MP.get("itemsBefore") and "stone" in str(MP.get("itemsServer")),
      "while a menu is open the player's own items are hidden on their screen (also after a click), they come back when it closes, and the server never lost them: "
      + str([MP.get("itemsBefore"), MP.get("hiddenOpen"), MP.get("hiddenAfterClick"), MP.get("itemsBack"), str(MP.get("itemsServer"))[:80]]))
check("can't hide the player's items" not in log2, "hiding items works on this server version (no fallback warning)")
check("Menu" in (MP.get("phuwmcPlain") or {}).get("title", ""), "/phuwmc opens the server menu for a player")
_adm = MP.get("admin") or {}
check("admin" in _adm.get("title", "").lower() and has(_adm, "graves") and has(_adm, "minigames") and has(_adm, "Reload everything"), "/phuwmc opens the admin menu for an admin: every module and Reload everything: " + str(_adm.get("title")))
def _mod(snap, id_):
    return next((v for v in items(snap).values() if v.startswith(id_) or (" " + id_ + " ") in (" " + v.replace("\n", " ") + " ")), "")
check("OFF" in _mod(MP.get("adminOff"), "graves") and MP.get("gravesOffFile") is True, "clicking a module in the admin menu switches it off and saves that in config.yml: " + _mod(MP.get("adminOff"), "graves")[:120])
check("ON" in _mod(MP.get("adminOn"), "graves") and MP.get("gravesOnFile") is True, "clicking it again switches it back on: " + _mod(MP.get("adminOn"), "graves")[:120])
check("Last reload" in _mod(MP.get("adminReload"), "graves"), "a right click reloads the module and shows the result: " + _mod(MP.get("adminReload"), "graves")[:160])
check(has(MP.get("players"), "Artist") and "Artist" in (MP.get("playerProfile") or {}).get("title", ""), "the players list opens a player's profile")
check(has(MP.get("homes"), "base"), "the homes menu lists the player's homes")
check(any("no menu called" in m for m in MP.get("unknown") or []), "/menu <unknown> says there is no such menu")
check((MP.get("spawnClick") or {}).get("closed") is True, "a command button closes the menu and runs its command (/spawn)")
am = MA.get("main") or {}
check(not pua(am.get("rawTitle", "")) and "phuwmc:ui" not in str(am), "a player who would have had the pack before gets the same plain menu (no window art, no icon models)")
check("stained_glass_pane" in ((am.get("raw") or {}).get("0") or ""), "every menu is framed with glass panes")
check(MA.get("hudBars", 9) == 0 and (MP.get("hud") or {}).get("bars") == 0, "the hotbar HUD is gone: nothing is drawn on the action bar line, with or without the pack")
check("Only players" in (mb_.get("console") or ""), "/menu from the console says it is for players")
try:
    dm = json.load(open("death-bot.json"))
except Exception as e:
    dm = {"error": str(e), "deaths": {}}
d = dm.get("deaths", {})
print("death bot:", json.dumps(d, ensure_ascii=False)[:3000], dm.get("errors"))
def one(key, pattern):
    lines = d.get(key) or []
    return len(lines) == 1 and re.search(pattern, lines[0]) is not None
sfx = dm.get("spawnEffects", {})
check(sfx.get("speed", "").rstrip().endswith("1b") and sfx.get("jump", "").rstrip().endswith("1b"), "spawn-effects: Speed II and Jump Boost II at spawn: " + str(sfx)[:300])
check(sfx.get("particles", "").rstrip().endswith("0b"), "spawn-effects: no effect particles (show-particles: false)")
check("passed" not in sfx.get("afterLeaving", "passed"), "spawn-effects: the effects go when the player leaves the radius: " + str(sfx.get("afterLeaving")))
VANILLA = re.compile(r"Diver (hit the ground too hard|fell from a high place|tried to swim in lava|was killed|was slain by|was blown up by|blew up|fell out of the world)")
check(one("fall", r"Diver (met the ground at full speed|forgot their parachute|found out gravity always wins)"), "a fall death shows one of the fall messages from death-messages.yml, once")
check(one("lava", r"Diver (went for a dip in the lava|became one with the lava)"), "a lava death shows a lava message, once")
check(one("kill", r"Diver was removed from existence"), "/kill shows the kill category's message")
check(one("zombie", r"Diver (was hunted down by|was no match for) Gravekeeper"), "a named mob's kill uses the mob category with {killer} = its name")
check(one("creeper", r"Diver (got too close to a Creeper|heard a hiss)"), "a creeper's explosion uses the creeper's own lines (mobs: creeper)")
check("Admin" in re.sub(r"§.", "", dm.get("opRank") or ""), "/op gives the op-rank (Admin): " + str(dm.get("opRank"))[:120])
check("Admin" not in re.sub(r"§.", "", dm.get("deopRank") or "Admin"), "/deop takes the op-rank away again: " + str(dm.get("deopRank"))[:120])
check(one("player", r"(Diver was taken down by Slayer wielding|Slayer defeated Diver with|Diver lost a duel to Slayer)"), "a player kill uses the PvP category with {killer}")
check(any("Diamond Sword" in l for l in d.get("player") or []) or one("player", r"lost a duel"), "{weapon} is the killer's held item (Diamond Sword)")
check(one("edited", r"\u2694 Diver was erased by the kill command") or one("edited", r"[\ue000-\uf8ff] Diver was erased by the kill command"), "an edited death-messages.yml applies after /deathmessages reload: a :glyph:, HEX and {death_cause}")
check(not any(VANILLA.search(l) for v in d.values() if isinstance(v, list) for l in v), "Minecraft's own death messages never appear (no double messages)")
se = dm.get("session") or {}
print("minigames session:", se)
check("diamond_swordx1" in (se.get("before") or "") and "golden_applex3" in (se.get("before") or "") and se.get("levelBefore") == 7, "(setup) the bot holds a sword, 3 golden apples and 7 levels before the save")
check(se.get("during") == "" and se.get("levelDuring") == 0 and se.get("gamemodeDuring") == "adventure" and se.get("files") == 1,
      "minigames: the player's inventory and XP are saved to disk, then they get an empty Adventure-mode game state")
check(se.get("after") == se.get("before") and se.get("levelAfter") == 7 and se.get("gamemodeAfter") == "survival" and se.get("filesAfter") == 0 and se.get("told") is True,
      "minigames: leaving mid-game loses nothing: on the next join items, XP and game mode are back, the file is gone and the player is told")
try:
    pf = json.load(open("pillars-bot.json"))
except Exception as e:
    pf = {"error": str(e), "steps": {}}
ps = pf.get("steps", {})
print("pillars bot errors:", pf.get("errors"))
passed = lambda v: isinstance(v, str) and "Test passed" in v
near = lambda p, x, y, z: p is not None and abs(p["x"] - x) < 1.2 and abs(p["y"] - y) < 1.6 and abs(p["z"] - z) < 1.2
check("Trio is now open for matches" in (ps.get("enable") or "") and "1 arena(s) ready" in re.sub("§.", "", ps.get("list") or ""), "pillars: an arena built in an empty world is saved and opened with /minigames enable")
check(ps.get("joinedAlone") is True and ps.get("itemsInLobby") == "" and ps.get("doubleJoin") is True, "lobby: joining saves and clears the inventory, shows 1/3 (the arena holds three), and a second join is refused")
check(ps.get("commandBlocked") is True, "lobby: other commands (/spawn) are blocked while in a game")
check(ps.get("leftLobby") is True and ps.get("itemsAfterLeave") == "stickx3" and ps.get("leaveNothing") is True, "lobby: /leave gives everything back; /leave again says you're not in a game")
check(ps.get("countdown") is True and ps.get("cagesMessage") is True, "lobby: the countdown starts at 2 players and moves everyone into the arena")
pl = ps.get("placeInCage") or [None, None, None]
check(near(pl[0], 8.5, 70, 0.5) and near(pl[1], -7.5, 70, 0.5) and near(pl[2], 0.5, 70, 8.5) and passed(ps.get("cageBlock")), "pillars: each player is put on their own pillar inside a glass cage: " + str(pl))
check(ps.get("itemsInCage") == ["", "", ""] and "Cy was eliminated" not in " ".join(pf.get("chat", {}).get("Ace", [])[:0]), "pillars: players start with nothing")
check(ps.get("go") is True and passed(ps.get("cageGone")), "pillars: after the countdown the cages are removed and the game starts")
lo = ps.get("loot") or ["", "", ""]
check(all(x != "" for x in lo), "pillars: every living player gets random items on the timer: " + str(lo)[:200])
check(isinstance(ps.get("menu"), dict) and ps["menu"].get("slots", 0) >= 3, "/minigames opens the games menu: " + str(ps.get("menu"))[:200])
check("Players" in (ps.get("lobbyBoard") or "") and "Alive" in (ps.get("matchBoard") or "") and "Next item" in (ps.get("matchBoard") or ""),
      "the lobby and the match have their own scoreboards: " + str(ps.get("lobbyBoard"))[:300] + " / " + str(ps.get("matchBoard"))[:300])
ch = ps.get("chat") or {}
check(ch.get("beaHeardAce") is True and ch.get("deeHeardAce") is False and ch.get("aceHeardDee") is False, "match chat stays in the match, and outside chat doesn't reach it: " + str(ch))
ww = ps.get("watchWhere") or {}
check(ps.get("watching") is True and ps.get("watchMode") == "spectator" and abs(ww.get("x", 99)) < 21 and abs(ww.get("z", 99)) < 21 and ww.get("y", 0) > 39
      and "2 alive of 3" not in "" and "3 alive of 3" in re.sub("§.", "", ps.get("watchStatus") or "") and ps.get("aceSeesDee") is False,
      "staff: /spectate <arena> puts a Mod in the arena as an unseen spectator who isn't counted as a player")
sm_ = ps.get("spectateMenu") or {}
check("Live games" in sm_.get("title", "") and sm_.get("listsTrio") is True, "/spectate opens the menu of games being played: " + str(sm_.get("title"))[:120])
check(not any("watching" in m for m in ps.get("oldWatch") or []) and any("Usage" in m for m in ps.get("oldWatch") or []), "/minigames watch is gone: " + str(ps.get("oldWatch"))[:160])
da = ps.get("deeAfter") or {}
check(ps.get("modCannotStop") is True and ps.get("stoppedWatching") is True and da.get("mode") == "survival",
      "staff: a Mod can't stop a match (Admins only); /leave ends watching and gives their state back")
check(ps.get("cyOut") is True and ps.get("cySpectator") == "spectator" and ps.get("cyItems") == "", "pillars: a fatal hit eliminates the player (credited to the attacker) and makes them an empty-handed spectator")
check(ps.get("beaOut") is True and ps.get("winner") is True, "pillars: falling into the void eliminates, and the last player alive is announced as the winner")
check(ps.get("reward") is True and "+45 coins, +130 XP" in (ps.get("rewardLine") or ""), "rewards: the winner gets play + kill + win (5+15+25 coins, 20+10+100 XP): " + str(ps.get("rewardLine")))
check("+20 coins, +80 XP" in (ps.get("loserReward") or ""), "rewards: second of three gets the play and second-place rewards (5+15 coins, 20+60 XP): " + str(ps.get("loserReward")))
check("+5 coins, +20 XP" in (ps.get("thirdReward") or ""), "rewards: third of three gets only the play reward (third place pays from 4 players): " + str(ps.get("thirdReward")))
check(ps.get("ownAfter") == ["stickx3", "paperx2", ""] and ps.get("modesAfter") == ["survival", "survival", "survival"] and ps.get("sessions") == 0,
      "after the match everyone is back with exactly what they had before (no game items), in Survival")
hb, ha = ps.get("hub"), ps.get("homeAgain")
check(hb is not None and ha is not None and abs(ha["x"] - 30.5) < 1 and abs(ha["z"] - 30.5) < 1 and ha["y"] < -50, "after a match with a winner the players still in it are taken to the game's results area: " + str(ha))
check("count: 3" in (ps.get("figures") or "") or "Count: 3" in (ps.get("figures") or ""), "the results area gets three figures: " + str(ps.get("figures"))[:80])
check("1st" in (ps.get("firstName") or "") and "Ace" in (ps.get("firstName") or ""), "the winner stands in the middle (first place), named: " + str(ps.get("firstName"))[:160])
check("1st" in (ps.get("firstLabel") or "") and "Winner" in (ps.get("firstLabelEnd") or "") and "count: 3" in (ps.get("labels") or "").lower(),
      "podium: each figure has a label above it with its name and description (seen from afar): " + str(ps.get("firstLabel"))[:120] + " ... " + str(ps.get("firstLabelEnd"))[:120] + " / " + str(ps.get("labels"))[:60])
check("Test failed" in (ps.get("labelsAfterStop") or ""), "podium: the labels go with the figures: " + str(ps.get("labelsAfterStop"))[:80])
check("2nd" in (ps.get("secondName") or "") and "Bea" in (ps.get("secondName") or "") and "3rd" in (ps.get("thirdName") or "") and "Cy" in (ps.get("thirdName") or ""),
      "second (the last one out) is on the left pedestal and third on the right: " + str(ps.get("secondName"))[:120] + " / " + str(ps.get("thirdName"))[:120])
check("Ace" in (ps.get("firstProfile") or ""), "a figure wears its player's skin (profile): " + str(ps.get("firstProfile"))[:160])
check("3" in (ps.get("figuresAfterHit") or ""), "the figures can't be destroyed: " + str(ps.get("figureHit"))[:80])
check(ps.get("modNoCreative") is True and ps.get("deeModeAfterGmc") == "survival", "a Mod is refused /gmc in the lobby (Admins only there and in minigames)")
cr = ps.get("cyAfterResults") or {"x": 99, "y": 0, "z": 99}
check(abs(cr["x"]) < 3 and abs(cr["z"]) < 3 and ps.get("cyToldBack") is True, "30 seconds after arriving at the results area a player still there is sent on to the hub: " + str(cr))
check(ps.get("aceToldBack") is False, "a player who joined another game in the meantime is not pulled out of it")
hs = ps.get("homeAfterStop") or {"x": 99, "y": 0, "z": 99}
check(abs(hs["x"]) < 3 and abs(hs["z"]) < 3 and hs["y"] < -50, "a match with no winner (stopped) sends players to the hub, not the results area: " + str(hs))
check(passed(ps.get("goldGone")) and passed(ps.get("pillarBack")) and passed(ps.get("itemsGone")), "arena reset: placed blocks are gone, broken blocks are back, dropped items are removed")
sa = re.sub("§.", "", ps.get("statsAce") or ""); sb = re.sub("§.", "", ps.get("statsBea") or "")
check("Ace - 1" in sa.split(" | ")[0] and "Bea - 1" in sa.split(" | ")[0] and "1. Ace - 1" in sa.split(" | ")[-1] and "1. Ace - 1" in sb and "Bea - 1" not in sb,
      "statistics: games played, wins and kills are saved (both played, Ace won with one kill): " + sa[:200] + " / " + sb[:120])
check("1. Ace - 1" in re.sub("§.", "", ps.get("top") or ""), "/minigames top lists the winner")
check(ps.get("secondStart") is True and "Stopped the match in Trio" in (ps.get("stop") or "") and ps.get("afterStop") == ["stickx3", "paperx2"]
      and "Trio (pillars, pofarena) ready" in re.sub("§.", "", ps.get("arenasEnd") or ""),
      "a second match starts in the restored arena; an admin stop sends everyone home with their things and frees the arena")
print("arena select:", {k: v for k, v in ps.items() if k.startswith("sel")})
check("Duo is now open for matches" in (ps.get("enableDuo") or "") and ps.get("selRefused") is True and "1 waiting" not in (ps.get("selStatusRefused") or ""),
      "join: a player naming a map (/join pillars Duo) is told to join the game instead, and goes nowhere")
check(ps.get("selQuickFirst") is True and ps.get("selMenuOpened") is False,
      "join: with two arenas /join <game> puts the player in an arena straight away, with no arena menu")
st = ps.get("selStatusTwo") or ""
check(ps.get("selAceJoined") is True and "1 waiting (Duo)" in st and "1 waiting (Trio)" in st,
      "arena select: the console can still choose an arena (1/2 in Duo, another lobby in Trio): " + st[:200])
check(ps.get("selDenied") == 2, "/minigames quickjoin and /minigames top are refused for a player who isn't an admin: " + str(ps.get("selDenied")))
check(ps.get("selQuick") is True and ps.get("selStarted") is True and "Duo (pillars) " in (ps.get("selStatusMatch") or ""),
      "arena select: quick join picks the fullest lobby and the match starts in the chosen arena")
check(ps.get("selSpectating") is True and ps.get("selCyMode") == "spectator" and "2 alive of 2" in (ps.get("selStatusWatched") or "")
      and ps.get("selCyItems") == "emeraldx1" and ps.get("selCyModeAfter") != "spectator",
      "arena select: the console choosing an arena with a game in progress makes the player watch it (not a player of it); /leave gives everything back: "
      + str(ps.get("selCyItems")) + " " + str(ps.get("selCyModeAfter")))
check(ps.get("selUnknown") is True and "Stopped the match in Duo" in (ps.get("selStop") or "") and "Duo (pillars, pofarena) ready" in (ps.get("selArenasEnd") or ""),
      "arena select: an arena that isn't the game's is refused; the chosen arena is restored after its match")
print("sumo:", {k: v for k, v in ps.items() if k.startswith("sumo")})
sw = ps.get("sumoWhere") or {"x": 0, "y": 0, "z": 0}
check("Ring is now open for matches" in (ps.get("sumoEnable") or "") and "Sumo (sumo) 1 arena(s) ready" in (ps.get("sumoList") or ""),
      "sumo: the game is listed and an arena with a platform and two spawns opens")
check(ps.get("sumoStarting") is True and ps.get("sumoFight") is True and "Ring (sumo) " in (ps.get("sumoStatus") or "") and "2 alive of 2" in (ps.get("sumoStatus") or "")
      and 190 <= sw["x"] <= 211 and 64 <= sw["y"] <= 67,
      "sumo: two players are put on the platform, held for the countdown, then the fight starts: " + str(sw))
check("20.0f" in (ps.get("sumoHealth") or ""), "sumo: nothing takes health away (other damage ignored, a punch does none): " + str(ps.get("sumoHealth")))
check(ps.get("sumoOut") is True and ps.get("sumoWin") is True, "sumo: falling out of the arena's box is out, the last puncher gets the knock-out, the last one standing wins")
sbt = ps.get("sumoBoardText") or ""
check("%mg_" not in sbt and "Time left" in sbt and ("3:00" in sbt or "2:5" in sbt) and "x1.0" in sbt,
      "sumo: the sidebar fills in Time left and Knockback (no %mg_...% left over): " + sbt[-400:])
check("Count: 2" in (ps.get("sumoFigures") or "") and "Bea" in (ps.get("sumoSecond") or ""),
      "results podium: with two players both figures stand, also when a pedestal is in a chunk nobody is in when they are placed: "
      + str(ps.get("sumoFigures")) + " / " + str(ps.get("sumoSecond"))[:160])
check("Ring (sumo, pofarena) ready" in (ps.get("sumoArenasEnd") or "") and "1. Ace - 1" in (ps.get("sumoStats") or ""),
      "sumo: the arena is free again afterwards and the game has its own statistics: " + (ps.get("sumoStats") or "")[:200])
print("signs:", ps.get("signsBefore"), ps.get("signHit"), ps.get("signsAfter"))
_n = lambda l: [int((re.search(r"ount: (\d+)", x or "") or [0, 0])[1]) for x in (l or [])]
check(_n(ps.get("signsBefore")) == [2, 1, 1, 1] and _n(ps.get("signsAfter")) == [1, 1, 1, 0] and "stick" in (ps.get("signHit") or ""),
      "arenas: an admin's item frame, armour stand and display are still there after a match and can't be emptied in one; a dropped item and what was placed in the match are gone: " + str(ps.get("signsAfter")))
print("buildbattle:", {k: v for k, v in ps.items() if k.startswith("bb")})
b1, b2 = ps.get("bbWhere1") or {"x": 0, "z": 0}, ps.get("bbWhere2") or {"x": 0, "z": 0}
check("Plots is now open for matches" in (ps.get("bbEnable") or "") and "Build Battle (buildbattle) 1 arena(s) ready" in (ps.get("bbList") or ""),
      "build battle: the game is listed and an arena with two plots opens: " + str(ps.get("bbEnable"))[:120])
check(ps.get("bbStarting") is True and ps.get("bbThemeVote") is True and ps.get("bbThemeVoted") is True and ps.get("bbBuild") is True,
      "build battle: players go to their plots, vote for a theme, and the build starts")
check("1" in (ps.get("bbMode") or "").split("data:")[-1] and abs(b1.get("x", 0) - 310.5) < 3,
      "build battle: builders are in Creative mode on their own plot: " + str(ps.get("bbMode"))[-40:] + " " + str(b1))
check(abs(b2.get("x", 0) - 310.5) < 6, "build battle: a builder who ends up in someone else's plot is put back on their own: " + str(b2))
bbt = ps.get("bbBoardText") or ""
check("Build!" in bbt and "%mg_" not in bbt and "Theme" in bbt, "build battle: the sidebar shows the theme, the part of the game and the time (no %mg_...% left over): " + bbt[-300:])
check(ps.get("bbNoVote") is True, "build battle: there is nothing to vote on while building")
check(ps.get("bbTimeUp") is True and "2" in (ps.get("bbModeTour") or "").split("data:")[-1],
      "build battle: when the time is up the Creative inventory goes and everyone tours the plots in Adventure mode: " + str(ps.get("bbModeTour"))[-40:])
check(ps.get("bbOwn") is True and ps.get("bbRated") is True and ps.get("bbWasBy") is True and ps.get("bbRated2") is True,
      "build battle: you can't rate your own build, a rating is confirmed, and the builder is named when the plot's time is up")
check(ps.get("bbPlace") is True and ps.get("bbWin") is True, "build battle: the best average rating wins (5.0 against 1.0)")
check("Found 3 matching" in (ps.get("bbItemsAfter") or "").split(" / ")[0] and "Found" not in (ps.get("bbItemsAfter") or "").split(" / ")[-1] and "0" in (ps.get("bbModeAfter") or "").split("data:")[-1],
      "build battle: afterwards the player has what they had before and nothing from the game: " + str(ps.get("bbItemsAfter"))[:160])
check((ps.get("padHigh") or 0) > 63, "launch pads: they throw a player who isn't in a match, also in a world with arenas: up to y " + str(ps.get("padHigh")) + ", stood " + str(ps.get("padStood")))
check((ps.get("startTitles") or 0) >= 5, "waiting lobby: the countdown is on the screen from 5 down to 1: " + str(ps.get("startTitles")))
check(ps.get("showUp") == [True] * 5 and "BEST BUILD" in (ps.get("showSign") or "") and "by Ace" in (ps.get("showNow") or ""),
      "showcase: the build that won stands in the main world with its builder's name, without the lava that was on it: " + str(ps.get("showSet"))[:80] + " " + str(ps.get("showUp")) + " " + str(ps.get("showSign"))[:200] + " / " + str(ps.get("showNow"))[:160])
check(ps.get("showBack") == [True] * 3, "showcase: when it goes, the ground is as it was: " + str(ps.get("showGone"))[:100] + " " + str(ps.get("showBack")))
check("Plots (buildbattle, pofarena) ready" in (ps.get("bbArenasEnd") or "") and "1. Ace - 1" in (ps.get("bbStats") or ""),
      "build battle: the arena is free again afterwards and the game has its own statistics: " + (ps.get("bbStats") or "")[:200])
iv = dm.get("inventories") or {}
print("inventories:", iv)
check(iv.get("home1") == "stickx5|4" and iv.get("arena1") == "|0", "inventories: going to a world in another group leaves items and XP behind (empty start there)")
check(iv.get("home2") == "stickx5|4" and iv.get("arena2") == "emeraldx2|0" and iv.get("files") is True, "inventories: coming back gives the first group's items and XP again, and each group keeps its own (saved on disk)")
rs = dm.get("respawns") or []
print("respawns:", rs)
on_pad = [r for r in rs if abs(r["x"] - 500.5) <= 1.01 and abs(r["z"] - 500.5) <= 1.01 and abs(r["y"] + 60) <= 1.01]
check(len(rs) >= 5 and len(on_pad) == len(rs), "every respawn lands on the spawn pad")
pad = {(int(r["x"] // 1), int(r["z"] // 1)) for r in on_pad}
check(len(pad) >= 2, "respawns are spread over different blocks of the pad, not one spot")
check(all(499 <= x <= 501 and 499 <= z <= 501 for x, z in pad),
      "the spawn pad is 3x3 (spawn.yml teleport.pad-size: 3): " + str(sorted(pad)))
try:
    tf = json.load(open("turf-bot.json"))
except Exception as e:
    tf = {"errors": [str(e)], "steps": {}}
ts = tf.get("steps", {})
print("turf wars:", ts, tf.get("errors"))
tp = lambda v: isinstance(v, str) and "Test passed" in v
check(not tf.get("errors"), "turf wars: the bots played a whole match without errors " + str(tf.get("errors"))[:300])
check("Turf is now open for matches" in (ts.get("enable") or "") and "Turf Wars (turfwars) 1 arena(s) ready" in (ts.get("list") or ""),
      "turf wars: the game is listed and an arena with two spawns and a floor opens: " + str(ts.get("enable"))[:160])
check(ts.get("team") is True and ts.get("teamTom") is True, "turf wars: the first to join is Red, the second Blue")
check(all(tp(v) for v in (ts.get("floor") or [None])) and len(ts.get("floor") or []) == 6,
      "turf wars: the floor between the two floor points is coloured, half red and half blue, and nothing outside it: " + str(ts.get("floor")))
check(ts.get("build") is True and "Found 64" in (ts.get("wool") or "") and "Found 64" in (ts.get("woolTom") or ""),
      "turf wars: build time comes first and each player gets 64 wool of their team's colour: " + str(ts.get("wool")) + " / " + str(ts.get("woolTom")))
check("bow" in (ts.get("items") or "") and "nether_star" in (ts.get("items") or ""), "turf wars: the kit's bow and the kit picker are in the hotbar: " + str(ts.get("items")))
check(ts.get("menuTitle") is not None and "Infiltrator" in (ts.get("menuItems") or "") and "Shredder" in (ts.get("menuItems") or ""),
      "turf wars: the nether star opens the kit menu with Marksman, Infiltrator and Shredder: " + str(ts.get("menuItems"))[:300])
check(ts.get("bought") is True and ts.get("kitNow") is True and "Found 1" in (ts.get("sword") or "") and "260" in (ts.get("coinsAfter") or ""),
      "turf wars: buying the Infiltrator takes 750 coins (1,010 with the welcome gift, 260 left) and, in build time, gives its sword at once: " + str(ts.get("sword")) + " / " + str(ts.get("coinsAfter")))
tb = ts.get("afterBorder") or {"x": 0}
check(abs(tb.get("x", 0) - 397.5) < 1.5, "turf wars: a player deep in the other team's turf (in build time, even an Infiltrator) is sent back to their spawn: " + str(tb))
check(ts.get("combat") is True and "Found 2" in (ts.get("arrows") or ""), "turf wars: combat follows, and a Marksman has 2 arrows: " + str(ts.get("arrows")))
tr = ts.get("respawned") or {"x": 0}
check(ts.get("kill") is True and all(tp(v) for v in (ts.get("line") or [None])) and abs(tr.get("x", 0) - 410.5) < 1.5 and "20.0f" in (ts.get("health") or "")
      and "Found 6" in (ts.get("woolRespawn") or ""),
      "turf wars: a kill takes a line (the floor turns red), and the dead player is back at their spawn at full health with 6 wool: "
      + str(ts.get("line")) + " " + str(tr) + " " + str(ts.get("health")) + " " + str(ts.get("woolRespawn")))
check(ts.get("win") is True and tp(ts.get("lastLine")), "turf wars: taking every line wins for the team")
check(all(tp(v) for v in (ts.get("floorBack") or [None])) and "Turf (turfwars, pofarena) ready" in (ts.get("arenasEnd") or "")
      and "1. Tia - 1" in (ts.get("stats") or "") and "Tia - 4" in (ts.get("kills") or ""),
      "turf wars: the floor is stone again afterwards, the arena is free, and wins and kills are counted: " + (ts.get("stats") or "")[:160] + " / " + (ts.get("kills") or "")[:160])
check(ts.get("killCoins") is True, "turf wars: the killer is told what the kill is worth")
check(ts.get("lifeLost") is True and ts.get("returnMsg") is True,
      "turf wars: a death costs a life (5 here, 4 left) and, respawning off the turf, starts the clock to get back onto it")
t2 = ts.get("second") or {}
print("turf wars, second match:", t2)
check(t2.get("team") is True and t2.get("combat") is True, "turf wars: a second match starts in the same arena after the first was put back")
check(t2.get("notice") is True and t2.get("noticeCount") == 1,
      "minigames: a player who joins the server while a game is on is told once, with the game's name and /spectate: " + str(t2.get("noticeCount")))
check(t2.get("watching") is True and "3" in (t2.get("tessMode") or "") and t2.get("tessSaw") is True,
      "minigames: /spectate works for a player with no rank (straight into the only game, as a spectator who sees how it ends): "
      + str(t2.get("tessMode")))
check(t2.get("lifeLost") is True and all(tp(v) for v in (t2.get("line") or [None])) and len(t2.get("line") or []) == 2,
      "turf wars: with the settings as shipped a kill takes 3 lines, and the player killed has 1 of 2 lives left: " + str(t2.get("line")))
check(t2.get("returnMsg") is True and t2.get("away") is True and t2.get("out") is True,
      "turf wars: not getting back onto your turf in time (4 seconds here) costs a life, and the last life puts the player out: " + str(t2.get("lines")))
check(t2.get("win") is True and "3" in (t2.get("tomMode") or ""),
      "turf wars: a team with nobody left loses at once (the second way to win), and the player who is out is a spectator: " + str(t2.get("tomMode")))
check("Lives" in (t2.get("board") or "") and "nano.role_" in (t2.get("board") or ""), "turf wars: the sidebar shows your lives and your team's tag: " + (t2.get("board") or "")[-300:])
check(ts.get("streak") is True and ts.get("streakCount") == 1 and "Tia - 4" in (ts.get("topStreak") or ""),
      "turf wars: three kills in a row (the streak set for this test) are announced once with the XP bonus, and the best killstreak is kept: "
      + str(ts.get("streak")) + " " + str(ts.get("streakCount")) + " / " + (ts.get("topStreak") or "")[:160])
import re as _re
_hit = _re.search(r"Tia - (\d+)", ts.get("topHit") or "")
_said = _re.search(r"from (\d+) blocks", ts.get("bowLine") or "")
# Tia is at her spawn (x 397.5); Tom is between the line he was put on (405.5) and his spawn (410.5).
check(ts.get("cooldownKill") is True, "turf: an arrow kills even in the half second after another hit (Minecraft's hurt cooldown)")
check(ts.get("realBowKill") is True, "turf: a real bow shot (with arrows.yml's faster arrows) kills in one hit: "
      + str(ts.get("hasBow")) + " " + str(ts.get("equipError")) + " / " + str(ts.get("realBowSeen")) + " / " + str(ts.get("realBowLine")))
check(ts.get("bowKill") is True and ts.get("longShot") is True and _hit is not None and _said is not None
      and 7 <= int(_said.group(1)) <= 14 and _hit.group(1) == _said.group(1),
      "turf wars: an arrow kill says how far it flew (8 to 13 blocks here), a long one is called out, and that distance is kept as the longest bow hit: "
      + str(ts.get("bowLine")) + " / long shot " + str(ts.get("longShot")) + " / " + (ts.get("topHit") or "")[:160])
try:
    cf = json.load(open("ctw-bot.json"))
except Exception as e:
    cf = {"errors": [str(e)], "steps": {}}
cs = cf.get("steps", {})
print("capture the wool:", cs, cf.get("errors"))
check(not cf.get("errors"), "ctw: the bots played a whole match without errors " + str(cf.get("errors"))[:300])
check("Isles is now open for matches" in (cs.get("enable") or "") and "(ctw) 1 arena(s) ready" in (cs.get("list") or ""),
      "ctw: the game is listed and an arena with spawns, both wool and both monuments opens: " + str(cs.get("enable"))[:160] + " / " + str(cs.get("list"))[-200:])
check(cs.get("team") is True and cs.get("teamLux") is True and cs.get("go") is True, "ctw: two players are one on each team, and the match starts")
check(all(tp(v) for v in (cs.get("woolAtBase") or [None])) and len(cs.get("woolAtBase") or []) == 2, "ctw: each team's wool is put at its base: " + str(cs.get("woolAtBase")))
ck = cs.get("kit") or ""
check(ck.count("Found 1 ") >= 3 and "Found 64" in ck and "Found 32" in ck,
      "ctw: the kit is an iron sword, a bow, 64 arrows, 32 steak and leather armour: " + ck[:300])
check(tp(cs.get("ownWool")) and cs.get("ownTaken") is False, "ctw: a player can't take their own team's wool")
check(cs.get("taken") is True and tp(cs.get("baseEmpty")) and "Found 1 " in (cs.get("carrying") or ""),
      "ctw: punching the other team's wool takes it: it leaves the base and is in the player's hotbar: " + str(cs.get("carrying"))[:80])
ca = cs.get("afterDeath") or {"x": 0}
check(cs.get("dropped") is True and cs.get("killed") is True and abs(ca.get("x", 0) - 598.5) < 1.5 and "Found 1 " in (cs.get("swordAfterDeath") or "")
      and "Found" not in (cs.get("woolAfterDeath") or "Found") and "passed" in (cs.get("lying") or ""),
      "ctw: dying with the wool drops it there; the player is back at their spawn with a fresh kit and no wool: "
      + str(ca) + " " + str(cs.get("woolAfterDeath"))[:60] + " / " + str(cs.get("lying"))[:60])
check(cs.get("returned") is True and tp(cs.get("baseAgain")) and "passed" not in (cs.get("goneFromGround") or "passed"),
      "ctw: a dropped wool nobody touches goes back to its base (after 4 seconds here) and is gone from the ground: " + str(cs.get("goneFromGround"))[:60])
check("1b" in (cs.get("glowTaken") or "") and "Kai" in (cs.get("glowTeam") or "") and "passed" in (cs.get("glowTeamColour") or "") and cs.get("glowLuxBoard") is True,
      "ctw: the carrier glows, in his own team's colour (a red team on the server's board and on the other player's): "
      + str(cs.get("glowTaken"))[:80] + " / " + str(cs.get("glowTeam"))[:80] + " / " + str(cs.get("glowLuxBoard")))
check("1b" not in (cs.get("glowAfterDeath") or "1b") and "passed" not in (cs.get("teamAfterDeath") or "passed"),
      "ctw: dying with the wool stops the glow at once: " + str(cs.get("glowAfterDeath"))[:80] + " / " + str(cs.get("teamAfterDeath"))[:60])
check("1b" not in (cs.get("glowAfterCapture") or "1b") and "passed" not in (cs.get("teamAfterCapture") or "passed"),
      "ctw: capturing stops the glow at once: " + str(cs.get("glowAfterCapture"))[:80] + " / " + str(cs.get("teamAfterCapture"))[:60])
check(cs.get("taken2") is True and cs.get("recovered") is True and tp(cs.get("baseAfterRecover")), "ctw: a player who walks onto their own team's dropped wool sends it home")
check(cs.get("taken3") is True and tp(cs.get("strayPlace")) and tp(cs.get("wrongMonument")),
      "ctw: the wool can't be placed just anywhere, nor in the other team's monument: " + str(cs.get("strayPlace")) + " " + str(cs.get("wrongMonument")))
cc = cs.get("captures") or []
check(len(cc) == 3 and all(c[0] is True and tp(c[1]) and tp(c[2]) and "Found" not in c[3] for c in cc),
      "ctw: placing the wool in your own monument scores (1/3, 2/3, 3/3): it stays in the slot, the wool is back at the other base, and the item is gone: " + str(cc)[:400])
check(tp(cs.get("monumentHolds")), "ctw: a captured wool can't be broken out of the monument")
check(tp(cs.get("dug")), "ctw: players can dig inside the arena")
check(cs.get("win") is True and cs.get("perfect") is False, "ctw: three captures win, and a perfect run isn't announced in a match of two (it needs more than four players)")
check(cs.get("bonus") is True and "+140 coins, +520 XP" in (cs.get("rewardKai") or ""),
      "ctw: the capturing player's bonus is as much again per capture (35 coins and 130 XP, and three times that again): " + str(cs.get("rewardKai")))
check("+20 coins, +46 XP" in (cs.get("rewardLux") or ""), "ctw: the other player gets play and two kills, no capture bonus: " + str(cs.get("rewardLux")))
check(all(tp(v) for v in (cs.get("back") or [None])) and "passed" not in (cs.get("itemsLeft") or "passed") and "Isles (ctw, pofarena) ready" in (cs.get("arenasEnd") or "")
      and "1. Kai - 1" in (cs.get("stats") or ""),
      "ctw: afterwards the monument is empty, the dug block is back, nothing is left lying around, the arena is free and the win is counted: "
      + str(cs.get("back")) + " " + str(cs.get("itemsLeft"))[:50] + " / " + (cs.get("stats") or "")[:120])
check("started" in (cs.get("questsOn") or "") and cs.get("questGreet") is True and all(cs.get("questMenu") or [False]) and (cs.get("achievementMenu") or "").endswith("true,true,true"),
      "quests: the first visit of a day is told and paid, and /quests and /achievements show the day's three, the streak and the achievements: " + str(cs.get("questsOn"))[:80] + " " + str(cs.get("questGreet")) + " " + str(cs.get("questMenu")) + " " + str(cs.get("achievementMenu")))
check(cs.get("rewards") == "true,true,true,true,true,true", "rewards: the daily reward waits in /rewards, is paid once when it is claimed, and the way to the tag collection is there: " + str(cs.get("rewards")) + " " + str(cs.get("rewardsSeen")))
check(cs.get("collection") == "true,true,true,true", "tag collection: every tag is there with how to get it, also those the player does not have: " + str(cs.get("collection")) + " " + str(cs.get("collectionSeen"))[:600])
check("First win" in (cs.get("questAchieved") or "") or "You earned" in (cs.get("questAchieved") or ""), "achievements: a win from before they existed counts: " + str(cs.get("questAchieved"))[:200])
check(cs.get("questMatch") is True and cs.get("questWin") is True and cs.get("questGame") is True and cs.get("questLine") == "2",
      "quests: a match that is won does \"play it\" and \"win a game\" and pays them: " + str(cs.get("questLine"))[:80] + " " + str(cs.get("questHeard"))[:500])
check(cs.get("hubItems") == ["slime_ball", "compass", None], "hub items: in the hub a player has Cosmetics far left and the compass in the middle, and no Lobby bed on a server on its own: " + str(cs.get("hubItems")) + " " + str(cs.get("hubReload"))[:80])
check(cs.get("hubMenu") is not None and (cs.get("hubMenuItems") or 0) >= 4, "hub items: using the compass opens the menu: " + str(cs.get("hubMenu"))[:120] + " " + str(cs.get("hubMenuItems")))
check(cs.get("hubAfterDrop") == ["slime_ball", "compass", None] and "passed" not in (cs.get("hubDropped") or "passed"), "hub items: they can't be dropped: " + str(cs.get("hubAfterDrop")) + " " + str(cs.get("hubDropped"))[:60])
check(cs.get("hubHead") == ["player_head", True], "hub items: the player's own head opens their profile: " + str(cs.get("hubHead")))
check(cs.get("hubGone") == [None, None, None], "hub items: switched off, they are taken away: " + str(cs.get("hubGone")))
try:
    pf = json.load(open("party-bot.json"))
except Exception as e:
    pf = {"errors": [str(e)], "steps": {}}
pg = pf.get("steps", {})
print("party games:", {k: v for k, v in pg.items() if not isinstance(v, str) or len(v) < 400}, pf.get("errors"))
def _in(w, x0, x1):
    return isinstance(w, dict) and x0 <= w.get("x", -9999) <= x1
check(not pf.get("errors"), "party: the bots played a whole session without errors " + str(pf.get("errors"))[:300])
check(all(g + "</white> ready" in (pg.get("status") or "").replace("<white>", "") or (g + " ready") in (pg.get("status") or "") for g in ("sumo", "pillars", "turfwars", "ctw", "buildbattle")),
      "party: /game status lists the five games, each with an arena ready: " + (pg.get("status") or "")[:400])
lw = pg.get("lobbyWhere") or {}
check(pg.get("joinPlain") is True, "party: /join on its own joins the Nano Games queue, announced as 'NG › [Rank] Pol joined the game. 2/..'")
check(pg.get("funnel") is True and abs(lw.get("x", 0) - 80.5) < 2 and abs(lw.get("z", 0) - 80.5) < 2,
      "party: /join <game> puts a player in the one Nano Games queue, in its lobby: " + str(lw))
check("NANO GAMES" in (pg.get("lobbyBoard") or "").upper() and "%mg_" not in (pg.get("lobbyBoard") or ""), "party: the lobby has its own sidebar: " + (pg.get("lobbyBoard") or "")[-300:])
check(pg.get("starting") is True and pg.get("betsOpen") is True, "party: with two waiting the session starts and bets on the first game open")
bw = pg.get("betWindow") or {}
check("BET" in (bw.get("title") or "") and any("player_head" in x for x in (bw.get("slots") or [])),
      "party: the BET menu opens by itself with the other player's head: " + str(bw)[:300])
check(pg.get("betItem") == "gold_ingot", "party: while bets are open a gold ingot sits in the middle of the hotbar: " + str(pg.get("betItem")))
check(pg.get("betItemNamed") is True, "party: it is called Betting Menu and shines " + str(pg.get("betItemRaw")))
check(pg.get("betItemOpens") is True, "party: a right click with the gold ingot opens the BET menu " + str(pg.get("betItemError")))
check(pg.get("betLineZero") is True and pg.get("betLineBet") is True, "party: the sidebar in the lobby says Current Bet: 0, then the 10 that were bet: " + str(pg.get("betLineSeen")))
check(pg.get("betItemGone") is True, "party: the gold ingot is taken away when the game starts")
check(pg.get("betByMenu") is True, "party: clicking a head and then All in places the bet: head slot " + str(pg.get("betHeadSlot")) + ", all-in slot "
      + str(pg.get("betAllSlot")) + " " + str(pg.get("betAmountWindow"))[:200] + " " + str(pg.get("betMenuError")))
check(pg.get("betSelf") is True and pg.get("betByCommand") is True and pg.get("betPax") is True, "party: nobody bets on themselves; /game bet <player> <coins> works too")
check(pg.get("game1") is True and pg.get("fight") is True and _in(pg.get("where1"), 190, 210), "party: game 1/5 (Sumo) starts in its arena: " + str(pg.get("where1")))
b1 = pg.get("board1") or ""
check("Time left" in b1 and "Knock-outs" in b1 and "Current Bet" in b1 and "nano.label_coins_393e4a" in b1 and "★" not in b1 and "%mg_" not in b1,
      "party: during a game the sidebar is the game's own, with the bet and the coins, and no session lines: " + b1[-600:])
check(pg.get("betsClosed") is True, "party: bets are closed while a game is played")
check(pg.get("points1") is True and pg.get("points1Pax") is True, "party: first place pays 10 coins and second 7")
check(pg.get("betWon") is True and pg.get("betLost") is True, "party: a bet on the winner comes back doubled (10 -> 20), a bet on the loser is lost")
check(pg.get("next1") is True, "party: 'Next game: Pillars of Fortune!' is announced")
bw2 = pg.get("betWindow2") or {}
check("BET" in (bw2.get("Pia") or "") and "BET" in (bw2.get("Pax") or "") and pg.get("bet2") is True,
      "party: in the pause between games the BET menu opens again, in the arena, also for the player who was out: " + str(bw2)[:200] + " mode " + str(pg.get("paxMode"))[-12:] + " " + str(pg.get("betMenu2Error")))
check(pg.get("star") is True and pg.get("starPax") == 0, "party: winning a game outright gives the winner a star, and nobody else")
check("27 coins, 0 stars" in (pg.get("scores1") or "") and ", 1 star" in (pg.get("scores1") or ""), "party: /scores shows coins and stars: " + (pg.get("scores1") or "")[:300])
check("ount: " not in (pg.get("noPodium1") or ""), "party: no podium between games: " + str(pg.get("noPodium1")))
w2 = pg.get("where2")
check(pg.get("game2") is True and (_in(w2, 80, 120) or _in(w2, -20, 20)) and pg.get("neverHome") == 0,
      "party: players go straight from one arena into the next game's, without the hub: " + str(w2))
check(pg.get("points2") is True and pg.get("left") is True, "party: a player who disconnects is out of that game; the others are told they left")
check(pg.get("back") is True and "Pax - 20 coins" in (pg.get("scores2") or "") and "(left)" not in (pg.get("scores2") or ""), "party: a player who left took their 27 coins; coming back puts them in the session again with 20: " + (pg.get("scores2") or "")[:300])
check(pg.get("game3") is True and pg.get("game3Pax") is True, "party: the session waited for them and game 3/5 (Turf Wars) has both players")
check(pg.get("combat") is True and pg.get("points3") is True and pg.get("points3Pax") is True,
      "party: in a team game the winning team gets first place and the other second: " + str(pg.get("line3")))
check(pg.get("game4") is True and pg.get("points4") is True and pg.get("points4Pax") is True, "party: game 4/5 (Capture the Wool) ends level, and both share first place")
check(pg.get("game5") is True and pg.get("points5") is True and pg.get("lastGame") is True, "party: game 5/5 (Build Battle) is played to its end")
_stars = " ".join(pg.get("stars") or [])
check(pg.get("results") is True and pg.get("resultsYou") is True, "party: one final leaderboard, by coins: " + str(pg.get("resultLines"))[:500])
check("Sumo" in _stars and "Pillars of Fortune" in _stars and "Turf Wars" not in _stars and "Capture the Wool" not in _stars,
      "party: stars for the games won outright, none for the team games or the one that ended level: " + _stars[:400] + " / kept: " + str(pg.get("lifetimeStars"))[:200])
check(pg.get("paid") is True and pg.get("paidPax") is True and pg.get("paidCount") == 1 and pg.get("perGameRewards") == 0,
      "party: the session's coins are paid once, at the end, and no game paid on its own (paid " + str(pg.get("paidCount")) + ", per game " + str(pg.get("perGameRewards")) + ")")
we = pg.get("whereEnd") or {}
check("ount: 2" in (pg.get("figures") or "") and abs(we.get("x", 0) - 60.5) < 3 and abs(we.get("z", 0) - 60.5) < 3,
      "party: everyone arrives at the results area and the first two stand on the podium: " + str(pg.get("figures")) + " " + str(we) + " " + str(pg.get("first"))[:120])
check("Found 3" in (pg.get("diamonds") or ""), "party: what a player had before the session is back afterwards: " + str(pg.get("diamonds")))
check("no session" in (pg.get("statusEnd") or "") and "1</white> waiting" in (pg.get("statusEnd") or "").replace("<white>", "") or "1 waiting" in (pg.get("statusEnd") or ""),
      "party: the session is over and the third player is still queued for the next: " + (pg.get("statusEnd") or "")[:200])
mt = pg.get("matchTops") or ""
check(re.search(r"coins \[P\w+=[\d,.]+\]", mt) and re.search(r"stars \[P\w+=\d+\]", mt) and "none [-]" in mt and "%top_" not in mt,
      "party: the session's top coins and stars are in the last-match placeholders (%top_coins_match_1_name%...): " + mt[-300:])
ae = pg.get("arenasEnd") or ""
check(pg.get("queued") is True and "resetting" not in ae and "running" not in ae and "ending" not in ae and ae.count("ready") >= 5,
      "party: afterwards every arena has been put back and is ready: " + ae[:500])
check(pg.get("session2") is True and pg.get("skipped") is True and pg.get("game2b") is True, "party: the next session starts with the waiting player; /game skip passes over a game: " + str(pg.get("skip")))
check(pg.get("disabledLine") == "disabled: [ctw]", "party: /game disable <game> writes party.yml: " + str(pg.get("disabledLine")) + " / " + str(pg.get("disable"))[:160])
check(pg.get("stopped") is True and "no session" in (pg.get("statusStopped") or ""), "party: /game stop ends the session and sends everyone back: " + str(pg.get("whereStopped")) + " " + str(pg.get("stop"))[:120])
check(pg.get("session3") is True and pg.get("fight3") is True and pg.get("aloneResults") is True and "no session" in (pg.get("aloneStatus") or ""),
      "party: with one player left mid-game the session ends at once and they get the results: " + str(pg.get("aloneStatus"))[:80] + " won " + str(pg.get("aloneWon")))
check(pg.get("calmFight") is True and pg.get("calmRule") is True, "calm: GO and a game's rule are a title in the middle of the screen: " + str(pg.get("calmTitles"))[:200])
check(pg.get("calmChatClean") is True, "calm: the countdown, the arena line and the game's start line are not in chat: " + str(pg.get("calmChat"))[:300])
check(pg.get("calmResults") is True, "calm: the points for the game and the final results are still in chat")
check(pg.get("playItem") == "emerald", "after a session, a player at the hub holds the Play item in the middle of the hotbar: " + str(pg.get("playItem")))
pgh, pgb = pg.get("paxGhost") or {}, pg.get("paxBack") or {}
check(pgh.get("items") == ["compass", "gold_ingot", "red_bed"] and pgh.get("invulnerable") == "1b" and pgh.get("piaSeesPax") is False,
      "party: the player who is out watches as a ghost, and holds the bet ingot in the middle slot for the next round: " + str(pgh))
check(pgb.get("invulnerable") == "0b" and pgb.get("ghostItems") is False and pgb.get("piaSeesPax") is True,
      "party: in the next game that player plays again, no longer a ghost: " + str(pgb))
af = pg.get("arenasFinal") or ""
check("resetting" not in af and "running" not in af and af.count("ready") >= 5, "party: after a stopped session the arenas are ready again: " + af[:400])
try:
    vf = json.load(open("vote-bot.json"))
except Exception as e:
    vf = {"errors": [str(e)], "steps": {}}
vg = vf.get("steps", {})
_sum = lambda *keys: {k: vg.get(k) for k in keys}
check(not vf.get("errors"), "vote: the bots played the session without errors " + str(vf.get("errors"))[:300])
check(vg.get("starting") is True and vg.get("betsOpen") is True and vg.get("betMenu") == [True, True, True, 2], "bets: before the first game the BET menu shows both heads and what each pays: " + str(vg.get("betMenu")) + " " + str(vg.get("betMenuSeen"))[:500])
check(all(vg.get(k) is True for k in ("bet", "tooMuch", "betSelf", "closed")), "bets: one bet of at most 100 real coins, also on yourself, and none once the games began: " + str(_sum("bet", "tooMuch", "betSelf", "closed")))
check(vg.get("side") is True and vg.get("sideLater") is True, "bets: the sidebar says 40 on Val, in the lobby and in a later game")
check(vg.get("paidVic") is True and vg.get("paidVal") is True, "bets: after the last game the winner's bets pay 1.5 times: " + str(vg.get("money")) + " " + str(vg.get("staked")))
check(vg.get("vote") is True and vg.get("voteItem") == ["paper", "paper"] and "Sumo" not in str(vg.get("choices")) and len(vg.get("choices") or []) == 2, "vote: after a game players choose from those not played yet: " + str(vg.get("voteLine")) + " " + str(vg.get("voteItem")))
check((vg.get("voteMenu") or [False])[0] is True and vg.get("voted1") is True and vg.get("votedMenu") is True, "vote: by command and in the menu that opens by itself: " + str(_sum("voteMenu", "voted1", "votedMenu")))
check(vg.get("won") is True and vg.get("game2") is True, "vote: the game with the most votes is played next: " + str(vg.get("choices")))
check(vg.get("mastered") is True and vg.get("masteredTold") is True and vg.get("level") is True, "mastery: playing and winning a game gives levels, and the last one its tag: " + str(_sum("mastered", "masteredTold", "level")))
check(vg.get("menu") == [True, True, True, True], "mastery: /mastery shows every game: " + str(vg.get("menu")) + " " + str(vg.get("menuSeen"))[:500])
check(vg.get("tag") is True and vg.get("worn") is True, "mastery: only the earned tag is among the tags, and it shows in chat: " + str(vg.get("tag")) + " " + str(vg.get("wornLine")) + " " + str(vg.get("tagMenuSeen"))[:300])
try:
    gf = json.load(open("games-bot.json"))
except Exception as e:
    gf = {"errors": [str(e)], "steps": {}}
gs = gf.get("steps", {})
check(not gf.get("errors"), "new games: the bots played them without errors " + str(gf.get("errors"))[:400])
tg = gs.get("tag", {})
print("tag:", tg)
check("Chase is now open" in (tg.get("enable") or "") and tg.get("starting") is True and tg.get("go") is True and tg.get("itLine") is True,
      "tag: an arena with spawns opens, three players start, and one of them is IT: " + str(tg.get("first")) + " " + str(tg.get("enable"))[:120])
check("1b" in (tg.get("glow") or "") and "1b" not in (tg.get("glowOther") or "1b"), "tag: the player who is IT glows, the others don't: " + str(tg.get("glow"))[-30:] + " / " + str(tg.get("glowOther"))[-30:])
check((tg.get("speedIt") or "").rstrip().endswith(": 1b") and (tg.get("speedOther") or "").count("passed") == 2,
      "tag: everyone has Speed I and the player who is IT Speed II: " + str(tg.get("speedIt"))[-60:] + " / " + str(tg.get("speedOther"))[-60:])
check("Found 1" in (tg.get("snowIt") or "") and (tg.get("snowOther") or "").count("No items") == 2,
      "tag: whoever is IT has one snowball; the others have no snowball and no bow: " + str(tg.get("snowIt")) + " / " + str(tg.get("snowOther")))
check((tg.get("snowAfter") or "").startswith("No items") and "Found 1" in (tg.get("snowAfter") or ""),
      "tag: the snowball goes to the new IT: " + str(tg.get("snowAfter")))
check(tg.get("stillIt") is True and "20.0f" in (tg.get("health") or ""), "tag: a hit from someone who isn't IT changes nothing and takes no health: " + str(tg.get("health")))
_ga = (tg.get("glowAfter") or "").split(" / ")
check(tg.get("tagged") is True and len(_ga) == 2 and ("no elements" in _ga[0] or "0b" in _ga[0]) and _ga[1].rstrip().endswith("1b"), "tag: a hit from the player who is IT passes it on, and the glow with it: " + str(tg.get("glowAfter")))
check(tg.get("out1") is True and tg.get("nextIt") is True, "tag: the player who is IT when the time runs out is out, and someone else becomes IT")
check(tg.get("winner") is True, "tag: the last player left wins: " + str(tg.get("winnerLine")))
tb = tg.get("board") or ""
check("Tag in" in tb and '"IT"' in tb and "%mg_" not in tb, "tag: the sidebar shows who is IT and their time: " + tb[-300:])
check("Chase (tag, pofarena) ready" in (tg.get("arena") or "") and "1b" not in (tg.get("glowEnd") or ""), "tag: afterwards the arena is free and nobody glows: " + str(tg.get("glowEnd"))[:160])
bp = gs.get("blockparty", {})
print("block party:", bp)
check("Disco is now open" in (bp.get("enable") or "") and bp.get("starting") is True and bp.get("round1") is True,
      "block party: an arena with a floor opens, two players start, and round 1 names a block: " + str(bp.get("block")) + " " + str(bp.get("enable"))[:120])
check("Found 1" in (bp.get("hotbar") or "") and "4" in (bp.get("slot") or "").split(":")[-1], "block party: the round's block is in the middle of the hotbar, in the hand: " + str(bp.get("hotbar")) + " / " + str(bp.get("slot")))
check(len(bp.get("colours") or []) >= 2, "block party: the floor is painted in the palette's colours: " + str(bp.get("colours")))
g = bp.get("gone") or {}
check(g.get("wrong") == 0 and g.get("air", 0) > 0, "block party: when the time is up every block but the round's is gone: " + str(g))
check("20.0f" in (bp.get("health") or ""), "block party: a punch takes no health: " + str(bp.get("health")))
check(bp.get("winner") is True, "block party: whoever isn't on the round's block is out, and the last one left wins (" + str(bp.get("rounds")) + " rounds)")
bb = bp.get("board") or ""
check("Find" in bb and "Round" in bb and "%mg_" not in bb, "block party: the sidebar shows the round, the block and the time: " + bb[-300:])
check("Disco (blockparty, pofarena) ready" in (bp.get("arena") or "") and (bp.get("floorBack") or "").count("passed") == 2,
      "block party: afterwards the floor is put back as it was and the arena is free: " + str(bp.get("floorBack")))
def _ready(st, arena, game):
    return (arena + " (" + game + ", pofarena) ready") in (st.get("arena") or "")
ld = gs.get("ladder", {})
print("ladder:", ld)
check("Climb is now open" in (ld.get("enable") or "") and ld.get("go") is True and "Found 3" in (ld.get("snowballs") or ""),
      "ladder: three players start at the bottom with 3 snowballs each: " + str(ld.get("snowballs")))
check(ld.get("farRing") == 0, "ladder: the bell can't be rung from the bottom")
check("20.0f" in (ld.get("healthSnow") or "") and ld.get("fell") is True, "ladder: a snowball never hurts, and a deadly fall is out: " + str(ld.get("healthSnow")))
check(ld.get("rang") is True and ld.get("winner") is True and _ready(ld, "Climb", "ladder"), "ladder: ringing the bell at the top wins, and the arena is free afterwards")
cr = gs.get("colourrun", {})
print("colourrun:", cr)
check("Runway is now open" in (cr.get("enable") or "") and cr.get("starting") is True and cr.get("built") == 4 and cr.get("outside") is False and cr.get("onIt") is True,
      "colour run: a 6 x 6 platform is built round the platform point, and players start on it: " + str({k: cr.get(k) for k in ("built", "outside", "onIt")}))
check(cr.get("go") is True and (cr.get("moved") or 0) >= 1, "colour run: after GO and the warning the platform slides away from where it started: " + str(cr.get("moved")))
check(cr.get("fell") is True and cr.get("winner") is True and _ready(cr, "Runway", "colourrun"), "colour run: a player left behind falls and is out, the last one wins, and the arena is free afterwards")
te = gs.get("territory", {})
print("territory:", te)
check("Paint is now open" in (te.get("enable") or "") and te.get("go") is True and te.get("paintedA") is True and te.get("paintedB") is True,
      "territory: each player paints the white block under them in their own colour")
check(te.get("locked") is True and te.get("winner") is True and te.get("captured") is True,
      "territory: a ring round a player's territory locks them in and out, the pocket becomes the ring's colour, and the last one wins")
check(te.get("standings") is True and te.get("restored") is True and _ready(te, "Paint", "territory"),
      "territory: the final standings are shown, and the floor is white again afterwards")
tv = gs.get("trivia", {})
print("trivia:", {k: v for k, v in tv.items() if k != "arena"})
check("Quiz is now open" in (tv.get("enable") or "") and tv.get("asked") is True
      and sorted([n for n in (tv.get("handA") or []) if n]) == sorted(["diamond_block", "stone", "dirt", "sand", "glass"]),
      "trivia: after the countdown the question is asked and everyone gets the same five blocks, the answer among them, in the middle of the hotbar")
check(tv.get("clickA") == "ok" and tv.get("wrongOut") is True and tv.get("winner") is True,
      "trivia: placing a wrong block is out at once, and the last one left wins")
check(tv.get("worldAir") is True and _ready(tv, "Quiz", "trivia"), "trivia: an answer is only shown to whoever placed it (the world doesn't change), and the arena is free afterwards")
sw = gs.get("slimewalls", {})
print("slimewalls:", {k: v for k, v in sw.items() if k != "arena"})
check("Slimy is now open" in (sw.get("enable") or "") and sw.get("starting") is True and sw.get("go") is True and (sw.get("slime") or 0) >= 3,
      "slime walls: after GO a slime wall slides in from the west: " + str(sw.get("slime")))
check(sw.get("winner") is True and _ready(sw, "Slimy", "slimewalls"), "slime walls: a wall pushes a player off, the last one wins, and the arena is free afterwards")
sd = gs.get("snowdown", {})
print("snowdown:", {k: v for k, v in sd.items() if k not in ("arena", "board")})
check("Snowy is now open" in (sd.get("enable") or "") and sd.get("starting") is True and sd.get("go") is True and "16" in (sd.get("snowballs") or ""),
      "snowdown: after GO everyone has 16 snowballs: " + (sd.get("snowballs") or "")[:120])
check("16" in (sd.get("afterThrows") or ""), "snowdown: snowballs never run out (still 16 after throwing): " + (sd.get("afterThrows") or "")[:120])
check("20.0f" in (sd.get("punch") or "") and "20.0f" in (sd.get("health") or ""), "snowdown: punches and snowballs never hurt: " + (sd.get("punch") or "") + " / " + (sd.get("health") or ""))
check("65.0d" in (sd.get("backOnPad") or "") and ("1770.5d" in (sd.get("backOnPad") or "") or "1790.5d" in (sd.get("backOnPad") or "")),
      "snowdown: a player who falls off goes back on the pad instead of out: " + (sd.get("backOnPad") or "")[:160])
check(sd.get("mostHits") is True and sd.get("winner") is True and _ready(sd, "Snowy", "snowdown"),
      "snowdown: three snowball hits on the same player are three points, the most hits wins when time is up, and the arena is free afterwards")
td = gs.get("trytodeath", {})
print("trytodeath:", {k: v for k, v in td.items() if k != "arena"})
check("Doom is now open" in (td.get("enable") or "") and td.get("round") is True and td.get("done") is True and td.get("back") is True,
      "trytodeath: the challenge is shown, standing on the magma does it, and the player goes back to the start")
check(td.get("out") is True and td.get("winner") is True and _ready(td, "Doom", "trytodeath"),
      "trytodeath: whoever didn't do it in time is out, the last one wins, and the arena is free afterwards")
cp = gs.get("coinparty", {})
print("coinparty:", cp)
check("They have 7 ★" in (cp.get("starSet") or "") and "They have 5 ★" in (cp.get("starRemove") or "") and "They have 6 ★" in (cp.get("starGive") or ""),
      "/star set, remove and give change a player's stars")
check("Arenas" in (cp.get("mg") or ""), "/mg is /minigames")
check(cp.get("told") is True and cp.get("started") is True, "a coin party given is announced to its owner, and opening it tells everyone")
gain = (cp.get("after") or 0) - (cp.get("before") or 0)
check(gain > 0 and gain % 40 == 0 and cp.get("noneLeft") is True,
      "coin party: picking up its gold ingots pays coins (40 each here, never kept as items), and it's used up: " + str(gain))
sn = gs.get("sniper", {})
print("sniper:", sn)
check("Range is now open" in (sn.get("enable") or "") and sn.get("team") is True and sn.get("round1") is True and "Found 1" in (sn.get("bow") or ""),
      "sniper: two players are one on each team, with a bow, and round 1 starts")
check("20.0f" in (sn.get("punch") or ""), "sniper: a punch does nothing: " + str(sn.get("punch")))
check(sn.get("won1") is True and "3" in (sn.get("downMode") or "").split(":")[-1], "sniper: one arrow takes a player down for the round, and their team loses it: " + str(sn.get("arrow1"))[:120] + " " + str(sn.get("downMode")))
check(sn.get("round2") is True and "2" in (sn.get("backMode") or "").split(":")[-1], "sniper: everyone is back for round 2: " + str(sn.get("backMode")))
check(sn.get("won2") is True and sn.get("matchWon") is True and sn.get("round3") == 0 and _ready(sn, "Range", "sniper"),
      "sniper: two rounds won is the match, with no third round; the arena is free afterwards")
mm = gs.get("murder", {})
print("murder:", mm)
r = mm.get("roles") or {}
check(mm.get("go") is True and r.get("m") and r.get("d") and r.get("i") and r.get("j") and mm.get("onlyOwn") is True,
      "murder: one Murderer, one Detective and two Innocents, each told only their own role: " + str(r))
check("passed" not in (mm.get("nameHidden") or ""), "murder: no rank tag above anyone's head: " + str(mm.get("nameHidden")))
check("Found 1" in (mm.get("sword") or "") and "Found 1" in (mm.get("dbow") or ""), "murder: the Murderer gets the sword after a moment and the Detective has the bow")
check(mm.get("knock") is True and "Found" not in (mm.get("murdererGold") or "Found"), "murder: Innocents pick up gold and 2 of it (test setting) buys the Knockback Sword; the Murderer can't take gold: " + str(mm.get("murdererGold")))
check("20.0f" in (mm.get("punch") or ""), "murder: only the Murderer's sword hurts: " + str(mm.get("punch")))
check(mm.get("misfire") is True and "20.0f" in (mm.get("jHealth") or ""), "murder: the Detective who shoots an Innocent dies, and the Innocent is unhurt: " + str(mm.get("jHealth")))
check(mm.get("dropped") is True and mm.get("taken") is True and "Found 1" in (mm.get("ibow") or ""), "murder: the dead Detective's bow drops and an Innocent picks it up")
check(mm.get("killed") is True and mm.get("secret") == 0, "murder: the Murderer's sword kills in one hit, and the message doesn't say who did it")
check(mm.get("murdererDown") is True and mm.get("win") is True and _ready(mm, "Manor", "murder"), "murder: the bow's arrow kills the Murderer and the Innocents win; the arena is free afterwards")
sb = gs.get("sabotage", {})
print("sabotage:", {k: v for k, v in sb.items() if k not in ("arena", "arenaMid", "crewHit", "cooldown")})
check("Lab is now open" in (sb.get("enable") or "") and sb.get("go") is True and len(sb.get("saboteurs") or []) == 1 and sb.get("personnel") == 4,
      "sabotage: five players start, one is told alone that they are the Saboteur and four that they are Personnel: " + str(sb.get("saboteurs")) + " / " + str(sb.get("personnel")))
check(len(sb.get("work") or []) == 3 and sb.get("sabWork") == 3 and all(any(k in j for j in sb.get("work")) for k in ("Restore Power", "Data Transfer", "Electrical Repair")),
      "sabotage: everyone is given a job of each kind the map has, the Saboteur too: " + str(sb.get("work")))
check((sb.get("kit") or "").startswith("Found 1") and "Found 1" not in (sb.get("kit") or "").split(" / ")[-1], "sabotage: only the Saboteur carries the Shiv: " + str(sb.get("kit")))
check(sb.get("heard") == 4, "sabotage: what a living player says is heard by the whole match: " + str(sb.get("heard")))
check("(5 alive)" in (sb.get("crewHit") or ""), "sabotage: one of the Personnel can't hurt another")
check(sb.get("gotYou") is True and "(4 alive)" in (sb.get("arenaMid") or "") and sb.get("toldOthers") == 0,
      "sabotage: the Saboteur's Shiv eliminates one of the Personnel, and nobody else is told: " + str(sb.get("toldOthers")))
check("(4 alive)" in (sb.get("cooldown") or ""), "sabotage: the Shiv does nothing until it is ready again")
check(sb.get("livingHeardGhost") == 0 and sb.get("ghostHears") is True,
      "sabotage: the living don't hear a player who is out, and that player still hears them: " + str(sb.get("livingHeardGhost")) + " / " + str(sb.get("ghostHears")))
check("count: 2" in (sb.get("bodyThere") or "").lower() and sb.get("sawBody") is True and sb.get("reported") is True and "Test failed" in (sb.get("bodyGone") or ""),
      "sabotage: a body lies where the player fell; a living player who clicks it reports it, the meeting says who and how long ago, and the body is cleared: "
      + str([sb.get("bodyThere"), sb.get("sawBody"), sb.get("reported"), sb.get("reportError")]))
check(sb.get("ballots") == 4 and sb.get("votesIn") is True and sb.get("nobody") is True and "(4 alive)" in (sb.get("afterMeeting") or ""),
      "sabotage: every living player gets the vote; two skips against one vote each ejects nobody, and the match goes on: "
      + str([sb.get("ballots"), sb.get("votesIn"), sb.get("nobody"), sb.get("voteError")]))
check("Found 1" in (sb.get("drive") or ""), "sabotage: a data drive taken from a terminal is carried in the hand: " + str(sb.get("drive")))
check("Sabotage" in (sb.get("panel") or "") and "blindness" in (sb.get("dark") or "") and "blindness" not in (sb.get("sabDark") or "")
      and sb.get("powerBack") is True and "blindness" not in (sb.get("light") or ""),
      "sabotage: the Saboteur's panel starts a power failure: the Personnel can't see, the Saboteur can, and resetting the Electrical panel ends it: "
      + str([sb.get("panel"), (sb.get("dark") or "")[:60], (sb.get("sabDark") or "")[:60], sb.get("powerBack"), sb.get("sabotageError"), sb.get("panelError")]))
check("Found" not in (sb.get("unarmed") or "Found") and sb.get("armed") is True, "sabotage: nobody has a sword at the start, and the Saboteur is told when theirs comes: " + str([sb.get("unarmed"), sb.get("armed")]))
check("iron_sword" not in (sb.get("emptyHands") or "iron_sword") and "iron_sword" in (sb.get("held") or "")
      and "Found 1" not in (sb.get("meetingTools") or "Found 1") and (sb.get("toolsBack") or "").count("Found 1") == 2,
      "sabotage: the Saboteur starts with an empty hand, and the Shiv and the panel are put away during a meeting: "
      + str([sb.get("emptyHands"), sb.get("held"), sb.get("meetingTools"), sb.get("toolsBack")]))
check((sb.get("deadInTab") or [False, 3])[0] is True and (sb.get("deadInTab") or [False, 3])[1] != 3, "sabotage: the tab list doesn't give away who is out: " + str(sb.get("deadInTab")))
_lp = sb.get("lamp") or {}
check(_lp.get("before") is False and _lp.get("match") is True and _lp.get("powerOut") is False and _lp.get("powerBack") is True and _lp.get("after") is False,
      "sabotage: a lamp without redstone is on in a match, off in a power failure, and as it was after the match: " + str(_lp))
# (a lit redstone torch has the lower of its two block state numbers, so the last one shown must be that one; none is shown after the failure)
check(_lp.get("torchBefore") == 0 and _lp.get("torchOut", 0) >= 2 and _lp.get("torchKinds") == 2 and _lp.get("torchLast") == "min" and _lp.get("torchAfter") == _lp.get("torchOut"),
      "sabotage: redstone torches flicker in a power failure only, and end lit: " + str(_lp))
check(_lp.get("changes", 0) >= 12 and _lp.get("kinds") == 2, "sabotage: lights near the players flicker: " + str(_lp.get("changes")) + " changes seen")
check("passed" in (sb.get("doorShut") or "") and "failed" in (sb.get("doorOpen") or ""),
      "sabotage: a door lockdown fills the doorway near the Saboteur and opens it again by itself: " + str([sb.get("doorShut"), sb.get("doorOpen")]))
_bp = sb.get("buttonPicture") or [False, ""]
_bq = [float(v) for v in re.findall(r"-?\d+\.\d+", _bp[1])][:3]
check(_bp[0] and len(_bq) == 3 and abs(_bq[0] - 1872.5) < 0.6 and abs(_bq[2] + 2.5) < 0.6, "sabotage: a click on a picture under a button is one on the button: " + str(_bp))
_pv = sb.get("pictureVent") or [False, "", ""]
_pp = [float(v) for v in re.findall(r"-?\d+\.\d+", _pv[1])][:3]
check(_pv[0] and len(_pp) == 3 and abs(_pp[0] - 1876.5) < 0.6 and abs(_pp[1] - 65) < 0.3 and 3.9 < _pp[2] < 5.0 and _pv[2].strip().endswith("0b"),
      "sabotage: a click on a picture is one on the vent behind it, and a vent in a wall lets out on the floor past its duct: " + str(_pv))
check("passed" in (sb.get("vented") or "") and "failed" in (sb.get("crewVented") or ""),
      "sabotage: a vent takes a Saboteur to the vent it is paired with, and nobody else: " + str([sb.get("vented"), sb.get("crewVented")]))
check(sb.get("oneHand") is False and sb.get("safe") is True and "(4 alive)" in (sb.get("afterSabotage") or ""),
      "sabotage: a meltdown is not stopped by one player at one panel; two holding both panels stop it, and the match goes on: "
      + str([sb.get("oneHand"), sb.get("safe")]))
check(sb.get("errors") == [] and sorted((sb.get("jobs") or {}).values()) == [3, 3, 3, 3] and sb.get("ghostDone") == 3,
      "sabotage: all four Personnel do their three jobs (generators in order, a drive carried, wires joined), the one who is out too: " + str(sb.get("jobs")) + " " + str(sb.get("errors")))
check(sb.get("count", 0) >= 1 and sb.get("win") is True and sb.get("were") is True and _ready(sb, "Lab", "sabotage"),
      "sabotage: when all the work is done the Personnel win, everyone is told who the Saboteur was, and the arena is free")
check(" Wing" in (sb.get("reportLine") or "") and ", in " in (sb.get("reportLine") or "") and " in " in (sb.get("workLine") or "") and "Wing" in (sb.get("workLine") or ""),
      "sabotage: with rooms marked, a body report says which room the body is in, and each job in a player's list says its room: "
      + str([sb.get("reportLine"), (sb.get("workLine") or "")[:200]]))
s2 = gs.get("sabotage2", {})
print("sabotage2:", s2)
check(s2.get("go") is True and s2.get("called") is True and s2.get("ballots") == 5,
      "sabotage: the emergency button calls a meeting, named for who pressed it, and all five get the vote: " + str([s2.get("sab"), s2.get("called"), s2.get("ballots")]))
check(s2.get("ejected") is True and "(4 alive)" in (s2.get("afterVote") or ""),
      "sabotage: four votes for one player eject them, and the match goes on with four: " + str([s2.get("ejected"), s2.get("voteError")]))
check(s2.get("secondCall") is False and s2.get("callInMeltdown") is False,
      "sabotage: the button works once per player, and not at all during a meltdown: " + str([s2.get("secondCall"), s2.get("callInMeltdown")]))
check(s2.get("gone") is True and s2.get("were") is True and _ready(s2, "Lab", "sabotage"),
      "sabotage: a meltdown nobody stops gives the Saboteurs the win, the result names them, and the arena is free: " + str([s2.get("gone"), s2.get("panelError")]))
check(s2.get("afkOut") is True, "a player waiting for a game who goes AFK is taken out of it and told why: " + str([s2.get("afkOut"), (s2.get("afkReload") or "")[:80]]))
st = gs.get("sabotageTeam", {})
print("sabotageTeam:", st)
check(st.get("go") is True and st.get("sameList") is True and st.get("jobs") == 4, "sabotage: the work is one list for the whole team, the Saboteur's too: " + str(st.get("list"))[:400])
check(st.get("sabCounted") == 0 and st.get("stillGoing") is True and st.get("count") == 4 and st.get("win") is True,
      "sabotage: one player can do all of the team's work and it wins; what the Saboteur does counts for nothing: " + str([st.get("sabCounted"), st.get("stillGoing"), st.get("count"), st.get("win"), st.get("errors")]))
so = gs.get("sabotageSolo", {})
check(so.get("go") is True and "Lab (sabotage, pofarena) running" in (so.get("still") or "") and "Lab (sabotage, pofarena) running" not in (so.get("after") or "Lab (sabotage, pofarena) running"),
      "sabotage: /game test on your own goes on until you leave: " + str(so)[:600])
s3 = gs.get("sabotage3", {})
print("sabotage3:", s3)
check(s3.get("go") is True and s3.get("errors") == [] and sorted((s3.get("done") or {}).values()) == [2, 2, 2, 2],
      "sabotage: work in the world: each of the Personnel reads a code at the console and presses it on nine real buttons (a wrong press starts it again),"
      + " then turns three valve wheels until the gauges read right: " + str(s3.get("done")) + " " + str(s3.get("errors")) + " " + str(s3.get("work")))
check(s3.get("win") is True and _ready(s3, "Vault", "sabotage"), "sabotage: with all of it done in the world the Personnel win, and the arena is free")
sv = gs.get("stalker", {})
print("stalker:", sv)
check(sv.get("told") is True and sv.get("go") is True, "stalker: nobody is the Hunter: every player is told they are a Runner")
check("Test failed" in (sv.get("early") or "") and sv.get("awake") is True and "count: 1" in (sv.get("count") or "").lower(),
      "stalker: the Stalker is not there during the head start, then one appears: " + str(sv.get("early")) + " / " + str(sv.get("count")))
check("leather_leggings" in (sv.get("kit") or "") and "dyed_color" in (sv.get("kit") or ""), "stalker: what the players see is a suit of dark leather armour: " + str(sv.get("kit"))[-160:])
check((sv.get("speed") or 0) > 1.5, "stalker: it walks towards a Runner it can see, at " + str(sv.get("speed")) + " blocks a second")
fh = sv.get("firstHit") or {}
vw = sv.get("view") or {}
check(sv.get("nightVision") == [True, False], "hunters: who is out has night vision, who plays has not: " + str(sv.get("nightVision")))
check((vw.get("at") or [0, 0])[1] > 75 and "0b" in vw.get("mayfly", "") and "2" in vw.get("mode", "") and not vw.get("compass") and vw.get("bed"),
      "hunters: who is out stands in the viewing area over the maze, can't fly and has the bed: " + str(vw))
check(vw.get("seen") is False and vw.get("sees") is True, "hunters: the Runner can't see who is watching from above, and they can see the Runner: " + str(vw))
check((vw.get("back") or [0, 0])[1] > 75, "hunters: who gets down into the maze is put back: " + str(vw.get("back")))
check(0 < (fh.get("health") or 0) <= 7.5, "stalker: its first hit takes a lot of health and leaves the Runner alive: " + str(fh))
check(sv.get("out") is True and sv.get("last") == 1 and "(1 alive)" in (sv.get("playsOn") or "") and "count: 1" in (sv.get("countMid") or "").lower(),
      "stalker: a second hit puts that Runner out, and the last Runner is told and plays on alone: " + str(sv.get("last")) + " / " + str(sv.get("playsOn"))[-120:])
check(sv.get("wins") is True and "Test failed" in (sv.get("gone") or "") and "Test failed" in (sv.get("bodyGone") or "") and _ready(sv, "Maze", "hunters"),
      "stalker: when the last Runner is caught the Stalker wins, it is taken away and the arena is free: " + str(sv.get("gone")))
hv = gs.get("hunters", {})
print("hunters:", hv)
check("Maze is now open" in (hv.get("enable") or "") and hv.get("go") is True and (hv.get("roles") or {}).get("h"), "hunters: one Hunter and one Runner: " + str(hv.get("roles")))
check((hv.get("held") or "").count("entity data") == 2 and (hv.get("kit") or "").count("Found 1") == 2,
      "hunters: the Hunter has a sword and iron armour and is held, unable to see, for the head start")
check(len(hv.get("placed") or []) == 2 and len(hv.get("covered") or []) == 2,
      "hunters: of the four yellow concrete blocks, two get gold on top and two get stone: " + str(hv.get("placed")) + " / " + str(hv.get("covered")))
check("count: 2" in (hv.get("goldGlow") or "").lower() and "Test failed" in (hv.get("glowGone") or ""),
      "hunters: every so often the gold blocks still to be found glow, and no outline is left after the match: " + str(hv.get("goldGlow")) + " / " + str(hv.get("glowGone")) + " / seen " + str(hv.get("glowSeen")))
check(hv.get("wallOpen") is True and hv.get("wallShut") is True and hv.get("wallBack") is True,
      "hunters: a marked piece of wall opens, shuts again, and is as it was built after the match: " + str([hv.get("wallOpen"), hv.get("wallShut"), hv.get("wallBack")]))
check("20.0f" in (hv.get("runnerHit") or ""), "hunters: a Runner can't hurt the Hunter: " + str(hv.get("runnerHit")))
check(hv.get("found") is True and "passed" in (hv.get("goneBlock") or ""), "hunters: a Runner finds a gold block, and it turns to stone")
check(hv.get("glow") is True and "glowing" in (hv.get("glowEffect") or ""), "hunters: every so often the Runners glow: " + str(hv.get("glowEffect"))[-200:])
check(hv.get("caught") is True and _ready(hv, "Maze", "hunters") and "passed" in (hv.get("goldBack") or ""),
      "hunters: catching the last Runner wins for the Hunter; afterwards the arena is back as it was saved (no gold left) and free: " + str(hv.get("goldBack")))
hs = gs.get("hide", {})
print("hide and seek:", hs)
check("Village is now open" in (hs.get("enable") or "") and hs.get("go") is True and (hs.get("roles") or {}).get("seeker"), "hide: one Seeker and one Hider: " + str(hs.get("roles")))
check("entity data: -1" in (hs.get("invisible") or "") and "passed" in (hs.get("riding") or ""), "hide: the Hider is invisible with a block riding on them: " + str(hs.get("riding")))
check("entity data" in (hs.get("seekerHeld") or ""), "hide: the Seeker is held and can't see while the Hiders hide")
check(hs.get("picked") is True, "hide: the Hider picks their block from the hotbar")
check(hs.get("seekerSees") == "crafting_table" and "passed" in (hs.get("realBlock") or ""),
      "hide: standing still, the Hider is a solid crafting table on the Seeker's screen, and the world itself is unchanged: " + str(hs.get("seekerSees")))
check(hs.get("seek") is True and hs.get("found") is True and "1b" in (hs.get("glowing") or ""), "hide: the Seeker swinging at that block gives the Hider away (they glow)")
check(hs.get("caught") is True and hs.get("win") is True and _ready(hs, "Village", "hide"), "hide: a caught Hider joins the Seekers; with none left the Seekers win: " + str(hs.get("hits")))
check("entity data" not in (hs.get("after") or "") and "passed" not in (hs.get("after") or ""), "hide: afterwards nobody is invisible and no block rides on anyone: " + str(hs.get("after"))[-160:])
cas = gs.get("casino", {})
print("casino:", cas)
_n = lambda k: cas.get(k) if isinstance(cas.get(k), (int, float)) else None
check(cas.get("buttons") == ["gold_nugget", "gold_ingot", "gold_block"] and cas.get("closeButton") == "barrier",
      "casino: /casino shows the 100, 500 and 1,000 bets (plain items without the pack) and Close: " + str(cas.get("buttons")) + " " + str(cas.get("closeButton")))
check(cas.get("spinning") is not None and all(x for x in cas.get("spinning") or [None]), "casino: a bet opens the slot machine with three reels of three symbols: " + str(cas.get("spinning")))
check(cas.get("won") is True and _n("b0") is not None and _n("b1") == _n("b0") + 500,
      "casino: a win (chance 1) pays double: the 500 bet back plus 500, and a double click spins once: " + str(cas.get("b0")) + " -> " + str(cas.get("b1")))
_pl = cas.get("payLine") or []
check(len(_pl) == 3 and len(set(_pl)) == 1, "casino: a win stops with three of the same on the pay line: " + str(_pl))
check(cas.get("announced") is True, "casino: a win is announced to everyone, with the total won (1,000)")
check(cas.get("afterButtons") == ["gold_ingot", "arrow", "barrier"], "casino: after the spin: Play again, Back and Close: " + str(cas.get("afterButtons")))
check(cas.get("againOpened") is True and cas.get("lost") is True and _n("b2") == (_n("b1") or 0) - 500,
      "casino: Play again spins again; closing the menu mid-spin still finishes it, and a loss takes the bet: " + str(cas.get("b1")) + " -> " + str(cas.get("b2")))
check(cas.get("noLossAnnounced") is True, "casino: losses are not announced")
check(cas.get("poorRefused") is True and cas.get("poorSame") is True, "casino: a player who can't afford a bet is told, and keeps their coins")
check(cas.get("clawSlots") is not None and cas.get("clawSlots")[4] == "nether_star" and cas.get("clawSlots")[1] == "hopper",
      "claw: /claw with a star opens the machine (the claw, the belt, Grab): " + str(cas.get("clawSlots")) + " " + str(cas.get("starGiven")))
check(cas.get("clawWon") is True and cas.get("clawAnnounced") is True, "claw: a grab wins a cosmetic and it is announced: " + str(cas.get("clawPrize")))
check(cas.get("clawNoStar") is True, "claw: a grab costs 3 stars; with none left, /claw says 3 are needed and that you have 0")
check(cas.get("rulesFirst") is True and cas.get("rulesFirstClaw") is True and cas.get("noMenuBeforeRules") is True,
      "casino: /casino and /claw open the rules first, and what was asked for once they are accepted")
check(cas.get("poorLost") is True and cas.get("waitRefused") is True, "casino: after a gamble the next one waits (cooldown-seconds 300)")
def near_xz(p, x, z):
    return isinstance(p, dict) and abs(p.get("x", 1e9) - x) < 1.2 and abs(p.get("z", 1e9) - z) < 1.2
gh = gs.get("ghosts", {})
go, gw, gl, ga = gh.get("out") or {}, gh.get("watch") or {}, gh.get("left") or {}, gh.get("after") or {}
check(gh.get("go") is True and gh.get("seesBefore") is True and "out" in (gh.get("outState") or ""), "ghosts: a player knocked out of a game is out and watching: " + str(gh.get("outState"))[:120] + " " + str(gh.get("error"))[:200])
check(go.get("mode") == "2" and go.get("mayfly") == "1b" and go.get("invulnerable") == "1b",
      "ghosts: they are in adventure mode, can fly and can't be hurt: " + str(go))
check(go.get("items") == ["compass", "red_bed"], "ghosts: they hold the player list (first slot) and the bed that leaves (last slot): " + str(go.get("items")))
check(go.get("aSees") is False and go.get("bSees") is False, "ghosts: the players in the game don't see them: " + str(go))
check(go.get("inTab") is True and go.get("tabMode") == 3 and ga.get("tabMode") not in (None, 3),
      "ghosts: they stay in the tab list as a spectator, and look normal again after the game: " + str([go.get("inTab"), go.get("tabMode"), ga.get("tabMode")]))
check((gh.get("health") or "").startswith("20") and gh.get("pickedUp") is False, "ghosts: damage does nothing to them and they pick nothing up: health " + str(gh.get("health")))
check((gh.get("menu") or {}).get("heads") == 2, "ghosts: the compass opens a list of the two players still in: " + str(gh.get("menu")) + " " + str(gh.get("menuError")))
check("Test passed" in (gh.get("flewToA") or "") or "Test passed" in (gh.get("flewToB") or ""), "ghosts: clicking a player in the list flies the ghost to them")
check("playing" in (gh.get("aState") or ""), "ghosts: the players carry on playing: " + str(gh.get("aState"))[:100])
check(gw.get("mode") == "2" and gw.get("invulnerable") == "1b" and gw.get("items") == ["compass", "red_bed"] and gw.get("aSees") is False,
      "ghosts: /spectate from outside makes a ghost too: " + str(gw))
check("watching" not in (gl.get("state") or "x watching") and gl.get("invulnerable") == "0b" and gl.get("mayfly") == "0b" and gl.get("ghostItems") is False and "invisibility" not in (gl.get("effects") or ""),
      "ghosts: the bed leaves the game, and they are themselves again (can be hurt, no flight, no items, not invisible): " + str(gl))
check(gh.get("won") is True and ga.get("invulnerable") == "0b" and ga.get("mayfly") == "0b" and ga.get("ghostItems") is False and "invisibility" not in (ga.get("effects") or "") and ga.get("aSees") is True,
      "ghosts: when the match ends the ghost is themselves again and the others see them: " + str(ga))
rj = gs.get("rejoin", {})
print("rejoin:", rj)
_rp = lambda k: rj.get(k) or {}
_s = lambda k: str(rj.get(k) or "")
check(rj.get("go") is True and rj.get("lateMsg") is True and rj.get("lateTold") is True and "playing" in _s("lateState")
      and near_xz(rj.get("latePos"), 1280.5, 6.5) and "2" in _s("lateMode") and rj.get("othersStill") is True,
      "rejoin: a new player joins Sumo half-way, at the free spawn, playing, and nobody else moves: " + _s("lateState") + " " + str(rj.get("latePos")))
check(rj.get("twice") is True, "rejoin: joining the same match again is refused (one entry per player)")
check("away (can come back)" in _s("awayState") and "No items" in _s("awayItems") and rj.get("backMsg") is True
      and near_xz(rj.get("backPos"), 1277.5, 3.5) and "Found 3" in _s("backItems") and "playing" in _s("backState"),
      "rejoin: a living player leaves to the hub (their own things back) and returns to the same spot with the game's items: "
      + _s("awayState") + " / " + str(rj.get("backPos")) + " / " + _s("backItems"))
check("away (can come back)" in _s("offState") and rj.get("reconMsg") is True and rj.get("reconSame") is True and "playing" in _s("reconState"),
      "rejoin: a living player who disconnects is put straight back where they were when they reconnect: " + _s("offState") + " / " + str(rj.get("reconPos")))
check("left" in _s("fledState") and "kills 1" in _s("fledKiller"),
      "rejoin: leaving in the middle of a fight is no escape: out for good, and the attacker gets the knock-out: " + _s("fledState") + " / " + _s("fledKiller"))
check(rj.get("outBack") is True and "3" in _s("outMode") and "watching" in _s("outState"),
      "rejoin: an eliminated player who comes back from the hub watches (spectator), not playing: " + _s("outState"))
check(rj.get("outReconBack") is True and "3" in _s("outReconMode") and "playing" not in _s("outReconState"),
      "rejoin: an eliminated player who reconnects is not put back as a player, and joining again they watch: " + _s("outReconState"))
check(rj.get("afterEndNew") is False, "rejoin: once the match is over nobody can come back to it: " + _s("afterEndState"))
rt = gs.get("rejoinTeams", {})
print("rejoinTeams:", rt)
check(rt.get("go") is True and len([t for t in (rt.get("teams") or {}).values() if t]) == 3, "rejoin teams: Capture the Wool with three players on two teams: " + str(rt.get("teams")))
check("away (can come back)" in str(rt.get("awayState")) and rt.get("backMsg") is True and rt.get("sameTeam") is True and "playing" in str(rt.get("backState")),
      "rejoin teams: a player who leaves and comes back is on the same team: " + str(rt.get("leaver")) + " " + str(rt.get("backState")))
check(rt.get("lateMsg") is True and rt.get("smallerSide") is True, "rejoin teams: a late player goes on the side with fewer players: " + str(rt.get("lateState")))
bc = gs.get("blockcmd", {})
print("blockcmd:", bc)
check(bc.get("set") is True and bc.get("left") is True and bc.get("title") is True,
      "blockcmd: an op sets a right-click command, a left-click command and a title on the block they look at")
check("passed" in str(bc.get("display")), "blockcmd: the title floats over the block: " + str(bc.get("display")))
check("Casino" in str(bc.get("rightTitle")) or "casino" in str(bc.get("rightTitle")).lower(),
      "blockcmd: right-clicking the shulker box opens the casino, not the box: " + str(bc.get("rightTitle")))
check("Prizes" in str(bc.get("leftTitle")), "blockcmd: left-clicking it opens the claw's prizes (like a crate preview): " + str(bc.get("leftTitle")))
check("ᴡᴀʟʟᴇᴛ" in str(bc.get("personal")) and "%" not in str(bc.get("personal")),
      "blockcmd: a title's placeholders are filled in for the viewer (%coins%, %casino_cooldown%): " + str(bc.get("personal"))[-300:])
check(bc.get("stillThere") == "red_shulker_box", "blockcmd: hitting it doesn't break it: " + str(bc.get("stillThere")))
check(bc.get("removed") is True and "passed" not in str(bc.get("displayAfter")), "blockcmd: /blockcmd remove makes it a normal block again and takes the title away")
wd = gs.get("wardrobe", {})
print("wardrobe:", wd)
check(wd.get("mainHats") == "leather_helmet" and wd.get("mainPets") == "lead" and "Pets" in str(wd.get("petsTitle")),
      "hats and pets: /cosmetics has Hats and Pets buttons, and a Pets page: " + str(wd.get("mainHats")) + " " + str(wd.get("mainPets")) + " " + str(wd.get("petsTitle")))
check(wd.get("petTry") is True and (wd.get("pet") or 0) == 1, "pets: right-clicking a pet tries it on, and it appears next to its owner: " + str(wd.get("pet")))
check(wd.get("setstand") is True and (wd.get("copy") or 0) == 1, "wardrobe: /wardrobe setstand, then /wardrobe puts a copy of the player in front of them")
check(wd.get("diamondsIn") == 0 and wd.get("helmetIn") == 1 and wd.get("doorIn") == 1,
      "wardrobe: inside, the player's items are put away and the hotbar has the wardrobe buttons: " + str([wd.get("diamondsIn"), wd.get("helmetIn"), wd.get("doorIn")]))
check(wd.get("seenBefore") is True and wd.get("hiddenFromB") is True and wd.get("hiddenFromA") is True,
      "wardrobe: the player and everyone else are hidden from each other while inside (per player)")
check(wd.get("petIn") == 0 and wd.get("copyPet") == 1 and wd.get("blocked") is True,
      "wardrobe: their real pet is put away (the pet they're trying stands by the copy instead), and other commands are blocked inside")
check("Hats" in str(wd.get("hatsTitle")) and wd.get("crown") is True and (wd.get("copyHat") or 0) >= 3,
      "wardrobe: the Hats button opens Hats; a hat given with /wardrobe give is worn, and shows on the copy: " + str(wd.get("copyHat")))
check(wd.get("copyAfter") == 0 and wd.get("diamondsAfter") == 3 and wd.get("helmetAfter") == 0 and wd.get("seenAfter") is True,
      "wardrobe: the door leaves: items back, copy gone, seen again: " + str([wd.get("copyAfter"), wd.get("diamondsAfter"), wd.get("helmetAfter"), wd.get("seenAfter")]))
check((wd.get("hatAfter") or 0) >= 3 and wd.get("hatTaken") == 0,
      "hats: outside, the player wears the crown; /wardrobe take takes it off: " + str([wd.get("hatAfter"), wd.get("hatTaken")]))
check("paper" in (wd.get("modelHat") or []) and "paper" not in (wd.get("modelReal") or ""), "hats: one from the resource pack is on the wearer's head for others, and in nobody's inventory: " + str(wd.get("modelHat")) + " " + str(wd.get("modelReal"))[:80] + " " + str(wd.get("slotError")))
check(wd.get("petParts") == 6 and wd.get("petMob") == 1, "pets: one from the resource pack walks as an unseen mob with its six parts on it: " + str([wd.get("petParts"), wd.get("petMob")]))
check(wd.get("doll") == 1 and wd.get("walkedIn") == 1 and wd.get("bright") is True, "wardrobe: a doll stands there, and walking up to it goes in, with light: " + str([wd.get("doll"), wd.get("walkedIn"), wd.get("bright")]))
check(wd.get("walkedOut") == 0 and wd.get("brightAfter") is False and wd.get("dollGone") == 0, "wardrobe: out again next to the doll and not straight back in; without a stand the doll is gone: " + str([wd.get("walkedOut"), wd.get("brightAfter"), wd.get("dollGone")]))
tr = gs.get("trails", {})
print("trails:", tr)
_ti = tr.get("pageItems") or []
check(tr.get("mainTrails") == "gray_dye" and "Trails" in str(tr.get("pageTitle")) and len([x for x in _ti if x]) == 28 and tr.get("next") == "arrow",
      "trails: /cosmetics has a Trails button; its page shows 28 trails with an arrow to the next page: " + str(tr.get("pageTitle")) + " " + str(_ti[:6]))
check(tr.get("mainArrows") == "gray_dye", "/cosmetics has an Arrow Trails button beside Trails: " + str(tr.get("mainArrows")))
check(tr.get("preview") is True, "trails: right-clicking a trail tries it on for 10 seconds")
check(isinstance(tr.get("walking"), int) and tr.get("walking", 0) >= 5 and (tr.get("still") or 0) <= 1,
      "trails: walking draws the trail for a player nearby (" + str(tr.get("walking")) + " particle packets), standing still draws nothing (" + str(tr.get("still")) + ")")
check(tr.get("hidden") is True and tr.get("preview2") is True and isinstance(tr.get("walkingHidden"), int) and tr.get("walkingHidden", 99) <= max(1, (tr.get("walking") or 0) // 5),
      "trails: a player who hides other players' trails doesn't see them (" + str(tr.get("walkingHidden")) + ")")
check(cas.get("leftAnnounced") is True and _n("b3") == (_n("b2") or 0) + 100,
      "casino: leaving during a spin still pays the win (100 bet: +100) and announces it: " + str(cas.get("b2")) + " -> " + str(cas.get("b3")))
if cs.get("mvPresent"):
    check("Admin" in (cs.get("mvRank") or "") and "passed" in (cs.get("mvThere") or ""),
          "multiverse: /mv tp <player> <world> from the console moves a player who has a rank tag to another world: " + str(cs.get("mvThere"))[:80]
          + " / " + str(cs.get("mvTp")) + " / " + str(cs.get("mvLog")) + " / " + str(cs.get("mvList"))[:160])
    check("passed" in (cs.get("mvBack") or ""), "multiverse: the player's own /mv tp <world> works too: " + str(cs.get("mvBack"))[:80] + " / " + str(cs.get("mvLog")))
    check("false" in (cs.get("mvEnforce") or "").split(" / ")[0].lower() and "false" in (cs.get("mvEnforce") or " / ").split(" / ")[-1].lower(),
          "multiverse: its game mode and flight enforcement are off, so /fly and game modes are PHUWMC's: " + str(cs.get("mvEnforce")))
else:
    print("Multiverse-Core is not on the bot server: its checks were skipped")
check("passed" in (cs.get("padHolds") or ""), "ctw: the floor under a wool can't be dug: " + str(cs.get("padHolds"))[:80])
check("Found" not in (cs.get("itemsAfter") or "Found"), "ctw: nothing from the kit or the wool comes home with the player: " + str(cs.get("itemsAfter"))[:120])
try:
    import sqlite3
    tdb = sqlite3.connect("plugins/PHUWMC/data/phuwmc.db")
    tflags = sorted(r[0] for r in tdb.execute("SELECT f.reward FROM reward_flags f JOIN players p ON p.uuid = f.uuid WHERE p.name = 'Tia' AND f.reward LIKE 'turfwars-%'"))
except Exception as e:
    tflags = ["error: " + str(e)]
check(tflags == ["turfwars-chosen:infiltrator", "turfwars-kit:infiltrator"],
      "turf wars: the bought kit is owned for good and the kit picked is saved for the next match (database): " + str(tflags))
try:
    pb = open("pause-button.txt").read()
except Exception as e:
    pb = "missing: " + str(e)
check("phuwmc" in pb.split("> dialog")[0] and "No player was found" in pb and "Unknown" not in pb and "nknown" not in pb.split("> dialog")[-1],
      "pause button: PHUWMC's data pack is loaded after a restart and its dialog phuwmc:pause exists: " + pb.replace(chr(10), " ")[:400])
try:
    c1 = open("console.log").read()
except Exception:
    c1 = ""
check("Pause button: wrote the data pack" in c1, "pause button: the first start writes the data pack and says a restart shows it")
print("named checks:", named)
sys.exit(1 if fail else 0)
PY
BOT_RC=$?

# ---- AFK Pool, /flyspeed and /hideplayers (afk-pool-bot.js) ----
python3 - afk-pool.json <<'PY'
import json, re, sys
fail = 0
def check(ok, what):
    global fail
    print(("PASS: " if ok else "::error::FAIL: ") + what)
    if not ok: fail = 1
try:
    r = json.load(open(sys.argv[1]))
except Exception as e:
    print("::error::FAIL: the AFK Pool bot did not produce a log:", e); sys.exit(1)
P = lambda n: r.get("players", {}).get(n, {})
M = lambda n: "\n".join(P(n).get("messages", []))
print("errors:", r.get("errors"))
boss, pat, staff = M("Boss"), M("Pat"), M("Staffer")
check("Flight speed set to 5/20" in boss, "an Admin sets their flight speed with /flyspeed 5")
speeds = r.get("flySpeeds") or []
fly = r.get("fly") or {}
print("fly speeds sent:", speeds)
print("fly:", {k: fly.get(k) for k in ("afterSet", "afterInvalid", "afterDeath", "onRelog", "afterReset", "deathNbt", "deathAttr", "relogNbt")})
TARGET = 0.2895 / 2
def close(v, t):
    return isinstance(v, (int, float)) and abs(v - t) < 0.002
def nbt_speed(text):
    m = re.search(r"flyingSpeed:\s*([0-9.]+)", text or "")
    if m: return float(m.group(1))
    m = re.search(r"([0-9.]+)", text or "")
    return float(m.group(1)) if m else None
def kept(packet, nbt):
    # The abilities packet carries half of Bukkit's speed. NBT may store either one.
    n = nbt_speed(nbt) if isinstance(nbt, str) else None
    packets = packet if isinstance(packet, list) else [packet]
    return any(close(s, TARGET) or close(s, 0.2895) for s in packets) or close(n, TARGET) or close(n, 0.2895)
check(any(abs(s - TARGET) < 0.002 for s in speeds), "/flyspeed 5 sends the mapped speed (0.2895 in Bukkit's 0-1 range)")
check(boss.count("whole number from 1 to 20") >= 5, "/flyspeed rejects 0, -1, 5.5, 25 and fast")
check(close(fly.get("afterInvalid"), TARGET), "/flyspeed 0, -1 and 5.5 are refused and the speed stays")
check(kept(fly.get("afterDeath"), fly.get("deathNbt")) or kept(None, fly.get("deathAttr")), "flight speed survives death")
check(kept(fly.get("onRelog"), fly.get("relogNbt")), "flight speed survives a relog")
check("Flight speed back to normal" in boss and any(abs(s - 0.05) < 0.002 for s in speeds[1:]), "/flyspeed reset goes back to the normal speed")
h = r.get("hide") or {}
print("hide:", h)
check(h.get("saw") and h.get("stillSeen") and "players are now hidden" not in boss and not any("hideplayers" in P(n).get("commands", []) for n in ("Boss", "Pat", "Staffer", "Idler")),
      "/hideplayers is gone: nobody has the command, and typing it hides nobody")
check("flyspeed" not in P("Pat").get("commands", []) and "setafkpool" not in P("Pat").get("commands", []), "a Patron sees neither /flyspeed nor /setafkpool")
check("Flight speed" not in pat, "a non-admin (Patron) is denied /flyspeed")
check("Flight speed" not in staff and "flyspeed" not in P("Staffer").get("commands", []), "a Mod can't use /flyspeed")
check("afkpool" in P("Idler").get("commands", []) and "setafkpool" not in P("Idler").get("commands", []), "a guest sees /afkpool, but not /setafkpool")
check("AFK Pool point set" in boss and "AFK Pool" in boss and "Point:" in boss, "an Admin sets the pool with /setafkpool and reads /setafkpool info")
ip = r.get("idlerPos") or {}
print("Idler after /afkpool:", ip, "rcon:", r.get("rcon", {}).get("boat"), r.get("coins"))
check(abs(ip.get("x", 0) - 200.5) < 1.5 and abs(ip.get("z", 0) - 200.5) < 1.5, "/afkpool teleports to the pool point after its countdown")
asp = r.get("autoSentPos") or {}
print("Idler auto-sent:", r.get("autoSent"), asp)
check(bool(r.get("autoSent")) and abs(asp.get("x", 0) - 200.5) < 1.5 and abs(asp.get("z", 0) - 200.5) < 1.5, "an idle player is moved to the AFK Pool by itself after auto-send-after-seconds, and told")
bp = r.get("backPos") or {}
print("back from the pool:", r.get("backPoolFree"), r.get("backDone"), bp, r.get("coinsBeforeBack"), r.get("coinsAfterBack"))
check(r.get("backPoolFree") is True and r.get("backDone") is True and abs(bp.get("x", 99) - 0.5) < 1.5 and abs(bp.get("z", 99) - 0.5) < 1.5,
      "/back from inside the AFK Pool says it's free and takes the player back to where they were")
check(r.get("backDone") is True and r.get("backPaid") is False, "/back from the AFK Pool costs nothing (no coins taken)")
check(r.get("reward1"), "standing idle in the pool pays a reward after the idle time and one full interval")
check(r.get("clickerRewards") == 0, "an autoclicker (arm swings every 1.5 s for 20 s) gets no pool rewards")
check(r.get("afkOn") and r.get("afkOff") and r.get("afkBroadcast"), "existing /afk still toggles, activity clears it, and others are told")
check(r.get("vehicleMsg") and r.get("boatRewards") == 0, "riding a boat stops a reward while the daily cap is not full (paid during the boat: %s)" % r.get("boatRewards"))
check(r.get("cartMsg") and r.get("cartRewards") == 0, "riding a minecart stops a reward while the daily cap is not full (paid during the cart: %s)" % r.get("cartRewards"))
check(r.get("reward2") and r.get("sessionCap"), "a second idle interval pays, then the per-visit cap stops rewards")
check(r.get("relogCooldown") and r.get("reenter") and r.get("reward3"), "relogging keeps the re-entry cooldown; after it a new visit pays again")
check(r.get("dayCap"), "the daily cap stops rewards")
check(r.get("paid") == [[1, 5], [1, 5], [1, 5]], "pool rewards pay the configured 1 coin and 5 XP (got %s)" % r.get("paid"))
check(r.get("left") and r.get("cooldown"), "leaving the pool stops rewards, and walking straight back in starts the re-entry cooldown")
check(r.get("paidLines") == 3, "exactly 3 pool rewards were paid and logged (got %s)" % r.get("paidLines"))
check(not r.get("errorsInLog"), "no PHUWMC errors in the console during the AFK Pool test: %s" % r.get("errorsInLog"))
sys.exit(1 if fail else 0)
PY
POOL_RC=$?
exit $(( BOT_RC || POOL_RC ))
