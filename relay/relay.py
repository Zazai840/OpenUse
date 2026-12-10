#!/usr/bin/env python3
"""Runs a task the owner typed on the phone through Claude Code on this Mac.

The phone reaches this server through `adb reverse`, so any app on the phone can too: every request
needs the bearer token, and Claude is given only the phone's MCP tools, never this Mac's shell or files.
"""
import hmac
import json
import subprocess
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MAX_TURNS = 30
TIMEOUT_S = 600
MAX_BODY = 20_000
PROMPT = ("You operate the owner's Android phone only through the openuse tools. Do the task, then answer in one or two "
          "plain sentences. Sends, payments, deletes, calls and log-ins are parked for the owner's approval: say they wait "
          "there, do not retry them. Never work around a refusal.")

busy = threading.Lock()


def claude_command(mcp_config):
    return ["claude", "-p", "--output-format", "stream-json", "--verbose",
            "--mcp-config", mcp_config, "--strict-mcp-config", "--tools", "",
            "--allowedTools", "mcp__openuse", "--max-turns", str(MAX_TURNS),
            "--append-system-prompt", PROMPT]


def events(line):
    """The progress lines the phone shows for one line of Claude's stream."""
    try:
        e = json.loads(line)
    except ValueError:
        return
    if e.get("type") == "assistant":
        for part in e.get("message", {}).get("content", []):
            if part.get("type") == "tool_use":
                yield {"type": "step", "text": part["name"].removeprefix("mcp__openuse__")}
    elif e.get("type") == "result":
        # A subtype other than "success" (error_max_turns, say) is a failure even when a result text is present.
        ok = e.get("subtype") == "success" and not e.get("is_error")
        yield {"type": "done" if ok else "error", "text": e.get("result") or e.get("subtype", "failed")}


def make_handler(token, mcp_config, command=claude_command):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass  # the default line carries the client address; the relay prints its own, token-free

        def reply(self, status):
            self.send_response(status)
            self.send_header("Content-Length", "0")
            self.end_headers()

        def do_POST(self):
            if not hmac.compare_digest(self.headers.get("Authorization", ""), "Bearer " + token):
                return self.reply(401)
            if self.path != "/task":
                return self.reply(404)
            try:
                size = int(self.headers.get("Content-Length", ""))
                task = json.loads(self.rfile.read(size))["task"].strip() if 0 < size <= MAX_BODY else ""
            except (ValueError, KeyError, AttributeError):
                task = ""
            if not task:
                return self.reply(400)
            if not busy.acquire(blocking=False):
                return self.reply(409)
            try:
                self.send_response(200)
                self.send_header("Content-Type", "application/x-ndjson")
                self.send_header("Connection", "close")
                self.end_headers()
                print("task started, %d characters" % len(task), file=sys.stderr, flush=True)
                self.run(task)
            finally:
                busy.release()

        def run(self, task):
            def send(event):
                self.wfile.write((json.dumps(event) + "\n").encode())
                self.wfile.flush()
            # The task goes in on stdin so text starting with "-" can never be read as an option.
            try:
                proc = subprocess.Popen(command(mcp_config), stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                        stderr=subprocess.DEVNULL, text=True)
            except OSError as e:
                print("could not start claude: %s" % e.strerror, file=sys.stderr, flush=True)
                return send({"type": "error", "text": "Could not start Claude Code on the Mac: " + str(e.strerror)})
            timer = threading.Timer(TIMEOUT_S, proc.kill)
            timer.start()
            finished = False
            try:
                proc.stdin.write(task)
                proc.stdin.close()
                for line in proc.stdout:
                    for event in events(line):
                        send(event)
                        finished = finished or event["type"] in ("done", "error")
                status = proc.wait()
                print("claude exited with status %d" % status, file=sys.stderr, flush=True)
                if not finished:
                    send({"type": "error", "text": "Claude Code stopped without an answer (exit status %d; see the relay terminal)" % status})
            except OSError:
                proc.kill()  # the phone went away; stop acting for it
            finally:
                timer.cancel()
    return Handler


def serve(token, mcp_config, port=8766, command=claude_command):
    return ThreadingHTTPServer(("127.0.0.1", port), make_handler(token, mcp_config, command))


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("usage: relay.py MCP_CONFIG TOKEN_FILE")
    with open(sys.argv[2]) as f:
        tok = f.read().strip()
    if not tok:
        sys.exit("empty token")
    print("Relay listening on 127.0.0.1:8766", file=sys.stderr, flush=True)
    serve(tok, sys.argv[1]).serve_forever()
