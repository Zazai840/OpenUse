# Android screen capture

The routes for getting pixels off the screen, and what consent and secure-window rules apply to each.

Researched: 2026-12. Applies to: Android 14-17.

## MediaProjection

- An app must request user consent before each media projection session. A session is one call to `createVirtualDisplay()`, and a consent token may be used only once [1].
- From Android 14, reusing the `createScreenCaptureIntent()` result, or calling `createVirtualDisplay()` twice on one projection, throws `SecurityException` [1].
- Android 14 adds app screen sharing, where the user shares a single app window instead of the whole screen. An app can request the full screen with `createConfigForDefaultDisplay()`, but manufacturers can override that [1].
- Apps targeting SDK 34+ must declare the `FOREGROUND_SERVICE_MEDIA_PROJECTION` permission and `foregroundServiceType="mediaProjection"`, and must register a callback or `createVirtualDisplay()` throws [1][2].
- The projection stops on user action, screen lock or another session starting [2]. On Android 15, screen projection stops when the device locks, and a status-bar chip lets the user stop sharing [3].

## Accessibility screenshots

- `takeScreenshot()` needs `canTakeScreenshot` in the service metadata; it fails when a window has secure content or when called again too soon [4]. The reference page describes no per-capture consent prompt, only the user enabling the service [4]. **Unverified:** the minimum API level and the exact minimum interval; the reference page did not state them. See [accessibility](android-accessibility.md).

## Shell and UiAutomation

- `UiAutomation.takeScreenshot()` returns a bitmap or null [5]. The shell package requests `READ_FRAME_BUFFER` and `CAPTURE_VIDEO_OUTPUT` [6].
- **Unverified:** the `screencap` command's flags (`-p` for PNG output is the commonly used one); the source file could not be fetched.

## Secure content

- `FLAG_SECURE` marks a window as secure, preventing it from appearing in screenshots or on non-secure displays. Windows hosting sensitive views are also marked secure during media projection [7].
- During screen sharing on Android 15, notification content is hidden (or the app's public version is shown), and `setContentSensitivity` regions are hidden from remote viewers. The default system recorder is exempt because recordings stay on the device [3].
- `DETECT_SCREEN_CAPTURE` lets an app learn that a capture of its windows was attempted [8].

## What this means for OpenUse

- MediaProjection needs a fresh user tap per session, so an unattended agent cannot depend on it; reserve it for supervised sessions.
- Accessibility `takeScreenshot()` is the lowest-friction capture once the service is enabled, but expect blank or refused results on banking, password and DRM screens [4][7].
- Prefer the accessibility tree for text and use screenshots as a second signal for custom-drawn UI ([accessibility](android-accessibility.md)).
- **Unverified:** that no consent prompt applies to shell capture; only the permission grants were confirmed. A shell-level process holds the capture permissions [5][6] so Shizuku is the unattended fallback; see [ADB and Shizuku](adb-and-shizuku.md).
- Treat `FLAG_SECURE` as a boundary to respect and report, not bypass.

## Sources

1. [Media projection](https://developer.android.com/media/grow/media-projection) - Android Developers
2. [MediaProjectionManager](https://developer.android.com/reference/android/media/projection/MediaProjectionManager) - Android Developers
3. [Android 15 behavior changes: all apps](https://developer.android.com/about/versions/15/behavior-changes-all) - Android Developers
4. [AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) - Android Developers
5. [UiAutomation](https://developer.android.com/reference/android/app/UiAutomation) - Android Developers
6. [packages/Shell/AndroidManifest.xml](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/Shell/AndroidManifest.xml) - Android Open Source Project
7. [WindowManager.LayoutParams](https://developer.android.com/reference/android/view/WindowManager.LayoutParams) - Android Developers
8. [Manifest.permission](https://developer.android.com/reference/android/Manifest.permission) - Android Developers
