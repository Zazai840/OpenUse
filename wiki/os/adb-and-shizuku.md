# ADB and Shizuku

This page explains how `adbd` runs commands as the shell user, how wireless debugging and port forwarding work, and how Shizuku exposes ADB privileges to apps over Binder.

Researched: 2026-12. Applies to: Android 11-17; Shizuku 13.x.

## ADB

- adb has a client, a server and a daemon (`adbd`) that runs as a background process on each device. The server listens on local TCP port 5037 [1].
- `adbd` starts when the device is in developer mode and USB or Wi-Fi debugging is enabled. On `user` builds this is the whole story. Debug builds can use build-time properties such as `ro.adb.secure` to skip authentication [2].
- By default `adbd` drops privileges: it reads `ro.secure` (default true), keeps root only on a debuggable build with `service.adb.root` set, and otherwise changes to the shell uid and gid [3]. It keeps extra groups such as input for diagnosis [3].
- The shell package's manifest requests, among others, `INJECT_EVENTS`, `WRITE_SECURE_SETTINGS`, `DUMP`, `READ_LOGS`, `GRANT_RUNTIME_PERMISSIONS`, `MANAGE_ACCESSIBILITY`, `READ_FRAME_BUFFER` and `CAPTURE_VIDEO_OUTPUT` [4]. The SELinux `shell` domain restricts it further, for example no direct writes to input devices [5]. See [permissions and SELinux](android-permissions-and-selinux.md).
- Wireless debugging (Android 11+) pairs once with `adb pair ipaddr:port` and a pairing code. A host is paired when its key is in the device's `adb_keys` [1][6]. Discovery uses mDNS service types `_adb._tcp`, `_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp` [6]. The user can revoke authorizations in Settings [1].
- The adb docs describe the workstation and device being on the same wireless network [1]. **Unverified:** whether wireless debugging works with no Wi-Fi connection. No official page states it either way.
- `adb connect` defaults to port 5555 [7]. `adb forward LOCAL REMOTE` maps a host port to a device socket. `adb reverse REMOTE LOCAL` maps a device port to the host. Both accept `tcp:PORT` [7].

## Shizuku

- Shizuku runs a Java process started with `app_process` using adb or root privileges. Apps talk to it over Binder, and it talks to the system server over Binder [8][9].
- The user starts the server with root or ADB. When an app starts, the server's Binder is sent to the app [8].
- Without root it must be restarted after every reboot. Wireless debugging start works on Android 11+ without a computer. Before Android 11 a computer is required [10][11].
- Pairing needs local network access [10]. Release 13.6.0 notes say it supports Android 16 QPR1, adds auto-start without root on Android 13+ when connected to a trusted Wi-Fi network, and changes the start command [12]. The setup guide still shows an older `start.sh` command and was last updated in 2023 [10].
- API: `ShizukuProvider`, `Shizuku.requestPermission()`, `ShizukuBinderWrapper` (forwards Binder calls to a service with ADB or root privilege), and `UserService`, which runs as root or as shell UID 2000 when started with adb [11]. `Shizuku#getUid()` returns 0 for root and 2000 for ADB [11]. `Shizuku#newProcess` is being removed in favor of `UserService` [11].
- Limits: ADB privileges are limited and differ across system versions, and shell cannot read other apps' data under `/data/user/0/<package>` [8][11].

## Loopback and platform restrictions

- **Unverified:** whether Google has restricted or will restrict wireless debugging over the device's own loopback address. Neither the Shizuku docs nor the adb pages mention it. The Shizuku issue tracker shows community reports of start failures on Android 17 (for example, a server dying at startup), but their contents were not read [13].
- **Unverified:** official statements on Advanced Protection Mode limiting ADB. None were found.

## What this means for OpenUse

- The shell UID gives OpenUse input injection, screenshots, `WRITE_SECURE_SETTINGS` and `MANAGE_ACCESSIBILITY` without root [4]. That is how setup can enable the accessibility service. See [accessibility](android-accessibility.md).
- Shizuku is a convenience layer, not a guaranteed one: it must be restarted after reboot, depends on a Wi-Fi-based pairing flow, and may break on new Android versions [10][12][13]. Design OpenUse so the accessibility and notification surfaces work after Shizuku stops.
- The MCP tunnel uses `adb forward` or `adb reverse` over an authorized connection [7]. The host must be paired first [6].
- Every ADB privilege is bounded by the shell SELinux domain and cannot reach other apps' private data [5][11].
- Track the loopback question per release. Keep a USB-ADB path as the documented fallback.

## Sources

1. [Android Debug Bridge (adb)](https://developer.android.com/tools/adb) - Android Developers
2. [How adbd starts](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/dev/how_adbd_starts.md) - Android Open Source Project
3. [adbd daemon/main.cpp](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/daemon/main.cpp) - Android Open Source Project
4. [packages/Shell/AndroidManifest.xml](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/Shell/AndroidManifest.xml) - Android Open Source Project
5. [private/shell.te](https://android.googlesource.com/platform/system/sepolicy/+/refs/heads/main/private/shell.te) - Android Open Source Project
6. [Architecture of ADB Wifi](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/dev/adb_wifi.md) - Android Open Source Project
7. [ADB(1) man page](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/user/adb.1.md) - Android Open Source Project
8. [Shizuku README](https://github.com/RikkaApps/Shizuku) - Shizuku project
9. [Introduction](https://shizuku.rikka.app/introduction/) - Shizuku project
10. [User manual](https://shizuku.rikka.app/guide/setup/) - Shizuku project
11. [Shizuku-API](https://github.com/RikkaApps/Shizuku-API) - Shizuku project
12. [Shizuku releases](https://github.com/RikkaApps/Shizuku/releases) - Shizuku project
13. [Shizuku issues](https://github.com/RikkaApps/Shizuku/issues) - Shizuku project (community reports)
