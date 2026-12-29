# Inter-process communication

This page explains how Linux processes exchange data through pipes, Unix sockets, shared memory, and signals, and how Android Binder fits those mechanisms.

Researched: 2026-12. Applies to: Linux 6.x and Android 14-16.

## Why processes need IPC

Each process has its own address space, so one cannot read another's memory directly (see [memory.md](memory.md)). Exchanging data needs a kernel-mediated channel, or memory deliberately mapped into both processes.

## Pipes and FIFOs

A pipe is a unidirectional byte channel with a read end and a write end, created by `pipe(2)`, normally between related processes. A FIFO is a pipe with a name in the filesystem that any process permitted by file permissions can open [1]. A pipe has limited capacity (16 pages, 65,536 bytes with 4 KiB pages, by default). A writer blocks when it is full, and programs should not rely on a particular capacity [1]. Writes smaller than `PIPE_BUF` are atomic [1].

## Unix domain sockets

`AF_UNIX` sockets "communicate between processes on the same machine efficiently" [2]. They can be unnamed (from `socketpair(2)`), bound to a filesystem path, or in Linux's abstract namespace, which is independent of the filesystem [2]. Types include stream, datagram and sequenced-packet, the last two preserving message boundaries [2].

Two features matter for security:

- **File descriptor passing.** `SCM_RIGHTS` ancillary data sends open file descriptors to another process, which is how one process hands another a file, socket or shared-memory object [2].
- **Peer identity.** The receiver can learn the sender's process, user and group IDs through `SO_PEERCRED` and `SCM_CREDENTIALS`, verified by the kernel [2]. Filesystem-bound sockets are also subject to file permissions, but permissions have no meaning for abstract sockets [2].

## Shared memory

Shared memory removes the copy: the same physical pages are mapped into several processes with `mmap(2)` using `MAP_SHARED` [3]. On Linux, POSIX shared memory objects are created in a tmpfs, normally mounted at `/dev/shm` [4]. `memfd_create(2)` creates an anonymous RAM-backed file with no path, which can be mapped, and passed over a Unix socket with `SCM_RIGHTS`. Seals can be applied to stop further resizing or writing [5][2]. Shared memory carries no synchronization or messaging by itself. The processes need another channel to coordinate.

Android exposes this to apps as `SharedMemory`, "creation, mapping, and protection control over anonymous shared memory" [6].

## Signals

A signal is a small asynchronous notification sent to a process. Each signal has a disposition (terminate, ignore, core dump, stop, continue, or a handler) [7]. `SIGKILL` and `SIGSTOP` cannot be caught, blocked or ignored [7]. Signals carry almost no data and are poor for structured messages. A process cannot clean up after `SIGKILL`. `lmkd` kills processes to free memory [8] (see [memory.md](memory.md)), so do not rely on shutdown handlers. **Unverified:** the Android page read does not name the signal `lmkd` uses.

## Where Binder fits

Android's own services do not talk through pipes or signals. The framework and the hardware abstraction layers communicate with each other using Binder, a kernel driver reached through device nodes such as `/dev/binder`, and Android 8 changed the driver to keep Binder fast as its traffic grew [9]. AIDL is Android's interface language for IPC between components in different processes [10]. The mechanism, its security checks and Intents are explained in [android-binder-and-intents.md](android-binder-and-intents.md). This page does not repeat them.

**Unverified:** the design reasons for adding Binder instead of using Unix sockets (such as built-in caller identity, object references, and thread management) are commonly cited, but the Android documentation read here does not state them as rationale. See the Binder page for the sourced description.

## What this means for OpenUse

- The desktop-to-phone link is not a local IPC mechanism: it is an MCP server reached over an ADB tunnel (see [adb-and-shizuku.md](adb-and-shizuku.md)). Inside the phone, the APK and the system use Binder [9], and Unix sockets are available for helper processes [2].
- A Unix socket gives the receiver kernel-verified peer credentials [2], which a helper process can use to check which app is calling it. Use a filesystem-bound or Binder-based endpoint rather than a world-reachable one.
- Abstract-namespace sockets ignore file permissions [2], so any local process can try to connect. Authenticate such endpoints explicitly.
- For large payloads such as screenshots, share a mapped buffer and pass its descriptor, instead of copying bytes through a pipe or Binder transaction [3][5][6]. **Unverified:** Binder's per-transaction size limit was not checked in the pages read.
- Signals cannot carry commands. Use Binder or socket messages for control, and keep signals for lifecycle.

## Sources

1. [pipe(7) - Linux manual page](https://man7.org/linux/man-pages/man7/pipe.7.html) - man7.org (Linux man-pages project)
2. [unix(7) - Linux manual page](https://man7.org/linux/man-pages/man7/unix.7.html) - man7.org (Linux man-pages project)
3. [mmap(2) - Linux manual page](https://man7.org/linux/man-pages/man2/mmap.2.html) - man7.org (Linux man-pages project)
4. [shm_overview(7) - Linux manual page](https://man7.org/linux/man-pages/man7/shm_overview.7.html) - man7.org (Linux man-pages project)
5. [memfd_create(2) - Linux manual page](https://man7.org/linux/man-pages/man2/memfd_create.2.html) - man7.org (Linux man-pages project)
6. [SharedMemory](https://developer.android.com/reference/android/os/SharedMemory) - Android Developers
7. [signal(7) - Linux manual page](https://man7.org/linux/man-pages/man7/signal.7.html) - man7.org (Linux man-pages project)
8. [Low memory killer daemon](https://source.android.com/docs/core/perf/lmkd) - Android Open Source Project
9. [Binder IPC](https://source.android.com/docs/core/architecture/hidl/binder-ipc) - Android Open Source Project
10. [Android Interface Definition Language (AIDL)](https://developer.android.com/guide/components/aidl) - Android Developers
