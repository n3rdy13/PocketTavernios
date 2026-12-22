"""Pretends to be KoboldCpp so the simulator test can hold a conversation."""
import json
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

REPLY = '*She taps the brass.* "Always, for you." *The beam swings out over the water and comes back slower than it should.*'


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        self.reply({"result": "test/lighthouse-7b"})

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length", 0)))
        if not self.path.endswith("/stream"):
            return self.reply({"success": True})
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.end_headers()
        for word in REPLY.split(" "):
            self.wfile.write(f"event: message\ndata: {json.dumps({'token': word + ' '})}\n\n".encode())
            self.wfile.flush()
            time.sleep(0.05)

    def reply(self, value):
        body = json.dumps(value).encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


ThreadingHTTPServer(("127.0.0.1", 5001), Handler).serve_forever()
