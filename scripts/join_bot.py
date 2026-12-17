"""Minimal test client: joins a LOCAL offline-mode server so the player_joined hook can be tested.

Packet ids are for Minecraft 26.3 (protocol 777), read from the game's own data-generator report
(java -DbundlerMainClass=net.minecraft.data.Main -jar server.jar --reports -> reports/packets.json).
It answers what the server waits for, then (with --act) exercises the server events: chat, the
/arbor, /hello, /hello Alex and /poke commands, using the block under its feet and breaking it (the
test server runs in creative mode, so one START_DESTROY_BLOCK breaks it); then a chat message the
example mod cancels and an attempt to break the protected block below (the server's block updates
are printed, to show the client is told the block is still there). Field layouts of the play packets were read
from the 26.3 jar with javap (each packet's STREAM_CODEC); see CLEANROOM.md.

With --mark it runs the "go back" command once spawned (nothing saved yet: the mod says so), then the
"save my spot" command; with --back it runs the "go back" command after each teleport the console gives
it that takes it more than 5 blocks from where it spawned or to another dimension (the test script moves
it away), and 3 s after first returning runs it once more. The commands default to the example mod's
/mark and /back; --set-cmd=NAME and --back-cmd=NAME change them (a mod in another repo, such as a homes
mod with /sethome and /home, reuses this bot that way).

With --items it prints every item stack the server sends (container content, single slots, cursor):
count, item, and the component patch (custom_data, item_name, custom_name, item_model, lore,
max_stack_size are decoded; any other component stops the decode of that stack and says so).
--suggest="LINE" asks the server for tab completions of that command line (no leading slash; `~` stands for a
trailing space) once, 3 s after spawning, and prints "bot: suggestions: a,b,c".
--run="CMD ARGS" sends that command once, 2 s after spawning. In the configuration state the bot
answers a resource pack push (accepted, downloaded, loaded), prints url and sha1, and with
--fetch-pack downloads the pack from the URL and checks its sha1.

Environment: ARBOR_BOT_PLACE_AFTER (seconds before --place places, default 4), ARBOR_BOT_HOME_DELAY (seconds the bot waits before its "go back" command after being moved, default 0).

With --events the bot only joins and then does what the console tells it, by system messages of the form
"arbor-cue <name>" (tellraw): respawn (client command PERFORM_RESPAWN), use (use-item, main hand), interact
(interact with the last entity added), leave, `useon <dx> <dy> <dz>` (right-click the block at that offset
from the bot's feet, top face), `break <dx> <dy> <dz> [seconds]` (break the block at that offset; the seconds hold the dig for a survival break). With --events the bot also prints boss bar, scoreboard objective, display
slot and score packets (title, progress, lines) and open-screen packets (menu type, title).

With --dialog the bot reads the game's own dialog packet (ClientboundShowDialogPacket) the server sends and prints a summary
("bot: dialog title=... inputs=... buttons=..."); --answer-dialog=<button>:<key=value;key=value> (several dialogs in a row: answers joined by |) then answers it as the
vanilla client would (ServerboundCustomClickActionPacket: the button's custom action id and a compound of the input values),
and --forge-dialog first sends answers the server must drop (an unknown token, a value the dialog does not allow, a wrong
payload type, a button number out of range) and afterwards replays the real answer once more (a second answer).

Usage: python3 -I join_bot.py <port> [name] [seconds] [--act] [--place] [--mark] [--back] [--events]
                              [--set-cmd=NAME] [--back-cmd=NAME]
"""
import hashlib, json, os, socket, struct, sys, time, zlib

