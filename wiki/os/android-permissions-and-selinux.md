# Android permissions and SELinux

This page explains how Android grants app permissions, what special app access and app ops allow, and how SELinux confines processes.

Researched: 2026-12. Applies to: Android 10-16.

## Permission types

Android groups permissions by the scope of data or actions they unlock [1]:

- **Install-time**: granted automatically at install. This includes *normal* permissions (low risk) and *signature* permissions, granted only to apps signed with the same certificate as the app or OS that defines the permission. Some signature permissions are not meant for third-party apps [1].
- **Runtime** ("dangerous"): the app must request them and the user answers a prompt. Examples are location, contacts, camera and microphone [1].
- **Special**: tied to particular powerful operations (drawing over other apps, exact alarms, all-files access). Only the platform and OEMs define them. The protection level is `appop`. The user grants them on Settings > Apps > Special app access, with no dialog [1][2].

Services such as accessibility, autofill and VPN use service-binding signature permissions (for example `BIND_ACCESSIBILITY_SERVICE`) so that only the system can bind to them [1][3][4].

## Accessibility and notification listener access

Neither is a runtime prompt. An accessibility service must declare `BIND_ACCESSIBILITY_SERVICE` and an intent filter, otherwise the system ignores it, and it starts only when the user turns it on in device settings [3]. A notification listener likewise must declare `BIND_NOTIFICATION_LISTENER_SERVICE` [4]. Capabilities such as reading window content are declared in the service's configuration (for example `canRetrieveWindowContent`) [3]. Behaviour is covered in [Accessibility](android-accessibility.md) and [Notifications](android-notifications.md).

**Unverified:** on Android 13 and later, apps installed outside a store can have "restricted settings" that grey out enabling accessibility or notification-listener access until the user opts in via app info. The developer documentation I read does not describe it. Confirm against AOSP source before relying on it, and see [ADB and Shizuku](adb-and-shizuku.md) for whether an ADB install changes this.

## App ops

`AppOpsManager` app ops serve two purposes: access control and tracking [5]. Each platform runtime permission (apart from background modifiers) has an associated app op used for tracking and for "silent failures": when the permission is granted but the op is `MODE_IGNORED`, callers receive placeholder behaviour instead of a `SecurityException` [5]. Tracked data can be read only by system components [5]. The `appops` shell command can inspect grants, as Android 13 notes show with `adb shell cmd appops get --uid PACKAGE_NAME` [6].

## SELinux

Android uses SELinux for mandatory access control over all processes, including root, with default deny [7]. Modes are permissive (log only) and enforcing. Android ships enforcing, and a domain can be made permissive individually [7]. SELinux has been fully enforced since Android 5.0, covering more than 60 domains [7]. Policy rules grant a *type* (domain) permissions on object classes, for example `allow` rules naming `open` on class `file` [8]. Android 8.0 split policy so vendor and platform parts can be updated independently [7]. Per-app SELinux sandboxes are described in [Android sandbox and processes](android-sandbox-and-processes.md).

## What this means for OpenUse

- Access that matters most to OpenUse (accessibility, notification listener) is user-toggled in Settings and cannot be requested by a normal runtime prompt, so setup needs a user step, or an ADB step if the shell can grant it [3][4].
- Signature and privileged permissions are not obtainable by an ordinary APK. Plan on special app access and what the ADB shell can grant ([ADB and Shizuku](adb-and-shizuku.md)).
- SELinux confines the ADB shell and Shizuku's process [7]. **Unverified:** the current Android documentation read does not state the shell's exact SELinux domain or permission set.
- Permissions can be revoked or ops changed at any time by the user. The agent must check state before each action [1].

## Sources

1. [Permissions on Android](https://developer.android.com/guide/topics/permissions/overview) - Android Developers
2. [Request special permissions](https://developer.android.com/training/permissions/requesting-special) - Android Developers
3. [AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) - Android Developers
4. [NotificationListenerService](https://developer.android.com/reference/android/service/notification/NotificationListenerService) - Android Developers
5. [AppOpsManager](https://developer.android.com/reference/android/app/AppOpsManager) - Android Developers
6. [Behavior changes: Android 13](https://developer.android.com/about/versions/13/behavior-changes-13) - Android Developers
7. [Security-Enhanced Linux in Android](https://source.android.com/docs/security/features/selinux) - Android Open Source Project
8. [Security policy concepts](https://source.android.com/docs/security/features/selinux/concepts) - Android Open Source Project
