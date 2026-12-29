#!/usr/bin/env bash
# Gives the checked-out commit an application version and prints it (also to $GITHUB_OUTPUT as "version").
#
# The version is <major.minor>.<update>: major.minor comes from the VERSION file at the repository root, and
# the update number is one more than the highest existing v<major.minor>.* tag (starting at 0). The commit is
# tagged v<version> and the tag is pushed. A commit that already has a v<major.minor>.* tag keeps its version,
# so re-running Images for a commit doesn't use up a number.
#
# Needs a checkout with full history and tags (fetch-depth: 0) and permission to push tags. Runs one at a time
# (concurrency group in images.yml), so two runs can't hand out the same number.
set -euo pipefail

root=$(git rev-parse --show-toplevel)
base=$(tr -d '[:space:]' < "$root/VERSION")
if [[ ! $base =~ ^[0-9]+\.[0-9]+$ ]]; then
  echo "::error::VERSION must contain major.minor, e.g. 1.0 (found '$base')"
  exit 1
fi
pattern="^v${base//./\\.}\\.[0-9]+$"

# Tags another run pushed while this one was queued.
git fetch --quiet --force --tags origin

existing=$(git tag --points-at HEAD | { grep -E "$pattern" || true; } | sort -V | tail -n 1)
if [ -n "$existing" ]; then
  version=${existing#v}
  echo "Commit already has version $version"
else
  last=$(git tag --list "v$base.*" | { grep -E "$pattern" || true; } | sed "s/^v$base\.//" | sort -n | tail -n 1)
  version="$base.$(( ${last:--1} + 1 ))"
  git tag "v$version" HEAD
  git push --quiet origin "refs/tags/v$version"
  echo "Tagged $(git rev-parse --short HEAD) as v$version"
fi

if [ -n "${GITHUB_OUTPUT:-}" ]; then
  echo "version=$version" >> "$GITHUB_OUTPUT"
fi
