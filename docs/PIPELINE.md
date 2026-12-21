# Pipeline: from a cloud session to your phone

```
 You (web / desktop / phone app)
   │  ask for a change
   ▼
 Claude cloud session  ── Linux container with a clone of this repo
   │  edit code → build → run unit tests → run CLI on test signals
   │  commit on a branch, push
   ▼
 GitHub Actions (.github/workflows/ci.yml)
   │  core:    build + tests on Linux GCC, Linux Clang, Windows MSVC
   │  android: build the APK            (all jobs run in parallel, ~6 min)
   │  android-emulator: device tests on an emulator (pull requests and main only)
   │  release: on main only, once all pass → GitHub Release "vX.Y.Z" with the APK attached
   ▼
 Your Galaxy A17
      open the latest release in the browser → tap the APK → install
```

## 1. Claude cloud session

- Runs in a temporary Linux container. Work survives only once it is **pushed**.
- Can build and test the C++ libraries and the CLI here (GCC, Clang, CMake, Ninja).
- **Cannot** build the APK in the container: the Android SDK download servers are not on the
  session's network allowlist. The APK is built by GitHub Actions instead, and Claude watches the run.
- Cannot play sound or touch your phone: audio is verified **numerically** (levels, frequencies,
  smoothness) in unit tests, on an Android emulator in CI, and by ear by you on the device.
- Uses your Claude plan's usage, like any other Claude Code session.

## 2. Branches and pull requests

- `main` is what ships: **every push to `main` publishes a new APK release.**
- Work happens on branches (`claude/<topic>` for Claude's work). Every push to any branch runs the
  `core` and `android` jobs, so problems show up before merging.
- Merge into `main` through a pull request once CI is green.
- The emulator device tests run on the pull request, not on each branch push: open the PR (or start
  the workflow by hand: Actions → CI → Run workflow) to run them before merging.
- A branch build's APK is still downloadable from the run's **Artifacts** section on GitHub
  (as a zip), for testing before merging.

## 3. GitHub Actions

Workflow: `.github/workflows/ci.yml`.

| Job | Runs on | What it checks / produces |
|---|---|---|
| `core` | every push and PR | Compiles with warnings as errors, runs unit tests, smoke-tests the CLI (`pitch`, `tuner` on a test tone). Linux GCC takes screenshots of the desktop app (artifact **desktop-screenshots**). Windows uploads `muffledduck-cli.exe` and `muffledduck-desktop.exe` (artifact **muffledduck-windows**). |
| `android` | every push and PR, in parallel with `core` | JVM tests (controller, layouts, Compose UI, Roborazzi screenshots → artifact **android-screenshots**), then `assembleRelease` → `MuffledDuck-0.1.N.apk`. |
| `android-emulator` | PRs, pushes to `main` and manual runs (not plain branch pushes), in parallel with `core` | Starts an Android 14 emulator, installs the debug app, takes screenshots of every tool in both orientations and checks that the microphone stream opens, then runs the device tests (JNI engine, microphone, rotation/background lifecycle). Artifact **emulator-results**. |
| `release` | pushes to `main` | Creates GitHub Release `v0.1.N` with the APK (needs `core` and both Android jobs). |

Keeping CI fast (about 6 minutes; it was ~20 before these were in place):

- No job waits for another except `release`.
- Linux C++ builds use ccache and the packaged GoogleTest; Windows compiles once, through
  `build.bat` (Visual Studio, `/MP`).
- Android uses the NDK and CMake versions preinstalled on GitHub's `ubuntu-24.04` runners
  (`ndkVersion` / `cmake.version` in `android/app/build.gradle.kts`): change them together with
  the runner image, or every run downloads them again.
- The emulator job builds only x86_64 native code (`-Pmd.abis=x86_64`) and runs the Gradle build in
  the background (`scripts/ci/background.sh`) while the emulator boots.

Version numbers come from the workflow run number: `versionName = 0.1.N`, `versionCode = N`.
Android requires a higher `versionCode` to update, and the run number always increases.

GitHub Actions minutes: the repository is private, so runs use the account's free monthly minutes
(2,000 on the Free plan at time of writing). One full run takes a few minutes.

## 4. Signing

Android only installs an update over an existing app when both are signed with the same key.
CI signs with the key stored in the repository secrets (see
[ANDROID_SETUP.md → One-time: signing key](ANDROID_SETUP.md#one-time-create-the-signing-key)).
Without those secrets each build gets a throwaway debug key, and you must uninstall before
installing a newer build.

## 5. Running things yourself

| Goal | Command |
|---|---|
| Build + test the libraries | `cmake --preset dev && cmake --build --preset dev && ctest --preset dev` |
| Build the APK locally (needs Android Studio / SDK) | `cd android && ./gradlew assembleDebug` |
| Install on a USB-connected phone | `cd android && ./gradlew installDebug` |

## Next steps for the pipeline (not done yet)

- Desktop real-time host and plugin formats (e.g. CLAP / VST3).
- Static analysis (clang-tidy) and formatting check (clang-format) in CI.
