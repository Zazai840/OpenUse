# Android notification listener

This page explains what a `NotificationListenerService` can read and do and how recent Android versions redact sensitive notification content.

Researched: 2026-12. Applies to: Android 13-17.

## What a listener can do

- The service declares the `BIND_NOTIFICATION_LISTENER_SERVICE` permission and an intent filter for the service interface [1]. It waits for `onListenerConnected()` before using the listener. `requestRebind()` is the only call safe before connection or after disconnection [1].
- `onNotificationPosted(StatusBarNotification)` reports new notifications [1]. `getActiveNotifications()` returns notifications visible to the current user. `getCurrentRanking()` returns ranking data [1].
- A `StatusBarNotification` carries a key, package name, id, tag, post time, the `Notification`, the user, and whether it is ongoing [2].
- `cancelNotification(key)` dismisses one notification and `snoozeNotification(key, ms)` snoozes it [1].
- A `Notification.Action` has an `actionIntent` to send when invoked. `getRemoteInputs()` returns the text inputs. `SEMANTIC_ACTION_REPLY` marks reply actions [3]. Use these actions to reply from a notification.
- Apps targeting Android 12 or higher cannot start activities from services or receivers handling notification action clicks [3].
- Low-RAM devices on Android 10 and below cannot grant notification access [1].
- **Unverified:** that the user must enable the listener in Settings, and which extras (title, text) are always present. The part of the reference read did not state them. The restricted-settings block for sideloaded apps is covered in [accessibility](android-accessibility.md) and is **unverified** for listeners in the same way.

## Redaction

- Android 15 stops untrusted listener apps reading unredacted content from notifications where a one-time passcode (OTP) was detected. Trusted apps, such as companion device manager associations, are exempt [4].
- The `RECEIVE_SENSITIVE_NOTIFICATIONS` permission lets a listener receive notifications with sensitive information. Its protection level is `signature|preinstalled|knownSigner|role` [5]. A third-party sideloaded app cannot normally obtain it. **Unverified:** the roles that grant it.
- During screen sharing, notification content is hidden or replaced by the public version [4]. See [screen capture](android-screen-capture.md).

## What this means for OpenUse

- A notification listener is a cheap, event-driven way to learn about messages, calls and alerts without polling the screen.
- Do not rely on reading OTP codes from notifications on Android 15+. Plan to fall back to the app UI, with user approval [4][5].
- Reply and act through `RemoteInput` actions where present. They avoid opening the app [3].
- Dismissing and snoozing are available to a listener [1].
- Combine with the accessibility service ([accessibility](android-accessibility.md)) to open the originating app when no action exists.

## Sources

1. [NotificationListenerService](https://developer.android.com/reference/android/service/notification/NotificationListenerService) - Android Developers
2. [StatusBarNotification](https://developer.android.com/reference/android/service/notification/StatusBarNotification) - Android Developers
3. [Notification.Action](https://developer.android.com/reference/android/app/Notification.Action) - Android Developers
4. [Android 15 behavior changes: all apps](https://developer.android.com/about/versions/15/behavior-changes-all) - Android Developers
5. [Manifest.permission](https://developer.android.com/reference/android/Manifest.permission#RECEIVE_SENSITIVE_NOTIFICATIONS) - Android Developers
