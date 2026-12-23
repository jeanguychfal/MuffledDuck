# 0005: The app owns the take; playback uses Android's player; Android code sits behind interfaces

- **Status:** Accepted (Product Owner, 2026-12-22). Amended the same day at their request: silent leave, [error log](#error-log)
- **Date:** 2026-12-22
- **Feature:** 001-record-audio
- **Design doc:** [001-record-audio](../design/001-record-audio.md)

The Kotlin side. [ADR 0004](0004-take-recorder.md) covers the path from the microphone to the file.

## Context

- A take survives rotation and tab changes, and is saved on every interruption.
- Android 8.0 (API 26) to today. Only CI builds the APK. Its emulator tests run on pull requests into `main` and on manual runs
  ([ADR 0001](0001-ci-scope.md)).
- The screens move to shared Compose right after ([ADR 0002](0002-shared-ui-compose.md)). The PC app will run on a Java runtime, so
  `java.io.File`, `java.time` and coroutines are portable. `android.*` is not.

## Options

**Playback**

| Option | For | Against |
|---|---|---|
| **Android `MediaPlayer`, behind `FilePlayer`** | In the platform; streams from the file; position and seek included | The PC needs another implementation |
| Our own Oboe path | One code for both; needed later to mix | About as much work as the recorder, to play one file |
| Media3 ExoPlayer | Handles focus and headphones | A framework, for two callbacks |

**Detecting a call**

| Option | For | Against |
|---|---|---|
| **Read the audio mode 4 times a second** | Every version, no permission, easy to fake | Up to 250 ms late |
| `OnModeChangedListener` | Immediate | Needs Android 12, so polling is needed anyway |

**Who owns the take:** controllers created once in `MuffledDuckApplication`, like `AudioController`. A `ViewModel` is tied to one Activity, and
a foreground service only helps with the screen off, which is out of scope.

## Decision

### Classes and threads

```
MuffledDuckApplication creates once
  AudioController       existing: opens and closes the microphone
  RecordController      the take, the meter, the list, the notice       uses RecorderEngine, CallMonitor, RecordingStore
    PlaybackController  one recording at a time                         uses FilePlayer
```

- Decisions run on the main thread. **Every blocking call** (microphone, take, files, opening the player) runs on the existing
  `audio-control` thread, through the same dispatcher instance as `AudioController`. Its order replaces locks: recovery comes before the first
  take, the microphone opens before a take starts, and the take is finished before the microphone closes.
- `RecordController.pollOnce()` runs once per display frame off the UI thread, like `AudioController.pollOnce()`.

### `AudioController` changes

- `AudioNeed.InputLevel` keeps the microphone open for the meter, and counts for the permission banner. The tuner analysis runs too.
- `setInputHold(InputHold)`: `None` (as today) · `KeepOpen` (a take: the microphone stays open on every tab, and `setInput` is
  ignored) · `Closed` (playing). Background always closes the microphone.
- `KeepOpen` also reopens a stream that has died (`tuner.isRunning` is false), so that **Record** can be tried again (AC41).

### A take

| From | Event | Action |
|---|---|---|
| Idle | Record | Clear the notice, `Starting`, close playback, `KeepOpen`. On `audio-control`: check for a call and for 50 MB free; if playback was open, wait 500 ms so that the speaker is quiet; `store.newTake()`; `startTake()` |
| Starting | Refused, or the take ended without sound | `finishTake()`, `store.discard()`, `Idle`. Notice `CouldNotStart`, unless the user left the app |
| Starting | First sound received (elapsed over 0) | `Recording`: only now does the button show **Stop** (AC2) |
| Recording | Stop, app left, call, or the engine ended the take | `Saving`. On `audio-control`: `finishTake()`, `store.commit()`, read the list. Then `Idle` and `InputHold.None` |
| Recording | The same, but no sound was kept (the first write failed) | As above, with `store.discard()` instead of `commit()`. Notice `CouldNotStart`, unless the user left the app |

- Notice `StoppedEarly(name)`: when the take ended for any reason but **Stop**, or when the last write failed.
- If the user left the app first, the take gives **no notice at all**, even when its last write failed (AC45). The log has it.
- The call check runs every 250 ms while starting and recording. In call and in communication count, with their redirected forms;
  ringing does not.
- Leaving the app calls `RecordController.setForeground(false)` **before** `AudioController.setForeground(false)`.
- The elapsed time is the sound kept so far, so it matches the file.
- Meter: `20 * log10(peak)`, rising at once and falling at 20 dB per second. *Too loud* is `peak >= 0.999`.

### Files

- Folder `filesDir/recordings`. A take is written as `<name>.wav.part`, and renamed `<name>.wav` when it ends.
- Startup: each `.part` file is an interrupted take. It has a complete header already ([ADR 0004](0004-take-recorder.md)), so recovery is a
  rename, with the same notice. Without sound, it is deleted. If it cannot be read, it is renamed too, and listed without a
  length and without a notice (AC36, AC45).
- No rename overwrites a file: a name in use, `.part` files included, gets ` (2)`, ` (3)`...
- The list is read again after every take, rename and delete, so it shows the real state. Newest first, by modification time.

### Playback

- `MediaPlayer` with `USAGE_MEDIA`. Focus: `AUDIOFOCUS_GAIN` with `setWillPauseWhenDucked(true)`. Any loss pauses, and nothing resumes. A
  receiver for `ACTION_AUDIO_BECOMING_NOISY`, registered only while playing, handles headphones.
- The microphone closes on play. It reopens on pause, or when playback fails.
- Focus refused (a call), or a file that cannot be opened: `failed`, and the row says "Cannot be played now."

### Screen on and sharing

- `MuffledDuckApp` gets `onKeepScreenOn: (Boolean) -> Unit`, like `onLayoutChanged`. `MainActivity` sets the window flag.
- Sharing: `FileProvider` (in `androidx.core`, already a dependency), limited to the recordings folder, type `audio/wav`.
- No new dependency, and no new permission in the release app.

### Error log

Every handled error writes one line to logcat, tag `MuffledDuck`, where its cause is known. No file, no upload, no screen.

- **Kotlin:** `RecordingStore`, `RecordController` and `AndroidFilePlayer` take `log: (String) -> Unit = {}`, as `AudioController` does.
  `MuffledDuckApplication` gives all of them the same function. **C++:** `__android_log_print`, in the JNI library only.
- **Content:** what failed, and the cause: exception, error code or free space. **Never a recording's name or path**: names are the user's
  words, and a log can be shared in a bug report. Exception messages contain the path, so it is replaced by `<file>`.
- **Never** on the audio thread, nor in what runs once per frame (`pollOnce`, `takeElapsedMs`, `takePeak`).

| Where | Line |
|---|---|
| `RecordController.save()` | One for every take: why it ended (stop, left the app, call, engine, or refused: call / free space / engine), the `TakeResult`, whether it was saved, and the free MB |
| `RecordingStore` | A rename or delete that failed, a folder that cannot be created or read, a rename refused with its `NameProblem`, an exception while reading a length. Recovery, if it found something: how many kept, how many without sound |
| `AndroidFilePlayer` | Open: the exception. `onError`: both codes. Audio focus refused: the result |
| `TunerHost.wavDurationMs()` | The `WavError`. A damaged file writes it each time the list is read |
| `JniBridge.cpp`, `orFallback` | The name of the call and the exception's message |

`TakeRecorder` does not say why a file could not be created or written. The free space covers the likely cause, a full disk, so the C++
libraries do not change.

## API

New package `com.muffledduck.app.record`. Only the `Android*` classes import `android.*`.

```kotlin
/** Implemented by NativeTunerEngine, on the same native object as TunerEngine: one stream, one owner. */
interface RecorderEngine {
    /** audio-control thread. False: the file could not be created, or there is no input. */
    fun startTake(file: File, maxSeconds: Double): Boolean
    /** audio-control thread. Blocks until everything is in the file. */
    fun finishTake(): TakeResult
    /** Any thread. Sound kept so far, rounded up; 0 = none yet; null = no take, or it ended by itself. */
    fun takeElapsedMs(): Long?
    /** Largest |sample| since the last call. One caller: the poll loop. */
    fun takePeak(): Float
    /** audio-control thread. Null if the file cannot be read. */
    fun wavDurationMs(file: File): Long?
}
/** EndedEarly: there is sound, but the take ended by itself or its last write failed. */
enum class TakeResult { NoSound, Saved, EndedEarly }

/** Android: AndroidCallMonitor. Any thread. */
fun interface CallMonitor { fun inCall(): Boolean }

/** Android: AndroidFilePlayer. Main thread, except [open]. */
interface FilePlayer {
    /**
     * audio-control thread; replaces the open file, paused at 0. False if it cannot be played.
     * [onStopped], main thread: it paused by itself (at the end, back at 0; focus lost; headphones unplugged), or failed.
     */
    fun open(file: File, onStopped: (failed: Boolean) -> Unit): Boolean
    /** False if Android refuses audio focus. */
    fun play(): Boolean
    fun pause()
    fun seekTo(positionMs: Long)
    val positionMs: Long
    val durationMs: Long
    fun close()
}

/** Android: AndroidRecordingSharer. Main thread. */
fun interface RecordingSharer { fun share(recording: Recording) }

data class Recording(val name: String, val file: File, val sizeBytes: Long, /** Null = cannot be read. */ val durationMs: Long?)

enum class NameProblem { Empty, Forbidden, AlreadyUsed }
/** Pure functions: the naming rules of the design. */
object RecordingNames {
    const val MAX_LENGTH = 60
    fun defaultName(start: LocalDateTime, taken: Collection<String>): String
    fun clean(typed: String): String   // trims, removes ".wav"
    fun problem(typed: String, others: Collection<String>): NameProblem?
}

/** The folder. Blocking: audio-control thread only. Portable. Never throws. */
class RecordingStore(private val folder: File, private val durationMs: (File) -> Long?, private val log: (String) -> Unit = {}) {
    class PendingTake(val name: String, val partFile: File)
    fun recover(): List<Recording>     // once, before anything else: the interrupted takes, now in the list
    fun list(): List<Recording>
    fun newTake(start: LocalDateTime): PendingTake
    fun commit(take: PendingTake): Recording?   // null: stays .part, recovered at the next start
    fun discard(take: PendingTake)
    fun rename(recording: Recording, newName: String)   // nothing happens if the name is in use
    fun delete(recording: Recording)
    fun freeBytes(): Long
}

data class PlaybackState(
    val recording: Recording? = null, val playing: Boolean = false, val positionMs: Long = 0, val durationMs: Long = 0,
    val failed: Boolean = false,
)
class PlaybackController(/* player, audio, scope, engineDispatcher, postToMain */) {
    val state: StateFlow<PlaybackState>   // position updated 10 times a second while playing
    fun play(recording: Recording)
    fun pause()
    fun seekTo(positionMs: Long)
    /** Stops and forgets the recording. True if one was open. */
    fun close(): Boolean
}

enum class TakePhase { Idle, Starting, Recording, Saving }
sealed interface RecordNotice {
    data class StoppedEarly(val name: String) : RecordNotice
    data object CouldNotStart : RecordNotice
}
data class RecordState(val phase: TakePhase = TakePhase.Idle, val elapsedSeconds: Int = 0, val notice: RecordNotice? = null)
/** Apart from RecordState, so that 60 updates per second only redraw the meter. Null level = microphone off. */
data class LevelState(val levelDb: Float? = null, val tooLoud: Boolean = false)

/** What ToolContext gives to the screens, as `context.record`. */
class RecordController(
    /* engine, store, calls, audio, scope, engineDispatcher, postToMain, clock, maxSeconds = 1800, playbackTailMs = 500, log = {}, */
    val playback: PlaybackController, val sharer: RecordingSharer,
) {
    val state: StateFlow<RecordState>
    val level: StateFlow<LevelState>
    val recordings: StateFlow<List<Recording>?>   // null until read once
    fun start()                          // at app start: recover, then read the list
    fun record()
    fun stop()
    fun dismissNotice()
    fun rename(recording: Recording, newName: String)   // these two close its playback first, and are ignored unless Idle
    fun delete(recording: Recording)
    /** From the shell. A rotation repeats the same value and changes nothing. */
    fun setTabVisible(visible: Boolean)  // true: InputSource.Microphone; false: pause playback
    fun setForeground(value: Boolean)    // false: end the take, pause playback
    fun pollOnce(nowNanos: Long)
}
```

**Record** is disabled when `phase` is not `Idle`, or when `AudioController.status` needs the permission or has an error.

**Native side.** `TunerHost` gets `engine::TakeRecorder m_recorder`, declared **before** `engine::TunerService m_service{&m_recorder}` so that it is
destroyed after it. Its take methods do not lock `m_mutex`, which can be held while a stream opens. It logs each `TakeEnd`. File
paths cross JNI as UTF-8 **byte arrays**: `GetStringUTFChars` gives *modified* UTF-8, which breaks names with an emoji. No C++
exception crosses JNI.

## Tests

| Where | What |
|---|---|
| **PC (C++)** | The file and the take: [ADR 0004](0004-take-recorder.md#tests) |
| **JVM** | Names. Store in a temporary folder: recovery with sound, without, and unreadable; collisions; rename. Every line of the take table, with fakes. The error log: a line per case of `RecordController` and `RecordingStore`, none with a recording's name. Playback rules. `AudioController`: one `startCount` through Record, all tabs and back; a dead stream reopens. Meter: a steady -18 dB peak shows -18 ± 1 dB |
| **JVM, Robolectric** | Screen states, strip, notices, dialogs across recreation, disabled actions, spoken labels. Screenshots, also at 360 × 640 and 640 × 360 dp |
| **CI emulator (Android 14)** | Record the 440 Hz test tone for 3 s through JNI: right length, right pitch, `droppedSamples` 0. Copy the `.part` file during a take and recover it (AC14). `MediaPlayer` opens and seeks in a 24-bit file. Record, rotate, visit every tab, stop: same `startCount`, one file, length within 1 s. Home during a take: in the list. `setMode(MODE_IN_COMMUNICATION)` ends a take and refuses a start; it needs `MODIFY_AUDIO_SETTINGS`, in `src/debug/AndroidManifest.xml` only |

**By hand on the phone**, before the merge into `main`:

- A call refused, then a call answered, during a take. **Record** during a call.
- A headset with a microphone, then headphones without one, plugged in during a take. Headphones unplugged while playing.
- Power button, and force stop, during a take.
- **Record** while playing, on the phone's speaker and on a Bluetooth speaker: nothing of it is in the take.
- Share to two apps.
- If an Android 8 phone or emulator is at hand: play a 24-bit recording.

## Parts that can be built in parallel

Interfaces first, in this order for one developer. New Kotlin files are in `record/` or `ui/record/`, each with its test.

| Part | Content | Files | Needs |
|---|---|---|---|
| 1 | Growing WAV file, duration | `io/` (`WavAppender`, `WavFile`, CMake), `tests/io/WavAppenderTest.cpp`, `WavFileTest.cpp`, `tests/CMakeLists.txt` | |
| 2 | `SplitSink`, `TunerService` tap, `TakeRecorder` | `audio/` (`SplitSink.hpp`, CMake), `engine/` (`TakeRecorder`, `TunerService`, CMake), `tests/engine/TakeRecorderTest.cpp`, `tests/CMakeLists.txt` | 1 |
| 3 | Kotlin interfaces and data, names, store, fakes | `record/RecorderEngine.kt`, `CallMonitor.kt`, `FilePlayer.kt`, `Recording.kt` (with `RecordingSharer`), `RecordingNames.kt`, `RecordingStore.kt`; test `fakes/FakeRecording.kt` | |
| 4 | JNI and the Android classes | `cpp/TunerHost.*`, `cpp/JniBridge.cpp`, `audio/NativeTunerEngine.kt`, `record/AndroidCallMonitor.kt`, `AndroidFilePlayer.kt`, `AndroidRecordingSharer.kt`, `res/xml/recording_paths.xml`, main and debug manifests; `androidTest/NativeRecorderTest.kt`, `AndroidFilePlayerTest.kt` | 2, 3 |
| 5 | Microphone hold and level need; playback rules | `audio/AudioController.kt`, `AudioControllerTest.kt`, `FakeEngines.kt`, `record/PlaybackController.kt` | 3 |
| 6 | The take, meter, list and notice | `record/RecordController.kt` | 5 |
| 7 | Wiring, strip, notice, screen on, banner text, Input disabled | `MuffledDuckApplication.kt`, `MainActivity.kt`, `ui/AppShell.kt`, `ui/Tool.kt`, `ui/settings/SettingsTool.kt`, `ui/record/RecordBanner.kt`, `strings.xml`, `TestApp.kt` | 4, 6 |
| 8 | Record tab: meter, button, list, playing row, both layouts | `ui/record/RecordTool.kt`, `LevelMeter.kt`, `RecordingList.kt`, `ui/ToolRegistry.kt`, icon, `strings.xml`, `AppShellTest.kt`, `ScreenshotTest.kt` | 7 |
| 9 | Row menu and dialogs; whole-app device test; `ARCHITECTURE.md` | `ui/record/RecordingDialogs.kt`, `RecordingList.kt`, `strings.xml`, `androidTest/RecordingLifecycleTest.kt`, `scripts/android/emulator-screenshots.sh`, `docs/ARCHITECTURE.md` | 8 |

Parts 1 and 3 share no file. Neither do 4 and 5. CI is started by hand on the feature branch after parts 4 and 9, for the emulator tests.

| Criteria | Parts |
|---|---|
| AC1, AC20, AC21 | 2, 5, 6, 8 |
| AC2, AC3 | 2, 3, 6, 8 |
| AC4 to AC6 | 1, 2 |
| AC7 to AC9 | 5, 6, 7 |
| AC10 to AC13, AC15, AC17, AC45 | 2, 4, 6, 7 |
| AC14, AC36 | 1, 3, 6, 8 |
| AC22 | 5, 7, 8 |
| AC23 to AC27, AC42 | 4, 5, 6, 7, 8 |
| AC29 | 3 |
| AC30 to AC32, AC34, AC35 | 3, 6, 8, 9 |
| AC33, AC39 | 3, 4, 7, 9 |
| AC37, AC38 | 7, 8, 9 |
| AC41 | 2, 5, 6, 7 |

## Answers to T1 to T9

- **T1: yes.** One stream feeds the file, the meter, the tuner and the spectrum, on every tab.
- **T2: yes for calls**, phone and internet, on every version, within about 0.3 s. Another app that takes the microphone without a
  call is not detected: from Android 10 the take then holds silence. It is rare, since opening that app ends the take.
- **T3:** the file is complete after every write, twice a second. About 0.5 s is lost at worst, so 5 s is a safe promise.
- **T4:** 24-bit PCM, 48 kHz, mono, 8.64 MB per minute. Android documents only 8 and 16-bit WAV playback, but its reader accepts 24-bit
  (read in the source of an Android 14 derivative). Android 8 is an assumption.
- **T5: keep *VoiceRecognition*.** Android asks makers for no noise reduction and a roughly flat response from 100 Hz to 4 kHz on it.
  *Unprocessed* may be very quiet, and acts like the default source where it is missing.
- **T6: yes, normally.** Finishing is one last write, and Android 14 freezes an app 10 s after it goes to the background. If the app is
  killed first, the take is recovered.
- **T7: yes.** The take ends and the stream reopens for the meter. On Android 8.0, and some versions of 9 and 10, Android does not report the
  change: the take goes on with the new microphone, or ends when no sound comes for 2 s. Headphones without a microphone: not
  documented, test by hand.
- **T8:** unknown for the Galaxy A17; 0.1 to 0.5 s assumed. The button reads **Starting…** meanwhile. Every opening is logged with its duration.
- **T9:** limits are parameters, and calls and playback are behind interfaces, so the rare cases run on the PC or the JVM.

## Design review

- Takes last a few minutes (Product Owner), so space display, loss counters, silence detection and detailed notices were dropped.
- The take can include up to about 1 s after Home: Android reports leaving late, to tell it from a rotation. Accepted.
- An app that wrongly leaves the phone in call mode blocks **Record**, with the "could not start" notice. Accepted.
- No disagreement is left.

## Consequences

- For the PC, `CallMonitor`, `FilePlayer`, `RecordingSharer` and the JNI library need a counterpart. The rest is portable, apart from
  resources.
- The Record tab also runs the pitch analysis, for nothing visible. A flag can skip it if the battery cost matters.
- The tab bar reaches 5 tools, the limit noted in `ToolRegistry`. The next tool needs another navigation.
- **Assumption:** 500 ms is enough for a speaker, Bluetooth included, to go quiet.

Sources: [sharing audio input](https://developer.android.com/media/platform/sharing-audio-input),
[audio focus](https://developer.android.com/media/optimize/audio-focus),
[supported formats](https://developer.android.com/media/platform/supported-formats),
[WAV reader source](https://raw.githubusercontent.com/LineageOS/android_frameworks_av/lineage-21.0/media/module/extractors/wav/WAVExtractor.cpp),
[Oboe disconnects](https://github.com/google/oboe/wiki/TechNote_Disconnect),
[Oboe presets](https://raw.githubusercontent.com/google/oboe/main/include/oboe/Definitions.h).
Seen only as search summaries: the [recording requirements](https://source.android.com/docs/core/audio/implement-pre-processing) (T5) and
the [app freezer](https://source.android.com/docs/core/perf/cached-apps-freezer) (T6).
