# OpenUse

OpenUse is a planned open-source agent layer for stock Android, but the project has not chosen a license. It adds agent tools to an existing phone without replacing Android. The idea comes from Omarchy, a setup script that turns a fresh Arch Linux install into a finished desktop.

Builds 1 through 9 are implemented. Builds 1 through 8 have run on an Android 14 emulator. Builds 4, 5, and 7 used a stand-in for Claude Code. Build 9 also used the stand-in and ran there only for Undo. Unit tests cover its send path, but Gmail itself has not been tested. There is no release, and the app has not been tested on a physical phone. See [build details](docs/builds.md) for verification limits and the [roadmap](docs/roadmap.md) for planned work.

<a id="what-it-will-be"></a>

## What OpenUse does

OpenUse adds an agent-controlled layer to a stock Android phone. It does not require root or a custom ROM. The app routes agent actions through an owner-controlled gate and records each tool call in a readable log. See [how the gate and inbox work](docs/how-it-works.md).

The project is not released. The emulator is the first test target. OpenUse is intended for installation over ADB, not Google Play, because of the Play accessibility policy. See the [roadmap and platform limits](docs/roadmap.md).

## Install and try OpenUse

Use the commands below to install OpenUse on an Android emulator or a connected phone. The emulator is the verified target. Read the [build and test results](docs/builds.md) before using a phone.

### Build 1: Phone joins (built, emulator only)

Install Android Platform Tools and JDK 17. For an emulator or a USB-connected phone, run setup and check its report:

```sh
brew install android-platform-tools
./setup.sh
./setup.sh doctor
```

For a phone using wireless debugging, pair it once, then connect and check setup:

```sh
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

OpenUse creates an access token on first start. Each tool call goes through the owner rules and is logged. See [the tool list and gate behavior](docs/builds.md#build-2-agents-drive-it).

<a id="how-it-is-planned-to-work"></a>
<a id="where-this-is-going"></a>
<a id="not-in-scope"></a>
<a id="open-questions"></a>
<a id="why-this-and-why-now"></a>
<a id="build-3-approval-inbox-unit-tested-and-run-on-an-android-14-emulator"></a>
<a id="build-4-tasks-from-the-phone-emulator-only"></a>
<a id="connect-your-own-computer-and-model"></a>
<a id="build-5-home-screen-emulator-only"></a>
<a id="build-6-approvals-the-phone-runs-and-notification-replies-part-1-of-task-pack-1-unit-tested"></a>
<a id="build-7-message-sweeps-part-3-of-task-pack-1-emulator-only"></a>
<a id="build-8-calendar-and-alarms-part-2-of-task-pack-1-run-on-an-android-14-emulator"></a>
<a id="build-9-email-by-screen-in-gmail-part-4-of-task-pack-1-emulator-for-undo-unit-tests-for-the-rest"></a>
<a id="three-lanes"></a>
<a id="approval-inbox-and-batching"></a>
<a id="use-map"></a>
<a id="order-of-work"></a>

## Learn more

- [Build details](docs/builds.md) explains each implemented build and how it was verified.
- [How the gate and inbox work](docs/how-it-works.md) explains the phone and relay.
- [Roadmap and platform limits](docs/roadmap.md) covers planned work, open questions, and items outside scope.
- [Operating-system research](wiki/index.md) lists background pages about Android, Linux, and iOS.
