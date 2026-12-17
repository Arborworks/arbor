# Launch 2 of scripts/test-modsync-fix.sh: the set staged in launch 1 was applied in premain; the client matches the server.
MODSYNC_POLICY=require
grep -q 'modsync: applied: applied the staged mod set' "$CLIENT_LOG" || { echo "the staged set was not applied at launch" >&2; exit 1; }
grep -E 'modsync: (backup|moved aside|installed|applied)' "$CLIENT_LOG" | sed 's/^/client: /'
wait_client 'modsync: the new mod set started fine (confirmed)' 30
wait_client "modsync: server mod set fp [0-9a-f]\{12\}, this client fp [0-9a-f]\{12\}, policy require: same mods" 30
wait_for 'modsync: ArborDev: same mods' 30
sleep 2
client_key Escape
sleep 2
xdotool mousemove 153 108; sleep 0.5; xdotool click 1
wait_client 'mods screen: ' 20
sleep 2
client_shot 35-mods-screen-matches
grep -q '"status": "confirmed"' "$GAME/mods-staged/applied.json" || { echo "applied.json is not confirmed" >&2; exit 1; }
