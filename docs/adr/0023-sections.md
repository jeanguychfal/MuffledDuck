# 0023: A section is a start and a tempo in the track; Match is one least-squares fit over all sections

- **Status:** Accepted on 2026-12-28 by the Production Manager, within the design and the plan that the PO approved ("Continue on every PR, I'll check once they'll all be ready"). The PO has not read this ADR; its five objections are in the design
- **Date:** 2026-12-28
- **Feature:** 010-tempo-marks, slices 9 (`sections`) and 10 (`split-advice`)
- **Design doc:** [010-tempo-marks](../design/010-tempo-marks.md), "Sections", "What Match does", AC26 to AC31
- **Builds on:** [0022](0022-marks-and-a-varying-tempo.md). `SpeedMap`, `evening`, the BPM and **⋮** are not written yet: this ADR relies on their API there

## Context

Decided already: `section=frame tempo` in the file, version 7, and one engine for a tempo that varies. Left: the data, **Match** over several sections, and where to split.

**Where the figures come from.** *Measured*: throwaway C++ in this container, linked with today's `beat/`, on marks made up from known beats, 1,500 to 3,000 tracks a row. **No sound, no real take, no phone.** The rest is read in the code or in 0022.

## Options

**Match over sections** (marks with the right counts, sections 6% apart; largest distance of a mark in a track, median / 99%):

| Option | 2 sections, taps 0.03 s off | 20 sections | Verdict |
|---|---|---|---|
| `match` for each section alone | not measured | not measured | Lost: two sections would not meet, which breaks AC27 |
| One after the other, each from where the last one ends | 17 / 42 ms | 35 / 57 ms | Lost: a section inherits the error of the one before |
| Every split exactly on a line | 19 / 46 ms | 44 / 61 ms | Lost: one bad tap at a split bends both sides |
| **All together: a line bent at the splits, least squares** | **16 / 33 ms** | **28 / 41 ms** | **Chosen.** About 15 lines more; it cannot drift, as every mark aims at a line of the reference |

**Counting the beats of a section** (tempo 6% away from the section before, taps 0.03 s off):

| Marks of the section | Alone, as a sound of its own | **From the neighbor's beat** |
|---|---|---|
| Every beat, every 2 or every 4 | Right in 100% | Right in 100% |
| 3, 5, 4, then 6 beats apart | **Right in 0%**, "sure" in 21% | Right in 100%, sure in 99.9% |
| About 16 apart, as the app names them | **Right in 0%, always "sure"** | Right in 0%, **never "sure"**: the app asks for a mark |

## Decision

1. **`Track.sections`** has the later sections: a start, as a frame of the recording, and a tempo. The first section is `Track.tempo`. A track without a split is as today.
2. **A section is handled as a track of its own**, `Track.part(n)`: the same recording, one **Trim** more, its tempo and the place where it is heard. So its marks, found beat, lines and BPM need no new code: `markSeconds`, `BeatSearch.foundOf` and `marked` take it as it is. Its last frame is the start of the next section, so the mark at a split is in both.
3. **`SpeedMap` puts a node only where the speed changes.** Splitting keeps the tempo, so it gives the same nodes and the same samples, `==`. So does joining two equal tempos.
4. **Match** is `matchSections` in `beat/`, used only for a track with sections; `match` stays for the others.

### Data, edits and Undo

- **The tempo of a frame of the recording is that of the last section that starts at or before it.** Cuts and copies need no code. If the start is cut away, the section begins at its first frame left. A section cut away whole is not heard, not counted in "2/3", and comes back with **Undo**.
- **No gap (AC27):** only the start of the track is stored; each section is heard where the one before ends, added up in ticks. (Review of 010-17) This is exact on the map of the whole track, which is what the engine plays. `part(n)` serves the lines and the BPM: on an evened track its times can be up to 35 ms off. So a line, a mark or a position written in a file is placed with `ticksAt` of the whole track, never with `part(n).ticks`.
- **Marks and starts move together:** dragging the mark of a start moves the start; a new mark that replaces it (under 0.15 s) takes the start over; **Remove mark** joins. Joined, the first tempo goes on.
- The 2 seconds of **Split here** are of the edited sound. A drag or a cut may leave a shorter section.
- **Undo** has everything, as it is all in `Track`.
- ***Save this sound*:** the tempos are now in the sound. A section starts where each one was heard, all at 100%, so that a later **Match** can still treat them apart.
- **File:** one `section=` line for each later section, in order, inside the recording, 70 to 150%, 1,000 at most. 100% is allowed here. Version 7 only if a track has one.

