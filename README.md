# OpenUse

OpenUse is an open-source agent layer for stock Android. It adds agent tools to an existing phone without replacing Android.

**Status:** Builds 1 through 9 are implemented. Builds 1 through 8 have run on an Android 14 emulator. Build 9 has run on the emulator for archive and Undo; unit tests cover the remaining email behavior. Builds 3 and 6 have also run on the emulator. No release is available, and the app has not been tested on a physical phone. See [Builds 1 through 9](docs/builds.md) for details and limits. The [roadmap](docs/roadmap.md) describes work that is still planned.

## What OpenUse does

OpenUse adds an agent-controlled layer to a stock Android phone. It does not require root or a custom ROM. The app routes agent actions through an owner-controlled gate and records each tool call in a readable log. See [how the gate and inbox work](docs/how-it-works.md).

The project is not released. The emulator is the first test target. OpenUse is intended for installation over ADB, not Google Play, because of the Play accessibility policy. See the [roadmap and platform limits](docs/roadmap.md).

## Install and try OpenUse

Use the setup commands below to install OpenUse on an Android emulator or a connected phone. The emulator is the verified target; see [build and test results](docs/builds.md) before using a phone.

### Build 1: Phone joins (built, emulator only)

Install Android Platform Tools and JDK 17. Connect an emulator or pair a phone with wireless debugging, then run setup and check its report:

```sh
brew install android-platform-tools
./setup.sh pair HOST:PORT CODE
./setup.sh --connect HOST:PORT
./setup.sh doctor
```

The setup script installs OpenUse and Shizuku, grants the required permissions, and checks each grant. The emulator is the verified target. For supported connection options and device limits, see [build details](docs/builds.md).

### Build 2: Agents drive it (built, emulator only)

Connect the phone's tools to Claude Code through the ADB tunnel:

```sh
./setup.sh rules rules.json
./setup.sh connect
claude --mcp-config .cache/mcp.json
./setup.sh log
```

OpenUse creates an access token on first start. Each tool call goes through the owner rules and is logged. See [the tool list and gate behavior](docs/builds.md#build-2-agents-drive-it-built-emulator-only).

## How it is planned to work

See [build details](docs/builds.md) and the [roadmap](docs/roadmap.md).

### Build 1: Phone joins (built, emulator only)

See [build details](docs/builds.md).

### Build 2: Agents drive it (built, emulator only)

See [build details](docs/builds.md).

### Build 3: Approval inbox (unit-tested and run on an Android 14 emulator)

See [build details](docs/builds.md).

### Build 4: Tasks from the phone (emulator only)

See [build details](docs/builds.md).

### Connect your own computer and model

See [build details](docs/builds.md).

### Build 5: Home screen (emulator only)

See [build details](docs/builds.md).

### Build 6: Approvals the phone runs, and notification replies (part 1 of task pack 1; unit-tested)

See [build details](docs/builds.md).

### Build 7: Message sweeps (part 3 of task pack 1; emulator only)

See [build details](docs/builds.md).

### Build 8: Calendar and alarms (part 2 of task pack 1; run on an Android 14 emulator)

See [build details](docs/builds.md).

### Build 9: Email by screen in Gmail (part 4 of task pack 1; emulator for Undo, unit tests for the rest)

See [build details](docs/builds.md).

## Where this is going

See the [roadmap](docs/roadmap.md).

### Three lanes

See the [roadmap](docs/roadmap.md).

### Approval inbox and batching

See the [roadmap](docs/roadmap.md).

### Use map

See the [roadmap](docs/roadmap.md).

### Order of work

See the [roadmap](docs/roadmap.md).

## Not in scope

See the [roadmap](docs/roadmap.md).

## Open questions

See the [roadmap](docs/roadmap.md).

## Why this, and why now

See the [roadmap](docs/roadmap.md).
