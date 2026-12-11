# OpenUse

OpenUse is a planned open-source agent layer for stock Android. The idea comes from Omarchy, a setup script that turns a fresh Arch Linux install into a finished desktop. OpenUse aims to do the same for a phone: leave the phone's own software in place, and add a layer that lets an agent do things on it, under rules the owner writes.

**Status: builds 1 (Phone joins), 2 (Agents drive it), 3 (Approval inbox), 4 (Tasks from the phone) 5 (Home screen), 6 (part 1 of task pack 1: approvals the phone runs) and 7 (part 3: message sweeps) are written; everything after them does not exist.** There is no release yet. Builds 1 and 2 have been run only on an Android 14 emulator (arm64), not on a real phone. Build 3 has unit tests only so far and has not run on a device. Build 4 has run on the emulator with a stand-in for Claude Code (see its section). Build 5 has unit tests and has run on the emulator with the same stand-in for Claude Code. Build 6 has unit tests only so far. Build 7 has unit tests and has run on the emulator with a stand-in for Claude Code. Everything below that is not build 1 to 7 describes what the project is going to be. Where a point is unverified, this README says so.

## What it will be

- **An agent layer, not a new phone OS.** OpenUse adds software to an Android phone that already works. It needs no root and no custom ROM.
- **Outside the Play Store.** Google Play's 2026 accessibility policy bans autonomous actions, so OpenUse plans to ship as an APK installed over ADB, not through Play.
- **Owner rules before agent actions.** Looking at the screen, reading notifications and moving around are always allowed. Actions inside an app are allowed only for the apps the owner lists. Paying, sending, deleting, calling and logging in ask first, by notification (see Where this is going for the narrow standing rules planned for sends and payments).
- **Every action logged.** Each call an agent makes goes through one gate, and the gate writes it to a log the owner can read.
- **Tested on an Android emulator first.** The first checks run on an emulator, not a personal phone.

## How it is planned to work

OpenUse is planned in three builds. Each one is a separate piece that can be used and reviewed on its own.

### Build 1: Phone joins (built, emulator only)

