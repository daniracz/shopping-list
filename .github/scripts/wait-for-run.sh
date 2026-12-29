#!/usr/bin/env bash
# Waits until a workflow has succeeded for a commit, so a manual step can be started right after the previous
# one. Succeeds as soon as any run of the workflow for that commit has passed; keeps polling while one is still
# queued or running; fails if every run has failed, or if there is none.
#
#   .github/scripts/wait-for-run.sh <workflow file> <full commit sha>
#
# Needs GH_TOKEN (actions: read) and GITHUB_REPOSITORY. WAIT_TIMEOUT (seconds, default 3600) caps the wait.
set -euo pipefail

workflow=${1:?usage: wait-for-run.sh <workflow file> <commit sha>}
sha=${2:?usage: wait-for-run.sh <workflow file> <commit sha>}
deadline=$((SECONDS + ${WAIT_TIMEOUT:-3600}))

while true; do
  runs=$(gh run list -R "$GITHUB_REPOSITORY" --workflow "$workflow" --commit "$sha" --limit 50 \
    --json status,conclusion)
  if [ "$(jq '[.[] | select(.conclusion == "success")] | length' <<<"$runs")" -gt 0 ]; then
    echo "$workflow has passed for $sha"
    exit 0
  fi
  if [ "$(jq '[.[] | select(.status != "completed")] | length' <<<"$runs")" -eq 0 ]; then
    if [ "$(jq length <<<"$runs")" -eq 0 ]; then
      echo "::error::$workflow has not run for $sha; run it first"
    else
      echo "::error::$workflow failed for $sha; fix it (or re-run it) first"
    fi
    exit 1
  fi
  if [ "$SECONDS" -ge "$deadline" ]; then
    echo "::error::Gave up waiting for $workflow to finish for $sha"
    exit 1
  fi
  echo "$workflow is still running for $sha; checking again in 30 s"
  sleep 30
done
