# Android app components and background execution

This page explains how Android activities, services, broadcast receivers, and content providers work and how the platform limits background execution.

Researched: 2026-12. Applies to: Android 12-16.

## The four components

Every app is built from components declared in its manifest. Their code runs on the process's main thread unless the app starts other threads. Blocking it for more than a few seconds causes an "application not responding" (ANR) dialog [1].

- **Activity**: one screen. Activities are arranged in a *task*, a stack called the back stack, in the order they were opened [2]. Launch modes change this: with `singleTask` the system reuses an existing instance in a task with the same affinity, calls `onNewIntent()`, and destroys the activities above it [2].
- **Service**: work without UI. A service runs on the main thread of its hosting process unless told otherwise [3]. A *started* service runs until stopped. A *bound* service lives only while clients are bound, and one can be both [4][5].
- **Broadcast receiver**: reacts to system or app events delivered as intents. The process is only protected while `onReceive()` runs [6][7].
- **Content provider**: manages access to a central data repository and is the supported way to share data between apps, with permissions enforced per provider [8].

Intents, filters and `exported` are in [Binder, AIDL and intents](android-binder-and-intents.md).

## Foreground services

A foreground service performs work the user can notice and shows a status bar notification [9]. Since Android 14 each one must declare a service type in the manifest plus a matching `FOREGROUND_SERVICE_*` permission, and some types need runtime permissions first [10]. Selected types [10]:

- `mediaProjection`: the app must first call `createScreenCaptureIntent()`, which shows the user's consent prompt. See [Screen capture](android-screen-capture.md).
- `camera`, `location`, `microphone`: need the runtime permission, which is "while-in-use".
- `specialUse`: for cases no other type covers. The manifest must describe the use, and it is reviewed on Play submission.
- `mediaProcessing` has a system timeout. After it `onTimeout()` is called and the service must stop within seconds or the app gets an ANR. `onTimeout()` is not available on Android 14 or lower [10].

## Starting from the background

Apps targeting Android 12+ cannot start foreground services while in the background, except in listed cases (throws `ForegroundServiceStartNotAllowedException`) [11]. Exemptions include: the app moves from a visible state, a user action on a notification, bubble or widget, a high-priority FCM message, an exact alarm for a user request, the current input method, `BOOT_COMPLETED` receivers (with type restrictions from Android 14), the user disabling battery optimization for the app, and holding `SYSTEM_ALERT_WINDOW` with a visible overlay on Android 15 [11]. Services needing while-in-use permissions (camera, microphone, location) cannot be created from the background even under an exemption [11].

For activities, background starts are blocked unless, among others, the app has a visible window, is the input method, holds `SYSTEM_ALERT_WINDOW`, or the PendingIntent came from the system, for example a notification tap [12].

## Other background limits

- Android 8: idle apps are limited in using background services. Apps targeting 26+ cannot register manifest receivers for most implicit broadcasts, with exceptions such as `BOOT_COMPLETED` and `LOCALE_CHANGED` [13][7].
- Doze and App Standby defer background CPU, network and alarms. Apps on the exemption list can use the network and hold partial wake locks during Doze, but regular alarms still do not fire [14].
- Android 16 enforces job runtime quotas based on standby bucket and whether a job runs alongside a foreground service [15].
- Android 12+ blocks starting activities from services or receivers acting as notification trampolines [5].

## What this means for OpenUse

- Run the MCP server in a foreground service. For screen capture it must be a `mediaProjection` service started after the user's consent prompt [10].
- Do not expect to start foreground services or activities freely from the background. Start work from a user-visible state, a notification action, or the accessibility service where documented [11][12]. **Unverified:** whether an enabled accessibility service counts as a background-start exemption. It is not in the list read.
- Ask the user to disable battery optimization for the app to reduce Doze and standby effects, and note vendor skins may add stricter kills [14].
- Prefer content providers and intents over private files when exchanging data with other apps [8].

## Sources

1. [Processes and threads overview](https://developer.android.com/guide/components/processes-and-threads) - Android Developers
2. [Tasks and the back stack](https://developer.android.com/guide/components/activities/tasks-and-back-stack) - Android Developers
3. [Services overview](https://developer.android.com/develop/background-work/services) - Android Developers
4. [Bound services overview](https://developer.android.com/develop/background-work/services/bound-services) - Android Developers
5. [Behavior changes: Android 12](https://developer.android.com/about/versions/12/behavior-changes-12) - Android Developers
6. [Processes and app lifecycle](https://developer.android.com/guide/components/activities/process-lifecycle) - Android Developers
7. [Implicit broadcast exceptions](https://developer.android.com/develop/background-work/background-tasks/broadcasts/broadcast-exceptions) - Android Developers
8. [Content provider basics](https://developer.android.com/guide/topics/providers/content-provider-basics) - Android Developers
9. [Foreground services overview](https://developer.android.com/develop/background-work/services/fgs) - Android Developers
10. [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types) - Android Developers
11. [Restrictions on starting foreground services from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) - Android Developers
12. [Background activity launch restrictions](https://developer.android.com/guide/components/activities/background-starts) - Android Developers
13. [Background execution limits](https://developer.android.com/about/versions/oreo/background) - Android Developers
14. [Doze and App Standby](https://developer.android.com/training/monitoring-device-state/doze-standby) - Android Developers
15. [Behavior changes: Android 16 (all apps)](https://developer.android.com/about/versions/16/behavior-changes-all) - Android Developers
