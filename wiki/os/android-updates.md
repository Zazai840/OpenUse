# Android updates: A/B, Virtual A/B, Mainline and GKI

How Android delivers updates (A/B and Virtual A/B seamless updates, Project Mainline modules in APEX and APK form, and Generic Kernel Image kernels) and what that means for software that must keep working across updates.

Researched: 2026-12. Applies to: Android 10-16 (Virtual A/B is the main mechanism; Mainline from Android 10; GKI from Android 12 on kernels 5.10 and later).

## A/B seamless updates

A/B updates keep a workable system on disk during an over-the-air (OTA) update. The update is applied to the unused partition set while the device runs, and the only downtime is the reboot into it [1]. If the new slot fails to boot, the device falls back to the old one [1]. The client calls `update_engine` with an HTTPS package URL; `update_engine` writes raw blocks to the unused slot as it streams the package, and tells the bootloader to boot it next [1]. Rollback protection ties in here: the stored rollback index is raised only once the slot is marked successful; see [boot and Verified Boot](android-boot-and-verified-boot.md) [2].

## Virtual A/B

Virtual A/B is Android's main update mechanism. It replaced legacy A/B in Android 10 and is a Google Mobile Services requirement for devices launching with Android 11 and later [3]. Dynamic partitions have no second slot. The delta is written to a snapshot and merged into the base partition after a successful boot [3]. Only partitions used by the bootloader are duplicated [3]. Android 12 added compressed snapshots using a userspace daemon (`snapuserd`) and `dm-user`; a full OTA snapshot is about 45% smaller with compression and an incremental one about 55% [3]. Failed boots roll back automatically [3]. Each dynamic partition is a stack: the `super` partition, a dm-linear device, and a dm-verity device on top, from which `/system` is mounted [3].

## Project Mainline

Mainline (Android 10 and later) modularizes some system components so they update outside the normal Android release, through Google Play system updates or a partner OTA [4]. Modules are either APEX files or APKs [4]. APEX, a zip-based container introduced in Android 10, exists because APK-based modules cannot be used early in boot: the package manager only starts late [5]. Module updates add no new APIs, use only SDK, System APIs and stable C or AIDL interfaces tested by the Compatibility Test Suite, and install and roll back atomically [4]. Android 11 and lower are no longer supported for Mainline as of Q4 2025 [4]. The module list includes `adbd` (`com.android.adbd`, APEX, Android 11) and ART (`com.android.art`, APEX, Android 12) [4]. So the ADB daemon and the runtime can change on a device without a full OS update; see [ADB and Shizuku](adb-and-shizuku.md).

## Generic Kernel Image (GKI)

Before GKI, vendor kernels diverged heavily, with as much as 50% out-of-tree code, which made security backports expensive [6]. GKI unifies the core kernel, moves SoC and board code into loadable vendor modules, and exposes a stable Kernel Module Interface (KMI) within an LTS release so kernel and modules update independently [6]. Devices shipping with kernel 5.10 or higher on Android 12 or later must ship the GKI kernel [6]. Release branches are named by Android release and kernel version, for example `android16-6.12` and `android15-6.6` [7]. Kernel fundamentals are in [kernel and syscalls](kernel-and-syscalls.md).

## What this means for OpenUse

- A system update can change anything OpenUse depends on that is not a stable public API: accessibility behavior, hidden APIs, shell command output, `adbd`. Prefer SDK and documented interfaces, and test on each new Android release, because Mainline and OS updates can arrive without an OpenUse release [4].
- Mainline modules only use stable interfaces, which is a design-level reason for OpenUse to stay on SDK and System-API-level behavior [4]. OpenUse's own APK has no such guarantee and must be built against current SDK levels.
- Reboots happen at each update (one activation reboot for A/B and Virtual A/B) [1][3]. **Unverified:** that the accessibility service, notification listener and Shizuku binding survive or auto-recover after an OTA; Shizuku's setup guide says its startup steps must be repeated after each reboot [8]; see [ADB and Shizuku](adb-and-shizuku.md). OpenUse should detect and report a stopped bridge, then ask the human to restore it.
- Update rollbacks are automatic when a new build fails to boot, so OpenUse must treat the OS version as something that can go backwards once, in the failed-boot case, and forwards otherwise [1][3].
- GKI means the kernel an agent runs on is likely a shared LTS image, so kernel-level behavior varies less across vendors from Android 12 on kernel 5.10 or higher, but not across Android releases [6].

## Sources

1. [A/B (seamless) system updates](https://source.android.com/docs/core/ota/ab) - Android Open Source Project
2. [Boot flow](https://source.android.com/docs/security/features/verifiedboot/boot-flow) - Android Open Source Project
3. [Virtual A/B overview](https://source.android.com/docs/core/ota/virtual_ab) - Android Open Source Project
4. [Mainline](https://source.android.com/docs/core/ota/modular-system) - Android Open Source Project
5. [APEX file format](https://source.android.com/docs/core/ota/apex) - Android Open Source Project
6. [Generic Kernel Image (GKI) project](https://source.android.com/docs/core/architecture/kernel/generic-kernel-image) - Android Open Source Project
7. [GKI release builds](https://source.android.com/docs/core/architecture/kernel/gki-release-builds) - Android Open Source Project
8. [Shizuku user manual: setup](https://shizuku.rikka.app/guide/setup/) - Shizuku project (RikkaApps)
