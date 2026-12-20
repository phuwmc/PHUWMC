"""Tiny RCON client: runs each argument as a server command and prints the reply."""
import socket
import struct
import sys
import time


def send(sock, request_id, kind, body):
    data = struct.pack("<ii", request_id, kind) + body.encode("utf-8") + b"\x00\x00"
    sock.sendall(struct.pack("<i", len(data)) + data)


def receive(sock):
    raw = b""
    while len(raw) < 4:
        chunk = sock.recv(4 - len(raw))
        if not chunk:
            raise ConnectionError("the server closed the RCON connection")
        raw += chunk
    length = struct.unpack("<i", raw)[0]
    data = b""
    while len(data) < length:
        chunk = sock.recv(length - len(data))
        if not chunk:
            raise ConnectionError("the server closed the RCON connection")
        data += chunk
    request_id, _kind = struct.unpack("<ii", data[:8])
    return request_id, data[8:-2].decode("utf-8", "replace")


def main():
    password = sys.argv[1]
    port = int(__import__("os").environ.get("RCON_PORT", "25575"))
    with socket.create_connection(("127.0.0.1", port), timeout=30) as sock:
        send(sock, 1, 3, password)
        if receive(sock)[0] == -1:
            print("RCON login failed")
            sys.exit(1)
        for i, command in enumerate(sys.argv[2:], start=2):
            if command.startswith("sleep:"):
                time.sleep(float(command[6:]))
                continue
            send(sock, i, 2, command)
            _, reply = receive(sock)
            print("> " + command)
            print(reply)
            sys.stdout.flush()


if __name__ == "__main__":
    main()
