# Android architecture

This page describes Android's layers from the Linux kernel to apps and shows where an agent app fits.

Researched: 2026-12. Applies to: Android 14-16 (AOSP architecture documentation).

## Layers

Android's open-source documentation describes the stack as these layers, top to bottom [1]:

- **Apps**: third-party apps use only the public Android API. Privileged apps also use the System API (`@SystemApi`) and must be preinstalled. Device-manufacturer apps may call unstable framework internals, so they ship in the system image [1].
- **Android framework**: Java classes and precompiled code. Framework code runs inside each app's process. Parts of it are public API, parts are for OEMs only [1].
- **System services**: focused components such as `system_server`, SurfaceFlinger and the media service. Framework API calls reach hardware by talking to these services [1].
- **Android runtime (ART)**: translates app bytecode into processor-specific instructions [1].
- **HAL**: a standard interface that hardware vendors implement, so higher layers do not depend on driver details [1][2].
- **Native daemons and libraries**: `init`, `healthd`, `logd`, `storaged`, and libraries such as `libc`, `liblog`, `libbinder` and `libselinux`. They talk to the kernel directly, not through a HAL [1].
- **Kernel**: split, where possible, into hardware-agnostic and vendor-specific modules [1].

## HALs: HIDL and AIDL

Since Android 8 every HAL has a standard interface, and HALs written for Android 8 and later are "binderized": they run in a separate process from their client and register with a service manager [2]. HIDL is deprecated as of Android 13. New HALs use AIDL, though existing HIDL HALs remain supported [2]. AIDL for HALs arrived in Android 11 and must use a stable AIDL interface between `system` and `vendor` images [3]. The IPC mechanism underneath is Binder: [Binder, AIDL and intents](android-binder-and-intents.md).

## Kernel and GKI

Before the Generic Kernel Image (GKI) project, device kernels were customised by SoC vendors and OEMs, and as much as 50% of kernel code could be out-of-tree [4]. GKI unifies the core kernel, moves SoC and board support into loadable vendor modules, and exposes a stable Kernel Module Interface (KMI) so kernel and modules can be updated independently [4]. Devices shipping kernel 5.10 or higher with Android 12 or later must ship the GKI kernel [4]. For what the kernel itself does, see [Kernel and syscalls](kernel-and-syscalls.md).

## Compatibility and updates

AOSP-compatible devices meet the Compatibility Definition Document. Android-compatible devices additionally meet the Vendor Software Requirements and pass VTS and CTS [1]. From 2026 Google publishes AOSP source in Q2 and Q4 [1]. Treble-style separation means a newer platform can run on an older vendor image, but not the reverse [5].

## Where the process model begins

The `init` daemon starts the Zygote, the parent of all system and app processes of the same ABI [6]. Details: [Android sandbox and processes](android-sandbox-and-processes.md).

## What this means for OpenUse

- An APK installed over ADB is a plain third-party app: it sees only the public Android API, not the System API or framework internals [1].
- Apps cannot reach HALs or system services directly. They go through framework APIs that call into `system_server` over Binder [1][2].
- The privileged tier (System API, preinstalled apps) is unreachable without a custom ROM, so OpenUse should plan on public APIs plus whatever the ADB shell can do ([ADB and Shizuku](adb-and-shizuku.md)).
- Behaviour varies by vendor image and kernel. GKI narrows kernel variation but not framework changes by OEMs, so test on several devices.

## Sources

1. [Architecture overview](https://source.android.com/docs/core/architecture) - Android Open Source Project
2. [Hardware abstraction layer (HAL) overview](https://source.android.com/docs/core/architecture/hal) - Android Open Source Project
3. [AIDL for HALs](https://source.android.com/docs/core/architecture/aidl/aidl-hals) - Android Open Source Project
4. [Generic Kernel Image (GKI) project](https://source.android.com/docs/core/architecture/kernel/generic-kernel-image) - Android Open Source Project
5. [Security-Enhanced Linux in Android](https://source.android.com/docs/security/features/selinux) - Android Open Source Project
6. [Zygote](https://source.android.com/docs/core/runtime/zygote) - Android Open Source Project
