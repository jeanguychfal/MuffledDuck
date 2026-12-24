#!/usr/bin/env bash
# Writes the download links of a pull request's build in one comment, which each new build updates.
#
# From the environment: GH_TOKEN, GITHUB_REPOSITORY, PR_NUMBER, VERSION, COMMIT, RUN_URL, and the
# links APK_URL and PC_URL (empty: that app was not built).
set -euo pipefail

marker='<!-- muffledduck-download-links -->'

link() {  # name, link
  if [[ -n "$2" ]]; then
    echo "[$1]($2)"
  else
    echo "not built, see [the run]($RUN_URL)"
  fi
}

body=$(cat <<EOF
$marker
### Try MuffledDuck $VERSION before the merge

| | Download |
|---|---|
| Phone | $(link "APK (zip)" "$APK_URL") |
| Windows PC | $(link "App (zip)" "$PC_URL") |

Sign in to GitHub in the browser first: otherwise the links say "not found".

- **Phone:** open the link in the browser, not in the GitHub app. Extract the zip, then tap the \`.apk\`. Do not uninstall the app that you have: this deletes your recordings.
- **Windows:** extract the zip, then the second zip inside it, and start \`MuffledDuck.exe\`.

Built from ${COMMIT::7}. The tests may still be running: look at the checks of this pull request.
EOF
)

comments="repos/$GITHUB_REPOSITORY/issues/$PR_NUMBER/comments"
# Only a comment that this workflow wrote: someone may quote it.
existing=$(gh api --paginate "$comments?per_page=100" \
  --jq ".[] | select(.user.login == \"github-actions[bot]\" and (.body | startswith(\"$marker\"))) | .id" | head -n 1)

if [[ -n "$existing" ]]; then
  gh api -X PATCH "repos/$GITHUB_REPOSITORY/issues/comments/$existing" -f body="$body" --jq .html_url
else
  gh api -X POST "$comments" -f body="$body" --jq .html_url
fi
