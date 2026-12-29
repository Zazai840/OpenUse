# Android sandbox and processes

This page explains how Android starts app processes, isolates them by UID, and chooses which processes to kill under memory pressure.

Researched: 2026-12. Applies to: Android 10-16.

## Process start: the Zygote

`init` starts the Zygote, which is the root of all system and app processes with the same ABI. A WebView Zygote also exists for processes that run WebViews [1]. When an app needs a process, `system_server` sends a command over a Unix domain socket to the Zygote, which forks, then changes the new process's PID, cgroup and other attributes [1]. Optionally a pool of pre-forked "unspecialized app processes" (USAP) is kept to speed this up [1].

## The app sandbox

Android assigns each app a unique UID and runs it in its own process. The kernel enforces isolation through standard Linux user and group IDs [2]. By default apps cannot read each other's data or use protected functions without permission [2]. The sandbox applies equally to native and managed code [2]. It was hardened over releases [2]:

- Android 5.0: SELinux separates system from apps, but all third-party apps shared one SELinux context.
- Android 6.0: default app home directory mode for apps targeting API 24+ moved from 751 to 700.
- Android 8.0: all apps run under a seccomp-bpf filter limiting allowed syscalls.
- Android 9: apps targeting API 28+ run in per-app SELinux sandboxes.
- Android 10: apps get a limited raw view of the filesystem. Direct access to paths like `/sdcard/DCIM` is removed, while package-specific paths stay accessible.

Sharing between apps is meant to go through content providers or the `MediaStore`/document intents, not world-readable files [2]. See [Components](android-components.md). Permissions and SELinux are in [Permissions and SELinux](android-permissions-and-selinux.md).

## Process lifetime is the system's decision

An app cannot control how long its process lives. The system decides from the components running, their importance to the user and available memory [3]. Importance order [3]:

1. **Foreground**: top resumed activity, a receiver running `onReceive()`, or a service executing a lifecycle callback.
2. **Visible**: a visible but unfocused activity, a foreground service, or a service bound for a feature the user is aware of (live wallpaper, input method).
3. **Service**: a process with a started service. Long-running ones (such as 30 minutes) may be demoted to cached.
4. **Cached**: not needed. Killed freely.

A thread started from a `BroadcastReceiver` is not protected once `onReceive()` returns. The documented fix is to schedule a job [3].

## Low memory killer

Under memory pressure the userspace `lmkd` daemon kills processes in the reverse of the importance order above. How it decides is on [Memory](memory.md#androids-low-memory-killer).

## Power-based limits

Separately from memory, App Standby Buckets (Android 9+) place apps in active, working set, frequent, rare, restricted or never buckets, limiting job and alarm frequency [5]. Services and broadcast limits are in [Components](android-components.md).

## What this means for OpenUse

- The OpenUse APK is sandboxed like any app: its own UID, no access to other apps' private data [2]. Cross-app capability must come from the accessibility service, the notification listener or the ADB shell, not file access.
- Its process can be killed at any time unless it holds a foreground service or equivalent importance [3]. Keep a foreground service for the MCP server and expect restarts.
- A bound or user-enabled accessibility service is system-managed, but its process still competes for memory under `lmkd` [4]. **Unverified:** how lmkd ranks accessibility-service processes. The pages read do not say.
- Standby buckets can defer jobs and alarms [5]. Do not rely on scheduled jobs for latency-sensitive agent actions.

## Sources

1. [Zygote](https://source.android.com/docs/core/runtime/zygote) - Android Open Source Project
2. [Application Sandbox](https://source.android.com/docs/security/app-sandbox) - Android Open Source Project
3. [Processes and app lifecycle](https://developer.android.com/guide/components/activities/process-lifecycle) - Android Developers
4. [Low memory killer daemon](https://source.android.com/docs/core/perf/lmkd) - Android Open Source Project
5. [App Standby Buckets](https://developer.android.com/topic/performance/appstandby) - Android Developers
