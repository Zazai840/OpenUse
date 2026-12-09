# Android boot and Verified Boot

How a stock Android device boots from the bootloader to init and zygote, and how Android Verified Boot 2.0 (vbmeta, dm-verity, rollback protection, locked and unlocked states) checks the code it runs.

Researched: 2026-12. Applies to: Android 10-16 (AVB since Android 8.0).

## Chain of trust

Verified Boot builds a chain of trust from a hardware-protected root of trust through the bootloader to the boot partition and the other verified partitions (system, vendor, optionally oem). Each stage verifies the next before handing over execution [1]. Android 8.0 and later ship a reference implementation, Android Verified Boot (AVB, "Verified Boot 2.0"), which works with Project Treble and adds a standard partition footer format and rollback protection [1][7].

Small partitions such as `boot` and `dtbo` are read once, so the bootloader hashes the whole content and compares it to the expected hash. Large partitions use a hash tree checked block by block at run time by the kernel's dm-verity driver [3]. The expected hashes are signed, directly or indirectly, by the root of trust [3].

## vbmeta

The central AVB structure is the VBMeta struct. It holds hash descriptors (for example for `boot`), hashtree descriptors (root hash, salt and offset for a filesystem such as `system`), and chained partition descriptors that delegate signing authority for a partition to another key [4]. A chained partition carries its own VBMeta struct, found through a footer, so it can be updated without rewriting the `vbmeta` partition [4]. A VBMeta digest over all structs is passed to Android as `androidboot.vbmeta.digest` [4].

## dm-verity

dm-verity stores a SHA-256 hash per block (typically 4 KiB) in a tree, so only the root hash has to be trusted [5]. It protects the filesystem after the kernel is running, so the kernel itself must already be verified by the earlier boot stages [5]. Mount-time and run-time errors differ: a failure at boot stops the boot; a run-time failure in `restart` mode reboots the device, after which the bootloader switches dm-verity to `eio` mode, where reads return I/O errors instead, until a new update is installed [3].

## Rollback protection

Each VBMeta struct has a rollback index, and the device stores the last seen value in tamper-evident storage. The device rejects an image unless `rollback_index[n] >= stored_rollback_index[n]` for every n [4]. This stops an attacker who has a non-persistent kernel exploit from installing an older, vulnerable build [3]. On A/B devices the stored index is updated only after the slot is marked successful through the Boot Control HAL. After that the previous slot can no longer boot [2].

## Locked and unlocked states

- **Locked:** verification errors are fatal [4]. The bootloader reports `androidboot.verifiedbootstate=green`, or `yellow` when a user-set root of trust is used [2].
- **Unlocked:** verification errors are not fatal [4]. The state is `orange`, and an orange warning screen is shown on every boot [2].
- Changing state uses `fastboot flashing unlock` or `fastboot flashing lock`, each behind an on-device confirmation screen, and both delete personal data [2].
- A `red` screen means dm-verity corruption or no valid OS found [2].

The bootloader hands these values to Android through kernel command-line parameters, or bootconfig on Android 12 and later [2]. Key attestation reports the same state to remote parties; see [attestation and integrity](android-attestation-and-integrity.md).

## From bootloader to zygote

After the kernel, init runs in stages: first stage init mounts `/dev`, `/proc` and the early-mount partitions (those containing system code), then SELinux setup, then second stage init [6]. Second stage init runs boot triggers in a fixed order, including `early-fs` (starts vold), `post-fs-data` (mounts and configures `/data`, sets up encryption), `bpf-progs-loaded`, then `zygote-start`, `early-boot` and `boot` [6]. What zygote does next is covered in [processes and sandbox](android-sandbox-and-processes.md); kernel basics in [kernel and syscalls](kernel-and-syscalls.md).

## What this means for OpenUse

- OpenUse is installed over ADB on a device that keeps its bootloader locked: it needs no unlocked bootloader and no modified partitions, so it does not change the boot state (`green`) [2].
- Anything that requires an unlocked bootloader (custom ROM, root, patched boot image) would show the orange state at boot and in attestation [2][8]. This is outside OpenUse's design.
- dm-verity fails reads of any modified system block, so changing system files is not a route for OpenUse; use APIs, ADB and Shizuku instead [5].
- Rollback protection means a device cannot be moved back to an older Android build to regain an old behavior; plan for the current and later versions only [3][4].
- `/data` is mounted and configured before `zygote-start` [6]. **Unverified:** whether OpenUse's service restarts unattended after a reboot; this depends on user unlock and on how the ADB tunnel is re-established, which this page did not research.

## Sources

1. [Verified Boot](https://source.android.com/docs/security/features/verifiedboot) - Android Open Source Project
2. [Boot flow](https://source.android.com/docs/security/features/verifiedboot/boot-flow) - Android Open Source Project
3. [Use Verified Boot](https://source.android.com/docs/security/features/verifiedboot/verified-boot) - Android Open Source Project
4. [Android Verified Boot README (platform/external/avb)](https://android.googlesource.com/platform/external/avb/+/refs/heads/main/README.md) - Android Open Source Project
5. [Implement dm-verity](https://source.android.com/docs/security/features/verifiedboot/dm-verity) - Android Open Source Project
6. [Android Init Language README (platform/system/core/init)](https://android.googlesource.com/platform/system/core/+/refs/heads/main/init/README.md) - Android Open Source Project
7. [Android Verified Boot](https://source.android.com/docs/security/features/verifiedboot/avb) - Android Open Source Project
8. [Key and ID attestation](https://source.android.com/docs/security/features/keystore/attestation) - Android Open Source Project
