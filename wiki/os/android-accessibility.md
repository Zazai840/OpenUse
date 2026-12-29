# Android accessibility service

This page explains what an `AccessibilityService` can read and do and how Android and Google Play restrict apps that are not accessibility tools.

Researched: 2026-12. Applies to: Android 13-17 (behavior differs by version where noted).

## What the service can do

- The user must turn the service on in device settings. It stops when the user turns it off or it calls `disableSelf()` [1].
- To read UI content, the service metadata must set `canRetrieveWindowContent` [3]. `getRootInActiveWindow()` then returns the root node of the active window, which may be null [1].
- `getWindows()` lists the windows a sighted user can interact with, but only if the service also sets `FLAG_RETRIEVE_INTERACTIVE_WINDOWS`. Otherwise it returns an empty list [1].
- A node (`AccessibilityNodeInfo`) is immutable after the service receives it [2]. Only an accessibility service can call `performAction()` [2]. `ACTION_CLICK` clicks a node. `ACTION_SET_TEXT` replaces its text and moves the cursor to the end. Null or empty text clears the field [2].
- `recycle()` is deprecated since API 33 and does nothing [2]. The service guide still tells developers to recycle nodes, so the two pages disagree [3].
- `performGlobalAction()` covers BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, POWER_DIALOG, LOCK_SCREEN, TAKE_SCREENSHOT, DISMISS_NOTIFICATION_SHADE and others. The page says the IDs do not tell whether an action is currently available. Use `getSystemActions()` [1].
- `dispatchGesture()` sends a gesture to the touch screen, cancels gestures in progress, and needs `canPerformGestures` [1][3]. **Unverified:** stroke and duration limits and the minimum API level. The reference page read did not state them.
- `takeScreenshot()` needs `canTakeScreenshot` in the metadata [1]. It reports distinct errors for "too little time since the last screenshot" and for "window contains secure content" (`FLAG_SECURE`) [1]. `takeScreenshotOfWindow()` captures one window [1]. See [screen capture](android-screen-capture.md).
- Apps can hide content from the tree: Android 15 added `setContentSensitivity` to hide parts of the UI from remote viewers during screen sharing [7]. **Unverified:** whether that also hides it from accessibility services. The page describes remote viewers only.

## Limits and policy

- The platform guide says to build an accessibility service only for a general-purpose assistive tool, not as a standard way to make an app accessible [3].
- Google Play policy restricts the API and the `isAccessibilityTool` flag. Only services designed to help people with disabilities may declare themselves accessibility tools [4].
- The policy prohibits using the API to "autonomously initiate, plan, and execute actions or decisions". Deterministic, rule-based automation that follows a static human-defined script is allowed. Verified accessibility tools are exempt from the prohibition, for their core purpose [4].
- The policy lists automation tools and assistants as examples that are not accessibility tools. Other apps need an in-app prominent disclosure and affirmative consent [4].
- Sideloaded apps: Android 13 added "restricted settings", which blocks the accessibility and notification listener toggles for apps not installed through a session-based package installer, until the user allows it in the app's info page [5][6]. **Unverified:** no developer.android.com or source.android.com page was found. The sources are press and security-vendor articles, and the exact conditions changed in later releases.
- Android 17 reportedly adds an Advanced Protection Mode restriction: apps not flagged `isAccessibilityTool` cannot be granted the service, and existing grants are revoked [8]. **Unverified:** only press coverage was found, and the sources disagree on which Android 17 build ships it. The reference page does list an `ADVANCED_PROTECTION_SERVICE` constant for `AdvancedProtectionManager`, without describing what it restricts [1].

## What this means for OpenUse

- The accessibility service is the main way to observe and act without root, but every capability needs an opt-in metadata flag and a user toggle. Setup cannot be fully scripted from ADB alone without extra privilege (see [ADB and Shizuku](adb-and-shizuku.md)).
- OpenUse is sideloaded and agentic, so Play policy rules out Play distribution for an autonomous agent [4]. Declaring `isAccessibilityTool` would be a false claim.
- Expect the restricted-settings prompt on install, and plan the install path (ADB or session installer) with it in mind [5].
- Advanced Protection Mode users may be unable to enable the service at all [8]. Detect this and report it rather than failing silently.
- Apps can mark windows secure or sensitive, so the tree and screenshots will have holes. Use [notifications](android-notifications.md) and [screen capture](android-screen-capture.md) as additional signals.
- Input via gestures and node actions is described in [input](android-input.md).

## Sources

1. [AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) - Android Developers
2. [AccessibilityNodeInfo](https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo) - Android Developers
3. [Create an accessibility service](https://developer.android.com/guide/topics/ui/accessibility/service) - Android Developers
4. [Use of the AccessibilityService API](https://support.google.com/googleplay/android-developer/answer/10964491) - Google Play Console Help
5. [Android 13 sideloading restrictions for accessibility APIs](https://www.esper.io/blog/android-13-sideloading-restriction-harder-malware-abuse-accessibility-apis) - Esper (secondary source)
6. [Restricted Settings in Android 13 and 14](https://kaspersky.com/blog/android-restricted-settings/49991) - Kaspersky (secondary source)
7. [Android 15 behavior changes: all apps](https://developer.android.com/about/versions/15/behavior-changes-all) - Android Developers
8. [Android 17 blocks non-accessibility apps from the Accessibility API](https://thehackernews.com/2026/03/android-17-blocks-non-accessibility.html) - The Hacker News (secondary source)
