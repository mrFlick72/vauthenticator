#!/usr/bin/env bash
# Fails when a pull request changes one of the given projects without updating <target>, or saying in its description
# why no update is needed (the rules are in the root AGENTS.md).
# Usage: PR_BODY=<description> check-story-update.sh <Name> <target> <project>... < <changed files, one per line>
#   e.g. check-story-update.sh Website website/ auth-server helm-charts
# <target> is a file, or a folder when it ends with /. The description line is "<Name>: not needed, <reason>".
#
# Documentation and tests do not count as a change: *.md, docs/, src/test/ and *.test.* / *.spec.* files.
set -euo pipefail

if [[ $# -lt 3 ]]; then
  echo "usage: $0 <Name> <target> <project>..." >&2
  exit 2
fi
name="$1" target="$2"
shift 2

changed=""
while IFS= read -r file; do
  if [[ "$file" == "$target" || ( "$target" == */ && "$file" == "$target"* ) ]]; then
    echo "$target is updated in this pull request"
    exit 0
  fi
  for project in "$@"; do
    if [[ "$file" == "$project"/* ]] && ! grep -qE '\.md$|/docs/|/src/test/|\.(test|spec)\.[a-z]+$' <<<"$file"; then
      changed+="$file"$'\n'
    fi
  done
done

if [[ -z "$changed" ]]; then
  echo "no change that needs an update of $target"
  exit 0
fi

# markdown emphasis, list markers and quotes around the line are accepted; the reason is required
if tr -d '*`\r' <<<"${PR_BODY:-}" | grep -iE "^[[:space:]>-]*$name: not needed[^[:alnum:]]+[[:alnum:]]" >/dev/null; then
  echo "the description says why $target needs no update"
  exit 0
fi

cat >&2 <<MSG
This pull request changes these files, but not $target:

$(head -n 10 <<<"$changed")

Update $target in this pull request, or add a line to its description:

  $name: not needed, <reason>

See "Keeping the website and the changelog up to date" in the root AGENTS.md.
MSG
exit 1