PROTOCOL = int(os.environ.get("ARBOR_BOT_PROTOCOL", "777"))   # 26.4 is 778 (packet ids unverified there)
# Seconds after the first actions before --place places a block (ARBOR_BOT_PLACE_AFTER; a test that gives
# the bot its stone later, through the console, raises it).
PLACE_AFTER = float(os.environ.get("ARBOR_BOT_PLACE_AFTER", "4"))
# serverbound ids
SB_INTENTION, SB_HELLO, SB_LOGIN_ACK = 0, 0, 3
SB_CFG_FINISH, SB_CFG_KEEPALIVE, SB_CFG_PONG, SB_CFG_KNOWN_PACKS = 3, 4, 5, 7
SB_PLAY_KEEPALIVE = 28
CB_PLAY_DISCONNECT = 32   # reason: a text component as nameless NBT
SB_ACCEPT_TELEPORT, SB_CHAT_COMMAND, SB_CHAT, SB_PLAYER_ACTION, SB_PLAYER_LOADED, SB_USE_ITEM_ON = 0, 7, 9, 41, 44, 66
# clientbound ids
CB_LOGIN_DISCONNECT, CB_LOGIN_FINISHED, CB_LOGIN_COMPRESSION = 0, 2, 3
CB_CFG_DISCONNECT, CB_CFG_FINISH, CB_CFG_KEEPALIVE, CB_CFG_PING, CB_CFG_KNOWN_PACKS = 2, 3, 4, 5, 15
CB_PLAY_KEEPALIVE = 45
CB_PLAYER_POSITION, CB_SYSTEM_CHAT = 73, 124
CB_RESPAWN, CB_SET_SUBTITLE, CB_SET_TITLE = 84, 114, 116
CB_BLOCK_UPDATE, CB_PLAYER_CHAT = 8, 66
# resource pack ids (packets.json): configuration push/pop, serverbound response; play push
CB_CFG_PACK_POP, CB_CFG_PACK_PUSH, SB_CFG_PACK = 8, 9, 6
CB_PLAY_PACK_PUSH, SB_PLAY_PACK = 82, 50
PACK_ACCEPTED, PACK_DOWNLOADED, PACK_LOADED = 3, 4, 0
# item stack carriers (packets.json): container content / slot / cursor / player inventory slot
CB_CONTAINER_CONTENT, CB_CONTAINER_SLOT, CB_CURSOR_ITEM, CB_PLAYER_INVENTORY = 18, 20, 98, 110
# registry ids (registries.json, data_component_type and item)
COMPONENTS = {0: "custom_data", 1: "max_stack_size", 6: "custom_name", 9: "item_name", 10: "item_model", 11: "lore"}
ITEMS = {1060: "minecraft:stick", 1013: "minecraft:emerald", 1145: "minecraft:paper"}
# --events mode: serverbound client_command 12 (action varint, PERFORM_RESPAWN 0), interact 26, use_item 67;
# clientbound add_entity 1 (entity id varint first). Layouts: javap of each STREAM_CODEC / constructor.
SB_CLIENT_COMMAND, SB_INTERACT, SB_USE_ITEM = 12, 26, 67
CB_ADD_ENTITY = 1
# dialogs (packets.json, play): clientbound show_dialog 143; serverbound custom_click_action 68 (Identifier, Optional<Tag>)
CB_SHOW_DIALOG, SB_CUSTOM_CLICK = 143, 68
CB_COMMAND_SUGGESTIONS, CB_COMMANDS, SB_COMMAND_SUGGESTION = 15, 16, 15  # --events cues `cmd`, `suggest`, `tree`
# entity_type registry id of minecraft:pig (registries.json from the data-generator report)
ENTITY_TYPE_PIG = 101
# holograms (text_display entities that exist only as packets): entity_type text_display 135 (registries.json),
# clientbound set_entity_data 101 and remove_entities 78 (packets.json); layouts from javap -c of each STREAM_CODEC
ENTITY_TYPE_TEXT_DISPLAY = 135
CB_SET_ENTITY_DATA, CB_REMOVE_ENTITIES = 101, 78
# effects: clientbound sound 119 and level_particles 48 (packets.json); registry ids from registries.json:
# sound_event entity.experience_orb.pickup 622; particle_type flame 39, happy_villager 53.
# Layouts (javap -c of each STREAM_CODEC): sound = Holder<SoundEvent> (varint id+1, or 0 then an Identifier string and an
# Optional<Float>), SoundSource varint, x y z as ints (x8), volume float, pitch float, seed long; particles = particle type
# varint (+ options), overrideLimiter bool, alwaysShow bool, x y z doubles, 3 dist floats, 3 speed floats, count varint.
CB_SOUND, CB_LEVEL_PARTICLES = 119, 48
SOUND_NAMES = {622: "experience_orb.pickup"}
PARTICLE_NAMES = {39: "flame", 53: "happy_villager"}
# display models (block_display 15 / item_display 73 entity types, registries.json; teleport_entity 128, packets.json:
# entity id varint, PositionMoveRotation = position 3 doubles, delta 3 doubles, yRot, xRot floats, relatives, onGround)
ENTITY_TYPE_MODEL_PARTS = {15: "block_display", 73: "item_display"}
CB_TELEPORT_ENTITY = 128
# server display packets (packets.json ids; layouts: javap -c of each STREAM_CODEC / constructor)
CB_BOSS_EVENT, CB_RESET_SCORE, CB_SET_DISPLAY_OBJECTIVE, CB_SET_OBJECTIVE, CB_SET_SCORE = 9, 80, 100, 108, 112
CB_OPEN_SCREEN = 60  # container id varint, menu type registry id varint, title component NBT
# chunk_batch_finished (clientbound 11, batch size varint) must be answered with chunk_batch_received
# (serverbound 11, desiredChunksPerTick float), or the server stops sending chunks and entities to a
# respawned player; --events needs the pig to be sent.
CB_CHUNK_BATCH_FINISHED, SB_CHUNK_BATCH_RECEIVED = 11, 11


def varint(n):
    out = b""
    n &= 0xFFFFFFFF
    while True:
        b = n & 0x7F
        n >>= 7
        out += bytes([b | (0x80 if n else 0)])
        if not n:
            return out


def string(s):
    data = s.encode()
    return varint(len(data)) + data


class Conn:
    def __init__(self, port):
        self.sock = socket.create_connection(("127.0.0.1", port), timeout=30)
        self.threshold = -1
        self.buf = bytearray()
        self.connected_at = time.time()
        self.last_pid = None      # the id of the last whole packet received, named when the server closes the connection

    def _fill(self, n):
        """Buffer at least n bytes. A timeout keeps what arrived so far in self.buf (never drops part of a packet)."""
        while len(self.buf) < n:
            try:
                chunk = self.sock.recv(65536)
            except ConnectionResetError:
                chunk = b""   # a reset is the server closing the connection too (a kick on a stalled server arrives as one)
            if not chunk:
                raise EOFError("server closed the connection after %.0f s (last packet id %s)"
                               % (time.time() - self.connected_at, self.last_pid))
            self.buf += chunk

    def send(self, packet_id, payload=b""):
        body = varint(packet_id) + payload
        if self.threshold >= 0:
            body = varint(0) + body  # always send uncompressed (allowed below any threshold we use)
        self.sock.sendall(varint(len(body)) + body)

    def recv(self):
        # The caller polls with a 1 s socket timeout. A packet can arrive in pieces when the machine is busy, so
        # nothing is consumed from self.buf until the whole packet is there; a timeout in between loses no bytes
        # (the old per-read approach dropped the half-read packet, desynchronised the stream and stopped keepalive
        # answers, so the server kicked the bot with "Timed out").
        n = 1
        while True:
            self._fill(n)
            try:
                length, pos = _varint_at(self.buf, 0)
                break
            except IndexError:
                n = len(self.buf) + 1
        self._fill(pos + length)
        data = bytes(self.buf[pos:pos + length])
        del self.buf[:pos + length]
        if self.threshold >= 0:
            pos = 0
            data_len, pos = _varint_at(data, pos)
            data = zlib.decompress(data[pos:]) if data_len else data[pos:]
        pid, pos = _varint_at(data, 0)
        self.last_pid = pid
        return pid, data[pos:]


def _varint_at(data, pos):
    value = shift = 0
    while True:
        b = data[pos]
        pos += 1
        value |= (b & 0x7F) << shift
        if not b & 0x80:
            return value, pos
        shift += 7


def offline_uuid(name):
    """Same as Java's UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(UTF_8))."""
    h = bytearray(hashlib.md5(("OfflinePlayer:" + name).encode()).digest())
    h[6] = (h[6] & 0x0F) | 0x30
    h[8] = (h[8] & 0x3F) | 0x80
    return bytes(h)


def block_pos(x, y, z):
    """BlockPos.asLong: x 26 bits << 38, z 26 bits << 12, y 12 bits (BlockPos PACKED_* constants)."""
    return struct.pack(">Q", ((x & 0x3FFFFFF) << 38) | ((z & 0x3FFFFFF) << 12) | (y & 0xFFF))


