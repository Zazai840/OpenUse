# app/: the OpenUse Android app

The agent app that runs on the phone: a Kotlin Android app (min SDK 33), installed over ADB rather than from the Play Store (see `README.md`). Build it from the repository root with the Gradle wrapper, for example `./gradlew :app:assembleDebug`.

## Rules here

- Stock Android only: no root, no custom ROM. Shell-level actions go through Shizuku, screen reading and input through the accessibility service, notifications through the notification listener. How each works: `wiki/index.md`, then the pages it points to in `wiki/os/`.
- Ask for a permission or grant only when a feature needs it now. Adding one, or changing what an agent may do on the phone, is Careful (root `AGENTS.md`).
- Prove changes on the Android emulator, not a real phone: screenshots and the doctor report's output, before and after.
- Never commit build output, `local.properties` or signing keys. Release signing is Careful.
