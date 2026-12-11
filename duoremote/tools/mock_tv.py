#!/usr/bin/env python3
"""A stand-in for mahitTV's Phone Remote (free-my-tv/app/src/io/freemytv/PhoneRemote.java), for the simulator.

Same routes and answers: POST /<secret>/<key> -> 204 (400 for an unknown key), POST /<secret>/text -> 204,
a wrong secret -> 404. Plus GET /<secret>/screen -> a JPEG of mahitTV's home screen, the endpoint mirror mode
asks for (docs/02a §5); --no-screen answers 404 there, like today's mahitTV.

    python3 tools/mock_tv.py              # prints the address to paste into Duo Remote
    python3 tools/mock_tv.py --no-screen

The secret is made up on each run and only opens this stand-in; never paste the real TV's address anywhere but
the app.
"""
import argparse
import os
import secrets
import socket
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

KEYS = {"up", "down", "left", "right", "ok", "hold", "enter", "back", "home", "play", "volup", "voldown", "mute"}
HERE = os.path.dirname(os.path.abspath(__file__))


def lan_address():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("192.168.0.1", 9))  # no packet is sent; this picks the interface a LAN address would use
        return s.getsockname()[0]
    finally:
        s.close()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=7070)
    ap.add_argument("--no-screen", action="store_true", help="answer 404 for /screen, like today's mahitTV")
    args = ap.parse_args()

    secret = secrets.token_hex(16)
    with open(os.path.join(HERE, "sample-tv-screen.jpg"), "rb") as f:
        frame = f.read()

    class Handler(BaseHTTPRequestHandler):
        def route(self):
            parts = self.path.split("?")[0].strip("/").split("/")
            if not parts or parts[0] != secret:
                return None
            return parts[1] if len(parts) == 2 else ("" if len(parts) == 1 else None)

        def answer(self, status, body=b"", kind="text/plain"):
            self.send_response(status)
            self.send_header("Content-Type", kind)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            r = self.route()
            if r == "screen" and not args.no_screen:
                self.answer(200, frame, "image/jpeg")
            elif r == "":
                self.answer(200, b"<p>mock mahitTV</p>", "text/html")
            else:
                self.answer(404)

        def do_POST(self):
            r = self.route()
            length = int(self.headers.get("Content-Length") or 0)
            body = self.rfile.read(min(length, 1024)).decode("utf-8", "replace")
            if r is None or r == "":
                self.answer(404)
            elif r == "text":
                print(f"TV typed: {body!r}", flush=True)
                self.answer(204)
            elif r in KEYS:
                print(f"TV key: {r}", flush=True)
                self.answer(204)
            else:
                self.answer(400)

        def log_message(self, *a):
            pass  # keys are printed above; the paths hold the secret

    host = lan_address()
    server = ThreadingHTTPServer((host, args.port), Handler)
    print(f"mock mahitTV at http://{host}:{args.port}/{secret}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
