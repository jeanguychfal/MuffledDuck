# 0005: The app owns the take; playback uses Android's player; Android code sits behind four interfaces

- **Status:** Proposed
- **Date:** 2026-12-22
- **Feature:** 001-record-audio
- **Design doc:** [001-record-audio](../design/001-record-audio.md)

The Kotlin side of recording. [ADR 0004](0004-take-recorder.md) covers the path from the microphone to the file.
The [answers to T1 to T9](#answers-to-t1-to-t9) and the [design review](#design-review) are at the end.

## Context

- A take must survive rotation and tab changes, and must be saved on every interruption.
- Android 8.0 (API 26) to today. The APK is only built by CI, and the emulator tests only run on pull requests into `main`
  and on manual runs ([ADR 0001](0001-ci-scope.md)).
- The screens move to shared Compose right after ([ADR 0002](0002-shared-ui-compose.md)). The PC app will run on a Java
  runtime, so `java.io.File`, `java.time` and coroutines are portable. `android.*` is not.

## Options

**Playback**

| Option | For | Against |
|---|---|---|
| **Android `MediaPlayer`, behind `FilePlayer`** | In the platform; streams from the file; position and seek included | The PC needs another implementation |
| Our own Oboe path | One code for the phone and the PC; needed later to mix | A reader thread, a ring, seek, rate conversion and an end-of-file protocol: about as much work as the recorder, for a feature that only plays one file |
| Media3 ExoPlayer | Handles focus and headphones by itself | A framework, for two callbacks we can write |

**Knowing that a call or another app took the microphone**

| Option | For | Against |
|---|---|---|
| **Ask Android 4 times a second, and count digital zeros** | Same code on every version, no permission, testable with a fake | Up to 250 ms late |
| Callbacks (`AudioRecordingCallback`, `OnModeChangedListener`) | Immediate | The mode listener needs Android 12, so polling is needed anyway |
| Find our own stream by its audio session id | Exact | Oboe warns that asking for a session id may raise the latency, which the tuner needs low |
| Digital zeros alone | No Android code | A muted or missing microphone also gives zeros, as in the CI emulator |

**Who owns the take**

| Option | For | Against |
|---|---|---|
| **Controllers created once in `MuffledDuckApplication`** | The pattern of `AudioController`; rotation cannot touch them | None for this scope |
| `ViewModel` | Common on Android | Tied to one Activity; not used here |
| Foreground service | Survives screen off | Screen-off recording is out of scope |

## Decision

### Ownership and threads

```
MuffledDuckApplication creates once
  AudioController      existing: opens and closes the microphone
  RecordTools
    TakeController     state machine of a take, meter, notices     uses RecorderEngine, MicMonitor
    PlaybackController one recording at a time                     uses FilePlayer
    RecordingLibrary   the list, rename, delete, recovery          uses RecordingStore, WavFiles
    RecordingSharer    share sheet
    RecordNotices      queue of messages, shown by the shell
```

- Decisions run on the main thread. Everything that opens the microphone or finishes a take runs on the existing
  `audio-control` thread, **the same dispatcher instance as `AudioController`**. Its order gives the guarantees: the
  microphone is open before a take starts, and the take is finished before the microphone closes.
- File operations of the list run on a single `recordings` thread. `RecordingStore` methods are `@Synchronized`.
- `TakeController.pollOnce()` runs once per display frame off the UI thread, like `AudioController.pollOnce()`.

### `AudioController` changes

- `AudioNeed.InputLevel`: keeps the microphone open for the meter. The tuner analysis runs too; its cost is that of the
  Tuner tab. The permission banner covers this need.
- `setInputHold(InputHold)`: `None` (as today) · `KeepOpen` (recording: the microphone stays open whatever the tab, and
  `setInput` is ignored) · `Closed` (playing). Background always closes the microphone.
- If the native stream reports `isRunning == false` for 1 s while it should run, `status.error` shows its error. Today a
  stream that dies stays "running" for the app.

### A take

| From | Event | Action |
|---|---|---|
| Idle | Record | Close playback, `KeepOpen`, state `Starting`. Then on `audio-control`, in order: refuse if the microphone is busy (below); wait until 500 ms after playback last sounded; `store.newTake()`; `engine.startTake()` |
| Starting | `numFrames > 0`, and not (some capture silenced and only zeros so far) | State `Recording`: only now does the button show **Stop** (AC2) |
| Starting | Refused, or `startTake()` false, or the take ended with 0 frames | `finishTake()`, `discard()`, `InputHold.None`, state `Idle`, notice (below) |
| Recording, or Starting with frames already kept | Stop, or any line of [Interruptions](#interruptions) | State `Saving`. On `audio-control`: `finishTake()`, then `store.commit()`, or `discard()` if there are 0 frames |
| Saving | The refreshed list is published | State `Idle`, `InputHold.None`, notice if needed. **Record** is enabled only now |

**Microphone busy:** in a call, or some capture silenced by Android **and** `zeroTailFrames` of 0.5 s or more. It is checked on the
tap, and again every 250 ms while `Starting`: just after playback the microphone has not yet delivered 0.5 s, so a silenced start
stays in `Starting` until sound arrives or the 0.5 s are reached. No silent take is ever saved this way (AC40).

**Notice of a failed start.** Microphone busy: `StartFailed(MicrophoneBusy)`. No sound for 2 s, file not created, or any other end:
`StartFailed(Failed)`. App left: a `TakeEnded` notice with `LeftApp` and `NothingSaved`. If `numFrames > 0` when the take ends,
it is an ordinary take, even if the state was still `Starting`; the only exception is a busy microphone with nothing but zeros.

**The wait after playback** counts from the moment the player closed or paused, so it overlaps the reopening of the microphone and is
skipped for a playback paused earlier. 500 ms covers most Bluetooth speakers (assumption); it is the parameter `playbackTailMs`.

- Going to the background calls `RecordTools.setForeground(false)` **before** `AudioController.setForeground(false)`.
- The elapsed time is `numFrames / sampleRate`, so it always matches the file.
- Meter: `20 * log10(peak)`. It rises at once and falls at 20 dB per second. *Too loud* is `peak >= 0.999`.

### Interruptions

`MicMonitor.snapshot()` is read every 250 ms during a take. The take ends when:

| Condition | Notice | Android versions |
|---|---|---|
| Audio mode is in call or in communication (or their redirected forms). Ringing does not count | Other app | All |
| Some capture on the phone is silenced by Android **and** our input has been digital zeros for 0.5 s | Other app | 10 and later. Before, Android refuses the microphone to the second app |
| The set of wired and USB inputs differs from the start | Microphone changed | All |
| The engine says `InputChanged` or `InputLost` | Microphone changed | All |

Bluetooth inputs are ignored: connecting one does not change the microphone in use.

### Files

- Folder: `filesDir/recordings`. A take is written as `<name>.wav.part` and renamed to `<name>.wav` when complete. A `.part`
  file at startup is therefore an interrupted take. It becomes `<name>.wav`, or `<name> (2).wav` if the name is taken: a rename
  never overwrites. Its modification time is kept.
- What becomes of a take, at the end of a recording and at startup:

  | Case | File | Outcome in the notice |
  |---|---|---|
  | Complete, or repaired | `.wav`, in the list | `Saved` |
  | 0 frames | Deleted | `NothingSaved` |
  | End of a recording: header not written and `repair()` fails, or the rename fails | Stays `.part`, not in the list | `Postponed`: "It will be recovered the next time the app starts." |
  | Startup: `repair()` fails | Renamed to `.wav` all the same. The list shows its length if `info()` can read it, otherwise "Cannot be read" | `Saved`, or `Unreadable` |
  | Startup: the rename fails | Stays `.part`; tried again at the next start | `Postponed` |

- Names of `.part` files count as taken for a new take.
- Record is disabled until this recovery is done, so a new take is never mistaken for an old one.
- Order: modification time, newest first. A rename does not change it.
- Space left: `(usableSpace - 50 MB) / 144,000` seconds. MB means 1,000,000 bytes, as in the sizes shown.
  Under 100 MB free, Record is disabled (`RecordBlock.Space`). The space is read again every 5 s and after a delete.

### Playback

- `MediaPlayer` with `USAGE_MEDIA`, prepared off the main thread.
- Focus: `AUDIOFOCUS_GAIN` with `setWillPauseWhenDucked(true)`, on the main thread. Any loss pauses and nothing resumes it. If
  Android refuses focus, it does not play and the row shows `PlaybackProblem.InCall`. If the file cannot be opened or fails while
  playing, the player closes and the row shows `CannotPlay`. Both reopen the microphone and keep **▶**, to try again.
- Headphones: a receiver for `ACTION_AUDIO_BECOMING_NOISY`, registered only while playing.
- The microphone closes on play and reopens on pause, if the Record tab is visible.

### Notices

`RecordNotices` is one queue for ended takes, failed starts, and failed renames and deletes. The shell shows the first one, on any
tab, until **OK**. While a take is starting, running or being saved, the strip has priority and notices wait, so **Stop** is always
reachable. A new `StartFailed` replaces a waiting one.

### Screen on, sharing, permission

- `MuffledDuckApp` gets `onKeepScreenOn: (Boolean) -> Unit`, like `onLayoutChanged`. `MainActivity` sets the window flag. The
  permission already uses such a callback.
- Sharing uses `FileProvider` (in `androidx.core`, already a dependency), limited to the recordings folder, type `audio/wav`.
  The other app reads our file and makes its own copy, so no space is used here.
- No new dependency and no new permission in the release app.

## API

New package `com.muffledduck.app.record`. Only the classes marked *Android* may import `android.*`.

### Interfaces to native and Android code

```kotlin
/** Implemented by NativeTunerEngine, on the same native object as TunerEngine: one stream, one owner. */
interface RecorderEngine {
    /** audio-control thread. The file is created. False: see [takeError]. */
    fun startTake(file: File, limits: TakeLimits): Boolean
    /** audio-control thread. Blocks until the file is complete. */
    fun finishTake(): TakeResult
    /** Any thread, never blocks. */
    fun takeStatus(): TakeStatus
    /** Largest |sample| since the last call, 0..1 or more. One caller: the poll loop. */
    fun takePeak(): Float
    val takeError: String
}

enum class TakeEnd { None, Stopped, InputChanged, InputLost, LimitReached, LowSpace, WriteFailed }  // order of the C++ enum
// maxSeconds: default pending the Product Owner, 4 h (proposed) or 6 h. The notice's text takes the hours from it.
data class TakeLimits(val maxSeconds: Double = 4 * 3600.0, val minFreeBytes: Long = 50_000_000, val inputTimeoutSeconds: Double = 2.0)
data class TakeStatus(
    val active: Boolean = false, val end: TakeEnd = TakeEnd.None, val numFrames: Long = 0,
    val lostFrames: Long = 0, val zeroTailFrames: Long = 0, val sampleRate: Double = 0.0,
)
data class TakeResult(
    val end: TakeEnd = TakeEnd.None, val numFrames: Long = 0, val lostFrames: Long = 0,
    val sampleRate: Double = 0.0, val fileComplete: Boolean = false,
)

/** io::readWavInfo and io::repairWav. Any background thread. Implementation: NativeWavFiles. */
interface WavFiles {
    /** Null if the file cannot be read. */
    fun info(file: File): WavInfo?
    /** Frames in the repaired file (0 = no sound), or null if it could not be repaired. */
    fun repair(file: File): Long?
}
data class WavInfo(val sampleRate: Double, val channels: Int, val bitsPerSample: Int, val numFrames: Long)

/** Android: AndroidMicMonitor. Off the main thread. */
fun interface MicMonitor { fun snapshot(): MicState }
data class MicState(val inCall: Boolean = false, val someCaptureSilenced: Boolean = false, val externalInputs: Set<Int> = emptySet())

/** Android: AndroidFilePlayer. Main thread, except [open]. */
interface FilePlayer {
    interface Listener {
        /** Focus lost or headphones unplugged. The player has already paused. */
        fun onInterrupted()
        fun onFinished()
        /** The file cannot be played further. */
        fun onError()
    }
    /** Background thread; replaces the open file. False if it cannot be played. Paused at 0. */
    fun open(file: File, listener: Listener): Boolean
    /** False if Android refuses audio focus. */
    fun play(): Boolean
    fun pause()
    fun seekTo(positionMs: Long)
    val positionMs: Long
    val durationMs: Long
    /** Silent when it returns. Safe to repeat. */
    fun close()
}

/** Android: AndroidRecordingSharer. */
fun interface RecordingSharer { fun share(recording: Recording) }
```

### Portable classes

```kotlin
data class Recording(val name: String, val file: File, val sizeBytes: Long, val modifiedMs: Long, /** Null = cannot be read. */ val durationMs: Long?)
enum class NameProblem { Empty, ForbiddenCharacter, TooLong, AlreadyUsed }

/** Pure functions: the default name, and the rules of the design's table. */
object RecordingNames {
    fun defaultName(start: LocalDateTime, taken: Set<String>): String
    /** Trims, and removes a typed ".wav". */
    fun clean(typed: String): String
    /** [taken]: the other recordings. Control characters count as forbidden. */
    fun problem(typed: String, taken: Collection<String>): NameProblem?
}

/** The folder. Blocking: never on the main thread. Failures are returned, not thrown. */
class RecordingStore(private val folder: File, private val wav: WavFiles) {
    class PendingTake(val name: String, val partFile: File)
    data class Recovered(val outcome: TakeOutcome, val name: String, val durationMs: Long = 0)
    fun recover(): List<Recovered>      // once, at startup, before list(); one entry per .part file
    fun list(): List<Recording>         // newest first; .part files are left out
    fun newTake(start: LocalDateTime): PendingTake
    /** Repairs first if not [fileComplete]. Null: kept as .part, outcome Postponed. */
    fun commit(take: PendingTake, fileComplete: Boolean): Recording?
    fun discard(take: PendingTake)
    fun rename(recording: Recording, newName: String): Boolean  // never overwrites
    fun delete(recording: Recording): Boolean                   // true if the file is gone
    fun freeBytes(): Long
}

class RecordingLibrary(/* store, notices, scope, ioDispatcher, postToMain */) {
    val recordings: StateFlow<List<Recording>?>   // null until recovery is done
    fun start()                                   // recovers, posts the notices, reads the list
    fun refresh(onDone: () -> Unit = {})          // onDone: main thread, once the new list is published
    // Both read the list again, whatever the result, and post FileActionFailed on failure.
    fun rename(recording: Recording, newName: String)
    fun delete(recording: Recording)
}

enum class PlaybackProblem { InCall, CannotPlay }
data class PlaybackState(
    val recording: Recording? = null, val playing: Boolean = false, val positionMs: Long = 0, val durationMs: Long = 0,
    /** Shown in the row of [recording]. Cleared by the next play() and by close(). */
    val problem: PlaybackProblem? = null,
)
class PlaybackController(/* player, audio, clock, scope, ioDispatcher, postToMain */) {
    val state: StateFlow<PlaybackState>           // position updated 10 times a second while playing
    /** When playback last made sound, on the injected clock; null if never. */
    val lastSoundNanos: Long?
    fun play(recording: Recording)
    fun pause()
    fun seekTo(positionMs: Long)
    /** Stops and forgets the recording. */
    fun close()
}

enum class TakePhase { Idle, Starting, Recording, Saving }
enum class RecordBlock { Loading, Permission, Microphone, Space }
enum class StopReason { LeftApp, OtherApp, MicrophoneChanged, LowSpace, WriteFailed, TimeLimit, Interrupted }
enum class TakeOutcome { Saved, NothingSaved, Postponed, Unreadable }
enum class StartProblem { MicrophoneBusy, Failed }
enum class FileAction { Rename, Delete }

sealed interface RecordNotice {
    /** [reason] null: a normal stop that lost sound or could not be completed. */
    data class TakeEnded(
        val reason: StopReason?, val outcome: TakeOutcome, val name: String, val lostMs: Long = 0, val recoveredMs: Long = 0,
    ) : RecordNotice
    data class StartFailed(val problem: StartProblem) : RecordNotice
    data class FileActionFailed(val action: FileAction, val name: String) : RecordNotice
}
/** The queue. Main thread. */
class RecordNotices {
    val current: StateFlow<RecordNotice?>
    fun post(notice: RecordNotice)
    fun dismiss()
}

data class TakeState(
    val phase: TakePhase = TakePhase.Idle, val elapsedSeconds: Int = 0, val block: RecordBlock? = RecordBlock.Loading,
    /** Only when under 30 minutes. */
    val spaceLeftSeconds: Long? = null,
)
/** Separate from TakeState, so the 60 updates per second only redraw the meter. Null level = microphone off. */
data class LevelState(val levelDb: Float? = null, val tooLoud: Boolean = false)

class TakeController(
    /* engine, monitor, store, library, playback, notices, audio, clock, scope, engineDispatcher, postToMain, */
    val limits: TakeLimits, /* playbackTailMs = 500 */
) {
    val state: StateFlow<TakeState>
    val level: StateFlow<LevelState>
    fun record()
    fun stop()
    fun pollOnce(nowNanos: Long)   // tests call it with their own clock
}

/** What ToolContext gives to the screens, as `context.record`. */
class RecordTools(
    val takes: TakeController, val playback: PlaybackController, val library: RecordingLibrary,
    val notices: RecordNotices, val sharer: RecordingSharer,
) {
    /** Called by the shell with the visible tool. A rotation repeats the same value and changes nothing. */
    fun setTabVisible(visible: Boolean)    // true: InputSource.Microphone; false: pause playback
    fun setForeground(value: Boolean)      // false: end the take, pause playback
    // The screens use these, not the library: they first close the playback of that recording. Ignored unless Idle.
    fun rename(recording: Recording, newName: String)
    fun delete(recording: Recording)
}
```

### Native side (`android/app/src/main/cpp`)

`TunerHost` gets `engine::TakeRecorder m_recorder`, declared **before** `engine::TunerService m_service{&m_recorder}` so that it is
destroyed after it. Its take methods do not lock `m_mutex`, which can be held while a stream opens. Status and result go
through one `LongArray`: active, end, numFrames, lostFrames, zeroTailFrames, sample rate, fileComplete.

File paths cross JNI as UTF-8 **byte arrays**. `GetStringUTFChars` gives *modified* UTF-8, which breaks names that contain
an emoji. No C++ exception crosses JNI.

## Tests

| Where | What |
|---|---|
| **PC (C++)** | Everything about the file and the take: [ADR 0004](0004-take-recorder.md#tests) |
| **JVM, plain** | Names (every row of the table). Store in a temporary folder: every line of the outcome table, collisions, rename, unreadable file. Every line of the take and interruption tables, with fake engine, monitor and clock. Playback rules, focus refused, open and mid-file errors. Failed rename and delete: notice, and the list read again. Notice queue. `AudioController`: one `startCount` through Record, all tabs and back. Meter: a steady -18 dB peak shows -18 ± 1 dB |
| **JVM, Robolectric** | Screen states, strip, every notice text and row message, notices, dialogs across recreation (`StateRestorationTester`), disabled actions, spoken labels. Screenshots at the usual sizes, and at 360 × 640 and 640 × 360 dp |
| **CI emulator (Android 14)** | See below |
| **By hand on the phone** | See below |

Emulator (manual CI run on the feature branch after parts 4, 8 and 13, then the pull request):

- Record the built-in 440 Hz test tone for 3 s through JNI: the length matches, and `droppedSamples` and `lostFrames` are 0.
- Copy the `.part` file during a take and recover the copy (AC14).
- Real app: record, rotate, visit every tab, stop: `startCount` unchanged, one file, length within 1 s of the time shown (AC3).
- Home during a take: saved, with the notice.
- `AudioManager.setMode(MODE_IN_COMMUNICATION)` from the test ends the take (AC12), and set before the tap refuses the start (AC40). It needs `MODIFY_AUDIO_SETTINGS`, declared
  in `src/debug/AndroidManifest.xml` only.
- `MediaPlayer` opens and seeks in a 1-hour 24-bit file within 1 s (AC28).

By hand, before the merge into `main`: refused call, answered call, voice message app during a take, headset with and without
a microphone, headphones unplugged while playing, power button, force stop during a take, share to two apps, 1-hour take,
no playback sound at the start of a take, from the phone's speaker and from a
Bluetooth speaker (AC25). Record during a call and while a voice message app holds the microphone (AC40). Memory (`adb shell dumpsys
meminfo`) after 1 minute and after 1 hour of a take (AC4). **On an Android 8 phone or emulator: play a 24-bit recording** (AC42), and
change the headset during a take. Play and share a file over 2 GB, if the 6-hour limit is chosen. The log line "input started"
also gives the reopening time (T8).

## Parts that can be built in parallel

Interfaces first. One developer at a time takes them in this order; *Needs* shows what could overlap. New Kotlin files are in
`record/` or `ui/record/`, with a test beside them.

| Part | Content | Files | Needs |
|---|---|---|---|
| 1 | Streaming WAV writer, info, repair | `io/` (`WavStreamWriter`, `WavInfo`, `WavFormat.hpp`, `WavFile.cpp`, CMake), `tests/io/WavStreamWriterTest.cpp`, `tests/CMakeLists.txt` | |
| 2 | `SplitSink`, `TunerService` tap, `TakeRecorder` | `audio/` (`SplitSink.hpp`, CMake), `engine/` (`TakeRecorder`, `TunerService`, CMake), `tests/engine/TakeRecorderTest.cpp`, `tests/CMakeLists.txt` | 1 |
| 3 | Kotlin interfaces, data classes, `RecordingNames`, `RecordNotices`, fakes | `record/RecorderEngine.kt`, `WavFiles.kt`, `MicMonitor.kt`, `FilePlayer.kt`, `Recording.kt`, `RecordingNames.kt`, `RecordNotices.kt`; test `fakes/FakeRecording.kt` | |
| 4 | JNI; overrun count (`getXRunCount`) logged when the input closes | `cpp/TunerHost.*`, `cpp/OboeInputSource.cpp`, `cpp/JniBridge.cpp`, `cpp/CMakeLists.txt`, `NativeTunerEngine.kt`, `record/NativeWavFiles.kt`; `androidTest/NativeRecorderTest.kt` | 2, 3 |
| 5 | Store and library, with failed renames and deletes | `record/RecordingStore.kt`, `RecordingLibrary.kt` | 3 |
| 6 | Microphone hold, level need, dead stream | `audio/AudioController.kt`, `AudioControllerTest.kt`, `FakeEngines.kt` | |
| 7 | Playback rules and problems | `record/PlaybackController.kt` | 3, 6 |
| 8 | Android adapters | `record/AndroidFilePlayer.kt`, `AndroidMicMonitor.kt`, `AndroidRecordingSharer.kt`, `res/xml/recording_paths.xml`, both manifests; `androidTest/AndroidFilePlayerTest.kt` | 3 |
| 9 | Take state machine, failed starts, meter | `record/TakeController.kt`, `RecordTools.kt` | 5, 6, 7 |
| 10 | Wiring, strip, notices, screen on, banner text per tool, Input disabled | `MuffledDuckApplication.kt`, `MainActivity.kt`, `ui/AppShell.kt`, `ui/Tool.kt`, `ui/settings/SettingsTool.kt`, `ui/record/RecordBanner.kt`, `strings.xml`, `TestApp.kt` | 4, 8, 9 |
| 11 | Record tab: meter, button, both layouts | `ui/record/RecordTool.kt`, `LevelMeter.kt`, `ui/ToolRegistry.kt`, icon, `strings.xml`, `AppShellTest.kt`, `ScreenshotTest.kt` | 10 |
| 12 | List, playing row and its messages, menu, dialogs | `ui/record/RecordingList.kt`, `RecordingDialogs.kt`, `RecordTool.kt`, `strings.xml` | 11 |
| 13 | Whole-app device tests, emulator screenshots, `ARCHITECTURE.md` | `androidTest/RecordingLifecycleTest.kt`, `scripts/android/emulator-screenshots.sh`, `docs/ARCHITECTURE.md` | 12 |

Parts 1, 3 and 6 share no file. Neither do 4, 5 and 8, once 2 and 3 are merged.

| Criteria | Parts |
|---|---|
| AC1 to AC4 | 2, 5, 6, 9, 11 |
| AC5, AC6 | 1, 2 |
| AC7 to AC9 | 6, 9, 10 |
| AC10 to AC13 | 2, 8, 9, 10 |
| AC14, AC43 | 1, 5, 10 |
| AC15 to AC19 | 2, 9, 10, 11 |
| AC20, AC21 | 2, 9, 11 |
| AC22 | 6, 10, 11 |
| AC23 to AC28, AC42 | 7, 8, 9, 10, 12 |
| AC29, AC30, AC44 | 3, 5, 10, 12 |
| AC31, AC32, AC34 to AC36 | 5, 9, 12 |
| AC33, AC39 | 3, 8, 10 |
| AC37, AC38 | 11, 12 |
| AC40, AC41 | 2, 9, 10 |

## Answers to T1 to T9

- **T1: yes.** One stream feeds the file, the meter, the tuner and the spectrum, and stays open on every tab during a take.
- **T2: yes** for calls, on every version, through the audio mode. For another app: Android 10 and later through the silenced
  flag; before that, Android refuses the microphone to the second app. The take ends within 1 s.
- **T3:** the file is only appended to and repaired from its length at the next start. After a kill about 0.1 s is lost;
  after a power loss, about 2 s. So 5 s is a safe maximum.
- **T4:** 24-bit PCM, 48 kHz, mono: 8.64 MB per minute, as in the design. Android documents only 8 and 16-bit WAV
  playback, but its WAV reader accepts 24-bit (read in the source of an Android 14 derivative). Android 8 is an
  assumption; if a phone refuses, the length still shows (our own reader finds it) and the row says that this phone cannot play it (AC42).
- **T5: keep *VoiceRecognition*.** Android asks makers for no noise reduction and a roughly flat response from 100 Hz to 4 kHz
  on it. *Unprocessed* may be very quiet, and acts like the default source where it is missing. *Mic* leaves the
  processing to the maker. It also avoids reopening the stream between tabs.
- **T6: yes, normally.** Finishing takes milliseconds, and Android 14 freezes an app 10 s after it goes to the background. If
  it is killed first, the take is recovered.
- **T7: yes.** The take ends, and the stream reopens for the meter. Headphones without a microphone do not match our own rule,
  but Android may still close the stream when they are plugged in; the take then ends. Not documented: test by hand.
- **T8: unknown for the Galaxy A17.** Assumption: 0.1 to 0.5 s. The button reads **Starting…** meanwhile, and nothing played
  after it shows **Stop** is lost. Every opening is already logged with its duration.
- **T9:** every limit is a parameter and every Android fact is behind an interface, so all cases run on the PC or the JVM. See
  [Tests](#tests).

## Design review

Settled with the designer in round 2. The design doc holds the texts.

| Architect's objection | Result |
|---|---|
| 1. Sound that Android drops before the app gets it cannot be measured | Accepted. The notice covers our own buffer only (AC19); the log has Android's overruns |
| 2. 6 hours is a 3.1 GB file, and some programs may fail above 2.1 GB (assumption). 4 hours is 2.07 GB | Designer agrees. **Pending the Product Owner.** Only the default of `TakeLimits.maxSeconds` depends on it |
| 3. The notice is lost if Android closes the app after saving | Accepted (AC10) |
| 4. Up to about 0.7 s after Home can be in the take (delay noted in `AppLifecycleTest`) | Accepted |
| 5. A refused start needs a message | Text added (AC40) |
| 6. The time between the tap and **Stop** needs a look | **Starting…**, disabled (AC2) |

| Designer's objection | Change here |
|---|---|
| 1. A `.part` file that cannot be repaired was invisible (AC43) | It is renamed and listed at startup. `TakeOutcome` tells `NothingSaved` from `Postponed` and `Unreadable` |
| 2. No value for a failed start (AC40, AC41) | `RecordNotice.StartFailed`, kept apart from `StopReason` because no take existed |
| 3. A silenced microphone was not checked at the start (AC40) | Checked on the tap and while `Starting` |
| 4. Playback problems were not reported (AC42) | `PlaybackState.problem`; T4 corrected |
| 5. Failed rename and delete were not reported (AC44) | `RecordNotice.FileActionFailed` |
| 6. 150 ms is short for Bluetooth speakers (AC25) | 500 ms, counted from the end of the sound |

One text is missing in the design: the notice of an interrupted take that cannot be repaired. Proposed: "The last recording was
interrupted and cannot be read. It is in the list as *name*."

## Consequences

- The Record screen, its controllers and the store contain no `android.*` import, apart from resources. For the PC, the four
  Android classes and the two native ones need a counterpart, nothing else.
- Two controllers now poll once per frame. The Record tab also runs the pitch analysis for nothing visible; if the
  battery cost matters, a flag can skip it.
- The tab bar reaches 5 tools, the limit noted in `ToolRegistry`. The next tool needs another navigation.
- **Assumptions to check by hand:** 500 ms is enough for a speaker, Bluetooth included, to go quiet; `MediaPlayer` handles files over 2 GB;
  a take on Android 8.0, whose OpenSL ES streams never report a device change, is covered by the wired and USB rule.

Sources: [sharing audio input](https://developer.android.com/media/platform/sharing-audio-input),
[`isClientSilenced`](https://developer.android.com/reference/android/media/AudioRecordingConfiguration),
[audio focus](https://developer.android.com/media/optimize/audio-focus),
[supported formats](https://developer.android.com/media/platform/supported-formats),
[WAV reader source](https://raw.githubusercontent.com/LineageOS/android_frameworks_av/lineage-21.0/media/module/extractors/wav/WAVExtractor.cpp),
[Oboe disconnects](https://github.com/google/oboe/wiki/TechNote_Disconnect),
[Oboe presets and session id](https://raw.githubusercontent.com/google/oboe/main/include/oboe/Definitions.h).
Seen only as search summaries, not read in full: the [recording requirements](https://source.android.com/docs/core/audio/implement-pre-processing)
(T5) and the [app freezer](https://source.android.com/docs/core/perf/cached-apps-freezer) (T6).
