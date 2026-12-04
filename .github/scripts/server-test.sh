#!/usr/bin/env bash
# Starts a real Paper 26.3 server with the freshly built plugin, runs console
# commands against it, pings the server list, and checks the log for problems.
# Fails the CI run if the plugin misbehaves.
set -uo pipefail

ROOT="$(pwd)"
SERVER="$ROOT/test-server"
LOG="$SERVER/console.log"
mkdir -p "$SERVER/plugins"
cp build/libs/PHUWMC-Core-*.jar "$SERVER/plugins/"
cd "$SERVER"

echo "::group::Download Paper 26.3"
URL=$(curl -fsSL https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/latest \
  | jq -r '.downloads."server:default".url')
echo "Paper build: $URL"
curl -fsSL -o paper.jar "$URL"
echo "::endgroup::"

# Test server only, started in CI to check the plugin loads.
echo "eula=true" > eula.txt
printf 'online-mode=false\nlevel-type=minecraft\\:flat\nspawn-protection=0\n' > server.properties

mkfifo console.in
tail -f console.in | java -Xmx2G -jar paper.jar --nogui > "$LOG" 2>&1 &
SERVER_PID=$!
exec 3>console.in

send() { echo "$1" >&3; sleep "${2:-2}"; }

for i in $(seq 1 180); do
  grep -q 'Done (' "$LOG" && break
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then echo "Server exited early"; cat "$LOG"; exit 1; fi
  sleep 1
done
grep -q 'Done (' "$LOG" || { echo "Server did not start in time"; cat "$LOG"; exit 1; }

echo "::group::Server list ping"
python3 "$ROOT/.github/scripts/ping.py" | tee ping.json
echo "::endgroup::"

# Commands from the console.
send "phuwmc info"
send "rank list"
send "rank view Nobody123"
send "rank set Nobody123 admin"
send "motd preview"
send "setspawn"
send "spawn"
send "rules"
send "serverinfo"
send "hologram list"

# Holograms: write one at 0,100,0, keep that chunk loaded, and count the display entities.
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
send "forceload add 0 0" 3
send "hologram reload" 3
send "execute if entity @e[type=minecraft:text_display]" 2
send "hologram reload" 3
send "phuwmc reload" 3
send "execute if entity @e[type=minecraft:text_display]" 2
send "hologram list"

# Turning a module off and on again.
sed -i 's/^  holograms: true/  holograms: false/' plugins/PHUWMC/config.yml
send "phuwmc reload" 3
send "execute if entity @e[type=minecraft:text_display]" 2
sed -i 's/^  holograms: false/  holograms: true/' plugins/PHUWMC/config.yml
send "phuwmc reload" 3
send "execute if entity @e[type=minecraft:text_display]" 2

# A broken YAML file must keep the old settings.
cp plugins/PHUWMC/tab.yml tab.yml.bak
printf 'header:\n  enabled: true\n lines: [broken\n' > plugins/PHUWMC/tab.yml
send "tab reload" 2
cp tab.yml.bak plugins/PHUWMC/tab.yml

send "stop" 1
for i in $(seq 1 60); do kill -0 "$SERVER_PID" 2>/dev/null || break; sleep 1; done
kill "$SERVER_PID" 2>/dev/null || true
exec 3>&-

echo "::group::Full console log"
cat "$LOG"
echo "::endgroup::"

echo "::group::PHUWMC lines"
grep -nE 'PHUWMC|phuwmc|text_display|Test passed|Test failed|holograms|Exception|ERROR' "$LOG" | grep -v 'Loading server plugin' || true
echo "::endgroup::"

FAIL=0
check() { if eval "$1"; then echo "PASS: $2"; else echo "::error::FAIL: $2"; FAIL=1; fi; }

check "grep -q 'Enabling PHUWMC' '$LOG'" "plugin enabled"
for m in ranks chat tab motd holograms spawn; do
  check "grep -qE 'Module $m: ok' '$LOG'" "module $m started cleanly"
done
check "! grep -qE '\\[PHUWMC\\].*(SEVERE|Exception)|Error occurred while enabling PHUWMC|Could not pass event .* to PHUWMC' '$LOG'" "no PHUWMC errors"
check "! grep -iqE 'Exception.*com\\.phuwmc|at com\\.phuwmc' '$LOG'" "no stack traces from PHUWMC code"
check "grep -qE 'Welcome to|Community server' ping.json" "server list shows the PHUWMC MOTD"
check "grep -q 'favicon' ping.json" "server list has an icon"
# Counts after: first reload, second reload + /phuwmc reload, module off, module on.
COUNTS=$(grep -oE 'Test (passed, count: [0-9]+|failed)' "$LOG" | tr '\n' ',' )
echo "text_display checks: $COUNTS"
check "[ \"\$COUNTS\" = 'Test passed, count: 2,Test passed, count: 2,Test failed,Test passed, count: 2,' ]" \
  "holograms spawn 2 entities, never duplicate on reload, disappear when disabled, return when enabled"
check "grep -q 'tab.yml has a YAML error' '$LOG'" "broken YAML is reported and old settings kept"
check "grep -q 'Saving players' '$LOG' || grep -q 'Stopping server' '$LOG'" "server stopped cleanly"

exit $FAIL
