# OpenUse wiki

Research OpenUse builds on. Open only the pages your task needs; each line says when to open it. Rules for editing are in [AGENTS.md](AGENTS.md).

## How operating systems work (`os/`)

### Foundations, with Linux as the example

- [Kernel and system calls](os/kernel-and-syscalls.md) - the user/kernel boundary and how Linux restricts it.
- [Processes and scheduling](os/processes-and-scheduling.md) - threads, scheduler policies, cgroups.
- [Memory](os/memory.md) - virtual memory, paging, mmap, memory pressure.
- [Filesystems](os/filesystems.md) - VFS, file permissions, mount namespaces.
- [IPC](os/ipc.md) - pipes, sockets, shared memory, signals.

### Android platform

- [Architecture](os/android-architecture.md) - the stack's layers and where an agent layer attaches.
- [Sandbox and processes](os/android-sandbox-and-processes.md) - zygote, per-app UIDs, which processes get killed.
- [Permissions and SELinux](os/android-permissions-and-selinux.md) - runtime, special access, app ops, SELinux.
- [Binder and intents](os/android-binder-and-intents.md) - cross-process calls, AIDL, intents, PendingIntent.
- [Components](os/android-components.md) - activities, services, receivers, providers, background limits.

### Android surfaces OpenUse uses

- [Accessibility](os/android-accessibility.md) - reading the window tree and acting on it; platform and Play limits.
- [Input](os/android-input.md) - how touches reach apps and how to inject them.
- [Screen capture](os/android-screen-capture.md) - routes to the screen's pixels and their consent rules.
- [Notifications](os/android-notifications.md) - what a notification listener reads and does; redaction.
- [ADB and Shizuku](os/adb-and-shizuku.md) - the shell UID, wireless debugging, forwarding, Shizuku.

### Boot, integrity and updates

- [Boot and verified boot](os/android-boot-and-verified-boot.md) - bootloader to zygote; AVB and dm-verity.
- [Attestation and integrity](os/android-attestation-and-integrity.md) - key attestation, Play Integrity verdicts.
- [Updates](os/android-updates.md) - A/B updates, Mainline modules, GKI kernels.

### iOS

- [iOS architecture](os/ios-architecture.md) - XNU, sandbox, entitlements, code signing, secure boot.
- [iOS vs Android for agents](os/ios-vs-android-for-agents.md) - why OpenUse scopes iPhone out.
