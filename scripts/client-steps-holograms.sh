# A screenshot of a hologram on the real client: the kdr mod's top list floating in the world, seen by a vanilla-protocol
# player (no hologram code on the client: the server sends text display entities as packets only).
# Rerun (kdr built from https://github.com/Arborworks/kdr; JDK 25 and the client files as in scripts/run-test-client.sh):
#   mkdir -p <server-dir>/arbor-data/kdr && scripts/client-steps-holograms.sh seed > <server-dir>/arbor-data/kdr/server.properties
#   ARBOR_SERVER_DIR=<server-dir> ARBOR_SHOTS=<folder> ARBOR_SERVER_MODS=<kdr.jar> ARBOR_HELLO=0 \
#   ARBOR_CLIENT_STEPS=scripts/client-steps-holograms.sh scripts/run-test-client.sh
# Then crop: convert in.png -crop 854x480+85+80 +repage -strip out.png
# Sourced once the player is in the world with no screen open (1024x640 display, game window 854x480 at 85,80).
if [ "${1:-}" = seed ]; then   # the made-up records for the picture (names are invented), in kdr's data file format
  i=0
  for r in "Wren|18|3" "Thistle|14|4" "Marisol|9|3" "Otto|11|6" "Sparky|5|3" "Lantern|4|5" "Anvil|2|7" "ArborDev|0|1"; do
    i=$((i + 1)); printf 'p.00000000-0000-4000-8000-%012d=%s\n' "$i" "$r"
  done
  return 0 2>/dev/null || exit 0
fi
sleep 14
echo "op ArborDev" >&3
echo "gamemode creative ArborDev" >&3
sleep 2
# the list floats where the player stands (two blocks up); then the player stands four blocks north of it, facing it
echo "execute as ArborDev at @s run kdrholo set" >&3
wait_for 'hologram shown at minecraft:overworld' 30
sleep 2
# where the list floats (kdr logs it)
read -r HX HY HZ <<< "$(grep -m1 'hologram set at' "$LOG" | sed -E 's/.*hologram set at [^|]*\|([^|]*)\|([^|]*)\|([^ ]*) by.*/\1 \2 \3/')"
echo "tp ArborDev $HX $(awk "BEGIN{print $HY - 2}") $(awk "BEGIN{print $HZ + 4}") 180 0" >&3
sleep 4
client_shot holo-north
# removing it takes it off the client at once
echo "execute as ArborDev run kdrholo remove" >&3
wait_for 'hologram removed by ArborDev' 30
sleep 3
client_shot holo-02-removed
