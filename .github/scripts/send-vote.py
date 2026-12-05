#!/usr/bin/env python3
"""Sends one vote the way a vote site does (Votifier v2 with a token, or v1 with the RSA
public key), and prints the server's reply. Used by the CI tests.

  send-vote.py v2 <port> <token>       <service> <username> <timestamp>
  send-vote.py v1 <port> <public.key>  <service> <username> <timestamp>
"""
import base64, hashlib, hmac, json, socket, struct, subprocess, sys, tempfile, os

mode, port, secret, service, username, timestamp = sys.argv[1:7]
s = socket.create_connection(("127.0.0.1", int(port)), timeout=5)
greeting = b""
while not greeting.endswith(b"\n"):
    chunk = s.recv(1)
    if not chunk:
        break
    greeting += chunk
parts = greeting.decode().split()
print("greeting:", greeting.decode().strip())
if mode == "v2":
    payload = json.dumps({"serviceName": service, "username": username, "address": "127.0.0.1",
                          "timestamp": int(timestamp), "challenge": parts[2]})
    sig = base64.b64encode(hmac.new(secret.encode(), payload.encode(), hashlib.sha256).digest()).decode()
    body = json.dumps({"payload": payload, "signature": sig}).encode()
    s.sendall(struct.pack(">HH", 0x733A, len(body)) + body)
    reply = b""
    try:
        while not reply.endswith(b"\n"):
            chunk = s.recv(1024)
            if not chunk:
                break
            reply += chunk
    except socket.timeout:
        pass
    print("reply:", reply.decode().strip())
else:
    key = open(secret).read().strip()
    pem = "-----BEGIN PUBLIC KEY-----\n" + "\n".join(key[i:i + 64] for i in range(0, len(key), 64)) + "\n-----END PUBLIC KEY-----\n"
    with tempfile.TemporaryDirectory() as d:
        open(os.path.join(d, "pub.pem"), "w").write(pem)
        plain = ("VOTE\n%s\n%s\n127.0.0.1\n%s\n" % (service, username, timestamp)).encode()
        open(os.path.join(d, "in"), "wb").write(plain)
        subprocess.run(["openssl", "pkeyutl", "-encrypt", "-pubin", "-inkey", os.path.join(d, "pub.pem"),
                        "-pkeyopt", "rsa_padding_mode:pkcs1", "-in", os.path.join(d, "in"), "-out", os.path.join(d, "out")],
                       check=True)
        block = open(os.path.join(d, "out"), "rb").read()
    print("v1 block:", len(block), "bytes")
    s.sendall(block)
    print("reply: (v1 has none)")
s.close()
