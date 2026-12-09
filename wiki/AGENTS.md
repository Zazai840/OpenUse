# wiki/: research the project builds on

Background knowledge for OpenUse: how the systems it runs on work, with sources. Not plans, task notes, status or code docs.

## Reading it without filling your context

- Start at `index.md`. It lists every page with one line. Open only the pages your task needs.
- Pages link to each other instead of repeating facts. Follow a link only when you need that fact.

## Page rules

- One topic per page, in a topic folder such as `os/`. That folder's `AGENTS.md` sets its sourcing rules.
- Lines 1-5: `# Title`, blank, one-sentence summary (the same sentence is in the index), blank, `Researched: <year-month>. Applies to: <versions>.`
- Ends with `## Sources`: a numbered list of links. Body claims cite them as `[1]`.
- A claim not confirmed in a source starts with `**Unverified:**`.
- One home per fact: if another page owns it, link there.
- At most 8,000 bytes. `index.md` at most 4,000 bytes.

## Process

- **Add:** check the index first; if a page already owns the topic, extend it. Otherwise add the page and its index line in the same pull request.
- **Split:** when a page nears its limit, split by subtopic, move each fact to one new page, and update every link and the index.
- **Prune:** when you touch a page, delete what is out of date, duplicated elsewhere or unused by the project. Re-check claims when their `Applies to` versions are superseded.
- **Retire:** delete a page that no longer serves the project, remove its index line and the links to it. Git history keeps it; no archive folder.
- **Check:** `sh tools/check-docs.sh` fails on a page over its limit, a page missing from the index, a missing header line or Sources section, or a broken link. Run it before pushing.
