# Android attestation and Play Integrity

How hardware-backed Keystore and key attestation prove device state to a remote party, what the Play Integrity API verdicts mean, and what ADB, developer options and accessibility services do or do not change for them.

Researched: 2026-12. Applies to: Android 8-16 (KeyMint attestation; Play Integrity verdict rules as documented for Android 13 and later).

## Hardware-backed Keystore

On a device with a Trusted Execution Environment, the KeyMint trusted app (usually in TrustZone) holds raw key material and enforces key access conditions. The keystore daemon only stores encrypted key blobs, and apps reach it through the AndroidKeyStore API over Binder [1]. See [Binder](android-binder-and-intents.md).

## Key attestation

Keystore alone could not tell a server whether a key really lived in hardware. Key attestation, added in Android 7.0, lets the device produce an X.509 certificate chain for an asymmetric key. Entry 0 certifies the key and carries an extension (OID 1.3.6.1.4.1.11129.2.1.17) describing the key, its usage constraints and the device state at generation time [2]. A server-provided challenge is included, so the server can tie the certificate to its own request [2]. ID attestation (Android 8.0) additionally proves hardware identifiers such as serial number or IMEI [2].

The extension's `RootOfTrust` holds `verifiedBootKey`, `deviceLocked`, `verifiedBootState` and `verifiedBootHash` (the VBMeta digest for AVB devices) [2]. The states are:

| State | Boot colour | Meaning |
|---|---|---|
| Verified | green | Full chain of trust to the manufacturer's embedded root of trust |
| SelfSigned | yellow | Same, but with a user-configured root of trust |
| Unverified | orange | Bootloader unlocked; `verifiedBootKey` is 32 zero bytes |
| Failed | red | Verification failed; no guarantees |

[2] The boot-side meaning is in [boot and Verified Boot](android-boot-and-verified-boot.md). The attestation extension also reports OS version and patch level [2].

Attestation keys are provisioned into the device. Since Android 12, Remote Key Provisioning gives devices short-lived per-app ECDSA P-256 attestation certificates instead of only factory-provisioned ones [2].

## Play Integrity API verdicts

The API returns a JSON verdict to the app's server [3]. Relevant fields:

- **`deviceIntegrity`**: `MEETS_DEVICE_INTEGRITY` means a genuine, certified device. On Android 13 and later there is hardware-backed proof that the bootloader is locked and the OS is a certified manufacturer image [3]. The field is empty on devices with signs of attack (such as API hooking) or compromise (such as being rooted), or on emulators that fail checks [3].
- **Optional labels:** `MEETS_BASIC_INTEGRITY` (bootloader may be unlocked; on Android 13+ requires only a Google-provided attestation root) and `MEETS_STRONG_INTEGRITY` (Android 13+ also needs security updates within the last year for all partitions). On Android 13+ these optional labels are returned only if the app is Play-licensed [3].
- **`appIntegrity`:** `PLAY_RECOGNIZED` only if the app and certificate match what Google Play distributes. `UNRECOGNIZED_VERSION` otherwise [3].
- **`accountDetails`:** `LICENSED` means the account got the app from Google Play. A sideloaded app is `UNLICENSED` [3].
- **`environmentDetails` (opt-in):** `appAccessRiskVerdict` lists other running apps that could capture the screen, display overlays or control the device, prefixed `KNOWN_` for Play-recognised or system apps and `UNKNOWN_` otherwise [3]. Verified accessibility services that passed Google's enhanced accessibility review (an app published on Play with `isAccessibilityTool` set in its manifest) are excluded from capturing, controlling and overlays results [3]. The overview names accessibility misuse as a target of this verdict [4].

## What ADB, developer options and accessibility change

- The documented verdict criteria are bootloader state, certified OS image, security patch level, Play licensing and app recognition [2][3]. Neither [3] nor [4] mentions developer options or USB debugging. **Unverified:** whether turning them on changes any verdict; Google does not document it, and this page did not test a device.
- The documented `deviceIntegrity` criteria do not mention accessibility services [3]. The `appAccessRiskVerdict` flags running apps with capture, control or overlay abilities, only for apps that opt in to it [3]. Only services that passed the enhanced review are excluded [3]. **Unverified:** that a service installed over ADB is reported as `UNKNOWN_CAPTURING`, `UNKNOWN_CONTROLLING` or `UNKNOWN_OVERLAYS`; the docs define the `UNKNOWN_` prefix for apps Google Play does not recognise, which an ADB-installed app is expected to be, but the page does not test this.
- A sideloaded OpenUse APK has no Play licence and is not Play-recognised, but the verdicts describe the app that requests the token, not other apps [3].

## What this means for OpenUse

- A locked, certified, unmodified device keeps returning `MEETS_DEVICE_INTEGRITY` for other apps, because OpenUse's design does not touch the bootloader or system image [3].
- Third-party apps that opt in to app access risk may see OpenUse's accessibility service as `UNKNOWN_*` and may refuse sensitive actions (banking, payments). This is a limit of the accessibility approach; see [accessibility](android-accessibility.md).
- Do not try to spoof, relay or hide attestation or integrity tokens. They are designed to be tied to hardware and to the requesting app [2][3].
- Integrity-gated apps are the ones an agent will have the most trouble acting inside; design for the agent to hand those steps to the human to approve.
- Attestation results are cached in provisioned certificates, so state read from them can lag a recent change [2].

## Sources

1. [Hardware-backed Keystore](https://source.android.com/docs/security/features/keystore) - Android Open Source Project
2. [Key and ID attestation](https://source.android.com/docs/security/features/keystore/attestation) - Android Open Source Project
3. [Integrity verdicts](https://developer.android.com/google/play/integrity/verdicts) - Android Developers (Google)
4. [Play Integrity API overview](https://developer.android.com/google/play/integrity/overview) - Android Developers (Google)
