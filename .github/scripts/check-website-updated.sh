#!/usr/bin/env bash
# Fails when a pull request changes a project the website describes, without changing website/ or saying in its
# description why the website needs no change (the rule is in the root AGENTS.md).
# Usage: PR_BODY=<description> check-website-updated.sh < <changed files, one per line>
#
# Documentation and tests do not count as a change: *.md, docs/, src/test/ and *.test.* / *.spec.* files.
set -euo pipefail

files=$(cat)

if grep -q '^website/' <<<"$files"; then
  echo "website/ is updated in this pull request"
  exit 0
fi

changed=$(grep -E '^(auth-server|communication-server|management-ui|helm-charts)/' <<<"$files" \
  | grep -vE '\.md$|/docs/|/src/test/|\.(test|spec)\.[a-z]+$' || true)
if [[ -z "$changed" ]]; then
  echo "no change to a project the website describes"
  exit 0
fi

# markdown emphasis, list markers and quotes around the line are accepted; the reason is required
if tr -d '*`\r' <<<"${PR_BODY:-}" | grep -qiE '^[[:space:]>-]*website: not needed[^[:alnum:]]+[[:alnum:]]'; then
  echo "the description says why the website needs no change"
  exit 0
fi

cat >&2 <<MSG
This pull request changes a project the website describes, but not website/:

$(head -n 10 <<<"$changed")

Update website/ in this pull request, or add a line to its description:

  Website: not needed, <reason>

See "Keeping the website up to date" in the root AGENTS.md.
MSG
exit 1
