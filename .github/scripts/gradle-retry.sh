#!/usr/bin/env bash
# Runs Gradle and retries (3 tries in all) only when a dependency download failed, for example
# Maven Central answering 429 Too Many Requests. A real build or test failure fails at once.
set -o pipefail
for try in 1 2 3; do
  ./gradlew "$@" 2>&1 | tee gradle.log && exit 0
  grep -qE "Could not (resolve|GET|HEAD)|status code 429|Too Many Requests|Connection reset|Read timed out" gradle.log || exit 1
  [ "$try" = 3 ] && break
  echo "::warning::dependency download failed (try $try), retrying in $((try * 30)) s"
  sleep $((try * 30))
done
exit 1
