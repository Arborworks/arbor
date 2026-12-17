#!/usr/bin/env bash
# Runs a local, loopback-only 26.3 test server with the arbor agent and the example mod,
# waits for the proof lines, then stops the server it started (by PID) and prints them.
#
#   JAVA_HOME=<jdk 25>  MC_SERVER_JAR=<official server.jar>  scripts/run-test-server.sh
#
# Optional: ARBOR_SERVER_DIR (default /root/scratch/arbor-server), ARBOR_PORT (25591),
# ARBOR_ACCEPT_EULA=true writes eula=true (only if the owner has accepted the Minecraft EULA).
# ARBOR_JOIN_BOT=1 joins scripts/join_bot.py to test player_joined; this needs offline mode,
# so it sets online-mode=false (the server is bound to 127.0.0.1 only), creative mode (so one
# START_DESTROY_BLOCK breaks a block) and enforce-secure-profile=false (the bot's chat is unsigned).
# The bot then chats, runs /arbor and /hello, uses, breaks and places blocks, runs /mark and,
# after the console moves it to the Nether, /back. Then the server is stopped (the bot is offline
# by then) and started again on the same world: the bot is moved away, /back must still work from
# the saved data, and once the marked spot is blocked /back must refuse. The console runs `arbor`.
# Helpers (server folder, start/stop by PID, waits) are in scripts/test-server-lib.sh.
# The game jar is never copied into this repo, never modified on disk, never redistributed.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
DIR="${ARBOR_SERVER_DIR:-/root/scratch/arbor-server}"
PORT="${ARBOR_PORT:-25591}"
source scripts/test-server-lib.sh

arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
[ -f build/jars/arbor-agent.jar ] || ./gradlew -q jars

BOT_MODE=$([ "${ARBOR_JOIN_BOT:-}" = 1 ] && echo 1 || echo 0)
arbor_prepare_dir "$DIR" "$PORT" "$BOT_MODE"
PACK_PID=""
stop_pack() { if [ -n "$PACK_PID" ]; then kill "$PACK_PID" 2>/dev/null || true; PACK_PID=""; fi; }
if [ "${ARBOR_JOIN_BOT:-}" = 1 ]; then
  # A tiny test resource pack from a loopback HTTP server (stopped by PID), pushed to every joining client.
  PACK_PORT="${ARBOR_PACK_PORT:-$((PORT + 1000))}"
  arbor_port_free "$PACK_PORT" || { echo "pack port $PACK_PORT is in use; set ARBOR_PACK_PORT" >&2; exit 1; }
  PACK_SHA1=$(python3 -I scripts/test-resource-pack.py build "$DIR/test-pack.zip")
  python3 -I scripts/test-resource-pack.py serve "$DIR/test-pack.zip" "$PACK_PORT" > "$DIR/pack-server.log" 2>&1 &
  PACK_PID=$!
  printf 'resource-pack=http://127.0.0.1:%s/pack.zip\nresource-pack-sha1=%s\nresource-pack-id=00000000-0000-4000-8000-0000000a7b02\nrequire-resource-pack=false\n' \
    "$PACK_PORT" "$PACK_SHA1" >> "$DIR/server.properties"
