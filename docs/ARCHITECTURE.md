# Architecture

Status: plan v1 (real-time tuner and live spectrum) implemented. The plan and its reasons are in
[brainstorm/plan-v1-realtime.md](brainstorm/plan-v1-realtime.md).

## Layers

```
Front ends  apps/cli (pitch, tuner, stretch, match)  ·  apps/desktop (ImGui)  ·  android/ and apps/pc (Compose + JNI)
                  │
Bridge      bridge/  TunerHost · ToneRenderer · ClipRenderer · readTrack · SoundImport · MixWriter · PitchFinder ·
                  │  RisesFinder · SplicePlanner,
                  │  behind the JNI of the two Compose apps
                  │ read results: TunerReading, SpectrumSnapshot · send commands
Engine      engine/  AnalysisEngine (ring buffer, analysis thread, triple buffers) · TunerService
                  │ audio::IAudioSink / IAudioSource
Adapters    audio/  SyntheticSource · WavFileSource · MiniaudioCaptureSource (desktop)
            android/.../OboeInputSource (Android) · MiniaudioOutput (playback and Piano on the PC)
                  │
Analysis    profiles/  guitar · tenor sax (B♭): ranges, windows, transposition, strings
            dsp/       Fft · Window · YinPitchDetector · NoteMath · MedianFilter · PitchStabilizer
                       SpectrumAnalyzer · SignalGenerator      (pure: no I/O, no threads, no UI)

Plugins     plugins/gain (future: plugins/<name>)  ── each implements core::IAudioProcessor
Editing     edit/  editedSound (trim, cut, fades, repeat, volume) · EditSession · peaks · LoudnessMeter
                                                                                 (no file, no thread, no UI)
Mixing      mix/   MixSource (the sum) · ResampledSource (to a higher rate)     (no file, no thread, no UI)
Autotune    tune/  PitchAnalysis (the notes of a sound) · TunedSource (moves them) (no file, no thread, no UI)
Tempo       tempo/  TempoSource (slower or faster, same pitch, by splices)      (no file, no thread, no UI)
Beat        beat/  Rises · findBeats (the beats of a sound) · match (tempo and place of two) (no file, no thread, no UI)
I/O         io/  WAV read and write, whole or in blocks (WavReader, WavAppender)
                 openSoundFile: WAV, MP3, FLAC, read once (miniaudio; a library of its own, md_io_sound)
Core        core/  IAudioProcessor · ISampleSource · ProcessorChain · AudioBuffer(View) · LinearSmoother · Decibels
                   SineGenerator · dotProduct · sinc, besselI0 and makeLowPass (SincFilters)
```

Dependencies only point **down**. `dsp` and `core` depend on nothing but the C++ standard library;
`profiles` depends on `dsp`; `engine` on `dsp`, `profiles` and the `audio` interfaces; `edit`, `mix` and `tempo` on
`core` alone, and `tune` and `beat` on `core` and `dsp` (they read sound through `core::ISampleSource`, which `io::WavReader`
behind `bridge::readTrack`, `bridge::MixWriter`, `bridge::PitchFinder` and `bridge::RisesFinder` provides); `bridge` joins them for the apps (`SoundImport` reads an `io::ISoundStream` and writes
with `io::WavAppender`, as `MixWriter` does). No library knows about a front end. The engine does not know where audio comes from: the microphone on the
desktop (miniaudio) and on Android (Oboe) are two small adapters behind `audio::IAudioSource`.

## Threads of the tuner (same on every platform)

```
audio thread ──onAudio()──► SpscRingBuffer ──► analysis thread ──publish──► TripleBuffer ──► UI thread
 (miniaudio / Oboe /        lock-free,          AnalysisEngine::analyzeOnce   lock-free,      pollTuner(),
  test tone / WAV)          no allocation       YIN + stabilizer every 20 ms  latest value    pollSpectrum()
                                                FFT only if spectrum enabled
```

