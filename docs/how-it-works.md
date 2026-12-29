# How OpenUse works

OpenUse runs its agent tools through a gate on the Android phone. The gate checks each request against the owner's rules, then records the decision and outcome in the audit log.

The app holds actions that need approval in its inbox. The owner can approve, edit, or deny a waiting action. Some reversible actions run first and appear in the inbox with an Undo action. The phone can run supported stored actions after approval, without restarting the agent.

The phone sends tasks to a relay on the owner's computer. The relay runs Claude Code and connects it to the phone's tools over ADB. The phone stores no model or API key.

See [build details](builds.md) for tool names, rule behavior, and verification limits.
