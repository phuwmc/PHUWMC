#!/usr/bin/env bash
# Paper 26.3 + FancyNpcs + BetterModel + PHUWMC, one animated NPC, two bot players.
set -uo pipefail
ROOT="$(pwd)"
SERVER="$ROOT/npc-server"
LOG="$SERVER/console.log"
mkdir -p "$SERVER/plugins/PHUWMC"
cp build/libs/phuwmc-core-*.jar "$SERVER/plugins/"
cd "$SERVER"
URL=$(curl -fsSL https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/latest | jq -r '.downloads."server:default".url')
echo "Paper build: $URL"; curl -fsSL -o paper.jar "$URL"
for entry in Oliver/FancyNpcs:fancynpcs ${EXTRA_PLUGINS:-} ViaVersion/ViaVersion:viaversion ViaVersion/ViaBackwards:viabackwards; do
  proj=${entry%%:*}; mr=${entry#*:}
  V=$(curl -fsSL "https://hangar.papermc.io/api/v1/projects/$proj/latestrelease" || true)
  echo "$proj $V"
  if ! { [ -n "$V" ] && curl -fsSL -o "plugins/${proj#*/}.jar" "https://hangar.papermc.io/api/v1/projects/$proj/versions/$V/PAPER/download"; }; then
    U=$(curl -fsSL -A "phuwmc/PHUWMC-ci" "https://api.modrinth.com/v2/project/$mr/version?loaders=%5B%22paper%22%5D" | jq -r '([.[] | select(.version_type=="release")] + .)[0].files | (map(select(.primary)) + .)[0].url')
    echo "$proj from Modrinth: $U"; curl -fsSL -o "plugins/${proj#*/}.jar" "$U"
  fi
done
BM_VERSION="${BM_VERSION:-}"
J=$(curl -fsSL -A "phuwmc/PHUWMC-ci" "https://api.modrinth.com/v2/project/bettermodel/version?loaders=%5B%22paper%22%5D&game_versions=%5B%2226.3%22%5D")
echo "BetterModel versions for 26.3: $(echo "$J" | jq -r '[.[] | .version_number + "(" + .version_type + ")"] | join(" ")' | cut -c1-400)"
if [ -n "$BM_VERSION" ]; then SEL=".[] | select(.version_number==\"$BM_VERSION\")"; else SEL='([.[] | select(.version_type=="release")] + .)[0]'; fi
U=$(echo "$J" | jq -r "[$SEL][0].files | (map(select(.primary)) + .)[0].url")
echo "BetterModel used: $(echo "$J" | jq -r "[$SEL][0].version_number") $U"
curl -fsSL -o plugins/bettermodel.jar "$U"

cat > plugins/PHUWMC/npc-animations.yml <<EOF
enabled: true
reach: 3.0
look-time: 0.25
cooldown: 2
cooldown-per: npc
look-away: true
speed: 1.0
view-range: 48
blend: ${BLEND:-0.3}
greetings-for: ${GREET:-auto}
effects: {ground-chips: true, slash: true, levitation: true, leaves: true, rebuild: true}
animations: {}
npcs:
  greeter:
    idle: guard
    greeting: wave
EOF
echo "eula=true" > eula.txt
cat > server.properties <<EOF
online-mode=false
white-list=false
level-type=minecraft\:flat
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
for i in $(seq 1 240); do
  grep -q 'Done (' "$LOG" && break
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then echo "Server exited early"; tail -80 "$LOG"; exit 1; fi
  sleep 1
done
sleep 5
mkdir -p "$ROOT/.bot" && cd "$ROOT/.bot"
[ -d node_modules/mineflayer ] || npm install --no-audit --no-fund --silent mineflayer > npm.log 2>&1 || cat npm.log
cd "$SERVER"
NODE_PATH="$ROOT/.bot/node_modules" timeout 420 node "$ROOT/.github/debug/npc-anim-bot.js" "$SERVER/npc-anim.json" || echo "bot exited with $?"
echo "===== RESULT ====="
cat npc-anim.json 2>/dev/null
echo
echo "===== SERVER LOG (NPC animations / BetterModel / errors) ====="
grep -n -i "NPC animations\|bettermodel\|fancynpcs\|exception\|error\|warn" "$LOG" | cut -c1-400 | head -150
RCON_PORT=25576 python3 "$ROOT/.github/scripts/rcon.py" bottest "stop" || true
sleep 5; kill -9 "$SERVER_PID" 2>/dev/null || true
exit 0
