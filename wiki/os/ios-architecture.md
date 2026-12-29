# iOS architecture

This page describes how iOS uses XNU, `launchd`, and XPC and how app isolation, entitlements, code signing, the Secure Enclave, and secure boot protect the system.

Researched: 2026-12. Applies to: iOS 17-26 (device-security facts from Apple Platform Security guide pages dated 2021-2024).

## Kernel: XNU

- XNU is the Darwin kernel used by macOS and iOS. Apple describes it as a hybrid of the Mach kernel (from Carnegie Mellon University), FreeBSD components, and IOKit, a C++ driver API [1].
- The older Apple kernel guide splits the roles: Mach handles processor resources, scheduling, virtual memory and message-based IPC. The BSD layer provides the process model (process IDs, signals), file systems, networking, the UNIX security model and syscalls [2].
- The XNU tree has a `security` directory for Mandatory Access Control policy interfaces and implementation [1]. **Unverified:** that the app sandbox is enforced through this directory. Apple's pages do not say so. For generic kernel and syscall concepts see [kernel-and-syscalls.md](kernel-and-syscalls.md) and [ipc.md](ipc.md).
- **Unverified:** the Kernel Programming Guide is an archived document written for OS X, so details such as supported file systems are out of date for iOS. Only the Mach/BSD split is relied on here, and it matches the current XNU README [1].

## launchd and XPC

- launchd starts and manages background daemons and services in per-session contexts [3].
- XPC is a lightweight IPC mechanism. Helper processes called XPC services do work on behalf of an app. The `launchd` service manager launches them on demand, shuts them down when idle, and restarts them after a crash [4].
- Apple lists privilege isolation as a purpose of XPC: each service holds only the access its job needs [4].
- Compare with Android's [Binder](android-binder-and-intents.md) and process model in [android-sandbox-and-processes.md](android-sandbox-and-processes.md).

## App sandbox and containers

- All third-party apps are sandboxed. Each gets a home directory that is randomly assigned at install [5].
- An app's file view is its container directories: a bundle container for the app itself and a data container for app and user data (Documents, Library, tmp). Access outside them goes through system interfaces, which use helper processes [6].
- Most system files and resources run as the unprivileged user `mobile`, as do third-party apps. The whole OS partition is mounted read-only, and no remote login service ships [5].
- Executable memory is restricted: pages are non-executable by default (ARM Execute Never). A writable and executable page needs the Apple-only dynamic code-signing entitlement, and Safari's JavaScript JIT uses it [5].

## Entitlements

- An entitlement is a key-value pair embedded in an app's code signature that grants a capability or right [7].
- Entitlements are signed, so they cannot be changed after signing. System apps and daemons use them for privileged operations that would otherwise need root [5].
- Developers declare capabilities in Xcode, which merges them with account information into the final set applied at signing [7].

## Code signing

- iOS requires all executable code to be signed with an Apple-issued certificate. This blocks loading unsigned code and self-modifying code [8].
- Developers register with Apple and join the Apple Developer Program, which verifies their identity before issuing a certificate [8].
- At launch the system checks each linked dynamic library: it must be a system library or carry the same Team ID (10 characters) as the main executable [8].
- Enterprise in-house apps need a provisioning profile that permits them to run. Apps installed by device management are implicitly trusted. Otherwise users approve the profile in Settings [8].
- Installing development-signed software also needs Developer Mode, which asks the user to confirm and restarts the device [9].

## Secure boot chain and Secure Enclave

- At power-on the application processor runs the immutable Boot ROM, which holds the Apple root CA public key and verifies iBoot. iBoot then verifies the kernel. Each step checks that the next is signed by Apple. Devices with an A9 or earlier chip add a Low-Level Bootloader stage [10].
- A verification failure leads to DFU mode or Recovery mode, and the device must be restored over USB [10].
- The Secure Enclave is a separate subsystem on the SoC, designed to protect sensitive data even if the application processor kernel is compromised. It has its own Boot ROM, AES engine and protected memory, and runs an Apple-customized L4 microkernel [11].
- The Secure Enclave also performs its own secure boot of its software (sepOS), which Apple signs [10].
- Android's equivalent is covered in [android-boot-and-verified-boot.md](android-boot-and-verified-boot.md).

## What this means for OpenUse

- Every layer OpenUse uses on Android (a shell bridge, an accessibility service, a notification listener) has no counterpart on iOS: a third-party app is confined to its own container and acts outside it only through system-provided services [5][6].
- Privilege on iOS comes from signed entitlements granted by Apple, not from a user-installable shell. An app cannot grant itself an entitlement [5][7].
- Sideloaded or development-signed apps are gated by Developer Mode and Apple-issued certificates, so an install over a cable, as OpenUse does on Android, is not equivalent [8][9].
- Compare [android-permissions-and-selinux.md](android-permissions-and-selinux.md) for the Android permission model. See [ios-vs-android-for-agents.md](ios-vs-android-for-agents.md) for the agent-specific differences.

## Sources

1. [XNU README (apple-oss-distributions/xnu)](https://github.com/apple-oss-distributions/xnu/blob/main/README.md) - Apple
2. [Kernel Architecture Overview, Kernel Programming Guide (archive)](https://developer.apple.com/library/archive/documentation/Darwin/Conceptual/KernelProgramming/Architecture/Architecture.html) - Apple Developer
3. [About Daemons and Services, Daemons and Services Programming Guide (archive)](https://developer.apple.com/library/archive/documentation/MacOSX/Conceptual/BPSystemStartup/Chapters/Introduction.html) - Apple Developer
4. [XPC](https://developer.apple.com/documentation/xpc) - Apple Developer Documentation
5. [Security of runtime process in iOS, iPadOS, and visionOS](https://support.apple.com/guide/security/security-of-runtime-process-sec15bfe098e/web) - Apple Platform Security
6. [File System Basics, File System Programming Guide (archive)](https://developer.apple.com/library/archive/documentation/FileManagement/Conceptual/FileSystemProgrammingGuide/FileSystemOverview/FileSystemOverview.html) - Apple Developer
7. [Entitlements](https://developer.apple.com/documentation/bundleresources/entitlements) - Apple Developer Documentation
8. [App code signing process in iOS, iPadOS, tvOS, visionOS, and watchOS](https://support.apple.com/guide/security/app-code-signing-process-sec7c917bf14/web) - Apple Platform Security
9. [Enabling Developer Mode on a device](https://developer.apple.com/documentation/xcode/enabling-developer-mode-on-a-device) - Apple Developer Documentation
10. [Boot process for iPad and iPhone devices](https://support.apple.com/guide/security/boot-process-for-ipad-and-iphone-devices-secb3000f149/web) - Apple Platform Security
11. [The Secure Enclave](https://support.apple.com/guide/security/the-secure-enclave-sec59b0b31ff/web) - Apple Platform Security
