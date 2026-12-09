# Processes, threads and scheduling

How Linux represents processes and threads, which scheduling policies decide who gets the CPU, how cgroups limit groups of tasks, and how Android ranks processes.

Researched: 2026-12. Applies to: Linux 6.x (EEVDF from 6.6) and Android 14-16.

## Processes and threads

- A process has its own address space and credentials (user, group and capability sets) [1][2]. `fork(2)` creates a child using copy-on-write pages, so memory is not copied until one side writes [3].
- `clone(2)` creates a child, and its flags choose what it shares with the caller; with `CLONE_VM` the child shares the caller's address space, which is how threads are built [4]. Threads of one process therefore share memory, while separate processes do not (see [memory.md](memory.md)).
- Namespaces give a process its own view of a resource: mount points, process IDs, network and others, each created with a `CLONE_NEW*` flag [5]. Mount namespaces are covered in [filesystems.md](filesystems.md). Android's per-app isolation built on user IDs is in [android-sandbox-and-processes.md](android-sandbox-and-processes.md).
- `ptrace(2)` lets one process inspect and control another, and is gated by permission checks [6].

## Scheduling policies

Linux has normal policies and real-time policies. The normal ones (`SCHED_OTHER`, `SCHED_BATCH`, `SCHED_IDLE`) have no static priority and share time using the nice value; the real-time ones (`SCHED_FIFO`, `SCHED_RR`) use static priorities 1 to 99 and always preempt normal tasks [7].

- A `SCHED_FIFO` thread runs until it blocks, yields or is preempted by a higher-priority real-time thread [7]. A badly written one can starve everything below it.
- Nice values change how much CPU a normal task gets relative to others [7].

### CFS and EEVDF

The Completely Fair Scheduler (CFS) was the Linux normal-task scheduler before EEVDF [8][9]. The kernel began moving to EEVDF (Earliest Eligible Virtual Deadline First) in Linux 6.6 [9]. EEVDF tracks each task's "lag" (CPU time owed or overused), picks eligible tasks, and runs the one with the earliest virtual deadline. Tasks can request shorter time slices with `sched_setattr()`, which helps latency-sensitive work [9].

**Unverified:** which EEVDF or CFS version a given Android kernel runs is not stated in the Android documentation read. Android GKI kernels follow the common kernel branches, so it depends on the device's kernel version (see [kernel-and-syscalls.md](kernel-and-syscalls.md)).

## Control groups

Control groups (cgroups) organize tasks into a hierarchy and apply resource controllers to each group [10]. In cgroup v2:

- `cpu.weight` sets a group's relative CPU share [10].
- `memory.max` is a hard memory limit and `memory.high` is a throttle point [10]. `memory.oom.group` makes the OOM killer treat the group as one unit [10].
- `cgroup.freeze` stops all tasks in a group [10].
- Threaded cgroups allow threads of one process to be placed in different groups for the controllers that support it [10].
- Pressure Stall Information (PSI) reports how long tasks stall on CPU, memory or I/O, via files in `/proc/pressure/` [11].

Android's userspace low-memory killer depends on memory cgroups and PSI [12]; see [memory.md](memory.md).

## Android process importance

Android ranks every app process by what it hosts. From most to least important: foreground (a resumed activity, a running broadcast receiver, or a service executing a callback), visible (including foreground services), service, and cached processes that hold nothing the user needs [13]. Cached processes "can be killed by the system at any time", so apps should stop work when cached [13]. Component details are in [android-components.md](android-components.md).

## What this means for OpenUse

- The agent process is an ordinary app process. If it has no visible activity or foreground service, the system may rank it as cached and kill it [13]. A long-running agent needs a foreground service and a persistent notification (see [android-notifications.md](android-notifications.md)).
- **Unverified:** the importance rank of a process hosting a bound accessibility or notification-listener service was not found in the pages read. Test that the service survives memory pressure.
- Do not rely on real-time scheduling or priority tricks: app processes are unprivileged and Android governs their CPU groups.
- Work started from a shell (Shizuku, ADB) runs as a separate process with its own lifetime. See [adb-and-shizuku.md](adb-and-shizuku.md).

## Sources

1. [credentials(7) - Linux manual page](https://man7.org/linux/man-pages/man7/credentials.7.html) - man7.org (Linux man-pages project)
2. [capabilities(7) - Linux manual page](https://man7.org/linux/man-pages/man7/capabilities.7.html) - man7.org (Linux man-pages project)
3. [fork(2) - Linux manual page](https://man7.org/linux/man-pages/man2/fork.2.html) - man7.org (Linux man-pages project)
4. [clone(2) - Linux manual page](https://man7.org/linux/man-pages/man2/clone.2.html) - man7.org (Linux man-pages project)
5. [namespaces(7) - Linux manual page](https://man7.org/linux/man-pages/man7/namespaces.7.html) - man7.org (Linux man-pages project)
6. [ptrace(2) - Linux manual page](https://man7.org/linux/man-pages/man2/ptrace.2.html) - man7.org (Linux man-pages project)
7. [sched(7) - Linux manual page](https://man7.org/linux/man-pages/man7/sched.7.html) - man7.org (Linux man-pages project)
8. [CFS Scheduler](https://docs.kernel.org/scheduler/sched-design-CFS.html) - The Linux Kernel documentation (kernel.org)
9. [EEVDF Scheduler](https://docs.kernel.org/scheduler/sched-eevdf.html) - The Linux Kernel documentation (kernel.org)
10. [Control Group v2](https://docs.kernel.org/admin-guide/cgroup-v2.html) - The Linux Kernel documentation (kernel.org)
11. [PSI - Pressure Stall Information](https://docs.kernel.org/accounting/psi.html) - The Linux Kernel documentation (kernel.org)
12. [Low memory killer daemon](https://source.android.com/docs/core/perf/lmkd) - Android Open Source Project
13. [Processes and app lifecycle](https://developer.android.com/guide/topics/processes/process-lifecycle) - Android Developers
