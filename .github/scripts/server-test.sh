#!/usr/bin/env bash
# Starts a real Paper 26.3 server with the freshly built plugin, runs commands
# through RCON, pings the server list, and checks the results and the log.
# Fails the CI run if the plugin misbehaves.
set -uo pipefail

ROOT="$(pwd)"
SERVER="$ROOT/test-server"
LOG="$SERVER/console.log"
OUT="$SERVER/rcon.txt"
PASS_RCON="ci-test"
mkdir -p "$SERVER/plugins"
cp build/libs/phuwmc-core-*.jar "$SERVER/plugins/"
# PHUWMC must work next to FancyNpcs (the server's NPCs) and PlaceholderAPI.
echo "::group::Download FancyNpcs, PlaceholderAPI, WorldEdit, WorldGuard and nightcore"
# From Hangar, or from Modrinth when Hangar is down (both publish the same releases).
for entry in Oliver/FancyNpcs:fancynpcs HelpChat/PlaceholderAPI:placeholderapi; do
  proj=${entry%%:*}; mr=${entry#*:}
  V=$(curl -fsSL "https://hangar.papermc.io/api/v1/projects/$proj/latestrelease" || true)
  echo "$proj $V"
  if ! { [ -n "$V" ] && curl -fsSL -o "$SERVER/plugins/${proj#*/}.jar" "https://hangar.papermc.io/api/v1/projects/$proj/versions/$V/PAPER/download"; }; then
    J=$(curl -fsSL -A "phuwmc/PHUWMC-ci" "https://api.modrinth.com/v2/project/$mr/version?loaders=%5B%22paper%22%5D" || true)
    URL=$(echo "$J" | jq -r '([.[] | select(.version_type=="release")] + .)[0].files | (map(select(.primary)) + .)[0].url' 2>/dev/null || true)
    echo "$proj from Modrinth: $URL"
    [ -n "$URL" ] && [ "$URL" != "null" ] && curl -fsSL -o "$SERVER/plugins/${proj#*/}.jar" "$URL" || echo "could not download $proj"
  fi
done
# The owner also runs WorldGuard (with WorldEdit), WorldGuard Extra Flags Plus and nightcore, from Modrinth.
for slug in worldedit worldguard worldguard-extraflags-plus nightcore; do
  API="https://api.modrinth.com/v2/project/$slug/version"
  Q='loaders=%5B%22paper%22%5D&game_versions=%5B%2226.3%22%5D'
  J=$(curl -fsSL -A "phuwmc/PHUWMC-ci" "$API?$Q" || true)
  URL=$(echo "$J" | jq -r '([.[] | select(.version_type=="release")] + .)[0].files | (map(select(.primary)) + .)[0].url' 2>/dev/null || true)
  echo "$slug: $(echo "$J" | jq -r '([.[] | select(.version_type=="release")] + .)[0].version_number' 2>/dev/null) $URL"
  [ -n "$URL" ] && [ "$URL" != "null" ] && curl -fsSL -o "$SERVER/plugins/$slug.jar" "$URL" || echo "could not download $slug"
done
# Two overlapping WorldGuard regions around 0,0 (the higher priority one first in /phuwmc integrations).
mkdir -p "$SERVER/plugins/WorldGuard/worlds/world"
cat > "$SERVER/plugins/WorldGuard/worlds/world/regions.yml" <<'EOF2'
regions:
    phuwmc_test:
        min: {x: -40.0, y: -64.0, z: -40.0}
        max: {x: 40.0, y: 319.0, z: 40.0}
        members: {}
        owners: {}
        flags: {}
        type: cuboid
        priority: 5
    inner:
        min: {x: -5.0, y: -64.0, z: -5.0}
        max: {x: 5.0, y: 319.0, z: 5.0}
        members: {}
        owners: {}
        flags: {}
        type: cuboid
        priority: 10
EOF2
ls -la "$SERVER/plugins/"
echo "::endgroup::"
cd "$SERVER"

echo "::group::Download Paper 26.3"
URL=$(curl -fsSL https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/latest \
  | jq -r '.downloads."server:default".url')
echo "Paper build: $URL"
curl -fsSL -o paper.jar "$URL"
echo "::endgroup::"

# An existing server's ranks.yml from before the new commands, to check permissions are added once.
mkdir -p plugins/PHUWMC
cp "$ROOT/.github/fixtures/ranks-1.0.yml" plugins/PHUWMC/ranks.yml

# Every kind of cosmetic switched on, with hat designs: the plugin's own file has trails, arrow trails,
# hats and pets as "Coming soon.." (network-test.sh checks that), and these tests use all of them.
cp "$ROOT/.github/fixtures/cosmetics-all-on.yml" plugins/PHUWMC/cosmetics.yml

# An existing server's messages.yml and icon from before the red PHUWMC branding: untouched
# defaults must turn red, edited text must be kept.
sed 's|^no-permission: .*|no-permission: "<red>Custom no-permission text"|' \
  "$ROOT/src/main/resources/upgrades/branding/messages.yml" > plugins/PHUWMC/messages.yml
mkdir -p plugins/PHUWMC/icons
cp "$ROOT/src/main/resources/upgrades/branding/server-icon.png" plugins/PHUWMC/icons/server-icon.png
# The server's own icon (a plain 64x64 square): this is what the server list must show, not the old logo.
python3 - <<'PNG'
import zlib, struct
def chunk(t, d): return struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
raw = b''.join(b'\x00' + bytes([40, 120, 200]) * 64 for _ in range(64))
open('server-icon.png', 'wb').write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', 64, 64, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(raw)) + chunk(b'IEND', b''))
PNG

# An older commands.yml (placeholder Discord link) and first-join.yml from before the coin
# symbol: the defaults must update, once.
cp "$ROOT/src/main/resources/upgrades/discord-link/commands.yml" plugins/PHUWMC/commands.yml
cp "$ROOT/src/main/resources/upgrades/coin-glyph/first-join.yml" plugins/PHUWMC/first-join.yml
# An afk.yml from before the AFK Pool, with an owner's edit: the pool settings are added at the end, once.
{ echo "# Our own note, keep me"; sed -n '/^# ---- AFK Pool/q;p' "$ROOT/src/main/resources/afk.yml" | sed 's/^auto-afk-minutes: .*/auto-afk-minutes: 7/'; } > plugins/PHUWMC/afk.yml

# These modules start off, so their YAML has to come from the central saveDefault list
# rather than from the module. They are switched on again before any check that uses them.
cp "$ROOT/src/main/resources/config.yml" plugins/PHUWMC/config.yml
python3 - <<'PY'
import re
from pathlib import Path
p = Path("plugins/PHUWMC/config.yml")
text = p.read_text()
for key in ("verification", "sleep", "homes", "back", "graves", "tpa", "portals"):
    text, n = re.subn(rf'^(\s*{re.escape(key)}:\s*)true\s*$', r'\1false', text, count=1, flags=re.M)
    if n != 1:
        raise SystemExit(f"could not switch {key} off in config.yml")
p.write_text(text)
PY

# Two players who have "joined before" (offline), for coins, playtime and moderation tests.
mkdir -p plugins/PHUWMC/data
cat > plugins/PHUWMC/data/players.yml <<'EOF2'
players:
  11111111-1111-4111-8111-111111111111:
    name: Tester
    rank: guest
  22222222-2222-4222-8222-222222222222:
    name: Helper
    rank: mod
EOF2


# Throwaway test server started in CI only, to check the plugin.
echo "eula=true" > eula.txt
cat > server.properties <<EOF
online-mode=false
white-list=false
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
enable-rcon=true
rcon.port=25575
rcon.password=$PASS_RCON
EOF

java -Xmx2G -jar paper.jar --nogui < /dev/null > "$LOG" 2>&1 &
SERVER_PID=$!

for i in $(seq 1 180); do
  grep -q 'Done (' "$LOG" && break
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then echo "Server exited early"; cat "$LOG"; exit 1; fi
  sleep 1
done
grep -q 'Done (' "$LOG" || { echo "Server did not start in time"; cat "$LOG"; exit 1; }
sleep 2

rcon() { python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "$@" >> "$OUT" 2>&1; }

echo "::group::Server list ping"
python3 "$ROOT/.github/scripts/ping.py" > ping.json 2>&1
cat ping.json
echo "::endgroup::"

# Colours: legacy &# codes, a gradient and Unicode symbols in the MOTD (a :shortcode: is plain text since 3.0).
cat > plugins/PHUWMC/motd.yml <<'EOF2'
rotation: sequential
motds:
  default:
    - line1: "★ &#FF0000Legacy <gradient:#8A2BE2:#FF69B4>Grad</gradient> ⚔ :nosuchsymbol:"
      line2: "<gray>test"
conditions:
  maintenance-when-whitelisted: false
  full-when-full: true
icon: "server-icon.png"
players:
  hide-count: false
  max-players: -1
  hover: []
  count-text: ""
EOF2

# The modules switched off above have had their files created. Turn them on for the rest of the run.
python3 - <<'PY'
import re
from pathlib import Path
p = Path("plugins/PHUWMC/config.yml")
text = p.read_text()
for key in ("verification", "sleep", "homes", "back", "graves", "tpa", "portals"):
    text, n = re.subn(rf'^(\s*{re.escape(key)}:\s*)false\s*$', r'\1true', text, count=1, flags=re.M)
    if n != 1:
        raise SystemExit(f"could not switch {key} on in config.yml")
p.write_text(text)
PY
rcon "phuwmc reload"

rcon "board list" "board create x" "afk" "motd reload" "motd preview" "phuwmc reload nametags" \
     "phuwmc reload afk"
rcon "phuwmc info" "rank list" "rank view Nobody123" "rank set Nobody123 admin" "motd preview" \
     "setspawn" "rules" "hologram list" "tab refresh" "phuwmc reload"

# Holograms: one at 0,100,0 in a force-loaded chunk; count its display entities after each step.
cat > plugins/PHUWMC/holograms.yml <<'EOF'
defaults:
  line-spacing: 0.3
  update-interval-ticks: 20
  billboard: center
  background: default
  shadow: false
  see-through: false
  scale: 1.0
  view-range: 1.0
holograms:
  test:
    world: world
    x: 0.5
    y: 100.0
    z: 0.5
    lines:
      - "%animation:title%"
      - ""
      - "<aqua>%online_players%</aqua> online"
EOF
COUNT="execute if entity @e[type=minecraft:text_display]"
rcon "forceload add 0 0" "sleep:2" "hologram reload" "sleep:1" "$COUNT" \
     "hologram reload" "phuwmc reload" "sleep:1" "$COUNT" "hologram list" "hologram edit test"

# Turning the module off removes them; on brings them back.
sed -i 's/^  holograms: true/  holograms: false/' plugins/PHUWMC/config.yml
rcon "phuwmc reload" "sleep:1" "$COUNT" "hologram list"
sed -i 's/^  holograms: false/  holograms: true/' plugins/PHUWMC/config.yml
rcon "phuwmc reload" "sleep:1" "$COUNT"

# Unloading the chunk removes them; loading it again brings them back (via the chunk load event).
rcon "forceload remove 0 0" "sleep:10" "$COUNT" "forceload add 0 0" "sleep:5" "$COUNT"

# A broken YAML file must be reported and the old settings kept.
cp plugins/PHUWMC/tab.yml tab.yml.bak
printf 'header:\n  enabled: true\n lines: [broken\n' > plugins/PHUWMC/tab.yml
rcon "tab reload"
cp tab.yml.bak plugins/PHUWMC/tab.yml
rcon "tab reload"

# Animated holograms (Creator Studio files): the spec's example hologram at 0.5 100 0.5.
OUT2="$PWD/rcon-animated.txt"; : > "$OUT2"
rcon2() { python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "$@" >> "$OUT2" 2>&1; }
mkdir -p plugins/PHUWMC/holograms
cp "$ROOT/studio/spec/example-hologram.json" plugins/PHUWMC/holograms/example.json
python3 - "$ROOT/studio/spec/example-hologram.json" plugins/PHUWMC/holograms/noloc.json <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d.pop("location", None); json.dump(d, open(sys.argv[2], "w"))
PY
printf '{ "format": "phuwmc-hologram", "elements": [ broken' > plugins/PHUWMC/holograms/broken.json
# Every Hologram Animator template, placed far away (an unloaded chunk) so it does not change the entity counts.
for f in "$ROOT"/studio/spec/templates/*.json; do
  python3 - "$f" "plugins/PHUWMC/holograms/tpl-$(basename "$f")" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d["location"] = {"world": "world", "x": 1000.5, "y": 100, "z": 1000.5}; json.dump(d, open(sys.argv[2], "w"))
PY
done
ITEMS="execute if entity @e[type=minecraft:item_display]"
BLOCKS="execute if entity @e[type=minecraft:block_display]"
HITBOXES="execute if entity @e[type=minecraft:interaction]"
ROT="data get entity @e[type=minecraft:item_display,limit=1] transformation.left_rotation"
rcon2 "hologram load example" "sleep:1" "$ITEMS" "$BLOCKS" "$HITBOXES" "hologram files" \
      "$ROT" "sleep:1" "$ROT" \
      "hologram unload example" "sleep:1" "$ITEMS" \
      "hologram load example" "sleep:1" "$ITEMS" \
      "phuwmc reload" "sleep:1" "$ITEMS" "$BLOCKS" "$HITBOXES" "hologram files" \
      "hologram load noloc" "hologram export test"
rcon2 "forceload remove 0 0" "sleep:10" "$ITEMS" "forceload add 0 0" "sleep:5" "$ITEMS"
echo "::group::Animated hologram replies"; cat "$OUT2"; echo "::endgroup::"
python3 - plugins/PHUWMC/holograms/export/test.json > export-check.txt 2>&1 <<'PY' || true
import json, sys
d = json.load(open(sys.argv[1]))
assert d["format"] == "phuwmc-hologram" and len(d["elements"]) == 2, d
print("export ok")
PY
cat export-check.txt
grep -q '"enabled": true' plugins/PHUWMC/holograms/example.json && echo "example enabled again" > enabled-check.txt || true

# ---- New commands (stage 1): run from the console --------------------------------------
OUT4="$PWD/rcon-commands.txt"; : > "$OUT4"
rc4() { python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "$@" >> "$OUT4" 2>&1; }
rc4 "discord" "gmc" "gmc Nobody" "fly" "fly Nobody" "phuwmc reload commands"
# Stage 2: coins and playtime (offline players; payments need a player, so /pay is checked from the console only for refusal).
rc4 "givecoins Tester 100" "givecoins Tester 1,000" "coins Tester" "givecoins Tester -5" "givecoins Tester abc" \
    "givecoins Nobody 5" "pay Tester 5" "takecoins Tester 100" "setcoins Tester 1,100" "takecoins Tester 0" "setcoins Tester -1" "takecoins Nobody 5" \
    "playtime Tester" "topplaytime" "topplaytime 2" "phuwmc reload economy" "phuwmc reload playtime"
# A long reply: its own connection (it comes in several RCON packets).
rc4 "phuwmc economy"

# World flags: with falling blocks off, sand placed in mid-air stays; switched on again, it falls.
RC() { python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "$@" 2>&1 | sed 's/§.//g'; }
RC "forceload add 30 30 34 34" "worlds flag world falling-blocks off" "setblock 30 150 30 minecraft:sand" > flags-set.txt
sleep 4
RC "execute if block 30 150 30 minecraft:sand" "worlds flags world" > flags-off.txt
grep -q "falling-blocks" plugins/PHUWMC/worlds.yml && cp plugins/PHUWMC/worlds.yml worlds-with-flag.yml
RC "worlds flag world falling-blocks on" "setblock 33 150 33 minecraft:sand" >> flags-set.txt
sleep 4
RC "execute if block 33 150 33 minecraft:sand" "worlds flags world" > flags-on.txt
RC "setblock 30 150 30 minecraft:air" "forceload remove 30 30 34 34" > /dev/null
cat flags-set.txt flags-off.txt flags-on.txt
rc4 "phuwmc backup"
sleep 2
# Stage 3: moderation from the console (Tester is a Guest, Helper a Mod; both offline).
rc4 "ban Tester 2d griefing" "mute Tester 1h spamming chat" "warn Tester be nice" "kick Tester bye" \
    "freeze Tester 30min checking" "ban Tester 1w2d griefing again" "unban Tester appeal accepted" "unban Tester" \
    "mute Tester bad" "ban Nobody 1d x" "banish Helper being rude" "banish confirm" "banish confirm" \
    "vanish" "unmute Tester" "unfreeze Tester" "phuwmc reload moderation"
# Removed commands: one /mod for the menus (no /moderation, /modmenu, /staffmenu), no /history or /modlog
# (history is in the menus), no /whisper (/msg, /tell, /w, /m stay).
# "list" and "test all" each get their own connection: their long replies come in several RCON packets.
rc4 "deathmessages test fall" "deathmessages test player Herobrine" "deathmessages test nope" "deathmessages reload"
rc4 "deathmessages list"
rc4 "deathmessages test all"
# Minigames, stage 1: games, an arena world, arena setup and validation from the console.
OUTMG="$PWD/rcon-minigames.txt"; : > "$OUTMG"
mg() { for c in "$@"; do echo "== $c" >> "$OUTMG"; python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "$c" >> "$OUTMG" 2>&1; done; }
mg "minigames" "minigames world create mgtest" "minigames world list" "minigames createarena nosuchgame a1" \
   "minigames createarena pillars Test-1" "minigames createarena pillars Test-1" "minigames validate Test-1" \
   "minigames enable Test-1" "minigames arenas" "minigames setpillar Test-1 1" "minigames deletearena Test-1"
# Points and corners are set by standing there; the file is what those commands write, so a finished arena is written here.
mkdir -p plugins/PHUWMC/minigames/arenas
python3 - <<'PY'
pts = [(8,0),(6,6),(0,8),(-6,6),(-8,0),(-6,-6),(0,-8),(6,-6)]
def pos(x, y, z): return "    world: mgtest\n    x: %s\n    y: %s\n    z: %s\n    yaw: 0.0\n    pitch: 0.0\n" % (x, y, z)
out = "game: pillars\nenabled: false\ncorner1:\n" + pos(-20.0, 40.0, -20.0).replace("    ", "  ") + "corner2:\n" + pos(20.0, 100.0, 20.0).replace("    ", "  ")
out += "points:\n  pillar:\n"
for i, (x, z) in enumerate(pts, 1):
    out += "    '%d':\n" % i + pos(x + 0.5, 70.0, z + 0.5).replace("    ", "      ")
open("plugins/PHUWMC/minigames/arenas/Sky.yml", "w").write(out)
open("plugins/PHUWMC/minigames/arenas/Broken.yml", "w").write(out.replace("x: 8.5", "x: 300.5").replace("    '8':", "    '9':"))
PY
mg "minigames reload" "minigames validate Sky" "minigames enable Sky" "minigames validate Broken" "minigames enable Broken"
mg "minigames arenas"
mg "minigames"
sed 's/§.//g' "$OUTMG" > rcon-minigames-plain.txt; cat rcon-minigames-plain.txt
# Arena packs: a small arena with a gold block is saved and packed; the block is taken away; unpacking the
# pack under another name builds it again, with its point.
cat > plugins/PHUWMC/minigames/arenas/Packme.yml <<'EOF2'
game: pillars
enabled: false
corner1: {world: world, x: 40.0, y: 60.0, z: 40.0, yaw: 0.0, pitch: 0.0}
corner2: {world: world, x: 44.0, y: 64.0, z: 44.0, yaw: 0.0, pitch: 0.0}
points:
  pillar:
    '1': {world: world, x: 41.5, y: 62.0, z: 41.5, yaw: 0.0, pitch: 0.0}
EOF2
RC "minigames reload" "forceload add 40 40 44 44" "setblock 42 62 42 minecraft:gold_block" "minigames save Packme" > pack.txt
sleep 6
RC "minigames pack Packme" "setblock 42 62 42 minecraft:air" "minigames packs" "minigames unpack Packme" "minigames unpack Packme as PackCopy" >> pack.txt
sleep 8
RC "execute if block 42 62 42 minecraft:gold_block" >> pack.txt
ls -la plugins/PHUWMC/arena-packs/ >> pack.txt 2>&1
cp plugins/PHUWMC/minigames/arenas/PackCopy.yml packcopy.yml 2>/dev/null
RC "minigames deletearena Packme" "minigames deletearena PackCopy" "forceload remove 40 40 44 44" "setblock 42 62 42 minecraft:air" > /dev/null
rm -f plugins/PHUWMC/minigames/arenas/Packme.blocks plugins/PHUWMC/minigames/arenas/PackCopy.blocks
cat pack.txt
OUTRM="$PWD/rcon-removed.txt"; : > "$OUTRM"
for c in "moderation" "modmenu" "staffmenu" "history Tester" "modlog Tester" "whisper Nobody hi"; do
  echo "== $c" >> "$OUTRM"; python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "$c" >> "$OUTRM" 2>&1
done
# Stage 4: facing. "test" is the holograms.yml hologram, "example" the animated one.
ROTT="data get entity @e[type=minecraft:text_display,limit=1,sort=nearest,x=0.5,y=100,z=0.5] Rotation"
rc4 "hologram face test north" "$ROTT" "hologram face test 45 -20" "hologram rotate test 15" "hologram face test player" \
    "hologram face example north" "hologram rotate example 90" "hologram nudge example up 0.5" "hologram face example player" \
    "hologram face example sideways" "hologram face nothere north"
# Verification and levels (Tester is offline; accepting the rules needs a real player clicking).
rc4 "verify Tester" "verify reset Tester" "verify check Nobody" "phuwmc level Tester" "phuwmc level givexp Tester 480" "coins Tester" \
    "phuwmc level Tester" "phuwmc level setxp Tester 0" "phuwmc level givexp Tester 480" "coins Tester" "phuwmc level givexp Tester abc" \
    "level Tester" "leveltop" "serverinfo" "hud" "challenge" "reload" "phuwmc level curve" "phuwmc reload levels" "phuwmc reload verification" \
    "phuwmc reload antispam" "phuwmc reload community" "mod" "phuwmc reload moderation" \
    "announcements list" "announcements toggle tips" "announcements list" "announcements toggle tips" \
    "announcements preview discord 2" "announcements broadcast discord 2" "announcements next" \
    "announcements broadcast nope" "announcements broadcast rules 7" "announcements reload" \
    "phuwmc challenge" "phuwmc challenge status" "phuwmc challenge start ender-dragon" "phuwmc challenge start mine-stone" "phuwmc challenge stop" \
    "phuwmc challenge start nope" "phuwmc challenge reload" \
    "rank tag add Tester bt" "rank tag add Tester bt" "rank tag add Tester nope" "rank tag list Tester" "rank tag list" \
    "rank view Tester"
cp plugins/PHUWMC/data/players.yml players-with-tag.yml
rc4 "sleep:65" "phuwmc parse %top_coins_1_head%%top_coins_1_name% has %top_coins_1_value%" "phuwmc parse #1 level: %top_level_1_name% (%top_level_1_value%)" "phuwmc parse empty: [%top_coins_9_name%]" \
    "papi parse --null papi-top:%phuwmc_top_coins_1_name%" "papi parse --null papi-online:%phuwmc_online_players%" "papi parse --null papi-discord:%phuwmc_discord_link%" \
    "fancynpcs version" "npc list" "minigames previewpodium pillars"
rc4 "rank tag remove Tester bt" "rank tag list Tester" \
    "minecraft:waypoint modify @a[limit=1] style reset" "minecraft:waypoint modify @a[limit=1] color reset"

# Rewards for other plugins' reward commands (CustomVoting runs e.g. "phuwmc reward %PLAYER% 15 50 vote").
# (Helper, so Tester's balance and XP checks further down stay exact.)
rc4 "phuwmc reward Helper 15 50 vote" "phuwmc reward Nobody 15 50 vote" \
    "phuwmc reward Helper -5 0" "phuwmc reward Helper 0 0" "phuwmc reward Helper abc 1" "phuwmc reward Helper 0 20 event prize"
# WorldGuard regions and nightcore, read back through PHUWMC.
rc4 "phuwmc integrations 0 64 0 world" "phuwmc integrations 20 64 20 world" "phuwmc integrations 500 64 500 world" \
    "phuwmc integrations Tester" "phuwmc integrations Nobody" "phuwmc reload economy" "phuwmc integrations Tester"
sed -i 's/§.//g' "$OUT4"   # colour codes off, so the checks read plain text
echo "::group::Stage 1 command replies"; cat "$OUT4"; echo "::endgroup::"

# Vote coexistence. PHUWMC must not listen on the old vote port (8192) and must not
# register /vote or any NuVotifier / CustomVoting command. RCON (25575) is open, so a
# closed 8192 is a real result. A leftover modules.votes line is only a warning.
echo "::group::Vote coexistence"
python3 - <<'PY' > vote-ports.txt
import socket
def state(port):
    s = socket.socket()
    s.settimeout(0.4)
    try:
        return "open" if s.connect_ex(("127.0.0.1", port)) == 0 else "closed"
    finally:
        s.close()
print("8192", state(8192))
print("25575", state(25575))
PY
cat vote-ports.txt
if grep -q 'votes' plugins/PHUWMC/config.yml; then echo present; else echo absent; fi > config-votes-before.txt
OUTV="$PWD/rcon-vote.txt"; : > "$OUTV"
python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" \
  vote votes votetop fakevote votesettings vsettings votifier nuvotifier phuwmc:vote \
  >> "$OUTV" 2>&1
python3 - <<'PY'
from pathlib import Path
p = Path("plugins/PHUWMC/config.yml")
text = p.read_text()
if "\n  votes:" not in text:
    text = text.replace("modules:\n", "modules:\n  votes: true\n", 1)
    p.write_text(text)
PY
# motd only: a full reload would register the nightcore currency again and break that count.
python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "phuwmc reload motd" vote >> "$OUTV" 2>&1
python3 - <<'PY' > vote-ports-after.txt
import socket
def state(port):
    s = socket.socket()
    s.settimeout(0.4)
    try:
        return "open" if s.connect_ex(("127.0.0.1", port)) == 0 else "closed"
    finally:
        s.close()
print("8192", state(8192))
print("25575", state(25575))
PY
sed -i 's/§.//g' "$OUTV"
cat vote-ports-after.txt "$OUTV"
echo "::endgroup::"

# AFK Pool, /flyspeed and /setafkpool from the console (checked below; the player side is in the bot test).
OUTP="$PWD/rcon-afkpool.txt"; : > "$OUTP"
rcp() { python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "$@" >> "$OUTP" 2>&1; }
rcp "afkpool" "sleep:1"
# (The pool is off unless afk.yml says so: then there is no /afkpool. The rest is with it on.)
sed -i '/^pool:/,/^  enabled:/ s/enabled: false/enabled: true/' plugins/PHUWMC/afk.yml
rcp "phuwmc reload afk" "flyspeed 5" "afkpool" "setafkpool" "setafkpool info"
printf 'world: world\nx: 10.5\ny: -60.0\nz: 10.5\nyaw: 0.0\npitch: 0.0\npos1: [5, -61, 5]\npos2: [15, -55, 15]\n' > plugins/PHUWMC/data/afk-pool.yml
sed -i 's/^  region: ""/  region: "phuwmc_test"/' plugins/PHUWMC/afk.yml
rcp "phuwmc reload afk" "setafkpool info"
sed -i 's/^  region: "phuwmc_test"/  region: ""/; s/^  reward-mode: stack/  reward-mode: replace/' plugins/PHUWMC/afk.yml
rcp "phuwmc reload afk" "setafkpool info" "phuwmc reload playtime"
# PHUWMC's own WorldGuard flag for the pool: set it on "inner" from the console, then pool.source flag.
rcp "rg flag -w world inner phuwmc-afk-pool allow"
sed -i 's/^  source: auto/  source: flag/' plugins/PHUWMC/afk.yml
rcp "phuwmc reload afk" "setafkpool info"
sed -i 's/^  source: flag/  source: auto/' plugins/PHUWMC/afk.yml
rcp "rg flag -w world inner phuwmc-afk-pool" "phuwmc reload afk"
sed -i 's/§.//g' "$OUTP"
echo "::group::AFK Pool console replies"; cat "$OUTP"; echo "::endgroup::"

rcon "stop"
for i in $(seq 1 60); do kill -0 "$SERVER_PID" 2>/dev/null || break; sleep 1; done
kill "$SERVER_PID" 2>/dev/null || true

echo "::group::RCON commands and replies"
cat "$OUT"
echo "::endgroup::"
echo "::group::Full console log"
cat "$LOG"
echo "::endgroup::"

FAIL=0
NAMED=0
check() { if eval "$1"; then echo "PASS: $2"; NAMED=$((NAMED+1)); else echo "::error::FAIL: $2"; FAIL=1; fi; }

check "grep -q 'Enabling PHUWMC' '$LOG'" "plugin enabled"
check "grep -q 'messages.yml: updated' '$LOG' && grep -q '<brand>Nano Games</brand>' plugins/PHUWMC/messages.yml" "branding upgrade recolours untouched default messages"
check "grep -q 'Custom no-permission text' plugins/PHUWMC/messages.yml" "branding upgrade keeps edited messages"
check "cmp -s plugins/PHUWMC/icons/server-icon.png '$ROOT/src/main/resources/icons/server-icon.png' && grep -q 'was the old PHUWMC logo: the Nano Games cube is there now' '$LOG'" "an old PHUWMC logo in the icons folder is replaced with the Nano Games cube"
check "grep -q 'branding' plugins/PHUWMC/data/applied-upgrades.yml" "the branding upgrade is recorded (runs once)"
check "grep -q '§6' '$OUT' && ! grep -q '§x§e§d§1§c§4§3' '$OUT'" "messages use the Nano Games yellow (#FFAA00, which is Minecraft's gold, §6) from branding.yml, not the old red"
for m in ranks chat afk tab nametags motd holograms spawn commands economy playtime moderation levels antispam community firstjoin announcements teams ambient hud challenges deathmessages menus minigames inventories; do
  check "grep -qE 'Module $m: ok' '$LOG'" "module $m started cleanly"
done
check "! grep -qE 'Error occurred while enabling PHUWMC|Could not pass event .* to PHUWMC|\\[PHUWMC\\] .*Exception' '$LOG'" "no PHUWMC errors in the log"
check "! grep -qE 'at com\\.phuwmc' '$LOG'" "no stack traces from PHUWMC code"
check "grep -qE 'Welcome to|Community [sS]erver|players online right now' ping.json" "server list shows the default MOTD"
check "! grep -q '%mc_version%' ping.json" "the MOTD fills in %mc_version%"
check "grep -q 'favicon' ping.json" "server list has an icon"
check "grep -q 'Nobody online' ping.json && grep -q '0 online' ping.json" "hovering over the player count shows the online list (empty)"
check "grep -q 'Admin' '$OUT' && grep -q 'Guest' '$OUT'" "/rank list works from the console"
check "grep -q 'Unknown player' '$OUT'" "/rank view gives a clear error for an unknown player"
check "grep -q 'Only players can use this command' '$OUT'" "/setspawn refuses the console politely"
check "grep -q 'Respect Everyone' '$OUT'" "/rules works"
check "grep -q '\[Launch pads\] light_weighted_pressure_plate launches players (forward 2.0, up 1.0, trail cloud)' '$LOG'" "launch pads: the module is on and launchpads.yml loads with no warnings"
check "! grep -q 'launchpads.yml.*\(not a\|needs extra\)' '$LOG'" "launch pads: no warnings from launchpads.yml"
check "grep -q '\[Arrows\] Arrows fly 1.40x as fast (Power V 2.50x), thrown things 1.30x, in minigames.' '$LOG'" "arrows: bow shots and thrown things in minigames fly faster (arrows.yml)"
check "grep -q '\[Weather and time\] Weather: clear, time: 6000.' '$LOG'" "weather and time: kept clear at noon by default (weather-time.yml)"
check "grep -q 'Own times: {world=179900}' '$LOG'" "weather and time: world-times keeps the world called world at 179900"
check "grep -q '\[Cosmetics\] 6 win effects, 9 kill effects, 7 cages, 16 hats, 1 pets.' '$LOG' && ! grep -q 'WARN.*cosmetics.yml:' '$LOG' && grep -q 'cosmetics.yml: hats and pets are on' '$LOG'" "cosmetics: the module is on and cosmetics.yml loads with no warnings"
check "grep -qE 'Modules: ' '$OUT'" "/phuwmc info works"
check "grep -qE 'holograms.*: (ok|started|stopped|disabled)' '$OUT'" "/phuwmc reload reports every module"
check "grep -q 'Legacy' '$OUT'" "/motd preview works"

COUNTS=$(grep -oE 'Test (passed. Count: [0-9]+|failed)' "$OUT" | tr '\n' ',')
echo "text_display counts: $COUNTS"
check "[ \"\$COUNTS\" = 'Test passed. Count: 2,Test passed. Count: 2,Test failed,Test passed. Count: 2,Test failed,Test passed. Count: 2,' ]" \
  "holograms: 2 entities, no duplicates on reload, removed when disabled or unloaded, back when enabled or loaded"
check "grep -q 'feature is turned off' '$OUT'" "commands of a disabled module say so"
check "grep -q 'tab.yml has a YAML error' '$LOG' && grep -q 'Could not reload' '$OUT'" "broken YAML is reported and old settings kept"
check "grep -q 'Reloaded' '$OUT'" "reload commands report success"

check "grep -q '§x§f§f§0§0§0§0Legacy' '$OUT'" "&#FF0000 legacy HEX codes are converted"
check "grep -q '§x§8§a§2§b§e§2G' '$OUT'" "<gradient> colours each letter"
check "grep -q 'nametags.*: ok' '$OUT' && grep -q 'afk.*: ok' '$OUT'" "new modules reload cleanly"

ACOUNTS=$(grep -oE 'Test (passed. Count: [0-9]+|failed)' "$OUT2" | tr '\n' ',')
echo "animated counts: $ACOUNTS"
check "[ \"\$ACOUNTS\" = 'Test passed. Count: 1,Test passed. Count: 1,Test passed. Count: 1,Test failed,Test passed. Count: 1,Test passed. Count: 1,Test passed. Count: 1,Test passed. Count: 1,Test failed,Test passed. Count: 1,' ]" \
  "animated hologram: item, block and click box spawn; unload/load/reload/chunk unload without duplicates"
ROTS=$(grep -c 'left_rotation\|following entity data' "$OUT2" || true)
R1=$(grep -m1 -A0 'following entity data' "$OUT2" | sed 's/.*data: //'); R2=$(grep 'following entity data' "$OUT2" | sed -n 2p | sed 's/.*data: //')
echo "rotation samples: $R1 / $R2"
check "[ -n \"\$R1\" ] && [ \"\$R1\" != \"\$R2\" ]" "animated hologram: the spinning item's rotation changes over time"
check "grep -q 'broken' '$OUT2' && grep -q 'not loaded' '$OUT2'" "/hologram files reports a broken file"
check "grep -q 'has no location yet' '$OUT2'" "loading a file without a location from the console asks for one"
check "grep -q 'export ok' export-check.txt" "/hologram export writes a valid file for the Animator"
check "[ -f enabled-check.txt ]" "load after unload saves enabled: true"
check "grep -q 'Loaded 7 animated holograms (1 files with errors' '$LOG'" "animated holograms (example, no-location file and 5 editor templates) load on reload; the broken one is reported"
check "! grep -q 'holograms/tpl-' '$LOG'" "editor templates load in the plugin without warnings"

# Stage 1: storage, permissions upgrade, general commands.
check "grep -q 'Storage: SQLite data/phuwmc.db ready' '$LOG'" "SQLite database opens (driver loaded by Paper)"
check "python3 -c \"import sqlite3,sys; c=sqlite3.connect('plugins/PHUWMC/data/phuwmc.db'); v=c.execute('PRAGMA user_version').fetchone()[0]; c.execute('select count(*) from players'); sys.exit(0 if v>=1 else 1)\"" "database file has the PHUWMC schema"
check "grep -q \"gave rank 'mod' the new permissions\" '$LOG' && grep -q '2.0-staff-commands' plugins/PHUWMC/ranks.yml && grep -q 'phuwmc.ban' plugins/PHUWMC/ranks.yml" "an old ranks.yml gets the new staff permissions once"
check "grep -q 'Module ranks: ok' '$LOG' && grep -q 'phuwmc.spawn.others' plugins/PHUWMC/ranks.yml" "upgraded ranks.yml keeps its existing permissions and loads"
check "[ -f plugins/PHUWMC/commands.yml ]" "commands.yml is created"
check "grep -q 'discord.gg/CyUtxre6W8' '$OUT4'" "/discord sends the PHUWMC invite"
check "grep -Eq 'link: \"?https://discord.gg/CyUtxre6W8' plugins/PHUWMC/commands.yml && ! grep -q 'your-invite' plugins/PHUWMC/commands.yml" "an old placeholder Discord link in commands.yml is replaced with the real invite"
check "grep -q 'coins_amount' plugins/PHUWMC/first-join.yml && grep -q 'coin-glyph' plugins/PHUWMC/data/applied-upgrades.yml" "first-join.yml's untouched gift message gets the coin symbol (upgrade recorded)"
check "grep -q 'Only players can use this command' '$OUT4'" "/gmc and /fly from the console ask for a player"
check "[ \$(grep -c 'Nobody is not online' '$OUT4') -ge 2 ]" "/gmc and /fly are PHUWMC's (an offline target gets PHUWMC's reply)"
check "[ \$(grep -c 'Reloaded\\|reloaded\\|: ok' '$OUT4') -ge 1 ]" "the commands module reloads"

# Stage 2: coins and playtime.
# Amounts now start with the coin symbol (⛃ without a pack); RCON may not keep it, so allow anything there.
check "grep -q 'Gave Tester .\\{0,6\\}100 Coins. Their balance: .\\{0,6\\}100 Coins' '$OUT4' && grep -q 'Gave Tester .\\{0,6\\}1,000 Coins. Their balance: .\\{0,6\\}1,100 Coins' '$OUT4'" "/givecoins adds coins (with thousands separators)"
check "[ \$(grep -c 'Paid Helper .\\{0,6\\}15 Coins and 50 XP (vote' '$OUT4') -eq 1 ] && [ \$(grep -c '\\[Rewards\\] .* paid Helper 15 coins and 50 XP (vote)' '$LOG') -eq 1 ]" "/phuwmc reward for a vote pays coins and XP exactly once"
check "grep -q 'Nobody has never joined this server' '$OUT4' && [ \$(grep -c 'Use whole numbers of 0 or more' '$OUT4') -ge 3 ]" "/phuwmc reward refuses unknown players and bad amounts"
check "grep -q 'Paid Helper .\\{0,6\\}0 Coins and 20 XP (event prize' '$OUT4'" "/phuwmc reward with XP only and a reason of several words"
python3 - plugins/PHUWMC/data/phuwmc.db > db-vote.txt 2>&1 <<'PY'
import sqlite3, sys
c = sqlite3.connect(sys.argv[1])
h = "22222222-2222-4222-8222-222222222222"
coins = c.execute("select count(*), coalesce(sum(amount),0) from coin_log where kind='vote' and to_uuid=?", (h,)).fetchone()
xp = c.execute("select count(*), coalesce(sum(amount),0) from xp_log where source='vote' and uuid=?", (h,)).fetchone()
print("vote_coins", coins[0], coins[1])
print("vote_xp", xp[0], xp[1])
print("votes_table", c.execute("select count(*) from votes").fetchone()[0])
PY
cat db-vote.txt
check "grep -q 'vote_coins 1 15' db-vote.txt && grep -q 'vote_xp 1 50' db-vote.txt && grep -q 'votes_table 0' db-vote.txt" "one vote reward writes one coin row and one XP row, and the old votes table stays empty"
check "grep -q '8192 closed' vote-ports.txt && grep -q '25575 open' vote-ports.txt && grep -q '8192 closed' vote-ports-after.txt && grep -q '25575 open' vote-ports-after.txt" "PHUWMC opens no vote port (8192 stays closed while RCON is up, including after modules.votes)"
check "[ \$(cat config-votes-before.txt) = absent ] && [ ! -f plugins/PHUWMC/votes.yml ] && [ ! -d plugins/PHUWMC/data/votifier ] && ! grep -qi 'Receiving votes' '$LOG'" "a new server has no votes module, no votes.yml and no votifier folder"
check "grep -q 'modules.votes: voting was removed from PHUWMC' '$LOG'" "a leftover modules.votes line is only a warning"
python3 - rcon-vote.txt > vote-commands.txt 2>&1 <<'PY'
import pathlib, re, sys
text = pathlib.Path(sys.argv[1]).read_text(errors="replace")
blocks = [b for b in re.split(r"(?m)^> ", text) if b.strip()]
bad = []
for b in blocks:
    label, _, rest = b.partition("\n")
    label = label.strip()
    if label == "phuwmc reload motd":
        if "FAILED" in rest or "motd" not in rest:
            bad.append("reload: " + rest[:300].replace("\n", " | "))
        continue
    if "Unknown or incomplete command" not in rest and "Unknown command" not in rest:
        bad.append(label + ": " + rest[:200].replace("\n", " | "))
    low = rest.lower()
    if "thanks for voting" in low or "paid " in low:
        bad.append(label + " looked like a payment")
print("commands", len(blocks))
print("BAD" if bad else "OK")
print("\n".join(bad))
PY
cat vote-commands.txt
check "grep -q '^commands 11$' vote-commands.txt && grep -q '^OK$' vote-commands.txt" "PHUWMC registers no /vote, /votes, /votetop, /fakevote, /votesettings, /votifier or /nuvotifier"
unzip -p plugins/phuwmc-core-*.jar plugin.yml > plugin-yml.txt
check "! grep -E '^[[:space:]]*vote:' plugin-yml.txt && ! grep -E '^depend:' plugin-yml.txt" "the plugin jar lists no /vote command and no hard dependency"
python3 - plugins/PHUWMC/commands.yml > vote-allowlist.txt 2>&1 <<'PY'
import pathlib, sys
lines = pathlib.Path(sys.argv[1]).read_text().splitlines()
labels = []
for i, line in enumerate(lines):
    if line.strip() != "allowed:" and not line.strip().startswith("allowed:"):
        continue
    rest = line.split(":", 1)[1].strip()
    if rest.startswith("[") and "]" in rest:
        inside = rest[1:rest.index("]")]
        labels = [part.strip().strip("'\"") for part in inside.split(",") if part.strip()]
        break
    for follow in lines[i + 1:]:
        stripped = follow.strip()
        if stripped.startswith("- "):
            labels.append(stripped[2:].strip().strip("'\""))
        elif stripped.startswith("#") or not stripped:
            continue
        else:
            break
    break
print("labels", " ".join(labels))
need = ["trigger", "vote", "votes", "votetop"]
admin = ["fakevote", "votesettings", "vsettings", "votifier", "nuvotifier", "voteparty"]
missing = [name for name in need if name not in labels]
present = [name for name in admin if name in labels]
print("missing", " ".join(missing) if missing else "none")
print("admin", " ".join(present) if present else "none")
PY
cat vote-allowlist.txt
check "grep -q 'labels trigger vote votes votetop' vote-allowlist.txt && grep -q 'missing none' vote-allowlist.txt && grep -q 'admin none' vote-allowlist.txt && grep -q 'vote-allowlist' plugins/PHUWMC/data/applied-upgrades.yml" "an old commands.yml gains CustomVoting's player commands, and not its admin commands"
check "grep -q \"Tester's balance: .\\{0,6\\}1,100 Coins\" '$OUT4'" "/coins <player> shows the saved balance"
check "[ \$(grep -c \"isn't a valid amount\" '$OUT4') -ge 2 ]" "negative and non-numeric amounts are refused"
check "grep -q 'Unknown player Nobody' '$OUT4'" "/givecoins to an unknown player is refused"
check "grep -q '\\[Coins\\] CONSOLE gave Tester 100 Coins' '$LOG'" "/givecoins is logged to the console"
check "grep -q 'Took .\\{0,6\\}100 Coins from Tester. Their balance: .\\{0,6\\}1,000 Coins' '$OUT4' && grep -q \"Set Tester's balance to .\\{0,6\\}1,100 Coins\" '$OUT4'" "/takecoins takes coins and /setcoins sets the balance (back to 1,100 here)"
check "grep -q 'Coins: where they come from' '$OUT4' && grep -q 'Sumo.\{0,4\}: play' '$OUT4' && grep -q 'Nano Games sessions' '$OUT4' && [ -f plugins/PHUWMC/economy-overview.txt ]" "/phuwmc economy lists every way to earn and spend coins, and writes economy-overview.txt"
check "grep -q '\\[Coins\\] CONSOLE took 100 Coins from Tester (it was 1,100 Coins)' '$LOG' && grep -q \"\\[Coins\\] CONSOLE set Tester's balance to 1,100 Coins (it was 1,000 Coins)\" '$LOG'" "/takecoins and /setcoins are logged to the console"
python3 - plugins/PHUWMC/data/phuwmc.db > db-check.txt 2>&1 <<'PY'
import sqlite3, sys
c = sqlite3.connect(sys.argv[1])
t = "11111111-1111-4111-8111-111111111111"
print("gifts", *c.execute("select count(*), sum(amount) from coin_log where kind='give' and to_uuid=?", (t,)).fetchone())
print("balance", c.execute("select coins from balances where uuid=?", (t,)).fetchone()[0])
PY
cat db-check.txt
BK=$(ls plugins/PHUWMC/data/backups/phuwmc-*.db 2>/dev/null | tail -n 1)
python3 - "$BK" > backup-check.txt 2>&1 <<'PY'
import sqlite3, sys
c = sqlite3.connect(sys.argv[1])
print("backup-balance", c.execute("select coins from balances where uuid=?", ("11111111-1111-4111-8111-111111111111",)).fetchone()[0])
PY
cat backup-check.txt
check "[ -n '$BK' ] && grep -q 'backup-balance 1[0-9][0-9][0-9]' backup-check.txt" "/phuwmc backup writes a complete copy of the database to data/backups (with the newest coins)"
check "grep -q 'gifts 2 1100' db-check.txt && grep -q 'balance 1175' db-check.txt" "coin gifts are recorded in coin_log and the balance matches (1,100 given + 75 from level milestones)"
check "grep -q \"Tester's playtime: 0m\" '$OUT4'" "/playtime <player> works for an offline player"
check "grep -q 'Top playtime' '$OUT4'" "/topplaytime works"
check "grep -q 'Module economy: ok' '$LOG' && grep -q 'Module playtime: ok' '$LOG'" "economy and playtime modules start"

# Stage 3: moderation.
check "grep -q 'Banned Tester for 2d 0h 0m: griefing' '$OUT4'" "/ban with a time"
check "grep -q 'Muted Tester for 1h 0m: spamming chat' '$OUT4'" "/mute with a time and a reason of several words"
check "grep -q 'Warned Tester: be nice' '$OUT4'" "/warn"
check "grep -q 'Tester is not online' '$OUT4'" "/kick needs the player online"
check "grep -q 'Froze Tester for 30m: checking' '$OUT4'" "/freeze with minutes (30min)"
check "grep -q 'Banned Tester for 9d 0h 0m: griefing again' '$OUT4'" "combined durations (1w2d) and re-banning replaces the old ban"
check "grep -q 'Unbanned Tester' '$OUT4' && grep -q \"Tester isn't banned\" '$OUT4'" "/unban, and a clear reply when there is nothing to lift"
check "grep -q 'Muted Tester permanently: bad' '$OUT4'" "no time = permanent (console/Admin)"
cat "$OUTRM"
MGP=rcon-minigames-plain.txt
check "grep -q 'Pillars of Fortune (pillars) no arena ready yet' $MGP && grep -q 'Pillars of Fortune (pillars) 1 arena(s) ready' $MGP" "/minigames lists the games; Pillars of Fortune shows no arena, then 1 arena ready"
check "grep -q 'The empty world mgtest is ready' $MGP && grep -q 'mgtest' plugins/PHUWMC/minigames/worlds.yml" "/minigames world create makes an empty arena world and remembers it"
check "grep -q 'nosuchgame isn.t a game' $MGP && grep -q 'Created the arena Test-1' $MGP && grep -q 'already an arena called Test-1' $MGP" "/minigames createarena: unknown game refused, created once, a second one with the same name refused"
check "grep -q \"box isn't set\" $MGP && grep -q 'It has 0 pillar point(s) and needs at least 2' $MGP && grep -q \"Test-1 isn't ready\" $MGP" "an unfinished arena lists what is missing and can't be switched on"
check "grep -q 'Deleted the arena Test-1' $MGP || grep -q 'To go ahead: /minigames deletearena Test-1 confirm' $MGP" "/minigames deletearena asks to confirm"
check "grep -q 'Sky is now open for matches' $MGP && grep -q 'Holds 8 player(s) of 16' $MGP && grep -q 'Complete' $MGP" "a complete 8-pillar arena validates, holds 8 and can be switched on"
check "grep -q 'pillar 1 (mgtest 300, 70, 0) is outside the arena.s box' $MGP && grep -q 'numbered 1 to 8 with no gaps; 8 is missing' $MGP && grep -q \"Broken isn't ready\" $MGP" "a broken arena (a pillar outside the box, a gap in the numbers) is explained and stays off"
check "grep -q 'Only players can use this command' $MGP" "setting a point from the console says it needs a player"
sed 's/§.//g' "$OUT4" > out4-plain.txt
check "grep -q 'Death messages' out4-plain.txt && grep -q 'fall' out4-plain.txt && grep -q 'Fall damage' out4-plain.txt" "/deathmessages list shows the categories from death-messages.yml"
check "grep -qE 'Steve (met the ground at full speed|forgot their parachute|found out gravity always wins|was knocked off a ledge by)' out4-plain.txt" "/deathmessages test fall shows a random fall message with {player} filled in"
check "grep -qE '(Steve was taken down by Herobrine wielding|Herobrine defeated Steve with|Steve lost a duel to Herobrine)' out4-plain.txt" "/deathmessages test player <killer> fills in {killer} and {weapon}"
check "grep -q 'There is no category called nope' out4-plain.txt && grep -q 'Reloaded death-messages.yml' out4-plain.txt" "an unknown category is explained, and /deathmessages reload works"
check "[ -f plugins/PHUWMC/death-messages.yml ]" "death-messages.yml is created"
check "[ \$(grep -c 'Unknown or incomplete command' '$OUTRM') -ge 6 ]" "/moderation, /modmenu, /staffmenu, /history, /modlog and /whisper are gone (one /mod for staff)"
check "grep -q 'Type /banish confirm' '$OUT4' && grep -q 'Banished Helper: rank set to Guest' '$OUT4' && grep -q 'no banish waiting' '$OUT4'" "/banish asks for confirmation, runs once, and resets the rank"
check "grep -A2 '22222222-2222-4222-8222-222222222222' plugins/PHUWMC/data/players.yml | grep -q 'rank: guest'" "banish changes the rank through the rank system (players.yml)"
check "grep -q 'Unmuted Tester' '$OUT4' && grep -q 'Unfroze Tester' '$OUT4'" "/unmute and /unfreeze"
check "grep -q '\\[Moderation\\] CONSOLE banned Tester' '$LOG'" "moderation actions are logged to the console"
python3 - plugins/PHUWMC/data/phuwmc.db > db-mod.txt 2>&1 <<'PY'
import sqlite3, sys
c = sqlite3.connect(sys.argv[1])
t = "11111111-1111-4111-8111-111111111111"; h = "22222222-2222-4222-8222-222222222222"
print("rows", c.execute("select count(*) from punishments where uuid=?", (t,)).fetchone()[0])
print("active", c.execute("select count(*) from punishments where uuid=? and ended is null and type in ('ban','mute','freeze')", (t,)).fetchone()[0])
print("ends", sorted(r[0] for r in c.execute("select end_note from punishments where uuid=? and end_note is not null", (t,))))
print("pending", sorted(r[0] for r in c.execute("select action from pending_actions")))
print("banish", c.execute("select count(*) from punishments where uuid=? and type='banish'", (h,)).fetchone()[0])
PY
cat db-mod.txt
check "grep -q 'rows 6' db-mod.txt && grep -q 'active 0' db-mod.txt" "every action is in the punishments table, and lifted ones are no longer active"
check "grep -q \"pending \\['banish', 'unfreeze', 'warn:3'\\]\" db-mod.txt" "offline players get their warning, banish and end of freeze when they next join"
check "grep -q 'banish 1' db-mod.txt" "banish is recorded"
check "grep -q 'Module moderation: ok' '$LOG'" "moderation module starts"

# Stage 4: hologram facing.
check "grep -q 'test is now fixed, facing north (180' '$OUT4'" "/hologram face <name> north fixes a hologram facing north"
check "grep -q 'facing south-west (45°), tilt -20°' '$OUT4' && grep -q 'facing south-west (60°)' '$OUT4'" "direction in degrees with tilt, and /hologram rotate"
check "grep -q 'test now turns to face whoever looks at it' '$OUT4'" "switching back to facing players"
check "grep -q 'example is now fixed, facing north' '$OUT4' && grep -q 'example is now fixed, facing east (-90' '$OUT4'" "animated holograms can be fixed and rotated too"
check "grep -q 'Moved example 0.5 blocks up' '$OUT4'" "/hologram nudge"
check "python3 -c \"import json,sys; d=json.load(open('plugins/PHUWMC/holograms/example.json')); sys.exit(0 if d['orientation']['mode']=='player' and abs(d['location']['y']-100.5)<1e-6 else 1)\"" "facing and nudges are saved in the hologram file"
check "grep -q 'Usage: /hologram face' '$OUT4' && grep -q 'There is no hologram called nothere' '$OUT4'" "bad directions and unknown holograms are explained"

# Stage 5 (plugin): a :shortcode: is plain text since 3.0 (no resource pack).
check "grep -q '⚔' '$OUT' && grep -q ':nosuchsymbol:' '$OUT'" "Unicode symbols in the MOTD come through; :shortcodes: stay as typed"
check "grep -q 'No boards yet' '$OUT' && grep -q 'Only players' '$OUT'" "/board list answers (no boards yet); /board create needs a player"
check "grep -q 'Module boards: ok' '$LOG' && [ -f plugins/PHUWMC/boards.yml ]" "the interactive leaderboards module starts and writes boards.yml"
check "[ ! -f plugins/PHUWMC/glyphs.yml ] && [ ! -f plugins/PHUWMC/resourcepack.yml ] && [ ! -f plugins/PHUWMC/logos.yml ] && [ -f plugins/PHUWMC/teleport-fade.yml ]" "no resource pack, glyph or logo files are created; the teleport fade has its file"

# Verification and levels.
check "grep -q 'Tester has not accepted the rules yet' '$OUT4'" "/verify shows an unverified player"
check "grep -q \"Tester isn't verified, so there was nothing to reset\" '$OUT4'" "/verify reset explains when there is nothing to reset"
check "[ -f plugins/PHUWMC/rules.yml ] && [ -f plugins/PHUWMC/verification.yml ] && [ -f plugins/PHUWMC/levels.yml ] && [ -f plugins/PHUWMC/level-rewards.yml ]" "rules.yml, verification.yml, levels.yml and level-rewards.yml are created"
check "grep -q \"Tester's level \\[1\\]\" '$OUT4'" "/level <player> starts at level 1"
check "grep -q 'Gave Tester 480 XP. They now have 480 XP (level 10)' '$OUT4'" "/level givexp: 480 XP is level 10 on the default curve"
check "grep -q \"Tester's balance: .\\{0,6\\}1,175 Coins\" '$OUT4' && ! grep -q \"Tester's balance: .\\{0,6\\}1,250 Coins\" '$OUT4'" "level 5 and 10 milestone coins are paid once (25 + 50), not again after a reset"
check "grep -q 'Set Tester.s XP to 0 (level 1)' '$OUT4'" "/level setxp"
check "grep -q \"isn't a valid amount of XP\" '$OUT4'" "bad XP amounts are refused"
check "! grep -q 'Top levels' '$OUT4' && grep -q 'reload is switched off' '$OUT4'" "/level, /leveltop, /serverinfo, /hud and /challenge are gone (staff tools are under /phuwmc) and /reload is refused"
check "grep -q '87450' '$OUT4'" "/level curve lists the total XP for level 500 (87,450)"
check "grep -q 'Gave Tester the level 5 reward (25 coins)' '$LOG' && grep -q 'Gave Tester the level 10 reward (50 coins)' '$LOG'" "milestone rewards are logged"
python3 - plugins/PHUWMC/data/phuwmc.db > db-levels.txt 2>&1 <<'PY'
import sqlite3, sys
c = sqlite3.connect(sys.argv[1])
t = "11111111-1111-4111-8111-111111111111"
print("flags", sorted(r[0] for r in c.execute("select reward from reward_flags where uuid=?", (t,))))
print("level", *c.execute("select xp, level from levels where uuid=?", (t,)).fetchone())
print("milestone coins", c.execute("select count(*), sum(amount) from coin_log where kind='level-reward' and to_uuid=?", (t,)).fetchone())
print("schema", c.execute("PRAGMA user_version").fetchone()[0])
print("via", c.execute("select count(*), sum(via='command') from punishments").fetchone())
PY
cat db-levels.txt
check "grep -q \"flags \\['level:10', 'level:5'\\]\" db-levels.txt && grep -q 'level 480 10' db-levels.txt" "milestone flags and XP are saved"
check "grep -q 'milestone coins (2, 75)' db-levels.txt" "milestone coins are in the coin history"
check "grep -q 'Packed Packme into plugins/PHUWMC/arena-packs/Packme.zip' pack.txt && [ -s plugins/PHUWMC/arena-packs/Packme.zip ] && grep -q 'Arena packs: Packme' pack.txt" "arena packs: /minigames pack writes the arena's blocks and points into one file, and /minigames packs lists it"
check "grep -q 'There is already an arena called Packme' pack.txt && grep -q 'Test passed' pack.txt && grep -q 'x: 41.5' packcopy.yml && grep -q 'game: pillars' packcopy.yml" "arena packs: unpacking under another name builds the arena's blocks again and keeps its points; an existing arena is never overwritten"
check "grep -q 'Test passed' flags-off.txt && grep -q 'off: falling-blocks' flags-off.txt && [ -f worlds-with-flag.yml ]" "world flags: with falling blocks off in a world, sand in mid-air stays, and worlds.yml has the flag"
check "grep -q 'Test failed' flags-on.txt && grep -q 'everything on' flags-on.txt && ! grep -q 'falling-blocks\\]\\|- falling-blocks' <(sed -n '/^  worlds:/,/^[a-z#]/p' plugins/PHUWMC/worlds.yml)" "world flags: switched on again, sand falls, and the world's line is gone from worlds.yml"
check "grep -q 'schema 27' db-levels.txt" "database schema 27 (parkour times, showcase, friends, quests, settings versions per server, WorldEdit clipboards, maintenance mode, settings history, arena packs, shared settings, network tables, Nano Games real-coin bets, coin parties, wool captured, minigame killstreak, bow hit and kill coins, top-3 and best score, reports, verification, levels, reward flags, community, moderation 'via', votes, teams, homes, graves, minigames)"
check "grep -q '3.0-verification-levels' plugins/PHUWMC/ranks.yml && grep -q 'phuwmc.verify.check' plugins/PHUWMC/ranks.yml" "an old ranks.yml gets the verification and level permissions once"
check "grep -q '<verified><level><prefix>' plugins/PHUWMC/chat.yml" "chat format shows the check mark and level"
check "[ -f plugins/PHUWMC/antispam.yml ] && [ -f plugins/PHUWMC/community-rewards.yml ]" "antispam.yml and community-rewards.yml are created"
# Announcements.
check "[ -f plugins/PHUWMC/announcements.yml ]" "announcements.yml is created"
check "grep -q '3 announcements:' '$OUT4'" "/announcements list shows the 3 default announcements"
check "grep -q 'Announcement tips is now off' '$OUT4' && grep -q 'Announcement tips is now on' '$OUT4'" "/announcements toggle switches one off and on"
check "grep -q 'tips every 20m' '$OUT4' && grep -q '(off)' '$OUT4'" "the list shows intervals and which are off"
check "grep -q 'Event announcements' '$OUT4'" "/announcements preview shows a chosen message"
check "grep -q 'Sent discord to 0 player(s)' '$OUT4' && grep -q \"\\[Announcements\\] 'discord' (2/2) to 0\" '$LOG'" "/announcements broadcast sends one (and logs it)"
check "grep -q 'Next: ' '$OUT4'" "/announcements next says what's next"
check "grep -q \"There's no announcement called nope\" '$OUT4' && grep -q \"isn't a message number\" '$OUT4'" "bad ids and message numbers are explained"
check "grep -q 'Reloaded 3 announcements' '$OUT4'" "/announcements reload"
check "cmp -s plugins/PHUWMC/announcements.yml '$ROOT/src/main/resources/announcements.yml'" "toggling twice leaves announcements.yml exactly as it was (only the enabled: line is ever changed)"
check "grep -q 'last-sent' plugins/PHUWMC/data/announcements.yml" "the schedule is saved for restarts"

# Chat challenges. Nobody is online, so the automatic clock does not ask one; /challenge start does.
check "[ -f plugins/PHUWMC/challenges.yml ]" "challenges.yml is created"
check "grep -q 'Challenges: 24 question(s) on, and made-up sums' '$LOG'" "the 24 default questions and the made-up sums are on"
check "grep -q 'No challenge right now' '$OUT4'" "/challenge status while none is open"
check "grep -q 'Asked ender-dragon: Which dimension is the Ender Dragon in?' '$OUT4'" "/challenge start <name> asks that question"
check "grep -q 'A challenge is already open' '$OUT4'" "a second start is refused while one is open"
check "grep -q 'Stopped ender-dragon' '$OUT4' && grep -q \"Stopped 'ender-dragon' with no winner\" '$LOG'" "/challenge stop ends it with no winner"
check "grep -q \"There's no question called\" '$OUT4'" "an unknown question name is explained"
check "grep -q 'Reloaded 25 challenge question(s)' '$OUT4'" "/challenge reload"
check "grep -q \"\\[Announcements\\] 'challenge'\" '$LOG'" "challenge lines go out through the announcements module"
check "grep -q \"\\[Challenges\\] Asked 'ender-dragon'\" '$LOG'" "asking a question is logged"

# Next to FancyNpcs and PlaceholderAPI.
check "grep -q 'Enabling FancyNpcs' '$LOG' && ! grep -qi 'Error occurred while enabling FancyNpcs\\|Could not load .*FancyNpcs' '$LOG'" "FancyNpcs starts on the same server as PHUWMC"
check "grep -q 'PlaceholderAPI found' '$LOG'" "PHUWMC hooks into PlaceholderAPI"
check "grep -q 'papi-top:Tester' '$OUT4' && grep -q 'papi-online:0' '$OUT4' && grep -q 'papi-discord:https://discord.gg/CyUtxre6W8' '$OUT4'" "PHUWMC placeholders work through PlaceholderAPI (%phuwmc_top_coins_1_name% etc.), as FancyNpcs uses them"
check "! grep -A2 '> npc list' '$OUT4' | grep -q 'NPCs (\\|No NPCs yet'" "/npc is FancyNpcs' command (PHUWMC no longer has one)"
check "! grep -i 'fancynpcs' '$LOG' | grep -qi 'exception'" "no errors from FancyNpcs next to PHUWMC"

check "grep -q 'There is no results area yet' '$OUT4'" "/minigames previewpodium answers (no results area set on the test server)"
# Next to WorldGuard (with WorldEdit) and nightcore.
check "grep -q 'Enabling WorldEdit' '$LOG' && grep -q 'Enabling WorldGuard' '$LOG' && grep -q 'Enabling nightcore' '$LOG'" "WorldEdit, WorldGuard and nightcore start on the same server as PHUWMC"
check "! grep -iE 'worldguard|worldedit|nightcore|sk89q|nightexpress' '$LOG' | grep -qiE 'exception|error occurred|could not'" "no errors from WorldEdit, WorldGuard or nightcore next to PHUWMC"
check "grep -q 'WorldGuard .* found: its region flags decide' '$LOG'" "PHUWMC finds WorldGuard"
check "grep -q 'regions at world 0 64 0: inner, phuwmc_test' '$OUT4'" "/phuwmc integrations lists the WorldGuard regions at a spot, highest priority first"
check "grep -q 'regions at world 20 64 20: phuwmc_test' '$OUT4' && grep -q 'regions at world 500 64 500: none' '$OUT4'" "only the regions that contain the spot are listed"
check "grep -q \"nightcore .* found: PHUWMC coins are the currency 'phuwmc_coins'\" '$LOG'" "PHUWMC coins are added to nightcore's economy bridge"
check "[ \$(grep -c 'nightcore .* found: PHUWMC coins' '$LOG') -eq 1 ]" "reloads don't repeat the nightcore line in the log"
NC_BAL=$(grep -o 'Tester has [0-9,]* Coins\{0,1\} through nightcore' "$OUT4" | head -1 | grep -o '[0-9,]*' | head -1 | tr -d ,)
DB_BAL=$(python3 -c "import sqlite3; c=sqlite3.connect('plugins/PHUWMC/data/phuwmc.db'); print(c.execute(\"select coins from balances where uuid='11111111-1111-4111-8111-111111111111'\").fetchone()[0])" 2>/dev/null)
echo "Tester's coins: through nightcore '$NC_BAL', in the database '$DB_BAL'"
check "[ -n '$NC_BAL' ] && [ '$NC_BAL' = '$DB_BAL' ] && [ '$NC_BAL' != '0' ]" "a balance read through nightcore (as NightExpress plugins do) matches PHUWMC's database"
check "[ \$(grep -c \"coins are the currency 'phuwmc_coins'\" '$OUT4') -ge 2 ]" "coins are still in nightcore after /phuwmc reload economy"
check "grep -q 'No player called Nobody has joined' '$OUT4'" "/phuwmc integrations with an unknown player says so"

# Leaderboard placeholders with heads (worked out every minute).
check "grep -q '= <head:Tester>Tester has <coin> 1,175 Coins' '$OUT4'" "%top_coins_1_head/name/value% give the richest player's head, name and coins"
check "grep -q '#1 level: Tester (10)' '$OUT4'" "%top_level_1_...% gives the top level"
check "grep -q 'empty: \[-\]' '$OUT4'" "places nobody holds show -"

# Locator heads are gone: no locator.yml.
check "! grep -A1 '> minecraft:waypoint' '$OUT4' | grep -qi 'Unknown or incomplete\\|Incorrect argument\\|Expected' && [ \$(grep -A1 '> minecraft:waypoint' '$OUT4' | grep -ci 'No .* was found') -ge 2 ]" "the waypoint reset commands PHUWMC uses (to undo old locator faces) are valid Minecraft commands"
check "[ ! -f plugins/PHUWMC/locator.yml ]" "locator.yml is no longer created"

# Extra rank tags (Build Team).
check "grep -q 'Gave Tester the .*Build Team tag' '$OUT4' && grep -q 'Tester already has the Build Team tag' '$OUT4'" "/rank tag add gives the Build Team tag (once)"
check "grep -q 'Unknown tag nope' '$OUT4'" "unknown tags are explained"
check "grep -q \"Tester's tags: .*(bt)\" '$OUT4' && grep -q 'Build Team (bt)' '$OUT4'" "/rank tag list shows a player's tags and all tags"
check "grep -A3 'Tester' players-with-tag.yml | grep -q 'bt'" "the tag is saved in players.yml"
check "grep -q 'Took the .*Build Team tag from Tester' '$OUT4' && grep -q 'Tester has no tags' '$OUT4'" "/rank tag remove takes it away"


# verification, sleep, homes, back, graves, tpa and portals were off at startup (their files still
# have to exist) and were switched on before the checks above. /phuwmc reward is checked further up.
for m in verification sleep homes back graves tpa portals; do
  check "grep -q 'Module $m: disabled in config.yml' '$LOG' && grep -qE '$m.*: started' '$OUT'" "module $m was off at startup and is switched on before the other checks"
done
for f in back.yml graves.yml homes.yml portals.yml rules.yml sleep.yml tpa.yml verification.yml; do
  check "[ -f plugins/PHUWMC/$f ]" "$f exists after startup even though its module started off"
done

# AFK Pool, /flyspeed and /hideplayers (the player side is in the bot test).
check "grep -q 'afk.yml: added the new AFK Pool settings' '$LOG' && [ \$(grep -c '^pool:' plugins/PHUWMC/afk.yml) -eq 1 ]" "an old afk.yml gets the AFK Pool settings added once"
check "grep -q '# Our own note, keep me' plugins/PHUWMC/afk.yml && grep -q '^auto-afk-minutes: 7' plugins/PHUWMC/afk.yml && grep -q 'reward-mode:' plugins/PHUWMC/afk.yml" "the AFK Pool upgrade keeps the owner's edits and comments"
check "[ \$(grep -c 'Only players can use this command' '$OUTP') -ge 3 ]" "/flyspeed, /afkpool and /setafkpool from the console ask for a player"
check "grep -qi 'unknown' '$OUTP'" "with the AFK Pool off there is no /afkpool command"
check "grep -q 'Point: not set' '$OUTP'" "/setafkpool info works from the console before the pool is set"
check "grep -q 'WorldGuard region phuwmc_test' '$OUTP' && grep -q 'Point: world 10 -60 10' '$OUTP'" "the pool can be a WorldGuard region (afk.yml pool.region)"
check "grep -q '5 -61 5 to 15 -55 15' '$OUTP' && grep -q 'reward mode replace' '$OUTP'" "without a region the pool is the /setafkpool box; reward-mode replace is read"
check "grep -q 'WorldGuard flag phuwmc-afk-pool registered' '$LOG'" "PHUWMC registers its phuwmc-afk-pool WorldGuard flag while WorldGuard starts"
check "grep -q 'regions with the WorldGuard flag phuwmc-afk-pool: allow' '$OUTP'" "pool.source: flag makes flagged regions the pool (/setafkpool info)"
check "[ \$(grep -cE 'afk.*: ok' '$OUTP') -ge 2 ] && grep -qE 'playtime.*: ok' '$OUTP'" "the afk and playtime modules reload cleanly with the pool settings"
check "grep -q '9.0-hideplayers-removed' plugins/PHUWMC/ranks.yml && ! grep -v '^ *#' plugins/PHUWMC/ranks.yml | grep -q 'phuwmc.hideplayers' && grep -q \"took phuwmc.hideplayers off rank\" '$LOG'" "an old ranks.yml loses the leftover /hideplayers permission (and its deny) once"
check "[ ! -f plugins/worldguard-extraflags-plus.jar ] || grep -qiE 'Enabling WorldGuardExtraFlags' '$LOG'" "WorldGuard Extra Flags Plus starts next to PHUWMC"

# Moderation menus (the clicking itself is in the bot test).
check "[ -f plugins/PHUWMC/moderation-gui.yml ]" "moderation-gui.yml is created"
check "grep -q '4.0-moderation-gui' plugins/PHUWMC/ranks.yml && grep -q 'phuwmc.moderation.gui' plugins/PHUWMC/ranks.yml" "an old ranks.yml gets the /moderation permission for Mods once"
check "grep -qiE 'only players|must be a player|in game' '$OUT4'" "/mod from the console explains it needs a player"
check "python3 -c \"import re,sys; t=open('db-levels.txt').read(); m=re.search(r'via \\((\\d+), (\\d+)\\)', t); sys.exit(0 if m and int(m.group(1))>0 and m.group(1)==m.group(2) else 1)\"" "every command-made punishment is recorded as coming from a command"
check "[ \$(grep -cE '(antispam|community).*: ok' '$OUT4') -ge 2 ]" "anti-spam and community rewards reload cleanly"

echo "named checks: $NAMED"
exit $FAIL
