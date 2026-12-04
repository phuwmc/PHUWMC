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
cp build/libs/PHUWMC-Core-*.jar "$SERVER/plugins/"
cd "$SERVER"

echo "::group::Download Paper 26.3"
URL=$(curl -fsSL https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/latest \
  | jq -r '.downloads."server:default".url')
echo "Paper build: $URL"
curl -fsSL -o paper.jar "$URL"
echo "::endgroup::"

# Throwaway test server started in CI only, to check the plugin.
echo "eula=true" > eula.txt
cat > server.properties <<EOF
online-mode=false
white-list=false
level-type=minecraft\:flat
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

rcon "phuwmc info" "rank list" "rank view Nobody123" "rank set Nobody123 admin" "motd preview" \
     "setspawn" "rules" "serverinfo" "hologram list" "tab refresh" "phuwmc reload"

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
check() { if eval "$1"; then echo "PASS: $2"; else echo "::error::FAIL: $2"; FAIL=1; fi; }

check "grep -q 'Enabling PHUWMC' '$LOG'" "plugin enabled"
for m in ranks chat tab motd holograms spawn; do
  check "grep -qE 'Module $m: ok' '$LOG'" "module $m started cleanly"
done
check "! grep -qE 'Error occurred while enabling PHUWMC|Could not pass event .* to PHUWMC|\\[PHUWMC\\] .*Exception' '$LOG'" "no PHUWMC errors in the log"
check "! grep -qE 'at com\\.phuwmc' '$LOG'" "no stack traces from PHUWMC code"
check "grep -qE 'Welcome to|Community server|players online right now' ping.json" "server list shows the default MOTD"
check "grep -q 'favicon' ping.json" "server list has the icon"
check "grep -q 'Admin' '$OUT' && grep -q 'Guest' '$OUT'" "/rank list works from the console"
check "grep -q 'Unknown player' '$OUT'" "/rank view gives a clear error for an unknown player"
check "grep -q 'Only players can use this command' '$OUT'" "/setspawn refuses the console politely"
check "grep -q 'Be respectful to everyone' '$OUT'" "/rules works"
check "grep -qE 'Modules: ' '$OUT'" "/phuwmc info works"
check "grep -qE 'holograms.*: (ok|started|stopped|disabled)' '$OUT'" "/phuwmc reload reports every module"
check "grep -q 'Welcome to\\|Community server' '$OUT'" "/motd preview works"

COUNTS=$(grep -oE 'Test (passed. Count: [0-9]+|failed)' "$OUT" | tr '\n' ',')
echo "text_display counts: $COUNTS"
check "[ \"\$COUNTS\" = 'Test passed. Count: 2,Test passed. Count: 2,Test failed,Test passed. Count: 2,Test failed,Test passed. Count: 2,' ]" \
  "holograms: 2 entities, no duplicates on reload, removed when disabled or unloaded, back when enabled or loaded"
check "grep -q 'feature is turned off' '$OUT'" "commands of a disabled module say so"
check "grep -q 'tab.yml has a YAML error' '$LOG' && grep -q 'Could not reload' '$OUT'" "broken YAML is reported and old settings kept"
check "grep -q 'Reloaded' '$OUT'" "reload commands report success"

exit $FAIL