def unpack_block_pos(v):
    """Inverse of block_pos: x top 26 bits, z next 26, y low 12, all signed."""
    def signed(n, bits):
        return n - (1 << bits) if n >= 1 << (bits - 1) else n
    return signed(v >> 38, 26), signed(v & 0xFFF, 12), signed((v >> 12) & 0x3FFFFFF, 26)


def chat(c, text):
    # ServerboundChatPacket: string, Instant (epoch millis long), salt long, Optional<signature>
    # (bool), LastSeenMessages.Update (varint offset, 20-bit fixed bitset = 3 bytes, checksum byte; 0 = unchecked)
    c.send(SB_CHAT, string(text) + struct.pack(">qq", int(time.time() * 1000), 0)
           + b"\x00" + varint(0) + b"\x00\x00\x00" + b"\x00")


def act(c, pos):
    """Chat, commands, use the block below, break it."""
    x, y, z = (int(v // 1) for v in pos)
    below = block_pos(x, y - 1, z)
    chat(c, "hello from the test bot")
    c.send(SB_CHAT_COMMAND, string("arbor"))
    c.send(SB_CHAT_COMMAND, string("hello"))
    c.send(SB_CHAT_COMMAND, string("hello Alex"))      # optional WORD argument
    c.send(SB_CHAT_COMMAND, string("poke ArborBot 2"))  # operator-only: the bot is not an operator
    # ServerboundUseItemOnPacket: hand varint (MAIN_HAND 0), BlockHitResult (pos long, direction varint
    # UP=1, 3 floats inside the block, inside bool, world-border-hit bool), sequence varint
    c.send(SB_USE_ITEM_ON, varint(0) + below + varint(1) + struct.pack(">fff", 0.5, 1.0, 0.5)
           + b"\x00\x00" + varint(1))
    # ServerboundPlayerActionPacket: action enum varint (START_DESTROY_BLOCK 0), pos long,
    # direction byte (UP 1), sequence varint
    c.send(SB_PLAYER_ACTION, varint(0) + below + b"\x01" + varint(2))
    print("bot: acted at block %d, %d, %d" % (x, y - 1, z), flush=True)


def place(c, pos):
    """Block place (the console gave the bot stone): on top of the dirt in the hole the bot broke
    (allowed), then on top of the grass two blocks east (the test config denies y >= -60)."""
    x, y, z = (int(v // 1) for v in pos)
    for seq, target in ((4, (x, y - 2, z)), (5, (x + 2, y - 1, z))):
        c.send(SB_USE_ITEM_ON, varint(0) + block_pos(*target) + varint(1) + struct.pack(">fff", 0.5, 1.0, 0.5)
               + b"\x00\x00" + varint(seq))
    print("bot: placed on %d, %d, %d and %d, %d, %d" % (x, y - 2, z, x + 2, y - 1, z), flush=True)


SB_CUSTOM_PAYLOAD = 22   # ServerboundCustomPayloadPacket in the play state: channel identifier, then the raw bytes


_custom_n = [0]


def custom(c, channel, data):
    """Arbor's ids are arbor:<channel>/<random>-<n>, e.g. arbor:arbor/uievent/bot-3 for the channel arbor/uievent."""
    _custom_n[0] += 1
    c.send(SB_CUSTOM_PAYLOAD, string("arbor:arbor/%s/bot-%d" % (channel, _custom_n[0])) + data)


def forge_ui(c):
    """Server-screen abuse: say hello as an Arbor client, open /hello-ui, then send events the server must drop."""
    custom(c, "hello", b"")
    custom(c, "caps", b"ui=1")
    c.send(SB_CHAT_COMMAND, string("hello-ui"))
    time.sleep(1)
    def event(session, seq):  # version 1, CLICK, session, seq, widget id "go", no value
        return struct.pack(">BBII", 1, 1, session, seq) + struct.pack(">H", 2) + b"go" + b"\x00"
    custom(c, "uievent", event(999999, 1))                # a session that was never opened
    custom(c, "uievent", b"\x01" * 9000)                 # over the 8 KiB limit
    custom(c, "uievent", b"\xff\x00\x01")                 # not a wire message at all
    for seq in range(2, 80):                                    # a flood: the rate limit drops the rest
        custom(c, "uievent", event(999999, seq))
    print("bot: forged server-screen events sent", flush=True)


def nbt_string(s):
    b = s.encode()
    return struct.pack(">H", len(b)) + b


def nbt_compound(entries):
    """A nameless network NBT compound; entries: key -> str (string tag), bool (byte tag, as the game's client sends a toggle),
    float (float tag) or ('list',) (an empty list tag)."""
    out = b"\x0a"
    for k, v in entries.items():
        if isinstance(v, bool):
            out += b"\x01" + nbt_string(k) + (b"\x01" if v else b"\x00")
        elif isinstance(v, float):
            out += b"\x05" + nbt_string(k) + struct.pack(">f", v)
        elif isinstance(v, tuple):
            out += b"\x09" + nbt_string(k) + b"\x00" + struct.pack(">i", 0)
        else:
            out += b"\x08" + nbt_string(k) + nbt_string(v)
    return out + b"\x00"


def click(c, dialog_id, values=None):
    """ServerboundCustomClickActionPacket: the action id, then Optional<Tag> as the game writes it (javap -c on the packet's
    codec: optionalTagCodec wrapped in lengthPrefixed): a varint byte length, then a nameless NBT root, or a lone END byte (0)
    for no payload."""
    body = b"\x00" if values is None else nbt_compound(values)
    c.send(SB_CUSTOM_CLICK, string(dialog_id) + varint(len(body)) + body)


dialog_answers = {"left": [], "used": False}


def show_dialog(c, data, answer, forge):
    """--dialog: print what the dialog holds, then answer (and with --forge-dialog, abuse) it."""
    import re
    _, p = _varint_at(data, 0)        # Holder: 0 = a direct value follows
    try:
        d = nbt_nameless(data, p)[0]
    except Exception as e:
        print("bot: dialog unreadable (%s)" % e, flush=True)
        return
    print("bot: dialog nbt %s" % json.dumps(d, sort_keys=True, default=str)[:1500], flush=True)
    def aslist(v):   # the game writes a one-element list as the element itself
        return v if isinstance(v, list) else ([] if v is None else [v])
    inputs = aslist(d.get("inputs"))
    buttons = aslist(d.get("actions"))
    ids = [b.get("action", {}).get("id", "") for b in buttons]
    print("bot: dialog title=%s body=%s inputs=%s buttons=%s ids=%d" % (
        text_of(d.get("title")), [text_of(b.get("contents")) for b in aslist(d.get("body"))],
        ",".join("%s:%s" % (i.get("key"), i.get("type")) for i in inputs),
        ",".join(text_of(b.get("label")) for b in buttons), len(ids)), flush=True)
    queue = dialog_answers["left"]
    if answer is not None and not queue and not dialog_answers["used"]:
        queue.extend(answer.split("|"))   # several dialogs in a row: one answer for each
    dialog_answers["used"] = True
    if not queue or not ids:
        return
    button, _, rest = queue.pop(0).partition(":")
    values = {}
    for kv in filter(None, rest.split(";")):
        k, v = kv.split("=", 1)
        kind = next((i.get("type") for i in inputs if i.get("key") == k), "")
        if kind.endswith("number_range"):
            values[k] = float(v)
        elif kind.endswith("boolean") and v in ("true", "false"):
            values[k] = v == "true"    # a byte tag, as the game's client sends a toggle
        else:
            values[k] = v
    token = re.match(r"arbor:dialog/([0-9a-f]+)/", ids[0]).group(1)
    if forge:
        click(c, "arbor:dialog/%s/0" % ("0" * len(token)), values)           # a token that was never issued
        click(c, ids[0].rsplit("/", 1)[0] + "/99", values)                    # a button number out of range
        click(c, ids[0].rsplit("/", 1)[0] + "/x", values)                     # not a number
        bad = dict(values)
        for k in bad:
            bad[k] = "forged-value-not-allowed" if isinstance(bad[k], str) else 1e9
        click(c, ids[int(button)], bad)                                       # values the inputs do not allow
        click(c, ids[int(button)], {"__": ("list",)})                          # a payload without the expected keys
        click(c, ids[int(button)], None)                                      # no payload at all
        print("bot: forged dialog answers sent", flush=True)
    click(c, ids[int(button)], values)
    print("bot: answered dialog button %s with %s" % (button, values), flush=True)
    if forge:
        click(c, ids[int(button)], values)                                    # the same answer again
        print("bot: replayed the dialog answer", flush=True)


def act2(c, pos):
    """Cancellable events: a chat message the example mod drops, and breaking a protected block."""
    x, y, z = (int(v // 1) for v in pos)
    chat(c, "this message is forbidden")
    c.send(SB_PLAYER_ACTION, varint(0) + block_pos(x, y - 2, z) + b"\x01" + varint(3))
    print("bot: tried to break block %d, %d, %d and sent a forbidden chat" % (x, y - 2, z), flush=True)


def nbt_payload(data, pos, tag):
    """Decodes one NBT payload of the given tag type; returns (value, new position)."""
    if tag == 1:
        return struct.unpack(">b", data[pos:pos + 1])[0], pos + 1
    if tag == 2:
        return struct.unpack(">h", data[pos:pos + 2])[0], pos + 2
    if tag == 3:
        return struct.unpack(">i", data[pos:pos + 4])[0], pos + 4
    if tag == 4:
        return struct.unpack(">q", data[pos:pos + 8])[0], pos + 8
    if tag == 5:
        return struct.unpack(">f", data[pos:pos + 4])[0], pos + 4
    if tag == 6:
        return struct.unpack(">d", data[pos:pos + 8])[0], pos + 8
    if tag == 8:
        (n,) = struct.unpack(">H", data[pos:pos + 2])
        return data[pos + 2:pos + 2 + n].decode("utf-8", errors="replace"), pos + 2 + n
    if tag == 9:
        item_tag = data[pos]
        (n,) = struct.unpack(">i", data[pos + 1:pos + 5])
        pos += 5
        out = []
        for _ in range(n):
            v, pos = nbt_payload(data, pos, item_tag)
            out.append(v)
        return out, pos
    if tag == 10:
        out = {}
        while data[pos] != 0:
            t = data[pos]
            (n,) = struct.unpack(">H", data[pos + 1:pos + 3])
            key = data[pos + 3:pos + 3 + n].decode("utf-8", errors="replace")
            out[key], pos = nbt_payload(data, pos + 3 + n, t)
        return out, pos + 1
    raise ValueError("unsupported NBT tag %d" % tag)


def nbt_nameless(data, pos):
    """A network NBT root (tag type, no name)."""
    return nbt_payload(data, pos + 1, data[pos])


def text_of(component):
    """Plain text of a decoded text component (a string, or a compound with text/extra)."""
    if isinstance(component, str):
        return component
    if isinstance(component, dict):
        return str(component.get("text", "")) + "".join(text_of(c) for c in component.get("extra", []))
    return str(component)


def kick_reason(data):
    """The reason of a play-state disconnect packet, or a note when it cannot be read."""
    try:
        return text_of(nbt_nameless(data, 0)[0])
    except Exception as e:
        return "(unreadable: %s)" % e


def decode_stack(data, pos):
    """ItemStack.OPTIONAL_STREAM_CODEC: count varint (0 = empty), item varint, then the component
    patch: added varint, removed varint, (type varint + value) per added, type varint per removed.
    Returns (description, new position, complete): complete is False when an unknown component stopped it."""
    count, pos = _varint_at(data, pos)
    if count == 0:
        return None, pos, True
    item_id, pos = _varint_at(data, pos)
    added, pos = _varint_at(data, pos)
    removed, pos = _varint_at(data, pos)
    parts = []
    for _ in range(added):
        kind, pos = _varint_at(data, pos)
        name = COMPONENTS.get(kind)
        if name in ("custom_data", "custom_name", "item_name"):
            value, pos = nbt_nameless(data, pos)
            parts.append("%s=%s" % (name, value if name == "custom_data" else repr(text_of(value))))
        elif name == "item_model":
            n, pos = _varint_at(data, pos)
            parts.append("item_model=%s" % data[pos:pos + n].decode())
            pos += n
        elif name == "lore":
            n, pos = _varint_at(data, pos)
            lines = []
            for _ in range(n):
                value, pos = nbt_nameless(data, pos)
                lines.append(text_of(value))
            parts.append("lore=%s" % lines)
        elif name == "max_stack_size":
            v, pos = _varint_at(data, pos)
            parts.append("max_stack_size=%d" % v)
        else:
            parts.append("component#%d (not decoded)" % kind)
            return "%dx %s {%s}" % (count, ITEMS.get(item_id, "item#%d" % item_id), ", ".join(parts)), pos, False
    for _ in range(removed):
        kind, pos = _varint_at(data, pos)
        parts.append("removed component#%d" % kind)
    return "%dx %s {%s}" % (count, ITEMS.get(item_id, "item#%d" % item_id), ", ".join(parts)), pos, True


def print_stacks(pid, data):
    """--items: print the non-empty stacks of an item-carrying play packet."""
    try:
        if pid == CB_CONTAINER_CONTENT:
            cid, pos = _varint_at(data, 0)
            _state, pos = _varint_at(data, pos)
            n, pos = _varint_at(data, pos)
            for slot in range(n):
                text, pos, complete = decode_stack(data, pos)
                if text:
                    print("bot: container %d slot %d: %s" % (cid, slot, text), flush=True)
                if not complete:
                    return
            text, pos, _ = decode_stack(data, pos)
            if text:
                print("bot: container %d cursor: %s" % (cid, text), flush=True)
        elif pid == CB_CONTAINER_SLOT:
            cid, pos = _varint_at(data, 0)
            _state, pos = _varint_at(data, pos)
            (slot,) = struct.unpack(">h", data[pos:pos + 2])
            text, _, _ = decode_stack(data, pos + 2)
            print("bot: container %d slot %d set: %s" % (cid, slot, text or "empty"), flush=True)
        elif pid == CB_PLAYER_INVENTORY:
            slot, pos = _varint_at(data, 0)
            text, _, _ = decode_stack(data, pos)
            print("bot: inventory slot %d set: %s" % (slot, text or "empty"), flush=True)
        elif pid == CB_CURSOR_ITEM:
            text, _, _ = decode_stack(data, 0)
            print("bot: cursor set: %s" % (text or "empty"), flush=True)
    except (ValueError, IndexError, struct.error) as e:
        print("bot: could not decode item packet %d: %s" % (pid, e), flush=True)


def answer_pack(c, data, pack_response_id):
    """A resource pack push (same layout in both states): UUID, url, sha1 hash, required bool, optional
    prompt. Prints it, optionally fetches the file and checks the hash, and answers like a client that
    accepts: ACCEPTED, DOWNLOADED, SUCCESSFULLY_LOADED."""
    uid = data[:16]
    n, pos = _varint_at(data, 16)
    url = data[pos:pos + n].decode()
    pos += n
    n, pos = _varint_at(data, pos)
    sha1 = data[pos:pos + n].decode()
    pos += n
    required = bool(data[pos])
    print("bot: resource pack push: url=%s sha1=%s required=%s" % (url, sha1, required), flush=True)
    if "--fetch-pack" in sys.argv:
        import urllib.request
        body = urllib.request.urlopen(url, timeout=10).read()
        got = hashlib.sha1(body).hexdigest()
        print("bot: resource pack fetched: %d bytes, sha1 %s (%s)" % (len(body), got, "matches" if got == sha1 else "MISMATCH"), flush=True)
    for action in (PACK_ACCEPTED, PACK_DOWNLOADED, PACK_LOADED):
        c.send(pack_response_id, uid + varint(action))


def read_string(data, pos):
    """FriendlyByteBuf.readUtf: varint byte length, UTF-8 bytes; returns (text, new position)."""
    n, pos = _varint_at(data, pos)
    return data[pos:pos + n].decode("utf-8", errors="replace"), pos + n


def print_display_packet(pid, data):
    """Boss bar (uuid, operation varint: ADD 0 / REMOVE 1 / PROGRESS 2 / NAME 3 / STYLE 4 / PROPERTIES 5;
    ADD = component NBT, float, color varint, overlay varint, flags byte), set_objective (name string, method
    byte 0 add / 1 remove / 2 change, then component NBT + render type varint), set_display_objective (slot
    varint, name string), set_score (owner string, objective string, score varint), reset_score (owner string)."""
    if pid == CB_BOSS_EVENT:
        op, p = _varint_at(data, 16)
        if op == 0:
            title, p = nbt_nameless(data, p)
            (progress,) = struct.unpack(">f", data[p:p + 4])
            color, p = _varint_at(data, p + 4)
            overlay, p = _varint_at(data, p)
            print("bot: boss bar add '%s' progress %.2f color %d overlay %d" % (text_of(title), progress, color, overlay), flush=True)
        elif op == 1:
            print("bot: boss bar remove", flush=True)
        elif op == 2:
            print("bot: boss bar progress %.2f" % struct.unpack(">f", data[p:p + 4]), flush=True)
        elif op == 3:
            print("bot: boss bar name '%s'" % text_of(nbt_nameless(data, p)[0]), flush=True)
        else:
            print("bot: boss bar operation %d" % op, flush=True)
    elif pid == CB_SET_OBJECTIVE:
        name, p = read_string(data, 0)
        method = data[p]
        title = text_of(nbt_nameless(data, p + 1)[0]) if method in (0, 2) else ""
        print("bot: objective '%s' method %d title '%s'" % (name, method, title), flush=True)
    elif pid == CB_SET_DISPLAY_OBJECTIVE:
        slot, p = _varint_at(data, 0)
        print("bot: display slot %d objective '%s'" % (slot, read_string(data, p)[0]), flush=True)
    elif pid == CB_SET_SCORE:
        owner, p = read_string(data, 0)
        objective, p = read_string(data, p)
        score, _ = _varint_at(data, p)
        print("bot: score '%s' = %d in '%s'" % (owner, score, objective), flush=True)
    elif pid == CB_OPEN_SCREEN:
        container, p = _varint_at(data, 0)
        menu_type, p = _varint_at(data, p)
        title = nbt_nameless(data, p)[0]
        # a menu title is a translatable component ({translate: "container.chest"}); print its key
        shown = title.get("translate", text_of(title)) if isinstance(title, dict) else text_of(title)
        print("bot: open screen container %d type %d title '%s'" % (container, menu_type, shown), flush=True)
    elif pid == CB_RESET_SCORE:
        print("bot: score reset '%s'" % read_string(data, 0)[0], flush=True)


commands_tree = {"data": None}  # the last ClientboundCommandsPacket body


def run_cue(c, cue, entities, args=(), pos=None):
    """--events mode: the console tells the bot what to do with `tellraw ArborBot "arbor-cue <name>"`."""
    global use_sequence
    if cue == "respawn":
        # ServerboundClientCommandPacket: Action varint, PERFORM_RESPAWN = 0
        c.send(SB_CLIENT_COMMAND, varint(0))
        print("bot: sent respawn request", flush=True)
    elif cue == "use":
        # ServerboundUseItemPacket: hand varint (MAIN_HAND 0), sequence varint, yRot float, xRot float
        use_sequence += 1
        c.send(SB_USE_ITEM, varint(0) + varint(use_sequence) + struct.pack(">ff", 0.0, 0.0))
        print("bot: used the item in the main hand", flush=True)
    elif cue == "useon":
        # ServerboundUseItemOnPacket as in act(): hand, BlockHitResult (top face), sequence
        use_sequence += 1
        x, y, z = (int(v // 1) + int(d.strip("\"'")) for v, d in zip(pos, args))
        c.send(SB_USE_ITEM_ON, varint(0) + block_pos(x, y, z) + varint(1) + struct.pack(">fff", 0.5, 1.0, 0.5)
               + b"\x00\x00" + varint(use_sequence))
        print("bot: used the block at %d, %d, %d" % (x, y, z), flush=True)
    elif cue == "stopbreak":
        # `stopbreak <dx> <dy> <dz>`: STOP_DESTROY_BLOCK at that offset (a survival break is `break`, a pause, then this)
        x, y, z = (int(v // 1) + int(d.strip("\"'")) for v, d in zip(pos, args[:3]))
        c.send(SB_PLAYER_ACTION, varint(3) + block_pos(x, y, z) + b"\x01" + varint(41))
        print("bot: finished the dig at %d, %d, %d" % (x, y, z), flush=True)
    elif cue == "break":
        # `break <dx> <dy> <dz> [seconds]`: break the block at that offset from the bot's feet (ServerboundPlayerActionPacket:
        # START_DESTROY_BLOCK 0, then STOP_DESTROY_BLOCK 3 after the given seconds, for a survival break that takes time)
        x, y, z = (int(v // 1) + int(d.strip("\"'")) for v, d in zip(pos, args[:3]))
        wait = float(args[3].strip("\"'")) if len(args) > 3 else 0.0
        c.send(SB_PLAYER_ACTION, varint(0) + block_pos(x, y, z) + b"\x01" + varint(40))
        if wait > 0:
            time.sleep(wait)
            c.send(SB_PLAYER_ACTION, varint(3) + block_pos(x, y, z) + b"\x01" + varint(41))
        print("bot: broke the block at %d, %d, %d" % (x, y, z), flush=True)
    elif cue == "cmd":
        # a chat command typed as the player: `arbor-cue cmd pets rename Fido` runs /pets rename Fido
        line = " ".join(args).strip("\"'")
        c.send(SB_CHAT_COMMAND, string(line))
        print("bot: ran /%s" % line, flush=True)
    elif cue == "suggest":
        # tab completion: ServerboundCommandSuggestionPacket (transaction id varint, command string)
        line = " ".join(args).strip("\"'").replace("~", " ")  # the cue loses a trailing space, so `~` stands for it
        c.send(SB_COMMAND_SUGGESTION, varint(7) + string(line))
        print("bot: asked for suggestions of '%s'" % line, flush=True)
    elif cue == "tree":
        # the last command tree the server sent (ClientboundCommandsPacket): which of the given words are
        # in it as a node name or a string (literals are length-prefixed strings in the packet)
        words = [w.strip("\"'") for w in args]
        tree = commands_tree["data"]
        found = [w for w in words if tree and (bytes([len(w)]) + w.encode()) in tree]
        print("bot: command tree has %s" % (",".join(found) or "none"), flush=True)
        print("bot: command tree lacks %s" % (",".join(w for w in words if w not in found) or "none"), flush=True)
    elif cue == "interact":
        if not entities:
            print("bot: no entity to interact with", flush=True)
            return
        # ServerboundInteractPacket: entity id varint, hand varint, location (Vec3 low-precision codec:
        # a single 0 byte is the zero vector), usingSecondaryAction bool
        c.send(SB_INTERACT, varint(entities[-1]) + varint(0) + b"\x00" + b"\x00")
        print("bot: interacted with entity %d" % entities[-1], flush=True)


use_sequence = 20


def main():
    flags = [a for a in sys.argv[1:] if a.startswith("--")]
    argv = [a for a in sys.argv[1:] if not a.startswith("--")]
    port = int(argv[0])
    name = argv[1] if len(argv) > 1 else "ArborBot"
    stay = float(argv[2]) if len(argv) > 2 else 5
    do_act = "--act" in flags
    do_place = "--place" in flags
    go_back = "--back" in flags
    events = "--events" in flags
    entities = []
    model_parts = {}  # entity id -> display type of block/item display entities seen (packet-only models)
    holograms = set()  # entity ids of text_display entities seen (packet-only holograms)
    options = dict(f[2:].split("=", 1) for f in flags if "=" in f)
    set_cmd = options.get("set-cmd", "mark")
    back_cmd = options.get("back-cmd", "back")
    c = Conn(port)
    c.send(SB_INTENTION, varint(PROTOCOL) + string("127.0.0.1") + struct.pack(">H", port) + varint(2))
    c.send(SB_HELLO, string(name) + offline_uuid(name))

    state = "login"
    while state == "login":
        pid, data = c.recv()
        if pid == CB_LOGIN_COMPRESSION:
            c.threshold = _varint_at(data, 0)[0]
        elif pid == CB_LOGIN_FINISHED:
            c.send(SB_LOGIN_ACK)
            state = "configuration"
        elif pid == CB_LOGIN_DISCONNECT:
            sys.exit("login refused: " + data.decode(errors="replace"))
    print("bot: logged in, configuring", flush=True)

    while state == "configuration":
        pid, data = c.recv()
        if pid == CB_CFG_KNOWN_PACKS:
            c.send(SB_CFG_KNOWN_PACKS, varint(0))  # know none: server sends full registry data
        elif pid == CB_CFG_KEEPALIVE:
            c.send(SB_CFG_KEEPALIVE, data)
        elif pid == CB_CFG_PING:
            c.send(SB_CFG_PONG, data)
        elif pid == CB_CFG_PACK_PUSH:
            answer_pack(c, data, SB_CFG_PACK)
        elif pid == CB_CFG_FINISH:
            c.send(SB_CFG_FINISH)
            state = "play"
        elif pid == CB_CFG_DISCONNECT:
            sys.exit("configuration refused: " + data.decode(errors="replace"))
    print("bot: in play state", flush=True)

    end = time.time() + stay
    c.sock.settimeout(1)
    pos, acted_at, acted2, loaded_at = None, None, False, 0.0
    placed = False
    home, going_home, asked_again, home_again_at, changed_dimension = None, False, False, None, False
    run_cmd, ran_at = options.get("run"), None
    forged = "--forge-ui" not in flags
    suggest_line, suggested = options.get("suggest"), False
    while time.time() < end:
        if suggest_line and pos and not suggested and time.time() > loaded_at + 3:
            c.send(SB_COMMAND_SUGGESTION, varint(7) + string(suggest_line.replace("~", " ")))
            suggested = True
            print("bot: asked for suggestions of '%s'" % suggest_line.replace("~", " "), flush=True)
        if run_cmd and pos and ran_at is None and time.time() > loaded_at + 2:
            c.send(SB_CHAT_COMMAND, string(run_cmd))
            ran_at = time.time()
            print("bot: ran /%s" % run_cmd, flush=True)
        if not forged and pos and time.time() > loaded_at + 3:
            forge_ui(c)
            forged = True
        if do_place and acted2 and not placed and time.time() > acted_at + PLACE_AFTER:
            place(c, pos)
            placed = True
        if home_again_at and time.time() > home_again_at:
            c.send(SB_CHAT_COMMAND, string(back_cmd))
            print("bot: ran /%s again" % back_cmd, flush=True)
            home_again_at = None
        if do_act and pos and acted_at is None and time.time() > loaded_at + 1:
            act(c, pos)
            acted_at = time.time()
        if do_act and acted_at and not acted2 and time.time() > acted_at + 1.5:
            act2(c, pos)
            acted2 = True
        try:
            pid, data = c.recv()
        except socket.timeout:
            continue
        if pid == CB_PLAY_KEEPALIVE:
            c.send(SB_PLAY_KEEPALIVE, data)
        elif pid == CB_PLAY_DISCONNECT:
            sys.exit("bot: kicked by the server after %.0f s: %s" % (time.time() - c.connected_at, kick_reason(data)))
        elif pid == CB_PLAY_PACK_PUSH:
            answer_pack(c, data, SB_PLAY_PACK)
        elif pid in (CB_CONTAINER_CONTENT, CB_CONTAINER_SLOT, CB_CURSOR_ITEM, CB_PLAYER_INVENTORY):
            if "--items" in flags:
                print_stacks(pid, data)
        elif pid == CB_PLAYER_POSITION:
            # ClientboundPlayerPositionPacket: teleport id varint, then PositionMoveRotation
            # (position Vec3 = 3 doubles, delta Vec3, yRot float, xRot float), then relative flags.
            tid, p = _varint_at(data, 0)
            first = pos is None
            pos = struct.unpack(">ddd", data[p:p + 24])
            rot = data[p + 48:p + 56]
            # 26.3's ServerboundAcceptTeleportationPacket: id varint, x/y/z doubles, yRot/xRot floats
            c.send(SB_ACCEPT_TELEPORT, varint(tid) + struct.pack(">ddd", *pos) + rot)
            if first:
                home = pos  # the bot spawns where it left: at its saved spot in the second run
                c.send(SB_PLAYER_LOADED)
                loaded_at = time.time()
                print("bot: spawned at %.1f, %.1f, %.1f" % pos, flush=True)
                if "--mark" in flags:
                    c.send(SB_CHAT_COMMAND, string(back_cmd))   # nothing saved yet: the mod says so
                    c.send(SB_CHAT_COMMAND, string(set_cmd))
            else:
                print("bot: teleported to %.1f, %.1f, %.1f" % pos, flush=True)
                distance = sum((a - b) ** 2 for a, b in zip(pos, home)) ** 0.5
                if go_back and (distance > 5 or changed_dimension) and not going_home:
                    # moved away by the console (or to another dimension): go back
                    # (ARBOR_BOT_HOME_DELAY seconds later, so an observer sampling once a tick sees the
                    # bot away; the default 0 keeps the proven timing of check.sh)
                    time.sleep(float(os.environ.get("ARBOR_BOT_HOME_DELAY", "0")))
                    c.send(SB_CHAT_COMMAND, string(back_cmd))
                    going_home = True
                    print("bot: ran /%s" % back_cmd, flush=True)
                elif go_back and going_home and distance < 1:
                    print("bot: back at the saved spot at %.1f, %.1f, %.1f" % pos, flush=True)
                    going_home = False
                    if not asked_again:
                        home_again_at = time.time() + 3
                        asked_again = True
            changed_dimension = False
        elif pid in (CB_SYSTEM_CHAT, CB_PLAYER_CHAT):
            # the text is inside an NBT text component / the chat body; print the readable part
            text = "".join(ch for ch in data.decode("utf-8", errors="replace") if ch.isprintable()).strip()
            kind = "reply" if pid == CB_SYSTEM_CHAT else "player chat"
            print("bot: got %s: %s" % (kind, text), flush=True)
            if pid == CB_SYSTEM_CHAT:
                try:
                    print("bot: chat component: %s" % json.dumps(nbt_nameless(data, 0)[0], sort_keys=True, default=str), flush=True)
                except Exception as e:  # a component this decoder cannot read must not stop the bot
                    print("bot: chat component unreadable (%s)" % e, flush=True)
            if events and "arbor-cue " in text:
                cue = text.split("arbor-cue ", 1)[1].split()[0].strip('"\'')
                if cue == "leave":
                    end = 0
                else:
                    run_cue(c, cue, entities, text.split("arbor-cue ", 1)[1].split()[1:], pos)
        elif pid == CB_SHOW_DIALOG and "--dialog" in flags:
            show_dialog(c, data, options.get("answer-dialog"), "--forge-dialog" in flags)
        elif pid == CB_COMMANDS:
            commands_tree["data"] = data
        elif pid == CB_COMMAND_SUGGESTIONS:
            # transaction id, range start, range length, count, then each: text string, tooltip bool (+ component)
            p = 0
            _, p = _varint_at(data, p)
            _, p = _varint_at(data, p)
            _, p = _varint_at(data, p)
            count, p = _varint_at(data, p)
            words = []
            for _ in range(count):
                word, p = read_string(data, p)
                words.append(word)
                has_tip = data[p]
                p += 1
                if has_tip:
                    break  # a tooltip component: not decoded (Arbor's choices have none)
            print("bot: suggestions: %s" % ",".join(words), flush=True)
        elif pid in (CB_OPEN_SCREEN, CB_BOSS_EVENT, CB_RESET_SCORE, CB_SET_DISPLAY_OBJECTIVE, CB_SET_OBJECTIVE, CB_SET_SCORE) and events:
            print_display_packet(pid, data)
        elif pid == CB_CHUNK_BATCH_FINISHED and events:
            c.send(SB_CHUNK_BATCH_RECEIVED, struct.pack(">f", 10.0))
        elif pid == CB_ADD_ENTITY and events:
            # ClientboundAddEntityPacket.write (javap): entity id varint, UUID (16 bytes), entity type (registry
            # id varint), ... Only pigs are kept: dropped items and other entities come and go around the bot.
            eid, p = _varint_at(data, 0)
            etype, _ = _varint_at(data, p + 16)
            if etype == ENTITY_TYPE_PIG:
                entities.append(eid)
                print("bot: entity %d added (pig)" % eid, flush=True)
            elif etype in ENTITY_TYPE_MODEL_PARTS:
                model_parts[eid] = ENTITY_TYPE_MODEL_PARTS[etype]
                _, q = _varint_at(data, p + 16)
                x, y, z = struct.unpack(">ddd", data[q:q + 24])
                print("bot: model part %d added (%s) at %.1f %.1f %.1f" % (eid, model_parts[eid], x, y, z), flush=True)
            elif etype == ENTITY_TYPE_TEXT_DISPLAY:
                holograms.add(eid)
                _, q = _varint_at(data, p + 16)
                x, y, z = struct.unpack(">ddd", data[q:q + 24])
                print("bot: hologram %d added at %.1f %.1f %.1f" % (eid, x, y, z), flush=True)
        elif pid == CB_SET_ENTITY_DATA and events:
            # ClientboundSetEntityDataPacket: entity id varint, then (index byte, serializer varint, value) until 0xff.
            # Only the hologram's text is read: the printable characters of the packet (its text is an NBT string).
            eid, p = _varint_at(data, 0)
            if eid in model_parts:
                print("bot: model part %d data (%d bytes)" % (eid, len(data) - p), flush=True)
            if eid in holograms:
                text = "".join(ch for ch in data[p:].decode("latin-1") if ch.isprintable()).strip()
                print("bot: hologram %d data: %s" % (eid, text), flush=True)
        elif pid == CB_SOUND and events:
            ref, p = _varint_at(data, 0)
            if ref == 0:
                name, p = read_string(data, p)
                has_range = data[p]
                p += 1 + (4 if has_range else 0)
            else:
                name = SOUND_NAMES.get(ref - 1, "id%d" % (ref - 1))
            source, p = _varint_at(data, p)
            x, y, z = [v / 8.0 for v in struct.unpack(">iii", data[p:p + 12])]
            volume, pitch = struct.unpack(">ff", data[p + 12:p + 20])
            if not name.startswith("id"):  # the world's own sounds (footsteps, ambience) are not the proof's business
                print("bot: sound %s source %d at %.1f %.1f %.1f volume %.2f pitch %.2f" % (name, source, x, y, z, volume, pitch), flush=True)
        elif pid == CB_LEVEL_PARTICLES and events:
            ptype, p = _varint_at(data, 0)
            if ptype in PARTICLE_NAMES:
                x, y, z = struct.unpack(">ddd", data[p + 2:p + 26])
                dx, dy, dz, sx, sy, sz = struct.unpack(">ffffff", data[p + 26:p + 50])
                count, _ = _varint_at(data, p + 50)
                print("bot: particles %s x%d at %.1f %.1f %.1f spread %.2f speed %.2f" % (PARTICLE_NAMES[ptype], count, x, y, z, dx, sx), flush=True)
        elif pid == CB_TELEPORT_ENTITY and events:
            eid, p = _varint_at(data, 0)
            if eid in model_parts:
                x, y, z = struct.unpack(">ddd", data[p:p + 24])
                print("bot: model part %d teleported to %.1f %.1f %.1f" % (eid, x, y, z), flush=True)
        elif pid == CB_REMOVE_ENTITIES and events:
            count, p = _varint_at(data, 0)
            ids = []
            for _ in range(count):
                n, p = _varint_at(data, p)
                ids.append(n)
            parts_gone = [str(n) for n in ids if n in model_parts]
            if parts_gone:
                for n in ids:
                    model_parts.pop(n, None)
                print("bot: model part %s removed" % ",".join(parts_gone), flush=True)
            gone = [str(n) for n in ids if n in holograms]
            if gone:
                holograms.difference_update(ids)
                print("bot: hologram %s removed" % ",".join(gone), flush=True)
        elif pid == CB_RESPAWN:
            print("bot: respawn packet (dimension change)", flush=True)
            changed_dimension = True
            c.send(SB_PLAYER_LOADED)
        elif pid in (CB_SET_TITLE, CB_SET_SUBTITLE):
            text = "".join(ch for ch in data.decode("utf-8", errors="replace") if ch.isprintable()).strip()
            print("bot: got %s: %s" % ("title" if pid == CB_SET_TITLE else "subtitle", text), flush=True)
        elif pid == CB_BLOCK_UPDATE and acted_at:
            # ClientboundBlockUpdatePacket: BlockPos long, block state id varint
            (v,) = struct.unpack(">Q", data[:8])
            state, _ = _varint_at(data, 8)
            print("bot: block update at %d, %d, %d -> state %d" % (*unpack_block_pos(v), state), flush=True)
    c.sock.close()
    print("bot: left", flush=True)


if __name__ == "__main__":
    main()
