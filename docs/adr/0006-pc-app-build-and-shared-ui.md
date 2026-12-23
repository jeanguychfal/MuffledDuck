# 0006: One Kotlin source folder, compiled by two separate builds; the PC app is a zip with its own Java

- **Status:** Accepted for development by the Production Manager, 2026-12-23. The Product Owner asked not to be asked and reviews it with the finished feature
- **Date:** 2026-12-23
- **Feature:** 002-pc-shared-screens
- **Design doc:** [002-pc-shared-screens](../design/002-pc-shared-screens.md)

How the code is shared, built, checked and delivered. [ADR 0007](0007-pc-audio-and-adapters.md) covers sound, the native library and
Windows. The [task list](#tasks) at the end is for both.

## Context

- The phone must not change by a pixel. It uses Compose BOM 2024.12.01: Compose 1.7.6, Material 3 1.3.1.
- In the cloud container Google's Maven is refused, so the Android plugin and the `androidx.*` files cannot be fetched.
- Tests of the phone read `internal` functions, so moving code to another module would force changes in those tests.

**Tried in the container on 2026-12-23** (throwaway projects):

| Question | Result |
|---|---|
| Which Compose Multiplatform matches the phone? | **1.7.3**. Its published metadata points Android to Jetpack 1.7.6 and Material 3 1.3.1. `material3-adaptive-navigation-suite` 1.7.3 exists for the desktop |
| Does the phone's UI compile for the PC? | Yes, all of it, after replacing its few Android-only parts: strings, icons, `LocalConfiguration`, `BuildConfig`, `Bitmap`, `PianoView`, `VsyncFrameClock` |
| Can Compose 1.7.3 run here? | **No**: `androidx.annotation`, `collection`, `lifecycle` are only on Google's Maven. With them excluded it **compiles**, and 176 existing JVM tests (everything but the screens) pass unchanged |
| Size | Compose **1.5.12**, the last version without `androidx`, packaged with a spectrum: 59 MB zip, 131 MB extracted (Linux). For 1.7.3 on Windows the libraries are 36 MB, so about 65 to 75 MB zipped is expected |
| Drawing | Same 1.5.12 app, phone's spectrum code, drawn by the processor (no GPU), 4 cores: 95% of the gaps between frames under 16 ms, also at 1920 × 1040 |
| Are phone screenshots repeatable? | Yes: the 31 images of 3 CI runs are identical byte for byte |

## Options

**Sharing**

| Option | For | Against |
|---|---|---|
| **One folder `shared/`, added as a source folder to two independent Gradle builds** | The phone keeps its libraries, plugins and tests. No Android plugin needed to build the PC app, so developers can compile it in the container | Compiled twice. Android Studio handles a folder used by two projects poorly |
| Multiplatform module used by both apps | The standard layout, `expect`/`actual`, good in an IDE | Moves the phone to other artifacts and an Android library module; its tests must move; nothing builds in the container |
| Copy the screens | Nothing to design | What ADR 0002 forbids |

**Texts:** Compose Multiplatform resources do not format numbers (`%+.1f`), and add a plugin and generated code to the phone. Kotlin constants need
neither. The app has one language, so nothing is lost.

**Package:** `createDistributable` (jpackage) gives a folder with its own Java. An MSI has to be installed, which the design excludes.

## Decision

### Folders

```
shared/src/main/kotlin/            Kotlin for both: controllers, models, all screens. No android.*, no java.awt
shared/src/testFixtures/kotlin/    fakes used by the tests of both
android/                           the phone's Gradle build, as today, plus those two source folders
apps/pc/                           the PC's own Gradle build: main code, tests, native/ (ADR 0007)
```

- `apps/pc` has its own `settings.gradle.kts` and no wrapper: `android/gradlew -p apps/pc <task>` (tried).
- `android/app/build.gradle.kts` gains `kotlin.srcDir("../../shared/src/main/kotlin")` for `main`, and the fixtures for `test`. **No version and no
  dependency changes.** Application id, `filesDir/recordings`, the DataStore file `settings`, manifest, permissions and signing stay.
- Packages keep their names, so tests and JNI names do not change.

| Version | Phone (unchanged) | PC |
|---|---|---|
| Gradle / Kotlin / Compose compiler plugin | 8.11.1 / 2.0.21 / 2.0.21 | the same |
| Compose | Jetpack BOM 2024.12.01 | `org.jetbrains.compose` 1.7.3 (Skiko 0.8.18) |
| Navigation bar and rail | 1.3.1 | `org.jetbrains.compose.material3:material3-adaptive-navigation-suite:1.7.3` |
| Coroutines | as today | `kotlinx-coroutines-swing` and `-test` 1.9.0 |
| Java | 17 | Temurin 21 to build and to ship; bytecode 17, like the phone |

Raise Kotlin and Compose on both sides together. New dependencies are Apache 2.0, by JetBrains; none is added to the phone.

### What moves, what changes

| Files | What happens |
|---|---|
| `AudioEngine`, `HeldNotes`, `NativeAudioEngine`, `Note`, `PianoLayout`, `audio/*`, `model/*`, `record/*` without `Android*`, `settings/Settings.kt`, `ui/**` | Move to `shared/`, same package |
| `createRecordController` and `DeviceClock` (in `MuffledDuckApplication.kt`) | Move to `shared/.../RecordWiring.kt` |
| `VsyncFrameClock` | Stays on the phone, in its own file. `IntervalFrameClock` moves |
| `PianoView`, `DataStoreSettingsStore`, `MainActivity`, `MuffledDuckApplication`, `Android*` | Stay |
| `strings.xml` | Keeps `app_name` only. The rest becomes `Phrases` |
| `ic_tool_*.xml` | Become `ImageVector`s with the same paths. The launcher icon stays |

**Traps:** Android collapses repeated spaces in `strings.xml`, so `overlay_reading` has single spaces on screen; also `\'`, `\"`, `\\` and `&lt;`.

### API of the shared code

```kotlin
package com.muffledduck.app.ui

/** A text of the app. [pattern] is a java.util.Formatter pattern. */
class Phrase(val pattern: String)
object Phrases { val playANote = Phrase("Play a note") /* ... one per old string */ }
/** Formatted for the user's language. Without [args] the pattern is returned as it is: it may be a path with a %. */
fun phrase(phrase: Phrase, vararg args: Any): String

/** What differs per platform. The defaults are the phone's texts. */
class PlatformTexts(
    val share: Phrase = Phrases.recordingShare,
    val recordingsKept: Phrase = Phrases.recordingsUninstall,   // PC: with the folder's path
    val tooLoud: Phrase = Phrases.recordTooLoud,
    val couldNotStart: Phrase = Phrases.recordCouldNotStart,
    val readingsHelp: Phrase = Phrases.readingsHelp,
    val microphoneError: Phrase? = null,                        // null: the system's message
)
class AppPlatform(val version: String = "", val texts: PlatformTexts = PlatformTexts())
class ToolContext(val audio: AudioController, val settings: SettingsStore, val record: RecordController,
                  val platform: AppPlatform = AppPlatform())
class Tool(/* as today, but */ val title: Phrase, val icon: ImageVector /* ... */)

/** Today's MuffledDuckApp, with the window's size as a parameter. [onRetryMicrophone]: null = no "Try again" (phone). */
@Composable fun AppShell(context: ToolContext, widthDp: Int, heightDp: Int, onRequestMicPermission: () -> Unit,
    onRetryMicrophone: (() -> Unit)? = null, initialToolId: String? = null, onLayoutChanged: (ToolLayout) -> Unit = {},
    tools: List<Tool> = ToolRegistry.tools, onKeepScreenOn: (Boolean) -> Unit = {})
```

The phone keeps `MuffledDuckApp(...)` with its present signature: it reads `LocalConfiguration` and calls `AppShell`.

**Three functions have one version per platform**, same package and signature, in `android/app` and in `apps/pc`. The compiler of each build checks them:

```kotlin
internal fun loadNativeLibrary()                                                    // com.muffledduck.app
/** ARGB pixels as an image, for the spectrogram. Phone: Bitmap, as today. PC: Skia bitmap. Main thread. */
internal class PixelImage(columns: Int, rows: Int) { fun set(argb: IntArray); val image: ImageBitmap }   // ...ui.spectrum
@Composable internal fun PianoKeyboardView(onNoteChanged: (Note?) -> Unit, modifier: Modifier)           // ...ui.piano
```

On the phone `PianoKeyboardView` wraps today's `PianoView`. The PC version is a small Compose canvas. Both use the shared `PianoLayout`, `HeldNotes`
and `PianoStyle`, so `PianoView` changes only where it reads its numbers; the hashes prove that nothing moved. 
```kotlin
/** Colors as ARGB, sizes in dp, not scaled with the text size. Values: those of today's PianoView. */
object PianoStyle {   // com.muffledduck.app
    const val WHITE = 0xFFFFFFFF.toInt();  const val WHITE_PRESSED = 0xFFAACDFF.toInt();  const val WHITE_TEXT = 0xFF000000.toInt()
    const val BLACK = 0xFF141414.toInt();  const val BLACK_PRESSED = 0xFF285AAA.toInt();  const val BLACK_TEXT = 0xFFFFFFFF.toInt()
    const val BORDER = 0xFF000000.toInt(); const val BORDER_WIDTH = 1.5f
    const val WHITE_TEXT_SIZE = 18f;       const val WHITE_TEXT_BOTTOM = 12f          // baseline, above the key's lower edge
    const val BLACK_TEXT_SIZE = 12f;       const val SHARP_BOTTOM = 22f;  const val FLAT_BOTTOM = 8f
}
```

Redrawing the phone's keyboard in Compose would risk its pixels and its touch handling for no visible gain.

### Resizing the PC window

A resize across the 840 dp limit swaps the layout, which would close an open dialog. The phone does not lose it, because a rotation saves
and restores. The PC does the same (tried with 1.5.12):

```kotlin
/** apps/pc. Gives [content] a new state registry per [layout], filled with what the previous one saves. */
@Composable internal fun KeepStateAcrossLayouts(layout: ToolLayout, content: @Composable () -> Unit) {
    val last = remember { arrayOfNulls<SaveableStateRegistry>(1) }
    key(layout) {
        val registry = remember { SaveableStateRegistry(last[0]?.performSave()) { true }.also { last[0] = it } }
        CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content = content)
    }
}
```

### Building in the container

- `gradle -p apps/pc --max-workers=1 -Pmd.noGoogle compileKotlin test` leaves out Google's repository and the `androidx.*` files. It compiles all
  the shared and PC code, and runs the tests that draw nothing. `ui` tests are skipped with that property, and it refuses to package.
- Several downloads at once make Maven Central answer 404 now and then, and Gradle remembers it: use one worker, and `--refresh-dependencies` after a miss.
- Screens and packages are run in CI. Images are read as base64 in the job log.

### CI

| Job | On a branch | Pull request into `main`, `main`, manual run |
|---|---|---|
| `android` | `android/`, `shared/` or `bridge/` changed. Adds the comparison of screenshots | yes |
| `pc-linux`: native library, all JVM and screen tests under `xvfb-run` | `apps/pc/`, `shared/` or `bridge/` changed | yes |
| `pc-windows` (`windows-2022`): the same tests, package, smoke test, artifact | no | yes |

- `affected.py` gets a `pc` output, tested before the `apps/` rule, so that `apps/pc/` does not rebuild the ImGui app.
- **Windows check from a task branch:** `gh workflow run ci.yml --ref <branch> -f scope=pc-windows`. The new input `scope` is `all` (default) or
  `pc-windows`, which runs that job alone. Do not push while it runs: a run cancels the previous one of the same branch.
- `release` also needs `pc-windows`, and attaches `MuffledDuck-0.1.<run>-windows.zip` next to the APK, with the text of the design.

### Package

`./gradlew createDistributable`, `packageName = "MuffledDuck"`, version `0.1.<run>` (accepted by jpackage), then a zip of the folder. No ProGuard. The
native library goes in through `appResourcesRootDir` (tried). The program finds it with the property `compose.application.resources.dir`.

## The two unknowns: first task

A small app in `apps/pc` with the final plugins and libraries, that draws the phone's spectrum and spectrogram from a made-up signal, 50 spectra a
second. Its spectrum code is a temporary copy in `apps/pc/src/main/kotlin/spike/`, deleted by task 7: the phone's files must not move before the
baseline of task 2. The build files and the CI job stay.

| Measured on `windows-2022` | How | Passes |
|---|---|---|
| Size (AC33) | Bytes of the zip and of the extracted folder. The native library is missing: add 2 MB | at most 120 MB and 300 MB |
| Drawing (AC11) | Packaged app, window 1000 × 640. After 2 s, record for 10 s the time between two calls of `withFrameNanos`. Print number, median, 95th percentile, maximum, `window.renderApi`, number of cores. Three runs with the automatic renderer, one with `SKIKO_RENDER_API=SOFTWARE` | 95th percentile under 33 ms in the median run |
| Starts alone (AC31) | `PATH` reduced to Windows, no `JAVA_HOME`; exit code 0 | starts and closes |

The PM copies the figures here. The runner has no GPU: a pass proves that a processor alone is fast enough, which is the worst case. It does
**not** prove that the Direct3D driver, the screen's refresh rate or a 4K window of the PO's PC behave: that is AC12, by hand. The renderer in use is
written in the log, and `SKIKO_RENDER_API=SOFTWARE` is the way out if a driver misbehaves. A failure on the runner is first repeated once: its cores are shared.

**Result** (2026-12-23, `windows-2022`, no GPU, 2 cores, Direct3D renderer):

| | First run, [51254712928](https://github.com/jeanguychfal/MuffledDuck/actions/runs/51254712928) | Repeat, [51255502279](https://github.com/jeanguychfal/MuffledDuck/actions/runs/51255502279) |
|---|---|---|
| Zip / extracted | 61.3 MB / 132.0 MB: passes | the same |
| 95th percentile, three automatic runs | 32.83, 33.15, 33.31 ms: median run **misses** the limit | 27.78, 27.80, 28.88 ms: passes |
| 95th percentile, software renderer | 35.44 ms | 28.25 ms |
| Median gap, automatic | 16.9 to 18.1 ms | 16.3 to 16.4 ms |
| Starts alone | exit code 0, 4 of 4 | exit code 0, 4 of 4 |

Size passes with a wide margin. Drawing passes on the one repeat allowed above, with a thin margin, and without the load of the C++ analysis. The work
goes on. The check stays a measurement: after task 7 the frame times are printed by `pc-windows` but do not fail it, so that a busy runner cannot
block a release. AC12, on the PO's PC, decides.

**The finished app** (2026-12-23, `windows-2022`, no GPU, 4 cores, the spike run again on the same kind of machine):

| | Spike, [51255502279](https://github.com/jeanguychfal/MuffledDuck/actions/runs/51255502279) again | Finished app, [51412021168](https://github.com/jeanguychfal/MuffledDuck/actions/runs/51412021168) |
|---|---|---|
| Zip / extracted | 61.3 MB / 132.0 MB | 62.1 MB / 133.1 MB: passes |
| Median gap, automatic | 16.3 ms | 30.6 to 30.8 ms, 31.1 ms on the Tuner |
| 95th percentile, median run | 28.1 ms | 31.7 ms: passes, with a thin margin |
| 95th percentile, software renderer | 28.2 ms | 107 ms |

Without a graphics card, the finished app draws about 32 frames per second, half of the spike's rate. The cause was not looked for. If AC12 shows
jerks on the PO's PC, start there.

## Phone baseline (AC1, AC3)

Taken by task 2, before anything moves, on the current code.

- `android/app/src/test/screenshots.sha256`: the hash of each screenshot. The `android` job runs `sha256sum -c` on it after the tests. Screenshots
  are added first for what has none: ⚙ sheet, help texts and test tone in Settings, recording strip, both notices, microphone banner, Tuner in French
  (decimal comma). The version line is kept out of the pictures.
- `android/app/src/test/resources/v1/settings.preferences_pb`: a settings file written by the current code, with no default value in it. A JVM test
  reads it through `DataStoreSettingsStore`.
- **Recordings folder:** `RecordingLifecycleTest` already fixes its name. It runs the whole app on the emulator and looks for the takes in the
  literal `filesDir/recordings`. That literal must not change, nor become a constant shared with the app. It runs in full CI runs only.
- After this task, no line of `screenshots.sha256` changes in this feature. If a new Java on the runner changes all of them, run the job on
  `main` first: the same change there proves it.

## Tests

| Where | What |
|---|---|
| `android` job | Existing tests; only `RecordBannerTest` changes (two `R.` constants in a `Tool`), and imports. Hashes. `phrase()` for each formatted text in English and French |
| `apps/pc`, no screen | The controllers through the shared fakes; what ADR 0007 lists |
| `apps/pc`, with `ui-test-junit4` 1.7.3 | Each tab opens; screenshots at 1000 × 640, 360 × 480, 1920 × 1000; layout table; typed name kept across a resize; PC texts, and none with the whole word "phone" in any case (`\bphone\b`: "microphone" passes); piano: press, slide, release outside |

## Consequences

- A new screen is one file in `shared/`. Shared code cannot call `android.*`: the PC build fails, also in the container.
- Moving to a Multiplatform module later is a change of build files, since the code is already in one folder.
- **Assumption:** `kotlin.srcDir` of a folder outside the project works with the Android plugin; task 3 shows it.
- **Assumption:** the tests of the Compose 1.7.3 desktop run under `xvfb-run` on the runner; the container cannot show it.
- CI gets one more Windows job on each pull request (time unknown, measured by task 1).

## Tasks

One developer at a time, in this order. `A/` = `android/app/src/main/java/com/muffledduck/app/`, `S/` = `shared/src/main/kotlin/com/muffledduck/app/`,
`F/` = `shared/src/testFixtures/kotlin/com/muffledduck/app/`, `P/` = `apps/pc/src/main/kotlin/com/muffledduck/app/`, `PT/` =
`apps/pc/src/test/kotlin/com/muffledduck/app/`, `AT/` = `android/app/src/test/java/com/muffledduck/app/`. "Move" keeps the path after the package.

**1 Spike.** Gradle build, drawing and size on Windows, `scope` input, `pc-linux` and `pc-windows` jobs, `pc` output. Needs nothing.
- Create `apps/pc/settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `src/main/kotlin/spike/{Main,SpectrumCopy}.kt`
- Change `.github/workflows/ci.yml`, `scripts/ci/affected.py`, `.gitignore`

**2 Baseline.** Extra screenshots, hashes, old settings file. Needs nothing.
- Create `android/app/src/test/screenshots.sha256`, `android/app/src/test/resources/v1/settings.preferences_pb`, `AT/settings/SettingsFileTest.kt`
- Change `AT/ui/ScreenshotTest.kt`, `.github/workflows/ci.yml`

**3 Shared logic.** Move the Kotlin that draws nothing. Needs 1, 2.
- Move `A/` to `S/`: `AudioEngine`, `HeldNotes`, `NativeAudioEngine`, `Note`, `PianoLayout`; `audio/{AudioController,NativeTunerEngine,PitchHistory,SpectrumHistory,TunerEngine}`;
  `model/*`; `record/{CallMonitor,FilePlayer,PlaybackController,RecordController,RecorderEngine,Recording,RecordingNames,RecordingStore}`; `settings/Settings` (all `.kt`)
- Split `A/audio/FrameClocks.kt` into `A/audio/VsyncFrameClock.kt` and `S/audio/IntervalFrameClock.kt`
- Create `S/RecordWiring.kt`, `S/PianoStyle.kt`, `A/NativeLibrary.kt`, `P/NativeLibrary.kt`
- Move `AT/fakes/{FakeEngines,FakeRecording}.kt` to `F/fakes/`. Create `PT/SharedLogicTest.kt` (a take through the fakes, on the PC build)
- Change `A/MuffledDuckApplication.kt`, `A/PianoView.kt`, `android/app/build.gradle.kts`, `apps/pc/build.gradle.kts`, `scripts/ci/affected.py`

**4 Shared screens.** Needs 3.
- Move `A/ui/**` to `S/ui/`. Create `S/ui/{Phrases,ToolIcons,AppPlatform}.kt`
- Create `A/ui/MuffledDuckApp.kt`, and in both `A/` and `P/`: `ui/spectrum/PixelImage.kt`, `ui/piano/PianoKeyboardView.kt`
- Change `A/MuffledDuckApplication.kt`, `A/MainActivity.kt`, `A/PianoView.kt` (its description), `android/app/src/main/res/values/strings.xml`; delete `res/drawable/ic_tool_*.xml`
- Move `AT/ui/TestApp.kt` to `F/ui/`. Change `AT/ui/RecordBannerTest.kt`. Create `AT/ui/PhraseTest.kt`, `PT/ui/{Screens,PianoKeyboard}Test.kt`
- Change `apps/pc/build.gradle.kts` (`ui-test-junit4`)

**5 `bridge/` library.** Portable `TunerHost`, tone and clip; the phone uses it. Needs 3.
- Move `TunerHost.{hpp,cpp}` and `JniBridge.cpp` from `android/app/src/main/cpp/` to `bridge/include/muffledduck/bridge/`, `bridge/src/`, `bridge/jni/`
- Create `bridge/CMakeLists.txt`, `bridge/include/muffledduck/bridge/{ILog,IToneOutput,ToneRenderer,ClipRenderer}.hpp`, `bridge/src/{ToneRenderer,ClipRenderer}.cpp`,
  `bridge/jni/JniPlatform.hpp`, `audio/include/muffledduck/audio/IAudioRenderer.hpp`, `tests/bridge/{TunerHost,ToneRenderer,ClipRenderer}Test.cpp`
- Change in `android/app/src/main/cpp/`: `AudioEngine.{hpp,cpp}`, `CMakeLists.txt`; create `JniPlatformAndroid.cpp`
- Change `CMakeLists.txt`, `audio/CMakeLists.txt`, `tests/CMakeLists.txt`, `scripts/ci/affected.py`

**6 PC native library.** Needs 5.
- Create `audio/include/muffledduck/audio/MiniaudioOutput.hpp`, `audio/src/MiniaudioOutput.cpp`, `apps/pc/native/{CMakeLists.txt,JniPlatformPc.cpp,PcJni.cpp,PcShell.hpp,WindowsShell.cpp,LinuxShell.cpp}`,
  `P/pc/PcNative.kt`, `PT/pc/NativeLibraryTest.kt`, `tests/engine/MiniaudioOutputTest.cpp`
- Change `CMakeLists.txt`, `audio/CMakeLists.txt`, `audio/src/MiniaudioCaptureSource.cpp`, `tests/CMakeLists.txt`, `apps/pc/build.gradle.kts`, `.github/workflows/ci.yml`

**7 PC window.** Tuner, Spectrum, Piano, Settings with the real engine, **Try again**, `--report`. Needs 4, 6.
- Create `P/pc/{Main,PcOptions,PcApp,PcWindow,KeepStateAcrossLayouts,PcTexts,PcLoop,FileSettingsStore,LogFile,Report}.kt`,
  `PT/pc/{PcOptions,PcWindow,PcTexts,PcLoop,FileSettingsStore,LogFile}Test.kt`
- Change `S/audio/AudioController.kt`, `S/ui/AppShell.kt`, `AT/audio/AudioControllerTest.kt`, `apps/pc/build.gradle.kts`, `.github/workflows/ci.yml` (`--report` with the tone); delete `spike/`

**8 PC recordings.** Needs 7.
- Create `P/pc/{PcFilePlayer,FolderSharer,PcFolders,Closing,SingleInstance}.kt`, `PT/pc/{PcFilePlayer,FolderSharer,PcFolders,Closing,SingleInstance,PcRecording}Test.kt`
- Change `P/pc/{Main,PcApp,PcWindow,PcLoop,PcOptions,Report}.kt`, `PT/pc/PcLoopTest.kt`, `S/record/RecordController.kt`, `AT/record/RecordControllerTest.kt`

**9 Delivery.** Smoke tests of recording, icon, zip in the release, release text. Needs 8.
- Create `apps/pc/icon.ico`, `scripts/pc/smoke-test.ps1`
- Change `.github/workflows/ci.yml`, `apps/pc/build.gradle.kts`, `docs/ARCHITECTURE.md`, `docs/TESTING_ON_PC.md`, `docs/PIPELINE.md`, `README.md`

Tasks 1 and 2 share only `ci.yml`; 4 and 5 share no file. A full manual CI run follows tasks 5 and 9, for the emulator.

| Criterion | Tasks | Criterion | Tasks | Criterion | Tasks | Criterion | Tasks |
|---|---|---|---|---|---|---|---|
| AC1 | 2, 3, 4 | AC11 | 1 | AC21 | 6, 7 | AC31 | 1, 6, 9 |
| AC2 | 3, 4, 5 | AC12 | 7, by hand | AC22 | 6, 7, 8 | AC32 | 9, by hand |
| AC3 | 2, 3 | AC13 | 4 | AC23 | 8 | AC33 | 1, 9 |
| AC4 | 3, 4, 5 | AC14 | 7 | AC24 | 6, 8 | AC34 | 9 |
| AC5 | 3, 4 | AC15 | 6, 8 | AC25 | 8 | AC35 | 8, 9 |
| AC6 | 4, 7 | AC16 | 8, by hand | AC26 | 6, 8, 9 | AC36 | 5, 7, 8 |
| AC7 | 7 | AC17 | 7, 8 | AC27 | 6, 7 | AC37 | 1, 3, 6 |
| AC8 | 4, 7 | AC18 | 8, 9 | AC28 | 7 | AC38 | 5, 6, 8 |
| AC9 | 7 | AC19 | 8 | AC29 | 6, 8 | | |
| AC10 | 7, by hand | AC20 | 8 | AC30 | 6, 8 | | |

Sources: metadata of [Material 3 1.7.3](https://repo.maven.apache.org/maven2/org/jetbrains/compose/material3/material3/1.7.3/) and
[Foundation 1.7.3](https://repo.maven.apache.org/maven2/org/jetbrains/compose/foundation/foundation/1.7.3/); CI runs 51249759773, 51248607713 and
51207862232 for the screenshots.
