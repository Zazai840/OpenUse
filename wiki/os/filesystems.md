# Filesystems, permissions and mount namespaces

How the Linux virtual filesystem layer works, how file permissions are decided, how mount namespaces give processes different views, and how Android uses all three for app data and shared storage.

Researched: 2026-12. Applies to: Linux 6.x and Android 14-16 (storage model changes noted by version).

## The virtual filesystem layer

The Virtual File System (VFS) is the kernel layer that provides the filesystem interface to user space, and lets different filesystem implementations coexist [1]. System calls such as `open(2)`, `stat(2)` and `chmod(2)` enter the VFS, which resolves the path through the dentry cache (a fast in-RAM lookup that is never saved to disk) and then loads the inode [1]. Because of this layer, disk filesystems, in-memory filesystems such as tmpfs [2] and pseudo-filesystems whose inodes live only in memory [1] all use the same calls.

An inode holds a file's metadata: type and mode, owner and group, link count, size and timestamps. Inode numbers are unique only within one filesystem, which is why hard links cannot cross filesystems [3].

## Permissions

- Every file carries an owner, a group and mode bits for read, write and execute for owner, group and others. Special bits include set-user-ID (`S_ISUID`) and the sticky bit on directories [3].
- Resolving a path needs search (execute) permission on each directory along it [4].
- The kernel checks these bits against the process's effective user and group IDs, and capabilities can override them [5][6]. This is discretionary access control (DAC): the owner chooses.
- SELinux adds mandatory access control on top. A rule such as `allow untrusted_app app_data_file:file { read write }` is evaluated in addition to the mode bits [7]. Policy details are in [android-permissions-and-selinux.md](android-permissions-and-selinux.md).

## Mount namespaces

A mount namespace gives a process its own list of mount points. A namespace made with `clone(2)` or `unshare(2)` using `CLONE_NEWNS` starts as a copy of the creator's list, and later `mount` or `umount` calls do not affect the other namespace by default [8]. Shared subtrees (`MS_SHARED`, `MS_PRIVATE`, `MS_SLAVE`) can propagate mounts between namespaces in a controlled way [8]. Mount namespaces are one of several namespace types [9].

## Android's use of filesystems

- **Private app data.** Each app has its own user ID, and from targetSdkVersion 24 the default permissions on an app's data directory are 700 instead of 751 [10]. From Android 9, apps with targetSdkVersion 28 or higher also run in per-app SELinux sandboxes [10]. See [android-sandbox-and-processes.md](android-sandbox-and-processes.md).
- **Encryption.** With file-based encryption each user has Credential Encrypted (CE) storage, available only after the user unlocks the device, and Device Encrypted (DE) storage, available earlier during Direct Boot [11]. Data in CE storage is unreadable before the first unlock.
- **Shared ("external") storage.** Android 4.4 began synthesizing owners, groups and modes on shared storage from the directory layout, implemented by wrapping the raw storage in a FUSE daemon, so apps can manage their own package directories without broad permissions [12]. From Android 10 apps have a limited raw view of shared storage; they keep raw access to package-specific paths such as `Context.getExternalFilesDir()` [10][13].
- **Per-app mount namespaces.** At Zygote fork time Android creates a mount namespace for each app and bind mounts the appropriate storage view into it. When runtime permissions are granted later, the volume daemon enters the app's namespace and mounts the upgraded view; a permission downgrade kills the app [12].

## What this means for OpenUse

- The APK cannot read another app's private data. DAC, SELinux and the app's own mount view all block it [10][12]. The agent should use accessibility, notifications and framework APIs instead (see [android-accessibility.md](android-accessibility.md)).
- Files the agent writes to its own storage are safe from other apps but locked until first unlock if kept in CE storage [11]. Anything needed at boot must use DE storage.
- Shared storage access is limited by the storage model of the Android version [10][13]. File tasks (photos, downloads) should go through the framework's media and document APIs.
- A shell-level helper started over ADB has a different identity and, **Unverified** here, a different SELinux domain and mount view than the app. Check what it can see on each target device (see [adb-and-shizuku.md](adb-and-shizuku.md)).
- Do not assume `/data` paths are visible across users or profiles; storage is per user [11].

## Sources

1. [Overview of the Linux Virtual File System](https://docs.kernel.org/filesystems/vfs.html) - The Linux Kernel documentation (kernel.org)
2. [shm_overview(7) - Linux manual page](https://man7.org/linux/man-pages/man7/shm_overview.7.html) - man7.org (Linux man-pages project)
3. [inode(7) - Linux manual page](https://man7.org/linux/man-pages/man7/inode.7.html) - man7.org (Linux man-pages project)
4. [path_resolution(7) - Linux manual page](https://man7.org/linux/man-pages/man7/path_resolution.7.html) - man7.org (Linux man-pages project)
5. [credentials(7) - Linux manual page](https://man7.org/linux/man-pages/man7/credentials.7.html) - man7.org (Linux man-pages project)
6. [capabilities(7) - Linux manual page](https://man7.org/linux/man-pages/man7/capabilities.7.html) - man7.org (Linux man-pages project)
7. [Security-Enhanced Linux in Android](https://source.android.com/docs/security/features/selinux/concepts) - Android Open Source Project
8. [mount_namespaces(7) - Linux manual page](https://man7.org/linux/man-pages/man7/mount_namespaces.7.html) - man7.org (Linux man-pages project)
9. [namespaces(7) - Linux manual page](https://man7.org/linux/man-pages/man7/namespaces.7.html) - man7.org (Linux man-pages project)
10. [Application sandbox](https://source.android.com/docs/security/app-sandbox) - Android Open Source Project
11. [File-based encryption](https://source.android.com/docs/security/features/encryption/file-based) - Android Open Source Project
12. [Storage](https://source.android.com/docs/core/storage) - Android Open Source Project
13. [Data and file storage overview](https://developer.android.com/training/data-storage) - Android Developers
