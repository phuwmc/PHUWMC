"""Minimal Minecraft server list ping. Prints the JSON status the server returns."""
import json
import socket
import struct
import sys


def varint(value):
    out = b""
    while True:
        byte = value & 0x7F
        value >>= 7
        out += struct.pack("B", byte | (0x80 if value else 0))
        if not value:
            return out


def read_varint(sock):
    result = 0
    for i in range(5):
        byte = sock.recv(1)[0]
        result |= (byte & 0x7F) << (7 * i)
        if not byte & 0x80:
            return result
    raise ValueError("varint too long")


def packet(data):
    return varint(len(data)) + data


def ping(host="127.0.0.1", port=25565):
    with socket.create_connection((host, port), timeout=10) as sock:
        host_bytes = host.encode()
        # packet id 0, protocol version 0 (any works for a status request), address, port, next state 1 (status)
        handshake = varint(0) + varint(0) + varint(len(host_bytes)) + host_bytes + struct.pack(">H", port) + varint(1)
        sock.sendall(packet(handshake))
        sock.sendall(packet(varint(0)))
        read_varint(sock)  # packet length
        read_varint(sock)  # packet id
        length = read_varint(sock)
        data = b""
        while len(data) < length:
            chunk = sock.recv(length - len(data))
            if not chunk:
                break
            data += chunk
        return json.loads(data.decode("utf-8"))


if __name__ == "__main__":
    status = ping()
    if "favicon" in status and "--favicon" not in sys.argv:
        status["favicon"] = "<present, %d chars>" % len(status["favicon"])
    print(json.dumps(status, indent=1))
    sys.exit(0)
