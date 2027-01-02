# Design documents

Index of the Main Designer. One document per feature, named after the feature id. Start from
[TEMPLATE.md](TEMPLATE.md).

| Feature | Design in one line | ADRs | Status |
|---|---|---|---|
| [001-record-audio](001-record-audio.md) | A Record tab: level meter, takes written while recording, so an interruption keeps them, list to play, rename, share and delete | [0004](../adr/0004-take-recorder.md), [0005](../adr/0005-recording-in-the-app.md) | Approved |
| [002-pc-shared-screens](002-pc-shared-screens.md) | The phone's five tabs in a resizable Windows window; only closing it ends a take, recordings go to the Music folder, a zip to extract and start | [0006](../adr/0006-pc-app-build-and-shared-ui.md), [0007](../adr/0007-pc-audio-and-adapters.md) | Ready for development, PO review at the end |
| [003-waveform-editing](003-waveform-editing.md) | **Edit** in a recording's menu opens its waveform in the Edit tab (since 004): drag to select, trim, cut, fade in, fade out, undo; saving always makes a new recording. Its window is replaced by 005 | [0008](../adr/0008-edit-library.md), [0009](../adr/0009-editor-in-the-app.md) | Ready for development, PO review at the end |
| [004-edit-tab-import](004-edit-tab-import.md) | A sixth tab, **Edit**: tap a recording (or **⋮ > Edit** in the Record tab), or import a WAV, MP3 or FLAC file as a mono copy among the recordings, and the editor of 003 opens there. The first screen and opening are changed by 005 | [0010](../adr/0010-edit-tab-import.md) | Approved, with the PO's changes |
| [005-mix](005-mix.md) | One window in the Edit tab: up to 8 tracks in a list, and the current one in a large view on the same time line, to trim, cut, fade, place and balance; sounds chosen in a picker; one Undo; nothing written until **Export** builds the audio file | [0008](../adr/0008-edit-library.md), [0011](../adr/0011-mix.md) | Second round, ready for development, PO review at the end |
| [006-projects](006-projects.md) | **Save** keeps the tracks and edits as a project, with its own copy of each sound, listed above the recordings in the Edit tab; unsaved work is offered back after a crash; an edited sound can replace the project's or become a copy. Changes the bar, the questions and the first screen of 005 | [0015](../adr/0015-project-folders.md) | Merged into `main` on 2026-12-25 |
| [007-autotune](007-autotune.md) | **Autotune**, a setting of the whole track, opened from the panel of the tracks window: key and one strength slider, from light to robotic, a switch to compare; then the notes, drawn in place of the waveform and moved by semitones | [0013](../adr/0013-autotune-sound.md), [0014](../adr/0014-autotune-in-the-app.md) | Agrees with the ADRs, four small points to settle in 0014, PO review at the end |
| [008-sound-tools](008-sound-tools.md) | Tools on the large waveform view: **Repeat** a part or a sound on its track, **Volume** to bring the sounds of a track to the same volume, **Tempo** to slow down or speed up a track at the same pitch, by hand, or for all tracks with one tap on **Match**, whose result can always be corrected by hand | [0016](../adr/0016-sound-tools.md), [0017](../adr/0017-volume-of-sounds.md), [0018](../adr/0018-tempo-by-splices.md), [0019](../adr/0019-automatic-tempo.md) | Approved by the PO on 2026-12-25. The PO listens to free recordings before the screens of the tempo |
| [010-tempo-marks](010-tempo-marks.md) | In **Tempo**, the beat lines of every track show at once, and its tempo is set in BPM, also on a track alone. Where the app finds no beat, the user marks a few with one button; **Match** puts them on the lines of the other track. **Even out** makes uneven playing steady, and a track can be split into sections. Changes the Tempo of 008: the percentage is only shown | [0022](../adr/0022-marks-and-a-varying-tempo.md), [0018](../adr/0018-tempo-by-splices.md), [0019](../adr/0019-automatic-tempo.md) | Approved by the PO on 2026-12-28; ten slices |
| [011-match-lines](011-match-lines.md) | **Match all**: one tap puts all the tracks together, line on line, onto the one that leads, with a small stretch between the beats and still one BPM for each section. Each lane says if its track is together, or what it needs. Changes the **Match** of 010 | None yet; builds on [0022](../adr/0022-marks-and-a-varying-tempo.md), [0023](../adr/0023-sections.md) | Draft, for the PO; three parts |

## UX decisions that apply everywhere

| Decision | From |
|---|---|
| One tab per tool, bottom bar in portrait and side rail in landscape | [ARCHITECTURE.md](../ARCHITECTURE.md) |
| Screens written once, in Compose, for the phone and the PC | [ADR 0002](../adr/0002-shared-ui-compose.md) |
| Six tabs at most. When a tool no longer fits, a hamburger menu selecting a group of features is possible | [004](004-edit-tab-import.md#six-tabs) |
| A take always wins: other work waits or stops, and no edit is lost | [004](004-edit-tab-import.md#takes-while-a-sound-is-open) |
| Work is lost only after a question, except when the app is closed (until 006) | [005](005-mix.md#opening-one-sound-while-tracks-are-open) |
| **Export** builds an audio file; **Save** is kept for projects | [005](005-mix.md#export) |
| In the panel of the tracks window: with a selection, what acts on the part; without one, what acts on the track, under **Tools** | [008](008-sound-tools.md#where-the-buttons-go) |
