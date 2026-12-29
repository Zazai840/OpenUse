# Build details

Build implementation details and verification limits.

## Build 1: Phone joins

Run `./setup.sh` from a Mac over ADB. The script installs OpenUse and a pinned, checksum-verified release of [Shizuku](https://shizuku.rikka.app/). It grants accessibility and notification access, grants OpenUse access to Shizuku, and starts the Shizuku bridge. The doctor lists each check as `ok` or `FAIL` and exits with an error if any check fails. The app shows the report too.

```sh
brew install android-platform-tools
./setup.sh
./setup.sh doctor
```

For wireless debugging, pair the phone once, then connect it with its address. Use `--serial ID` for a specific device. You can run `doctor` again any time.

```sh
./setup.sh pair HOST:PORT CODE
./setup.sh --connect HOST:PORT
./setup.sh doctor
```

On a fresh Android 14 emulator, the doctor showed six failed checks before setup. All six passed after setup, and the app showed the same report. Build 3 added a check named `Notifications allowed` for `POST_NOTIFICATIONS`. The fresh-emulator run did not check that permission.

The setup has not been verified on a physical phone, with wireless debugging, or on Android 13. Phone makers may change how ADB grants accessibility and notification access. Setup is safe to run again. Shizuku stops after a reboot, so run `./setup.sh` again to restart the bridge and check its grants. Force-stopping OpenUse also disables its accessibility service. The doctor reports that state.

## Build 2: Agents drive it

The accessibility service hosts a Model Context Protocol (MCP) server on the phone's loopback address at port 8765. It uses plain JSON over HTTP without streaming. A Mac reaches it through an ADB tunnel. Each request needs the token that OpenUse creates on first start. The server provides these tools:

- `observe_screen` returns visible elements with their labels and pixel bounds.
- `tap`, `type`, `swipe`, `back`, and `home` perform their named actions.
- `screenshot` captures the full display.
- `open_app` launches an app. `list_apps` lists installed apps.
- `read_notifications` returns notifications except OpenUse's own approval notifications.

The `rules` command replaces the phone's rules file. The `connect` command forwards port 8765 and writes `.cache/mcp.json`. The `log` command prints one JSON line per call.

```sh
./setup.sh rules rules.json
./setup.sh connect
claude --mcp-config .cache/mcp.json
./setup.sh log
```

`rules.json` sets `allowedApps`, the packages where an agent can tap, type, and swipe without asking. It also sets `allowedUrlSchemes`, which defaults to `["https"]`, along with `batchTimes` and `standing` rules. A missing or invalid file uses the strictest defaults. Build 3 describes `batchTimes` and `standing`.

Every call goes through one gate:

- Looking, reading and navigating are always allowed.
- Tap, type and swipe are allowed in a listed app and ask in any other.
- The gate checks button labels and resource IDs in every app. A sensitive pay, send, delete, call, or log-in action asks for approval even in a listed app. Only a matching standing send or payment rule can skip it.
- Typing into a password field also asks. The action waits in the owner's inbox until they approve it.
- URL schemes outside the allow list, and dial-code strings like `*#06#`, are refused, whether given to `open_app` or typed.
- Agents cannot tap, type or swipe in the system UI or in OpenUse itself, so they cannot answer their own approval.
- Every call is logged with its tool, app, label, decision and outcome. Typed text is logged only as its length.

An unlabeled icon can look ordinary, so list only apps you trust. OpenUse reads the token with `run-as`, so this build requires a debug APK. A physical phone, Android 13, and apps that block accessibility have not been tested.

## Build 3: Approval inbox

When the gate asks for approval, the tool returns `parked: item N` without waiting for a notification. The action does not run. OpenUse opens on the inbox, where each waiting item shows what it is and a preview. The preview contains either the focused field's text or the agent's words, clearly marked. The owner can:

- **Approve:** (for a stored action, see Build 6) the agent polls `check_approval`, sees `approved` and repeats the same action once. The approval is single-use, lapses after 10 minutes, and covers only that button in that app with the same draft in the focused field and the same amounts on screen. A changed draft or total parks again.
- **Edit:** The action does not run. The agent receives the owner's text from `check_approval` and must park the action again. Build 6 explains how the phone sends replies with stored actions.
- **Deny:** nothing runs. A repeat of the action parks a new item.

Two more tools: `record_done` shows the owner a reversible thing the agent already did, with an Undo button (Undo asks the agent, through `check_approval`, to reverse it), and the `expires_minutes` argument on a tap marks an item urgent.

Items reach the owner in one notification at the times in `batchTimes`. The default times are 08:00 and 18:00 local time. The notification lists waiting items, completed actions, and skipped sweeps. Android schedules it in an inexact one-minute window. Other items wait for the next batch. An urgent item notifies at once and expires at its deadline. The owner can open the inbox at any time to check waiting items.

`standing` holds narrow rules, such as `{"kind":"send","who":"Sam"}` and `{"kind":"pay","who":"Acme","cap":20}`. A send runs without asking only when the named contact appears in the chat heading. The heading is the app window's title or heading element. An earlier message, a contact list, or text entered by the agent does not count. Apps without a readable heading always park sends.

For a payment rule to apply, the payee must appear outside editable fields. Every amount on screen, including typed amounts, must be at or below the cap. The parser recognizes amounts next to £, $, or €, and plain GBP, USD, or EUR codes. Examples include `£1,234.50` and `50 GBP`. Other formats, such as `€1.234,56`, `50,00 €`, and `$1 234`, do not match. A truncated screen also makes the rule fail. Calls, deletes, and log-ins cannot use standing rules. OpenUse drops rules it cannot read. Sends covered by a rule appear in the inbox's recent list.

Not verified: a real phone, real messaging or shopping apps (a test app stood in), or whether real apps expose a chat heading.

The `./setup.sh log` command shows each park, approval, edit, denial, undo, expiry, standing-rule send, stored-action run (`ran`), and failed run (`run_failed`) as a `decision` line. The log does not include draft text. An agent supplies its own checkout preview, so the inbox labels it as the agent's claim. A phone restart does not re-arm the batch alarm until the accessibility service reconnects.

## Build 4: Tasks from the phone

The owner states a task on the phone. Claude Code runs it on a Mac through the Build 2 tools, so the same gate, rules, inbox, and log apply. The phone stores no API key or model. Tasks run only while the Mac is on, connected over ADB, and running the relay.

```sh
./setup.sh relay    # keep it open: forwards the tools, gives the phone its relay token, runs relay/relay.py
```

You can start a task in three ways: use the assistant gesture, tap the Ask OpenUse Quick Settings tile, or reply to the standing notification. The assistant gesture holds the power button or swipes from a screen corner. `./setup.sh` sets OpenUse as the assistant, and the doctor checks that setting. The gesture and tile open a panel where you can type or use Android speech recognition. Speech recognition fills the text field. It never sends the task by itself. The panel and notification show each tool call and its result. OpenUse has no wake word because third-party apps cannot use Android's protected hotword service.

The Build 4 emulator run used a stand-in for Claude Code. Each task runs for at most 30 turns, and only one can run at a time. Tasks use the owner's Claude Code plan. The phone stores both the Build 2 access token and the relay token. The audit log records a task's length, not its text. OpenUse has not been tested on a physical phone. On-device speech recognition has not been tested on the emulator. Claude's behavior in real apps has not been verified.

## Connect your computer and model

OpenUse never uses anyone else's computer or model. Nothing in this repository names a machine, account or key: the phone sends tasks to a relay on `127.0.0.1` of the computer that is plugged into it by ADB, and that relay runs the `claude` command found on that computer, under that computer's own Claude Code sign-in and plan. Cloning the code gives you no access to anyone's computer.

1. Use a Mac or Linux computer you own, with `adb` (on a Mac: `brew install android-platform-tools`), Python 3, and Claude Code installed and signed in (run `claude` once and follow its prompts). Your plan or API key pays for every task.
2. Plug the phone in with USB debugging on (or pair it over wireless debugging: `./setup.sh pair HOST:PORT CODE`, then pass `--connect HOST:PORT`).
3. Run `./setup.sh` once. It installs the app, makes it the home app and assistant, and prints a doctor report that must end in "All green."
4. Run `./setup.sh relay` and leave it open. It creates a random token on your computer and copies it to your phone, forwards the phone's tools to your computer, and starts the relay. Only the phone that holds the token can start a task.
5. To use another model or provider, set the environment variables that Claude Code reads before step 4. For example, set `ANTHROPIC_MODEL` or set the base URL and key for a compatible provider. The relay passes the environment to `claude`. Check the choice first with `claude -p "hi"` in the same terminal.
6. Another person can repeat these steps on their own computer and phone. To stop the relay, press Ctrl-C in its terminal. The phone holds new tasks until the relay starts again. See Build 5.

## Build 5: Home screen

OpenUse can be the phone's home app. `./setup.sh` grants the home role, and the doctor checks it. To switch back, open Settings, then Default apps, then Home app. The screen contains:

- **The inbox shows one item at a time.** The most urgent approval appears first, with the number waiting above it. Swipe right to approve. Swipe left to open a confirmation prompt before denial. Approve, Edit, and Deny buttons provide the same actions. Completed items with Undo appear below. The gate blocks agents from tapping or swiping this window (`dev.openuse.agent`).
- **The intent bar** under the inbox starts a Build 4 relay task. You can type or use Speak. Speech fills the field but does not send the task. The bar shows each tool call and its result. If the relay is off or unreachable, the bar holds the task and shows Cancel. The app checks for the relay every 15 seconds while it runs and when you open it. The app sends a held task when the relay returns. It can hold one task at a time. Cancel a task if it becomes stale, because it may run hours later.
- **Apps are one swipe up.** Swipe up or tap Apps to browse the alphabetized app list and search it. Back does nothing on the home screen. Press Home to close the app list.
- A one-line warning appears above the inbox when a setup check fails. Tap it to open the doctor report.

The Build 5 emulator run used a stand-in for Claude Code.

Not built: widgets, wallpaper, folders, a clock, other layouts for the inbox (a list, a count first), and a way to keep tasks from the Mac after the app is force-stopped. Not verified: a real phone, and third-party launcher quirks with Recents on other Android versions.

## Build 6: Approvals the phone runs and notification replies

A parked item can carry a stored action. When the owner approves a reply, the phone sends it through the notification's reply box. No agent needs to be running, so the approval does not lapse between scheduled batches. Edit sends the owner's text instead. Deny sends nothing. The inbox shows the message and the exact reply text. If a newer message arrives before approval, OpenUse sends nothing and marks the item `failed: a new message arrived`. OpenUse refuses replies over 1,000 characters rather than cutting off text. If the notification is gone, its sender changed, or its reply box is missing, OpenUse marks the item failed with the reason. It does not retry.

The `read_notifications` tool returns one tab-separated line per notification. Each line includes its key, package, title, text, and whether it has a reply action. `reply_notification(key, text)` parks a send for approval. `find_contact(name)` returns display names, not phone numbers. It requires the contacts permission, which `./setup.sh` grants and the doctor checks.

A `send` standing rule also applies to replies when the notification links to a saved contact with the matching name, ignoring case. OpenUse uses the notification's contact link, not the chat title. A stranger can set the chat title in apps such as Telegram. The rule never applies to group chats. If an app does not link the notification to a contact, the reply waits for approval.

Not verified: a real phone or real chat apps (a reply box can be missing or open the app instead). Gmail and email are covered in Build 9.

## Build 7: Message sweeps

The notification listener records each new message or email notification. It ignores group summaries and OpenUse notifications. It stores only a count and an id, not the sender or message text.

Thirty minutes before each batch, OpenUse starts a sweep task if a new message arrived since the last batch. The task reads notifications and parks a draft reply for each one-person message with a reply action. Claude uses the same gated tools as other tasks. Drafts wait in the inbox for the next batch. Email notifications also start the email routine in Build 9.

If the Mac relay is off or unreachable, OpenUse on the phone holds the sweep until the relay returns. A held sweep stands in for the next scheduled one, so OpenUse holds at most one sweep. If another task blocks a sweep, OpenUse skips it and says so in the batch notification. The notification shows one line, such as `3 waiting · 1 done · 2 new email · sweep held, Mac off`. It appears when any part of the line has content.

The Build 7 emulator run used a stand-in for Claude Code. Three SMS gave three parked drafts from one sweep, the batch said `3 waiting`, and with the relay off a later sweep was held, the batch said `3 waiting · sweep held, Mac off`, and it ran once the relay returned. The cost of a sweep to the owner's Claude Code plan is not measured. Not verified: real Claude Code, real chat apps, or email.

## Build 8: Calendar and alarms

Build 8 adds `calendar_events(from, to)`, `calendar_add`, `calendar_move`, `calendar_delete`, `set_alarm`, `set_timer`, and `cancel_alarm`. Times use local time, for example `2026-12-11T14:00`.

Calendar additions and moves run at once and appear in the inbox as completed items. Clock tools also run at once. The phone performs Undo itself. Undo deletes an added event, moves an event back, dismisses an alarm OpenUse set, or sets a cancelled alarm again. Undo refuses to change an event that the owner edited after the original action.

Deleting an event, or adding or moving an event with guests, parks the exact change for approval. Approve makes the phone perform the change without an agent. Edit is not available. Agents cannot change repeating or all-day events. OpenUse sets alarms through the clock app's alarm intents and labels them `OpenUse`. Android cannot list alarms. Timers have no Undo.

`./setup.sh` grants calendar access and the doctor checks it. Calendar permissions let OpenUse read and change every calendar on the phone, so adding them is a Careful change.

On an emulator, a calendar move and its Undo worked. An event invitation and deletion waited for approval. Deny left both unchanged. An alarm set by a task rang in the clock app. The doctor showed an error after calendar access was revoked.

OpenUse has not been tested on a physical phone or with Google Calendar. The emulator used a local calendar, so it did not send invitation email. The clock app has not been tested on other phone makers' Android versions.

## Build 9: Email by screen in Gmail

Build 9 uses Gmail (`com.google.android.gm`). Add Gmail to `allowedApps` in `rules.json`. The sweep's Claude Code run (`Email.ROUTINE` in `Sweeps.PROMPT`) reads the inbox by screen, archives and labels mail that needs no reply, and drafts short replies. Archive and label run without asking. Each appears in the inbox with Undo. Sends and deletes still need approval. A send waits with its draft. The routine never deletes messages, reports spam, or unsubscribes.

The agent session may end before the next batch. When the owner approves a Gmail send, OpenUse starts a short relay task that opens the draft and taps Send again. The existing approval ticket allows that tap once (`Item.rerun`, `Email.sendTask`). Undo for an archive or label starts a task that uses the agent's undo hint.

If the Mac is busy, the item returns to waiting with a reason. If the Mac relay is off or unreachable, OpenUse on the phone holds the task until the relay returns. The approval ticket expires after 10 minutes. If it expires, the send parks again and needs fresh approval.

On an Android 14 emulator with a stand-in for Claude Code, an archive record was shown with Undo. Undo sent the relay a task that included the agent's hint as data. This did not use Gmail.

Gmail itself has not been tested because that requires a signed-in account. Unit tests against a fake phone cover the send path: the draft parks, approval starts a relay task, the repeated tap sends once, and any other attempt parks again. The labels for Archive, Send, and the compose field are assumed to match Gmail's screens.
