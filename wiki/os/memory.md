# Memory

This page explains how Linux uses virtual memory, paging, and `mmap`, how systems respond to memory pressure, and how Android chooses processes to kill.

Researched: 2026-12. Applies to: Linux 6.x and Android 14-16.

## Virtual memory and paging

Every memory access uses a virtual address. The CPU translates it to a physical address through hierarchical page tables, one set per process, so processes cannot see each other's memory [1]. Physical memory is split into page frames (pages). The page size depends on the architecture [1]. Virtual memory also allows "demand paging": only needed data is kept in physical memory [1]. Memory is protected and shared by mapping the same physical page into several address spaces [1].

After `fork(2)`, parent and child share pages copy-on-write, so memory is duplicated only when one writes [2]. Android relies on this: every app process is forked from the Zygote process, so most framework code and resources stay shared across apps [3].

## mmap

`mmap(2)` creates a mapping of a file or anonymous memory in the caller's address space, with protections (`PROT_READ`, `PROT_WRITE`, `PROT_EXEC`, `PROT_NONE`) [4].

- `MAP_SHARED`: updates are visible to other processes mapping the region and, for files, are written to the file [4].
- `MAP_PRIVATE`: a private copy-on-write mapping, so updates are not visible to others or written to the file [4].
- Anonymous mappings are not backed by a file. Combine with `MAP_PRIVATE` or `MAP_SHARED` as above [4].
- The file descriptor can be closed after `mmap` without invalidating the mapping [4].

`memfd_create(2)` makes an anonymous RAM-backed file that can be mapped and passed to another process. See [ipc.md](ipc.md) [5].

## Reclaim, swap and compression

**Unverified:** the split that file-backed pages can be dropped or written back while anonymous pages need swap is general knowledge not checked here against a primary page. When free memory runs low the kernel reclaims pages. The `vm.swappiness` knob sets the relative cost of swap versus file I/O, with 60 as default. For in-memory swap such as zram or zswap, values above 100 can make sense [6]. The zram driver creates RAM block devices whose pages are compressed in memory and can be used as swap [7]. Android documents that ART and Dalvik "use paging and memory-mapping", so memory an app modifies stays resident in RAM [3].

**Unverified:** whether a given Android device enables zram swap, and its size, varies by vendor. The pages read do not state a default.

### Overcommit

`vm.overcommit_memory` defaults to 0: the kernel rejects obvious overcommits but otherwise lets processes allocate more address space than physical memory. Value 1 always allows it and 2 refuses to overcommit [6]. An allocation can therefore succeed and the process be killed later when the memory is touched.

### Pressure stall information

PSI exposes how long tasks stall for memory, CPU or I/O in `/proc/pressure/memory` and related files, with "some" and "full" lines [8]. This is an early signal that the system is thrashing, before an allocation fails.

## Out-of-memory handling

On Linux, when memory is exhausted the kernel OOM killer picks a victim using a badness score from 0 (never kill) to 1000 (always kill), based on the task's memory and swap use. Userspace adjusts it with `/proc/pid/oom_score_adj`, from -1000 to +1000 [9]. Cgroup limits (`memory.max`) can trigger the same process inside a group [10]. See [processes-and-scheduling.md](processes-and-scheduling.md).

### Android's low-memory killer

Android does not wait for the kernel OOM killer. The userspace daemon `lmkd` (in Android 9 and higher it activates when no in-kernel LMK driver is detected) needs memory cgroups and uses PSI monitors by default, plus vmpressure events and swap use [11]. It kills based on the process's `oom_adj` score. The documented defaults: at medium pressure processes at 800 or above (cached or nonessential services) are eligible. At critical pressure any process is [11]. The score follows Android's importance ranking, where foreground processes are killed last and cached processes first [12]. See [processes-and-scheduling.md](processes-and-scheduling.md). Low-RAM and high-performance devices use different strategies via `ro.config.low_ram` [11].

## What this means for OpenUse

- The agent's APK and helper processes can be killed at any moment under pressure unless they rank high. Keep the process small and design for restart and state recovery [11][12].
- Screenshots and accessibility trees are large. Hold them as short-lived buffers, not caches. Memory pressure is a real failure mode on low-RAM phones [11].
- A process that allocated memory successfully can still die on first touch because of overcommit [6]. Do not treat a successful allocation as proof.
- Passing large frames between processes should use shared memory rather than copying through Binder (see [ipc.md](ipc.md) and [android-binder-and-intents.md](android-binder-and-intents.md)).
- A privileged shell helper (see [adb-and-shizuku.md](adb-and-shizuku.md)) is not exempt from `lmkd`. **Unverified:** how its `oom_adj` is set was not checked.

## Sources

1. [Concepts overview (Virtual Memory Primer)](https://docs.kernel.org/admin-guide/mm/concepts.html) - The Linux Kernel documentation (kernel.org)
2. [fork(2) - Linux manual page](https://man7.org/linux/man-pages/man2/fork.2.html) - man7.org (Linux man-pages project)
3. [Overview of memory management](https://developer.android.com/topic/performance/memory-overview) - Android Developers
4. [mmap(2) - Linux manual page](https://man7.org/linux/man-pages/man2/mmap.2.html) - man7.org (Linux man-pages project)
5. [memfd_create(2) - Linux manual page](https://man7.org/linux/man-pages/man2/memfd_create.2.html) - man7.org (Linux man-pages project)
6. [Documentation for /proc/sys/vm](https://docs.kernel.org/admin-guide/sysctl/vm.html) - The Linux Kernel documentation (kernel.org)
7. [zram: Compressed RAM-based block devices](https://docs.kernel.org/admin-guide/blockdev/zram.html) - The Linux Kernel documentation (kernel.org)
8. [PSI - Pressure Stall Information](https://docs.kernel.org/accounting/psi.html) - The Linux Kernel documentation (kernel.org)
9. [proc_pid_oom_score_adj(5) - Linux manual page](https://man7.org/linux/man-pages/man5/proc_pid_oom_score_adj.5.html) - man7.org (Linux man-pages project)
10. [Control Group v2](https://docs.kernel.org/admin-guide/cgroup-v2.html) - The Linux Kernel documentation (kernel.org)
11. [Low memory killer daemon](https://source.android.com/docs/core/perf/lmkd) - Android Open Source Project
12. [Processes and app lifecycle](https://developer.android.com/guide/topics/processes/process-lifecycle) - Android Developers