- The audio callback **only copies samples** into the ring buffer (and wakes the analysis thread): no
  allocation, lock, I/O or log.
- The analysis thread sleeps until the audio thread wakes it, once per hop of new audio (50 times a
  second by default; *readings per second* is a setting, 10 to 200), through `std::atomic::wait`/`notify_one`: a futex, no lock, and the audio thread never
  blocks (the same mechanism as Android's own audio FIFOs).
  It may allocate (e.g. when the instrument changes the window size).
- The UI reads the newest result through a triple buffer: neither side ever waits.
- `TunerService` starts and stops a source and the analysis thread together; front ends use it.

### Window sizes (from the instrument profile)

| Profile | Window at 48 kHz | Lowest note searched | Delay to first reading |
|---|---|---|---|
| Guitar | 2048 samples (43 ms) | 60 Hz | ~45 ms |
| Tenor sax | 2048 | 90 Hz | ~45 ms |

Other sample rates scale the window and round up to a power of two. The spectrum uses an 8192-point
FFT at 48 kHz (5.9 Hz per bin) with a Hann window.

## The two Compose apps

```
shared/src/main/kotlin/         controllers, models, all screens. No android.*, no java.awt
shared/src/testFixtures/kotlin/ fakes used by the tests of both
android/                        the phone's Gradle build, plus those two source folders
apps/pc/                        the PC's own Gradle build, plus the same two folders; native/ is its JNI library
```

The same source files are compiled twice; a screen is written once, in `shared/`. Each app supplies, under the
same names, what differs: loading the native library, the image of the spectrogram, and the drawing and input
of the Piano's keyboard (its notes, positions, rules and colors are shared). Texts that differ on the PC are
passed in (`PlatformTexts`). The file picker of the Edit tab is a function that each app provides above the shell
(`LocalPickSound`). Reasons: [ADR 0006](adr/0006-pc-app-build-and-shared-ui.md) (build) and
[ADR 0007](adr/0007-pc-audio-and-adapters.md) (sound and Windows).

## PC app

```
Main                 one copy at a time (SingleInstance), log file, native library, window
PcApp                creates once, outside the window: AudioController, AppControllers, settings file, loop, closing
PcLoop               8 ms turns, not tied to drawing: polls the take, checks the microphone, sees a sleep
PcWindow             AppShell at the window's size; the state is kept when the layout changes
Closing              saves the take, closes the microphone, writes settings and log, ends the process (5 s at most)
PcFilePlayer · FolderSharer · PcFolders · FileSettingsStore   playback, "Show in folder", folders, settings
PcNative             apps/pc/native: the shared JNI with miniaudio, Music folder, Explorer, keep awake, sleep time
SoundFileDialog      the Windows file window of an import (.wav, .mp3, .flac), and the chosen file as a PickedSound
```

Recordings are in `MuffledDuck` in the user's Music folder; settings, log and lock in
`%LOCALAPPDATA%\MuffledDuck`. The package is a folder with its own Java (jpackage), delivered as a zip; the
C++ runtime is linked into our library.

## Android app

```
MuffledDuckApplication  creates once: AudioController(NativeTunerEngine, NativeAudioEngine), settings store
        │  ProcessLifecycleOwner → setForeground()
MainActivity            permission → setMicPermission(); hosts MuffledDuckApp (Compose)
        │
MuffledDuckApp (shell)  ToolRegistry → NavigationSuiteScaffold (bottom bar portrait, rail landscape)
        │  visible tool → AudioController.setNeeds(tool.needs)
Tools                   Tuner · Spectrum · Record · Edit · Piano · Settings: portrait + landscape layouts, no resources
```

- **Screens never own resources.** The microphone runs while the app is in the foreground, the
  permission is granted and the visible tool needs readings or the input level (a take and playback
  change this, see [Recording](#recording)). Rotation recreates the Activity (no
  `configChanges`), but the audio lives in the Application, so the stream continues.
- `AudioController` decides on the main thread; opening, retuning and closing streams (Oboe calls that
  can take a while) run one after the other on an `audio-control` thread, so the UI never waits.
  Every decision and its duration is logged: `adb logcat -s MuffledDuck`.
- Readings are polled from the engine once per display frame (`VsyncFrameClock`: Choreographer vsync on a
  thread of its own, so a busy UI thread does not delay it) and published
  as `StateFlow`s; Compose screens only collect them. The spectrogram is drawn from a history of
  every spectrum polled, so its time axis stays right even when the screen drops frames.
- Tools declare their needs (`TunerReadings`, `Spectrum`, `InputLevel`, `ToneOutput`). The FFT only runs while a tool
  that shows the spectrum is visible.
- **Layout from the window size** (`toolLayoutFor`): landscape when the window is wide and short (or
  expanded). Landscape hides the settings behind a ⚙ bottom sheet and the system bars.
- Settings (instrument, A4, written/concert, theme) live in one DataStore-backed `SettingsStore`
  shared by all tools.
- JNI is thin: `NativeTunerEngine.kt` ↔ `TunerHost` (C++) packs readings into float arrays.

## Recording

Reasons: [ADR 0004](adr/0004-take-recorder.md) (the file) and [ADR 0005](adr/0005-recording-in-the-app.md) (the app).

### Classes

```
MuffledDuckApplication creates once
  AudioController       opens and closes the microphone; a take keeps it open, playback keeps it closed
  AppControllers        creates the controllers below and connects them (shared/, .../wiring/)
  RecordController      the take, the level meter, the list, the notice
    RecorderEngine (audio/) NativeTunerEngine: JNI, on the same native object and stream as the tuner
    CallMonitor         AndroidCallMonitor: the audio mode
    RecordingStore      the folder: names, recovery of interrupted takes, rename, delete
    PlaybackController  one recording at a time, through FilePlayer (AndroidFilePlayer: MediaPlayer)
    RecordingSharer     AndroidRecordingSharer: the share sheet, through a FileProvider

Native   TunerHost ─ TunerService ─ audio::SplitSink ─► AnalysisEngine (tuner, spectrum)
                                                     └► engine::TakeRecorder ─► io::WavAppender
Screens  ui/record/: RecordTool, LevelMeter, RecordingList, RecordingDialogs; RecordBanner (strip and notices)
```

`record/` is in `shared/`, except the `Android*` classes, which stay in `android/`. The shared part takes the
interfaces, so it is tested on the JVM with fakes and serves both apps: on the PC the player is `PcFilePlayer`,
sharing is "Show in folder" (`FolderSharer`), there is no call to watch, and the window's closing ends the take
as leaving the app does on the phone.

### Threads

| Thread | What it does |
|---|---|
| Audio callback | Copies samples into the analysis ring and, during a take, into the take's ring, and keeps the peak |
| Take writer (`TakeRecorder`) | Appends to the file twice a second; ends the take at 30 minutes, on a write error, or after 2 s without sound |
| `audio-control` | Every blocking call: open and close the microphone, start and finish a take, the files, open the player. Its order replaces locks: recovery comes before the first take, and a take is finished before the microphone closes |
| Poll, once per frame | `RecordController.pollOnce()`: elapsed time, peak, and every 250 ms whether there is a call |
| Main | Decides, and publishes the `StateFlow`s that the screens collect |

A take and the playback belong to the app, not to a screen: rotating and changing tab touch neither. Leaving the
app ends the take and pauses playback, before the microphone closes (`AppForeground`).

### The file path

```
microphone (Oboe) ─► take ring ─► writer thread ─► filesDir/recordings/<name>.wav.part ─► <name>.wav
                                                    24-bit, mono, whole after every write   renamed at the end
```

A `.part` file found at startup is a take that was interrupted, for example because the app was killed: it is renamed
and listed (deleted if it has no sound). No rename overwrites a file. The name on screen is the file name, so a
shared file has the right name. The `FileProvider` gives other apps the recordings folder only, one file at a time.

## Editing and mixing

The **Edit** tab is one window: up to 8 recordings as tracks, each edited, placed, balanced and, if wanted, put in
tune ([Autotune](#autotune)), heard together and exported as a new recording. Reasons: [ADR 0012](adr/0012-tracks-as-data.md), with what it keeps of
[0008](adr/0008-edit-library.md) (the edits), [0009](adr/0009-editor-in-the-app.md) (the preview, the waveform),
[0010](adr/0010-edit-tab-import.md) (the Edit tab and the import) and [0011](adr/0011-mix.md) (the sum).

### Classes

```
AppControllers
  TracksController      the window, once for the app: tracks, selection, cursor, view, one Undo, export (shared/, .../tracks/)
    TimeLine (model/) · Placing · TrackHistory · Program   pure: ticks, places, the undo steps, what is heard or written
    NoteRules           pure: from the notes found and the settings of a track, how far each note moves
    EditedTime · NoteBars  pure: what the edits left of a recording; the bars of its notes and the corrections by hand
    NoteSearch          finds the notes of a recording, one search at a time
    RepeatTool · VolumeTool · TempoTool · MatchTool   the tools of the Tools menu, one open at a time
    SoundFinder         pure: where the sounds of a track are, from the energies the engine gives
    BeatSearch          finds the beats of the recordings for Match, through BeatEngine: JNI (BeatJni.cpp)
    SpliceSearch        prepares the sounds at a tempo while the window is idle, so that play does not wait
    PitchEngine         NativePitchEngine: JNI (PitchJni.cpp)
    TrackPlayer         writes the preview and plays it, through the list's PlaybackController
    TrackEngine         NativeTrackEngine: JNI (TrackJni.cpp), a shape or a writing at a time
    RecordingStore      "name.wav.saving", then the rename

Native   readTrack ─┬─► edit::editedSound ─► io::WavReader
         MixWriter ─┘─► mix::MixSource ─► [mix::ResampledSource]
                    └─► io::WavAppender
         PitchFinder ─► tune::PitchAnalysis ─► io::WavReader
         RisesFinder ─► beat::Rises ─► io::WavReader
         SplicePlanner works out the splices of a track with a tempo ahead of its writing
         MixWriter puts tune::TunedSource between the file and the edits of a track that is tuned,
         and tempo::TempoSource after the edits of a track with a tempo
Screens  ui/edit/: EditTool is the Edit tab: EditHome (Browse..., the recordings), or the window.
         ui/tracks/: TracksScreen (TrackLanes, Navigator, TrackWaveform or TrackNotes, TrackPanel, AutotunePanel,
                     and the panels of the tools: RepeatPanel, VolumePanel, TempoPanel with MatchRow and BeatLines),
                     TrackPicker, TrackDialogs, KeyDialog
```

- A track is plain data: its recording, a list of edits with their ranges, start, level, mute, autotune. The history holds the
  list of tracks before each step. The recordings are never changed and no sound is loaded whole or held open.
- Time is in ticks, 28 224 000 a second, exact for every usual sample rate. A selection is in frames of its track.
- What is drawn, heard and exported comes from the same `editedSound`, so they cannot differ.
- **Nothing is mixed live.** To play, the sound is written to `preview.wav` and given to the player. A change while
  playing writes it again, 300 ms later. **Export** writes the same samples. One track, untouched, plays its file.
- The mix has the highest rate among its tracks. A sum that passes what 24 bits hold is turned down to 0.99.

### Autotune

Reasons: [ADR 0013](adr/0013-autotune-sound.md) (the sound) and [ADR 0014](adr/0014-autotune-in-the-app.md) (the app).

- Autotune is a setting of the track (on, key, strength, A4), not an edit: the recording is never changed, and every
  writing works it out again from the recording. It comes before the edits, so their order does not matter.
- The notes of a recording (`PitchMap`) are found once, the first time a track of it is turned on, and kept by
  `TracksController` while the file is used. A map of another rate or length than the track's is not used: the file
  was overwritten outside the app, and is searched again.
- `NoteRules` gives one move for each note, in Kotlin; the C++ only moves. With no note to move, the program is that
  of the track without autotune, so the samples are the same.
- A correction by hand is a `NoteFix`: a frame of the recording and a note, or none for *Original*. So it stays on its
  sound when the track is trimmed or cut, and when the key or the strength changes. It is a step of Undo like any other.
- With the controls open and the notes found, the large view draws them as bars (`TrackNotes`) instead of the waveform,
  on the same time line and with the same gestures. `EditedTime` says where the recording is after the edits, and
  `NoteBars` gives one bar for each part of a note that is left. A chosen note is a selection that holds its middle,
  so there is no second kind of selection.
- In a project the autotune is saved with its track (ADR 0015, "Autotune"), never the notes found: after **Open** or
  **Continue**, `TracksController` searches them again before the window is ready. After a save they follow the copies.

### Repeat, Volume, Tempo and Match

Reasons: [ADR 0016](adr/0016-sound-tools.md) (the tools), [0017](adr/0017-volume-of-sounds.md) (the volume of a sound),
[0018](adr/0018-tempo-by-splices.md) (the tempo) and [0019](adr/0019-automatic-tempo.md) (Match).

- **Repeat** and **Volume** are edits of the track, like a cut: ranges of its sound, copied or made louder or softer.
- **Tempo** is a setting of the track, like its level. The splices that make it are planned once and kept in memory
  (`SplicePlans`), so the preview, the export and the next change of another track do not work them out again.
- **Match** finds the beats once for each recording, in C++, and gives plain values: a tempo and a start for each track.
  From then on they are the same as those set by hand. A track set by hand is left alone by the next Match.
- The lines of the beats (`BeatLines`) are drawn from the beats found; nothing of them is saved in a project.

### Threads

The sound and the files are handled on `audio-control`, in steps of 1 s of sound. A preparation is given up between two
steps (a change, a pause, a take); an export never is, so **Record** during an export waits for its end, and so does
closing the PC window, up to its 5 seconds. The main thread decides and publishes `TracksState`; what arrives for a
window closed meanwhile is ignored. The window belongs to the app, not to a screen: rotating, resizing and changing
tab lose nothing. It uses no microphone. A take can start while tracks are open: the window waits until it is saved.

The search for notes runs on the thread of the imports (`Dispatchers.IO`), by steps, so that a take or the microphone
of another tab never waits for it. It goes on in another tab and with the app left; **Done**, the back button and a
take give it up. Closing the PC window does not give it up: the process ends with it. The screen stays on, and the PC
awake, while it runs.

### Files

```
preview.wav                         what is heard, when it is not a recording itself
recordings/<name>.wav.saving ─► <name>.wav          an export: 24-bit, mono, synced, then renamed
```

The preview is in `cacheDir` on the phone and in the data folder on the PC; it is deleted when the window closes and
when the app starts. A `.wav.saving` found at startup is an export that did not finish: it is deleted, not listed.

## Import

A sound made elsewhere becomes a mono 24-bit WAV among the recordings. The chosen file is never changed.

```
phone: UriSound (the system's picker) ┐                                       ┌─► io::openSoundFile (WAV, MP3, FLAC)
PC:    FileSound (the file window)    ├─► ImportController ─► ImportEngine ─► bridge::SoundImport
                                      ┘   one at a time        (JNI)          └─► io::WavAppender
          import-N.wav.saving ─► <name>.wav, then it is opened, unless a part of the sound is missing
```

- `ImportController` (shared/) asks the name and copies on a thread of `Dispatchers.IO`, decodes by steps of 1 s of
  sound, and renames on `audio-control`. **Cancel** and a take give the import up at once, whatever that thread waits
  for.
- On the phone the file may have no path and no size, and come from the internet: it is copied to `cacheDir/import/`
  first. The other app is asked through an unstable client, so that its process can die without ours, and every
  failure of it ends in a message.
- The PC reads the file where it is.
- A new format is a new `io::ISoundStream`, chosen in `openSoundFile` by the content.

## Projects

A project is a folder: a small text file, `project.muffledduck`, and its own copy of each sound. The name of the folder
is the name of the project. Reasons, the format and the rules: [ADR 0015](adr/0015-project-folders.md).

```
PC      <Music>/MuffledDuck/Projects/<name>/     %LOCALAPPDATA%/MuffledDuck/unsaved.muffledduck
phone   filesDir/projects/<name>/                filesDir/unsaved.muffledduck
```

```
AppControllers
  projects: ProjectsController    the list of the first screen, its menus, the work that waits
  tracks: TracksController
    ProjectSession                the window's project: Save, Save as, open, questions (main thread)
      ProjectWork                 pure: what is unsaved, what a save asks, what Undo needs
    ProjectFiles                  what of it reads and writes files (audio-control)
      ProjectStore ─┬─ ProjectText (read, write) ── Disk (one operation each; FakeDisk stops or fails any)
      SafetyCopy  ──┘                              on its own thread, safety-copy
```

- `projects/` in `shared/` is the files; `tracks/` and the screens know it, not the other way round. No native code:
  *Save this sound* uses the writing of **Export**.
- Each app gives `AppControllers` the folder of projects, the file of the safety copy and, on the PC only,
  `showFolder`. Without a folder there are no projects (the tests of everything else).
- **A save** copies the new sounds under new names, then replaces the project file in one rename. Ended at any moment,
  the project opens as before or as after.
- **The safety copy** is the same text, without audio. It is written 1 s after a change, at once when the app goes to
  the background or the PC window closes (`Closing` waits for it), and deleted when nothing is left to lose.
- **Whose file is it?** The app deletes only what it recorded as its own, with size and time. A project folder can come
  from elsewhere: its file is untrusted input.
- A new thing that a track has is a new key of the file and a new version: add it to `ProjectText`, and to both places of
  `ProjectWork` that say what Save writes, or a change of it is not "unsaved".

## Developer desktop app

`apps/desktop`: Dear ImGui + ImPlot on GLFW/OpenGL 3, a developer tool with the same tabs
(Tuner · Spectrum · Settings) over one `TunerService`. The window is resizable: the Tuner tab stacks
its views when narrow, like the phone in portrait.

## Key abstractions

### `core::IAudioProcessor`

```cpp
virtual void prepare(const ProcessSpec& spec) = 0;     // allocate here
virtual void process(AudioBufferView buffer) noexcept = 0; // real-time, in place
virtual void reset() noexcept = 0;                     // clear state, no allocation
virtual std::string_view name() const noexcept = 0;
```

Every plugin, generator and chain is an `IAudioProcessor`, so hosts handle them all the same way.

### `core::ProcessorChain`

Runs processors in series and is itself an `IAudioProcessor` (Composite pattern), so chains can be nested.

### `core::AudioBufferView` / `core::AudioBuffer`

- `AudioBufferView`: non-owning, **planar** (one array per channel) float audio. What `process()` receives.
- `AudioBuffer`: owning storage for tests, the CLI and host scratch buffers.

Hosts adapt their native format (e.g. Oboe's interleaved stream) to planar views.

### Parameters

For now each plugin exposes typed setters (`Gain::setGainDb`) backed by `std::atomic`, safe to call
from the UI thread. A generic parameter system (IDs, ranges, automation, presets) will be designed when
there are several plugins. That is an open topic.

## Real-time rules (audio thread)

Inside `process()` and anything it calls:

- no memory allocation or deallocation
- no locks, no waiting, no system calls, no I/O, no logging
- no exceptions (functions are `noexcept`)
- parameter changes arrive through atomics and are smoothed to avoid clicks

## Open design questions

- Which plugins come first, and do any need sidechain / multiple buses?
- Parameter model and preset format.
- Plugin format(s) on the desktop (CLAP / VST3).
- Offline track (separation, transcription): see the plan's deferred section.
