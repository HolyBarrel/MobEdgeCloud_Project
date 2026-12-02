#!/usr/bin/env bash
# Builds the debug APK of the pushed HEAD and publishes it as the only asset of the dev-build
# pre-release on GitHub, replacing the previous build.
#
# Usage, from the repository root in Git Bash:
#     bash tools/publish_test_apk.sh
#
# Needs a clean working tree, HEAD pushed to origin, and the GitHub CLI (gh) logged in.
set -euo pipefail

tag="dev-build"
asset="disclab-debug.apk"

# Stops when the working tree has changes or untracked files.
if [ -n "$(git status --porcelain)" ]; then
    echo "The working tree has uncommitted changes; commit them first." >&2
    exit 1
fi

sha=$(git rev-parse HEAD)
branch=$(git rev-parse --abbrev-ref HEAD)
# Stops when HEAD is not the head of the same branch on origin.
git fetch --quiet origin "$branch"
if [ "$(git rev-parse "origin/$branch")" != "$sha" ]; then
    echo "HEAD is not pushed to origin/$branch; push it first." >&2
    exit 1
fi

./gradlew assembleDebug --quiet
folder=$(mktemp -d)
cp app/build/outputs/apk/debug/app-debug.apk "$folder/$asset"

repo=$(gh repo view --json nameWithOwner --jq .nameWithOwner)
url="https://github.com/$repo/releases/download/$tag/$asset"
notes="Debug build of $sha on $branch, published $(date -u +%Y-%m-%dT%H:%MZ). Download on the phone: $url"

# Deletes the previous release and its tag, then creates both again at HEAD.
gh release delete "$tag" --cleanup-tag --yes 2>/dev/null || true
gh release create "$tag" "$folder/$asset" --prerelease --target "$sha" --title "Test build ${sha:0:7}" --notes "$notes"
rm -r "$folder"
echo "$url"
