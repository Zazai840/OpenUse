# OpenUse

OpenUse is a planned open-source agent layer for stock Android. The idea comes from Omarchy, which turns a fresh Arch Linux install into a finished desktop that an owner can script and direct. OpenUse aims to do the same for a phone: leave the phone's own software in place, and add a layer that lets an agent do things on it, under rules the owner writes.

**Status: nothing is built yet.** This repository holds the plan and the research behind it. There is no app, no script and no release. Everything below describes what the project is going to be. Where a point is unverified, this README says so.

## What it will be

- **An agent layer, not a new phone OS.** OpenUse adds software to an Android phone that already works. It needs no root, no custom ROM and no unlocked bootloader.
- **Outside the Play Store.** Google Play's accessibility rules restrict autonomous use of accessibility services, so OpenUse plans to ship as an APK installed over ADB, not through Play.
- **Owner rules before agent actions.** Looking at the screen, reading notifications and moving around are always allowed. Actions inside an app are allowed only for the apps the owner lists. Paying, sending, deleting, calling and logging in always ask first, by notification.
- **Every action logged.** Each call an agent makes goes through one gate, and the gate writes it to a log the owner can read.
- **Tested on an Android emulator first.** The first checks run on an emulator, not a personal phone.

## How it is planned to work

OpenUse is planned in three builds. Each one is a separate piece that can be used and reviewed on its own.

### Build 1: Phone joins

One command from a Mac, run over ADB, installs the OpenUse app and [Shizuku](https://shizuku.rikka.app/), grants the accessibility and notification permissions, and starts the bridge. A doctor command, run from the script and from inside the app, will show each grant as green or red.

Shizuku is the planned shell bridge. Whether Google will keep loopback ADB open for it is not known yet.

### Build 2: Agents drive it

A Model Context Protocol (MCP) server runs on the phone and listens on localhost. The Mac reaches it through an ADB tunnel, so the server is not exposed to the network. Its tools are planned as:

- `observe_screen`, `screenshot`
- `tap`, `type`, `swipe`, `back`, `home`
- `open_app`, `list_apps`
- `read_notifications`

Every call passes through the owner-rule gate described above. URL schemes outside an allow list are refused. Build 2 will get a careful, line-by-line review before it is merged.

The check for Build 2 is five scripted tasks, run by Claude Code on a Mac against the emulator.

### Later

- **Agent on the phone:** which model runs on the phone, and how the owner summons it. Not decided.
- **Intent-bar launcher:** a home screen where the first thing is a bar for stating what you want, with apps second.

## Not in scope

- A custom ROM or a modified Android build
- iPhone
- A Play Store listing
- Solving CAPTCHAs or two-factor codes. The agent stops and asks the owner.

## Open questions

- Whether third-party apps can call Android AppFunctions, or only Google's own apps can.
- Whether Google will restrict loopback ADB, which Shizuku depends on.
- Which license the code will use. None has been chosen yet, so until one is added, the code is not licensed for reuse.

## Why this, and why now

Phone makers and AI companies have shipped agent features that work only inside a few curated apps. Some third-party phone agents were blocked by large apps such as payment and messaging apps. A layer that runs on stock Android, keeps the owner's rules in front of every action, and can be checked on an emulator is one way to test whether an owner-controlled agent on a phone is practical. That is a hypothesis, not a result.
