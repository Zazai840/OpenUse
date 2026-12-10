"""Intent: the owner's rule that only the phone's gated tools run, and the relay's own guards (token, one task at a time)."""
import json
import threading
import time
import unittest
import urllib.error
import urllib.request

import relay

TOKEN = "t0ken"
# What Claude Code prints (stream-json) for a task that taps once and answers.
STREAM = [
    {"type": "system", "subtype": "init"},
    {"type": "assistant", "message": {"content": [{"type": "text", "text": "ok"}, {"type": "tool_use", "name": "mcp__openuse__observe_screen", "input": {}}]}},
    {"type": "result", "subtype": "success", "is_error": False, "result": "Alarm set for 7:30."},
]


def fake(lines, delay=0):
    script = "import sys,time\nsys.stdin.read()\ntime.sleep(%s)\n" % delay + "".join("print(%r, flush=True)\n" % json.dumps(l) for l in lines)
    return lambda cfg: ["python3", "-c", script]


def post(port, body, token=TOKEN):
    req = urllib.request.Request("http://127.0.0.1:%d/task" % port, json.dumps(body).encode(), {"Authorization": "Bearer " + token})
    return urllib.request.urlopen(req, timeout=10)


class Relay(unittest.TestCase):
    def start(self, command):
        server = relay.serve(TOKEN, "mcp.json", 0, command)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.shutdown)
        return server.server_address[1]

    def test_streams_steps_then_the_answer(self):
        port = self.start(fake(STREAM))
        got = [json.loads(l) for l in post(port, {"task": "set an alarm for 7:30"})]
        self.assertEqual(got, [{"type": "step", "text": "observe_screen"}, {"type": "done", "text": "Alarm set for 7:30."}])

    def test_wrong_token_is_refused_before_anything_runs(self):
        port = self.start(fake(STREAM))
        with self.assertRaises(urllib.error.HTTPError) as e:
            post(port, {"task": "x"}, token="guess")
        self.assertEqual(e.exception.code, 401)

    def test_empty_task_is_rejected(self):
        port = self.start(fake(STREAM))
        with self.assertRaises(urllib.error.HTTPError) as e:
            post(port, {"task": "  "})
        self.assertEqual(e.exception.code, 400)

    def test_second_task_while_one_runs_gets_409(self):
        port = self.start(fake(STREAM, delay=1.5))
        first = threading.Thread(target=lambda: list(post(port, {"task": "a"})))
        first.start()
        time.sleep(0.5)
        with self.assertRaises(urllib.error.HTTPError) as e:
            post(port, {"task": "b"})
        self.assertEqual(e.exception.code, 409)
        first.join()

    def test_a_claude_that_stops_silently_is_reported(self):
        port = self.start(fake([]))
        got = [json.loads(l) for l in post(port, {"task": "x"})]
        self.assertEqual(got[-1]["type"], "error")

    def test_a_non_success_result_is_an_error_even_with_text(self):
        port = self.start(fake([{"type": "result", "subtype": "error_max_turns", "is_error": False, "result": "partial"}]))
        got = [json.loads(l) for l in post(port, {"task": "x"})]
        self.assertEqual(got, [{"type": "error", "text": "partial"}])

    def test_a_missing_claude_is_reported_to_the_phone(self):
        port = self.start(lambda cfg: ["/nonexistent/claude"])
        got = [json.loads(l) for l in post(port, {"task": "x"})]
        self.assertEqual(got[0]["type"], "error")
        self.assertIn("Could not start Claude Code", got[0]["text"])

    def test_claude_gets_only_the_phone_tools_and_thirty_turns(self):
        cmd = relay.claude_command("mcp.json")
        pairs = dict(zip(cmd, cmd[1:]))
        self.assertIn("--strict-mcp-config", cmd)
        self.assertEqual(pairs["--tools"], "")
        self.assertEqual(pairs["--allowedTools"], "mcp__openuse")
        self.assertEqual(pairs["--max-turns"], "30")

    def test_the_relay_is_the_owners_own_claude_code_on_loopback_only(self):
        # Captain's words: only each owner's own computer and model are used, never anyone else's.
        self.assertEqual(relay.claude_command("mcp.json")[0], "claude")
        server = relay.serve(TOKEN, "mcp.json", port=0)
        try:
            self.assertEqual(server.server_address[0], "127.0.0.1")
        finally:
            server.server_close()


if __name__ == "__main__":
    unittest.main()
