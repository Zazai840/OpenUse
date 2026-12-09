# Android Binder, AIDL and intents

How Android apps and services talk across processes: the Binder driver, AIDL interfaces, intents and filters, and PendingIntent.

Researched: 2026-12. Applies to: Android 12-16.

## Binder

Binder is Android's interprocess communication system: a client calls a method on a *proxy*, and the call executes on a *node* in the server process as if local [1]. A call becomes a transaction holding the node and method identifiers plus a copy of the arguments; the binder kernel driver finds the process hosting the node, copies the transaction into its address space, picks a thread there to handle it, and returns the reply the same way [1]. Typical uses are apps talking to `system_server`, system services talking to HALs, and app-to-app calls [1]. Binder is the basis of HAL calls: see [Android architecture](android-architecture.md). General Linux IPC is in [IPC](ipc.md).

## AIDL

The Android Interface Definition Language defines interfaces whose calls go over Binder [1][2]. Details documented for apps [2]:

- A `oneway` method does not block: it sends the transaction and returns immediately, and the implementation receives it on a Binder thread pool.
- Bound services return an `IBinder` through `onBind()`; clients get it in `onServiceConnected()` [3].

HIDL is deprecated; only AIDL is recommended for new system implementations [1]. **Unverified:** how a service identifies its caller (`Binder.getCallingUid()`) was not read in a primary source for this page.

## Intents

An `Intent` is a message used to start an activity or service or to deliver a broadcast [4]. An *explicit* intent names the component to start; an *implicit* intent declares a general action, and the system chooses a component whose intent filter matches [4]. An intent filter is a manifest expression stating what intents a component accepts; a component with no filters can be started only by an explicit intent [4]. For apps targeting Android 12 (API 31) or higher, every activity, service or receiver with an intent filter must declare `android:exported`, otherwise the app will not install [5]. Components are normally exported only when other apps are meant to reach them. See [Components](android-components.md).

## PendingIntent

A `PendingIntent` wraps an `Intent` and lets another app run it with the creating app's identity and permissions; the system keeps the token even if the creator's process is gone [4][6]. Common uses are notification actions, alarms and widgets [4]. Security guidance [6]:

- Set explicit component, action and package, and use `FLAG_IMMUTABLE` so a mutable PendingIntent cannot be filled in by another app to reach non-exported components.
- Use `FLAG_ONE_SHOT` to stop replay of actions that must run once.

For activity starts from the background, a PendingIntent sender on Android 14+ must opt in via `ActivityOptions.setPendingIntentBackgroundActivityStartMode()` or the launch may be blocked [7].

## What this means for OpenUse

- Binder is how OpenUse's app reaches framework services such as accessibility and notifications [1]; the MCP link to the host is a separate channel (planned: ADB tunnel), not Binder.
- OpenUse can drive other apps by sending implicit or explicit intents (open a URL, share, call), which is more reliable than tapping through a UI when a target exists [4].
- Exported components of OpenUse are an attack surface for other apps; keep them unexported, require signature permissions, and make any PendingIntent immutable [5][6].
- Starting activities from the background is restricted, so intents launched by the agent while the phone is idle may be blocked [7].

## Sources

1. [Binder overview](https://source.android.com/docs/core/architecture/ipc/binder-overview) - Android Open Source Project
2. [Android Interface Definition Language (AIDL)](https://developer.android.com/develop/background-work/services/aidl) - Android Developers
3. [Bound services overview](https://developer.android.com/develop/background-work/services/bound-services) - Android Developers
4. [Intents and intent filters](https://developer.android.com/guide/components/intents-filters) - Android Developers
5. [Behavior changes: Android 12](https://developer.android.com/about/versions/12/behavior-changes-12) - Android Developers
6. [Pending intent vulnerabilities](https://developer.android.com/privacy-and-security/risks/pending-intent) - Android Developers
7. [Background activity launch restrictions](https://developer.android.com/guide/components/activities/background-starts) - Android Developers