`./setup.sh` runs from a Mac over ADB. It installs the OpenUse app and [Shizuku](https://shizuku.rikka.app/) (a pinned, checksum-verified release), grants the accessibility and notification permissions, grants OpenUse access to Shizuku, and starts the Shizuku bridge. It then runs the doctor, which lists each grant as ok or FAIL and exits non-zero if any fails. The app shows the same report on screen.

```sh
brew install android-platform-tools      # plus JDK 17 to build the app
./setup.sh pair HOST:PORT CODE           # once, for a phone using wireless debugging
./setup.sh --connect HOST:PORT           # or --serial ID; an emulator needs neither
./setup.sh doctor                        # check again at any time
```

What is verified: on a fresh Android 14 emulator, the doctor showed six FAIL lines before setup and all green after it (build 3 adds a seventh check, notifications allowed, not yet run on a fresh emulator), and the app's own report is green too. The setup is safe to re-run.

What is not verified: a real phone, wireless debugging, and Android 13. The accessibility and notification grants are written with ADB shell commands, which may behave differently on phone makers' Android versions. Shizuku stops when the phone reboots, so run `./setup.sh` again after a reboot. Force-stopping the OpenUse app also switches its accessibility service off; the doctor shows that.

### Build 2: Agents drive it (built, emulator only)

The accessibility service hosts a Model Context Protocol (MCP) server on the phone's loopback address (port 8765, plain JSON over HTTP, no streaming). The Mac reaches it through an ADB tunnel, and every request needs the access token the app creates on first start. Its tools:

- `observe_screen` (every visible element with its label and pixel bounds), `screenshot`
- `tap`, `type`, `swipe`, `back`, `home`
- `open_app`, `list_apps`
- `read_notifications` (OpenUse's own approval notifications are left out)

```sh
./setup.sh rules rules.json    # your rules file, replaced on the phone at any time
./setup.sh connect             # forwards the port, writes .cache/mcp.json
claude --mcp-config .cache/mcp.json
./setup.sh log                 # one JSON line per call
```

`rules.json` holds `allowedApps` (packages where an agent may tap, type and swipe without asking), `allowedUrlSchemes` (default `["https"]`), `batchTimes` and `standing` (both described under Build 3). A missing or broken file gives the strictest defaults.

Every call goes through one gate:

- Looking, reading and navigating are always allowed.
- Tap, type and swipe are allowed in a listed app and ask in any other.
- A tap on a button whose label or id reads as pay, send, delete, call or log in, and typing into a password field, ask in every app. Asking parks the action in the owner's inbox (Build 3); nothing is done until they approve.
- URL schemes outside the allow list, and dial-code strings like `*#06#`, are refused, whether given to `open_app` or typed.
- Agents cannot tap, type or swipe in the system UI or in OpenUse itself, so they cannot answer their own approval.
- Every call is logged with its tool, app, label, decision and outcome. Typed text is logged only as its length.

Limits: sensitive buttons are found by their words, so a button with an unlabelled icon looks ordinary; list only apps you trust. The token is read over `run-as`, so this build works only for a debug APK. Not verified: a real phone, Android 13, and apps that block accessibility.

### Build 3: Approval inbox (unit-tested and run on an Android 14 emulator)

An action the gate asks about no longer waits for a notification answer. The tool call returns `parked: item N` at once and nothing happens. The OpenUse app's home screen now opens on the inbox: each waiting item shows what it is and a preview (the text in the focused field, or the agent's own words, marked as such). The owner taps:

- **Approve:** (for a stored action, see Build 6) the agent polls `check_approval`, sees `approved` and repeats the same action once. The approval is single-use, lapses after 10 minutes, and covers only that button in that app with the same draft in the focused field and the same amounts on screen. A changed draft or total parks again.
- **Edit:** (a reply with a stored action is sent with the owner's text, see Build 6) nothing runs; the agent gets the owner's text back from `check_approval` and has to park again.
- **Deny:** nothing runs. A repeat of the action parks a new item.

Two more tools: `record_done` shows the owner a reversible thing the agent already did, with an Undo button (Undo asks the agent, through `check_approval`, to reverse it), and the `expires_minutes` argument on a tap marks an item urgent.

Items reach the owner in `batchTimes` (default `["08:00","18:00"]`, local time) as one notification whose line says what waits, what was done and what the sweep skipped (Build 7), using an inexact one-minute alarm window; nothing else notifies, so items parked between batches wait. An urgent item notifies at once and lapses unanswered after its time. The inbox is also the way to read waiting items at any time.

`standing` holds narrow rules, such as `{"kind":"send","who":"Sam"}` or `{"kind":"pay","who":"Acme","cap":20}`. A send runs unasked only if the named contact is in the chat's heading: the window title or a heading element of the app's own window, not an earlier message, a contact list or a field the agent typed in. Apps that show no readable heading never match a send rule and always park. A payment needs the payee anywhere in that window outside editable fields and every amount on screen, including typed ones, at or under the cap. Amounts are read beside £, $, € or GBP, USD, EUR written plainly (`£1,234.50`, `50 GBP`); any other format (`€1.234,56`, `50,00 €`, `$1 234`), or a screen the reader had to cut short, makes the rule not apply and the payment parks. Calls, deletes and log-ins cannot have a rule, and a rule that cannot be read is dropped. Sends made under a rule show in the inbox's recent list.

Not verified: a real phone, real messaging or shopping apps (a test app stood in), and whether real apps expose a chat heading.

Every park, approval, edit, denial, undo, expiry, standing-rule send, stored-action run (`ran`) and failed run (`run_failed`) is a `decision` line in the same log (`./setup.sh log`), without the draft text. Limits: an agent's preview of a checkout is its own claim, which is why it is labelled; a phone restart does not re-arm the batch alarm until the accessibility service reconnects.

### Build 4: Tasks from the phone (emulator only)

The owner states a task on the phone and Claude Code on the Mac does it through the build 2 tools, so the gate, the rules, the inbox and the log apply exactly as for any Mac agent. The phone holds no API key and no model; tasks run only while the Mac is on, connected over ADB, and running the relay.

```sh
./setup.sh relay    # keep it open: forwards the tools, gives the phone its relay token, runs relay/relay.py
```

Three ways to state a task: the assistant gesture (hold power or swipe from a corner; `./setup.sh` makes OpenUse the assistant, and the doctor checks it), a Quick Settings tile named Ask OpenUse, and a standing notification with a reply field. The first two open a panel to type in or speak into (Android's on-device speech recognition; the text is shown for the owner to send, never sent by itself). The panel and the notification show each tool Claude calls and its answer. A wake word is not offered: third-party apps cannot use Android's protected hotword service.

Limits: at most 30 turns a task, one task at a time, and the cost is the owner's Claude Code plan. The relay token is the only secret on the phone side; the audit log records a task's length, not its words. Not verified: a real phone, on-device speech recognition on the emulator, and how well Claude drives real apps.

### Connect your own computer and model

OpenUse never uses anyone else's computer or model. Nothing in this repository names a machine, account or key: the phone sends tasks to a relay on `127.0.0.1` of the computer that is plugged into it by ADB, and that relay runs the `claude` command found on that computer, under that computer's own Claude Code sign-in and plan. Cloning the code gives you no access to anyone's computer.

1. Use a Mac or Linux computer you own, with `adb` (on a Mac: `brew install android-platform-tools`), Python 3, and Claude Code installed and signed in (run `claude` once and follow its prompts). Your plan or API key pays for every task.
2. Plug the phone in with USB debugging on (or pair it over wireless debugging: `./setup.sh pair HOST:PORT CODE`, then pass `--connect HOST:PORT`).
3. Run `./setup.sh` once. It installs the app, makes it the home app and assistant, and prints a doctor report that must end in "All green."
4. Run `./setup.sh relay` and leave it open. It creates a random token on your computer and copies it to your phone, forwards the phone's tools to your computer, and starts the relay. Only the phone that holds the token can start a task.
5. To use another model or provider, set the environment variables Claude Code reads (for example `ANTHROPIC_MODEL`, or the base URL and key of a compatible provider) in the same terminal before step 4; the relay passes its environment on to `claude`. Check the choice with `claude -p "hi"` in that terminal first.
6. Someone else with the code does the same on their own computer and phone. To stop, press Ctrl-C in the relay terminal; the phone then holds new tasks until it is back (Build 5).

### Build 5: Home screen (emulator only)

OpenUse is the phone's home app (`./setup.sh` grants the home role; the doctor checks it; Settings, Default apps, Home app switches back). From the top:

- **The inbox, one item at a time.** The most urgent waiting approval fills the top, with "N waiting" above it. Swipe it right to approve it; swipe it left and a prompt asks "Deny this?" before anything is denied. Approve, Edit and Deny buttons do the same for anyone who cannot swipe. Done items with Undo sit under it. An agent cannot tap or swipe this window (the gate refuses `dev.openuse.agent`).
- **The intent bar** under the inbox (type, or Speak: on-device speech fills the field and never sends by itself) starts the Build 4 relay task and shows each tool Claude calls under it. If the Mac relay is off or unreachable, the task is held, not run: the bar says so and shows Cancel, and the task is sent once the relay is back (the app checks every 15 seconds while it is running, and when it is opened). One task can be held at a time; a held task may run hours after you wrote it, so cancel it if it is stale.
- **Apps one swipe up:** swipe up, or tap "Apps", for every app A to Z with a search field. Back on the home screen does nothing; pressing Home with the apps open closes them.
- A one-line warning above the inbox appears only when a setup check fails; tapping it opens the doctor report.

Not built: widgets, wallpaper, folders, a clock, other layouts for the inbox (a list, a count first), and a way to keep tasks from the Mac after the app is force-stopped. Not verified: a real phone, and third-party launcher quirks with Recents on other Android versions.

### Build 6: Approvals the phone runs, and notification replies (part 1 of task pack 1; unit-tested)

A parked item can carry a stored action. For a reply, Approve makes the phone send it itself through the notification's own reply box, with no agent running, so a batch approval at 08:00 or 18:00 no longer lapses. Edit sends the owner's own text instead; Deny sends nothing. The card shows the message being answered and exactly the text that will be sent; if a newer message arrived by the time you approve, nothing is sent and the item shows `failed: a new message arrived`, and a reply over 1,000 characters is refused so nothing is cut off before the owner reads it. If the notification was dismissed, changed sender or lost its reply box, the item shows `failed` with the reason and nothing is sent; it is never retried.

New tools: `read_notifications` now gives one tab-separated line per notification (key, package, title, text, `reply` or `no-reply`); `reply_notification(key, text)` is a send that parks; `find_contact(name)` returns display names only (never numbers) and needs the contacts permission that `./setup.sh` grants and the doctor checks. A `send` standing rule also covers a reply when the notification's sender is a saved contact whose name equals the rule's name (ignoring case): the app's own link from the notification to a contact is used, never the chat title, which a stranger can set in apps like Telegram. It never covers a group chat, and an app that links no contact always parks.

Not verified: a real phone or real chat apps (a reply box can be missing or open the app instead); Gmail and email are later parts.

### Build 7: Message sweeps (part 3 of task pack 1; emulator only)

The notification listener notes each new message or email notification (category message or email, never a group summary or OpenUse's own), keeping only a count and an id, never a sender or text. Thirty minutes before each batch, if a message arrived since the last batch, the phone sends the Mac a sweep task (`Sweeps.PROMPT`, the pack 1 prompt): read the notifications and park a draft reply for each one-person message that has a reply box. Claude drives the phone only through the same gated tools, and the drafts wait in the inbox for the batch. Email notifications start the same sweep and the email routine of Build 8.

With the Mac off, the sweep is held like any task and runs when the relay is back; a sweep already held stands in for the next one, so only one is ever held. If another task blocks it, the sweep is skipped and the batch says so. The batch notification carries one line, for example `3 waiting · 1 done · 2 new email · sweep held, Mac off`, and appears when any part of it is non-empty.

Run on an Android 14 emulator with a stand-in for Claude Code: three SMS gave three parked drafts from one sweep, the batch said `3 waiting`, and with the relay off a later sweep was held, the batch said `3 waiting · sweep held, Mac off`, and it ran once the relay returned. The cost of a sweep to the owner's Claude Code plan is not measured. Not verified: real Claude Code, real chat apps, or email.

### Build 8: Calendar and alarms (part 2 of task pack 1; run on an Android 14 emulator)

New tools: `calendar_events(from, to)`, `calendar_add`, `calendar_move`, `calendar_delete`, `set_alarm`, `set_timer` and `cancel_alarm`; times are local, like `2026-12-11T14:00`. Adding or moving an event and every clock tool run at once and appear in the inbox as done, with an Undo that the phone runs itself (it deletes the added event, moves it back, dismisses the alarm OpenUse set, or sets a cancelled alarm again). Undo refuses if the event has changed since, so it never touches an event the owner edited. Deleting an event, and adding or moving one that has guests, park with the exact text of the change; Approve makes the phone do it once, with no agent running, and Edit is not offered. Repeating and all-day events are never changed by the agent. Alarms are set through the clock app's own alarm intents and carry the label `OpenUse`; Android cannot list alarms, and a timer has no Undo.

`./setup.sh` grants calendar access and the doctor checks it. Calendar permissions let OpenUse read and change every calendar on the phone, so adding them is a Careful change.

Verified on an emulator: moving an event, Undo restoring it, an invite and a delete parking and changing nothing until Approve, Deny doing nothing, an alarm set by a task ringing in the clock app, and the doctor going red when calendar access is revoked. Not verified: a real phone or Google Calendar (the emulator used a local calendar, so guests were stored but no invitation email was sent), and the clock app on other phone makers' Android.

### Build 9: Email by screen in Gmail (part 4 of task pack 1; emulator for Undo, unit tests for the rest)

The mail app is Gmail (`com.google.android.gm`). Add it to `allowedApps` in `rules.json` and the sweep's Claude Code run (`Email.ROUTINE`, inside `Sweeps.PROMPT`) reads the inbox by screen, archives and labels mail that needs no answer and drafts short replies. Archive and label run unasked; each is shown in the inbox as done with Undo. Sends and deletes always ask, as before: a send parks with its draft. Deletes, spam reports and unsubscribing are never part of the routine.

Because the agent's session ends before a batch, Approve on a Gmail send starts a short relay run that opens the draft and taps Send again; the phone's existing approval ticket lets that one tap through (`Item.rerun`, `Email.sendTask`). Undo on an archive or label starts a run that reverses it from the agent's own undo hint. If the Mac is busy the item goes back to waiting with the reason; if the Mac is off the run is held like any task and, because the ticket lapses after 10 minutes, the send then parks again for a fresh approval, so nothing is sent unapproved.

Run on an Android 14 emulator with a stand-in for Claude Code: an archive recorded for Gmail showed with Undo, and Undo sent the relay the undo task with the agent's hint quoted as data. Not verified: Gmail itself (it needs a signed-in account, and none was created), so the send path (park with its draft, Approve starts the run, the repeated tap goes through once, anything else parks again) is checked in unit tests against a fake phone only, and how Gmail's own screens label Archive, Send and the compose field is assumed.

## Where this is going

**Nothing here is built.** This section is the plan for where OpenUse is meant to end up, and the order it will get there.

The long-term goal is for owners to need their phone only to approve work agents have done. It covers all non-entertainment phone use. The aim is that an owner gets something like a first officer: it does the phone's work in the background and brings back only what needs a decision.

### Three lanes

Every agent action goes through the Build 2 gate and lands in one of three lanes, by kind of action:

| Lane | What goes in it | What the owner sees |
|---|---|---|
| Just do | Looking, reading, sorting, drafting | Logged only |
| Do, then show | Reversible things: calendar moves, alarms, filing | Shown in the next batch, with Undo |
| Ask first | Paying, sending, deleting, calling, logging in | Parked until the owner approves, edits or denies |

Owners may set narrow standing rules, such as a named contact or payee under a spending cap, that let a send or payment run without asking. Calls, deletes and log-ins always ask. This replaces the earlier "paying and sending always ask" rule above for those narrow cases only.

### Approval inbox and batching

Ask-first actions park in one approval inbox in the OpenUse app, each with a preview (Build 3 above). Items reach the owner in two set batches a day (defaults: 08:00 and 18:00, changeable), plus an urgent lane for things that expire soon, such as a delivery slot or a call. The inbox sits at the top of the home screen; the intent bar under it and apps one swipe away are built (Build 5). The target is about four touches a day. That is a design goal, not a measurement.

For bank apps, the agent prepares the payment (the bill, amount and payee) and the owner pays in the bank's own app. Some banks restrict their apps when an accessibility service is on ([FAB](https://www.bankfab.com/en-ae/personal/help-and-support/fraud-and-security/android-unsafe-apps)), so OpenUse plans to stay out of banking apps.

### Use map

Twelve areas of non-entertainment phone use, with how ready each is with today's tools. "Ready" means the route exists on stock Android; none of it is built in OpenUse yet.

| Area | Status | Blocker today |
|---|---|---|
| Messages and calls | Ready | App terms on automation; calls need approval |
| Email | Ready | Screen driving is fragile; no mail API in the first packs |
| Calendar and alarms | Ready | None known; uses Android's own APIs |
| Travel and maps | Ready | Some ride and booking apps may refuse automation |
| Photos and files | Ready | None known |
| Admin and alerts | Ready | Android 15 hides sign-in codes from notification listeners like ours ([Android Authority](https://www.androidauthority.com/android-15-sensitive-notifications-3416414)); codes stay the owner's |
| Shopping and delivery | Limits | Log-ins and bot checks |
| Health | Limits | NHS login two-factor; health data privacy with a cloud model |
| Documents and forms | Limits | Identity checks, selfies and captchas |
| Home | Limits | Vendor apps vary |
| Work apps | Limits | Employer device policy and work profiles |
| Money and bank apps | Blocked | Banks restrict apps when an accessibility service is on |

Usage figures behind the choice of areas: WhatsApp reaches 92% of UK smartphone users monthly, Google Maps 77%, and Amazon about 90% ([Ofcom, Online Nation 2025](https://www.ofcom.org.uk/media-use-and-attitudes/online-habits/from-apps-to-ai-search-how-the-uk-goes-online-in-2025)); 75% of UK adults use mobile banking ([UK Finance](https://www.ukfinance.org.uk/news-and-insight/press-release/digital-payments-continue-grow-mobile-wallets-become-more-popular)); app spending now exceeds game spending ([Sensor Tower via TechCrunch](https://techcrunch.com/2026/01/21/consumers-spent-more-on-mobile-apps-than-games-in-2025-driven-by-ai-app-adoption)). Older US figures put health information at 62% and banking at 57% of smartphone owners ([Pew, 2015](https://www.pewresearch.org/internet/2015/04/01/us-smartphone-use-in-2015/)). That is dated, and Ofcom's per-activity figures for banking and government services could not be reached.

Platform limits that apply across areas:

- Google Play bans autonomous accessibility actions, so OpenUse plans to ship outside Play ([Malwarebytes](https://www.malwarebytes.com/blog/mobile/2026/03/google-cracks-down-on-android-apps-abusing-accessibility)).
- Android 17 is reported to remove accessibility access from non-accessibility apps when Advanced Protection is on (same source).
- Google's sideload verification adds a 24-hour wait. ADB installs are exempt ([Android Authority](https://www.androidauthority.com/google-android-advanced-flow-sideloading-rollout-begins-3700073/)).
- Gemini automates only a few app categories today ([TechCrunch](https://techcrunch.com/2026/02/25/gemini-can-now-automate-some-multi-step-tasks-on-android)), and AppFunctions, which could replace screen driving for some apps, is in private preview ([Android](https://developer.android.com/ai/appfunctions)).

Approach: use on-device Android APIs first (calendar, contacts, alarms, media, Health Connect) and screen driving for the rest. No cloud connectors in the first packs. Agent-held voice calls are out for now; the agent may place a call only after approval, and the owner talks.

### Order of work

1. This roadmap.
2. Builds 1 and 2, as described above.
3. The approval inbox (Build 3, written; device run pending).
4. Tasks from the phone (Build 4, written; emulator run with a stand-in for Claude Code), then the home screen (Build 5, written).
5. Task pack 1: messages, email, calendar and alarms, end to end through the inbox.
6. Later packs: money and shopping, travel and health, then documents, home and work.

Whether any UK bank keeps working with the accessibility service on is unknown and needs a real phone to test.

## Not in scope

- A custom ROM or a modified Android build
- iPhone
- A Play Store listing
- Solving CAPTCHAs or two-factor codes. The agent stops and asks the owner.

## Open questions

- Whether third-party apps can call Android AppFunctions.
- Whether Google will restrict loopback ADB, which Shizuku depends on. On the emulator, the Shizuku bridge starts over ADB today.
- Which license the code will use. None has been chosen yet, so until one is added, the code is not licensed for reuse.

## Why this, and why now

Phone makers and AI companies have shipped agent features that work only inside a few curated apps. Within days of launch, large Chinese apps including WeChat and Alipay blocked Doubao's phone agent from their screens. A layer that runs on stock Android, keeps the owner's rules in front of every action, and can be checked on an emulator is one way to test whether an owner-controlled agent on a phone is practical. That is a hypothesis, not a result.
