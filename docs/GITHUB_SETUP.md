# GitHub 发布说明 / GitHub Setup

## Repository

- URL: https://github.com/CS-Samuel-hamo/AiEarbudMemory
- Default branch: `master`
- License: AGPL-3.0

## Normal push (when github.com is reachable)

```powershell
git remote set-url origin https://github.com/CS-Samuel-hamo/AiEarbudMemory.git
git push --set-upstream origin master
```

Authentication uses GitHub CLI (`gh auth login`). Do not use SSH unless you have configured an SSH key.

## If git push fails with connection reset

Some networks can reach `api.github.com` but not `github.com:443`. Symptoms:

- `gh auth status` works
- `git push` fails with `Failed to connect to github.com port 443` or `Connection was reset`

Workaround: push the current HEAD via GitHub Git Data API:

```powershell
powershell -ExecutionPolicy Bypass -File ..\tools\push_via_gh_api.ps1 `
  -RepoPath . `
  -Repo CS-Samuel-hamo/AiEarbudMemory `
  -Branch master
```

This uploads the latest commit snapshot. Full git history still requires a working `github.com` connection or a proxy.

## Create a release

```powershell
git tag v0.1.0-beta.1
./gradlew assembleDebug
gh release create v0.1.0-beta.1 `
  --repo CS-Samuel-hamo/AiEarbudMemory `
  --title "AiEarbudMemory v0.1.0-beta.1" `
  --notes-file RELEASE_NOTES.md `
  app/build/outputs/apk/debug/app-debug.apk
```

Or run `bash tools/release/push_to_github.sh` when git push is available.
