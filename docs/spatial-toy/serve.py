"""Serve the spatial toy at http://localhost:5820 with caching turned off,
so a normal reload always picks up the latest index.html.

    python3 docs/spatial-toy/serve.py
"""
import functools
import http.server
import os

PORT = int(os.environ.get("PORT", 5820))
HERE = os.path.dirname(os.path.abspath(__file__))


class NoCache(http.server.SimpleHTTPRequestHandler):
    def end_headers(self):
        self.send_header("Cache-Control", "no-store")
        super().end_headers()

    def log_message(self, *args):  # keep the terminal quiet
        pass


if __name__ == "__main__":
    handler = functools.partial(NoCache, directory=HERE)
    print(f"Spatial toy: http://localhost:{PORT}  (Ctrl-C to stop)")
    http.server.ThreadingHTTPServer(("127.0.0.1", PORT), handler).serve_forever()
