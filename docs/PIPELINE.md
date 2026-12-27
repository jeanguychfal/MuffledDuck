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
   │  core:    build + tests on Linux GCC and Clang
   │  android: build the APK            (all jobs run in parallel)
   │  pc-linux, pc-windows: the PC app; Windows packages it and runs it
   │  every night: also the Android emulator and the tests on Windows
   │  release: on main only, once both apps are built → GitHub Release "vX.Y.Z" with the APK and the Windows zip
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
  smoothness) in unit tests, on an Android emulator every night, and by ear by you on the device.
- Uses your Claude plan's usage, like any other Claude Code session.

## 2. Branches and pull requests

- `main` is what ships: **every push to `main` publishes a new release**, with the APK and the Windows zip.
- Work happens on branches: `feature/<id>-<part>` for one usable part of a feature and `task/<id>-<nn>` for one task of it
  ([team/README.md](team/README.md)), `claude/<topic>` for anything else.
- A push to a branch tests only what changed (next section). Task pull requests go into the branch of
  their part and add no CI run.
- GitHub deletes a branch when its pull request is merged (a setting of the repository). A branch merged with `git`
  alone stays: every task goes through a pull request.
- Each part has its own pull request into `main`, under 2,000 lines of app code ([team/README.md](team/README.md#parts)).
- The pull request into `main` runs the checks that fit in 5 minutes. Merge it once CI is green. The slow ones run at night (section 3).
- To test before merging, use the comment **Try MuffledDuck** on the pull request: it links to the APK and the Windows app of the last
  build, as zips. Sign in to GitHub in the browser first. The same files, and the APK of a branch that changed the app, are in the run's
  **Artifacts** section.

## 3. GitHub Actions

Workflow: `.github/workflows/ci.yml`. **A pull request must be checked in 5 minutes** ([ADR 0020](adr/0020-nightly-checks.md)).

- **Pull request into `main`:** `core`, `android`, `android-tests`, `pc-linux`, `pc-windows` without its tests.
- **Push to `main`:** builds both apps and publishes them. The pull request tested the code.
- **Every night** (07:17 UTC), if `main` changed: all of the above, plus `core-windows`, `android-emulator` and the tests of `pc-windows`.
  A failure opens the issue **Nightly checks failed**, or adds to it.
- **By hand, on any branch:** `gh workflow run ci.yml --ref <branch>` runs what the night runs. Do it before the merge of a change of the
  JNI, the microphone, the app lifecycle or Windows code.

| Job | Runs on | What it checks / produces |
|---|---|---|
| `changes` | every run | Chooses the jobs below with `scripts/ci/affected.py`. |
| `branch-checks` | branch pushes that changed C++ | Linux GCC only: builds and tests the changed libraries and those that depend on them. Builds everything when an app or a shared build file changed. |
| `core` | PRs into `main`, nights, manual runs | Linux GCC and Clang. Compiles with warnings as errors, runs unit tests, smoke-tests the CLI (`pitch`, `tuner` on a test tone). Linux GCC takes screenshots of the desktop app (artifact **desktop-screenshots**). |
| `core-windows` | nights, manual runs | The same with Visual Studio, through `generate_vs.bat`, `build.bat` and `run.bat`. Artifact **muffledduck-windows**: `muffledduck-cli.exe` and `muffledduck-desktop.exe`. |
| `android` | same as `core`, branch pushes that changed `android/`, and pushes to `main` | `assembleRelease` → `MuffledDuck-0.1.N.apk`. |
| `android-tests` | same as `core`, and branch pushes that changed `android/` | JVM tests (controller, layouts, Compose UI, Roborazzi screenshots → artifact **android-screenshots**). |
| `android-emulator` | nights, manual runs | Starts an Android 14 emulator, installs the debug app, takes screenshots of every tool in both orientations and checks that the microphone stream opens, then runs the device tests (JNI engine, microphone, rotation/background lifecycle). Artifact **emulator-results**. |
| `pc-linux` | same as `core`, and branch pushes that changed `apps/pc/`, `shared/`, or a library that the PC app links (`bridge/`, `audio/`, ...) | The PC app's native library, then its tests under `xvfb-run`, shared between four machines: the screens of the tracks window (`-Pmd.tests=tracks`), the other screens (`-Pmd.tests=ui`), the whole app and the projects (`-Pmd.tests=app`) and the rest (`-Pmd.tests=others`). |
| `pc-windows` | same as `core`, pushes to `main`, and manual runs with `scope` = `pc-windows` | The native library on Windows, the tests (nights and manual runs only: 18 minutes), then the package and `scripts/pc/smoke-test.ps1` on it: size, test tone, drawing times (printed only), a take in a moved Music folder, a second copy, closing during the take, restart. Artifacts **muffledduck-pc-windows** (the folder) and **muffledduck-pc-zip**. |
| `download-links` | PRs into `main` | Writes the links to the APK and the Windows zip in one comment of the pull request (`scripts/ci/download-links.sh`), and updates it at each build. |
| `release` | pushes to `main` | Creates GitHub Release `v0.1.N` with the APK, then adds `MuffledDuck-0.1.N-windows.zip` (needs `android` and `pc-windows`). |
| `nightly-report` | nights that failed | Opens the issue, or adds to the open one (`scripts/ci/nightly-report.sh`). |

**A failure of `pc-windows` stops the whole release, the APK included.** Read the `CHECK FAILED` line of its
log; if the runner was only too slow, run the failed jobs again. The zip is added after the release is
published: if only that last step fails, the release has the APK alone, the run is red, and the next push to
`main` publishes both.

To check a branch on Windows without a pull request:
`gh workflow run ci.yml --ref <branch> -f scope=pc-windows`. Do not push while it runs.

### Screenshots of the phone

The `android-tests` job compares the hash of each screenshot with `android/app/src/test/screenshots.sha256`, so that
no screen of the phone changes by accident. When a feature changes or adds a screen on purpose:

1. Push the branch. The job fails at **Screenshots are unchanged**. That step prints the hash of every picture,
   and the step before it prints the pictures themselves (base64).
2. Look at each picture whose hash differs or is new, and check that this is the change that was meant.
3. Copy the lines of those pictures from the log into `screenshots.sha256` (one line per picture; remove the
   line of a picture that no longer exists), commit and push.

If every hash changes without a change of a screen (a new Java on the runner, for example), run the job on
`main` first: the same change there proves it.

Keeping CI fast (5 minutes for a pull request):

- Branch pushes test only what they changed ([ADR 0001](adr/0001-ci-scope.md)). Once a pull request into
  `main` is open, the branch push run stops after `changes`, because the pull request run covers it.
- Jobs wait only for `changes` (a few seconds); `release` waits for `android` and `pc-windows`.
- Linux C++ builds use ccache and the packaged GoogleTest; Windows compiles once, through
  `build.bat` (Visual Studio, `/MP`).
- Android uses the NDK and CMake versions preinstalled on GitHub's `ubuntu-24.04` runners
  (`ndkVersion` / `cmake.version` in `android/app/build.gradle.kts`): change them together with
  the runner image, or every run downloads them again.
- The emulator job builds only x86_64 native code (`-Pmd.abis=x86_64`) and runs the Gradle build in
  the background (`scripts/ci/background.sh`) while the emulator boots.

Version numbers come from the workflow run number: `versionName = 0.1.N`, `versionCode = N`.
Android requires a higher `versionCode` to update, and the run number always increases.

GitHub Actions minutes: the repository is public, so runs on the standard machines are free.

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
| Test one library | `cmake --build --preset dev --target md_tests_dsp && ctest --preset dev -L dsp` |
| See what CI would test for this branch | `python scripts/ci/affected.py` |
| Build the APK locally (needs Android Studio / SDK) | `cd android && ./gradlew assembleDebug` |
| Install on a USB-connected phone | `cd android && ./gradlew installDebug` |

## Next steps for the pipeline (not done yet)

- Desktop real-time host and plugin formats (e.g. CLAP / VST3).
- Static analysis (clang-tidy) and formatting check (clang-format) in CI.
