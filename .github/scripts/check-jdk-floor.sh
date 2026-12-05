#!/usr/bin/env bash
# Fails when the JDK inside a docker image is older than the floor. Every server image runs it in CI between
# `docker build` and `docker push`, so the floor is set here once for all of them.
# Usage: check-jdk-floor.sh <image> [floor]   e.g. check-jdk-floor.sh vauthenticator:latest
#
# The floor is the lowest JDK build carrying the fixes for known JDK CVEs; raise DEFAULT_FLOOR at the next one.
# 25.0.5.1 fixes Java4Shell (CVE-2026-114938) and drops the distrusted eMudhra intermediates (#447).
set -euo pipefail

DEFAULT_FLOOR="25.0.5.1"

if [[ $# -lt 1 || $# -gt 2 ]]; then
  echo "usage: $0 <image> [floor]" >&2
  exit 2
fi

image="$1"
floor="${2:-$DEFAULT_FLOOR}"

version=$(docker run --rm --entrypoint java "$image" -XshowSettings:properties -version 2>&1 \
  | sed -n 's/^ *java\.runtime\.version = \([0-9][0-9.]*\).*/\1/p')

if [[ -z "$version" ]]; then
  echo "could not read java.runtime.version from $image" >&2
  exit 1
fi

lowest=$(printf '%s\n%s\n' "$floor" "$version" | sort -V | head -n1)
if [[ "$lowest" != "$floor" ]]; then
  echo "JDK $version in $image is older than the required floor $floor" >&2
  exit 1
fi

echo "JDK $version in $image meets the floor $floor"
