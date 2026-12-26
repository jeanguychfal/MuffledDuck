# 0017: Sounds are found from the energy of every 10 ms, weighted as the ear hears, and evened out by one edit

- **Status:** Accepted by the PO on 2026-12-25
- **Date:** 2026-12-25
- **Feature:** 008-sound-tools, part 2
- **Design doc:** [008-sound-tools](../design/008-sound-tools.md)

The sound side of **Volume**. [0016](0016-sound-tools.md) has the order of edits, the file, the objections and the tasks (08 to 13, and 20: *Save this sound* turned down).

## Context

- The tool must find the sounds of a track, say how loud each is to the ear, and follow every change at once, also under a finger.
- Peaks are in memory, but say little of loudness: a drum hit is higher than a held note of the same volume.

**How the figures were found:** a throwaway Python script, sounds made by a program or by FluidSynth with the FluidR3 sound bank. **No real recording, no phone.**

## Options

| Question | Chosen | Rejected |
|---|---|---|
| Measure of volume | **K-weighting and windows of 0.4 s, as in ITU-R BS.1770**. The standard is cited from memory: it was not read again | Peak: choice C of the design. Plain energy: overrates low notes. A library ([libebur128](https://github.com/jiixyj/libebur128), MIT): 2 filters are 40 lines |
| What crosses to Kotlin | **The weighted energy of each 10 ms.** Kotlin finds the sounds and their volumes | Only the results: a file to read again for each selection, drag and Undo |
| Where sounds are found | In the edited sound, without its autotune | With it: up to 1.5 dB of difference (0013), for a second of work more |
| When | Once, when the tool opens or the track changes | After each change: sounds would split, merge and change number under the finger |

## Decision

### Energy (`edit::LoudnessMeter`)

- `H = round(0.01 * rate)` frames for each block. The two filters of BS.1770 at the rate of the file, in `double`, each from `K = tan(pi f / rate)`:
  - Shelf, `f` 1681.974, `Q` 0.7071752, 3.999844 dB: `V = 10^(3.999844 / 20)`, `B = V^0.4996668`, `a0 = 1 + K/Q + K²`; b = `(V + B K/Q + K²)`, `2 (K² - V)`, `(V - B K/Q + K²)`; a = `a0`, `2 (K² - 1)`, `1 - K/Q + K²`; all divided by `a0`.
  - High-pass, `f` 38.13547, `Q` 0.5003270: b = `1, -2, 1`, not divided; a as above, divided by `a0`.
- `p[k]` is the mean of the squares of block `k`; the last block may be shorter. In dB: `-0.691 + 10 log10(p)`. Checked: a full sine at 997 Hz gives -3.01.

### Finding the sounds (`SoundFinder`)

1. `s` = `p` averaged over 3 blocks, centered. `loud` = in dB, the larger of the 20th loudest `s` (the last one, if there are fewer) and the loudest less 10. Not a percentile: one short sound in a long silence would be lost in it.
2. `floor`, the noise, or **none**. A *piece* is a longest run of blocks with `p` at -75 or more; those under 20 blocks are left out. In each piece, look at every 20 blocks in a row (0.2 s) that lie wholly in it; `v` = the average of their `p`, in dB. They are **steady** if the averages of their first 10 and last 10 blocks differ by 1.5 dB or less; the others are left out. *Before* and *after* them, take the loudest `s` of the piece on that side; at the edge of the piece there is none. The piece can tell the noise in two ways, and both ask for `v + 20` or more on one side at least:
   - **a pause between two sounds:** the other side has `v + 10` or more. `b` = the smallest such `v`;
   - **quiet of one level around its sounds:** the other side has less than `v + 10`, or none. `l` = the smallest such `v` with the louder side after it, `r` = the smallest with the louder side before it. If both exist and differ by 3 dB or less, the smaller of the two.

   `floor` = the smallest of all these, over all pieces. Without any, **there is no noise**. So a soft phrase between two silences is not taken for it, and the end of a fade almost never.
3. Nothing above -75, or `loud < -55`: no sound.
4. `threshold = max(floor + 10, loud - 35, -55)`. If there is no `floor`, or if this is above `loud - 10`, there is no pause but silence: `threshold = max(loud - 35, -55)`.
5. Runs of `s > threshold`. Two runs less than 0.2 s apart are one. **Then** a run under 5 blocks (0.05 s) is dropped. The average over 3 blocks makes a run 2 blocks longer than its sound: a click inside one block gives 3, across two blocks 4.
6. **20 ms are added at both ends**, within the sound. So a change of volume, which takes 10 ms inside its range, is made in the quiet, and not on an attack.

| Measured | Result |
|---|---|
| AC14: 40 random tracks of 5 tones and noises, 0 to -18 dB, noise 40 dB under the loudest | 5 sounds in all 40. Limits before step 6 within 0.02 s |
| Two sounds 0.1 s apart; 0.25 s apart | 1; 2 |
| 20 tracks of 6 phrases of a saxophone, 20 of a strummed guitar, -14 to +4 dB, 0.3 to 0.9 s apart | 6 in each |
| One tone of 0.2 to 1 s in 10 s to 2 minutes, noise 36 dB or more under its peak; one of 0.05 s | 1; 1, but the whole track is one sound in the loudest noise |
| A click of 5 ms or less, -20 to 0 dB, in the pause between two phrases; one of 10 to 20 ms | 2; 2 or 3, by where it falls on the blocks |
| A tone of 0.02 s or more alone, -10 dB | 1 |
| 1 s at -12 dB, 0.5 s of silence, 1 s at -20, -28, -33, -36 or -44; the same at -36 with noise at -60 to -90 dB | 2 |
| Phrases at -10, -18 and -33 dB, in silence; the last of 1 or 0.2 s | 3 |
| Two phrases, noise at -40 to -85 dB in steps of 5: without a gap; 0.5 s of exact silence inside the pause; three such takes with silence between; two with a piece of noise alone between silences | 2; 2; 6; 4 |
| The same noises, **Repeat** with a gap: one phrase with 0.1 s around it, 4 copies; both phrases, 3 copies; a phrase at -26 beside one at -10, 3 copies | 6; 8; 5 |
| 2000 tracks of 3 to 6 held sounds, -10 to -35 dB, in exact silence; 2000 of sounds that die away by 5 to 40 dB a second, also in exact silence | All right, both |
| 2 or 3 phrases of a sax, piano, guitar, voice or bass that die away, -10 to -35 dB, in exact silence; as recorded, or one faded in or out over 0.1 to 3 s; then **Repeat** or not, with and without a gap; then +18 dB or not | A phrase is lost in at most 2% of the tracks of each kind (first rule: 4%) |
| The same with held tones, one faded | At most 4%, in most kinds none (first rule: 1.5 to 22%, most at +18) |
| The same phrases, one faded, in noise at -60 or -70; -50; -45 dB | Two are joined in at most 5%, 4% and 7% of the tracks of each kind (first rule: 5%, 16% and 40%) |
| Takes trimmed close: 2 or 3 held phrases, one at -10 to -14 dB, the others from there down to -35 and at least 12 dB over the noise, 0.3 to 1 s apart, 0 to 0.1 s of noise outside; noise at -40, -45, -50, -55, -60; 400 tracks each | All right (with 20 dB asked on both sides: 26% wrong at -40, 19% at -45) |
| Phrases of 3 to 6 held notes joined without a pause, beside 1 or 2 lone phrases, in exact silence; notes within 20 dB of each other; within 25 dB; 1000 tracks each | A soft note is taken for the noise in 0.1%; in 12%, and a lone phrase is then lost in 6% (first rule: 0.5%; 27% and 14%) |
| Silence; noise at -60 dB; at -50 dB and louder | None; none; one |
| A band, an organ, a melody without a pause | One |

**Corrected after the review of task 09.** Step 2 only left out each stretch of 0.2 s that touched exact silence. The softest phrase was then taken for the noise, and lost: 25% of the 2000 tracks of held sounds had a wrong number. Step 5 dropped runs under 0.03 s, and a click gives exactly 0.03. The rows from AC14 to the band were run again with the new steps: the same results. All rows but that of the 2000 tracks went through the real `loudnessOf`.

**Corrected again after the review of task 10.** The end of a fade was taken for the noise. The old step 2 took the quietest 0.2 s of a piece with 20 dB between its loudest and its quietest. The three rows with fades were measured with the real edits and `loudnessOf`, 40 to 300 tracks of each kind; the finder was a copy in Python. Every other row was run again: the same results, or better.

**Corrected a last time after the review of task 29.** With 20 dB asked on both sides of a pause, a take trimmed close to its phrases lost its softer one, which has no noise outside to tell the level. A sound is what is 10 dB over the noise (step 4), so 10 dB is enough on one side. 8, 10 and 12 were tried on every row: all right on the trimmed takes; natural phrases lost in at most 3.3, 2 and 2%; the other rows are the same or nearly. 10 is kept, as it is the number of step 4: with 12, a phrase 10 to 12 dB over the noise would be a sound that cannot show its pause. The finder was again a copy in Python; the rows of the trimmed takes and of the joined notes are from energies made by a script, not through `loudnessOf`.

**Known limits.** Select by hand in these cases.

- **Noise on one side only:** a piece with one sound, and noise only before or only after it, cannot be told from a sound that falls. The noise is then part of the sound, if it is above the `threshold` without a floor: less than 35 dB under `loud`, and above -55.
- **A steady soft passage** of 0.2 s, without exact silence between, 20 dB or more under what is on one side of it and 10 dB or more under the other, looks like a pause with noise. The phrase is then cut there, and other sounds less than 10 dB above the passage are not found. Notes within 20 dB of each other almost never do this.
- **Noise that goes up and down** by several dB within 0.2 s is not steady: at -40 to -50 dB, two phrases that the first rule told apart may be one (at most 0.4% of the tracks for ±1 dB, 4.4% for ±6 dB; review of task 29).
- **A slow fade over noise**, most of all at -45 dB and more, lowers the noise that is told: two phrases may be one.

### Volume of a range

Averages `m` over 40 blocks (0.4 s), one starting at each block, inside the range; for a shorter range, one: its energy divided by 40 blocks, as the ear adds up a short sound. The volume is the mean, as energy, of the `m` within 10 dB of the largest. Null for silence.

- **Shared volume:** the median; the mean of the two middle ones for an even number.
- **A change of volume multiplies the `p` of its range.** So the volumes drawn and evened out after a change need no file. A drag, a held button and an **Undo** too.
- **Even out:** `gain = shared - volume`, in hundredths of dB, from -30 to +18 dB; a sound met by a limit is counted. A sound within 0.25 dB is left as it is: a second tap changes nothing. The phrases above, evened out and measured again: 0.00 dB apart.
- **With an autotune that is on**, AC15 is 2.5 dB, not 1: volumes are measured without it. Corrected notes change by -1.4 to +0.4 dB (0013, a voice moved by up to 5 semitones), so two sounds by 1.8 dB; with 0.25 dB for each left as it is, 2.3 at most. Measuring with it would work the correction out for the whole track at each opening.

### The edit (`GainLayer`)

`out = in * gain` in each range, with a change of `R = min(10 ms, half the range)` inside it at both ends: `1 + (gain - 1) * (0.5 - 0.5 cos(pi u))`, `u = (i + 0.5) / R`. None at the first and last frame of the sound. A tone raised by 18 dB, 50 to 440 Hz: no step above 1.00 times its own at the new volume.
The range is found by bisection: 8000 gains cost nothing more.
A range under 5 ms, which only a project file made by hand can hold, does click: its change has no room.

### The tool (`VolumeTool`)

| Event | Effect |
|---|---|
| Opens, or another track is chosen | `Loudness` read on `audio-control`: "Finding the sounds…". Then the sounds, their volumes and the shared one |
| A tap on a sound | Selects its range |
| A drag, **−** **+** | An edit with one gain, on the selection. If the last edit is this one, by the same use, it is replaced; at 0 dB it goes, with its step |
| **Even out** | One edit: a gain for each sound whose middle is in the selection if there are two or more, otherwise one for the selection |
| **Even out all** | One edit, a gain for each sound |
| A track is moved, levelled or muted | Nothing: neither the sounds nor the shared volume change ([0016](0016-sound-tools.md#tools-in-the-app)) |
| **Undo** | The tool stays open. If the edits still begin with those of the opening: the energies are worked out again from them. Otherwise as an opening |
| The file cannot be read | `SoundGone`, no change. The tool stays, empty, with `VolumeState.unreadable`: nothing can be changed until another track is chosen, the tool is opened again, or **Undo** reads it |

## API

```cpp
// edit/include/muffledduck/edit/LoudnessMeter.hpp
/// The mean K-weighted energy of each 10 ms of `sound`. Reads all of it, in blocks. Not real-time. Throws what read() throws.
[[nodiscard]] std::vector<float> loudnessOf(core::ISampleSource& sound, std::uint32_t sampleRate);
// bridge/TrackSound.hpp. audio-control thread. Opens, reads, closes. Throws as readTrack
struct TrackLoudness { std::uint32_t sampleRate = 0; std::vector<float> powers; };   // the rate is known only once the file is open (task 10)
[[nodiscard]] TrackLoudness readLoudness(const std::filesystem::path& file, std::span<const edit::Edit> edits);
// JNI: external fun nativeLoudness(path: ByteArray, edits: LongArray, facts: IntArray): FloatArray?      // facts: the rate, as nativeRead. null: failed, logged
```

```kotlin
// Loudness.kt, SoundFinder.kt. Pure
class Loudness(val sampleRate: Int, val powers: FloatArray) { val blockFrames: Int }
internal object SoundFinder {
    fun sounds(loudness: Loudness, numFrames: Long): List<FrameRange>
    fun volume(loudness: Loudness, range: FrameRange): Float?            // dB; null: silence
    fun shared(volumes: List<Float>): Float?
    fun changed(loudness: Loudness, gains: List<Gain>): Loudness         // a block belongs to the range that has its middle
}
interface TrackEngine { fun loudness(file: File, edits: List<Edit>): Loudness? = null }   // added. The default goes in task 10

// VolumeTool.kt. Main thread; reads through the window's engine
data class VolumeState(val finding: Boolean, val sounds: List<FrameRange>, val volumes: List<Float>, val shared: Float?, val changedBy: Int, val notAllTheWay: Int,
    val unreadable: Boolean, val givenUp: Boolean,   // the file cannot be read; a take ended the search
    val silent: Boolean,   // the selection has no volume: Even out is off, a change by hand is not
    val selected: Float?)   // the volume of the selection as one sound; null without a selection or a shared volume, or for silence
class VolumePreview(val shape: FloatArray, val volume: VolumeState)
internal class VolumeTool(window: ToolWindow, /* engine, scope, dispatchers as NoteSearch */) {
    fun open(); fun change(db: Int); fun evenOut(); fun evenOutAll(); fun undone(); fun close()
    fun selected(); fun moved(files: Map<File, Recording>); fun blocked(value: Boolean)
    fun preview(db: Int): VolumePreview?   // what change(db) would give, by the same function, for a drag; the controller has previewVolume(db)
}
```

## Tests

| Where | What |
|---|---|
| `md_tests_edit` | `loudnessOf`: -3.01 dB within 0.05 for 997 Hz at 8, 44.1, 48, 96 and 192 kHz (at 8 kHz within 0.2); 100 Hz and 10 kHz against the formula. `GainLayer`: samples `==` outside its ranges; steps at most 1.1 times those of the tone; any order of reading `==`; 8000 gains; each refusal |
| `PT/tracks/` | Every row of the two tables above, from energies made in Kotlin (of the noises, -40, -60 and -85; of the 2000 tracks, 200 of held sounds, all right); a run of 4 blocks dropped, of 5 kept; for the noise, each 0.1 dB either side of its limit: the louder side 20 dB over the pause, and the other side 10 dB, each with the louder before and after; the two halves 1.5 dB apart, up and down; `l` and `r` 3 dB apart; and a pause of 18 and of 22 blocks between two sounds. By their energies: 1 s at -12, 1 s at -34, silence, 1 s at -30: 2 sounds, the first of 2 s; noise at -42 on both sides of a phrase at -10: the phrase alone; on one side: one sound with its noise; at -12, a pause at -45 and a phrase at -27, 0.1 s of noise outside: 2 sounds. **The smallest `v`**, by the table below; AC16, AC17, AC23; the limits of -30 and +18 |
| Real library | 1 s at -12 dB, 0.5 s of silence, 1 s at -36: 2 sounds; with a click of 2 ms at -6 dB in the pause: still 2; three tones at -12, -14 and -30 dB in silence, the second faded out over 1 s then raised by 18 dB: 3; AC14, AC15 (measured again from an exported file: within 1 dB, and 2.5 with an autotune that moves notes by 5 semitones), AC19, AC21, AC22 |
| By ear | AC25 |

Tests that hold the smallest `v`. Loud is 1 s at -12 dB, a pause is 0.6 s at the level given, `0` is 0.5 s of exact silence. Compare the limits of the sounds, not only their number.

| Energies, in order | Result | Fails if the rule takes |
|---|---|---|
| Loud, -36, loud, -42, loud, `0`, 1 s at -29 | 4 sounds | the first or the largest `b` |
| Loud, -42, loud, -36, loud, `0`, 1 s at -29 | 4 | the last or the largest `b` |
| -36, -42, loud, -42; and -42, -36, loud, -42 | The loud second alone, in both | the first, the last or the largest `l` |
| -42, loud, -42, -36; and -42, loud, -36, -42 | The same | the last, the first or the largest `r` |
| -41, loud, -39, `0`, 1 s at -30 | 2 | the larger of `l` and `r` |
| Loud, -36, loud, `0`, loud, -42, loud, `0`, 1 s at -29 | 5 | the largest of the pieces |
| Loud, -40, 1 s at -30.1; at -29.9; and both mirrored | One sound of the whole track; 2 | another limit than 10 dB |
| 1 s at -20.1, -40, 1 s at -25, `0`, loud; with -19.9; and both mirrored | 2; 3 | another limit than 20 dB |

## Consequences

- 12 000 numbers for 2 minutes, 186 000 for 31. The time was not measured; under 1 s on a phone is an assumption.
- **Unknown:** real rooms, breath between phrases, a noise that comes and goes. The three constants of step 4 are in one place.
