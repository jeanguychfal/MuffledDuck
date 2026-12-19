# Golden recordings

Short real recordings that the pitch detector must get right. The test
`GoldenRecordings.EachRecordingGivesTheNoteInItsName` analyzes every file here.

## Naming

`<instrument>_<note>.wav`, with the note in **concert pitch** (what sounds) and ASCII sharps:

| Example | Meaning |
|---|---|
| `guitar_E2.wav` | low E string |
| `tenor-sax_C4.wav` | tenor sax fingering written D5 (sounds C4) |
| `piano_A0.wav` | lowest piano key |

Instruments: `guitar`, `tenor-sax`, `piano`.

## Recording

- 1 to 3 seconds of one sustained note, little background noise.
- WAV, 16-bit, 24-bit or 32-bit float, any sample rate (44.1 or 48 kHz typical), mono or stereo.
- Phone voice-recorder apps usually save `.m4a`: convert with Audacity (File > Export > WAV).
- Check a file first: `muffledduck-cli pitch --instrument guitar tests/golden/guitar_E2.wav`.

WAV files are ignored by git elsewhere in the repository, but not in this folder.
