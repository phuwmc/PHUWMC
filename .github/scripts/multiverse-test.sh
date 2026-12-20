#!/usr/bin/env bash
# PHUWMC next to Multiverse-Core on a real Paper 26.4.1 server.
#   Start 1, without Multiverse: /minigames world create oldarena (a server from before Multiverse).
#   Start 2, with Multiverse:    oldarena is made known to Multiverse; a new arena world and a
#                                Multiverse world of its own are created.
#   Start 3:                     everything loads again, the arena worlds are still empty worlds
#                                (new chunks have no terrain) and Multiverse lists them as loaded.
set -uo pipefail

ROOT="$(pwd)"
SERVER="$ROOT/mv-server"
PASS_RCON="ci-test"
mkdir -p "$SERVER/plugins" "$SERVER/held"
cp build/libs/phuwmc-core-*.jar "$SERVER/plugins/"
cd "$SERVER"

echo "::group::Download Paper 26.4.1 and Multiverse-Core"
URL=$(curl -fsSL https://fill.papermc.io/v3/projects/paper/versions/26.4.1/builds/latest | jq -r '.downloads."server:default".url')
echo "Paper build: $URL"
curl -fsSL -o paper.jar "$URL"
J=$(curl -fsSL -A "phuwmc/PHUWMC-ci" "https://api.modrinth.com/v2/project/multiverse-core/version?loaders=%5B%22paper%22%5D&game_versions=%5B%2226.4.1%22,%2226.4%22,%2226.3%22%5D")
MVURL=$(echo "$J" | jq -r '([.[] | select(.version_type=="release")] + .)[0].files | (map(select(.primary)) + .)[0].url')
echo "Multiverse-Core: $(echo "$J" | jq -r '([.[] | select(.version_type=="release")] + .)[0].version_number') $MVURL"
curl -fsSL -o held/multiverse-core.jar "$MVURL" || { echo "could not download Multiverse-Core"; exit 1; }
echo "::endgroup::"

echo "eula=true" > eula.txt
cat > server.properties <<EOF2
online-mode=false
level-type=minecraft\:flat
spawn-protection=0
enable-rcon=true
rcon.port=25575
rcon.password=$PASS_RCON
EOF2

FAILS=0
PASSES=0
check() { if eval "$1"; then echo "PASS: $2"; PASSES=$((PASSES + 1)); else echo "::error::FAIL: $2"; FAILS=$((FAILS + 1)); fi; }
rcon() { python3 "$ROOT/.github/scripts/rcon.py" "$PASS_RCON" "$@" 2>&1 | sed 's/§.//g'; }

start() {
  LOG="$SERVER/console-$1.log"
  java -Xmx2G -jar paper.jar --nogui < /dev/null > "$LOG" 2>&1 &
  SERVER_PID=$!
  for i in $(seq 1 240); do
    grep -q 'Done (' "$LOG" && break
    if ! kill -0 "$SERVER_PID" 2>/dev/null; then echo "Server exited early"; tail -100 "$LOG"; exit 1; fi
    sleep 1
  done
  grep -q 'Done (' "$LOG" || { echo "Server did not start in time"; tail -100 "$LOG"; exit 1; }
  sleep 2
}
stop() {
  rcon "stop" > /dev/null
  for i in $(seq 1 60); do kill -0 "$SERVER_PID" 2>/dev/null || break; sleep 1; done
  kill -9 "$SERVER_PID" 2>/dev/null || true
  sleep 1
}
# Whether a block in a never-visited chunk is air: bedrock level of normal terrain, and 40 (stone in normal terrain).
void() { rcon "execute in minecraft:$1 run forceload add 4000 4000" > /dev/null; sleep 2
  A=$(rcon "execute in minecraft:$1 if block 4000 -64 4000 minecraft:air"); B=$(rcon "execute in minecraft:$1 if block 4000 40 4000 minecraft:air")
  rcon "execute in minecraft:$1 run forceload remove 4000 4000" > /dev/null
  echo "$1: $A / $B"; [[ "$A" == *"Test passed"* && "$B" == *"Test passed"* ]]; }

echo "::group::Start 1: without Multiverse"
start 1
rcon "minigames world create oldarena" | tee s1.txt
stop
echo "::endgroup::"
check "grep -q 'oldarena' plugins/PHUWMC/minigames/worlds.yml" "without Multiverse, /minigames world create makes a world PHUWMC loads itself"

echo "::group::Start 2: with Multiverse"
cp held/multiverse-core.jar plugins/
start 2
grep -n "Multiverse\|\[Minigames\]" "$LOG" | cut -c1-260 | head -60
rcon "mv list" | tee s2-list-before.txt
rcon "minigames world create mvarena" | tee s2-create.txt
sleep 2
rcon "mv create mvworld normal" | tee s2-mvcreate.txt
sleep 8
rcon "mv list" | tee s2-list.txt
echo "--- Multiverse worlds.yml"; cat plugins/Multiverse-Core/worlds.yml 2>/dev/null | head -150
void oldarena > s2-void-old.txt; echo "exit $?" >> s2-void-old.txt; cat s2-void-old.txt
void mvarena > s2-void-new.txt; echo "exit $?" >> s2-void-new.txt; cat s2-void-new.txt
rcon "minigames world" | tee s2-worlds.txt
grep -n "Multiverse\|\[Minigames\]\|ERROR\|Exception" "$LOG" | cut -c1-260 | tail -40
stop
echo "::endgroup::"
L2="$SERVER/console-2.log"
check "grep -q 'Enabling Multiverse-Core' $L2 && [ \$(grep -n 'Enabling Multiverse-Core' $L2 | head -1 | cut -d: -f1) -lt \$(grep -n 'Enabling PHUWMC' $L2 | head -1 | cut -d: -f1) ]" "Multiverse starts before PHUWMC (its worlds are loaded when PHUWMC looks for them)"
check "grep -q 'oldarena' s2-list.txt" "a PHUWMC arena world from before Multiverse is made known to Multiverse (mv list)"
check "grep -q 'mvarena' s2-list.txt" "/minigames world create with Multiverse installed: Multiverse knows the new world (mv list)"
check "grep -q 'exit 0' s2-void-old.txt && grep -q 'exit 0' s2-void-new.txt" "both arena worlds are empty worlds (a new chunk has no terrain)"
check "grep -q 'mvworld' s2-list.txt" "Multiverse's own /mv create still works next to PHUWMC"
check "! grep -q 'Exception' $L2" "no errors in the log with Multiverse (start 2)"

echo "::group::Start 3: everything again"
start 3
grep -n "Multiverse\|\[Minigames\]" "$LOG" | cut -c1-260 | head -60
rcon "mv list" | tee s3-list.txt
void oldarena > s3-void-old.txt; echo "exit $?" >> s3-void-old.txt; cat s3-void-old.txt
void mvarena > s3-void-new.txt; echo "exit $?" >> s3-void-new.txt; cat s3-void-new.txt
rcon "execute in minecraft:mvworld run forceload add 4000 4000" > /dev/null; sleep 3
rcon "execute in minecraft:mvworld if block 4000 -64 4000 minecraft:bedrock" | tee s3-mvworld.txt
rcon "minigames world" | tee s3-worlds.txt
echo "--- Multiverse worlds.yml"; cat plugins/Multiverse-Core/worlds.yml 2>/dev/null | head -150
grep -n "ERROR\|Exception\|WARN" "$LOG" | cut -c1-260 | tail -40
stop
echo "::endgroup::"
L3="$SERVER/console-3.log"
check "grep -q 'oldarena' s3-list.txt && grep -q 'mvarena' s3-list.txt" "after a restart Multiverse lists both arena worlds"
check "grep -q 'exit 0' s3-void-old.txt && grep -q 'exit 0' s3-void-new.txt" "after a restart both arena worlds are still empty worlds (a new chunk has no terrain)"
check "grep -q 'Test passed' s3-mvworld.txt" "Multiverse's own world still has normal terrain after a restart"
check "grep -q 'oldarena' s3-worlds.txt && grep -q 'mvarena' s3-worlds.txt" "PHUWMC still lists both as its minigames worlds"
check "! grep -q 'had been loaded without PHUWMC' $L3" "Multiverse did not load an arena world before PHUWMC (auto-load is off for them)"
check "! grep -q 'Exception' $L3" "no errors in the log with Multiverse (start 3)"

echo "::group::Start 4: with the vote plugins (azuvotifier, the maintained NuVotifier, and CustomVoting)"
# Whether they load on Paper 26.4.1 next to PHUWMC. Votifier listens on 8192 (the port Minehut forwards).
VJ=$(curl -fsSL -A "phuwmc/PHUWMC-ci" "https://api.modrinth.com/v2/project/YbRigZrU/version" || true)
VURL=$(echo "$VJ" | jq -r '[.[] | select(.loaders | index("paper") or index("bukkit") or index("spigot"))][0].files | (map(select(.primary)) + .)[0].url' 2>/dev/null || true)
echo "Votifier: $(echo "$VJ" | jq -r '[.[] | select(.loaders | index("paper") or index("bukkit") or index("spigot"))][0] | .version_number + " " + (.game_versions | last)' 2>/dev/null) $VURL"
HAVE_VOTIFIER=0; [ -n "$VURL" ] && [ "$VURL" != "null" ] && curl -fsSL -o plugins/votifier.jar "$VURL" && HAVE_VOTIFIER=1 || echo "could not download a Votifier"
HAVE_CV=0; curl -fsSL -A "phuwmc/PHUWMC-ci" -o plugins/CustomVoting.jar "https://api.spiget.org/v2/resources/28103/download" && unzip -tq plugins/CustomVoting.jar > /dev/null 2>&1 && HAVE_CV=1 || { rm -f plugins/CustomVoting.jar; echo "could not download CustomVoting (Spigot)"; }
ls -la plugins/*.jar
start 4
grep -n -i "votifier\|customvoting" "$LOG" | cut -c1-260 | head -40
rcon "plugins" | tee s4-plugins.txt
(ss -ltn 2>/dev/null || netstat -ltn 2>/dev/null) | grep ':8192' | tee s4-port.txt
rcon "vote" | tee s4-vote.txt
grep -n "ERROR\|Exception" "$LOG" | cut -c1-260 | head -30
stop
echo "::endgroup::"
L4="$SERVER/console-4.log"
if [ "$HAVE_VOTIFIER" = 1 ]; then
  check "grep -qi 'Enabling .*Votifier' $L4 && grep -qi 'votifier' s4-plugins.txt" "a Votifier (azuvotifier) loads on Paper 26.4.1 next to PHUWMC"
  check "[ -s s4-port.txt ]" "Votifier listens on port 8192"
else
  echo "::warning::Votifier could not be downloaded: not checked"
fi
if [ "$HAVE_CV" = 1 ]; then
  check "grep -qi 'Enabling CustomVoting' $L4 && grep -qi 'customvoting' s4-plugins.txt" "CustomVoting loads on Paper 26.4.1 next to PHUWMC"
else
  echo "::warning::CustomVoting could not be downloaded from Spigot: not checked"
fi
# Any exception is shown; only one that involves PHUWMC fails the check (Votifier and CustomVoting on a
# new Paper build are their own authors' business, and are reported as a warning).
if grep -q 'Exception' $L4; then
  echo "::group::Exceptions in start 4"; grep -n -B3 -A12 'Exception' $L4 | head -120; echo "::endgroup::"
  grep -B3 -A12 'Exception' $L4 | grep -qi 'phuwmc' || echo "::warning::A vote plugin logged an exception on this Paper build (not PHUWMC): see 'Exceptions in start 4'"
fi
check "! grep -B3 -A12 'Exception' $L4 | grep -qi 'phuwmc'" "no PHUWMC errors in the log with the vote plugins (start 4)"

echo "PASS $PASSES FAIL $FAILS"
[ "$FAILS" -eq 0 ]
