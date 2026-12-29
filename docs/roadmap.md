# Roadmap

Planned scope and platform constraints for OpenUse.

## Where this is going

Builds 1 through 9 are implemented. This page describes the longer-term goal and work that remains planned.

The long-term goal is to let owners approve work that agents prepare on their phones. OpenUse aims to support non-entertainment phone use. Agents should handle routine work in the background and bring the owner only decisions that need their input.

### Three lanes

Every agent action goes through the Build 2 gate and lands in one of three lanes, by kind of action:

| Lane | What goes in it | What the owner sees |
|---|---|---|
| Just do | Looking, reading, sorting, drafting | Logged only |
| Do, then show | Reversible things: calendar moves, alarms, filing | Shown in the next batch, with Undo |
| Ask first | Paying, sending, deleting, calling, logging in | Parked until the owner approves, edits or denies |

Owners can set narrow standing rules. A rule can name a contact or set a payment cap. A matching send or payment can then run without asking. Calls, deletes, and log-ins always ask.

### Approval inbox and batching

Actions that need approval wait in the OpenUse inbox with a preview. By default, the app groups them into two daily batches at 08:00 and 18:00. Owners can change the times. Urgent items can notify the owner sooner when they are close to expiring. The inbox appears at the top of the home screen. The intent bar sits below it, and a swipe opens the app list. The target is about four owner interactions each day. This is a design goal, not a measured result.

For bank apps, the agent prepares the payment (the bill, amount and payee) and the owner pays in the bank's own app. Some banks restrict their apps when an accessibility service is on ([FAB](https://www.bankfab.com/en-ae/personal/help-and-support/fraud-and-security/android-unsafe-apps)), so OpenUse plans to stay out of banking apps.

### Use map

The table lists twelve areas of non-entertainment phone use and the current platform limits. "Ready" means stock Android provides a route. It does not mean OpenUse supports the area.

| Area | Status | Blocker today |
|---|---|---|
| Messages and calls | Ready | App terms on automation. Calls need approval |
| Email | Ready | Screen driving is fragile. No mail API in the first packs |
| Calendar and alarms | Ready | None known. Uses Android's own APIs |
| Travel and maps | Ready | Some ride and booking apps may refuse automation |
| Photos and files | Ready | None known |
| Admin and alerts | Ready | Android 15 hides sign-in codes from notification listeners like ours ([Android Authority](https://www.androidauthority.com/android-15-sensitive-notifications-3416414)). Codes stay the owner's |
| Shopping and delivery | Limits | Log-ins and bot checks |
| Health | Limits | NHS login two-factor. Health data privacy with a cloud model |
| Documents and forms | Limits | Identity checks, selfies and captchas |
| Home | Limits | Vendor apps vary |
| Work apps | Limits | Employer device policy and work profiles |
| Money and bank apps | Blocked | Banks restrict apps when an accessibility service is on |

Usage figures behind the choice of areas: WhatsApp reaches 92% of UK smartphone users monthly, Google Maps 77%, and Amazon about 90% ([Ofcom, Online Nation 2025](https://www.ofcom.org.uk/media-use-and-attitudes/online-habits/from-apps-to-ai-search-how-the-uk-goes-online-in-2025)). 75% of UK adults use mobile banking ([UK Finance](https://www.ukfinance.org.uk/news-and-insight/press-release/digital-payments-continue-grow-mobile-wallets-become-more-popular)). App spending now exceeds game spending ([Sensor Tower via TechCrunch](https://techcrunch.com/2026/01/21/consumers-spent-more-on-mobile-apps-than-games-in-2025-driven-by-ai-app-adoption)). Older US figures put health information at 62% and banking at 57% of smartphone owners ([Pew, 2015](https://www.pewresearch.org/internet/2015/04/01/us-smartphone-use-in-2015/)). That is dated, and Ofcom's per-activity figures for banking and government services could not be reached.

Platform limits that apply across areas:

- Google Play bans autonomous accessibility actions, so OpenUse plans to ship outside Play ([Malwarebytes](https://www.malwarebytes.com/blog/mobile/2026/03/google-cracks-down-on-android-apps-abusing-accessibility)).
- Android 17 is reported to remove accessibility access from non-accessibility apps when Advanced Protection is on (same source).
- Google's sideload verification adds a 24-hour wait. ADB installs are exempt ([Android Authority](https://www.androidauthority.com/google-android-advanced-flow-sideloading-rollout-begins-3700073/)).
- Gemini automates only a few app categories today ([TechCrunch](https://techcrunch.com/2026/02/25/gemini-can-now-automate-some-multi-step-tasks-on-android)), and AppFunctions, which could replace screen driving for some apps, is in private preview ([Android](https://developer.android.com/ai/appfunctions)).

Approach: use on-device Android APIs first (calendar, contacts, alarms, media, Health Connect) and screen driving for the rest. No cloud connectors in the first packs. Agent-held voice calls are out for now. The agent may place a call only after approval, and the owner talks.

### Order of work

Builds 1 through 9 are implemented. The order for later packs has not been set. Possible areas include money and shopping, travel and health, documents, home, and work.

Whether UK banks allow their apps to run while an accessibility service is enabled is unknown. Testing that question requires a physical phone.

## Not in scope

- A custom ROM or a modified Android build
- iPhone
- A Play Store listing
- Solving CAPTCHAs or two-factor codes. The agent stops and asks the owner.

## Open questions

- Whether third-party apps can call Android AppFunctions.
- Whether Google will restrict loopback ADB, which Shizuku depends on. On the emulator, the Shizuku bridge starts over ADB today.
- Which license the code will use. None has been chosen yet, so until one is added, the code is not licensed for reuse.

## Why this, and why now

Several phone makers and AI companies have released agents that work in selected apps. WeChat and Alipay blocked Doubao's phone agent soon after its launch. OpenUse tests a different approach: an agent layer on stock Android, owner rules for each action, and emulator checks. Whether this approach makes owner-controlled phone agents practical remains an open question.
