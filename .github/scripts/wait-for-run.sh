#!/usr/bin/env bash
# Waits until a workflow has succeeded for a commit, so a manual step can be started right after the previous
# one. Succeeds as soon as any run of the workflow for that commit has passed; keeps polling while one is still
# queued or running; fails if every run has failed, or if there is none.
#
#   .github/scripts/wait-for-run.sh <workflow file> <full commit sha>
#
# A run belongs to the commit if it ran on it, or if its title contains the SHA: workflow_run-triggered workflows
# (service-tests.yml) run on the head of main and name the commit they tested in their run-name instead.
#
# Needs GH_TOKEN (actions: read) and GITHUB_REPOSITORY. WAIT_TIMEOUT (seconds, default 3600) caps the wait.
# WAIT_FOR_START (seconds, default 0) keeps waiting that long for a run to appear at all, for workflows that only
# start once another one has finished.
set -euo pipefail

workflow=${1:?usage: wait-for-run.sh <workflow file> <commit sha>}
sha=${2:?usage: wait-for-run.sh <workflow file> <commit sha>}
deadline=$((SECONDS + ${WAIT_TIMEOUT:-3600}))
start_deadline=$((SECONDS + ${WAIT_FOR_START:-0}))
fields=databaseId,headSha,displayTitle,status,conclusion

while true; do
  on_commit=$(gh run list -R "$GITHUB_REPOSITORY" --workflow "$workflow" --commit "$sha" --limit 50 --json "$fields")
  recent=$(gh run list -R "$GITHUB_REPOSITORY" --workflow "$workflow" --limit 100 --json "$fields")
  runs=$(jq -s --arg sha "$sha" \
    'add | map(select(.headSha == $sha or (.displayTitle | contains($sha)))) | unique_by(.databaseId)' \
    <<<"$on_commit $recent")
  if [ "$(jq '[.[] | select(.conclusion == "success")] | length' <<<"$runs")" -gt 0 ]; then
    echo "$workflow has passed for $sha"
    exit 0
  fi
  if [ "$(jq '[.[] | select(.status != "completed")] | length' <<<"$runs")" -eq 0 ]; then
    if [ "$(jq length <<<"$runs")" -eq 0 ]; then
      if [ "$SECONDS" -lt "$start_deadline" ]; then
        echo "$workflow has not started for $sha yet; checking again in 15 s"
        sleep 15
        continue
      fi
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
