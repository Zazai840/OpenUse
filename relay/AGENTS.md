# relay/: the Mac side of on-phone tasks

`relay.py` receives a task the owner typed or spoke on the phone and runs it with Claude Code, which drives the phone through its MCP tools (`app/AGENTS.md`). Started by `./setup.sh relay`; Python 3 standard library only.

## Rules here

- Every request needs the bearer token; the phone reaches this port through `adb reverse`, so any app on the phone can try it.
- Claude gets only the `openuse` MCP tools (`--strict-mcp-config`, no built-in tools) and at most 30 turns. Never widen this: the task text is the owner's, but the screens Claude reads are not.
- One task at a time. Never log the token or the task text, only its length.
- Tests: `cd relay && python3 -m unittest`.
