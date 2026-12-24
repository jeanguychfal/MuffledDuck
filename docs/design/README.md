# Design documents

Index of the Main Designer. One document per feature, named after the feature id. Start from
[TEMPLATE.md](TEMPLATE.md).

| Feature | Design in one line | ADRs | Status |
|---|---|---|---|
| [001-record-audio](001-record-audio.md) | A Record tab: level meter, takes written while recording, so an interruption keeps them, list to play, rename, share and delete | [0004](../adr/0004-take-recorder.md), [0005](../adr/0005-recording-in-the-app.md) | Approved |
| [002-pc-shared-screens](002-pc-shared-screens.md) | The phone's five tabs in a resizable Windows window; only closing it ends a take, recordings go to the Music folder, a zip to extract and start | [0006](../adr/0006-pc-app-build-and-shared-ui.md), [0007](../adr/0007-pc-audio-and-adapters.md) | Ready for development, PO review at the end |
| [003-waveform-editing](003-waveform-editing.md) | **Edit** in a recording's menu opens its waveform in the Edit tab (since 004): drag to select, trim, cut, fade in, fade out, undo; saving always makes a new recording | [0008](../adr/0008-edit-library.md), [0009](../adr/0009-editor-in-the-app.md) | Ready for development, PO review at the end |
| [004-edit-tab-import](004-edit-tab-import.md) | A sixth tab, **Edit**: tap a recording (or **⋮ > Edit** in the Record tab), or import a WAV, MP3 or FLAC file as a mono copy among the recordings, and the editor of 003 opens there | [0010](../adr/0010-edit-tab-import.md) | Approved, with the PO's changes |
| [005-mix](005-mix.md) | **Mix sounds** in the Edit tab: up to 4 recordings, each dragged in time, with a level and a mute, played together and saved as a new recording; a sum that is too loud is turned down as a whole | [0011](../adr/0011-mix.md) | Ready for development, PO review at the end |

## UX decisions that apply everywhere

| Decision | From |
|---|---|
| One tab per tool, bottom bar in portrait and side rail in landscape | [ARCHITECTURE.md](../ARCHITECTURE.md) |
| Screens written once, in Compose, for the phone and the PC | [ADR 0002](../adr/0002-shared-ui-compose.md) |
| Six tabs at most. When a tool no longer fits, a hamburger menu selecting a group of features is possible | [004](004-edit-tab-import.md#six-tabs) |
| A take always wins: other work waits or stops, and no edit is lost | [004](004-edit-tab-import.md#takes-while-a-sound-is-open) |