### A tempo set by hand

- **Within the track:** `TracksState.sectionsByHand`, set by a BPM in this window, beside `byHand` and in each `Step`. **Match** keeps these, but for the section at the cursor.
- **From another track:** a track with one section set by hand is left alone as a whole, and named: `byHand`, as today.
- **After opening:** the track is by hand, as today, its sections are not. So a **Match** from inside it does all its sections; otherwise it would do one, and the user would have to tap in each.

### Match

- **Anchor:** the first section with beats that is not kept goes through `match`: tempo and place, then onto a whole beat, as `match` also uses half beats of a reference under 100 BPM (measured). Those before it keep their tempo and move with its start.
- **Then forward.** With beats: the power of two that keeps its tempo nearest to that of the section before, within 70 to 150%. **The count goes on** (changed after 010-22): its first beat is a whole number of steps from the last beat of the section before that has beats, the number nearest to where it is heard. A step is one beat of the reference, or one beat of that section if it is counted faster. The end of a section without beats, or kept, goes onto the same steps, so by half a step at most; only the anchor goes onto a whole beat of the reference. **If it is the last one, it keeps its tempo exactly.**
- **Then the fit** of all places at once, and the tempos rounded to 0.01% one after the other, each from where the last one really ends.
- **Nothing changes** ("not sure") if no free section has a beat, a tempo leaves 70 to 150%, or a mark stays further from its place than half a beat, of the reference or of its own section, whichever is shorter as heard, and never more than 0.3 s. Before 0:00: all go one beat later, until not.
- **The reference with sections:** `asOne` joins its beats into one grid, as heard. Measured, both tracks with two sections: 0.8 / 14 ms with exact marks, 24 / 45 with taps 0.03 s off.

Measured, whole algorithm, median / 99% / most:

| | Exact marks | Taps 0.03 s off |
|---|---|---|
| Two sections, three marks each | 0.4 / 1.0 / 1.2 ms | 17 / 38 / 44 ms |
| Four | 0.6 / 1.1 / 1.4 ms | 24 / 41 / 51 ms |
| Four, the second without marks | 0.6 / 1.1 / 1.3 ms | 19 / 40 / 46 ms |
| Four, the second by hand, 0.5% off at most | 0.6 / 1.1 / 1.3 ms | 24 / 50 / 66 ms |
| Twenty: the last mark alone | 0.9 ms at 99% | 22 ms at 99% |

**AC28 holds, and there is no drift.** A second **Match** changed nothing in any of them. The reference was within 5% of the track here. At any tempo of the reference, a few tracks in 1,000 had a mark 0.3 s off, near the limits of 70 and 150%: the prototype did not have the last rule but one yet, which is there for them. 9b.1 checks it.

**A track counted twice as fast as the reference** (measured after 010-22; four sections, 18,000 tracks a row, taps 0.03 s off):

| First beat of a section | Wrong count | 99% / most |
|---|---|---|
| On the nearest beat of the reference (the rule before) | 71% | 252 / 284 ms |
| On a step of the section before | 15% | 228 / 273 ms |
| **The count goes on** | **0.06%** | **42 / 54 ms** |

Counted half or the same, the three give the same results. The bound of 0.3 s alone caught none of the wrong counts, half a beat all of them; it refuses 0.5% of right results of a player who wavers by 4%. **Accepted limit:** a kept section set by hand 2% off is miscounted in about 11% of tracks, up to 1% off in 0.2%. A middle section without marks, or kept, can also end on the wrong half beat when the track is counted twice as fast: 16 of 24,000 tracks. What follows is then half a beat of the reference off, and it is not refused. A mark or two in that section settles it. Near 70 and 150%, two sections side by side can come out in different octaves (40% of such tracks in the review of 010-22): the beats are in step, one is heard twice as fast as the other.

