# OpenUse: rules for every agent and contributor

OpenUse is an agent layer in development for stock Android (see `README.md` for status and setup). This file holds only what applies everywhere. Every top-level folder has its own `AGENTS.md` that adds what differs there; read it before working in that folder. `CLAUDE.md` files only point here.

## Where things are

- `app/` - the Android app that runs on the phone.
- `relay/` - the Mac side of tasks stated on the phone.
- `docs/` - build details, the roadmap, and how the app works.
- `gradle/` - the Gradle wrapper; not edited by hand.
- `wiki/` - background research. Read `wiki/index.md`, then open only the pages your task needs. Never load the whole wiki.
- `tools/` - repository checks. `sh tools/check-docs.sh` must pass before every push.
- `.github/workflows/` - CI that runs those checks on every pull request.

## How work is done

1. Brief yourself first: the goal, how you will know it is met, and the constraints. The owner's own words outrank any elaboration, including yours.
2. Plan before editing when the result cannot be checked by looking at it: logic across files, security, permissions, stored data, or anything a phone owner would notice.
3. Make the smallest change that fixes the root cause. No speculative features, options, abstractions or dependencies. Finish every caller, test and document your change makes stale.
4. Validate the change yourself, end to end: list what a person would do and what they should see, then gather evidence for each step (screenshots, command transcripts, logs). Passing unit tests or reading the code alone is not evidence.
5. Report honestly under five headings: Intent, What changed, Verified (exact commands and what they showed), Risk (low, medium or high, one sentence), Not done. Say what you did not check.

## Tests

- Test only a stated intent: the owner's ask, a standing rule, or a bug being fixed. Name that source in the test.
- Use realistic data. Expected values are typed or worked out from the input, never computed by the code under test.
- Show each new or edited test failing once against code it should reject, then passing. Run it ten times in a row; it must pass every time.
- A failing test is a bug report: find the cause before touching its expectation. Never add retries or sleeps to hide a flaky test.
- A rule that must hold in every case (who may do what, event order, amounts) is checked by machine across many cases, not by a few examples.

## Rigor levels

The owner sets the level per change; Default applies when none is set.

- **Quick:** typo-sized changes. The checks still pass; no extra evidence.
- **Default:** everything under "How work is done" and "Tests", with evidence on the pull request.
- **Careful:** Default, plus an independent review of the committed version by someone other than its author, and live proof: the change run on its real target (the Android emulator first), with each scenario and its result recorded on the pull request. Anything touching the action gate, permissions, owner rules, signing or payments is Careful.

## Git and pull requests

- Work on a branch. Never push to `main`; every change lands through a pull request that the owner approves. Do not merge your own pull request.
- Bring a branch up to date with `git rebase main`, replaying only your commits.
- Commit subjects and pull request titles: `type(scope): summary` or `type: summary`, with type one of feat, fix, chore, test, refactor, docs, perf. Add `!` and a `BREAKING CHANGE:` footer when warranted. Never call a fix a feature.
- The pull request says why, what changed for people using the project, before and after, and the evidence. Put screenshots there for anything visible.
- This repository is public: no personal names, local paths, account names or secrets in commits, pull requests, comments or docs.

## Safety and the owner

- Never put a secret on a command line, in output, in a log or in a commit.
- Ask before anything costly, sensitive or visible to others: real accounts, real phones, paid services, signing keys. Prefer the emulator and throwaway data, and clean up what you start.
- Ask the owner only what only they can decide: what they want, a consent, a sign-in. Find every fact yourself first.

## Code comments and docs

- A comment records a decision the code cannot show: why, an invariant, an order that matters. No comments that restate the code, excuse a shortcut or describe past behavior.
- One home per fact: link to it, never copy it. Update docs in the same pull request as the change that makes them stale.
- Size limits (enforced by `tools/check-docs.sh`): this file 7,000 bytes, other `AGENTS.md` files 3,000, `wiki/index.md` 4,000, wiki pages 8,000. Split or prune rather than raise a limit.