fi
# This script owns the folder: every run starts on a fresh world and fresh mod data. A world or arbor-data left by an
# earlier (maybe failed) run made the next run fail at a random early step (e.g. "ArborBot has no mark" met a saved mark).
rm -rf "$DIR/world" "$DIR/arbor-data"
rm -f "$DIR"/mods/*.jar   # this script owns the folder: only the mods below
cp build/jars/hello-arbor.jar "$DIR/mods/"
# Data mods (D1): a folder of data, no code (examples/data-mod-hello). The folders are removed like the jars.
rm -rf "$DIR/mods/data-hello" "$DIR/mods/broken-data"
cp -r examples/data-mod-hello "$DIR/mods/data-hello"
# A player who joined before and is offline now, for the name -> id lookup proof (server.playerId).
printf '[{"name":"OldTimer","uuid":"00000000-0000-4000-8000-00000000a7b9","expiresOn":"2099-01-01 00:00:00 +0000"}]\n' > "$DIR/usercache.json"
# Proves the per-mod config file is read: the join greeting comes from here.
# protect-at-or-below-y=-62: the flat world's dirt; the bot may break the grass at -61, not the dirt under it.
# deny-place-at-or-above-y=-60: placing on top of the grass is refused, placing lower is allowed.
printf 'greeting=Hi there\nreport-every-seconds=30\nprotect-at-or-below-y=-62\ndeny-place-at-or-above-y=-60\ncancel-generic-damage-above=6\ndeny-use-item=minecraft:snowball\n' > "$DIR/config/hello-arbor.properties"
printf 'deny-interact-block=minecraft:oak_trapdoor\ndeny-container-title=Barrel\n' >> "$DIR/config/hello-arbor.properties"
printf 'protect-box=200,-62,200,215,-40,230\n' >> "$DIR/config/hello-arbor.properties"   # world protection (A8): explosions, pistons and fire may not touch this box   # server reach: this block may not be used
sed -i "/^pause-when-empty-seconds=/d" "$DIR/server.properties"; echo "pause-when-empty-seconds=-1" >> "$DIR/server.properties"   # an idle server pauses and would freeze the fire proof

# Robustness proof (ARBOR_TEST_MODS=1, set by check.sh): a provider and a consumer of its service, a mod that
# throws in onLoad, one that throws in a tick listener / command / task, one with a missing dependency and
# one that needs a newer Arbor, all loaded next to hello-arbor (sources: tests/mods/).
if [ "${ARBOR_TEST_MODS:-}" = 1 ]; then
  [ -f build/test-mods/svc-provider.jar ] || ./gradlew -q testMods
  cp build/test-mods/*.jar "$DIR/mods/"
  cp -r tests/data-mods/bad-recipe "$DIR/mods/bad-recipe"   # a data mod with recipes naming unknown ids: the server must still start
  cp -r tests/data-mods/broken-data "$DIR/mods/broken-data"   # a data mod with mistakes: skipped with file + JSON path
fi

export ARBOR_AGENT="$PWD/build/jars/arbor-agent.jar"
BOT="$PWD/scripts/join_bot.py"
REPO="$PWD"
cd "$DIR"
trap 'arbor_cleanup; stop_pack' EXIT

rm -rf arbor-data/hello-arbor/server.properties arbor-data/hello-arbor/starts.properties   # the start counter begins at 1 for this world
start_server console.log
wait_for "game version ${ARBOR_GAME_VERSION:-26.3} -> hook table server-${ARBOR_GAME_VERSION:-26.3}" 60
wait_for 'server started; hello from arbor' 240
wait_for 'server start #1 (from mod data)' 10
wait_for 'named data: last=1, 1 start(s) kept' 10
echo arbor >&3           # built-in command from the server console
if [ "${ARBOR_TEST_MODS:-}" = 1 ]; then
  wait_for 'arbor: 6 mod(s) loaded: bad-recipe, broken-listener, data-hello, hello-arbor, svc-provider, svc-consumer' 30
  expect '\[arbor/svc-consumer\] service says: Hello, consumer \(from svc-provider\)' console.log "the consumer calling the provider's service"
  expect '\[arbor/svc-consumer\] provider is Test Provider 1.2.0 by \[Arbor tests\]' console.log "the consumer reading the provider's metadata"
  expect 'loaded mod svc-provider 1.2.0 ' console.log "the provider loaded (with its version)"
  expect 'mod broken-load failed in onLoad: java.lang.IllegalStateException: deliberate failure in onLoad' console.log "the broken mod skipped with one line"
  expect 'mod missing-dep not loaded: missing dependency no-such-mod' console.log "the mod with a missing dependency skipped"
  expect 'mod needs-newer not loaded: needs Arbor 9.0.0 or newer, this is [0-9][0-9.]*' console.log "the mod needing a newer Arbor skipped"
  expect 'mod broken-data not loaded: broken-data/arbor-mod.json: \$\.items\.dud\.stand-in: required; \$\.items\.dud\.max-stack: must be a whole number from 1 to 99: 500; \$\.items\.dud\.stand-inn: unknown key; \$\.recipes\.nothing\.result: no item named "missing"' console.log "the broken data mod skipped with file and JSON paths"
  echo "proof: broken data mod skipped: $(grep -m1 'mod broken-data not loaded' console.log | sed 's/.*not loaded: //')"
  ! grep -q 'THIS MUST NOT RUN' console.log || { echo "a rejected mod ran" >&2; exit 1; }
  echo breakme >&3       # a command that throws: logged once, the console and the game carry on
  wait_for 'mod broken-listener failed in command /breakme: java.lang.IllegalStateException: deliberate failure in a command' 30
  wait_for 'mod broken-listener failed in server_tick: java.lang.IllegalStateException: deliberate failure in a tick listener' 30
  wait_for 'mod broken-listener failed in scheduled task: java.lang.IllegalStateException: deliberate failure in a scheduled task' 60
  echo "robustness: provider/consumer service call, broken and unloadable mods skipped, failures isolated"
else
  wait_for 'arbor: 2 mod(s) loaded: data-hello, hello-arbor' 30
fi
wait_for 'repeating task ran 3 times, cancelled' 30
if [ "${ARBOR_JOIN_BOT:-}" = 1 ]; then
  # In the background, so the console can target the bot while it is online; failures show up in the waits.
  # Long enough for every console step that names ArborBot (up to /dgem): at 30 it could leave before /dhello was sent.
  python3 -I "$BOT" "$PORT" ArborBot "$(bot_stay 50)" --act --place --mark --back --items --fetch-pack '--run=ruby' > bot.log 2>&1 &
  BOT_PID=$!
  wait_for 'Hi there, ArborBot (permission level 0, at minecraft:overworld' 30
  echo "give ArborBot minecraft:stone 4" >&3      # something to place
  wait_for 'ArborBot has no mark' 30
  wait_for 'mark of ArborBot set at minecraft:overworld' 30
  wait_for 'chat from ArborBot: hello from the test bot' 30
  wait_for '/hello run by ArborBot' 30
  wait_for 'ArborBot used block at' 30
  wait_for 'ArborBot broke block at' 30
  wait_for 'ArborBot broke block at -\?[0-9]*, -[0-9]*, -\?[0-9]* in minecraft:overworld, chunk minecraft:overworld -\?[0-9]*, -\?[0-9]*$' 30
  echo "proof: BlockEvent.dimension() and chunk() in the break log"
  wait_for '/hello run by ArborBot for Alex' 30
  wait_for 'kept block at .*-62.* ArborBot may not break it' 30
  wait_for 'dropped chat from ArborBot' 30
  # Server screens (U3b): a second bot says hello as an Arbor client (so ArborBot stays a vanilla-protocol bot), /hello-ui
  # opens a session for it, then forged events (unknown session, oversized, garbage, a flood) must be dropped with a log
  # line while the server carries on.
  python3 -I "$BOT" "$PORT" ForgeBot "$(bot_stay 12)" --forge-ui > forge.log 2>&1 || { cat forge.log >&2; exit 1; }
  wait_for 'ui-server: /hello-ui for ForgeBot: OPEN' 30
  wait_for 'ui-server: dropped from ForgeBot: event for unknown or closed screen 999999' 30
  expect 'bot: forged server-screen events sent' forge.log "the forged events sent"
  wait_for 'ui-server: dropped from ForgeBot' 30
  echo "proof: forged server-screen events dropped, the server carried on"
  # Dialog forms (Player.showDialog): /hello-dialog shows a form to a vanilla-protocol bot, which reads the game's own dialog
  # packet, sends forged answers (never issued token, bad button, bad values, wrong payload) that must be dropped, then the
  # real answer (accepted once) and the same answer again (dropped).
  python3 -I "$BOT" "$PORT" DialogBot "$(bot_stay 14)" --dialog --forge-dialog '--run=hello-dialog' \
    '--answer-dialog=0:name=Wren;loud=true;times=3;mood=happy' > dialog.log 2>&1 || { cat dialog.log >&2; exit 1; }
  expect 'bot: dialog title=Hello dialog .*inputs=name:[a-z:_]*text,loud:[a-z:_]*boolean,times:[a-z:_]*number_range,mood:[a-z:_]*single_option buttons=Say hello,Cancel' dialog.log "the dialog the game received"
  expect 'bot: replayed the dialog answer' dialog.log "the forged and replayed answers sent"
  wait_for 'dialog-demo: DialogBot pressed hello name=Wren loud=true times=3.0 mood=happy' 30
  sleep 1
  [ "$(grep -c 'dialog-demo: DialogBot pressed' "$LOG")" = 1 ] || { echo "the dialog answer was delivered more than once" >&2; exit 1; }
  [ "$(grep -c 'dialog: dropped an answer' "$LOG")" = 7 ] || { echo "expected 7 dropped dialog answers" >&2; grep 'dialog: dropped' "$LOG" >&2; exit 1; }
  grep -q 'dialog: dropped an answer (unknown or expired dialog)' "$LOG" || { echo "the replay was not dropped as unknown" >&2; exit 1; }
  echo "proof: a vanilla client answered a dialog once; 7 forged or repeated answers were dropped: $(grep 'dialog: dropped' "$LOG" | sed 's/^.*(\(.*\)).*$/\1/' | tr '\n' ';')"
  wait_for "$ARBOR_AFTER_JOIN_RE" 30   # not '(online: 1)': see test-server-lib.sh
  echo "poke ArborBot 3" >&3   # operator-only command from the console (permission level 4)
  wait_for '/poke run by Server: poked ArborBot 3 time(s) (sender is not a player, level 4: true)' 30
  # Food (A6): the game's own codecs took the pie's components; the saved form shows them as vanilla data.
  echo "pie ArborBot" >&3
  wait_for 'gave 1 x hello-arbor:pie (stand-in minecraft:paper) to ArborBot' 30
  echo "data get entity ArborBot Inventory" >&3
  wait_for 'ArborBot has the following entity data: .*hello-arbor:pie' 30
  grep -E 'ArborBot has the following entity data: .*hello-arbor:pie' console.log | tail -1 > pie.line
  expect '"?minecraft:food"?: \{[^}]*nutrition: 6' pie.line "the pie's food component"
  expect '"?minecraft:consumable"?: \{.*consume_seconds: 2\.0f' pie.line "the pie's 2-second consumable"
expect 'duration: 600, [^}]*id: "?minecraft:speed' pie.line "the pie's 30-second Speed effect"
  expect '"?minecraft:use_remainder"?: \{[^}]*minecraft:bowl' pie.line "the pie's use remainder"
  expect '"?minecraft:profile"?: \{.*textures' pie.line "the pie's profile texture"
  expect '"?minecraft:item_model"?: "minecraft:player_head"' pie.line "the pie's head model"
  echo "proof: the pie's food, consumable, use_remainder and profile components are vanilla data"
  # Recipes (A7): the mod's data pack is enabled, its recipes decoded (a bad component would drop the recipe),
  # and Player.awardRecipes taught the pie recipe on /pie.
  expect 'recipes of hello-arbor: 3 in data pack arbor/hello-arbor' console.log "the recipe data pack"
  wait_for 'ArborBot learned 1 pie recipe' 30
  echo "datapack list enabled" >&3
  wait_for 'data pack.* enabled: .*arbor/hello-arbor' 30
  echo "recipe give ArborBot hello-arbor:ruby_from_emerald" >&3
  wait_for 'Unlocked 1 recipe' 30
  echo "recipe give ArborBot hello-arbor:quick_bread" >&3
  for _ in $(seq 1 30); do [ "$(grep -c 'Unlocked 1 recipe' console.log)" -ge 2 ] && break; sleep 1; done
  [ "$(grep -c 'Unlocked 1 recipe' console.log)" -ge 2 ] || { echo "the bread recipe was not given" >&2; exit 1; }
  ! grep -E "Couldn't (parse|load).*hello-arbor|Parsing error.*hello-arbor" console.log || { echo "a recipe failed to load" >&2; exit 1; }
  # A crafter makes the ruby from the recipe (emerald + redstone): the crafted stack must carry the virtual item's
  # components, exactly as /ruby gives them.
  echo "forceload add 0 0" >&3
  echo "setblock 0 100 0 minecraft:crafter[orientation=up_north]" >&3
  # The crafter faces up into a chest, so the crafted stack lands in a container the test can read, instead of a
  # dropped item entity that can fall or drift out of range on a loaded machine.
  echo "setblock 0 101 0 minecraft:chest" >&3
  echo "item replace block 0 100 0 container.0 with minecraft:emerald" >&3
  echo "item replace block 0 100 0 container.1 with minecraft:redstone" >&3
  # The crafter fires on a rising edge, and a freshly force-loaded chunk can miss the first pulse, so re-pulse and
  # ask again until the crafted ruby shows up in the chest.
  for _ in $(seq 1 15); do
    echo "setblock 0 99 0 minecraft:air" >&3
    sleep 1
    echo "setblock 0 99 0 minecraft:redstone_block" >&3
    sleep 2
    echo "data get block 0 101 0 Items" >&3
    sleep 1
    grep -qE 'has the following block data: .*hello-arbor:ruby' console.log && break
  done
  wait_for 'has the following block data: .*hello-arbor:ruby' 10
  grep -E 'has the following block data: .*hello-arbor:ruby' console.log | tail -1 > crafted.line
  expect 'id: "minecraft:emerald"' crafted.line "the crafted ruby's stand-in"
  expect '"minecraft:item_name": "Ruby"' crafted.line "the crafted ruby's name"
  expect '"minecraft:lore": \["Made by hello-arbor.", "A virtual item."\]' crafted.line "the crafted ruby's lore"
  expect '"minecraft:max_stack_size": 16' crafted.line "the crafted ruby's max stack size"
  echo "setblock 0 101 0 minecraft:air" >&3
  echo "proof: 3 recipes in data pack arbor/hello-arbor, decoded by the game and given to ArborBot; a crafter made a ruby with its components"
  # Data mod (D1, examples/data-mod-hello): its join rule, commands, item, recipe and dirt rule, all from JSON.
  wait_for 'rule welcome (player-join) fired for ArborBot' 30
  wait_for 'rule keep-dirt (block-break) fired for ArborBot, cancelled' 30
  echo "execute as ArborBot run dhello" >&3
  wait_for 'command /dhello run by ArborBot' 30
  echo "execute as ArborBot run dgem" >&3
  wait_for 'gave 1 x data-hello:gem (stand-in minecraft:amethyst_shard) to ArborBot' 30
  echo "data get entity ArborBot Inventory" >&3
  wait_for 'ArborBot has the following entity data: .*data-hello:gem' 30
  grep -E 'ArborBot has the following entity data: .*data-hello:gem' console.log | tail -1 > gem.line
  expect '"minecraft:item_name": "Data Gem"' gem.line "the data item's name"
  expect '"minecraft:lore": \["Made by data-hello.", "No code, only data."\]' gem.line "the data item's lore"
  expect '"minecraft:item_model": "minecraft:diamond"' gem.line "the data item's model"
  expect '"minecraft:max_stack_size": 16' gem.line "the data item's max stack size"
  expect 'recipes of data-hello: 2 in data pack arbor/data-hello' console.log "the data mod's recipe pack"
  echo "setblock 4 100 0 minecraft:crafter[orientation=up_north]" >&3
  echo "item replace block 4 100 0 container.0 with minecraft:amethyst_block" >&3
  echo "setblock 4 101 0 minecraft:chest" >&3
  echo "item replace block 4 100 0 container.1 with minecraft:gold_ingot" >&3
  # Same chest and re-pulse-and-ask loop as the ruby crafter above: one pulse can miss a freshly placed crafter.
  for _ in $(seq 1 10); do
    echo "setblock 4 99 0 minecraft:air" >&3
    sleep 1
    echo "setblock 4 99 0 minecraft:redstone_block" >&3
    sleep 2
    echo "data get block 4 101 0 Items" >&3
    sleep 1
    grep -qE 'has the following block data: .*data-hello:gem' console.log && break
  done
  wait_for 'has the following block data: .*data-hello:gem' 10
  grep -E 'has the following block data: .*data-hello:gem' console.log | tail -1 > crafted-gem.line
  expect '"minecraft:item_name": "Data Gem"' crafted-gem.line "the crafted data gem's name"
  echo "setblock 4 101 0 minecraft:air" >&3
  # Recipes naming ids the game does not know (0.8.0 bug: in 26.3 recipes load as a registry, so one unknown ingredient
  # stopped the whole server). The server above started; each bad recipe is named, the good one is in the pack and crafts.
  expect 'recipe bad-recipe:typo of mod bad-recipe left out: ingredient minecraft:whaet is not a game item' console.log "the typo recipe named"
  expect 'recipe bad-recipe:typo_shaped of mod bad-recipe left out: ingredient minecraft:whaet is not a game item' console.log "the shaped typo recipe named"
  expect 'recipe bad-recipe:bad_effect of mod bad-recipe left out: effect minecraft:no_such_effect is not a game effect' console.log "the unknown effect recipe named"
  expect 'recipes of bad-recipe: 1 in data pack arbor/bad-recipe' console.log "only the good recipe kept"
  ! grep -E "Failed to parse bad-recipe|Failed to load datapacks" console.log || { echo "a bad recipe stopped the data pack load" >&2; exit 1; }
  echo "setblock 6 100 0 minecraft:crafter[orientation=up_north]" >&3
  echo "item replace block 6 100 0 container.0 with minecraft:coal_block" >&3
  echo "setblock 6 101 0 minecraft:chest" >&3
  for _ in $(seq 1 10); do
    echo "setblock 6 99 0 minecraft:air" >&3
    sleep 1
    echo "setblock 6 99 0 minecraft:redstone_block" >&3
    sleep 2
    echo "data get block 6 101 0 Items" >&3
    sleep 1
    grep -qE 'has the following block data: .*minecraft:diamond' console.log && break
  done
  wait_for 'has the following block data: .*minecraft:diamond' 10
  echo "setblock 6 101 0 minecraft:air" >&3
  echo "proof: mod bad-recipe: server started with 3 bad recipes, each named in the log, the good one crafted a diamond in a crafter"
  echo "proof: data mod data-hello: /dhello and /dgem ran, the join and dirt rules fired, the gem has its components, a crafter made it from the shapeless recipe"
  wait_for 'ArborBot places a block at -\?[0-9]*, -61, ' 30
  wait_for 'kept ArborBot from placing a block at -\?[0-9]*, -60, .*(y >= -60)' 30
  # Back from another dimension: move the bot to the Nether; the bot then runs /back.
  echo "execute in minecraft:the_nether run tp ArborBot 8 100 8" >&3
  wait_for 'took ArborBot back from minecraft:the_nether .* to minecraft:overworld .*; now at minecraft:overworld' 30
  wait_for 'ArborBot left' 60      # the bot leaves on its own: offline when the server stops
  wait "$BOT_PID" || true
  cat bot.log
  # Virtual items (design A0): the bot ran /ruby; a vanilla client got a plain emerald with the components.
  expect 'resource pack push: url=http://127.0.0.1:[0-9]+/pack.zip sha1=[0-9a-f]{40} required=False' bot.log "the resource pack push"
  expect 'resource pack fetched: [0-9]+ bytes, sha1 [0-9a-f]{40} \(matches\)' bot.log "the pack download matching its sha1"
  expect 'gave 1 x hello-arbor:ruby \(stand-in minecraft:emerald\) to ArborBot' console.log "the server giving the ruby"
  grep -E 'set: 1x minecraft:emerald' bot.log > ruby.line || { echo "missing: the ruby stack on the client" >&2; exit 1; }
  expect "custom_data=\{'arbor_id': 'hello-arbor:ruby'\}" ruby.line "arbor_id in custom_data"
  expect "item_name='Ruby'" ruby.line "the item name"
  expect 'item_model=hello-arbor:ruby' ruby.line "the item model"
  expect 'max_stack_size=16' ruby.line "the max stack size"
  ! grep -q 'Missing translations' console.log || { echo "the game reported missing translations with the mod loaded" >&2; exit 1; }
  expect "lore=\['Made by hello-arbor.', 'A virtual item.'\]" ruby.line "the lore"
  echo "proof: client received: $(head -1 ruby.line)"
  expect 'got reply: .*arbor: [0-9]+ mod\(s\) loaded' bot.log "the /arbor reply"
  expect 'got reply: .*Hi there, Alex' bot.log "the /hello Alex reply"
  expect 'got reply: .*Welcome, ArborBot! \(data-hello\)' bot.log "the data mod's join message"
  expect 'got reply: .*Hello from a data mod, ArborBot' bot.log "the data mod's /dhello reply"
  expect 'got reply: .*Here is your gem, ArborBot' bot.log "the data mod's /dgem reply"
  expect 'got reply: .*The data-hello rule keeps this dirt' bot.log "the data mod's dirt rule message"
  expect 'got reply: .*Nothing marked yet' bot.log "the no-mark reply"
  expect 'got reply: .*This server runs arbor' bot.log "the scheduled chat message"
  expect 'got reply: .*arbor action bar for ArborBot' bot.log "the action bar"
  expect 'got title: .*arbor' bot.log "the title"
  expect 'got subtitle: .*hello ArborBot' bot.log "the subtitle"
  expect 'respawn packet' bot.log "the dimension change"
  expect 'back at the saved spot' bot.log "the bot coming back"
  ! grep -q 'ArborBot runs Arbor' "$LOG" || { echo "the vanilla-protocol bot was taken for an Arbor client" >&2; exit 1; }
  ! grep -q 'permission check unavailable' "$LOG" || { echo "permission check failed on the real server" >&2; exit 1; }
  ! grep -q '/poke run by ArborBot' "$LOG" || { echo "non-operator could run /poke" >&2; exit 1; }
  ! grep -q 'forbidden' <(grep '<ArborBot>' "$LOG") || { echo "cancelled chat was broadcast" >&2; exit 1; }
  expect 'block update at -?[0-9]+, -62, -?[0-9]+ -> state [1-9]' bot.log "a block resync for the kept block"
  expect 'block update at -?[0-9]+, -60, -?[0-9]+ -> state 0$' bot.log "an air resync for the refused placement"
fi
wait_for 'tick 600' 120
stop_server 'server stopping after'
grep -E 'arbor' console.log

if [ "${ARBOR_JOIN_BOT:-}" = 1 ]; then
  # Restart on the same world: mod data must still be there.
  start_server console2.log
  wait_for 'server started; hello from arbor' 240
  wait_for 'server start #2 (from mod data)' 10
  # the bot's /mark in the first run left player data: the mod knows at least that player
  wait_for 'named data: last=2, 2 start(s) kept, [1-9][0-9]* known player(s)' 10
  python3 -I "$BOT" "$PORT" ArborBot "$(bot_stay 20)" --back --items > bot2.log 2>&1 &
  BOT_PID=$!
  wait_for 'Hi there, ArborBot' 30
  sleep 2
  echo "tp ArborBot ~20 ~ ~" >&3          # away from the mark; the bot then runs /back
  wait_for 'took ArborBot back from minecraft:overworld' 30
  # Block the marked spot where the bot now stands; /back must refuse and change nothing.
  echo "execute at ArborBot run setblock ~ ~ ~ minecraft:stone" >&3
  wait_for 'mark of ArborBot is blocked (minecraft:stone)' 30
  wait "$BOT_PID" || true
  cat bot2.log
  expect 'got reply: .*is blocked' bot2.log "the blocked-mark reply"
  expect 'container 0 slot [0-9]+: 1x minecraft:emerald .*hello-arbor:ruby' bot2.log "the saved ruby back in the inventory after a restart"
  stop_server 'server stopping after'
  grep -E 'arbor' console2.log | grep -v hooked

  # Mod removal (design section 5): the same world on the plain game, no agent, no mods. The ruby must
  # still load as an ordinary emerald with its vanilla components, and the game must say nothing odd.
  start_server_vanilla console3.log
  wait_for 'Done (' 240
  python3 -I "$BOT" "$PORT" ArborBot "$(bot_stay 12)" --items > bot3.log 2>&1 &
  BOT_PID=$!
  wait_for 'ArborBot joined the game' 30
  sleep 4
  echo "data get entity ArborBot Inventory" >&3
  wait_for 'ArborBot has the following entity data' 30
  wait "$BOT_PID" || true
  cat bot3.log
  expect 'container 0 slot [0-9]+: 1x minecraft:emerald .*hello-arbor:ruby' bot3.log "the ruby on the plain game"
  expect 'minecraft:custom_data.*arbor_id.*hello-arbor:ruby' console3.log "arbor_id in the saved player data (vanilla NBT)"
  ! grep -q '\[arbor' console3.log || { echo "the plain game ran the agent (an [arbor line)" >&2; exit 1; }
  # Offline DNS makes the game's Minecraft Services Discovery warn ("Failed to connect", UnknownHostException
  # for discovery.minecraftservices.com, "Services are unavailable"); that is the network, not the world, so skip it.
  # Removing Arbor drops its recipe pack: vanilla warns "Missing data pack arbor/<mod>" once and logs
  # "Tried to load unrecognized recipe: ... removed now." for each mod recipe a player knew, then drops them.
  # Both are expected one-time cleanup; anything else still fails.
  expect 'Missing data pack arbor/hello-arbor' console3.log "the plain game noticed the recipe pack is gone"
  expect 'unrecognized recipe: .*hello-arbor:ruby_from_emerald\] removed now' console3.log "the plain game dropped the known mod recipes"
  ! grep -vE 'Minecraft Services Discovery|minecraftservices\.com|MinecraftClientException: Services are unavailable' console3.log \
    | grep -vE 'Missing data pack arbor/|Tried to load unrecognized recipe: ResourceKey\[minecraft:recipe / [a-z0-9_.-]+:[a-z0-9_./-]+\] removed now\.' \
    | grep -E 'ERROR|Exception|Failed to|Missing' || { echo "the plain game logged errors" >&2; exit 1; }
  stop_server
  echo "proof: mod removed, plain game loaded the world: ruby is an ordinary emerald with vanilla components"
fi
if [ "${ARBOR_JOIN_BOT:-}" = 1 ]; then
  # Fourth run, same world (after the plain-game run; it clears the inventory, so it comes last): damage, death, respawn, item use, entity events and item access. The bot only
  # joins (--events); the console drives it with `tellraw ArborBot "arbor-cue <name>"` system messages.
  start_server console4.log
  wait_for 'server started; hello from arbor' 240
  python3 -I "$BOT" "$PORT" ArborBot "$(bot_stay 150)" --events > bot4.log 2>&1 &
  BOT_PID=$!
  wait_for 'Hi there, ArborBot' 30
  sleep 2
  # Like wait_for, the bot waits are scaled by ARBOR_WAIT_SCALE (default 3): a bot step is slow on a busy machine.
  wait_bot() { for _ in $(seq 1 $(( $2 * ${ARBOR_WAIT_SCALE:-3} ))); do grep -q -- "$1" bot4.log && return 0; sleep 1; done; echo "timed out waiting for the bot: $1" >&2; tail -5 bot4.log >&2; exit 1; }
  cue() { echo "tellraw ArborBot \"arbor-cue $1\"" >&3; }
  health() { echo "data get entity ArborBot Health" >&3; }
  # Damage: survival, no natural regeneration so health stays as the hits left it.
  echo "gamerule natural_health_regeneration false" >&3
  wait_for 'natural_health_regeneration.* false' 60
  echo "gamerule spawn_monsters false" >&3
  echo "gamerule spawn_mobs false" >&3            # flat worlds also spawn slimes; a slime killed the bot once
  # Killing a big slime splits it into smaller ones, which then attack the survival bot; on peaceful the game
  # removes every hostile mob each tick, the split ones included. /damage still hurts, and with natural
  # regeneration off peaceful does not heal. The later steps only summon pigs.
  echo "difficulty peaceful" >&3
  echo "kill @e[type=!minecraft:player]" >&3
  echo "gamemode survival ArborBot" >&3
  sleep 1
  echo "damage ArborBot 4" >&3
  wait_for 'allowed 4.0 minecraft:generic damage to ArborBot' 60
  sleep 2
  health
  wait_for 'ArborBot has the following entity data: 16.0f' 60
  echo "damage ArborBot 8" >&3
  wait_for 'cancelled 8.0 minecraft:generic damage to ArborBot (minecraft:player ' 60
  sleep 2
  health
  for _ in $(seq 1 $((60 * ${ARBOR_WAIT_SCALE:-3}))); do [ "$(grep -c 'ArborBot has the following entity data: 16.0f' "$LOG")" = 2 ] && break; sleep 1; done
  [ "$(grep -c 'ArborBot has the following entity data: 16.0f' "$LOG")" = 2 ] || { echo "health changed after the cancelled damage" >&2; grep -E 'entity data: [0-9.]+f|damage to ArborBot|ArborBot (was|died|fell)' "$LOG" | tail -12 >&2; exit 1; }
  echo "proof: health is still 16.0 after the cancelled 8.0 damage"
  # Death and respawn
  # The bot's own inventory is emptied first: its berry pie (from the "pie" step) would drop as a pie item entity
  # too, and the game merges equal item entities, so the 2 added pies could be seen as one stack of 3.
  echo "clear ArborBot" >&3
  sleep 1
  echo "kill ArborBot" >&3
  wait_for 'ArborBot died: .*(minecraft:generic_kill), killer none' 60
  # The drop is spawned on the death tick, but a loaded machine can be slow to run the next command: ask again
  # for a few seconds; the first answer that finds the item entity of 2 pies says arbor-drop-proof.
  drops_seen=0
  for _ in $(seq 1 10); do
    echo 'execute if entity @e[type=minecraft:item,nbt={Item:{id:"minecraft:paper",count:2}}] run say arbor-drop-proof' >&3
    sleep 1
    if grep -q 'arbor-drop-proof' "$LOG"; then drops_seen=1; break; fi
  done
  [ "$drops_seen" = 1 ] || { echo "no item entity of 2 paper (the pies) after the death" >&2; tail -20 "$LOG" >&2; exit 1; }
  echo "proof: PlayerDeath.addDrop dropped 2 berry pies as an item entity at the death"
  cue respawn
  wait_for 'ArborBot respawned at minecraft:overworld' 60
  # PlayerDeath.killer: the damage source's causing entity is a player (here the bot itself)
  echo "damage ArborBot 100 minecraft:player_attack by ArborBot" >&3
  wait_for 'damage to ArborBot by attacker minecraft:player [0-9a-f-]*, direct minecraft:player [0-9a-f-]*$' 60
  echo "proof: DamageEvent.attacker() and directAttacker() are the player for a player_attack hit"
  wait_for 'ArborBot died: .*(minecraft:player_attack), killer ArborBot' 60
  echo "proof: PlayerDeath.killer is empty for /kill and the player for a player's damage"
  sleep 1
  cue respawn
  for _ in $(seq 1 $((60 * ${ARBOR_WAIT_SCALE:-3}))); do [ "$(grep -c 'ArborBot respawned at minecraft:overworld' "$LOG")" = 2 ] && break; sleep 1; done
  [ "$(grep -c 'ArborBot respawned at minecraft:overworld' "$LOG")" = 2 ] || { echo "no second respawn" >&2; exit 1; }
  expect 'bot: sent respawn request' bot4.log "the respawn request"
  # Item use, allowed and refused
  # Slimes that spawned before the rules took hold, and the items the bot dropped when it died: it respawns on
  # them, so it could pick a ruby back up into its hand while a later step expects the hand to hold what it gave.
  echo "kill @e[type=!minecraft:player]" >&3
  echo "clear ArborBot" >&3
  echo "give ArborBot minecraft:stone 1" >&3
  sleep 1
  cue use
  wait_for 'ArborBot uses minecraft:stone x1 (MAIN_HAND), arbor id none' 60
  echo "clear ArborBot" >&3
  echo "give ArborBot minecraft:snowball 1" >&3
  sleep 1
  cue use
  wait_for 'refused ArborBot using minecraft:snowball x1 (MAIN_HAND)' 60
  sleep 1
  echo "arborhand ArborBot" >&3
  wait_for 'hand of ArborBot: ItemView\[id=minecraft:snowball, count=1, ' 60
  # Item access: give, take, hand, arbor_id
  echo "clear ArborBot" >&3
  echo "arborgive ArborBot 3 minecraft:diamond" >&3
  wait_for 'gave ArborBot 3 minecraft:diamond' 60
  echo "arborhand ArborBot" >&3
  wait_for 'hand of ArborBot: ItemView\[id=minecraft:diamond, count=3, arborId=Optional.empty, slot=-1\]' 60
  echo "arbortake ArborBot 2 minecraft:diamond" >&3
  wait_for 'took 2 of minecraft:diamond from ArborBot' 60
  echo "arbortake ArborBot 5 minecraft:diamond" >&3
  wait_for 'took 1 of minecraft:diamond from ArborBot' 60
  echo "arborgive ArborBot 1 minecraft:no_such_item" >&3
  wait_for 'could not give: unknown item id: minecraft:no_such_item' 60
  echo "arborhand ArborBot" >&3
  wait_for 'hand of ArborBot: ItemView\[id=minecraft:air, count=0, ' 60
  echo 'give ArborBot minecraft:stick[custom_data={arbor_id:"demo:wand"}] 1' >&3
  sleep 1
  echo "arborhand ArborBot" >&3
  wait_for 'hand of ArborBot: ItemView\[id=minecraft:stick, count=1, arborId=Optional\[demo:wand\], slot=-1\]' 60
  cue use
  wait_for 'ArborBot uses minecraft:stick x1 (MAIN_HAND), arbor id demo:wand' 60
  # Arbor-id items: take/count by arbor_id never touch plain stand-ins; shrinkHeld; offline name lookup
  echo "arbortakeid ArborBot 1 demo:wand" >&3
  wait_for 'took 1 of arbor id demo:wand' 60
  echo "arborhand ArborBot" >&3
  wait_for 'hand of ArborBot: ItemView\[id=minecraft:air, count=0, ' 60
  echo "clear ArborBot" >&3
  echo 'give ArborBot minecraft:gold_nugget[custom_data={arbor_id:"demo:coin"}] 3' >&3
  echo "give ArborBot minecraft:gold_nugget 5" >&3
  sleep 1
  echo "arborcountid ArborBot demo:coin" >&3
  wait_for 'counted 3 of arbor id demo:coin' 60
  echo "arbortakeid ArborBot 10 demo:coin" >&3
  wait_for 'took 3 of arbor id demo:coin' 60
  echo "arbortakeid ArborBot 10 demo:coin" >&3
  wait_for 'took 0 of arbor id demo:coin' 60
  echo "arbortake ArborBot 99 minecraft:gold_nugget" >&3
  wait_for 'took 5 of minecraft:gold_nugget from ArborBot' 60
  echo "proof: takeArbor took only the 3 virtual coins; the 5 plain nuggets stayed for take"
  echo "give ArborBot minecraft:stone 4" >&3
  sleep 1
  echo "arborshrink ArborBot 3" >&3
  wait_for 'shrank held by 3' 60
  echo "arborhand ArborBot" >&3
  wait_for 'hand of ArborBot: ItemView\[id=minecraft:stone, count=1, ' 60
  # Player.inventory / shrinkSlot / dropItem, ItemHandle.matches
  echo "clear ArborBot" >&3
  echo 'give ArborBot minecraft:gold_nugget[custom_data={arbor_id:"demo:coin"}] 3' >&3
  echo "pie ArborBot" >&3
  echo "give ArborBot minecraft:stone 5" >&3
  sleep 1
  echo "arborinv ArborBot" >&3
  wait_for 'inventory done: 3 stack(s)' 60
  expect 'inventory slot [0-9]*: minecraft:gold_nugget x3 arbor demo:coin pie false' "$LOG" "inventory: the virtual coin stack with its arbor id"
  expect 'inventory slot [0-9]*: minecraft:paper x1 arbor hello-arbor:pie pie true' "$LOG" "inventory: ItemHandle.matches true for the pie"
  SLOT=$(grep -o 'inventory slot [0-9]*: minecraft:stone x5' "$LOG" | tail -1 | sed 's/inventory slot \([0-9]*\):.*/\1/')
  echo "arborshrinkslot ArborBot $SLOT 2" >&3
  wait_for 'shrank slot by 2' 60
  echo "arborshrinkslot ArborBot $SLOT 99" >&3
  wait_for 'shrank slot by 3' 60
  echo "arborshrinkslot ArborBot $SLOT 1" >&3
  wait_for 'shrank slot by 0' 60
  echo "arborshrinkslot ArborBot 40 1" >&3
  wait_for 'shrinkSlot refused: slot must be 0-35: 40' 60
  echo "proof: shrinkSlot removed 2 then the last 3 from one slot, 0 from an empty one, refused slot 40"
  echo "kill @e[type=minecraft:item]" >&3
  echo "arbordrop ArborBot 70" >&3
  wait_for 'dropped pies at ArborBot' 60
  PASSED=$(grep -c 'Test passed' "$LOG" || true)
  echo 'execute if entity @e[type=minecraft:item,nbt={Item:{id:"minecraft:paper",count:64}}]' >&3
  echo 'execute if entity @e[type=minecraft:item,nbt={Item:{id:"minecraft:paper",count:6}}]' >&3
  for _ in $(seq 1 $((60 * ${ARBOR_WAIT_SCALE:-3}))); do [ "$(grep -c 'Test passed' "$LOG" || true)" -ge $((PASSED + 2)) ] && break; sleep 1; done
  [ "$(grep -c 'Test passed' "$LOG" || true)" -ge $((PASSED + 2)) ] || { echo "dropItem did not make a 64 and a 6 stack" >&2; exit 1; }
  echo "proof: Player.dropItem dropped 70 pies as item entities of 64 and 6"
  echo "clear ArborBot" >&3
  echo "kill @e[type=minecraft:item]" >&3
  # ModConfig.reload and /arbor reload
  echo "arborconfig" >&3
  wait_for 'config now: report-every-seconds=30' 60
  sed -i 's/^report-every-seconds=30/report-every-seconds=45/' "$DIR/config/hello-arbor.properties"
  echo "arbor reload hello-arbor" >&3
  wait_for 'config reloaded: report-every-seconds=45 greeting=Hi there' 60
  wait_for 'reloaded config/hello-arbor.properties for hello-arbor' 60
  echo "arborconfig" >&3
  wait_for 'config now: report-every-seconds=45' 60
  echo "arbor reload no-such-mod" >&3
  wait_for "Unknown mod 'no-such-mod', expected one of" 60
  echo "proof: /arbor reload re-read the config file, onReload fired, getInt returns the new value"
  echo "arborknown arborbot" >&3
  wait_for 'known player arborbot: Optional\[[0-9a-f-]*\]' 60
  echo "arborknown OLDTIMER" >&3
  wait_for 'known player OLDTIMER: Optional\[00000000-0000-4000-8000-00000000a7b9\]' 60
  echo "arborknown NobodyHere" >&3
  wait_for 'known player NobodyHere: Optional.empty' 60
  echo "proof: playerId finds an online player and an offline cached one, case-insensitively, and none for a stranger"
  # EntityHandle: one command drives spawn, name, tags, teleport, uuid lookup, entitiesNear, persistent, AI, invulnerable
  echo "arborentity ArborBot" >&3
  wait_for 'entity test: spawned minecraft:pig alive true at .* in minecraft:overworld' 60
  wait_for 'entity test: name Rosie visible true' 60
  wait_for 'entity test: tag added true again false has true tags \[arbor_pet\] removed true has false' 60
  wait_for 'entity test: teleport true now ' 60
  wait_for 'entity test: lookup by uuid true same true unknown false' 60
  wait_for 'entity test: near far 1 near origin 0' 60
  wait_for 'entity test: persistent before false set true now true cleared true now false' 60
  wait_for 'entity test: ai before true set true now false' 60
  wait_for 'entity test: invulnerable before false' 60
  wait_for 'entity test: invulnerable now true' 60
  wait_for 'entity test: player handle persistent false ai false' 60
  wait_for 'entity test: name cleared true visible false' 60
  wait_for 'entity test: spawn unknown type false' 60
  echo "proof: EntityHandle spawn, custom name, tags, teleport, lookup by uuid, entitiesNear, persistent, AI and invulnerable on a real entity"
  echo "clear ArborBot" >&3
  # Entities: interact, then a pig killed by the bot's damage source. The bot may still be high up from the earlier
  # steps (the Nether trip, y 100): a pig summoned in the air died of the fall before the bot interacted. Stand the
  # bot on the flat world's grass (y -60) first, then summon.
  echo "execute as ArborBot run tp @s ~ -60 ~" >&3
  sleep 3
  echo "execute at ArborBot run summon minecraft:pig ~1 ~ ~ {Tags:[\"arbortest\"]}" >&3
  wait_bot 'bot: entity [0-9]* added (pig)' 60
  sleep 1
  cue interact
  wait_for 'ArborBot interacts with minecraft:pig ' 60
  echo "damage @e[tag=arbortest,limit=1] 100 minecraft:player_attack by ArborBot" >&3
  wait_for 'entity died: minecraft:pig .*killer ArborBot, minecraft:player_attack' 60
  # Cancellable entity interaction: the bot right-clicks a pig holding a name tag. The mod refuses the pig
  # tagged arbor_hands_off (it stays unnamed) and allows the other (the game names it).
  echo "item replace entity ArborBot weapon.mainhand with minecraft:name_tag[custom_name=Fido]" >&3
  for who in arbor_hands_off arbor_free; do
    pigs=$(grep -c 'added (pig)' bot4.log || true)
    echo "execute at ArborBot run summon minecraft:pig ~1 ~ ~ {Tags:[\"$who\"]}" >&3
    for _ in $(seq 1 $((60 * ${ARBOR_WAIT_SCALE:-3}))); do [ "$(grep -c 'added (pig)' bot4.log || true)" -gt "$pigs" ] && break; sleep 1; done
    sleep 1
    cue interact
  done
  wait_for 'refused ArborBot interacting with minecraft:pig .* with minecraft:name_tag [(]MAIN_HAND[)]' 60
  wait_for 'allowed ArborBot interacting with minecraft:pig .* with minecraft:name_tag [(]MAIN_HAND[)]' 60
  sleep 1
  echo "execute unless entity @e[tag=arbor_hands_off,name=Fido] run say ENTITY_REFUSED_UNNAMED" >&3
  echo "execute if entity @e[tag=arbor_free,name=Fido] run say ENTITY_ALLOWED_NAMED" >&3
  wait_for 'ENTITY_REFUSED_UNNAMED' 60
  wait_for 'ENTITY_ALLOWED_NAMED' 60
  echo "proof: a cancelled entity interaction left the pig unnamed, the allowed one named it (onBeforeEntityInteract)"
  echo "kill @e[tag=arbor_hands_off]" >&3
  echo "kill @e[tag=arbor_free]" >&3
  echo "clear ArborBot" >&3
  # Server reach: refusable block interaction, areas from the throttled move check, boss bar and sidebar.
  # Blocks next to the bot (the bot clicks the top face; interaction range is 4.5 blocks): a lever (allowed),
  # an oak trapdoor (the test config refuses it) and an acacia trapdoor (allowed, a control for the refused one).
  echo "execute at ArborBot run setblock ~2 ~ ~ minecraft:lever[face=floor,powered=false]" >&3
  echo "execute at ArborBot run setblock ~2 ~ ~2 minecraft:oak_trapdoor[open=false,half=bottom]" >&3
  echo "execute at ArborBot run setblock ~2 ~ ~3 minecraft:acacia_trapdoor[open=false,half=bottom]" >&3
  sleep 1
  cue "useon 2 0 0"
  wait_for 'ArborBot interacts with minecraft:lever at ' 60
  sleep 1
  echo "execute at ArborBot if block ~2 ~ ~ minecraft:lever[powered=true] run say LEVER-IS-ON" >&3
  wait_for 'LEVER-IS-ON' 60
  cue "useon 2 0 3"
  wait_for 'ArborBot interacts with minecraft:acacia_trapdoor at ' 60
  sleep 1
  echo "execute at ArborBot if block ~2 ~ ~3 minecraft:acacia_trapdoor[open=true] run say ACACIA-IS-OPEN" >&3
  wait_for 'ACACIA-IS-OPEN' 60
  cue "useon 2 0 2"
  wait_for 'refused ArborBot interacting with minecraft:oak_trapdoor at .*(minecraft:overworld, MAIN_HAND)' 60
  sleep 1
  echo "execute at ArborBot if block ~2 ~ ~2 minecraft:oak_trapdoor[open=false] run say OAK-IS-STILL-CLOSED" >&3
  wait_for 'OAK-IS-STILL-CLOSED' 60
  echo "proof: the refused trapdoor stayed closed, the lever and the other trapdoor reacted to the same click"
  # World protection (A8): the same TNT, piston and fire set-ups twice, inside the mod's protect-box
  # (x/z 200..215) and outside it (x/z 300..315). The protected blocks must survive, the others must not.
  echo "forceload add 200 200 315 315" >&3
  sleep 5
  for z in 200 300; do
    x=$((z + 5))
    # TNT: planks next to a primed TNT
    echo "setblock $((x+1)) -60 $((z+5)) minecraft:oak_planks" >&3
    echo "summon minecraft:tnt $x -60 $((z+5)) {fuse:1}" >&3
  done
  wait_for 'explosion at 205, -60, 205 spared [1-9][0-9]* protected block' 60
  sleep 2
  echo "execute if block 206 -60 205 minecraft:oak_planks run say TNT_PROTECTED_SURVIVED" >&3
  echo "execute if block 306 -60 305 minecraft:air run say TNT_OPEN_DESTROYED" >&3
  wait_for 'TNT_PROTECTED_SURVIVED' 60
  wait_for 'TNT_OPEN_DESTROYED' 60
  echo "proof: TNT left the protected planks standing and destroyed the unprotected ones (onBeforeExplosion)"
  # Piston: a sticky-free piston pushes planks east when a redstone block powers it
  for z in 200 300; do
    x=$((z + 5))
    echo "setblock $((x+1)) -60 $((z+10)) minecraft:oak_planks" >&3
    echo "setblock $x -60 $((z+10)) minecraft:piston[facing=east]" >&3
    echo "setblock $((x-1)) -60 $((z+10)) minecraft:redstone_block" >&3
  done
  wait_for 'refused piston at 205, -60, 210 moving 1 block[(]s[)] east [(]protected[)]' 60
  sleep 2
  echo "execute if block 206 -60 210 minecraft:oak_planks if block 207 -60 210 minecraft:air run say PISTON_PROTECTED_STAYED" >&3
  echo "execute if block 307 -60 310 minecraft:oak_planks run say PISTON_OPEN_MOVED" >&3
  wait_for 'PISTON_PROTECTED_STAYED' 60
  wait_for 'PISTON_OPEN_MOVED' 60
  echo "proof: the piston in the protected box failed to push, the unprotected one moved its planks (onBeforePistonMove)"
  # Fire: 75 planks (5x3x5) with fire on top in each area; the protected ones must all stay
  echo "gamerule fire_spread_radius_around_player -1" >&3   # fire only ticks near a player by default; the demo areas are far from the bot
  echo "fill 205 -60 215 209 -58 219 minecraft:oak_planks" >&3
  echo "fill 305 -60 315 309 -58 319 minecraft:oak_planks" >&3
  echo "fill 205 -57 215 209 -57 219 minecraft:fire" >&3
  echo "fill 305 -57 315 309 -57 319 minecraft:fire" >&3
  wait_for 'refused fire [a-z]* at ' 180
  # a replace-fill reports how many planks are left (a marker line says which answer is whose)
  plank_count() { # x1 z1 x2 z2
    cnt_n=$((${cnt_n:-0} + 1))
    echo "say PLANKCOUNT$cnt_n" >&3
    # fill only counts blocks it changes, so the planks are swapped for birch and straight back
    echo "fill $1 -60 $2 $3 -58 $4 minecraft:birch_planks replace minecraft:oak_planks" >&3
    echo "fill $1 -60 $2 $3 -58 $4 minecraft:oak_planks replace minecraft:birch_planks" >&3
    wait_for "PLANKCOUNT$cnt_n\$" 30
    for _ in $(seq 1 20); do
      res=$(sed -n "/PLANKCOUNT$cnt_n\$/,\$p" "$LOG" | grep -m1 -o 'Successfully filled [0-9]*\|No blocks were filled' || true)
      [ -n "$res" ] && break
      sleep 1
    done
    case "$res" in
      "Successfully filled "*) plank_n=${res#Successfully filled } ;;
      *) plank_n=0 ;;
    esac
  }
  plank_count 205 215 209 219; prot_left=$plank_n
  open_left=75
  for _ in $(seq 1 $((60 * ${ARBOR_WAIT_SCALE:-3}))); do
    plank_count 305 315 309 319; open_left=$plank_n
    [ "$open_left" -lt 75 ] && break
    sleep 2
  done
  plank_count 205 215 209 219; prot_end=$plank_n
  [ "$open_left" -lt 75 ] || { echo "fire never burnt the unprotected planks" >&2; exit 1; }
  [ "$prot_left" = 75 ] && [ "$prot_end" = 75 ] || { echo "protected planks did not all survive the fire (left $prot_left, then $prot_end)" >&2; exit 1; }
  echo "proof: unprotected planks burnt ($open_left of 75 left), all 75 protected planks survived the same fire (onBeforeFireSpread)"
  # Put the fire out: refused spread attempts otherwise log a line every tick for the rest of the run, which slows a
  # loaded machine enough to time out later steps.
  echo "fill 200 -62 210 215 -45 225 minecraft:air replace minecraft:fire" >&3
  echo "fill 300 -62 310 315 -45 325 minecraft:air replace minecraft:fire" >&3
  # Move cues: a teleport into the demo area (x/z 100..104), a step inside it (no second enter), a teleport out.
  echo "tp ArborBot 102 -60 102" >&3
  wait_for 'ArborBot entered area demo-area at 102, -60, 102' 60
  echo "tp ArborBot 102 -60 103" >&3
  sleep 2
  echo "tp ArborBot 0 -60 0" >&3
  wait_for 'ArborBot left area demo-area at 0, -60, 0' 60
  [ "$(grep -c 'ArborBot entered area demo-area' "$LOG")" = 1 ] || { echo "the area was entered more than once" >&2; exit 1; }
  echo "proof: area enter and leave fired once each (move check every 5 ticks)"
  # Containers: a chest opens (menu type and block in the server log, the screen packet at the bot), a barrel is refused.
  echo "execute at ArborBot run setblock ~2 ~ ~ minecraft:chest" >&3
  echo "execute at ArborBot run setblock ~2 ~ ~2 minecraft:barrel" >&3
  sleep 1
  cue "useon 2 0 0"
  wait_for 'ArborBot opened minecraft:generic_9x3 "Chest" at -\?[0-9]*, -\?[0-9]*, -\?[0-9]*' 60
  wait_bot "open screen container [0-9]* type 2 title 'container.chest'" 60
  cue "useon 2 0 2"
  wait_for 'refused ArborBot opening "Barrel" at ' 60
  sleep 2
  [ "$(grep -c "bot: open screen" bot4.log)" = 1 ] || { echo "the refused barrel still opened a screen" >&2; exit 1; }
  echo "proof: the chest opened (generic_9x3), the refused barrel sent no screen to the client"
  # Boss bar (the bot decodes the packets a vanilla client would show): show, update, remove.
  echo "arborbar ArborBot 60" >&3
  wait_for 'boss bar hello-arbor:demo shown to ArborBot at 60%' 60
  wait_bot "boss bar add 'Arbor demo bar' progress 0.60 color 3 overlay 2" 60
  echo "arborbar ArborBot 25" >&3
  wait_bot "boss bar progress 0.25" 60
  echo "arborbaroff" >&3
  wait_bot "boss bar remove" 60
  # Sidebar: objective + display slot 1 (sidebar) + one score per line, top line highest; then cleared.
  echo "arborside third line" >&3
  wait_for 'sidebar set with line "third line"' 60
  wait_bot "objective 'arbor_sidebar' method 0 title 'Arbor sidebar'" 60
  wait_bot "display slot 1 objective 'arbor_sidebar'" 60
  wait_bot "score 'first line' = 3 in 'arbor_sidebar'" 60
  wait_bot "score 'second line' = 2 in 'arbor_sidebar'" 60
  wait_bot "score 'third line' = 1 in 'arbor_sidebar'" 60
  echo "arborsideoff" >&3
  wait_for 'sidebar cleared' 60
  wait_bot "objective 'arbor_sidebar' method 1" 60
  echo "proof: boss bar add/update/remove and sidebar title, lines and clear reached the client"
  # Per-player sidebar (round 3): a second bot joins; the shared sidebar goes to both, then each player gets own lines
  # by packets to that connection only. The other bot must not see them; clearing hands the slot back to the shared one.
  python3 -I "$BOT" "$PORT" ArborTwo "$(bot_stay 90)" --events > bot4b.log 2>&1 &
  BOT2_PID=$!
  wait_for 'Hi there, ArborTwo' 30
  sleep 2
  wait_bot2() { for _ in $(seq 1 $(( $2 * ${ARBOR_WAIT_SCALE:-3} ))); do grep -q -- "$1" bot4b.log && return 0; sleep 1; done; echo "timed out waiting for the second bot: $1" >&2; exit 1; }
  echo "arborside shared line" >&3
  wait_bot "score 'shared line' = 1 in 'arbor_sidebar'" 60
  wait_bot2 "score 'shared line' = 1 in 'arbor_sidebar'" 60
  echo "arborpside ArborBot mine one" >&3
  wait_for 'player sidebar for ArborBot set with line "mine one"' 60
  wait_bot "objective 'arbor_psb' method 0 title 'For ArborBot'" 60
  wait_bot "display slot 1 objective 'arbor_psb'" 60
  wait_bot "score 'only ArborBot' = 2 in 'arbor_psb'" 60
  wait_bot "score 'mine one' = 1 in 'arbor_psb'" 60
  echo "arborpside ArborTwo theirs two" >&3
  wait_bot2 "objective 'arbor_psb' method 0 title 'For ArborTwo'" 60
  wait_bot2 "score 'only ArborTwo' = 2 in 'arbor_psb'" 60
  wait_bot2 "score 'theirs two' = 1 in 'arbor_psb'" 60
  sleep 2
  if grep -E "arbor_psb|only Arbor|theirs two|mine one" bot4.log | grep -qE "ArborTwo|theirs two"; then echo "FAIL: ArborBot saw the other player's sidebar" >&2; exit 1; fi
  if grep -E "arbor_psb|only Arbor|theirs two|mine one" bot4b.log | grep -qE "ArborBot|mine one"; then echo "FAIL: ArborTwo saw the other player's sidebar" >&2; exit 1; fi
  shown=$(grep -c "display slot 1 objective 'arbor_sidebar'" bot4.log)
  echo "arborpsideoff ArborBot" >&3
  wait_bot "objective 'arbor_psb' method 1" 60
  for _ in $(seq 1 $((60 * ${ARBOR_WAIT_SCALE:-3}))); do [ "$(grep -c "display slot 1 objective 'arbor_sidebar'" bot4.log)" -gt "$shown" ] && break; sleep 1; done
  [ "$(grep -c "display slot 1 objective 'arbor_sidebar'" bot4.log)" -gt "$shown" ] || { echo "the shared sidebar did not come back" >&2; exit 1; }
  echo "arborpsideoff ArborTwo" >&3
  wait_bot2 "objective 'arbor_psb' method 1" 60
  echo "arborsideoff" >&3
  wait_bot "objective 'arbor_sidebar' method 1" 60
  echo "proof: per-player sidebars: ArborBot and ArborTwo each saw only their own lines, the shared sidebar came back on clear"
  # Holograms: text display entities that exist only as packets. The bots see them come, change, go out of range
  # and come back; the server's own level never holds one; the saved world has none (checked below, and the plain
  # game loads it without a warning in the last run).
  echo "arborholo ArborBot Board line one" >&3
  wait_for 'hologram made: Board line one' 60
  wait_bot 'bot: hologram [0-9]* added at' 60
  wait_bot 'bot: hologram [0-9]* data: .*Board line one' 60
  wait_bot2 'bot: hologram [0-9]* added at' 60
  HOLO=$(grep -m1 'bot: hologram [0-9]* added' bot4.log | sed -E 's/bot: hologram ([0-9]+) added.*/\1/')
  echo "execute if entity @e[type=minecraft:text_display]" >&3
  wait_for 'Test failed' 60
  echo "proof: the bot sees hologram entity $HOLO while the server's level holds no text_display"
  # its id comes from the game's own entity counter: a pig spawned afterwards gets a higher id, never the same one
  pigs=$(grep -c 'bot: entity [0-9]* added (pig)' bot4.log || true)
  echo "execute at ArborBot run summon minecraft:pig" >&3
  for _ in $(seq 1 $((60 * ${ARBOR_WAIT_SCALE:-3}))); do [ "$(grep -c 'bot: entity [0-9]* added (pig)' bot4.log || true)" -gt "$pigs" ] && break; sleep 1; done
  [ "$(grep -c 'bot: entity [0-9]* added (pig)' bot4.log || true)" -gt "$pigs" ] || { echo "the new pig never reached the bot" >&2; exit 1; }
  PIG=$(grep 'bot: entity [0-9]* added (pig)' bot4.log | tail -1 | sed -E 's/bot: entity ([0-9]+) added.*/\1/')
  [ "$PIG" -gt "$HOLO" ] || { echo "FAIL: a real entity ($PIG) got an id not above the hologram's ($HOLO)" >&2; exit 1; }
  echo "proof: hologram id $HOLO, a real pig spawned later got $PIG (the same counter, no collision)"
  echo "arborholo ArborBot Board line two" >&3
  wait_for 'hologram text set: Board line two' 60
  wait_bot "bot: hologram $HOLO data: .*Board line two" 60
  datas=$(grep -c "bot: hologram $HOLO data" bot4.log)
  echo "arborhololook" >&3
  wait_for 'hologram look set' 60
  for _ in $(seq 1 $((60 * ${ARBOR_WAIT_SCALE:-3}))); do [ "$(grep -c "bot: hologram $HOLO data" bot4.log)" -gt "$datas" ] && break; sleep 1; done
  [ "$(grep -c "bot: hologram $HOLO data" bot4.log)" -gt "$datas" ] || { echo "the look change was not sent" >&2; exit 1; }
  echo "arborholobad" >&3
  wait_for 'hologram bad input refused 5 of 5' 60
  wait_for 'hologram cap reached at 64' 60
  wait_for 'hologram extras removed, 1 left' 60
  echo "arborholomove 200" >&3
  wait_for 'hologram moved by 200' 60
  wait_bot "bot: hologram $HOLO removed" 60
  adds=$(grep -c "bot: hologram $HOLO added" bot4.log)
  echo "arborholomove -200" >&3
  wait_for 'hologram moved by -200' 60
  for _ in $(seq 1 $((60 * ${ARBOR_WAIT_SCALE:-3}))); do [ "$(grep -c "bot: hologram $HOLO added" bot4.log)" -gt "$adds" ] && break; sleep 1; done
  [ "$(grep -c "bot: hologram $HOLO added" bot4.log)" -gt "$adds" ] || { echo "the hologram did not come back into range" >&2; exit 1; }
  echo "proof: hologram sent, text and look changed, per-mod cap (64) and bad input refused, gone when moved out of range, back when moved in"
  # Chunk surface: one call per chunk against 512 blockState calls; the loaded chunk matches column for column, an unloaded
  # chunk and an unknown dimension give empty (and load nothing).
  echo "arborchunk ArborBot" >&3
  wait_for 'chunk surface: unloaded chunk empty true, unknown dimension empty true, chunk still unloaded true' 60
  grep -q 'chunk surface WORLD_SURFACE: 256/256 columns match blockState' "$LOG" || { echo "FAIL: WORLD_SURFACE does not match blockState" >&2; grep 'chunk surface' "$LOG" >&2; exit 1; }
  grep -q 'chunk surface MOTION_BLOCKING: 256/256 columns match blockState' "$LOG" || { echo "FAIL: MOTION_BLOCKING does not match blockState" >&2; grep 'chunk surface' "$LOG" >&2; exit 1; }
  echo "proof: $(grep -m1 'chunk surface WORLD_SURFACE' "$LOG" | sed -E 's/.*chunk surface/chunk surface/')"
  # Display models: a windmill of block and item display entities, packets only. The bot sees every part come with
  # its data, the blades turn (more data packets, interpolated by the client), the whole model move (teleports) and
  # turn, then go; the level holds no display entity; the saved world has none (checked below).
  echo "arbormodel ArborBot" >&3
  wait_for 'model made: windmill with 14 parts' 60
  for _ in $(seq 1 60); do [ "$(grep -c 'bot: model part [0-9]* added' bot4.log)" -ge 14 ] && break; sleep 1; done
  [ "$(grep -c 'bot: model part [0-9]* added' bot4.log)" = 14 ] || { echo "the bot did not see exactly 14 model parts" >&2; exit 1; }
  [ "$(grep -c 'added (block_display)' bot4.log)" = 13 ] && [ "$(grep -c 'added (item_display)' bot4.log)" = 1 ] \
    || { echo "expected 13 block_display parts and 1 item_display part" >&2; exit 1; }
  failed=$(grep -c 'Test failed' "$LOG" || true)
  echo "execute if entity @e[type=minecraft:block_display]" >&3
  echo "execute if entity @e[type=minecraft:item_display]" >&3
  for _ in $(seq 1 60); do [ "$(grep -c 'Test failed' "$LOG" || true)" -ge $((failed + 2)) ] && break; sleep 1; done
  [ "$(grep -c 'Test failed' "$LOG" || true)" -ge $((failed + 2)) ] || { echo "the level holds a display entity (or the check did not answer)" >&2; exit 1; }
  PART=$(grep -m1 'bot: model part [0-9]* added (block_display)' bot4.log | sed -E 's/bot: model part ([0-9]+) added.*/\1/')
  wait_for 'model spun 3 steps' 60
  datas=$(grep -c "bot: model part $PART data" bot4.log)
  [ "$datas" -ge 2 ] || { echo "the bot saw no animation data for part $PART" >&2; exit 1; }
  echo "arbormodelmove 5" >&3
  wait_for 'model moved by 5' 60
  wait_bot "bot: model part [0-9]* teleported to" 30
  echo "arbormodelturn 90" >&3
  wait_for 'model turned to 90.0' 60
  for _ in $(seq 1 30); do [ "$(grep -c "bot: model part $PART data" bot4.log)" -gt "$datas" ] && break; sleep 1; done
  [ "$(grep -c "bot: model part $PART data" bot4.log)" -gt "$datas" ] || { echo "the turn was not sent" >&2; exit 1; }
  echo "arbormodelbad" >&3
  wait_for 'model bad input refused 8 of 8' 60
  wait_for 'model cap reached at 16' 60
  wait_for 'model extras removed, 1 left' 60
  echo "arbormodeloff" >&3
  wait_for 'model removed: true' 60
  wait_bot "bot: model part $PART removed" 30
  echo "proof: windmill of 14 packet-only display parts (13 block_display, 1 item_display): seen by the bot with $datas+ data packets for one part (blades turning), moved (teleport), turned, per-mod cap (16) and 8 bad inputs refused, removed from the client"
  echo "save-all flush" >&3
  wait_for 'Saved the game' 60
  # Effects: a sound and particles as single packets. Both bots stand together: the public call reaches both, the private
  # one (a custom sound id, resolved by the client's resource packs, plus particles) only ArborTwo.
  echo "arborfx ArborBot" >&3
  wait_for 'fx sent: sound to 2 players, particles to 2' 60
  for log in bot4.log bot4b.log; do
    for _ in $(seq 1 60); do grep -q 'bot: sound experience_orb.pickup source 7 .* volume 1.00 pitch 1.50' "$log" && break; sleep 1; done
    grep -q 'bot: sound experience_orb.pickup source 7 .* volume 1.00 pitch 1.50' "$log" || { echo "FAIL: $log saw no sound" >&2; exit 1; }
    grep -q 'bot: particles flame x12 at .* spread 0.50 speed 0.02' "$log" || { echo "FAIL: $log saw no particles" >&2; exit 1; }
  done
  echo "arborfxprivate ArborTwo" >&3
  wait_for 'fx private sent to ArborTwo' 60
  wait_bot2 'bot: sound arbor:custom.ding source 0 .* volume 0.80 pitch 1.00' 60
  wait_bot2 'bot: particles happy_villager x7 at' 60
  sleep 3
  if grep -q 'arbor:custom.ding\|happy_villager' bot4.log; then echo "FAIL: the private effects reached the other player" >&2; exit 1; fi
  echo "arborfxbad ArborBot" >&3
  wait_for 'fx bad input refused 12 of 12' 60
  echo "proof: sound and particles reached both bots, the private custom-id sound and particles only ArborTwo, 12 of 12 bad inputs refused"
  # Picture maps (0.9.0): a real locked map is made and given, redrawn under the same id, bad input refused, and the game
  # saves it as an ordinary map file (data/minecraft/maps/<id>.dat) that stays when the mod is removed. UNRUN when written.
  echo "arbormap ArborBot" >&3
  wait_for 'map made: id [0-9]* given true found true' 60
  MAPID=$(grep -o 'map made: id [0-9]*' "$LOG" | tail -1 | grep -o '[0-9]*$')
  echo "arbormapagain" >&3
  wait_for "map redrawn: id $MAPID" 60
  echo "arbormapbad ArborBot" >&3
  wait_for 'map bad input refused 6 of 6, foreign ids refused true' 60
  echo "save-all flush" >&3
  wait_for 'Saved the game' 60
  for _ in $(seq 1 30); do [ -f "$DIR/world/data/minecraft/maps/$MAPID.dat" ] && break; sleep 1; done
  [ -f "$DIR/world/data/minecraft/maps/$MAPID.dat" ] || { echo "FAIL: the game did not save maps/$MAPID.dat" >&2; exit 1; }
  echo "proof: picture map $MAPID made and given, redrawn under the same id, 6 of 6 bad inputs and foreign ids refused, saved by the game as maps/$MAPID.dat"
  python3 -I "$REPO/scripts/check-world-clean.py" "$DIR/world" text_display block_display item_display || { echo "FAIL: the saved world holds a hologram or model" >&2; exit 1; }
  # Commands (A4): literal subcommands, nested literals, a Choice argument, per-literal permission, aliases, and the
  # tree the client got. The console is level 4; ArborBot is level 0.
  cmdlog() { grep -c -- "cmd test: $1" "$LOG" || true; }
  echo "arbortree" >&3
  wait_for 'cmd test: root, no subcommand' 60
  echo "arbortree tame" >&3
  wait_for 'cmd test: tame by Server' 60
  echo "arbortree rename Fido" >&3
  wait_for 'cmd test: rename to Fido' 60
  echo "arbortree mode SIT" >&3
  wait_for 'cmd test: mode sit$' 60
  echo "arbortree mode wild lots of words" >&3
  wait_for 'cmd test: mode wild note lots of words' 60
  echo "arbortree config set speed 5 fast" >&3
  wait_for 'cmd test: config set speed = 5 fast' 60
  echo "arbortree config get color" >&3
  wait_for 'cmd test: config get color' 60
  echo "arbortree admin wipe" >&3
  wait_for 'cmd test: admin wipe by Server' 60
  echo "atree tame" >&3
  wait_for 'cmd test: tame by Server' 60
  echo "at config get speed" >&3
  wait_for 'cmd test: config get speed' 60
  roots=$(cmdlog 'root, no subcommand')
  echo "at" >&3
  for _ in $(seq 1 30); do [ "$(cmdlog 'root, no subcommand')" -gt "$roots" ] && break; sleep 1; done
  [ "$(cmdlog 'root, no subcommand')" -gt "$roots" ] || { echo "the alias /at did not run the root handler" >&2; exit 1; }
  echo "proof: literal subcommands, args under a literal, two-level literals (config set/get), alias via the builder (atree) and via Commands.alias (at) all ran from the console"
  echo "arbortree mode jump" >&3
  wait_for "Unknown kind 'jump', expected one of: wild, tame, sit" 60
  echo "arbortree config set weight 3" >&3
  wait_for "Unknown key 'weight', expected one of: speed, color" 60
  sleep 1
  ! grep -q 'cmd test: mode jump\|cmd test: config set weight' "$LOG" || { echo "a refused choice still ran its handler" >&2; exit 1; }
  echo "proof: a word outside the Choice is refused with the game's error and the handler does not run"
  # The bot (level 0): runs the open literals and aliases, is refused the level-2 literal, and its tree lacks it.
  cue "cmd arbortree rename Rex"
  wait_for 'cmd test: rename to Rex' 60
  cue "cmd at config set color red"
  wait_for 'cmd test: config set color = red' 60
  cue "cmd arbortree admin wipe"
  cue "cmd arbortree mode fly"
  wait_bot 'bot: ran /arbortree mode fly' 30
  wait_bot "Unknown kind 'fly'" 30
  sleep 2
  ! grep -q 'admin wipe by ArborBot' "$LOG" || { echo "a level-0 player ran a level-2 subcommand" >&2; exit 1; }
  cue "tree arbortree atree tame rename config mode admin wipe"
  wait_bot 'bot: command tree lacks admin,wipe$' 30
  wait_bot 'bot: command tree has arbortree,atree,tame,rename,config,mode$' 30
  echo "proof: a level-0 player ran subcommands and the alias, was refused /arbortree admin wipe, and the command tree sent to it has the open literals and aliases but not admin or wipe"
  # Tab completion of a Choice argument: the client asks the server, the answer is the set filtered by the typed prefix.
  cue "suggest arbortree mode~"
  wait_bot 'bot: suggestions: sit,tame,wild$' 30
  cue "suggest arbortree mode S"
  wait_bot 'bot: suggestions: sit$' 30
  cue "suggest arbortree config set~"
  wait_bot 'bot: suggestions: color,speed$' 30
  echo "proof: tab completion of Choice arguments: sit, tame, wild (sorted by the game); the prefix S gives sit; config set gives color, speed"
  # Tab completion from a mod callback (SuggestionProvider): known (offline) players from the user cache plus a fixed
  # word, duplicates dropped, filtered by the typed prefix; a throwing provider gives no suggestions and logs once.
  cue "suggest suggestdemo~"
  wait_bot 'bot: suggestions: .*OldTimer.*,Zeta$' 30
  cue "suggest suggestdemo old"
  wait_bot 'bot: suggestions: OldTimer$' 30
  cue "suggest suggestdemo q"
  wait_bot 'bot: suggestions: $' 30
  cue "suggest suggestboom~"
  wait_bot 'bot: suggestions: $' 30
  cue "suggest suggestboom~"
  sleep 2
  [ "$(grep -c 'tab completion of /suggestboom' "$LOG")" = 1 ] || { echo "the failing suggestion provider was not logged exactly once" >&2; exit 1; }
  echo "proof: dynamic tab completion: a mod callback offered known players (online and offline) and its own word, filtered by prefix; a failing callback logs once and suggests nothing"
  # Operator: the same literal now shows in the tree and runs.
  echo "op ArborBot" >&3
  for _ in $(seq 1 30); do cue "tree admin wipe"; sleep 1; grep -q 'bot: command tree has admin,wipe$' bot4.log && break; done
  grep -q 'bot: command tree has admin,wipe$' bot4.log || { echo "the operator's command tree has no admin literal" >&2; exit 1; }
  cue "cmd arbortree admin wipe"
  wait_for 'cmd test: admin wipe by ArborBot' 60
  echo "deop ArborBot" >&3
  wait_for 'Made ArborBot no longer a server operator' 60
  echo "proof: at level 2 the admin literal is in the client's tree and runs"
  # Permissions (A9): a node-gated command is refused for a level-0 bot, allowed by a properties override, refused by a deny
  cue "cmd permtest"
  sleep 2
  ! grep -q 'perm test: ran by ArborBot' "$LOG" || { echo "permtest ran for a level-0 bot with no override" >&2; exit 1; }
  echo "proof: /permtest (node hello-arbor.permtest, default level 2) is refused for a level-0 bot"
  mkdir -p config
  printf 'player.ArborBot = hello-arbor.permtest\nthis line is malformed\n' > config/arbor-permissions.properties
  sleep 2
  cue "cmd permtest"
  wait_for 'perm test: ran by ArborBot' 60
  grep -q 'arbor-permissions.properties line 2' "$LOG" || { echo "the malformed line was not logged" >&2; exit 1; }
  echo "proof: a properties override lets the level-0 bot run /permtest; the malformed line was logged and skipped"
  cue "cmd permcheck"
  wait_for 'perm check: ArborBot hello-arbor.permtest=true hello-arbor.open=true' 60
  printf 'player.ArborBot = -hello-arbor.permtest\n' > config/arbor-permissions.properties
  sleep 2
  cue "cmd permtest"
  sleep 2
  [ "$(grep -c 'perm test: ran by ArborBot' "$LOG")" = 1 ] || { echo "the deny override did not refuse /permtest" >&2; exit 1; }
  echo "proof: a deny override (-node) refuses it again without a restart"
  # Rich text (A9): a Text with colour, a click event and a hover reaches the bot as a real component
  cue "cmd richtest"
  wait_for 'rich test: sent rich-test \[click me\] and \[docs\]' 60
  for _ in $(seq 1 30); do grep -q 'chat component:.*run_command' bot4.log && break; sleep 1; done
  expect 'chat component:.*"command": "/?hello Clicked"' bot4.log "the run_command click event in the chat component"
  expect 'chat component:.*open_url' bot4.log "the open_url click event"
  expect 'chat component:.*show_text' bot4.log "the hover event"
  expect 'chat component:.*"bold": 1' bot4.log "bold"
  echo "proof: Text with colour, bold, a run_command click and a hover arrived at the bot: $(grep -m1 'chat component:.*run_command' bot4.log | cut -c1-200)"
  # Round 4 hooks (dsh-link): advancement, world saved, server stats, empty server.
  echo "advancement grant ArborBot only minecraft:story/mine_stone" >&3
  wait_for 'ArborBot earned advancement minecraft:story/mine_stone (title "Stone Age")' 60
  [ "$(grep -c 'earned advancement minecraft:story/mine_stone' "$LOG")" = 1 ] || { echo "the advancement fired more than once" >&2; exit 1; }
  echo "advancement revoke ArborBot only minecraft:story/mine_stone" >&3
  echo "advancement grant ArborBot only minecraft:story/mine_stone" >&3
  for _ in $(seq 1 30); do [ "$(grep -c 'earned advancement minecraft:story/mine_stone' "$LOG")" = 2 ] && break; sleep 1; done
  [ "$(grep -c 'earned advancement minecraft:story/mine_stone' "$LOG")" = 2 ] || { echo "the re-earned advancement did not fire once more" >&2; exit 1; }
  echo "proof: advancement event with id and title, once per completion: $(grep -m1 'earned advancement minecraft:story' "$LOG" | sed 's/^.*\] //')"
  echo "save-all flush" >&3
  wait_for 'world saved (shutdown: false)' 60
  echo "proof: world saved event after /save-all flush: $(grep -m1 'world saved' "$LOG" | sed 's/^.*\] //')"
  echo "arborstats" >&3
  wait_for 'stats: tps [0-9.]*, mspt [0-9.]*, players 2/[0-9]*, uptime [0-9]* s' 60
  grep -m1 'stats: tps' "$LOG" | sed -E 's/.*stats: tps ([0-9.]+), mspt ([0-9.]+).*/\1 \2/' | awk '{ if ($1 > 0 && $1 <= 20.01 && $2 > 0) ok = 1 } END { exit !ok }' \
    || { echo "stats out of range (tps must be in (0, 20.01], mspt > 0)" >&2; exit 1; }
  echo "proof: server stats from the running server: $(grep -m1 'stats: tps' "$LOG" | sed 's/^.*\] //')"
  kill "$BOT2_PID" 2>/dev/null || true
  cue leave
  wait "$BOT_PID" || true
  cat bot4.log
  wait_for 'server empty (online: 0)' 60
  [ "$(grep -c 'server empty' "$LOG")" = 1 ] || { echo "server empty fired more than once" >&2; exit 1; }
  echo "proof: server empty fired once after the last bot left"
  expect 'bot: used the item in the main hand' bot4.log "the use-item packet"
  expect 'bot: interacted with entity' bot4.log "the interact packet"
  stop_server 'server stopping after'
  for _ in $(seq 1 $((60 * ${ARBOR_WAIT_SCALE:-3}))); do grep -q 'world saved (shutdown: true)' console4.log && break; sleep 1; done
  expect 'world saved \(shutdown: true\)' console4.log "the world-saved event for the save on stop"
  echo "proof: world saved event on stop: $(grep -m1 'world saved (shutdown: true)' console4.log | sed 's/^.*\] //')"
  # Holograms leave no trace: the saved world has none, and the plain game (no agent, no mods) loads it without a
  # warning, finds no text_display and no unknown entity.
  python3 -I "$REPO/scripts/check-world-clean.py" "$DIR/world" text_display block_display item_display || { echo "FAIL: the world saved at stop holds a hologram or model" >&2; exit 1; }
  start_server_vanilla console5.log
  wait_for 'Done (' 240
  echo "execute if entity @e[type=minecraft:text_display]" >&3
  wait_for 'Test failed' 60
  stop_server
  ! grep -q '\[arbor' console5.log || { echo "the plain game ran the agent (an [arbor line)" >&2; exit 1; }
  ! grep -E '/WARN\]|/ERROR\]|Exception|Failed to|Missing|Unknown entity|text_display|block_display|item_display' console5.log \
    | grep -vE 'OFFLINE/INSECURE|no attempt to authenticate|While this makes the game|"online-mode"' \
    | grep -vE 'Minecraft Services Discovery|minecraftservices\.com|MinecraftClientException: Services are unavailable' \
    | grep -vE 'Missing data pack arbor/|Tried to load unrecognized recipe: ResourceKey\[minecraft:recipe / [a-z0-9_.-]+:[a-z0-9_./-]+\] removed now\.|Test failed' \
    | grep . || { echo "FAIL: the plain game warned about the world after a hologram run" >&2; exit 1; }
  echo "proof: world run with holograms holds no text_display and no new entity; the plain game (no Arbor) loaded it with no warning"
  # Dialogs are never saved: nothing of them (or of Arbor) is in the level, player data or any chunk.
  python3 -I "$(dirname "$BOT")/check-world-clean.py" world arbor:dialog arbor_dialog
fi
stop_pack
trap - EXIT
