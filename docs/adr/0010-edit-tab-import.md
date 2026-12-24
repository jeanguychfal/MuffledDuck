# 0010: Imports are decoded by miniaudio on both apps, on a background thread

- **Status:** Accepted, 2026-12-24
- **Date:** 2026-12-23
- **Feature:** 004-edit-tab-import, on the same branch and pull request as 003
- **Design doc:** [004-edit-tab-import](../design/004-edit-tab-import.md)
- **Partly replaced by [0012](0012-tracks-as-data.md#what-changes-in-earlier-adrs):** an import can run while sounds are open, and what **Edit** does with open sounds. The import itself, the tabs and the pickers are still right

The import, the sixth tab, and a take while the editor is open. The editor stays as in [ADR 0009](0009-editor-in-the-app.md), except the
[points below](#what-changes-in-adr-0009). The [task list](#tasks) is at the end.

## Context

- `miniaudio` 0.11.26 is in the project, for the PC's sound only: one header, downloaded by CMake with a hash, public domain or MIT-0. It also holds decoders for
  WAV, MP3 and FLAC, which we switch off (`MA_NO_DECODING`). The phone's build does not compile it.
- For Android's own decoders, Google promises only 8 and 16-bit WAV, and FLAC up to 48 kHz in mono or stereo
  ([supported formats](https://developer.android.com/media/platform/supported-formats)). The design wants 24-bit and float WAV, exactly.
- The Product Owner wants the same formats on both apps: WAV, MP3 and FLAC. Others may come later.
- `audio-control` runs one task at a time: a take cannot start while something else holds it.
- `RecordingStore` already has `.wav.saving`: deleted at the next start without a notice, renamed at the end.

**Measured in the container** (x86-64, `-O2`; a throwaway program with miniaudio's decoder and our `WavAppender`, 1 s of sound per step):

| Sound | Decode, mix and write | Sync | Longest step | Memory of the whole process |
|---|---|---|---|---|
| MP3, 4 min, stereo, 320 kbit/s | 0.33 to 0.41 s | 0.02 s | 5 ms | 4.5 MB |
| FLAC, 4 min, stereo | 0.32 s | 0.02 s | 3 ms | 4.5 MB |
| MP3, 30 min, stereo | 3.1 s | 0.14 s | 3 ms | 4.4 MB |
| WAV, 30 min, stereo, 24-bit, 518 MB | 1.1 s | 0.12 s | 2 ms | 4.5 MB |

- Mono 16 and 24-bit WAV: all samples identical. Stereo: at most 0.5 step of 24-bit from the exact average.
- The length is known before decoding, also for an MP3 that does not state it (3 ms for 4 minutes: the frames are counted).
- Files that are not sound (pictures, text, an archive, random bytes, an M4A, an OGG) are refused.
  miniaudio alone takes some programs and data files for MP3, and the [90% rule](#a-part-is-missing) does not refuse them all (20 of 1502 system files were imported as
  noise). So a file is only decoded as MP3 if, after any zero bytes, it starts with "ID3", or with a layer III frame header that the next frame follows.
- Files with a missing part: an MP3 and a FLAC cut to 93% still state their whole length, so what is missing is known. For a WAV cut to 95%, miniaudio gives the corrected length
  (9.5 s) and our own `readLayout` finds the one in the header (10 s).
- Size in a library with only the decoders: 0.23 MB per processor type.

## Options

| Question | Chosen | Rejected |
|---|---|---|
| Decoder | **miniaudio, on both apps.** Same result everywhere, 24-bit exact, tested in the container and on Windows | Android's decoders on the phone: a separate reader for WAV, results that differ by phone, tests only on the emulator. FFmpeg: large, LGPL, a build of its own for each system |
| Reading the chosen file on the phone | **Copy it to the app's cache first**, then decode a normal file | Decoding from the `Uri`: a cloud file may be a pipe, and miniaudio has to go back in the file. Both ways would be needed |
| Thread | **`Dispatchers.IO`**; only the choice of the partial file and the final rename run on `audio-control` | All on `audio-control`: **Record** waits, up to a minute on a slow phone. A single import thread: one stuck cloud file would block the next import |
| Cancel | **Kotlin asks for one step at a time**, 1 s of sound, and looks at a flag between two | A callback or an atomic across JNI |
| The picker | **A `LocalPickSound` function given by each platform** around `AppShell` | A `SystemBack`-like function in the tab: rotating changes the layout, and the phone then loses the answer of a picker that was open |
| Types in the phone's picker | **All files; a wrong one is refused after the choice** | `audio/*`: hides a valid file whose source gives no type or a vague one, such as `application/octet-stream`. A list of types: never complete |
| How a tool changes the tab | **`LocalOpenTool`, given by the shell**, which holds the selected tab | The selected tab in a controller: it would have to be saved and restored by hand after Android stops the app |
| Tight rail | **Material's rail with lower items** | Our own rail; scrolling; hiding the names |

## Decision

```
PickedSound ─► ImportController ──► ImportEngine (NativeImportEngine: JNI) ─► bridge::SoundImport ─► io::WavAppender
(phone: Uri      │   state, cancel        io::openSoundFile (miniaudio): WAV, MP3, FLAC ┘  mono, limits
 PC: file)       │
                 ├── RecordingStore       "import-N.wav.saving", rename
                 └── onImported ─► RecordController: the list, then editor.open(copy) if nothing is missing
```

### One import

| # | Thread | What |
|---|---|---|
| 1 | Main | State *Importing*, without a name or progress |
| 2 | `Dispatchers.IO` | Asks the file's name, which can take time with a cloud app, and shows it |
| 3 | `audio-control` | `store.newImport(name)`: the partial file, `import-N.wav.saving`, which no other import shares, not even a cancelled one that still writes. Always after the clean-up of the app's start, which was queued first |
| 4 | `Dispatchers.IO` | Copies the file if it is not a local one (**the bar moves without a value**), then `step()` until `Done` (0 to 100%) |
| 5 | Main | If still wanted: *Adding*. From here it cannot be stopped, and **Cancel** is disabled; it takes milliseconds |
| 6 | `audio-control` | `commit` (rename), `list()`, or `discard` after a failure or a cancel |
| 7 | Main | The new list and *Idle*. **Complete:** `editor.open(copy)`, which does nothing if a take has started. **A part is missing:** `partlyRead` is set, and the editor stays closed |

- **Cancel**: the main thread gives the import up **at once** (its number is no longer the current one) and calls `picked.cancel()`. The worker sees
  it at the next step or block of 64 KB, closes its files, and `discard` runs on `audio-control`. If a cloud app does not answer, the user does not wait: only a
  file in the cache stays until it answers, or until the next start. The next import has its own thread and its own cache file.
- **Every end is posted to the main thread with the import's number.** One that is not current changes no state. This is what `EditController` does.
- **Too long**: refused before decoding when the file states more than 1860 s, otherwise when the 1861st second arrives. The partial file is deleted.
- **Progress**: published when the whole percent changes, so at most 101 times.
- **Closing the PC window**: nothing changes in `Closing`. The process ends during a step; `.saving` is deleted at the next start.
- **Phone in the background**: it goes on. Recent Android versions may freeze the app: the import then waits, and goes on when the user returns.
- **Screen**: it stays on during an import (one more condition in `KeepScreenOn`, and in `PcLoop` for the PC), as a phone that locks itself could stop a long one.

### Sound

- `openSoundFile` looks at the content, never at the name.
- Mono: the average of all channels, in `double`. `WavAppender` already cuts at the maximum and turns NaN into silence.
- **A new format** is a new `ISoundStream` in `io/`, chosen in `openSoundFile`; if it needs the system's decoder, its class stays with that app and JNI hands it to `SoundImport`.
  Nothing else in the import knows the formats, except the texts. Nothing is built for this now.

### A part is missing

miniaudio does not report damage, the sound just ends early: a FLAC with 400 bad bytes gave 86 s of 240. So `SoundImport` compares, at the end, what was read with
`expectedFrames()`. The rule is there once, for every format. The first line that fits counts:

| Read | Result |
|---|---|
| Missing at most 0.5 s | `Done`, `partlyRead()` is empty |
| Missing more than 0.5 s, at least 90% read | `Done`, `partlyRead()` gives both lengths. An MP3 with 100 KB of bad bytes: 237.5 s of 240 |
| Less than 90% read | `NotASound` |
| No stated length | `Done`: it cannot be known |

- **Sounds under 5 s:** 0.5 s can be more than 10% of them. The first line wins, so they are kept without a message, as the design says.
- A `SoundError` in the middle counts as the end of the sound if a length is stated; otherwise the file is refused, since it is known to be damaged but not by how much.
- **WAV:** `openSoundFile` takes the length from the header, with `readLayout`, which gets one more field: the size as written, beside the size present. This covers the
  16-bit, 24-bit and float files that the design promises. For other WAV files `readLayout` refuses the format, and miniaudio's corrected length is used: a missing part is not seen.
- **Not stated**, for a WAV: 0, or 0x7FFFF000 and more when the file holds less. This includes 0xFFFFFFFF, and the "2 GB" that some programs write when they do not know the end.
- **MP3 without a stated length:** miniaudio counts the frames that are there, so a cut is not seen, as the design says.

### The phone's picker

- `MuffledDuckApp` holds `rememberLauncherForActivityResult(OpenDocument())`, with `*/*`. It is above the layouts, so it is the same launcher after
  a rotation, and after Android has killed and restarted the app: the answer then arrives when the screen is back. The selected tab is saved as today.
- **No filter:** pictures and documents show too, and the user may choose one. It is then refused with the text that names the three formats. In exchange, no valid file is hidden, wherever it
  comes from.
- The `Uri` is read at once and never kept, so no lasting permission is needed.
- The copy goes to `cacheDir/import/`, one file per import, deleted at the end of the decoding. The folder is emptied at the app's start. The copy stops when less than
  50 MB would be free: a wrong choice must not fill the phone.
- **Free space** needed for a moment: the source plus the result. 45 MB for a 4-minute song, 0.8 GB for 31 minutes of 24-bit stereo WAV.
- No app to choose files: a log line, nothing else.
- **A second tap while it is open** does nothing: a `remember`ed flag, set by the tap and cleared by the answer, also an empty one, or by a failed start. It is not saved: a screen that
  is created again behind the picker cannot be tapped, and a saved flag could stay set for ever.

### The PC's picker

`java.awt.FileDialog`, the Windows window, with `*.wav;*.mp3;*.flac`: on a PC the ending can be trusted, and typing `*` as the name shows every file. It is modal, but Swing goes on
running the app's tasks. The file is read in place, without a copy. The same flag as on the phone ignores a second click that was already on its way. In tests, `PcContent` gets a function that returns a file.

### A take while the editor is open

| Case | Change |
|---|---|
| `record()` | Refuses only if a take runs. Before anything else: `importer.stopForTake()`, then `editor.setBlocked(true)`. The save of the take ends with `setBlocked(false)` |
| `editor.setBlocked(true)` | Pauses, cancels a playback being prepared, closes the "Discard" question. While blocked, `ready()` gives nothing and `leave()` does nothing, so no command works. `EditState.blocked` disables the buttons and shows the line |
| **Record** during a save, an edit or an undo | No new code: the take's start is queued on `audio-control` behind them. The button reads **Starting…** An outcome that arrives during the take is applied |
| Playing in the list with the editor open | `open()` **no longer** closes the playback. `close()` closes it only if the player holds what the editor opened (`opened`), and `save()` forgets `opened`. Otherwise a save or an import that ends would stop what the user hears in the Record tab. **▶** already writes the preview again if the player holds another file. `PlaybackController` does not change |
| Leaving the Edit tab | The shell calls `editor.pause()` whenever another tool is visible. `setTabVisible` stays the Record tab's, and pauses the list when it is left |
| *Rename*, *Delete* of the open recording | Disabled in the menu, and refused by `RecordController` |
| First screen during a take | `SystemBack {}`: back does nothing there (AC11) |

The Edit tool has no needs, so the microphone and its banner follow without a special case: `editorOpen` in `AppShell` is removed.

### Edit in the menu of the Record tab

`RecordTool` does, in one go on the main thread: `if (record.canEdit()) { openTool("edit"); record.edit(recording) }`.

- **`openTool`** is `LocalOpenTool`. The shell gives the tool's needs to `AudioController` **at once**, then selects the tab. The microphone's closing is therefore queued on `audio-control` before
  the sound's loading, and it does not start in between. The shell's own effect then repeats the same needs, and pauses the playback of the list. `RecordTool` no longer calls `setNeeds`.
- **`canEdit()`** is false during a take, an import or a save. It disables **Edit** in the menu, which follows it while open, and is checked again at the tap: refused, the tab does not change.
- **`edit(recording)`** is also what a row of the first screen calls. It clears the import's message, then `editor.open(recording)`:

| In the editor | `open(recording)` |
|---|---|
| Nothing | Opens it |
| This recording | Nothing |
| Another one, no edits and none being worked out | Closes it, opens the new one |
| Another one, with edits or one being worked out | Keeps `recording` as **requested** and asks the existing question |

- `discard()` closes, then opens the requested recording if there is one. `cancelLeaving()`, `leave()` and `setBlocked(true)` forget it.
- The requested recording is a field of `EditController`, which belongs to the app, beside `askingToDiscard`: both survive a rotation, a resize and a tab change. If Android stops the app, the edits are lost
  anyway, and so is the question.

### Six tabs

- **Rail.** Material needs 28 dp + 6 × 56 = 364 dp at the normal text size. An item can be made lower from outside with `Modifier.height`. If the room, without the system bars, is less than what
  the items need at the user's text size, each gets `(room - 28) / 6`, rounded down, from 48 to 56 dp, and its name has a fixed size of 12 dp on a line of 16 dp.
  Otherwise nothing changes: a rail of 411 dp stays as it is.
- **Checked** with Compose 1.5.12, which has the same measures as the sources of Material 3 1.7.3: at 336 dp, the six items are 51 dp high and end at 332 dp, the same at 100%, 150% and
  200% text. At 316 dp, they are 48 dp. Below 316 dp the last one is cut, as five are today below 308.
- **Test**: a window of 640 × **336** dp gives the rail the same room as 360 dp with a status bar of 24. No need to simulate a bar.
- **Bar.** The smallest name is no longer half of its size but **10 dp**, which is what AC2 asks: 0.42 of the size at 200% text.

## API

```cpp
// io/include/muffledduck/io/SoundStream.hpp. One thread at a time; blocks on the disk; allocates.
namespace muffledduck::io {
class SoundError : public std::runtime_error { using std::runtime_error::runtime_error; };

/// A sound read once, from its start to its end.
class ISoundStream {
public:
    virtual ~ISoundStream() = default;
    [[nodiscard]] virtual std::uint32_t sampleRate() const noexcept = 0;
    [[nodiscard]] virtual std::uint32_t numChannels() const noexcept = 0;
    /// What the file states, even if less is there (WAV: its header). 0: it does not.
    [[nodiscard]] virtual std::uint64_t expectedFrames() const noexcept = 0;
    /// Interleaved, as many whole frames as fit. Returns their number; 0: the end. Throws SoundError: damaged.
    [[nodiscard]] virtual std::size_t read(std::span<float> interleaved) = 0;
};

/// WAV, MP3 or FLAC, by its content. Null: none of these, or not readable. In the target md_io_sound (muffledduck::io_sound).
[[nodiscard]] std::unique_ptr<ISoundStream> openSoundFile(const std::filesystem::path& file);
}

// bridge/include/muffledduck/bridge/SoundImport.hpp. One thread at a time.
namespace muffledduck::bridge {
class SoundImport {
public:
    enum class Step { More, Done, NotASound, TooLong, NotSaved };
    SoundImport(std::unique_ptr<io::ISoundStream> sound, std::filesystem::path target);
    /// Decodes and writes 1 s of sound. Done: complete and synced. After anything but More, the target is closed, and the caller
    /// deletes it unless Done. Throws SoundError (NotASound) or WavError (NotSaved): JNI logs it and returns that step.
    [[nodiscard]] Step step();
    struct PartlyRead { std::uint64_t framesRead; std::uint64_t framesStated; std::uint32_t sampleRate; };
    /// After Done: nothing if the sound is complete, or if its length is not stated.
    [[nodiscard]] std::optional<PartlyRead> partlyRead() const noexcept;
    /// 0 to 1. Nothing if the length is not known.
    [[nodiscard]] std::optional<double> progress() const noexcept;
};
}
```

`SoundImport` refuses (`NotASound`) a rate outside 8 to 192 kHz and less than 0.05 s. The limits shared with `EditHost` become its public constants.

```kotlin
// com.muffledduck.app.edit, in shared/
/** What the user chose. Phone: UriSound. PC: FileSound. */
interface PickedSound {
    val file: File?                    // not null: read in place, and never changed
    fun name(): String?                // with its ending. IO thread, may block. Null: not known
    fun open(): InputStream            // IO thread, may block. Throws IOException. Only if file is null
    fun cancel()                       // any thread: ends open() and a read in progress, as far as the system can
}
enum class ImportStep { More, Done, NotASound, TooLong, NotSaved }           // same order as SoundImport::Step
/** IO thread. Null: not a sound; the reason is logged. */
fun interface ImportEngine { fun open(source: File, target: File): ImportSession? }
interface ImportSession { fun step(): ImportStep; val progress: Float?; val partlyRead: PartlyRead?; fun close() }
data class PartlyRead(val framesRead: Long, val framesStated: Long, val sampleRate: Int)     // shown with editTime()

enum class ImportPhase { Idle, Importing, Adding }
enum class ImportProblem { NotASound, TooLong, NotSaved, RecordingStarted }
data class ImportState(val phase: ImportPhase = Idle, val name: String? = null, val progress: Float? = null,
                       val problem: ImportProblem? = null, val partlyRead: PartlyRead? = null)

/** Created by RecordController, once for the app. Main thread. */
class ImportController(engine, store, copies: File?, scope, engineDispatcher, importDispatcher, postToMain, log,
                       blocked: () -> Boolean,                               // a take runs, or a sound is open
                       onImported: (List<Recording>, toOpen: Recording?) -> Unit) {   // null: a part is missing
    val state: StateFlow<ImportState>
    fun start(sound: PickedSound)      // nothing if one is running, or blocked
    fun cancel()                       // nothing while Adding
    fun stopForTake()                  // cancel(), with the problem RecordingStarted if one was running
    fun clearMessage()                 // problem and partlyRead. By start(), and by the opening of a recording
}

// Changes in existing classes
class EditController {
    val recording: StateFlow<Recording?>                                     // the open one. Replaces isOpen
    internal fun setBlocked(value: Boolean)                                  // replaces blocked
    fun open(recording: Recording)                                           // may ask first, see the table above
}
class EditState { val blocked: Boolean = false }                             // last; when true, canTrim, canCut... are false
class RecordController(/* ... */ importEngine: ImportEngine = ImportEngine { _, _ -> null }, importCopies: File? = null,
                       importDispatcher: CoroutineDispatcher = Dispatchers.IO) {
    val importer: ImportController
    fun canEdit(): Boolean
    fun edit(recording: Recording)                                           // nothing if !canEdit()
}
class RecordingStore { fun newImport(name: String): PendingTake }            // "import-N.wav.saving", its own; commit() finds the free name
object RecordingNames { fun imported(fileName: String?): String }
internal val LocalPickSound: ProvidableCompositionLocal<() -> Unit>          // com.muffledduck.app.ui.edit. Given by each platform
internal val LocalOpenTool: ProvidableCompositionLocal<(id: String) -> Unit> // com.muffledduck.app.ui, Tool.kt. Given by AppShell
```

- `imported`: takes off the ending only if it has 1 to 5 letters or digits with at least one letter, so "2026-12-22 14.30.05" stays whole. Forbidden and
  control characters become "-"; then spaces and dots at both ends go; then the cut to 60, by the existing rule that keeps an emoji whole. Nothing left: "Imported sound".
- **Log:** each failure and its cause; each success with its duration, the seconds of sound, rate and channels. Never a name, a path or a `Uri`: an exception's message
  can hold them, so only its class is written.

## Answers to the designer

| # | Answer |
|---|---|
| 1 | Lower items, 51 dp at 336 dp; names of a fixed size when it is tight; the bar's limit becomes 10 dp. Tested with a window of 336 dp |
| 2 | miniaudio on both apps, for WAV, MP3 and FLAC |
| 3 | `Dispatchers.IO`, by steps of 1 s of sound. Given up at once on the screen; ends carry a number and go through the main thread |
| 4 | The length is nearly always known. Without it, the limit stops the import at 31 minutes |
| 5 | The launcher is above the layouts, so the answer arrives after a restart. The `Uri` is copied at once; a slow source shows a bar without a value |
| 6 | [The table above](#a-take-while-the-editor-is-open). `PlaybackController` does not change |
| 7 | Yes for MP3: 0.4 s here. If the phone is 10 times slower, 4 s |

## Settled with the designer

1. An error stays until the next import or the opening of a recording: watching every tap of the tab would cost more.
2. A missing part is told, never silent, and the editor stays closed: [the rule](#a-part-is-missing).
3. In a tight rail the names do not grow with the text size. At 150% they would need 64 dp each, 412 in all.
4. After **Cancel**, a cloud app that does not answer can keep its temporary copy open longer. The user does not wait.
5. The screen stays on during an import.
6. More formats pass than promised (8-bit and 32-bit WAV, AIFF). Refusing them would need code.
7. **Record** during the final rename keeps the complete import.

**One detail left:** a WAV that states a length of 0, as after a crash of some recorders, is **refused**, not imported: miniaudio reads nothing from it (tested). The user is told, so nothing is
lost silently. To import it, we would have to guess where the sound ends, in a WAV reader of our own. Not worth it.

## Tests

**Test sounds** in `tests/sounds/`: `tone.mp3`, `tone.flac`, 1 s, 440 Hz, stereo; and `long.mp3`, `long.flac`,
8 s, 8 kHz, mono, long enough to miss more than 0.5 s and still have 90%. **85 KB in all**, made once with FFmpeg and committed, with the commands in a `README.md`. No network, no licence
question. WAV files are written by the tests. The cut files are the first 93% and 70% of the bytes of the long ones.

| Where | What |
|---|---|
| **Container and CI, GoogleTest `io`** | `openSoundFile`: MP3 and FLAC give 440 Hz within 1 cent and 1 s within 0.1 s. WAV 16, 24, float, 1, 2 and 6 channels. Refused: text, picture bytes, empty, the first bytes of an M4A and of an OGG. **AC28:** `expectedFrames()` of a WAV cut short is the header's; 0, 0x7FFFF000 and 0xFFFFFFFF give 0; an MP3 and a FLAC cut to 93% state their whole length |
| **The same, `bridge`** | `SoundImport` with a fake stream: mono 16 and 24-bit identical, stereo within 1 step; clipping, NaN; 1860 s passes and one frame more is `TooLong`, with and without a stated length; 0.04 s; rates. **30 minutes: no read asks for more than 1 s** (AC22). Target in a missing folder. **AC28:** missing 0.5 s and one frame more, also in a sound of 1 s; 90% and one frame less; no stated length; an error in the middle with and without one |
| **Container, `pc-linux`, `pc-windows`: `PT/edit/`, no drawing** | `ImportController` with fakes: every row of the tables; cancel in each phase, also with an `open()` that never returns; late ends; a second import; names; nothing with a name in the log. **AC28:** with `partlyRead`, the copy is first in the list and the editor is closed; the message goes with the next import or opening. **AC29:** `PcLoop` keeps the computer awake. `EditController` and `RecordController`: AC6, AC8 to AC13, AC30 to AC32; every row of the table of [Edit in the menu](#edit-in-the-menu-of-the-record-tab), then *Discard* and *Cancel* |
| **The same, real library: `NativeImportTest`** | WAV, MP3, FLAC from start to editor; the same three cut to 93% and 70% (AC28); source unchanged; `/dev/full` or a read-only folder gives `NotSaved`; process ended during an import, then `recover()` |
| **`pc-linux` only: `PT/ui/`** | The first screen in its states, both lengths in the message, **Cancel** disabled while *Adding*, `onKeepScreenOn` during an import (AC29), spoken labels, 1000 × 640 and 360 × 480, no microphone. **Edit** in the menu: tab, question, disabled during an import and a save. **When the sound is loaded, the microphone is off and was not started again**, from an idle list and from one that plays (as in the tests of 003-06); refused, it runs as before. The question and the requested recording survive a resize. Rail at 640 × 336 at 100, 150 and 200% |
| **`Android APK` job, Robolectric** | Six tabs, back, menu, a rotation while the question of **Edit** is open, screenshots, "partly read" included. The picker with a false `ActivityResultRegistry`: two taps start it once, a third after the answer starts it again; with `StateRestorationTester` and a rotation in between. `UriSound` on Robolectric's `ContentResolver`: name, copy, cancel of a blocked read |
| **`android-emulator`, full runs** | The whole app with a `PickedSound` on `tone.mp3` and `tone.flac`: 440 Hz within 1 cent, then edit and save |
| **By hand** | AC23, AC24. The picker with "Don't keep activities" on, and with the app killed behind it |

### Screenshots

The procedure is that of [ADR 0009](0009-editor-in-the-app.md#screenshot-hashes), but 61 of 64 hashes change. Looking is not enough for AC1: a throwaway script takes both sets of
pictures from the job logs, removes the bar (80 dp at the bottom) or the rail (80 dp on the left), and compares the rest pixel by pixel. Its output goes in the dev log.

## What changes in ADR 0009

- The editor is shown by the Edit tool, not by `RecordTool`. `isOpen` becomes `recording`.
- `record()` no longer refuses while the editor is open; `open()` no longer closes the playback, and may replace the sound that is open; `close()` closes only its own playback.
- The microphone section: replaced by "the Edit tool has no needs".

## Consequences

- No new dependency; the phone's build now downloads and compiles miniaudio, without its device part (`MA_NO_DEVICE_IO`). About 0.25 MB more per processor type.
- The settings of miniaudio move from `MiniaudioConfig.hpp` to definitions of its CMake target, so that every user has the same ones.
- A seventh tab does not fit: 7 × 48 + 32 = 368 dp. The Product Owner accepts a hamburger menu that selects a group of features when that happens.
- **Assumptions:** the phone is at most 10 times slower than the container. `Modifier.height` gives the same result in 1.7.3 as in
  1.5.12. The Windows file window filters by `*.wav;*.mp3;*.flac`.

## Tasks

Short names as in [ADR 0009](0009-editor-in-the-app.md#tasks).

```
1 native import   2 six tabs   3 editor and takes     need nothing
3     ─► 4 import logic
1 + 4 ─► 5 real engine
2 + 4 ─► 6 Edit tab
5 + 6 ─► 7 pickers, whole app
```

One developer: 1 to 7 in order. Two: 1 and 2 beside 3 and 4, then 5 beside 6. Parallel tasks share no file.

**1 Native import** (`io`, `bridge`). Needs nothing.
- Create `cmake/miniaudio/{CMakeLists.txt,MiniaudioImplementation.cpp}`, `io/include/muffledduck/io/SoundStream.hpp`, `io/src/SoundFile.cpp`,
  `bridge/include/muffledduck/bridge/SoundImport.hpp`, `bridge/src/SoundImport.cpp`, `tests/io/SoundFileTest.cpp`, `tests/bridge/SoundImportTest.cpp`,
  `tests/sounds/{README.md,tone.mp3,tone.flac,long.mp3,long.flac}`
- Change `CMakeLists.txt`, `io/CMakeLists.txt`, `io/src/WavFormat.hpp`, `audio/CMakeLists.txt`, `audio/src/{MiniaudioCaptureSource,MiniaudioOutput}.cpp`, `bridge/CMakeLists.txt`,
  `bridge/include/muffledduck/bridge/EditHost.hpp`, `bridge/src/EditHost.cpp`, `tests/CMakeLists.txt`, `.gitattributes` (the new endings are binary)
- Delete `audio/src/{MiniaudioConfig.hpp,MiniaudioImplementation.cpp}`

**2 Six tabs in the shell**, and `LocalOpenTool`. Tested with six stand-in tools; five tabs do not change by a pixel. Needs nothing.
- Create `S/ui/RailMetrics.kt` (pure function), `PT/RailMetricsTest.kt`, `PT/ui/SixTabsTest.kt`
- Change `S/ui/{AppShell,Tool}.kt`

**3 Editor and takes** (Kotlin, nothing drawn): blocked, playback, `open` that may ask, `edit`, `canEdit`. Needs nothing. Keeps `isOpen` for task 6 to remove.
- Create `PT/edit/EditorAndTakesTest.kt`
- Change `S/edit/{EditController,EditState}.kt`, `S/record/RecordController.kt`, `PT/edit/EditControllerTest.kt`, `AT/record/RecordControllerTest.kt`

**4 Import logic** (Kotlin, nothing drawn; the native side is a fake). Needs 3.
- Create `S/edit/{ImportEngine,ImportController,PickedSound}.kt`, `F/fakes/FakeImport.kt` (engine, chosen file, a dispatcher advanced by hand),
  `PT/edit/{ImportController,ImportedName}Test.kt`
- Change `S/record/{RecordController,RecordingStore,RecordingNames}.kt`, `S/RecordWiring.kt`, `F/ui/TestApp.kt`, `AT/record/RecordingStoreTest.kt`,
  `P/pc/PcLoop.kt`, `PT/pc/PcLoopTest.kt`

**5 Real engine**, in both apps. Needs 1, 4.
- Create `bridge/jni/ImportJni.cpp`, `S/edit/NativeImportEngine.kt`, `PT/edit/NativeImportTest.kt`
- Change `android/app/src/main/cpp/CMakeLists.txt`, `apps/pc/native/CMakeLists.txt`, `A/MuffledDuckApplication.kt`, `P/pc/PcApp.kt`

**6 Edit tab.** First screen, **Edit** in the menu, editor during a take, texts, screenshots and hashes. Needs 2, 4.
- Create `S/ui/edit/{EditTool,EditHome}.kt`, `AT/ui/EditTabTest.kt`, `PT/ui/EditTabTest.kt`
- Change `S/ui/{AppShell,ToolRegistry,ToolIcons,Phrases}.kt`, `S/ui/record/{RecordTool,RecordingList}.kt`, `S/ui/edit/EditorScreen.kt`, `S/edit/EditController.kt` (`isOpen`),
  `AT/ui/{AppShellTest,EditorTest,RecordToolTest,RecordingDialogsTest,ScreenshotTest}.kt`, `PT/ui/{ScreensTest,EditorScreenTest}.kt`,
  `PT/pc/PcWindowTest.kt`, `PT/edit/{EditControllerTest,EditorAndTakesTest}.kt`, `AD/EditingTest.kt`, `android/app/src/test/screenshots.sha256`

**7 Pickers, whole app and documentation.** Needs 5, 6. Ends with a full manual run.
- Create `A/edit/UriSound.kt`, `P/pc/SoundFileDialog.kt` (with `FileSound`), `AT/edit/UriSoundTest.kt`, `AT/ui/SoundPickerTest.kt`, `PT/pc/SoundFileDialogTest.kt`,
  `AD/ImportTest.kt`, `PT/pc/PcImportTest.kt` (real library: import, edit, take in between, save, close during an import)
- Change `A/ui/MuffledDuckApp.kt`, `P/pc/PcWindow.kt`, `android/app/build.gradle.kts` (`tests/sounds` as test assets), `docs/ARCHITECTURE.md`, `docs/TESTING_ON_PC.md`

| Criterion | Tasks | Criterion | Tasks | Criterion | Tasks |
|---|---|---|---|---|---|
| AC1 | 6 | AC12 | 4 | AC23 | by hand |
| AC2 | 2, 6 | AC13 | 3 | AC24 | 7, by hand |
| AC3 | 2, 6 | AC14 | 1, 5, 7 | AC25 | 4, 5, 7 |
| AC4 | 6 | AC15 | 1, 5 | AC26 | 6 |
| AC5 | 6 | AC16 | 4, 5 | AC27 | 6 |
| AC6 | 3, 6 | AC17 | 4 | AC28 | 1, 4, 5, 6 |
| AC7 | 2, 3, 6 | AC18 | 4, 5, 6 | AC29 | 4, 6 |
| AC8 | 3, 6 | AC19 | 4, 7 | AC30 | 3, 6 |
| AC9 | 3 | AC20 | 4, 6 | AC31 | 3, 6 |
| AC10 | 3, 7 | AC21 | 4, 5, 7 | AC32 | 3, 4, 6 |
| AC11 | 3, 4, 6 | AC22 | 1 | | |
