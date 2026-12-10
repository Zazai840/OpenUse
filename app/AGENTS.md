# app/: the OpenUse Android app

The agent app that runs on the phone: a Kotlin Android app (min SDK 33), installed over ADB rather than from the Play Store (see `README.md`). Build it from the repository root with the Gradle wrapper, for example `./gradlew :app:assembleDebug`.

## Rules here

- Stock Android only: no root, no custom ROM. Shell-level actions go through Shizuku, screen reading and input through the accessibility service, notifications through the notification listener. How each works: `wiki/index.md`, then the pages it points to in `wiki/os/`.
- Ask for a permission or grant only when a feature needs it now. Adding one, or changing what an agent may do on the phone, is Careful (root `AGENTS.md`).
- Prove changes on the Android emulator, not a real phone: screenshots and the doctor report's output, before and after.
- Never commit build output, `local.properties` or signing keys. Release signing is Careful.
- Every MCP tool goes through `Gate.decide` before it touches the phone, and every call is logged. Ask verdicts park in the inbox (`Inbox.kt`); never add a path that blocks a call on the owner. A new tool must be added to the gate's tool sets, with a test in `GateTest`; unit tests run with `./gradlew :app:testDebugUnitTest`.
- Tasks stated on the phone (`TaskRunner.kt`, `Summon.kt`) go to the Mac relay (`relay/AGENTS.md`); the app holds no model and no API key. Claude acts only through the MCP tools, so it never bypasses the gate. The relay token never goes in a log.
- `MainActivity.kt` is the home screen (home role, `setup.sh`). Keep it in this package: the gate refuses agents any action in `dev.openuse.agent`, which is what stops an agent approving its own items. Swipe right approves; swipe left must always ask before denying.
- A parked item may carry a `StoredAction` that the phone runs on Approve or Edit (`Inbox.runStored`), at most once and only the text the owner read; a new action type must keep that and show the owner the exact text. Replies use the notification's reply box (`Replies.kt`), never the chat app's screen.
- Sweeps (`Sweeps.kt`) go through `TaskRunner` like any task, so the gate applies; the listener stores counts and ids only, never message text.
- Calendar and clock tools (`Planner.kt`) go through `Gate.decide` like every tool. Add and move without guests, and the clock tools, run then show with a phone-run Undo (`Item.undo`); delete and any guests park with a `PlanAction` the phone runs on Approve, which re-reads the event first and refuses if it changed. A timer has no Undo, so the inbox hides the button. Never let an agent change a repeating or all-day event.
- Email (`Email.kt`): a mail-app send parks with `Item.rerun`, a relay task that Approve starts (never before the item is APPROVED, so the repeated tap finds its ticket); Undo on a mail change starts one too. The mail app must be on `allowedApps` for archive and label to run unasked.
