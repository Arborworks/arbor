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


if __name__ == "__main__":
    unittest.main()