**Limits.** A cut off the beat across a split leaves about 0.08 s, as the music itself is then off. If a part repeated across a split makes a section be heard twice, **Match** stops before the second time: later sections keep their tempo, and the second line says that not all sections matched. ***Save this sound***, then **Match**, does them, but not always: a repeat cut off the beat can make that second **Match** refuse the track (38 of 190 with cuts anywhere, in 3 or 4 sections; 0 of 190 cut on the beat, also 0.08 s off). Nothing moves then, and it says so.

### Even out

For the section at the cursor, with its own marks; **As played** too. **If another section follows, its first and last marks stay in place**, and the beats between them become equal. With the average of 0022, the rest of the track would move by 22 ms (median) to 84 ms (99%) for a section of 20 s. Its BPM can so change by 0.1% (median) to 0.6% (99%, 40 s). The last section, or the only one, is as in 0022.

### Where to split

`whereToSplit` tries each mark with three on each side, itself included: a line through each side, and the largest distance from them. It names the best mark if that is **at most a third** of the distance to one line. The design says half (marks every fourth beat, taps 0.03 s off, tempo wandering slowly):

| | Told, half | Told, a third | Of these, right place, a third |
|---|---|---|---|
| Steady, no change | 0% | 0% | |
| Steady, 2% change, 20 s + 20 s | 100% | 97% | 98% |
| Steady, 4 or 6% | 100% | 100% | 100% |
| Wavers by 2%, **no change** | **50 to 53%** | **20 to 24%** | |
| Wavers by 2%, 6% change, 20 s + 20 s | 100% | 95% | 97% |
| The same, 60 s + 60 s | 99% | 91% | 46% |

1,000 marks take 4 ms. **It needs marks at most four or so beats apart around the change:** with marks about 16 apart, a change of 4% or more is counted as one beat more or less in 99% of cases. The place is still named at 4%, but only in 3 cases of 10 at 6%.

## API

Not real-time: nothing here runs on the audio thread. All pure, any thread.

```cpp
// beat/Marks.hpp (9a). A new last parameter
/// `neighbor`: `likely` is the period of the section beside. The nearest two marks are then the number of beats that brings the
/// period nearest to it, in octaves, instead of one; sure only up to 4 beats.
MarkedBeats beatsOfMarks(std::span<const double> marks, const Grid* found, double likely, double soundSeconds, bool neighbor = false);

// beat/Sections.hpp (9b). md_beat
struct Section {
    Beats beats;                   ///< Seconds from the start of the section, at 100%. Its strongest grid is used. No grid: no beat.
    double length = 0;             ///< Seconds, at 100%.
    std::uint32_t tempo = 10000;   ///< As heard now.
    bool kept = false;             ///< Set by hand, and the cursor is elsewhere.
};
struct MatchedSections {
    std::vector<std::uint32_t> tempos;   ///< One for each section.
    double start = 0;                    ///< Of the first one, on the time line.
    std::vector<double> apart;           ///< Of each: the largest distance of a beat from its place. 0 without beats.
};
/// Empty: not sure. Throws std::invalid_argument: no section, a length <= 0, a tempo outside 70 to 150%.
[[nodiscard]] std::optional<MatchedSections> matchSections(const Placed& reference, std::span<const Section> sections, double start);
/// The beats of a reference with sections, as one grid: as heard from its start, so to be placed at 100%.
[[nodiscard]] Beats asOne(std::span<const Section> sections);

// beat/Split.hpp (10), as in 0022
[[nodiscard]] std::optional<std::size_t> whereToSplit(std::span<const Beat> marks);
```

