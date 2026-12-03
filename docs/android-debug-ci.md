# Android Debug CI

GitHub-hosted Linux builds the Android ARM64 Debug APK without a local checkout or an SSH server.

| Trigger | Checks | Where to download |
| --- | --- | --- |
| PR into `main`, or push to `main` | Input regression, APK signature, 16 KiB ZIP and native ELF alignment, runtime contents | Actions run → `ZCL-android-arm64-debug` (7 days) |
| Actions → ZCL Android Debug → Run workflow → `main` | Same checks; no publish job if any fail | GitHub Releases → `debug-ci.<run-id>`, marked prerelease, never Latest |

The release is tied to the exact commit from the manual run and includes a SHA-256 checksum. Source and license notices for the pinned runtime are listed in the release notes and APK. If a release with that tag already exists, the workflow does not overwrite it; start a new manual run for a new preview.

The APK uses an ephemeral Debug signing key. It is not an upgrade over a separately signed installation (including a previous preview if the keys differ). Preserve existing installations and data; use a separate test device or profile. CI does not validate physical-device gameplay, Vulkan behavior, or modpack compatibility. Production signing, deployment, and uploads of game binaries/assets are not part of this workflow.
