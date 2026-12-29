# Android input injection

This page explains how Android routes touch and key events and which input-injection methods non-system apps can use.

Researched: 2026-12. Applies to: Android 13-17.

## The pipeline

- Events flow from device firmware to the Linux kernel driver, then `EventHub`, `InputReader` and `InputDispatcher`, which forwards them to the right window [1].
- `EventHub` opens each input device's `evdev` driver [1]. `InputReader` decodes its events into Android input events based on the device class [1].
- The overview page has no section on injected events and does not mention `InputManagerService` [1].
- Touch screens almost always need an input device configuration (`.idc`) file [2].

## Ways to inject

- **INJECT_EVENTS permission.** The shell package's manifest requests `INJECT_EVENTS` under "Internal permissions granted to the shell" [3]. The public `Manifest.permission` reference does not list it, and `InputManager` has no public `injectInputEvent` [4][5]. **Unverified:** its protection level, and so whether third-party apps can hold it. The manifest text read did not show it.
- **UiAutomation.** `UiAutomation.injectInputEvent(event, sync)` injects arbitrary events simulating keyboards and touch devices [6]. It also offers `takeScreenshot()`, `executeShellCommand()` ("similar to running adb shell") and `adoptShellPermissionIdentity()`, which lets code call APIs protected by permissions "granted to the shell UID" [6]. It is obtained through instrumentation, with flags such as `FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES` [6].
- **UI Automator.** `UiDevice` wraps this with `click`, `swipe`, `pressKeyCode` and `takeScreenshot`. Its `executeShellCommand` is marked discouraged [7].
- **`adb shell input`.** SELinux policy comments name the `input` command and `UiAutomation#injectInputEvent` as the sanctioned routes, and a neverallow stops the shell domain writing to input device nodes directly ("an abuse vector") [8]. The same policy allows shell `uhid` access for input injection [8]. **Unverified:** the exact subcommands (`tap`, `swipe`, `text`, `keyevent`...). The source file could not be fetched.
- **Accessibility gestures and node actions.** `dispatchGesture()` and `performAction()` need no shell access. See [accessibility](android-accessibility.md).

## What this means for OpenUse

- Prefer node actions (`ACTION_CLICK`, `ACTION_SET_TEXT`) where a node exists. They target UI elements, not coordinates, and survive layout changes ([accessibility](android-accessibility.md)).
- Use `dispatchGesture()` for swipes and taps on custom-drawn views. No ADB step is needed.
- A Shizuku-based shell process (UID 2000) holds `INJECT_EVENTS` [3], so it can inject raw events and run `input`. See [ADB and Shizuku](adb-and-shizuku.md). Treat this as the fallback when no accessibility node exists.
- Kernel-level injection from the shell is blocked by policy [8]. Do not plan on `/dev/input` writes.
- Injected input may still be refused by secure windows and system dialogs. **Unverified:** the exact set of surfaces. Test per Android version.

## Sources

1. [Input overview](https://source.android.com/docs/core/interaction/input) - Android Open Source Project
2. [Input device configuration files](https://source.android.com/docs/core/interaction/input/input-device-configuration-files) - Android Open Source Project
3. [packages/Shell/AndroidManifest.xml](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/Shell/AndroidManifest.xml) - Android Open Source Project
4. [Manifest.permission](https://developer.android.com/reference/android/Manifest.permission) - Android Developers
5. [InputManager](https://developer.android.com/reference/android/hardware/input/InputManager) - Android Developers
6. [UiAutomation](https://developer.android.com/reference/android/app/UiAutomation) - Android Developers
7. [UiDevice](https://developer.android.com/reference/androidx/test/uiautomator/UiDevice) - Android Developers
8. [private/shell.te](https://android.googlesource.com/platform/system/sepolicy/+/refs/heads/main/private/shell.te) - Android Open Source Project
