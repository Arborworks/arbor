"""Writes a client servers.dat (uncompressed NBT, as ServerList.load reads it with NbtIo.read) holding one
server entry, so the real client's --quickPlayMultiplayer join finds it (QuickPlay.joinMultiplayerWorld calls
ServerList.get(address)) with its resource pack policy set: acceptTextures 1b = ENABLED (no prompt screen),
0b = DISABLED. Names from javap of ServerData.read and ServerData$ServerPackStatus.FIELD_CODEC.

Usage: python3 -I write-servers-dat.py <servers.dat> <host:port> <accept 1|0>
"""
import struct, sys


def nbt_string(s):
    b = s.encode("utf-8")
    return struct.pack(">H", len(b)) + b


def main():
    path, address, accept = sys.argv[1], sys.argv[2], int(sys.argv[3])
    entry = (b"\x08" + nbt_string("name") + nbt_string("Arbor test server")
             + b"\x08" + nbt_string("ip") + nbt_string(address)
             + b"\x01" + nbt_string("acceptTextures") + bytes([1 if accept else 0])
             + b"\x00")
    root = b"\x0a" + nbt_string("") + b"\x09" + nbt_string("servers") + b"\x0a" + struct.pack(">i", 1) + entry + b"\x00"
    with open(path, "wb") as f:
        f.write(root)


if __name__ == "__main__":
    main()
