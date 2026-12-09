# Kernel and system calls

What the kernel is, how user programs cross into it through system calls, and how Linux (and so Android) restricts that boundary.

Researched: 2026-12. Applies to: Linux 6.x and Android 14-16 kernels; XNU contrast from Apple's archived documentation.

## Kernel space and user space

The kernel is the privileged part of the operating system. It owns the hardware, memory mappings, scheduling and every shared resource. Ordinary programs run in user space and can reach those resources only by asking the kernel. The system call is "the fundamental interface between an application and the Linux kernel" [1].

**Unverified:** the hardware mechanism behind this split (x86 privilege rings 0 and 3, ARM exception levels EL0 and EL1) is standard architecture knowledge, but no primary architecture manual was read for this page. Neither is needed to use the rest of this wiki.

## How a system call works

- Programs rarely invoke a system call directly. They call a wrapper in the C library, which "copies arguments to the right registers", executes the kernel entry instruction, and turns a negative return into `errno` and a return value of -1 [1].
- `syscall(2)` can invoke a call that has no wrapper [1].
- Some hot calls avoid the kernel entry entirely. The kernel maps a small shared library, the vDSO, into every user-space process so that calls such as `gettimeofday(2)` run in user space and skip the context-switch cost [2].
- The kernel decides every request using the caller's credentials: user and group IDs plus capabilities. Linux splits root's powers into separate capabilities, with `CAP_SYS_ADMIN` as a broad catch-all [3][4]. See [processes-and-scheduling.md](processes-and-scheduling.md) for how credentials attach to processes.

## Restricting system calls with seccomp

Seccomp lets a process install a Berkeley Packet Filter (BPF) program that is run on each system call it makes. The filter can allow the call, fail it, or kill the process, and it reduces "attack surface" for the thread [5].

- Installing a filter needs `CAP_SYS_ADMIN`, or the thread must first set `no_new_privs` with `prctl(PR_SET_NO_NEW_PRIVS, 1)` [5].
- Children inherit the filters, and they survive `execve(2)` if that call is allowed [5].
- Android uses this. From Android 8.0 all apps run under a seccomp-bpf filter that limits which system calls they may make [6]. The mechanism is the same on every Android device, so an app cannot call arbitrary kernel entry points.

## Monolithic Linux, hybrid XNU

Linux is a monolithic kernel: drivers, filesystems and networking run inside the kernel. Android adds a Generic Kernel Image (GKI), a common kernel with vendor code split into loadable modules behind a stable module interface, to reduce fragmentation [7].

XNU, the kernel of macOS and iOS, is not a bare Mach microkernel. Apple documents its kernel environment as the Mach kernel plus BSD, the I/O Kit, file systems and networking, "often referred to collectively as the kernel" [8]. Calls therefore come through three programming interfaces rather than one. iOS is covered in [ios-architecture.md](ios-architecture.md).

## What this means for OpenUse

- Everything OpenUse does (reading the screen, injecting input, listing processes) ends as a kernel decision made from the caller's credentials. App-level code runs as an unprivileged app user and gets only what the kernel and SELinux permit [3][6].
- The seccomp filter [6] means that some raw system calls are unavailable to the APK even if the code tries them. Plan on Android framework APIs, not raw kernel interfaces.
- Shell-level access through ADB or Shizuku (see [adb-and-shizuku.md](adb-and-shizuku.md)) runs under a different, more privileged identity than the app, which is why it can do things the APK cannot. The kernel boundary is the same; only the credentials differ.
- Kernel behavior depends on the vendor's GKI build [7], so test on several devices rather than assuming one kernel version.

## Sources

1. [syscalls(2) - Linux manual page](https://man7.org/linux/man-pages/man2/syscalls.2.html) - man7.org (Linux man-pages project)
2. [vdso(7) - Linux manual page](https://man7.org/linux/man-pages/man7/vdso.7.html) - man7.org (Linux man-pages project)
3. [credentials(7) - Linux manual page](https://man7.org/linux/man-pages/man7/credentials.7.html) - man7.org (Linux man-pages project)
4. [capabilities(7) - Linux manual page](https://man7.org/linux/man-pages/man7/capabilities.7.html) - man7.org (Linux man-pages project)
5. [seccomp(2) - Linux manual page](https://man7.org/linux/man-pages/man2/seccomp.2.html) - man7.org (Linux man-pages project)
6. [Application sandbox](https://source.android.com/docs/security/app-sandbox) - Android Open Source Project
7. [Generic Kernel Image (GKI) project](https://source.android.com/docs/core/architecture/kernel/generic-kernel-image) - Android Open Source Project
8. [Kernel Architecture Overview](https://developer.apple.com/library/archive/documentation/Darwin/Conceptual/KernelProgramming/Architecture/Architecture.html) - Apple Developer Documentation Archive
