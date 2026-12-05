#!/usr/bin/env bash
# Runs ./gradlew with the given arguments (from the backend folder), retrying when the failure is a download problem.
#
#   bash ../.github/scripts/gradle-with-retry.sh build -x test --no-daemon
#
# Maven Central and the Gradle Plugin Portal sometimes refuse GitHub's shared runners with HTTP 429 (Too Many Requests)
# or a 5xx error. That is not a problem with our code, so the build is tried up to 3 times, waiting longer each time.
# Any other failure (a compile error, a failing test) stops at once with Gradle's own exit code.
set -uo pipefail

attempts=3
log="${RUNNER_TEMP:-/tmp}/gradle-output.log"

for attempt in $(seq 1 "$attempts"); do
  ./gradlew "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  if [ "$status" -eq 0 ]; then
    exit 0
  fi
  if ! grep -qE "status code (429|5[0-9][0-9])|Could not (GET|HEAD) '|Read timed out|Connection reset|Connect timed out" "$log"; then
    exit "$status"   # a real failure: do not retry
  fi
  if [ "$attempt" -lt "$attempts" ]; then
    wait=$((attempt * 60))
    echo "::warning::Gradle could not download its dependencies (attempt $attempt of $attempts, probably a rate limit). Retrying in ${wait}s."
    sleep "$wait"
  fi
done

echo "::error::Gradle could not download its dependencies after $attempts attempts. This is a repository rate limit, not a code problem: use 'Re-run failed jobs' in a few minutes."
exit "$status"
