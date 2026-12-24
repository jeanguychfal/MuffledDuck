# Developer log

One file per task, written by its developer from [TEMPLATE.md](TEMPLATE.md). The Production Manager adds the
line here when the task is merged, so parallel tasks do not conflict.

| Task | Libraries | What was done | Lesson for the next developer |
|---|---|---|---|
| [001-01](001-01.md) | io | `WavAppender`, a 24-bit WAV that is whole after every append; `readWavDuration` | If its constructor throws, an empty file can stay on disk: remove it or list it as unreadable |
| [001-03](001-03.md) | android | Recording interfaces, `RecordingNames`, `RecordingStore` with recovery, fakes | `File.usableSpace` is 0 for a folder that does not exist yet. Kotlin without `android.*` can be tested in the cloud container with Maven |
| [001-02](001-02.md) | audio, engine | `SplitSink`, `TunerService` tap, `TakeRecorder` with its writer thread | Tests write files with fixed names in the temporary folder: set `TMPDIR` when two runs overlap. Run threaded code under ThreadSanitizer |
| [001-10](001-10.md) | engine | `AnalysisEngine::stopThread()` could wait for ever | With `std::atomic::wait`, read the value to wait on first, then every condition the notifier sets, the stop flag included |
| [001-04](001-04.md) | android | JNI for takes; `AndroidCallMonitor`, `AndroidFilePlayer`, `AndroidRecordingSharer` | Android classes can be compiled in the cloud container against `org.robolectric:android-all` from Maven Central. `close()` does not cancel an `open()` in progress |
| [001-11](001-11.md) | io | A growing WAV file can be read on Windows | On Windows, close a file before deleting it in a test. Only a CI run started by hand, or a pull request into `main`, builds Windows |
| [001-05](001-05.md) | android | `InputHold` in `AudioController`; `PlaybackController` | `PlaybackController` compiles and is tested without Android. Close playback before a take sets `KeepOpen`, or the take loses its microphone |
| [001-06](001-06.md) | android | `RecordController`: the take, the meter, the list, the notices | The app must call `pollOnce` once per frame off the UI thread. Every end of a take goes through one path: `finishTake`, then commit or discard |
| [001-07](001-07.md) | android | The app creates the recording classes; strip, notices, screen on | Wiring that takes interfaces (`createRecordController`, `AppForeground`) can be tested on the JVM |
| [001-08](001-08.md) | android | The Record tab | A `LazyColumn` with keys keeps its first visible row in place, so a row added above it is hidden: scroll to it. The theme's `error` color is pink in dark: use `TunerColors.Off` for red |
| [001-09](001-09.md) | android | Row menu, rename and delete dialogs, share, whole-app device tests | Never run the device tests on a phone that holds takes: Gradle probably uninstalls the app afterwards. A test of an interruption must last longer than its own wait, or the normal end passes for it |
| [001-12](001-12.md) | android | Silent return after leaving the app; a log line for every handled error | A file's path in an exception message holds a name the user typed: replace it by `<file>`. Filter logcat by the tag `MuffledDuck`, not by level: Kotlin errors are written as INFO |
| [002-01](002-01.md) | apps/pc, CI | Gradle build of the PC app, size and drawing check on Windows | In the container use `-Pmd.noGoogle --max-workers=1`. Frame times on a shared runner vary by 20% between runs of the same code |
| [002-02](002-02.md) | android, CI | 45 phone screenshots compared byte for byte in CI; an old settings file with its test | A phone screenshot that differs means that a pixel moved: fix the change, never the hash |
| [002-03](002-03.md) | shared, android | The Kotlin that draws nothing moved to `shared/`, compiled by both apps | A moved class that loads the native library calls `loadNativeLibrary()`; each build has its own |
| [002-05](002-05.md) | bridge, audio, android | Portable native bridge, `ToneRenderer`, `ClipRenderer` | The phone's JNI library can be linked without the NDK, with a stub `oboeConfig.cmake`, a stub `liblog.so` and the JDK's `jni.h` |
| [002-06](002-06.md) | apps/pc | The PC's native library: miniaudio, sleep, folders, *Show in folder* | Windows-only C++ can be compiled here with mingw-w64. Without a locale, Java cannot open a file with an accent: `LC_ALL=C.UTF-8` |
| [002-04](002-04.md) | shared, android, apps/pc | The five screens moved to `shared/`; Kotlin texts and icons | The phone's Kotlin can be compiled here inside a copy of the PC build, with small stubs |
| [002-07](002-07.md) | apps/pc | The PC window, its options and `--report` | A `key()` around saved content renames every `rememberSaveable` without a `key` of its own |
| [002-08](002-08.md) | apps/pc | Recording, playback, closing, sleep and second copy on the PC | A real window close can be driven here: `openbox` on Xvfb, then `wmctrl -c <title>` |
| [002-09](002-09.md) | apps/pc, CI | Smoke test of the Windows app, zip in the release, checks by hand | Java's message boxes have an owner window: find them with `EnumWindows` |
| [002-10](002-10.md) | android, apps/pc, CI | Reliable source for Robolectric's Android, lock test on Windows, window icon | Maven Central answers 429 to CI, to Gradle as well: large test files come from Google's copy |
| [003-01](003-01.md) | core, io | `ISampleSource`; `WavReader` reads a WAV in blocks; `WavAppender` can sync on request | On Linux, `/dev/null` accepts writes and refuses `fsync`: it shows in a test whether code syncs |
| [003-02](003-02.md) | edit | The edit library: trim, cut, fades, undo, peaks, as layers over the original file | A test that replaces `operator new` must also replace its `nothrow` form, or AddressSanitizer reports a mismatch |
| [003-03](003-03.md) | shared | `EditController` and its pure functions, names and recovery of edited copies | A test of a late outcome must let it arrive after the next opening, or it passes without the check |
| [003-04](003-04.md) | bridge, android, apps/pc | `EditHost`, `EditJni` and `NativeEditEngine`: both apps edit real files | Tests run as root pass over file permissions: `setpriv --bounding-set=-dac_override,-dac_read_search` gives them back |
| [003-05](003-05.md) | shared | `Waveform` and `Overview`: drawing, touch, mouse, screen reader; all the texts of the editor | A line 1 px high centered on a whole pixel is drawn as two half-transparent rows: a test that looks for its color finds nothing |
| [003-06](003-06.md) | shared, android, apps/pc | The editor screen, **Edit** in the menu, `SystemBack`, microphone off in the editor | On the desktop, `performTouchInput { cancel() }` does nothing: test a cancelled touch under Robolectric |
| [003-07](003-07.md) | shared, tests, docs | Whole-app tests of the editor on the PC and the emulator; the list's position back to 10 updates a second | On a slow emulator, a screen that changes 30 times a second is never idle: poll the state instead of `waitForIdle` |
| [004-01](004-01.md) | io, bridge, audio | `openSoundFile` (WAV, MP3, FLAC) and `SoundImport`: mono 24-bit copy, by steps of 1 s | miniaudio takes programs for MP3 and plays noise: check how a file starts before giving it to the decoder |
| [004-02](004-02.md) | shared | Six tabs fit in a small phone's bar and rail; a tool can go to another tab with `LocalOpenTool` | |
| [004-03](004-03.md) | shared | A take, the list's playback and an open editor live together; a recording can be requested while another has edits | |
| [004-04](004-04.md) | shared, apps/pc | `ImportController`: one import at a time, cancel, stop for a take, names, messages | A file name chosen before the file exists is not reserved: give each import a partial file of its own |
| [004-05](004-05.md) | bridge, android, apps/pc | `ImportJni` and `NativeImportEngine`: both apps import real files | Windows frees the files of a killed process late, and does not make a folder read-only: hold a file open instead |
| [004-06](004-06.md) | shared | The Edit tab: import, list, editor; **⋮ > Edit** goes there | `gh run view --log` cuts long lines and loses the pictures: take the log of the job with `gh api` |
| [004-07](004-07.md) | android, apps/pc | File pickers of both apps, whole-app import tests, checks by hand | A native handle is an address and comes again: count events in a test. Open the files of other apps with an unstable client |
| [004-08](004-08.md) | android (device tests) | The device tests redraw on one thread only: no more lost taps | Use `deviceComposeRule()`, never `createEmptyComposeRule()` as it is. When a test tool is suspected, measure the same path without it |
| [005-01](005-01.md) | mix, io | `MixSource` adds sounds at their start and gain; `ResampledSource` converts to a higher sample rate | With equal rates `ResampledSource` still filters: create none. libc++ has no `std::cyl_bessel_i` |
| [005-02](005-02.md) | shared | `MixController`: the mix, playing it through a temporary file, saving, and takes in between | Protect a file from the tap, not from the end of the work: it could be deleted while it was being added |
| [005-04](005-04.md) | shared | `MixLanes`: drag with snapping, position line, screen reader; all the texts of the mix | `draggable` gives a mouse almost no slop: a click that slips by 1 px is a drag. Wait for `slop(type)` |
