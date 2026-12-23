# Design documents

Index of the Main Designer. One document per feature, named after the feature id. Start from
[TEMPLATE.md](TEMPLATE.md).

| Feature | Design in one line | ADRs | Status |
|---|---|---|---|
| [001-record-audio](001-record-audio.md) | A Record tab: level meter, takes written while recording, so an interruption keeps them, list to play, rename, share and delete | [0004](../adr/0004-take-recorder.md), [0005](../adr/0005-recording-in-the-app.md) | Approved |
| [002-pc-shared-screens](002-pc-shared-screens.md) | The phone's five tabs in a resizable Windows window; only closing it ends a take, recordings go to the Music folder, a zip to extract and start | [0002](../adr/0002-shared-ui-compose.md) | Draft |

## UX decisions that apply everywhere

| Decision | From |
|---|---|
| One tab per tool, bottom bar in portrait and side rail in landscape | [ARCHITECTURE.md](../ARCHITECTURE.md) |
| Screens written once, in Compose, for the phone and the PC | [ADR 0002](../adr/0002-shared-ui-compose.md) |
