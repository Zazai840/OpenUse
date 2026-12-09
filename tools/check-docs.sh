#!/bin/sh
# Enforces the agent-file and wiki rules in AGENTS.md and wiki/AGENTS.md.
# Usage: sh tools/check-docs.sh [repository root]
set -u
root=${1:-.}
cd "$root" || exit 2
fails=0
fail() { echo "FAIL: $*"; fails=$((fails + 1)); }

size_at_most() { # file limit
  n=$(wc -c < "$1" | tr -d ' ')
  [ "$n" -le "$2" ] || fail "$1 is $n bytes, limit $2"
}

# Agent files: required where agents work; each AGENTS.md has a CLAUDE.md pointing to it.
for d in . $(find wiki tools -type d); do
  [ -f "$d/AGENTS.md" ] || fail "$d has no AGENTS.md"
done
# Top-level folders come from git's index, so ignored build output and caches (build/, .gradle/) are not required to have one.
tracked=$(git ls-files) || { fail "$root is not a git work tree"; tracked=; }
for d in $(printf '%s\n' "$tracked" | sed -n 's|^\([^/]*\)/.*|\1|p' | sort -u); do
  [ "$d" = .github ] || [ -f "$d/AGENTS.md" ] || fail "top-level folder $d has no AGENTS.md"
done
for d in $(find . -name .git -prune -o -type d -print); do
  [ -f "$d/AGENTS.md" ] || continue
  [ "$(cat "$d/CLAUDE.md" 2>/dev/null)" = "@AGENTS.md" ] || fail "$d/CLAUDE.md must contain only @AGENTS.md"
  if [ "$d" = . ]; then size_at_most ./AGENTS.md 7000; else size_at_most "$d/AGENTS.md" 3000; fi
done

# Wiki index.
[ -f wiki/index.md ] || fail "wiki/index.md is missing"
[ -f wiki/index.md ] && size_at_most wiki/index.md 4000

# Wiki pages: every .md under wiki/ except AGENTS.md, CLAUDE.md and the index.
for p in $(find wiki -name '*.md' ! -name AGENTS.md ! -name CLAUDE.md ! -path wiki/index.md); do
  size_at_most "$p" 8000
  sed -n 1p "$p" | grep -q '^# .' || fail "$p line 1 must be '# Title'"
  sed -n 5p "$p" | grep -q '^Researched: .*Applies to: ' || fail "$p line 5 must be 'Researched: ... Applies to: ...'"
  grep -q '^## Sources$' "$p" || fail "$p has no '## Sources' section"
  sed -n '/^## Sources$/,$p' "$p" | grep -q '](https\?://' || fail "$p Sources list has no links"
  grep -qF "](${p#wiki/})" wiki/index.md 2>/dev/null || fail "$p is not linked from wiki/index.md"
done

# Relative links inside the wiki must resolve.
for f in $(find wiki -name '*.md'); do
  dir=$(dirname "$f")
  for l in $(grep -o '](\([^)]*\))' "$f" | sed 's/^](//; s/)$//; s/#.*//'); do
    case "$l" in http://*|https://*|mailto:*|'') continue ;; esac
    [ -e "$dir/$l" ] || fail "$f links to missing $l"
  done
done

[ "$fails" -eq 0 ] && echo "check-docs: ok" && exit 0
echo "check-docs: $fails problem(s)"
exit 1
