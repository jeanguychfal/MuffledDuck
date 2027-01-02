# Architecture Decision Records

Index of the Technical Architect. An accepted ADR is not rewritten: a new one replaces it, and the old one
becomes `Superseded by NNNN`. Start from [TEMPLATE.md](TEMPLATE.md).

| ADR | Decision | Libraries | Status |
|---|---|---|---|
| [0001](0001-ci-scope.md) | Branches test only what changed; pull requests into `main` test everything | CI, tests | Accepted |
| [0002](0002-shared-ui-compose.md) | One Compose UI for Android and the PC | apps, android | Accepted |
| [0003](0003-python-scope.md) | C++ for the product, Python for PC tools and experiments | all | Accepted |
| [0004](0004-take-recorder.md) | A C++ thread writes the take to a 24-bit WAV while recording, fed by the one microphone stream; the file is complete after every write | io, audio, engine | Accepted |
| [0005](0005-recording-in-the-app.md) | The app owns the take; playback uses Android's player; Android code sits behind interfaces | android | Accepted |
| [0006](0006-pc-app-build-and-shared-ui.md) | Screens in one source folder compiled by two builds, so the phone's libraries do not change; the PC app is a zip with its own Java. Task list of 002 | shared, android, apps/pc, CI | Accepted by the PM, PO review at delivery |
| [0007](0007-pc-audio-and-adapters.md) | The phone's native bridge becomes portable; the PC uses miniaudio for input and output, and small Windows adapters | bridge, audio, apps/pc | Accepted by the PM, PO review at delivery |
| [0008](0008-edit-library.md) | Edits are layers over the original file, read from the disk; undo removes a layer. The waveform is drawn from the loudest of every 64 samples | core, io, edit, bridge | Accepted by the PM, PO review at delivery. Partly replaced by 0012 |
| [0009](0009-editor-in-the-app.md) | The app owns the editor; unsaved edits are played from a temporary file by the existing player. Task list of 003 | shared, android, apps/pc | Accepted by the PM, PO review at delivery. Partly replaced by 0010 and 0012 |
| [0010](0010-edit-tab-import.md) | Imports (WAV, MP3, FLAC) are decoded by miniaudio on both apps, on a background thread. The editor has its own tab, and a take can run while it is open. Task list of 004 | io, bridge, shared, android, apps/pc | Accepted. Partly replaced by 0012 |
| [0011](0011-mix.md) | A mix is written to a temporary file by steps that can be abandoned, and turned down as a whole only if it is too loud; own sample rate conversion. Task list of 005 | mix, io, bridge, shared, android, apps/pc | Accepted by the PM, PO review at delivery. Partly replaced by 0012 |
| [0012](0012-tracks-as-data.md) | A track is plain data (its edits included), no sound stays open, time is counted in ticks that every sample rate divides, and one controller holds the window. Task list of the second round of 005 | edit, bridge, shared, android, apps/pc | Accepted by the PM, PO review at delivery |
| [0013](0013-autotune-sound.md) | Autotune finds the notes once (our YIN, then the best path), and moves single periods of the recording (PSOLA) while it is read, below the edits. No corrected sound is kept | tune, bridge | Accepted by the PM, PO review at delivery |
| [0014](0014-autotune-in-the-app.md) | Autotune is plain data in the track; the app keeps the notes found, and pure functions decide where each one goes. Objections to the design. Task list of 007 | shared, android, apps/pc, bridge | Accepted by the PM, PO review at delivery |
| [0015](0015-project-folders.md) | A project is a folder with a small text file and its own sounds, saved by one atomic replacement; Undo is pointed at the copies; the safety copy has a thread of its own. Task list of 006 | shared, android, apps/pc | Accepted |
| [0016](0016-sound-tools.md) | Repeat and Volume are edits, Tempo is a number of the track above them; the waveform follows from the peaks in memory; project files of versions 3 to 5. *Save this sound* turns down and raises the level. Task list of 008 | edit, bridge, shared, android, apps/pc | Accepted by the PO on 2026-12-25 |
| [0017](0017-volume-of-sounds.md) | Sounds are found from the energy of every 10 ms, weighted as the ear hears, and evened out by one edit | edit, bridge, shared | Accepted by the PO on 2026-12-25 |
| [0018](0018-tempo-by-splices.md) | Another tempo at the same pitch by skipping or repeating a few ms where it is least heard: our own library, no dependency; prepared before **▶**. To be judged by ear before its screens are built | tempo, bridge, shared, apps/cli | Accepted by the PO on 2026-12-25 |
| [0019](0019-automatic-tempo.md) | Beats are found by our own library from where the sound gets louder; **Match** is a pure function that changes tempo and start, or says it is not sure. Tried on the PO's takes before its screens. Objections to the design | beat, bridge, shared, android, apps/pc, apps/cli | Accepted by the PO on 2026-12-25 |
| [0020](0020-nightly-checks.md) | A pull request is checked in 5 minutes; the Android emulator and the Windows tests run at night; a push to `main` only publishes | CI | Accepted |
| [0021](0021-kotlin-packages-without-loops.md) | The Kotlin packages of `shared/` depend on each other in one direction: shared data in `model`, the controllers connected in `wiring`, a test that refuses a loop. Three pull requests of 009 | shared, android, apps/pc | Accepted |
| [0022](0022-marks-and-a-varying-tempo.md) | Marks are frames of the recording; their lines, count and match are worked out in `beat`; the splices follow a tempo that varies, tried on a prototype. Project files of versions 6 and 7. Ten small pull requests, and what can run in parallel. Objections to the design | beat, tempo, bridge, shared, android, apps/pc | Accepted |
| [0023](0023-sections.md) | A section is a start and a tempo in the track, handled as a track of its own; **Match** is one least-squares fit over all sections; where to split. Slice 9 of 010 in two pull requests. Objections to the design | beat, bridge, shared | Accepted |
| [0024](0024-match-lines.md) | **Match all** bends each track onto the lines of one leader: the gentlest path within 0.02 s of each known beat, kept in the points of **Even out**, no new project version. The beat finder follows wavering players better. Part 1 of 011 in two pull requests. Objections to the design | beat, bridge, shared, apps/cli | Accepted |

Decisions made before this index (YIN, our own FFT, Oboe, miniaudio, lock-free buffers) are explained in
[plan v1](../brainstorm/plan-v1-realtime.md) and [ARCHITECTURE.md](../ARCHITECTURE.md).
