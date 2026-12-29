# iOS versus Android for an agent layer

This page explains how iOS and Android differ for phone-owner agents, including why OpenUse does not target iPhone.

Researched: 2026-12. Applies to: iOS 17-26 and Android 14-16; EU rules as published on Apple's developer site in 2026.

## Acting on other apps

- On iOS an app reaches data or features outside its container only through services the system provides [1]. For the container model see [ios-architecture.md](ios-architecture.md).
- The Android route OpenUse relies on is an accessibility service that reads other apps' screens and acts in them ([android-accessibility.md](android-accessibility.md), [android-input.md](android-input.md)).
- **Unverified:** that iOS has no public API letting a third-party app act in other apps' UI as an accessibility service. Apple's developer documentation was not found to state this either way. The finding rests on the containment rule above [1] and the absence of such an API in the pages reviewed.
- Notification access and screen capture follow the same pattern: see [android-notifications.md](android-notifications.md) and [android-screen-capture.md](android-screen-capture.md) for the Android side. **Unverified:** the iOS equivalents were not researched here.

## App Intents and Shortcuts

- App Intents lets an app declare its actions and data in a structured form. Siri, Spotlight, Shortcuts, widgets and Apple Intelligence can discover and run them [2].
- This is opt-in by each app developer. An agent can only call actions the app chose to expose, which parallels the AppFunctions question in the [OpenUse roadmap](../../docs/roadmap.md#open-questions).
- Users can build workflows in the Shortcuts app. Apple describes custom shortcuts as similar to scripts or programs. Shortcuts downloaded from the internet carry a warning that Apple has not reviewed them, and the system checks them against malware definitions at runtime [3].
- **Unverified:** whether any third-party app can start or drive Shortcuts without a user action. The security guide page does not say.

## UI test automation: XCUITest and WebDriverAgent

- WebDriverAgent is a WebDriver server for iOS that can launch and kill apps, tap and scroll. It works by linking `XCTest.framework` and calling Apple's API, and Appium's XCUITest driver uses it [4].
- Its documented workflow is to open the Xcode project and start the `WebDriverAgentRunner` test, so it is built and signed through Xcode [4]. Xcode runs on a Mac, which is why this path needs a developer Mac. **Unverified:** that no supported route exists without Xcode. The README says only that USB support for devices has no third-party tool dependency, and does not address building or signing [4].
- Running development-signed code on a device needs Developer Mode, switched on in Settings with a restart and passcode entry [5]. Code signing rules apply as in [ios-architecture.md](ios-architecture.md).
- The tool is designed for end-to-end testing and device automation by a person with a cable and a Mac, not for an on-device agent [4].

## MDM and supervision

- Device management uses the MDM protocol and configuration profiles. Administrators can configure devices, update software, monitor compliance, lock or erase devices and install apps [6].
- Supervision generally means the organization owns the device and gets more control over configuration and restrictions. It is automatic with Automated Device Enrollment on iPhone with iOS 13 or later. It can also be set up manually with Apple Configurator for Mac, which erases the device [7].
- So broader control on iOS needs an organization or a Mac, and it manages the device through Apple-defined payloads, not arbitrary control of other apps. **Unverified:** the list of supervised-only restrictions. Not read in full.
- On Android, equivalents are covered in [adb-and-shizuku.md](adb-and-shizuku.md).

## Sideloading in the EU

- In the EU, iOS 17.4 and later allow authorized alternative app marketplaces, and iOS 17.5 and later allow Web Distribution from a registered developer website [8][9].
- Both need Apple authorization and notarization of apps, which Apple describes as protecting platform integrity [8][9].
- **Unverified:** whether an EU-distributed app gains any extra capability, such as UI access to other apps. The pages describe distribution, not new permissions.
- This changes how an app is installed, not what it may do once installed.

## Why OpenUse scopes iPhone out

The [OpenUse roadmap](../../docs/roadmap.md#not-in-scope) lists iPhone as out of scope but does not give a project reason. The points below are this wiki's reading of the sources, not the project's statement.

## What this means for OpenUse

- The three Android pillars (shell bridge, accessibility service, notification listener) have no confirmed iOS counterpart. See the Unverified items above.
- App Intents is the sanctioned route on iOS and is the closest analogue to Android's structured app functions, but it only covers actions each app developer exposes [2].
- Testing-grade automation exists (WebDriverAgent) but needs a Mac with Xcode, a signed build and Developer Mode, and is not an on-device agent [4][5].
- MDM and supervision need an organization or an erase-and-reconfigure through a Mac, which does not fit a consumer installing over a cable [6][7].
- EU sideloading widens distribution only. Do not assume it widens capability [8][9].
- Keeping iPhone out of scope is consistent with the sources reviewed. Revisit it if Apple documents a cross-app automation API.

## Sources

1. [Security of runtime process in iOS, iPadOS, and visionOS](https://support.apple.com/guide/security/security-of-runtime-process-sec15bfe098e/web) - Apple Platform Security
2. [App Intents](https://developer.apple.com/documentation/appintents) - Apple Developer Documentation
3. [Secure features in the Shortcuts app](https://support.apple.com/guide/security/secure-features-in-the-shortcuts-app-secec043bdae/web) - Apple Platform Security
4. [WebDriverAgent README](https://github.com/appium/WebDriverAgent/blob/master/README.md) - Appium project
5. [Enabling Developer Mode on a device](https://developer.apple.com/documentation/xcode/enabling-developer-mode-on-a-device) - Apple Developer Documentation
6. [Device Management](https://developer.apple.com/documentation/devicemanagement) - Apple Developer Documentation
7. [About Apple device supervision](https://support.apple.com/guide/deployment/about-device-supervision-dep1d89f0bff/web) - Apple Platform Deployment
8. [Operating an alternative app marketplace in the EU](https://developer.apple.com/support/alternative-app-marketplace-in-the-eu/) - Apple Developer
9. [Web Distribution in the EU](https://developer.apple.com/support/web-distribution-eu/) - Apple Developer
