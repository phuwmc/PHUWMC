#!/usr/bin/env bash
# A real network: Velocity in front of two Paper 26.3 servers (nano1 the lobby, nano2 the games)
# that share one MariaDB database (the CI service). nano1 starts first as an ordinary SQLite server
# with a player's coins, level and rank, then both switch to the shared database: nano1 brings its
# data across, and bots (network-bot.js) move between the servers.
set -uo pipefail

ROOT="$(pwd)"
NET="$ROOT/net"
PASS_RCON="ci-test"
mkdir -p "$NET/velocity/plugins" "$NET/nano1/plugins" "$NET/nano2/plugins" "$NET/dl"
FAILS=0
PASSES=0
check() { if eval "$1"; then echo "PASS: $2"; PASSES=$((PASSES + 1)); else echo "::error::FAIL: $2"; FAILS=$((FAILS + 1)); fi; }
r1() { RCON_PORT=25575 python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "$@" 2>&1 | sed 's/§.//g'; }
r2() { RCON_PORT=25576 python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "$@" 2>&1 | sed 's/§.//g'; }

echo "::group::Download Paper 26.3, Velocity, ViaVersion and ViaBackwards"
cd "$NET/dl"
URL=$(curl -fsSL https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/latest | jq -r '.downloads."server:default".url')
curl -fsSL -o paper.jar "$URL"
VJSON=$(curl -fsSL https://fill.papermc.io/v3/projects/velocity)
VVER=$(echo "$VJSON" | jq -r '[.versions | to_entries[] | .value[]] | .[0]')
echo "Velocity version: $VVER"
VURL=$(curl -fsSL "https://fill.papermc.io/v3/projects/velocity/versions/$VVER/builds/latest" | jq -r '.downloads."server:default".url')
echo "Velocity: $VURL"
curl -fsSL -o velocity.jar "$VURL" || { echo "could not download Velocity"; echo "$VJSON" | head -c 2000; exit 1; }
for p in ViaVersion ViaBackwards; do
  V=$(curl -fsSL "https://hangar.papermc.io/api/v1/projects/ViaVersion/$p/latestrelease" || true)
  if ! { [ -n "$V" ] && curl -fsSL -o "$p.jar" "https://hangar.papermc.io/api/v1/projects/ViaVersion/$p/versions/$V/PAPER/download"; }; then
    mr=$(echo "$p" | tr 'A-Z' 'a-z')
    U=$(curl -fsSL -A "phuwmc/PHUWMC-ci" "https://api.modrinth.com/v2/project/$mr/version?loaders=%5B%22paper%22%5D" \
      | jq -r '([.[] | select(.version_type=="release")] + .)[0].files | (map(select(.primary)) + .)[0].url')
    curl -fsSL -o "$p.jar" "$U"
  fi
done
echo "::endgroup::"

echo "::group::Velocity: first start (makes velocity.toml and forwarding.secret)"
cd "$NET/velocity"
# The tab-list add-on, built with the plugin.
cp "$ROOT"/velocity/build/libs/phuwmc-velocity-*.jar plugins/
cp ../dl/velocity.jar .
mkfifo vin 2>/dev/null || true
( sleep 600 > vin ) &
java -Xmx512M -jar velocity.jar < vin > console-1.log 2>&1 &
VPID=$!
for i in $(seq 1 90); do grep -q 'Done (' console-1.log && break; sleep 1; done
kill -TERM "$VPID" 2>/dev/null; sleep 4; kill -9 "$VPID" 2>/dev/null || true
ls -la
python3 - <<'PY'
import re
t = open("velocity.toml").read()
t = re.sub(r'(?m)^online-mode = .*$', 'online-mode = false', t)
t = re.sub(r'(?m)^player-info-forwarding-mode = .*$', 'player-info-forwarding-mode = "modern"', t)
t = re.sub(r'(?m)^bind = .*$', 'bind = "0.0.0.0:25565"', t)
t = re.sub(r'(?ms)^\[servers\].*?(?=^\[forced-hosts\])',
           '[servers]\nnano1 = "127.0.0.1:30001"\nnano2 = "127.0.0.1:30002"\ntry = ["nano1"]\n\n', t)
t = re.sub(r'(?ms)^\[forced-hosts\].*?(?=^\[advanced\])', '[forced-hosts]\n\n', t)
open("velocity.toml", "w").write(t)
PY
SECRET=$(cat forwarding.secret)
grep -n "online-mode\|forwarding-mode\|nano1\|nano2\|try" velocity.toml
echo "::endgroup::"

# A backend: Paper behind Velocity (modern forwarding), PHUWMC, Via for the 1.21.4 bots.
backend() {
  local name=$1 port=$2 rport=$3
  cd "$NET/$name"
  cp ../dl/paper.jar .
  cp "$ROOT"/build/libs/phuwmc-core-*.jar plugins/
  cp ../dl/ViaVersion.jar ../dl/ViaBackwards.jar plugins/
  echo "eula=true" > eula.txt
  cat > server.properties <<EOF2
online-mode=false
white-list=false
server-port=$port
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
enable-rcon=true
rcon.port=$rport
rcon.password=$PASS_RCON
EOF2
  mkdir -p config
  cat > config/paper-global.yml <<EOF2
proxies:
  velocity:
    enabled: true
    online-mode: false
    secret: '$SECRET'
EOF2
}
start() {
  local name=$1 n=$2
  cd "$NET/$name"
  java -Xmx1500M -Dphuwmc.releases=http://127.0.0.1:8098/ -jar paper.jar --nogui < /dev/null > "console-$n.log" 2>&1 &
  eval "PID_$name=$!"
  for i in $(seq 1 240); do grep -q 'Done (' "console-$n.log" && break; sleep 1; done
  grep -q 'Done (' "console-$n.log" || { echo "$name did not start"; tail -80 "console-$n.log"; exit 1; }
}
stop() {
  local name=$1 rcon=$2
  $rcon stop > /dev/null
  local pid; eval "pid=\$PID_$name"
  for i in $(seq 1 60); do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
  kill -9 "$pid" 2>/dev/null || true
}
# PHUWMC's config.yml with the shared database and network blocks filled in.
phuwmc_config() {
  local name=$1
  mkdir -p "$NET/$name/plugins/PHUWMC"
  python3 "$ROOT/.github/scripts/classic-settings.py" "$ROOT/src/main/resources" "$NET/$name/plugins/PHUWMC" calm-only
  unzip -p "$ROOT"/build/libs/phuwmc-core-*.jar config.yml > "$NET/$name/plugins/PHUWMC/config.yml"
  python3 - "$NET/$name/plugins/PHUWMC/config.yml" "$name" <<'PY'
import re, sys
p, me = sys.argv[1], sys.argv[2]
t = open(p).read()
t = re.sub(r'(?ms)^storage:\n.*?(?=^\S)', 'storage:\n  type: mysql\n  host: "127.0.0.1"\n  port: 3306\n  database: "phuwmc_net"\n'
           '  user: "phuwmc"\n  password: "phuwmc"\n\n', t)
t = re.sub(r'(?ms)^network:\n.*?(?=^\S|\Z)', 'network:\n  enabled: true\n  this-server: %s\n  lobby: nano1\n  games: nano2\n'
           '  return-after-session: true\n  shared-chat: true\n  names:\n    nano1: "Lobby"\n    nano2: "Games"\n'
           '  shared-settings:\n    enabled: true\n    per-server: [spawn.yml, worlds.yml, weather-time.yml, inventories.yml, portals.yml, holograms.yml, boards.yml, particle-areas.yml]\n\n' % me, t)
open(p, "w").write(t)
PY
  grep -n "^storage:" -A3 "$NET/$name/plugins/PHUWMC/config.yml"; grep -n "^network:" -A3 "$NET/$name/plugins/PHUWMC/config.yml"
}

echo "::group::nano1, start 1: an ordinary server on SQLite, with a player who has coins, a level and a rank"
backend nano1 30001 25575
start nano1 1
stop nano1 r1
cd "$NET/nano1"
IMPORTER=$(python3 -c "import hashlib,uuid; h=bytearray(hashlib.md5(b'OfflinePlayer:Importer').digest()); h[6]=h[6]&0x0f|0x30; h[8]=h[8]&0x3f|0x80; print(uuid.UUID(bytes=bytes(h)))")
echo "Importer: $IMPORTER"
python3 - "$IMPORTER" <<'PY'
import sqlite3, sys
u = sys.argv[1]
c = sqlite3.connect("plugins/PHUWMC/data/phuwmc.db")
c.execute("INSERT INTO players (uuid, name, name_lower, last_seen) VALUES (?, 'Importer', 'importer', 1)", (u,))
c.execute("INSERT INTO balances (uuid, coins) VALUES (?, 4321)", (u,))
c.execute("INSERT INTO levels (uuid, xp, level) VALUES (?, 2700, 5)", (u,))
c.commit()
PY
printf 'players:\n  %s:\n    name: Importer\n    rank: patron\n' "$IMPORTER" > plugins/PHUWMC/data/players.yml
echo "::endgroup::"

echo "::group::Both servers on the shared database, and Velocity"
phuwmc_config nano1
backend nano2 30002 25576
phuwmc_config nano2
# The game server had its own announcements.yml before shared settings: the lobby's replaces it, and it is kept.
printf '# the game server own old file\nenabled: false\n' > "$NET/nano2/plugins/PHUWMC/announcements.yml"
start nano1 2
start nano2 1
cd "$NET/velocity"
( sleep 900 > vin ) &
java -Xmx512M -jar velocity.jar < vin > console-2.log 2>&1 &
VPID=$!
for i in $(seq 1 90); do grep -q 'Done (' console-2.log && break; sleep 1; done
grep -q 'Done (' console-2.log || { echo "Velocity did not start"; tail -60 console-2.log; }
sleep 5
echo "::endgroup::"

L1="$NET/nano1/console-2.log"; L2="$NET/nano2/console-1.log"
grep -a "Storage\|\[Network\]" "$L1" "$L2"
check "grep -aq 'Storage: MySQL phuwmc@127.0.0.1:3306/phuwmc_net ready' '$L1' && grep -aq 'Storage: MySQL' '$L2'" "both servers use the shared MySQL/MariaDB database"
check "grep -aq \"Brought this server's data into the MySQL database: .*1 balances.*player_ranks\" '$L1' && [ -f '$NET/nano1/plugins/PHUWMC/data/moved-to-mysql.txt' ] && [ -f '$NET/nano1/plugins/PHUWMC/data/phuwmc.db' ]" \
  "nano1 (the lobby) brings its SQLite data and players.yml into the empty database, and keeps both files"
check "! grep -aq \"Brought this server's data\" '$L2'" "nano2 (not the lobby) never brings its own data across"
check "grep -aq '\[Network\] This is nano1 (the lobby)' '$L1' && grep -aq '\[Network\] This is nano2 (runs Nano Games)' '$L2'" "both servers join the network"
r2 "coins Importer" "rank view Importer" "level Importer" | tee "$NET/imported.txt"
check "grep -q '4,321' '$NET/imported.txt' && grep -qi 'patron' '$NET/imported.txt'" "nano2 sees the coins and rank that came from nano1's old files"

echo "::group::nano2: an arena for Nano Games"
cd "$NET/nano2"
r2 "minigames world create mgtest" > /dev/null
mkdir -p plugins/PHUWMC/minigames/arenas
python3 - <<'PY'
pts = [(8,0),(6,6),(0,8),(-6,6),(-8,0),(-6,-6),(0,-8),(6,-6)]
def pos(x, y, z): return "    world: mgtest\n    x: %s\n    y: %s\n    z: %s\n    yaw: 0.0\n    pitch: 0.0\n" % (x, y, z)
out = "game: pillars\nenabled: false\ncorner1:\n" + pos(-20.0, 40.0, -20.0).replace("    ", "  ") + "corner2:\n" + pos(20.0, 100.0, 20.0).replace("    ", "  ")
out += "points:\n  pillar:\n"
for i, (x, z) in enumerate(pts, 1):
    out += "    '%d':\n" % i + pos(x + 0.5, 70.0, z + 0.5).replace("    ", "      ")
open("plugins/PHUWMC/minigames/arenas/Sky.yml", "w").write(out)
open("plugins/PHUWMC/party.yml", "w").write(
    "enabled: true\ngames:\n  order: [pillars]\n  disabled: []\nplayers:\n  min: 4\n  countdown-seconds: 30\n")
PY
r2 "minigames reload" "minigames enable Sky" "game status" | tee "$NET/arena.txt"
echo "::endgroup::"

# A rank put straight into the database, behind both servers' backs (as when a server was started
# before the data arrived): a login must read it.
CARA=$(python3 -c "import hashlib,uuid; h=bytearray(hashlib.md5(b'OfflinePlayer:Cara').digest()); h[6]=h[6]&0x0f|0x30; h[8]=h[8]&0x3f|0x80; print(uuid.UUID(bytes=bytes(h)))")
mysql -h 127.0.0.1 -P 3306 -uphuwmc -pphuwmc phuwmc_net -e "INSERT INTO player_ranks (uuid, name, rank_id, tags, updated) VALUES ('$CARA', 'Cara', 'patron', NULL, 1)" || echo "mysql client failed"

echo "::group::Bots across the network (network-bot.js)"
cd "$ROOT"
[ -d .bot/node_modules/mineflayer ] || { mkdir -p .bot && cd .bot && npm install --no-audit --no-fund --silent mineflayer > npm.log 2>&1 || cat npm.log; cd "$ROOT"; }
NODE_PATH="$ROOT/.bot/node_modules" timeout 540 node .github/scripts/network-bot.js "$NET/bot.json" || echo "network bot exited with $?"
echo "::endgroup::"
python3 - "$NET/bot.json" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
    for k, v in d.get("steps", {}).items():
        print(k, "=", str(v)[:400])
    print("errors:", d.get("errors"))
except Exception as e:
    print("no bot.json:", e)
PY
B="$NET/bot.json"
ok() { jq -e ".checks.$1 == true" "$B" > /dev/null 2>&1; }
check "ok lobbyArrive" "a player joining through Velocity arrives on nano1, the lobby"
check "ok statusFromGames" "the lobby's Nano Games placeholders show the game server's session"
check "ok chatToGames && ok chatToLobby" "shared chat: a line said on one server reaches the other, with no server name in front"
check "ok staffChat" "staff chat: /sc reaches staff on the other server, both ways, and nobody else"
check "ok reportAcross" "a report made on one server is told to staff on the other"
check "ok sentToGames" "/game on the lobby sends the player to nano2 and straight into the Nano Games queue"
check "ok noLeftMessage" "moving to nano2 shows no 'left the game' on the lobby"
check "ok waitingOnLobby" "the lobby shows 1 waiting for Nano Games (from nano2's status)"
check "ok rankOn2" "a rank set on nano1 is on nano2 a moment later"
check "ok coinsOn1" "coins given on nano2 show on nano1"
check "ok benKicked" "a ban made on nano2 kicks the player from nano1"
check "ok pingCountsNetwork" "the lobby's server list count is everyone on the network (1 on the lobby + 1 in a game = 2)"
check "ok pingNamesNetwork" "hovering over the player count names everyone on the network, also who is on the game server"
check "grep -aq '\[Cosmetics\] .* 0 hats, 15 pets. Coming soon (off for now): hats, pets.' '$L1'" "cosmetics: no hat designs, and hats and pets are off for now"
check "ok hatsComingSoon && ok winEffectsOpen && ok arrowTrailsOpen && ok trailsOpen" "/cosmetics hats says Coming soon.., and win effects, trails and arrow trails still open"
check "ok chatColoursPatrons" "chat colours are for Patrons: a Guest is told so, and no page opens"
check "ok chatColourOneClick" "chat colours: one click asks how long, and the other cosmetics are a click away along the top"
MATCHES=$(mysql -N -h 127.0.0.1 -P 3306 -uphuwmc -pphuwmc phuwmc_net -e "SELECT COUNT(*) FROM minigame_matches" 2>/dev/null)
echo "matches recorded: $MATCHES"
check "ok testLobby && grep -aq 'pillars match started in .* with 1 player(s)' '$L2' && grep -aq 'That was a test game (/game test): nothing was recorded' '$L2' && [ \"$MATCHES\" = 0 ]" "/game test starts a game with one player after a few seconds, and nothing is recorded for it"
check "ok maintenanceShared && ok maintenanceKicks" "/maintenance on from one server holds on both (with its message), a player who joins is sent off with it, and /maintenance off from the other server opens both"
check "grep -aq 'The network tab list is on' '$NET/velocity/console-2.log' && grep -aq 'Hearing from PHUWMC Core on' '$NET/velocity/console-2.log'" "the Velocity add-on loads, and hears from PHUWMC Core on the servers"
check "ok tabAcross" "one tab list: a player on the lobby has the player who is in a game in their list, and the other way round"
check "ok tabOnce" "back on the same server, each player is in the list once, as that server shows them"
check "ok kickAcross" "a kick from the lobby removes a player who is on the game server"
check "ok rankAtLogin" "a rank that changed in the database while a server was not told is read when the player logs in"
check "ok joinLocal && ok joinAcross && ok welcomeAcross" "a join line and the first-join welcome are shown on the other server too"
check "ok welcomeOnce && ok noLeftOnServerCommand" "changing server shows no second join line, no second welcome and no 'left' line (also with Velocity's own /server)"
check "ok noGreetingMoving" "Changing server and back: no welcome, no join line and no leave line"
check "ok leftAcross && ok leftOnce" "leaving the network from the game server shows one 'left' line on both servers"
check "ok guestNoRank && ok rankedMayRank" "/rank is refused for a player on the default rank and works for a ranked player"
check "ok tpGoing && ok tpArrived && ok tpNear" "/tp <player> takes staff to a player on the other server, next to them"
ok modMenuNetwork || jq -c '.. | objects | select(has("modHeadsWith")) | {modHeadsWith, modHeadsWithout, listAfterKick}' "$B"
check "ok modMenuNetwork" "the moderation menu's Online list has the players of the other server too"
check "ok kickDisconnects" "a kicked player is off the network, not dropped onto the lobby"
check "ok banishAcross && ok banishRank" "banish from the other server removes the player and resets their rank"
check "ok bedOnGames" "the Lobby bed is in the far right hotbar slot on nano2, the game server"
check "ok noBedOnLobby" "there is no Lobby bed on nano1, the lobby"
check "ok backToLobby" "/lobby on nano2 brings the player back to the lobby"

echo "::group::Shared settings: one edit, both servers"
P1="$NET/nano1/plugins/PHUWMC"; P2="$NET/nano2/plugins/PHUWMC"
grep -a "\[Shared settings\]" "$L1" "$L2" | cut -c1-400
check "grep -aq '\[Shared settings\] Shared with the network: ' '$L1' && grep -aq '\[Shared settings\] Took 1 file(s) from the network: announcements.yml' '$L2' && cmp -s '$P1/announcements.yml' '$P2/announcements.yml' && grep -lq 'game server own old file' '$P2'/backups/settings/announcements.yml.*" \
  "shared settings: the lobby's files are the starting point; a game server's different file is replaced at its first start and kept in backups/settings/"
# 1. Lobby to games: a file read by several modules (everything reloads there).
sed -i 's|^  link: .*|  link: "https://discord.gg/fromlobby"|' "$P1/commands.yml"
r1 "phuwmc reload commands" > /dev/null; sleep 9
r2 "phuwmc parse link=%discord_link%" | tee "$NET/ss1.txt"
check "grep -q fromlobby '$P2/commands.yml' && grep -q 'link=.*fromlobby' '$NET/ss1.txt'" "an edit on the lobby, reloaded there, is in the game server's file and in use there seconds later"
check "ls '$P2/backups/settings/' | grep -q '^commands.yml\.'" "the game server keeps what it had before in backups/settings/"
# 2. Games to lobby: a file with its own module.
sed -i 's|^percentage: .*|percentage: 40|' "$P2/sleep.yml"
r2 "phuwmc reload sleep" > /dev/null; sleep 9
check "grep -q '^percentage: 40' '$P1/sleep.yml' && grep -aq '\[Sleep\] 40% of players' '$L1'" "an edit on the game server reaches the lobby the same way, and its module reloads"
# Undo: the version before the last change comes back on both servers; undoing again brings the change back.
r1 "phuwmc shared undo sleep" > /dev/null; sleep 9
check "grep -q '^percentage: 25' '$P1/sleep.yml' && grep -q '^percentage: 25' '$P2/sleep.yml' && grep -aq 'undid the last change to sleep.yml' '$L1'" "/phuwmc shared undo puts a file back as it was before its last change, on both servers"
r2 "phuwmc shared undo sleep.yml" > /dev/null; sleep 9
check "grep -q '^percentage: 40' '$P1/sleep.yml' && grep -q '^percentage: 40' '$P2/sleep.yml'" "undoing again (from the other server) brings the change back"
# 3. A file with a mistake stays home.
printf 'percentage: 55\nworlds: [unclosed\n' > "$P1/sleep.yml"
r1 "phuwmc reload sleep" > /dev/null; sleep 9
check "grep -q '^percentage: 40' '$P2/sleep.yml' && grep -aq '\[Shared settings\] sleep.yml was not shared' '$L1'" "a file with a YAML mistake is not shared: the other server keeps the last working version"
sed -i 's|^percentage: .*|percentage: 40|; s|^worlds: .*|worlds: []|' "$P1/sleep.yml"
r1 "phuwmc reload sleep" > /dev/null; sleep 4
# 4. A per-server file is left alone.
sed -i 's|per-world-spawns: false|per-world-spawns: true|' "$P1/spawn.yml"
r1 "phuwmc reload spawn" > /dev/null; sleep 9
check "grep -q 'per-world-spawns: false' '$P2/spawn.yml'" "spawn.yml is per server: an edit on the lobby does not reach the game server"
# 5. Both edited the same file: the one reloaded is used, the other edit is kept.
sed -i 's|^percentage: .*|percentage: 61|' "$P2/sleep.yml"
sed -i 's|^percentage: .*|percentage: 72|' "$P1/sleep.yml"
r1 "phuwmc reload sleep" > /dev/null; sleep 9
check "grep -q '^percentage: 72' '$P2/sleep.yml' && grep -lq '^percentage: 61' '$P2'/backups/settings/sleep.yml.* && grep -aq 'sleep.yml was changed on Lobby while it had edits here' '$L2'" \
  "both servers edited one file: the reloaded one is used everywhere, and the other edit is kept in backups/settings/"
r1 "phuwmc check" | tee "$NET/check1.txt"
r2 "phuwmc check" | tee "$NET/check2.txt"
check "grep -q 'settings files read without mistakes' '$NET/check1.txt' && grep -q 'Storage: MySQL' '$NET/check1.txt' && grep -q 'Network: this is nano1 (the lobby); shared settings on' '$NET/check1.txt'" "/phuwmc check on the lobby: files, storage and network are fine"
check "grep -q 'No spawn point is set on this server' '$NET/check2.txt' && grep -q '1 of 1 arenas are ready to play' '$NET/check2.txt'" "/phuwmc check on the game server: says the spawn is not set, and counts the arenas that are ready"
check "! grep -aq 'Velocity calls this server' '$L1' '$L2' && ! grep -q 'has not been checked yet' '$NET/check1.txt'" "the servers asked Velocity for their names, and they match config.yml"
printf 'percentage: 55\nworlds: [unclosed\n' > "$P2/tpa.yml"
check "grep -q 'No games hub is set' '$NET/check2.txt' && grep -q 'No results area is set' '$NET/check2.txt'" "/phuwmc check on the game server lists what is still to set up: the hub and the results area"
r2 "phuwmc check" | tee "$NET/check3.txt"
check "grep -q \"tpa.yml can't be read\" '$NET/check3.txt' && grep -q 'line 2' '$NET/check3.txt'" "/phuwmc check names a file with a mistake, and the line"
r1 "phuwmc status" | tee "$NET/status1.txt"
check "grep -q 'Lobby (this server): .* players, TPS' '$NET/status1.txt' && grep -q 'Games: .* players, TPS .* ms a tick, v' '$NET/status1.txt' && grep -q 'Setup: ' '$NET/status1.txt'" "/phuwmc status shows both servers (players, TPS, version) and whether the setup needs anything"
r1 "phuwmc shared" | tee "$NET/ss-status.txt"
check "grep -q 'the same on every server' '$NET/ss-status.txt' && grep -q 'This server only: .*spawn.yml' '$NET/ss-status.txt'" "/phuwmc shared says what is in step and what stays on this server"
echo "::endgroup::"

echo "::group::Reload everywhere"
# /phuwmc reload on the lobby reloads the same module on the game server.
r1 "phuwmc reload afk" > "$NET/reload-everywhere.txt"
sleep 5
cat "$NET/reload-everywhere.txt"
check "grep -q 'other servers are reloading' '$NET/reload-everywhere.txt'" "/phuwmc reload says the other servers are reloading too"
check "grep -aq '\[Network\] Reloaded afk because nano1 was reloaded: ' '$NET/nano2/console-1.log'" "the game server reloads the module the lobby reloaded"
check "! grep -aq '\[Network\] Reloaded afk because' '$NET/nano1/console-2.log'" "the lobby does not reload again because of its own reload"
echo "::endgroup::"

echo "::group::Network Studio"
# The Studio's backend is a separate program that only talks to the database. Signed in as the owner, it
# publishes a new Patron colour; both servers must take it and say which version they now run.
[ -d .bot/node_modules/ws ] || { cd .bot && npm install --no-audit --no-fund --silent ws > npm-ws.log 2>&1 || cat npm-ws.log; cd "$ROOT"; }
NODE_PATH="$ROOT/.bot/node_modules" node .github/scripts/fake-discord.js 8096 > "$NET/fake-discord.txt" 2>&1 &
FPID=$!
STUDIO_JAR=$(ls "$ROOT"/studio-server/build/libs/phuwmc-studio-*.jar | head -1)
STUDIO_DB_URL=127.0.0.1:3306/phuwmc_net STUDIO_DB_USER=phuwmc STUDIO_DB_PASSWORD=phuwmc STUDIO_SETUP_CODE=ci-setup-code \
  STUDIO_DISCORD_API=http://127.0.0.1:8096/api DISCORD_BOT_TOKEN=ci-bot-token \
  STUDIO_RELEASES_URL=http://127.0.0.1:8098/releases.json STUDIO_INSECURE_COOKIES=true PORT=8099 java -jar "$STUDIO_JAR" > "$NET/studio-log.txt" 2>&1 &
SPID=$!
for _ in $(seq 1 40); do curl -sf http://127.0.0.1:8099/api/health > /dev/null && break; sleep 1; done
S=http://127.0.0.1:8099/api
JAR_C="$NET/studio-cookies"
sapi() { curl -s -b "$JAR_C" -c "$JAR_C" -H 'X-Studio: 1' -H 'Content-Type: application/json' "$@"; }
code() { curl -s -o /dev/null -w '%{http_code}' "$@"; }
check "[ \"\$(code $S/health)\" = 200 ]" "the Studio starts and reaches the database"
check "[ \"\$(code $S/servers)\" = 401 ]" "the Studio refuses a visitor who is not signed in"
curl -s -D "$NET/studio-page-headers.txt" http://127.0.0.1:8099/ > "$NET/studio-page.txt"
check "grep -q '<title>Network Studio</title>' '$NET/studio-page.txt'" "the Studio serves its pages"
check "grep -qi \"content-security-policy: default-src 'self'\" '$NET/studio-page-headers.txt'" "the pages are sent with a content security policy"
ASSET=$(grep -o '/assets/[A-Za-z0-9._-]*\.js' "$NET/studio-page.txt" | head -1)
check "[ -n \"$ASSET\" ] && [ \"\$(code http://127.0.0.1:8099$ASSET)\" = 200 ]" "and the script the page needs"
check "[ \"\$(code --path-as-is http://127.0.0.1:8099/assets/../../etc/passwd)\" != 200 ]" "a path outside the pages is not served"
check "[ \"\$(code -X POST -H 'Content-Type: application/json' -d '{}' $S/login)\" = 403 ]" "a request that does not come from the Studio's pages is refused"
sapi -d '{"code":"wrong","username":"owner","password":"quiet-river-lamp-42"}' $S/setup > "$NET/studio-setup-wrong.txt"
check "grep -q 'setup code is not right' '$NET/studio-setup-wrong.txt'" "the owner account cannot be made without the setup code"
sapi -d '{"code":"ci-setup-code","username":"owner","password":"short"}' $S/setup > "$NET/studio-setup-weak.txt"
check "grep -q 'Choose another password' '$NET/studio-setup-weak.txt'" "a short password is refused"
sapi -d '{"code":"ci-setup-code","username":"owner","password":"quiet-river-lamp-42"}' $S/setup > "$NET/studio-setup.txt"
check "jq -e '.ok == true' '$NET/studio-setup.txt' > /dev/null" "the owner account is made with the setup code"
sapi -d '{"code":"ci-setup-code","username":"second","password":"quiet-river-lamp-43"}' $S/setup > "$NET/studio-setup-again.txt"
check "grep -q 'already set up' '$NET/studio-setup-again.txt'" "a second account cannot be made with the setup code"
sapi -d '{"username":"owner","password":"wrong-wrong-wrong"}' $S/login > "$NET/studio-login-wrong.txt"
check "grep -q 'not right' '$NET/studio-login-wrong.txt'" "a wrong password does not sign in"
check "[ \"\$(code -b '$JAR_C' $S/servers)\" = 401 ]" "and leaves the visitor signed out"
sapi -d '{"username":"owner","password":"quiet-river-lamp-42"}' $S/login > "$NET/studio-login.txt"
check "jq -e '.ok == true' '$NET/studio-login.txt' > /dev/null" "the owner signs in"
sapi $S/servers > "$NET/studio-servers.txt"
cat "$NET/studio-servers.txt" | cut -c1-600
check "jq -e '[.servers[] | select(.online) | .server] | (index(\"nano1\") != null and index(\"nano2\") != null)' '$NET/studio-servers.txt' > /dev/null" "the Studio lists nano1 and nano2 as online"
sapi "$S/file?path=ranks.yml" > "$NET/studio-ranks.txt"
python3 - "$NET/studio-ranks.txt" "$NET/studio-publish.txt" "$NET/studio-broken.txt" <<'PY'
import json, sys
f = json.load(open(sys.argv[1]))
c = f["content"]
i = c.index("\n  patron:")
j = c.index("prefix-color:", i)
k = c.index("\n", j)
changed = c[:j] + 'prefix-color: "#FF7AD9"' + c[k:]
json.dump({"path": "ranks.yml", "content": changed, "baseHash": f["hash"]}, open(sys.argv[2], "w"))
json.dump({"path": "ranks.yml", "content": changed + "\nbroken: [unclosed\n", "baseHash": f["hash"]}, open(sys.argv[3], "w"))
PY
check "[ -s '$NET/studio-publish.txt' ]" "the Studio reads ranks.yml as the network has it"
sapi -d @"$NET/studio-broken.txt" $S/publish > "$NET/studio-published-broken.txt"
check "grep -q 'the file has a mistake' '$NET/studio-published-broken.txt'" "a file with a mistake is not published"
check "! grep -q 'FF7AD9' '$NET/nano1/plugins/PHUWMC/ranks.yml'" "and nothing reached a server"
sapi -d @"$NET/studio-publish.txt" $S/publish > "$NET/studio-published.txt"
cat "$NET/studio-published.txt"
PUB=$(jq -r '.id // empty' "$NET/studio-published.txt")
check "[ -n '$PUB' ]" "the new Patron colour is published"
for _ in $(seq 1 40); do
  sapi "$S/publish?id=$PUB" > "$NET/studio-status.txt"
  jq -e '.appliedEverywhere == true' "$NET/studio-status.txt" > /dev/null 2>&1 && break
  sleep 1
done
cat "$NET/studio-status.txt"
check "jq -e '[.servers[] | select(.server == \"nano1\" or .server == \"nano2\") | .state] == [\"applied\", \"applied\"]' '$NET/studio-status.txt' > /dev/null" "nano1 and nano2 both report the published version as applied"
check "grep -q 'FF7AD9' '$NET/nano1/plugins/PHUWMC/ranks.yml'" "the lobby's ranks.yml has the new colour"
check "grep -q 'FF7AD9' '$NET/nano2/plugins/PHUWMC/ranks.yml'" "the game server's ranks.yml has the new colour"
sapi -d @"$NET/studio-publish.txt" $S/publish > "$NET/studio-published-stale.txt"
check "grep -q 'changed on the network' '$NET/studio-published-stale.txt'" "publishing over a version that has moved on is refused"
sapi $S/audit > "$NET/studio-audit.txt"
check "jq -e '[.entries[].action] | (index(\"published\") != null and index(\"signed-in\") != null and index(\"sign-in-refused\") != null)' '$NET/studio-audit.txt' > /dev/null" "the audit log has the sign-ins and the publish"
# The same thing through the pages, in a real browser.
[ -d .bot/node_modules/playwright ] || { cd .bot && npm install --no-audit --no-fund --silent playwright > npm-pw.log 2>&1 || cat npm-pw.log; npx playwright install --with-deps chromium > pw-install.log 2>&1 || tail -20 pw-install.log; cd "$ROOT"; }
NODE_PATH="$ROOT/.bot/node_modules" timeout 600 node .github/scripts/studio-browser.js http://127.0.0.1:8099 "$NET/studio-browser.txt" "$NET" || echo "the Studio browser test exited with $?"
cat "$NET/studio-browser.txt"
sb() { jq -e ".checks.$1 == true" "$NET/studio-browser.txt" > /dev/null 2>&1; }
check "sb signInPageShown" "in a browser: the Studio shows its sign-in page"
check "sb wrongPasswordRefused" "in a browser: a wrong password is refused with a message"
check "sb signedIn" "in a browser: the owner signs in and lands on the dashboard"
check "sb bothServersOnline" "in a browser: the dashboard shows nano1 and nano2 online"
check "sb rankEditorOpens" "in a browser: the rank editor opens on Patron"
check "sb publishDisabledUntilChanged" "in a browser: Publish is off until something is changed"
check "sb changeMarkedUnpublished" "in a browser: a change is marked as unpublished"
check "sb publishedAndAppliedOnBoth" "in a browser: after Publish, nano1 and nano2 both show Applied"
check "grep -q '7AD9FF' '$NET/nano1/plugins/PHUWMC/ranks.yml' && grep -q '7AD9FF' '$NET/nano2/plugins/PHUWMC/ranks.yml'" "and both servers' ranks.yml have the colour picked on the page"
check "grep -q '^# ' '$NET/nano2/plugins/PHUWMC/ranks.yml'" "the file's comments survive an edit made on the page"
check "sb configurationPublishes" "in a browser: two AFK settings are found, changed and applied on both servers"
check "grep -q '^auto-afk-minutes: 17' '$NET/nano1/plugins/PHUWMC/afk.yml' && grep -q '^auto-afk-minutes: 17' '$NET/nano2/plugins/PHUWMC/afk.yml'" "and both servers' afk.yml have them"
check "sb earlierVersionComesBack" "in a browser: an earlier version can be brought back into the editor, and discarded"
check "sb serverPageInStep" "in a browser: the server page says nano2 runs the network's settings"
check "sb searchOpensARank" "in a browser: Ctrl K finds a rank and opens it"
check "sb announcementSentFromThePage" "in a browser: an announcement is written and sent, and both servers' answers appear"
check "sb automaticMessagePublishes" "in a browser: an automatic message is switched and applied on both servers"
check "sb moderationPageOpens" "in a browser: the Moderation page shows the real punishments"
check "sb economyPageOpens" "in a browser: the Economy page shows the real balances"
check "sb minigamesPageOpens" "in a browser: the Minigames page shows the session and the games, and does not offer Stop without one"
check "sb ranksAndTagsOpen" "in a browser: the ranks and tags page shows the shared settings with the pictures of the pack, and tries a tag on"
check "sb tagGiven" "in a browser: a tag is given to a player on its own page, shown on theirs, and taken away again"
check "sb tagMade" "in a browser: a new tag is made with its days and applied on both servers"
check "sb changeUndone" "in a browser: what changed is told in words, and one tap takes it back"
check "sb gamePagePublishes" "in a browser: a game's page changes two files with one Publish, applied on both servers"
check "sb messagePublishes" "in a browser: a message is found by its words, changed and applied on both servers"
check "sb minecraftPictures" "in a browser: previews have Minecraft's own letters and items, fetched from Mojang"
check "sb themeSwitches" "in a browser: a Christmas look is made aside and switched on for everyone"
check "sb searchFindsBySense" "in a browser: \"coins for winning\" finds the setting, and the page is kept on the Dashboard"
for _ in $(seq 1 25); do grep -q 'E5484D' "$NET/nano1/plugins/PHUWMC/branding.yml" && grep -q 'E5484D' "$NET/nano2/plugins/PHUWMC/branding.yml" && break; sleep 1; done
check "grep -q 'E5484D' '$NET/nano1/plugins/PHUWMC/branding.yml' && grep -q 'E5484D' '$NET/nano2/plugins/PHUWMC/branding.yml' && [ ! -e '$NET/nano1/plugins/PHUWMC/@theme-1' ]" "and both servers have the colours of the theme, and nothing of the themes kept aside"
# Holograms and boards: each server its own, changed in the Studio, and what is made in the game arrives there.
sapi "$S/file?path=@nano2/holograms.yml" > "$NET/holo.txt"
jq -c '{path: .path, baseHash: .hash, content: (.content | sub("holograms: \\{\\}"; "holograms:\n  studio-made:\n    world: world\n    x: 0.5\n    y: 80.0\n    z: 0.5\n    lines:\n      - \"<gold>From the Studio\""))}' "$NET/holo.txt" > "$NET/holo-new.txt"
sapi -d @"$NET/holo-new.txt" $S/publish > "$NET/holo-published.txt"; cat "$NET/holo-published.txt"; echo
for _ in $(seq 1 25); do grep -q 'studio-made' "$NET/nano2/plugins/PHUWMC/holograms.yml" && break; sleep 1; done
check "grep -q 'studio-made' '$NET/nano2/plugins/PHUWMC/holograms.yml' && ! grep -q 'studio-made' '$NET/nano1/plugins/PHUWMC/holograms.yml'" "Holograms: one changed in the Studio reaches its own server only"
sleep 3; r2 "hologram list" > "$NET/holo-list.txt"; cat "$NET/holo-list.txt"
check "grep -q studio-made '$NET/holo-list.txt'" "Holograms: and the server shows it"
printf '# from the game\n' >> "$NET/nano1/plugins/PHUWMC/holograms.yml"
for _ in $(seq 1 25); do sapi "$S/file?path=@nano1/holograms.yml" | grep -q 'from the game' && break; sleep 1; done
check "sapi '$S/file?path=@nano1/holograms.yml' | grep -q 'from the game'" "Holograms: a change made on the server is in the Studio without a reload"
check "sb newPagesOpen" "in a browser: Analytics, Events, Servers and Live chat open with real data"
check "sb appearancePublishes" "in a browser: a line of the tab list is changed on the Appearance page and applied on both servers"
check "grep -q 'From the Studio' '$NET/nano1/plugins/PHUWMC/tab.yml' && grep -q 'From the Studio' '$NET/nano2/plugins/PHUWMC/tab.yml'" "and both servers' tab.yml have the line"
check "sb textEditor" "in a browser: a settings file is changed as text, a mistake can't be published, and it is applied on both servers"
check "sb auditLogShowsThePublish" "in a browser: the audit log shows the publish"
check "sb signOutReturnsToSignIn" "in a browser: Sign out returns to the sign-in page"
sapi -d '{"title":"Build the Sabotage map 🗺","note":"","status":"todo"}' $S/todo/save > /dev/null
TID=$(sapi $S/todo | jq -r '.items[0].id // empty')
sapi -d "{\"id\":\"$TID\",\"title\":\"Build the Sabotage map 🗺\",\"note\":\"rooms first\",\"status\":\"doing\"}" $S/todo/save > /dev/null
sapi $S/todo > "$NET/studio-todo.txt"
check "jq -e '(.items | length) == 1 and .items[0].status == \"doing\" and .items[0].note == \"rooms first\" and (.items[0].title | endswith(\"🗺\"))' '$NET/studio-todo.txt' > /dev/null" "a to-do item is added and changed"
sapi -d "{\"id\":\"$TID\"}" $S/todo/delete > /dev/null
check "[ \"\$(sapi $S/todo | jq '.items | length')\" = 0 ]" "and removed"
# A finished match for the Minigames page to list (no whole match is played in this test). Cara won it.
mysql -h 127.0.0.1 -P 3306 -uphuwmc -pphuwmc phuwmc_net -e "INSERT INTO minigame_matches (game, arena, started, ended, players, winner, result) VALUES ('pillars', 'Sky', UNIX_TIMESTAMP() * 1000 - 300000, UNIX_TIMESTAMP() * 1000 - 60000, 4, '$CARA', 'win')" || echo "no match written"
# The Players page's changes, on a player who is on the lobby at that moment.
DB_CMD='["mysql","-N","-h","127.0.0.1","-P","3306","-uphuwmc","-pphuwmc","phuwmc_net","-e"]' NODE_PATH="$ROOT/.bot/node_modules" timeout 700 node .github/scripts/studio-players.js $S "$JAR_C" "$NET/studio-players.txt" || echo "the Studio players test exited with $?"
cat "$NET/studio-players.txt"
sp() { jq -e ".checks.$1 == true" "$NET/studio-players.txt" > /dev/null 2>&1; }
check "sp found" "Studio players: a player is found by part of their name, with the server they are on"
check "sp packRefused" "Resource pack: a .zip that is not a pack is refused with why"
check "sp packOffered" "Resource pack: once switched on, a player is offered it with its fingerprint, and what they download is the pack"
check "sp packCounted" "Resource pack: the Studio sees that a player loaded it"
check "sp packAgain" "Resource pack: a download that failed is offered once more"
check "sp packRedraws" "Resource pack: once it has loaded, the names over heads are drawn again, so no empty boxes stay"
check "sp packFollows" "Resource pack: a player keeps it on every change of server; it is neither taken away nor sent again"
check "sp fadeArrives" "Changing server: the screen is dark on arrival and fades in once the world is there"
check "sp packOff" "Resource pack: switched off, it is taken away and no longer served"
check "sp coinsRight && sp cannotOverspend" "Studio players: coins are added and taken, with a note, and never below zero"
check "sp coinsShown" "Studio players: the server shows the new balance"
check "sp rankShown && sp unknownRankRefused" "Studio players: a rank applies on the server, and an unknown one is refused"
check "sp muteTold && sp reasonNeeded" "Studio players: a mute reaches the player with its reason, and a reason is required"
check "sp liftTold" "Studio players: a mute is lifted, once"
check "sp coinsOnScreen" "Studio players: the scoreboard on the player's screen shows the new balance"
check "sp warnTold" "Studio players: a warning reaches the player"
check "sp freezeHolds && sp freezeTold && sp freezeLifted" "Studio players: a freeze applies, is told, is listed as active, and is lifted"
check "sp kicked && sp offlineKickRefused" "Studio players: a kick removes the player with its reason, and is refused when they are gone"
check "sp announced" "Studio announcements: one sent now reaches a player, with their name filled in"
check "sp announceCounted" "Studio announcements: each server says how many players saw it"
check "sp announceTimed" "Studio announcements: one set for later arrives by itself, not before"
check "sp announceOnlyThere" "Studio announcements: one for another server, and a cancelled one, do not arrive"
check "sp announceChecked" "Studio announcements: an empty one, an unknown server and too much repeating are refused"
check "sp reportListed && sp reportHandled" "Studio moderation: a player's report is listed, and handled once"
check "sp sessionRefuses" "Studio session: skipping without a session is answered with why, and an unknown action is refused"
check "sp sessionWaiting && sp sessionListsGames" "Studio session: the players waiting and the games that are ready are shown"
check "sp sessionStarts" "Studio session: Start now starts it with the players waiting"
check "sp announceCalm" "Studio announcements: one that is not for players in a game does not reach them"
check "sp sessionStops" "Studio session: Stop ends it"
check "sp economy && sp games" "Studio economy and games: totals, richest, this week, latest movements and matches are the real ones"
check "sp chatShown" "Studio live chat: what a player says appears"
check "sp chatAnswered" "Studio live chat: the answer reaches players, once, and is kept in the list"
check "sp commandsListed" "Studio commands: the servers say which commands they have"
check "sp commandOwn && sp commandName && sp commandStaff" "Studio commands: one of the owner's own and another name work without a restart, and one for staff is refused to others"
check "sp commandOff && sp commandsBack" "Studio commands: one that is switched off is refused, and works again when it is switched on"
check "sp momentShown" "Studio moments: a title, sound and particles are shown to the owner in the game"
check "sp eventStarts" "Studio events: one starts at its time, is announced, and shows as a placeholder"
check "sp eventChecked" "Studio events: too much, and one longer than its own repeat, are refused"
check "sp eventEnds" "Studio events: taking it off the plan ends it"
check "sp giftXp" "Studio gifts: XP is added"
check "sp giftCosmetic" "Studio gifts: a cosmetic is given once and told, and one that does not exist is refused"
check "sp questsGreet && [ \"\$(grep -ah '\[Quests\] Today' '$L1' | tail -1 | sed 's/.*Today: //; s/\. [0-9]* achieve.*//')\" = \"\$(grep -ah '\[Quests\] Today' '$L2' | tail -1 | sed 's/.*Today: //; s/\. [0-9]* achieve.*//')\" ] && grep -aq '\[Quests\] Today' '$L1'" "Quests: both servers have the same three of the day, and the player is told once they have accepted the rules"
check "sp playtimeRewards" "Playtime rewards: time AFK does not count, one and then all that wait are claimed, each once"
check "sp streakTitle" "Daily streak: the first visit of a day shows 'Day 1 streak' as a title"
check "sp cosmeticsReach && sp cosmeticsChecked" "Cosmetic maker: what is made in the Studio reaches both servers, and what makes no sense is refused"
check "sp cosmeticGiftOnly && sp cosmeticTag" "Cosmetic maker: a tag that is only given is hidden from others, and shows in chat once it is given and worn"
check "sp rewards" "/rewards: a welcome back gift and the daily reward are claimed on the shared database, each once"
check "sp collection" "/collection: shows what the player has and how to get the rest"
check "sp tagsEarned" "Tags: OG and Beta are given by themselves to who has earned them"
check "sp tagsTwo && sp tagsRow" "Tags: two show at once, in front of the rank, and a third is refused"
check "sp cosmeticTrail" "Cosmetic maker: a made trail is worn, and walking leaves its particles"
check "sp cosmeticCounted && sp cosmeticGone" "Cosmetic maker: the Studio counts who has and wears it, and a deleted one is gone from the game"
check "sp mapSwitched" "Map manager: a map is switched off and on again on the game server"
check "sp mapsCounted && sp mapPhoto" "Map manager: games on it are counted, and its picture is only for who is signed in"
check "sp friendBack" "Friends: a request that is taken back is gone on both servers, and its old [Yes] asks nothing in return"
check "sp friendButtons" "Friends: the buttons of a request in chat carry the name of who asked"
check "sp friends" "Friends: asked and answered, told when a friend comes online on another server, and shown there"
check "sp leaveToLobby" "Leaving the queue on the game server takes the player back to the lobby server"
check "sp leaveStraight" "Leaving the queue goes straight to the lobby server, without a teleport on the game server first"
check "sp partyAcross" "Parties across servers: invited and accepted from another server, and the leader joining a game brings the member along"
check "sp timeline" "Studio players: the timeline has visits, coins, punishments and reports, and notes are kept"
check "sp analytics" "Studio analytics: days, new players, hours and games are counted"
check "sp banRemoves" "Studio players: a ban removes the player at once"
check "sp banHolds" "Studio players: and keeps them out, with the reason"
# The showcase: shared by the game server, put up by the lobby, replaced by the next one with the ground put back.
r2 "forceload add 2000 2000 2015 2015" "sleep:2" "fill 2000 100 2000 2008 100 2008 minecraft:grass_block" "fill 2003 101 2003 2005 104 2005 minecraft:gold_block" > /dev/null
r1 "forceload add 2990 2990 3010 3010" "sleep:2" "fill 2990 99 2990 3010 99 3010 minecraft:stone" "showcase set world 3000 100 3000" > /dev/null
W2=$(python3 - "$NET/nano2/server.properties" <<'PY'
import sys
print(next((l.split("=",1)[1].strip() for l in open(sys.argv[1]) if l.startswith("level-name=")), "world"))
PY
)
r2 "showcase share $W2 2000 100 2000 2008 108 2008 Ana's tower" | tee "$NET/show.txt"; sleep 8
r1 "execute if block 3000 100 3000 minecraft:gold_block" "execute if block 2996 99 2996 minecraft:grass_block" "execute if block 3000 104 3000 minecraft:air" "showcase" | tee -a "$NET/show.txt"
check "[ \$(grep -ci 'test passed' '$NET/show.txt') -eq 3 ] && grep -q \"Ana's tower\" '$NET/show.txt'" "Showcase: a build shared by the game server stands in the lobby"
r2 "fill 2000 100 2000 2008 104 2008 minecraft:air" "fill 2000 100 2000 2002 101 2002 minecraft:diamond_block" "showcase share $W2 2000 100 2000 2002 101 2002 Ben" > /dev/null; sleep 8
r1 "execute if block 3000 100 3000 minecraft:diamond_block" "execute if block 2996 99 2996 minecraft:stone" "execute if block 3000 101 3000 minecraft:air" "showcase remove" "sleep:2" "execute if block 3000 99 3000 minecraft:stone" | tee "$NET/show2.txt"
check "[ \$(grep -ci 'test passed' '$NET/show2.txt') -eq 4 ]" "Showcase: the next one replaces it, and the ground of the lobby is as it was"
check "sp unbanLetsIn" "Studio players: lifting it lets them back in"
# The Discord bot, against a pretend Discord that keeps Discord's rules.
javac -d "$NET/board" "$ROOT/public-site/Leaderboard.java"
SITE_CP="$NET/board" NODE_PATH="$ROOT/.bot/node_modules" timeout 1000 node .github/scripts/studio-discord.js $S "$JAR_C" "$NET/studio-discord.txt" http://127.0.0.1:8096 \
  '["mysql","-N","-h","127.0.0.1","-P","3306","-uphuwmc","-pphuwmc","phuwmc_net","-e"]' || echo "the Discord test exited with $?"
cat "$NET/studio-discord.txt"
sd() { jq -e ".checks.$1 == true" "$NET/studio-discord.txt" > /dev/null 2>&1; }
check "sd connects" "Discord: the bot connects although it may not read messages yet, and the page says so"
check "sd noToken" "Discord: the page never gets the bot's token"
check "sd inviteAsksEnough" "Discord: the invite asks for what it needs, and not for administrator"
check "sd ranksFromTheGame" "Discord: the ranks come from the running server"
check "sd readsAfterSwitch" "Discord: it reads messages once that is allowed"
check "sd refusesUnsafe" "Discord: a role with staff powers, someone else's channel and pinging everyone are refused"
check "sd saves" "Discord: its settings are saved"
check "sd commands" "Discord: its commands are set up"
check "sd chatToDiscord" "Discord: what a player says shows up under the grey cube, as they wrote it, pinging nobody"
check "sd sessionWinner" "Discord: who won a session is told in the chat channel"
check "sd chatToGame" "Discord: what someone writes on Discord shows up in the game, as plain text"
check "sd onlyThatChannel" "Discord: other channels and other bots do not reach the game"
check "sd noEcho" "Discord: a Discord message does not come back to Discord"
check "sd links" "Discord: /discord link gives a code that links once; a wrong one is refused"
check "sd linkTold" "Discord: the player is told in the game"
check "sd makesRoles" "Discord: roles are made without powers, and a harmless one that is there is used"
check "sd guestRole" "Discord: a linked player gets their rank's role"
check "sd shown" "Show me in game: a message, a sound and a menu are shown to one player, and its buttons do nothing"
check "sd booster" "Discord: who boosts the server gets the Booster tag by itself, and loses it when they stop"
check "sd tagGiven" "Tags by hand: the Studio gives a player a tag, the game tells them, and nonsense is refused"
check "sd tagShown" "Tags by hand: a given tag stays although it was not earned, and the Studio chooses which ones show"
check "sd tagTaken" "Tags by hand: a tag that was taken away does not come back by itself, and a staff tag goes with the rank"
check "sd rankRole" "Discord: a new rank changes the role"
check "sd otherRolesKept" "Discord: other roles are left alone"
check "sd linkedName" "Discord: a linked player talks under their Minecraft name"
check "sd staffPunishments" "Discord: warnings and mutes are in the staff log"
check "sd mutedStaysQuiet" "Discord: someone muted in the game stays quiet from Discord too"
check "sd staffLifted" "Discord: the end of a mute is in the staff log"
check "sd reportPings" "Discord: a report pings the staff role and nobody else"
check "sd topPosted" "Discord: the most wins are posted"
check "sd topChanged" "Discord: and the same message changes with them"
check "sd aboutPosted && sd aboutOwnWords" "Discord: the list of game modes is posted, by kind, with what is ready"
check "sd aboutFollows" "Discord: a game without a ready map turns to Offline in the same message, and back"
check "sd publicCommands" "Discord: /online and /top answer"
check "sd ownCard" "Discord: /stats without a name shows your own card, once linked"
check "sd ticketPanel" "Discord: the ticket button is posted"
check "sd ticketOpens" "Discord: a ticket opens a private thread for the player, and staff are told"
check "sd ticketRules" "Discord: one ticket at a time, and only staff can claim one"
check "sd ticketClaimed" "Discord: a claimed ticket shows who has it and lets them in"
check "sd ticketClosed" "Discord: a closed ticket is locked, and staff see who closed it"
check "sd ticketFromStudio" "Discord: a ticket can be closed from the Studio"
check "sd nightPlanned" "Discord: a game night becomes a Discord event with a post that pings nobody"
check "sd nightReminds" "Discord: it reminds once, and the Studio counts who signed up"
check "sd nightInGame" "Discord: players in the game are told too"
check "sd nightStarts" "Discord: the event starts on time"
check "sd nightEnds" "Discord: and ends on time"
check "sd nightCancelled" "Discord: a cancelled night is cancelled on Discord and in the game"
check "sd weekChosen" "Discord: the game of the week is one that can be played, until Sunday noon in Brisbane"
check "sd weekPicked" "Discord: another one can be picked by hand"
check "sd weekPosted" "Discord: it is posted without a ping"
check "sd weekChanges" "Discord: the next week has another game"
check "sd weeklyNotAtOnce" "Discord: switching the summary on does not send one at once"
check "sd weekly" "Discord: the weekly summary has the week's figures"
check "sd comesBack" "Discord: it comes back after a lost connection"
check "sd playerCard" "Discord: /stats draws the player card, with rank, wins and place"
check "sd cardLevel" "Discord: the player card shows how far the next level is"
check "sd applySettings" "Applications: settings are checked, and off means closed"
check "sd applyNeeds" "Applications: who is not linked or misses something can't apply, and sees what is missing"
check "sd applyForm" "Applications: Discord gives a link of your own to the form on the public site"
check "sd applySent" "Applications: a sent one reaches staff with the facts and a ping"
check "sd applySiteGone" "Applications: when the public site is away, nobody gets a dead link and the Studio says so"
check "sd applyWaits" "Applications: one at a time, and a day's wait after that"
check "sd applyVotes" "Applications: only staff score, never their own, and only an admin ends it"
check "sd applyBelowFive" "Applications: an average below 5 can't be accepted"
check "sd applyAccepted" "Applications: accepted, told in private, and no rank is given by itself"
check "sd applyStudio" "Applications: the Studio lists them and follows the same rules"
check "sd unlinks" "Discord: /discord unlink takes the role back"
check "sd welcomeThere" "Discord: who is there without a rank gets the first role, once the bot may see who joins; a role with powers is refused"
check "sd welcomeJoins" "Discord: someone who joins gets the first role at once, and not before they accepted the rules"
check "sd welcomeAfterRules" "Discord: and gets it once they did"
check "sd welcomeNotStaff" "Discord: staff and bots do not get it"
check "sd welcomeSwaps" "Discord: once linked, the role of their rank takes its place"
check "sd backUp" "Discord: a higher role given on Discord gives the rank in the game, and the old role goes"
check "sd backDown" "Discord: a role taken away on Discord takes the rank away"
check "sd backNotHighest" "Discord: the highest rank can't be given from Discord"
check "sd backStillForward" "Discord: and a rank given in the game still arrives on Discord, and stays"
check "sd linksByHand" "Discord: an account can be linked by hand, and nonsense is refused"
check "sd playsByTheRules" "Discord: Discord had nothing to complain about"

# Two-step login, with the codes an authenticator app would show.
totp() { python3 - "$1" "$2" <<'PY'
import base64, hashlib, hmac, struct, sys, time
h = hmac.new(base64.b32decode(sys.argv[1]), struct.pack(">Q", int(time.time()) // 30 + int(sys.argv[2])), hashlib.sha1).digest()
o = h[-1] & 15
print("%06d" % ((struct.unpack(">I", h[o:o + 4])[0] & 0x7FFFFFFF) % 1000000))
PY
}
PW=quiet-river-lamp-42
sapi -d "{\"password\":\"wrong-password-1\"}" $S/two-step/start > "$NET/studio-2fa-wrongpw.txt"
check "grep -q 'password is not right' '$NET/studio-2fa-wrongpw.txt'" "two-step login cannot be set up without the password"
sapi -d "{\"password\":\"$PW\"}" $S/two-step/start > "$NET/studio-2fa.txt"
SECRET=$(jq -r '.secret // empty' "$NET/studio-2fa.txt")
sapi $S/security > "$NET/studio-2fa-state.txt"
check "jq -e '.twoStep == false' '$NET/studio-2fa-state.txt' > /dev/null" "two-step login stays off until a code was right"
CODE=$(totp "$SECRET" 0)
sapi -d "{\"code\":\"$CODE\"}" $S/two-step/confirm > "$NET/studio-2fa-on.txt"
check "jq -e '.recoveryCodes | length == 8' '$NET/studio-2fa-on.txt' > /dev/null" "a code from the app turns it on and gives eight recovery codes"
R1=$(jq -r '.recoveryCodes[0]' "$NET/studio-2fa-on.txt"); R2=$(jq -r '.recoveryCodes[1]' "$NET/studio-2fa-on.txt")
new_login() { curl -s -c "$NET/studio-cookies-2fa" -H 'X-Studio: 1' -d "{\"username\":\"owner\",\"password\":\"$PW\",\"code\":\"$1\"}" $S/login; }
new_login "" > "$NET/studio-2fa-login.txt"
check "jq -e '.codeNeeded == true' '$NET/studio-2fa-login.txt' > /dev/null && [ \"\$(code -b '$NET/studio-cookies-2fa' $S/servers)\" = 401 ]" "the password alone no longer signs in"
new_login "$CODE" > "$NET/studio-2fa-reuse.txt"
check "grep -q 'code is not right' '$NET/studio-2fa-reuse.txt'" "a code that was already used is refused"
new_login "$(totp "$SECRET" 1)" > "$NET/studio-2fa-ok.txt"
check "jq -e '.ok == true' '$NET/studio-2fa-ok.txt' > /dev/null && [ \"\$(code -b '$NET/studio-cookies-2fa' $S/servers)\" = 200 ]" "the password and a fresh code sign in"
new_login "$R1" > "$NET/studio-2fa-r1.txt"; new_login "$R1" > "$NET/studio-2fa-r1b.txt"
check "jq -e '.ok == true' '$NET/studio-2fa-r1.txt' > /dev/null && grep -q 'code is not right' '$NET/studio-2fa-r1b.txt'" "a recovery code signs in once and only once"
sapi -d "{\"password\":\"$PW\",\"code\":\"$R2\"}" $S/two-step/off > "$NET/studio-2fa-off.txt"
new_login "" > "$NET/studio-2fa-after.txt"
check "jq -e '.ok == true' '$NET/studio-2fa-off.txt' > /dev/null && jq -e '.ok == true' '$NET/studio-2fa-after.txt' > /dev/null" "two-step login turns off with the password and a code"
# An open page must not keep a session alive for ever: half an hour without anyone at it signs it out.
db() { mysql -N -h 127.0.0.1 -P 3306 -uphuwmc -pphuwmc phuwmc_net -e "$1" 2> /dev/null; }
db "UPDATE studio_sessions SET seen = seen - 1700000"
sapi -H 'X-Studio-Unattended: 1' $S/servers > "$NET/studio-idle1.txt"
db "UPDATE studio_sessions SET seen = seen - 200000"
sapi -H 'X-Studio-Unattended: 1' $S/servers > "$NET/studio-idle2.txt"
check "grep -q nano1 '$NET/studio-idle1.txt' && grep -q 'Sign in first' '$NET/studio-idle2.txt'" "a page left open is signed out after half an hour"
new_login "" > /dev/null; cp "$NET/studio-cookies-2fa" "$JAR_C"
sapi -X POST -d '{}' $S/logout > /dev/null
check "[ \"\$(code -b '$JAR_C' $S/servers)\" = 401 ]" "signing out ends the session"
# A server that is off misses nothing: it takes the change when it starts, and the Studio then says so.
new_login "" > /dev/null; cp "$NET/studio-cookies-2fa" "$JAR_C"
db "INSERT INTO party_bets (uuid, stake) VALUES ('$CARA', 7)"
stop nano2 r2
sleep 2
sapi $S/servers > "$NET/studio-off.txt"
check "jq -e '.servers[] | select(.server == \"nano2\") | .online == false' '$NET/studio-off.txt' > /dev/null" "a server that was stopped is still listed, as offline"
sapi "$S/file?path=ranks.yml" > "$NET/studio-ranks2.txt"
jq '{path: "ranks.yml", baseHash: .hash, content: (.content | gsub("7AD9FF"; "9CFF7A"))}' "$NET/studio-ranks2.txt" > "$NET/studio-publish2.txt"
PUB=$(sapi -d @"$NET/studio-publish2.txt" $S/publish | jq -r '.id // empty')
sleep 6
sapi "$S/publish?id=$PUB" > "$NET/studio-off-status.txt"; cat "$NET/studio-off-status.txt"
check "jq -e '.appliedEverywhere == false and ([.servers[] | .server + \"=\" + .state] | (index(\"nano1=applied\") != null and index(\"nano2=pending-offline\") != null))' '$NET/studio-off-status.txt' > /dev/null" "a publish while a server is off is applied on one and pending on the other"
start nano2 2
cd "$ROOT"
for _ in $(seq 1 30); do sapi "$S/publish?id=$PUB" > "$NET/studio-on-status.txt"; jq -e '.appliedEverywhere == true' "$NET/studio-on-status.txt" > /dev/null 2>&1 && break; sleep 1; done
cat "$NET/studio-on-status.txt"
check "jq -e '.appliedEverywhere == true' '$NET/studio-on-status.txt' > /dev/null && grep -q '9CFF7A' '$NET/nano2/plugins/PHUWMC/ranks.yml'" "it takes the change when it starts, and the Studio shows it as applied"
# Bets left from a session that never finished: the game server gives them back when it starts, the lobby leaves them alone.
sleep 3
BETS_GAMES=$(db "SELECT COUNT(*) FROM party_bets")
db "INSERT INTO party_bets (uuid, stake) VALUES ('$CARA', 7)"
# An update from the Studio: a "release" 99.0.0 on this machine (this build's jar, calling itself 99.0.0), a newer one
# that is not approved, and one whose file is not what its fingerprint says.
mkdir -p "$NET/releases/v99.0.0" "$NET/releases/v98.0.0"
python3 - "$(ls "$ROOT"/build/libs/phuwmc-core-*.jar | head -1)" "$NET/releases" <<'PY'
import hashlib, json, re, sys, zipfile
src, out = sys.argv[1], sys.argv[2]
new = out + "/v99.0.0/phuwmc-core-99.0.0.jar"
with zipfile.ZipFile(src) as a, zipfile.ZipFile(new, "w", zipfile.ZIP_DEFLATED) as b:
    for i in a.infolist():
        d = a.read(i)
        if i.filename == "plugin.yml":
            d = re.sub(rb"(?m)^version:.*$", b"version: '99.0.0'", d)
        b.writestr(i, d)
open(out + "/v98.0.0/phuwmc-core-98.0.0.jar", "wb").write(b"something else")
h = hashlib.sha256(open(new, "rb").read()).hexdigest()
def rel(v, pre, digest):
    return {"tag_name": "v" + v, "prerelease": pre, "draft": False, "published_at": "2026-12-24T00:00:00Z", "body": "### Added\n- A test",
            "assets": [{"name": "phuwmc-core-" + v + ".jar", "size": 1, "digest": "sha256:" + digest}]}
json.dump([rel("99.1.0", True, h), rel("99.0.0", False, h), rel("98.0.0", False, "0" * 64)], open(out + "/releases.json", "w"))
PY
(cd "$NET/releases" && python3 -m http.server 8098 --bind 127.0.0.1 > /dev/null 2>&1) &
sleep 2
status_of() { sapi $S/servers | jq -r ".servers[] | select(.server == \"$1\") | .status.data[\"$2\"]"; }
until_is() { for _ in $(seq 1 "$4"); do [ "$(status_of "$1" "$2")" = "$3" ] && return 0; sleep 1; done; echo "$1 $2 is $(status_of "$1" "$2"), not $3"; return 1; }
check "[ \"\$(sapi $S/releases | jq -c '[.releases[].version]')\" = '[\"99.0.0\",\"98.0.0\"]' ]" "Studio updates: only approved versions are offered, newest first"
sapi -d '{"version":"99.0.0","code":"123456"}' $S/update > "$NET/up1.txt"
check "grep -q 'Turn on two-step login' '$NET/up1.txt'" "Studio updates: refused without two-step login"
sapi -d "{\"password\":\"$PW\"}" $S/two-step/start > "$NET/up-2fa.txt"
USECRET=$(jq -r '.secret' "$NET/up-2fa.txt")
sapi -d "{\"code\":\"$(totp "$USECRET" 0)\"}" $S/two-step/confirm > "$NET/up-codes.txt"
rc() { jq -r ".recoveryCodes[$1]" "$NET/up-codes.txt"; }
sapi -d '{"version":"99.0.0","code":"000000"}' $S/update > "$NET/up2.txt"
check "grep -q 'code is not right' '$NET/up2.txt' && [ -z \"\$(status_of nano1 update.state)\" ]" "Studio updates: a wrong code changes nothing"
sapi -d "{\"version\":\"99.1.0\",\"code\":\"$(rc 0)\"}" $S/update > "$NET/up3.txt"
check "grep -q 'not a released version' '$NET/up3.txt'" "Studio updates: a version that is not approved cannot be asked for"
sapi -d "{\"version\":\"98.0.0\",\"code\":\"$(rc 1)\"}" $S/update > /dev/null
check "until_is nano1 update.state failed 20 && status_of nano1 update.detail | grep -q 'fingerprint' && [ -z \"\$(ls "$NET"/nano1/plugins/update/*.jar 2>/dev/null)\" ]" "Studio updates: a file that is not the released one is thrown away"
sapi -d "{\"version\":\"99.0.0\",\"code\":\"$(rc 2)\"}" $S/update > "$NET/up4.txt"; cat "$NET/up4.txt"
check "until_is nano1 update.state ready 30 && until_is nano2 update.state ready 30 && [ \"\$(status_of nano1 update.detail)\" = 99.0.0 ]" "Studio updates: both servers download the version and have it ready"
# Another plugin taken off the lobby; one that something needs is refused.
status_of nano1 plugins.list
sapi -d "{\"server\":\"nano1\",\"action\":\"remove\",\"plugin\":\"ViaVersion\",\"code\":\"$(rc 3)\",\"ask\":7001}" $S/plugin > /dev/null; sleep 4
sapi "$S/answer?ask=7001" > "$NET/pl1.txt"; cat "$NET/pl1.txt"
check "jq -e '.answered and (.done | not)' '$NET/pl1.txt' > /dev/null && grep -q 'needed by ViaBackwards' '$NET/pl1.txt'" "Studio plugins: one that another plugin needs is not removed"
sapi -d "{\"server\":\"nano1\",\"action\":\"remove\",\"plugin\":\"ViaBackwards\",\"code\":\"$(rc 4)\",\"ask\":7002}" $S/plugin > /dev/null; sleep 4
sapi "$S/answer?ask=7002" > "$NET/pl2.txt"; cat "$NET/pl2.txt"
check "jq -e '.answered and .done' '$NET/pl2.txt' > /dev/null && [ -f '$NET/nano1/plugins/removed/ViaBackwards.jar' ] && [ ! -f '$NET/nano1/plugins/ViaBackwards.jar' ]" "Studio plugins: a removed plugin's jar is kept in plugins/removed"
sapi -d '{"server":"nano1","action":"remove","plugin":"PHUWMC","code":"x","ask":7003}' $S/plugin > "$NET/pl3.txt"
check "! grep -q '\"ok\":true' '$NET/pl3.txt'" "Studio plugins: PHUWMC itself cannot be removed"
# Getting ready for a restart: told, saved, ready, and called off.
sapi -d '{"server":"nano2","minutes":0}' $S/restart > /dev/null
check "until_is nano2 restart.state ready 15 && [ -z \"\$(status_of nano1 restart.state)\" ]" "Studio restart: the asked server gets ready, the other carries on"
sapi -d '{"server":"nano2","cancel":"yes"}' $S/restart > /dev/null
check "until_is nano2 restart.state '' 15" "Studio restart: it can be cancelled"
stop nano1 r1
start nano1 3
sleep 4
ls "$NET/nano1/plugins"
check "[ \"\$(status_of nano1 server.version)\" = 99.0.0 ] && [ \"\$(ls "$NET"/nano1/plugins/phuwmc-core-*.jar | wc -l)\" = 1 ] && [ -z \"\$(status_of nano1 update.state)\" ]" "Studio updates: after its restart the server runs the new version, with one PHUWMC jar"
check "! status_of nano1 plugins.list | grep -q ViaBackwards && status_of nano1 plugins.off | grep -q ViaBackwards" "Studio plugins: after the restart the removed plugin is gone, and can be put back"
cd "$ROOT"
sleep 5
BETS_LOBBY=$(db "SELECT COUNT(*) FROM party_bets")
echo "bets left after the game server's start: $BETS_GAMES, after the lobby's: $BETS_LOBBY"
check "[ '$BETS_GAMES' = 0 ] && [ '$BETS_LOBBY' = 1 ]" "starting the game server refunds unfinished bets, and starting the lobby does not touch them"
# Backups: the lobby copies the whole database, and one player goes back to how they were in it.
db "REPLACE INTO balances (uuid, coins) VALUES ('$CARA', 4321)"
DORA=00000000-0000-3000-8000-00000000d07a
db "REPLACE INTO balances (uuid, coins) VALUES ('$DORA', 55)"
sapi -d '{}' $S/backup > /dev/null
check "until_is nano1 backup.state done 30 && [ -n \"\$(status_of nano1 backup.list)\" ]" "Backups: the lobby copies the network's database when the Studio asks"
BFILE=$(status_of nano1 backup.list | cut -d'|' -f1)
echo "backups: $(status_of nano1 backup.list)"
check "gzip -dc '$NET/nano1/plugins/PHUWMC/data/backups/$BFILE' | tail -1 | grep -q '\"end\":true' && gzip -dc '$NET/nano1/plugins/PHUWMC/data/backups/$BFILE' | grep -q '$CARA'" "Backups: the file is whole and has the players in it"
db "UPDATE balances SET coins = 1 WHERE uuid IN ('$CARA', '$DORA')"
db "DELETE FROM player_ranks WHERE uuid = '$CARA'"
sapi -d "{\"uuid\":\"$CARA\",\"file\":\"$BFILE\",\"code\":\"000000\",\"ask\":7101}" $S/backup/restore > "$NET/bk1.txt"
check "grep -q 'code is not right' '$NET/bk1.txt' && [ \"\$(db \"SELECT coins FROM balances WHERE uuid = '$CARA'\")\" = 1 ]" "Backups: a player is not put back without a right code"
sleep 1
sapi -d "{\"uuid\":\"$CARA\",\"file\":\"$BFILE\",\"code\":\"$(rc 5)\",\"ask\":7102}" $S/backup/restore > "$NET/bk2.txt"; cat "$NET/bk2.txt"
for _ in $(seq 1 20); do sapi "$S/answer?ask=7102" > "$NET/bk3.txt"; jq -e '.answered' "$NET/bk3.txt" > /dev/null && break; sleep 1; done; cat "$NET/bk3.txt"
check "jq -e '.done' '$NET/bk3.txt' > /dev/null && [ \"\$(db \"SELECT coins FROM balances WHERE uuid = '$CARA'\")\" = 4321 ] && [ -n \"\$(db \"SELECT rank_id FROM player_ranks WHERE uuid = '$CARA'\")\" ]" "Backups: the player's coins and rank are back"
check "[ \"\$(db \"SELECT coins FROM balances WHERE uuid = '$DORA'\")\" = 1 ]" "Backups: and nobody else's changed"
sleep 6
check "[ \"\$(ls '$NET'/nano1/plugins/PHUWMC/data/backups/network-*.jsonl.gz | wc -l)\" -ge 2 ]" "Backups: a copy of how things were is made before a player is put back"
check "[ -z \"\$(ls '$NET'/nano2/plugins/PHUWMC/data/backups/network-* 2> /dev/null)\" ]" "Backups: only the lobby makes them"

# One server with its own version of a settings file.
minutes() { grep -m1 '^auto-afk-minutes:' "$NET/$1/plugins/PHUWMC/afk.yml" | tr -dc 0-9; }
until_minutes() { for _ in $(seq 1 25); do [ "$(minutes "$1")" = "$2" ] && return 0; sleep 1; done; echo "$1 has $(minutes "$1"), not $2"; return 1; }
publish_minutes() {
  sapi "$S/file?path=$1" > "$NET/own-file.txt"
  jq --arg p "$1" --arg m "$2" '{path: $p, baseHash: .hash, content: (.content | sub("(?m)^auto-afk-minutes: *[0-9]+"; "auto-afk-minutes: " + $m))}' "$NET/own-file.txt" > "$NET/own-publish.txt"
  sapi -d @"$NET/own-publish.txt" $S/publish; echo
}
sapi -d '{"server":"nano2","path":"afk.yml","action":"make"}' $S/own; echo
publish_minutes "@nano2/afk.yml" 23
check "until_minutes nano2 23 && [ \"\$(minutes nano1)\" != 23 ]" "Own settings: a change to nano2's own version reaches nano2 only"
publish_minutes afk.yml 19
check "until_minutes nano1 19 && sleep 4 && [ \"\$(minutes nano2)\" = 23 ]" "Own settings: a change for every server leaves nano2's own version alone"
check "[ \"\$(sapi $S/files | jq -r '.own[] | select(.path != \"holograms.yml\" and .path != \"boards.yml\") | .server + .path')\" = nano2afk.yml ]" "Own settings: the Studio lists which server has its own version"
sapi -d '{"server":"nano2","path":"afk.yml","action":"drop"}' $S/own; echo
check "until_minutes nano2 19" "Own settings: without its own version nano2 takes the shared one again"

# One Champion at a time: the top of the leaderboard (Dina, 402 wins), and it moves by itself when someone passes them.
champ() { db "SELECT COALESCE(GROUP_CONCAT(p.name), '') FROM reward_flags f JOIN players p ON p.uuid = f.uuid WHERE f.reward = 'cosmetic:tag:event-champion'"; }
for _ in $(seq 1 90); do [ "$(champ)" = Dina ] && break; sleep 1; done
check "[ \"\$(champ)\" = Dina ]" "Champion: only the player with the most wins has the tag"
CH2=00000000-0000-3000-8000-0000000c4a02
db "INSERT IGNORE INTO players (uuid, name, name_lower) VALUES ('$CH2', 'Topper', 'topper')"
db "REPLACE INTO minigame_stats (uuid, game, played, wins) VALUES ('$CH2', 'sumo', 900, 300), ('$CH2', 'pillars', 900, 300)"
for _ in $(seq 1 90); do [ "$(champ)" = Topper ] && break; sleep 1; done
check "[ \"\$(champ)\" = Topper ]" "Champion: the tag moves within a minute or so when someone passes them, and nobody else keeps it"
db "DELETE FROM minigame_stats WHERE uuid = '$CH2'"
# The public leaderboard: its own program, which only takes figures signed with the key.
javac -d "$NET/board" "$ROOT/public-site/Leaderboard.java"
BKEY=$(sapi -d '{}' $S/board/key | jq -r .key)
BOARD_KEY="$BKEY" PORT=8097 java -cp "$NET/board" Leaderboard > "$NET/board-log.txt" 2>&1 &
BPID=$!
sleep 2
BADU=00000000-0000-3000-8000-0000000bad00
db "INSERT IGNORE INTO players (uuid, name, name_lower) VALUES ('$BADU', 'BannedBob', 'bannedbob'), ('$CARA', 'Cara', 'cara')"
db "REPLACE INTO minigame_stats (uuid, game, played, wins) VALUES ('$CARA', 'pillars', 9, 6), ('$BADU', 'pillars', 99, 98)"
db "INSERT INTO punishments (uuid, name, type, reason, actor_name, created) VALUES ('$BADU', 'BannedBob', 'ban', 'test', 'test', 1)"
check "[ \"\$(db \"SELECT COUNT(*) FROM punishments p JOIN players x ON x.uuid = p.uuid JOIN minigame_stats m ON m.uuid = p.uuid WHERE x.name = 'BannedBob'\")\" = 1 ]" "Leaderboard: (the test's banned player is in the database)"
sapi -d '{"url":"http://127.0.0.1:8097","on":"true"}' $S/board; echo
for _ in $(seq 1 75); do curl -s http://127.0.0.1:8097/ > "$NET/board.html"; grep -q Cara "$NET/board.html" && break; sleep 1; done
check "grep -q '<span>Cara</span><b>6</b>' '$NET/board.html' && grep -q 'Pillars of Fortune' '$NET/board.html'" "Leaderboard: the public page shows who has the most wins"
check "! grep -q BannedBob '$NET/board.html' && ! grep -qi '$CARA' '$NET/board.html'" "Leaderboard: a banned player is left out, and it holds no account ids"
check "[ \"\$(sapi $S/board | jq -r .result)\" = ok ]" "Leaderboard: the Studio says it is up to date"
check "[ \"\$(code -X POST -H 'X-Time: 1766500000000' -H 'X-Sign: 00' -d 'top:Most wins	Hacker	999' http://127.0.0.1:8097/push)\" = 403 ] && ! curl -s http://127.0.0.1:8097/ | grep -q Hacker" "Leaderboard: figures without the key are refused"
check "[ \"\$(code http://127.0.0.1:8097/api/servers)\" = 404 ]" "Leaderboard: nothing of the Studio is reachable there"
kill -TERM "$BPID" 2> /dev/null

# What the servers themselves are heard saying on Discord, from the restart above and maintenance here.
r1 "maintenance on" > /dev/null; sleep 5; r1 "maintenance off" > /dev/null; sleep 5
said() { curl -s http://127.0.0.1:8096/control/state | jq -r '.posts[] | select(.webhook) | (.avatar_url | split("/") | last) + " " + .content'; }
said | grep -v grey | tail -20
check "said | grep -q '^red.png .*Nano1.* is stopping' && said | grep -q '^green.png .*Nano1.* is up (PHUWMC Core 99.0.0)'" "Discord: a server's stop is told in red and its start in green"
check "said | grep -q '^green.png .*Nano2.* is restarting now'" "Discord: a restart asked for in the Studio is told in green"
check "said | grep -q '^red.png .*Nano Games.* is closed for maintenance' && said | grep -q '^green.png .*maintenance is over'" "Discord: maintenance is told, in red and then in green"

# Shared settings switched on from the Studio, with old copies left in the database: the lobby's files must win.
shared_off() { python3 - "$NET/$1/plugins/PHUWMC/config.yml" "$NET/$1/plugins/PHUWMC/afk.yml" "$2" <<'PY'
import re, sys
c, a, n = sys.argv[1:]
s = open(c).read(); s, k = re.subn(r"(shared-settings:\n(?:\s*#.*\n)*\s*enabled: )true", r"\1false", s); print(c, "switched off:", k); open(c, "w").write(s)
s = open(a).read(); open(a, "w").write(re.sub(r"(?m)^auto-afk-minutes: *\d+", "auto-afk-minutes: " + n, s))
PY
}
stop nano1 r1; stop nano2 r2
shared_off nano1 31; shared_off nano2 32
start nano1 4; start nano2 2
check "until_is nano1 shared.state off 30 && until_is nano2 shared.state off 30" "Shared settings: the Studio sees that both servers use their own files"
sapi -d '{"server":"nano2"}' $S/sharing/start > "$NET/sh1.txt"
check "grep -q 'Start with the lobby' '$NET/sh1.txt'" "Shared settings: the game server cannot go first"
sapi -d '{"server":"nano1"}' $S/sharing/start; echo
check "until_is nano1 shared.state restart 15 && [ \"\$(minutes nano1)\" = 31 ]" "Shared settings: the lobby switches it on in its config.yml, and nothing changes before its restart"
stop nano1 r1; start nano1 5
check "until_is nano1 shared.state on 30 && [ \"\$(minutes nano1)\" = 31 ]" "Shared settings: the lobby keeps the settings it had, not the old copies"
sleep 5
check "[ \"\$(sapi \"$S/file?path=afk.yml\" | jq -r .content | grep -m1 '^auto-afk-minutes:' | tr -dc 0-9)\" = 31 ] && [ \"\$(sapi \"$S/history?path=afk.yml\" | jq '.versions | length')\" -ge 1 ]" "Shared settings: the lobby's files are the shared ones now, and the old copy is an earlier version"
check "[ \"\$(minutes nano2)\" = 32 ]" "Shared settings: the game server still uses its own"
sapi -d '{"server":"nano2"}' $S/sharing/start; echo
until_is nano2 shared.state restart 15; stop nano2 r2; start nano2 3
check "until_is nano2 shared.state on 30 && until_minutes nano2 31" "Shared settings: then the game server takes the lobby's settings"
check "grep -rlq '^auto-afk-minutes: 32' '$NET/nano2/plugins/PHUWMC/backups/settings'" "Shared settings: and keeps a copy of what it had"

# /phuwmc resetdata on the shared database: not while another server runs, and then everything, with a copy from before.
db "REPLACE INTO balances (uuid, coins) VALUES ('$CARA', 777)"
db "INSERT IGNORE INTO reward_flags (uuid, reward, time) VALUES ('$CARA', 'cosmetic:win:lightning', 1), ('$CARA', 'cosmetic-given:tag:event-og', 0)"
RANKS=$(db "SELECT COUNT(*) FROM player_ranks")
r1 "phuwmc resetdata all playtime" > "$NET/reset1.txt"; r1 "phuwmc resetdata all playtime confirm" > "$NET/reset2.txt"; cat "$NET/reset1.txt" "$NET/reset2.txt"
check "grep -q 'Stop every server first' '$NET/reset2.txt'" "Reset: on a network it says to stop every server first"
stop nano1 r1; start nano1 6
RESET_LOG=$(grep -a "\[Reset\]" "$NET/nano1/console-6.log" || true); echo "$RESET_LOG"
check "echo \"\$RESET_LOG\" | grep -q 'Nothing was wiped: nano2 was still running' && [ \"\$(db \"SELECT coins FROM balances WHERE uuid = '$CARA'\")\" = 777 ]" "Reset: nothing is wiped while the other server runs, and it stays waiting"
stop nano2 r2; stop nano1 r1; start nano1 7
grep -a '\[Reset\]' "$NET/nano1/console-7.log" || true
check "grep -a '\[Reset\]' '$NET/nano1/console-7.log' | grep -q 'Wiped for every player: coins' && [ \"\$(db 'SELECT COALESCE(SUM(coins), 0) FROM balances')\" = 0 ] && [ \"\$(db 'SELECT COUNT(*) FROM minigame_stats')\" = 0 ] && [ \"\$(db 'SELECT COALESCE(SUM(xp), 0) FROM levels')\" = 0 ] && [ \"\$(db 'SELECT COUNT(*) FROM playtime WHERE total_ms > 60000')\" = 0 ]" "Reset: with every server stopped, the next start wipes the shared database"
check "[ \"\$(db \"SELECT GROUP_CONCAT(reward) FROM reward_flags WHERE uuid = '$CARA' AND reward LIKE 'cosmetic%'\")\" = cosmetic-given:tag:event-og ] && [ \"\$(db 'SELECT COUNT(*) FROM player_ranks')\" = \"$RANKS\" ]" "Reset: ranks and tags given by hand stay"
BEFORE=$(ls "$NET"/nano1/plugins/PHUWMC/data/backups/phuwmc-before-reset-*.jsonl.gz || true)
check "[ \"\$(zcat $BEFORE | grep -c '777')\" -ge 1 ] && zcat $BEFORE | tail -1 | grep -q end" "Reset: the copy from before is whole and has the coins in it"
start nano2 4
sleep 8
check "[ \"\$(db 'SELECT COALESCE(SUM(coins), 0) FROM balances')\" = 0 ] && r1 'phuwmc resetdata' | grep -q 'The last reset: .*done'" "Reset: the other server does not bring anything back, and the command tells it was done"

kill -TERM "$SPID" "$FPID" 2>/dev/null
tail -20 "$NET/studio-log.txt"
echo "::endgroup::"

echo "::group::Logs"
grep -a "PHUWMC\|Exception\|ERROR" "$NET/nano1/console-2.log" | tail -60
grep -a "PHUWMC\|Exception\|ERROR" "$NET/nano2/console-1.log" | tail -60
tail -40 "$NET/velocity/console-2.log"
echo "::endgroup::"
r1 stop > /dev/null; r2 stop > /dev/null; kill -TERM "$VPID" 2>/dev/null
sleep 5
echo "PASS $PASSES FAIL $FAILS"
[ "$FAILS" -eq 0 ]
