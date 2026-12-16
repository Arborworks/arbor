"""Unit tests of scripts/join_bot.py's connection diagnostics: python3 -I scripts/test_join_bot.py

A bot that is dropped by the server must say so with what it knows (how long it was connected, the id of the last packet,
the reason of a disconnect packet), so a failed run can be told from a bot bug. No game server needed."""
import importlib.util, os, socket, struct, sys, unittest

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("join_bot", os.path.join(HERE, "join_bot.py"))
join_bot = importlib.util.module_from_spec(spec)
spec.loader.exec_module(join_bot)


def packet(pid, body=b""):
    inner = join_bot.varint(pid) + body
    return join_bot.varint(len(inner)) + inner


def pair():
    a, b = socket.socketpair()
    conn = join_bot.Conn.__new__(join_bot.Conn)
    conn.sock, conn.threshold, conn.buf = a, -1, bytearray()
    conn.connected_at, conn.last_pid = join_bot.time.time(), None
    return conn, b


class ConnectionDiagnostics(unittest.TestCase):
    def test_eof_names_the_last_packet(self):
        conn, server = pair()
        server.sendall(packet(116, b"x"))
        server.close()
        self.assertEqual(conn.recv()[0], 116)
        with self.assertRaises(EOFError) as caught:
            conn.recv()
        self.assertIn("last packet id 116", str(caught.exception))
        self.assertIn("server closed the connection after", str(caught.exception))

    def test_a_reset_is_a_close_too(self):
        conn, server = pair()
        server.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
        server.close()   # SO_LINGER 0: the close sends a reset
        with self.assertRaises(EOFError) as caught:
            conn.recv()
        self.assertIn("last packet id None", str(caught.exception))

    def test_kick_reason_reads_a_text_component(self):
        # nameless NBT string tag (type 8, length, bytes): the reason "Timed out" as a plain string component
        text = b"Timed out"
        self.assertEqual(join_bot.kick_reason(bytes([8]) + struct.pack(">H", len(text)) + text), "Timed out")

    def test_kick_reason_survives_garbage(self):
        self.assertIn("unreadable", join_bot.kick_reason(b"\xff\xff"))


class DigCues(unittest.TestCase):
    """ServerboundPlayerActionPacket.Action in 26.3: START_DESTROY_BLOCK 0, CHANGE_DESTROY_DIRECTION 1, ABORT_DESTROY_BLOCK 2,
    STOP_DESTROY_BLOCK 3. A dig ended with 2 is cancelled: the block stays, and only a survival dig shows it."""

    def actions(self, cue, *args):
        sent = []

        class Recorder:
            def send(self, packet_id, payload=b""):
                sent.append((packet_id, payload[0], payload[1:9]))

        join_bot.run_cue(Recorder(), cue, [], args, (1.5, -60.0, 3.5))
        self.assertTrue(all(pid == join_bot.SB_PLAYER_ACTION and where == join_bot.block_pos(2, -60, 3) for pid, _, where in sent))
        return [action for _, action, _ in sent]

    def test_a_timed_break_starts_and_finishes(self):
        self.assertEqual(self.actions("break", "1", "0", "0", "0.01"), [0, 3])

    def test_an_instant_break_only_starts(self):
        self.assertEqual(self.actions("break", "1", "0", "0"), [0])

    def test_stopbreak_finishes(self):
        self.assertEqual(self.actions("stopbreak", "1", "0", "0"), [3])


if __name__ == "__main__":
    unittest.main()