```kotlin
// Track (9a)
data class Section(val start: Long, val tempo: Int)          // a frame of the recording, hundredths of a percent
val sections: List<Section> = emptyList()                    // the later ones, in order
// Sections.kt (9a). n: 0 is the first section. Frames of the edited sound, unless said
internal class HeardSection(val n: Int, val first: Long, val end: Long)
internal fun Track.heardSections(): List<HeardSection>       // in order; one in a repeated part, once in each copy
internal fun Track.part(n: Int): Track?                      // where it is heard first; null: cut away. This track, if it has no split
internal fun Track.sectionAt(ticks: Long): Int               // before the track: the first; after: the last
internal fun Track.split(mark: Long): Track                  // a frame of the recording. The same tempo on both sides
internal fun Track.joined(n: Int): Track                     // n >= 1, with the one before
internal fun Track.withTempo(n: Int, tempo: Int): Track      // no slower than TimeLine.LONGEST allows, as Placing.tempo
internal data class PartId(val track: Int, val section: Int = 0)   // the key of lines, marked, found and matched in MatchState
// TracksController (9a). Main thread. The BPM and Original tempo do the section at the cursor
fun splitHere(); fun joinHere()
val TracksState.sectionsByHand: Set<PartId>                  // a field; also in Step
// BeatEngine. marked gets neighbor: Boolean (9a). Worker thread; null: not sure, or failed and logged
fun matchSections(reference: List<PlacedSection>, referenceStart: Double, track: List<PlacedSection>, startSeconds: Double): SectionsMatch?   // 9b
class PlacedSection(val beats: FoundBeats, val seconds: Double, val tempo: Int, val kept: Boolean)
class SectionsMatch(val tempos: List<Int>, val startSeconds: Double, val apart: List<Float>)
// MarkedLines (10): seconds of the edited sound; null: nowhere
val split: Double?
```

`MatchTool` asks the section with the two nearest marks first, without `neighbor`, then outwards from it, with the period of the last one asked that has a beat.

## Tests

| What proves it | Limit |
|---|---|
| **`beat/`:** AC28: two and four sections with exact marks, one without marks, one kept; a second match | 5 ms; `==` |
| The same with taps 0.03 s off, 100 tracks, fixed seeds, two to four sections | Last mark 0.03 s; no mark over 0.07 s |
| `beatsOfMarks` with a neighbor: 3, 5, 4 and 6 beats apart, 6% away; 16 apart is never sure | Right; unsure |
| A reference with two sections | 0.02 s |
| `whereToSplit`: steady 2, 4 and 6%, 20 s + 20 s; no change; four marks | The mark or the one beside; nowhere; nowhere |
| **Kotlin:** the program before and after **Split here** and after joining equal tempos | `==` |
| Each section starts where the one before ends, after a tempo, a drag, a cut, a copy | `==`, in ticks |
| A file with sections read again; one without keeps its version and text | `==` |
| *Save this sound*: every start and mark where it was heard | One frame |

Under 1 s more for `beat/`, by estimate. **8 new screen tests at most for 9a, 4 for 9b, 2 for 10**, and the one whole-app test of 0022 (split, two BPM, open again) in 9a. All three change the JNI: run the nightly checks once before their merge.

## Parts and tasks

**Slice 9 is two pull requests**, each with a value of its own. Together about 1,250 lines, not 950: 0022 did not count the lines and the BPM of each section.

| | After it, the PO can | Needs | Lines, estimated |
|---|---|---|---|
| **9a** `sections` | **Split a track and set the BPM of each part.** Two parts typed to the BPM of the guitar are in step with it, once the first is in place | 7, 8 | 770 |
| **9b** `match-sections` | Do that with one tap on **Match**, and even out one section | 9a | 480 |
| **10** `split-advice` | Be told where to split | 9a | 110 |

**Until 9b**, a track with sections counts as set by hand, so **Match** from another track names it and leaves it. **Match** and **Even out** are disabled on it, and it cannot be the reference. No new text. **Merge 9b right after 9a.**

`T/` = `tracks/`, `U/` = `ui/tracks/`, in `shared/src/main/kotlin/com/muffledduck/app/`. Tests are beside each.

