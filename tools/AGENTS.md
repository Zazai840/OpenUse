# tools/: repository checks

Scripts that check the repository itself. CI runs them on every pull request (`.github/workflows/docs.yml`).

- POSIX `sh` only, no extra dependencies. Run from the repository root; each takes the root as an optional argument.
- A check prints one line per problem and exits non-zero when any is found.
- Every check has a test beside it (`test-<name>.sh`) that copies the repository to a temporary folder, breaks one rule at a time, and asserts the check fails. Add a case when you add a rule.
- `check-docs.sh` enforces the agent files (every top-level folder git tracks, except `.github/`, has an `AGENTS.md` with a `CLAUDE.md` pointer), the size limits and the wiki rules in the root `AGENTS.md` and `wiki/AGENTS.md`. Change a limit only together with those files.
