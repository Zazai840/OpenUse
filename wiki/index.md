# OpenUse wiki

This wiki documents the platform research behind OpenUse. Open only the pages you need. Each link says what its page covers. Read the editing rules in [AGENTS.md](AGENTS.md).

## How operating systems work (`os/`)

### Foundations, with Linux as the example

- [Kernel and system calls](os/kernel-and-syscalls.md) - how Linux separates user space from the kernel and limits system calls.
- [Processes and scheduling](os/processes-and-scheduling.md) - Linux processes, threads, scheduling policies, and cgroups.
- [Memory](os/memory.md) - virtual memory, paging, memory mapping, and memory pressure.
- [Filesystems](os/filesystems.md) - the virtual filesystem, permissions, and mount namespaces.
- [IPC](os/ipc.md) - pipes, sockets, shared memory, and signals.

### Android platform

- [Architecture](os/android-architecture.md) - Android's layers and where an agent app runs.
- [Sandbox and processes](os/android-sandbox-and-processes.md) - Zygote, app UIDs, and process lifetime.
- [Permissions and SELinux](os/android-permissions-and-selinux.md) - runtime permissions, special access, app ops, and SELinux.
- [Binder and intents](os/android-binder-and-intents.md) - Binder calls, AIDL, intents, and pending intents.
- [Components](os/android-components.md) - activities, services, receivers, providers, and background limits.

### Android surfaces OpenUse uses

- [Accessibility](os/android-accessibility.md) - reading and acting on windows, plus platform and Play limits.
- [Input](os/android-input.md) - how Android routes touch events and how apps can inject them.
- [Screen capture](os/android-screen-capture.md) - screen capture methods and their consent rules.
- [Notifications](os/android-notifications.md) - notification listener access, actions, and redaction.
- [ADB and Shizuku](os/adb-and-shizuku.md) - shell access, wireless debugging, port forwarding, and Shizuku.

### Boot, integrity and updates

- [Boot and verified boot](os/android-boot-and-verified-boot.md) - the Android boot chain, AVB, and dm-verity.
- [Attestation and integrity](os/android-attestation-and-integrity.md) - key attestation and Play Integrity verdicts.
- [Updates](os/android-updates.md) - Android updates, Mainline modules, and GKI kernels.

### iOS

- [iOS architecture](os/ios-architecture.md) - XNU, app sandboxes, entitlements, signing, and secure boot.
- [iOS vs Android for agents](os/ios-vs-android-for-agents.md) - platform limits behind OpenUse's iPhone scope.
