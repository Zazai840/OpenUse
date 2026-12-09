#!/bin/sh
# Breaks one documented rule at a time in a copy of the repository and asserts check-docs.sh fails.
# Usage: sh tools/test-check-docs.sh [repository root]
set -u
src=$(cd "${1:-.}" && pwd)
check="$src/tools/check-docs.sh"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
bad=0

fresh() {
  rm -rf "$tmp/r" && mkdir "$tmp/r"
  (cd "$src" && tar cf - --exclude=.git .) | (cd "$tmp/r" && tar xf - && git -c init.defaultBranch=main init -q && git add -A)
  page=$(cd "$tmp/r" && find wiki -name '*.md' ! -name AGENTS.md ! -name CLAUDE.md ! -path wiki/index.md | sort | head -1)
}
pad() { awk 'BEGIN { for (i = 0; i < '"$2"'; i++) printf "x" }' >> "$1"; }

# expect <rule> <shell command that breaks it, run in the copy>
expect() {
  fresh
  (cd "$tmp/r" && eval "$2" && git add -A)
  if sh "$check" "$tmp/r" > /dev/null; then
    echo "MISSED: $1"; bad=$((bad + 1))
  else
    echo "caught: $1"
  fi
}

fresh
sh "$check" "$tmp/r" > /dev/null || { echo "MISSED: the unbroken repository should pass"; bad=$((bad + 1)); }
[ -n "$page" ] || { echo "no wiki page to test with"; exit 1; }

expect "root AGENTS.md over 7,000 bytes"      'pad AGENTS.md 7000'
expect "folder AGENTS.md over 3,000 bytes"    'pad wiki/os/AGENTS.md 3000'
expect "wiki/index.md over 4,000 bytes"       'pad wiki/index.md 4000'
expect "wiki page over 8,000 bytes"           'pad "$page" 8000'
expect "AGENTS.md missing in a wiki folder"   'mkdir wiki/new && echo x > wiki/new/x.txt'
expect "AGENTS.md missing in a top-level folder" 'mkdir lib && echo x > lib/x.txt'
expect "CLAUDE.md not pointing to AGENTS.md"  'echo "rules here" > tools/CLAUDE.md'
expect "page missing from the index"          'cp "$page" wiki/os/zz-orphan.md'
expect "page without a Sources section"       'sed -i.bak "s/^## Sources$/## Refs/" "$page"'
expect "page without its Researched line"     'sed -i.bak "5s/.*/x/" "$page"'
expect "broken relative link"                 'echo "[x](no-such-page.md)" >> "$page"'

[ "$bad" -eq 0 ] && echo "test-check-docs: ok" && exit 0
echo "test-check-docs: $bad rule(s) not enforced"
exit 1
