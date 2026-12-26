#!/usr/bin/env bash
# Says that a nightly run failed: opens an issue, or adds a comment to the one that is still open.
#
# From the environment: GH_TOKEN, GITHUB_REPOSITORY, GITHUB_SHA, RUN_URL, and RESULTS, the "needs" of the job as JSON.
set -euo pipefail

title="Nightly checks failed"
failed=$(jq -r 'to_entries[] | select(.value.result == "failure") | "- `\(.key)`"' <<< "$RESULTS")

body="The nightly checks failed on \`main\` at ${GITHUB_SHA::7}: [the run]($RUN_URL).

$failed

These checks do not run on a pull request (docs/adr/0020-nightly-checks.md), so the last release may have the problem.
Close this issue once a run passes: \`gh workflow run ci.yml --ref main\`."

issues="repos/$GITHUB_REPOSITORY/issues"
# Only an issue that this workflow opened.
open=$(gh api "$issues?state=open&creator=github-actions%5Bbot%5D&per_page=100" \
  --jq "[.[] | select(.title == \"$title\")][0].number // empty")

if [[ -n "$open" ]]; then
  gh api -X POST "$issues/$open/comments" -f body="$body" --jq .html_url
else
  gh api -X POST "$issues" -f title="$title" -f body="$body" --jq .html_url
fi
