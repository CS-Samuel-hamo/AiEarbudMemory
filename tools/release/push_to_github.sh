#!/bin/bash
# One-click: push repo, create release, upload APK
# Usage: bash tools/release/push_to_github.sh
#
# Requires HTTPS remote and working github.com connectivity.
# If git push fails, see docs/GITHUB_SETUP.md for the GitHub API fallback.

set -e

REPO="CS-Samuel-hamo/AiEarbudMemory"
TAG="v0.1.0-beta.1"
APK="app/build/outputs/apk/debug/app-debug.apk"

echo "=== Pushing to GitHub ==="
git remote set-url origin "https://github.com/$REPO.git" 2>/dev/null || true
git push -u origin master

echo "=== Creating tag ==="
git tag -f "$TAG"
git push origin "$TAG" -f

echo "=== Building APK ==="
./gradlew assembleDebug

echo "=== Creating release ==="
gh release create "$TAG" \
  --repo "$REPO" \
  --title "AiEarbudMemory $TAG" \
  --notes-file RELEASE_NOTES.md \
  "$APK"

echo "=== Done ==="
echo "Release: https://github.com/$REPO/releases/tag/$TAG"
