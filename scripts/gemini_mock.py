"""Local Gemini protocol fixture. Run with python scripts/gemini_mock.py [port]."""
import json
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit

MODEL = "models/gemini-mock"
SIGNATURE = "c2lnbmVkLXRlc3Q="
BASE = "/v1beta/"


class Handler(BaseHTTPRequestHandler):
    def reply(self, code, payload, stream=False):
        body = json.dumps(payload)
        if stream:
            body = "data: " + body + "\n\n"
        data = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", "text/event-stream" if stream else "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def authorized(self):
        if self.headers.get("x-goog-api-key") == "mock-key":
            return True
        self.reply(403, {"error": {"message": "Use mock-key"}})
        return False

    def do_GET(self):
        if not self.authorized():
            return
        if urlsplit(self.path).path != BASE + "models":
            return self.reply(404, {})
        self.reply(200, {"models": [{"name": MODEL, "supportedGenerationMethods": ["generateContent"]}]})

    def do_POST(self):
        if not self.authorized():
            return
        path = urlsplit(self.path).path
        stream = path == BASE + MODEL + ":streamGenerateContent"
        if not stream and path != BASE + MODEL + ":generateContent":
            return self.reply(404, {})
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        parts = [p for msg in body["contents"] for p in msg["parts"]]
        if any("functionResponse" in p for p in parts):
            if not any(p.get("thoughtSignature") == SIGNATURE and "functionCall" in p for p in parts):
                return self.reply(400, {"error": {"message": "Missing functionCall thoughtSignature"}})
            result = {"text": "Tool result received."}
        elif body.get("tools"):
            result = {"functionCall": {"name": "read_file", "args": {"uri": "A.java"}}, "thoughtSignature": SIGNATURE}
        else:
            result = {"text": "No tools supplied."}
        self.reply(200, {"candidates": [{"content": {"role": "model", "parts": [result]}, "finishReason": "STOP"}]}, stream)


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1]) if len(sys.argv) > 1 else 8091), Handler).serve_forever()