| Task | What | Files | Needs | Lines |
|---|---|---|---|---|
| **9a.1** | `sections`, `Sections.kt`, the nodes of `SpeedMap` | `T/Track`, `SpeedMap`, `Placing`, new `Sections` | | 170 |
| **9a.2** | `neighbor`, through the JNI | `beat/Marks`, `BeatJni.cpp`, `T/BeatEngine`, `NativeBeatEngine`, `BeatSearch`, its fake | | 50 |
| **9a.3** | Version 7, unsaved changes, *Save this sound* | `projects/ProjectText`, `ProjectDocument`, `T/ProjectWork`, `ProjectFiles`, `ProjectSession` | 9a.1 | 100 |
| **9a.4** | Split, join, marks with starts, the BPM and the lines of each section, by hand | new `T/SectionTool`, `MarkTool`, `TempoTool`, `MatchTool`, `TrackTempo`, `TrackHistory`, `TracksState`, `TracksController` | 9a.1, 9a.2 | 250 |
| **9a.5** | Flags, name, lane, the two lines of **⋮**, what is spoken | `U/TrackWaveform`, `TrackLanes`, `BeatLines`, `TempoMenu`, `TempoPanel`, `TracksScreen`, `ui/TempoPhrases` | 9a.4 | 200 |
| **9b.1** | `matchSections`, `asOne`, through the JNI | new `beat/Sections`, `BeatJni.cpp`, `T/BeatEngine`, `NativeBeatEngine`, its fake | 9a.2 | 270 |
| **9b.2** | **Match** with sections on either side; what it says of the section at the cursor | `T/MatchTool`, `TracksState`, `TrackTempo`, `U/MatchRow` | 9a.4, 9b.1 | 140 |
| **9b.3** | **Even out** and **As played** of one section | `T/EvenTool`, `TracksController`, `U/TempoMenu` | 9a.5 | 70 |
| **10.1** | `whereToSplit`, `split`, "Up to *n* s apart. Split near *0:23*." in place of **Even out** | new `beat/Split`, `BeatJni.cpp`, `T/BeatEngine`, `NativeBeatEngine`, `U/MatchRow`, `ui/TempoPhrases` | 9a, 9b.1 and 9b.2 (files) | 110 |

| Step | Developer A | Developer B |
|---|---|---|
| 1 | **9a.1** | **9a.2** |
| 2 | **9a.4** | **9a.3**, then **9b.1** on the branch of 9b |
| 3 | **9a.5** | |
| 4 | **9b.2** | **9b.3**, from 9a with 9a.5 |
| 5 | | **10.1** |

## Objections to the design

1. **"At least halves the distance"** names a split to half of the players who waver by 2% and never change tempo. *Proposed:* "brings it down to a third". See [the figures](#where-to-split). Cost: none.
2. **AC21 in a track with sections.** *Proposed:* "The BPM shown does not move **by more than 1%, in a section that another one follows**". Otherwise the following ones go out of step.
3. **A section heard twice**, by a repeat across a split. *Proposed*, under *Sections*: "**Match** does the sections up to the first one heard again. ***Save this sound*** first to do the rest."
4. **AC28 does not say how the marks lie.** *Proposed:* "…with three marks in each, **four beats apart or less, or whose count the app is sure of**…".
5. **After opening a project, a BPM set by hand in one section is not remembered** when **Match** is tapped in that track. *Proposed:* accept, and say it.

## Consequences

- No new library, dependency or thread, and no change in `tempo/`.
- `MatchState` is keyed by section: the widest change in Kotlin, in 9a.4.
- **To check first in 9a.1:** that `SpeedMap`, as task 010-11 writes it, can put a node only where the speed changes. The rule is needed in an evened track, too.
- **Accepted limit** (review of 010-18): with two sections about 20% apart and the nearest two marks 2 to 5 beats apart, the count can be one beat off and still be called sure. Both marks are on lines; only the BPM of the section shows it. Marking two beats that follow each other always counts right. At 6% it is right up to 4 beats, and unsure above.
- **Neighbor** (review of 010-20): from the first section that is asked, the period is carried apart to each side, so that a section is always counted by the one beside it.
- **A section heard in several runs** (review of 010-20): the marks of all its runs count together, for its lines and its BPM. This replaces `part(n)` for the lines.
- **Accepted limit** (review of 010-20): a count chosen by the user is one for the track. With two sections whose own beats are an octave apart, the count of a later one can change when the reference is changed or removed. **Count double** or **half** sets it again.
- **Unknown:** real takes, the ear on a sudden change of tempo at a split, all times on a phone.
