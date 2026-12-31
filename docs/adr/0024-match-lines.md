# 0024: Match all bends each track onto the lines of one leader, with the points of Even out

- **Status:** Accepted on 2026-12-31 by the Production Manager: the Product Owner approved the design and asked for the work to go on; nothing here changes what they approved. The objections are in the design
- **Date:** 2026-12-31
- **Feature:** 011-match-lines
- **Design doc:** [011-match-lines](../design/011-match-lines.md)
- **Builds on:** [0019](0019-automatic-tempo.md) (beats, `match`), [0022](0022-marks-and-a-varying-tempo.md) (`evening`, `SpeedMap`), [0023](0023-sections.md)

## Summary for the Product Owner

- **Why 010 disappointed, measured:** when a player wavers by 2 or 3%, one speed ends up 0.3 to 0.4 s off somewhere (median), and **Match** refused 4 pairs of tracks in 10. With this ADR it refuses none of them, and 9 beats in 10 land within 0.035 s.
- **You can hear it first, see it second:** a first pull request matches all tracks line on line, a second one brings the words in the lanes.
- **What I cannot promise:** that it sounds good on your takes, and that a track is on the *right* beat. It can be a whole beat late (3 or 4 in 100 here) and still say "✓ together". Drag it by a beat and tap again.

## Context

**Where the figures come from.** *Measured*: throwaway C++ in this container, with the code of `beat/`: made beats, and 160 sounds of 75 s by FluidSynth (drums, guitar, bass, sax, violin; 84 to 140 BPM; players who waver by 0, 1, 2, 3%). "Waver 3%": the speed wanders by 3% rms, 6% at most. **No real take, no phone, and nobody has listened.** The rest is read in the code, or *assumed*, and then said.

## Options

| How to bend | For | Against |
|---|---|---|
| **The tightest string through ±0.02 s around each line** | The gentlest by construction: no other path has a smaller largest stretch. Straight where one speed is enough. Few points. About 40 lines | None found |
| A point at each beat, exactly on its line | Simplest | A steady player limps; 6,200 points for 31 minutes |

| Where to keep it | Verdict |
|---|---|
| **`Track.evening`**, as it is | Chosen: sound, waveform, project file, Undo, cuts, **As played**, *Save this sound* work already |
| A second list beside it | Lost: two stretches to combine, a new project version |

## Decision

1. `matchLines` in `beat` does it all: `match` for the BPM, the place and **the count**, then the string. Pairs come from the count, never from the nearest line.
2. The result is written in `Track.evening`. **No new project version** (6, or 7 with sections). Older apps that read these play it.
3. One leader for the window. `byHand` and `sectionsByHand` are deleted.
4. **The beat finder follows wavering players better:** `kTightness` in `BeatPath.cpp` goes from 400 to 100 (this amends 0019). Without it, line by line does harm:

| 1,152 matches, waver 0 to 3% | 400, today | **100** |
|---|---|---|
| The count slips by a beat on the way | 222 | **0** |
| Not sure | 58 | **0** |

The 96 tests of `beat` pass with both. The 39 sounds with even lines keep them. The trial of 0019 on the PO's takes must be repeated, as they are not in the repository.

### The rule

- **Known beats.** *Steady found beat:* its even lines, from the first clear beat to the last. *Not steady:* its clear beats. *Marks without a found beat:* the marks. *Both:* the found beats, where a mark replaces the one of its count.
  - The mark is compared with the found beats beside it, not with the one it replaces: that one may be the wrong one. If the marks are over 0.08 s off in the median, all found beats move by that (the user counts the offbeat). If marks disagree with each other by over a quarter of a beat, only the marks count.
  - `MarkedBeats.grid` stays as in 010, for the BPM, **Even out** and the advice to split. `MarkedBeats.known` is new, and **the lines are drawn from it**, so they go through the marks. The BPM and the count of 010 do not change. `known` counts the marks from their common shift, so its counts can differ from those of `grid`.
- **The leader** is cleaned first of its own wrong beats, by the same rule, against its average line by count. Its marks are trusted. **A beat that the track plays too comes back** (step 6 of [Wrong beats](#wrong-beats)). Before its first line and after its last, its lines go on evenly. `apartFrom` counts a beat as together on a cleaned line or on the leader's beat as found.
- **Pairs.** Beat `c` of the track goes with beat `shift + c * count` of the leader. Where that is not a whole number (a track counted twice as fast), the beat is not pulled: it moves with its neighbors.
- **`match` with `alongLines`** differs in three ways: no refusal for being far from one line; the place moves by whole beats of the finer count only (half beats put 88 of the 1,152 half a beat off, whole ones none); a start before 0:00 is left to `matchLines`.
- **The string.** `d` = how far each beat is from its line at the matched speed. Flat before the first beat and after the last, inside `d ± 0.02` between. From a point, keep the range of slopes that passes all beats so far; when it is empty, the next point is at the beat that closed it. If 0 is always inside, there are no points: the result of 010.
- **Wrong beats** are left out before the string is made: [below](#wrong-beats).
- **0:00.** If the start would be before it, the sound before the first beat is shortened, within 150%. If that is not enough, all goes one beat later.
- **A count that is not sure** (`unsure`): one speed for the whole section.
- **Over 1,000 points:** 0.02 grows by 0.005 until they fit.
- **A track that is "✓ together" already is left as it is.** So a second tap changes nothing, by construction, and there is no step.
- **Otherwise it starts from the recording:** the track without `evening`, its start moved back by the shift of its points, as **As played** does.
- **A repeated part** (a frame of the recording heard twice): the string is skipped, one speed. As a leader, such a track needs nothing: its lines are those heard.

### Wrong beats

Third version, after two refusals of task 1. The first judged beats by the string and dropped real ones at a slowing end; the second compared each with its nearest neighbors, and two wrong beats explained each other. **Now all beats are judged together: the cheapest way through them is kept.** Leaving a beat out has a price, and so has each sudden change of speed between the beats kept. A wrong beat makes two or three such changes, a real change of tempo only one, a gradual one none.

Beats are `Aim`s: `at`, and `by`, how much later the line is. All seconds are as heard.

1. **Who is judged:** found beats only, among themselves, as if marks were not there. Marks are never left out here. A beat whose line is a mark of the leader is taken at `by - bump` where that is nearer to the line between the two beside it. Under 4 found beats: nothing is left out.
2. **Prices.** A beat left out: 1, but 0.7 for the first three and the last three. A kept beat with kept neighbors at distances `g1` before and `g2` after, and slopes `s1`, `s2` of `by` on each side: `e = |s2 - s1| * min(max(g1, g2) / 2, 1.5 * min(g1, g2))`, price `min((e / 0.045)², 1.9)`. With even beats, `e` is how far the beat is from the line between the two beside it. The first and the last kept beat have no such price.
3. **The cheapest choice**, by dynamic programming: at most 8 beats left out in a row, also at each end. State: the last kept beat and how many were skipped before it. That is 9 states and 81 steps for each beat, exact, in one pass.
4. **A hard change that stays** (price 1 or more after step 3) at a kept beat that has at most `min(8, kept / 4)` kept beats before it, or at most that many after it: all beats beyond it, on the side of the end, are left out. What is past it could be real or not, so nothing is bent toward it. Elsewhere, that one beat is left out.
5. **What does no harm comes back:** the string is made through the kept beats, marks included. Beats left out that are within 0.05 s of it are kept after all. Once, not repeated.
6. **For the leader, in `matchLines`: a beat that the track plays too is real.** For each leader beat left out that has a track beat, take `by` of that pair with the leader's beat as found. If it is within 0.03 s of the line between the nearest pairs on each side whose leader beat was kept (or of the only one, at an end), the leader's beat comes back. So a sudden ending that both play is not touched.
7. Then beats beside a part outside 70 to 150% are left out one by one, marks too, the one farthest from the line between its neighbors first.
8. **Not sure**, nothing changes: over a quarter left out after all this, or, with 8 found beats or more, a total price in step 3 over half their number. (This replaces the "rough" beats.)

It takes about 150 lines (estimate) and replaces about 110 (`oddOfOne`, `oddOf`, `isRough`, the first loop of `dropWrong`). The prices were tuned on the cases below: they are to be looked at again on real takes.

**Measured on the same cases and seeds**, the reviewer's probes and mine, beats 5 ms off, 10 to 15 ms in the random tracks:

| Case | 56990e7 | 5614a9c | **This rule** |
|---|---|---|---|
| Identical copies, slowing by 0 to 50% or speeding up by 21 to 30%: most that a beat moves | 0.257 s | 0 | **0** |
| 300 identical copies, sudden and gradual changes up to 30% anywhere: beats left out | not run | the last one, sometimes | **none** |
| One beat 0.1 s off at an end, left out, 60 / 90 / 120 / 180 BPM, of 300 | 0 / 110 / 224 / 300 | 214 / 299 / 300 / 300 | **300 / 300 / 300 / 300** |
| Track: two wrong beats side by side, one apart, three apart, at the ends, one beside a gap; 100 to 160 BPM: largest stretch | 13.1% | 29.9% | **0** |
| Leader: the same, 12 cases of 600 each: results with a good beat over 0.05 s off | 980 | 1,649 | **0** |
| Track, 4% wrong, waver 2%: wrong beats not named | 14 of 3,197 | 157 | **1** |
| Leader, 4% wrong: results with a good beat over 0.05 s off, of 400 | 1 | 58 | **0** |
| 5% wrong in the track, 3% in the leader, and a gap of 30 beats: wrong beats not named | 27 of 3,399 | 224 | **20** (3 without step 6: probably beats wrong by chance the same way in both, which bend nothing) |
| The same: results with a good beat over 0.05 s off, of 400 | 1 | 23 | **0** |
| Good beats left out: 3% waver / with a gap / 4% wrong / steady, 25 ms off | 0.001 / 0.004 / 0.065 / 0% | 0 / 0 / 0.059 / 0.013% | **0.015 / 0.175 / 0.001 / 0%** |
| Refused, 90 to 180 BPM, waver 0 to 6%, up to 35 ms off, 5,400 tracks | 0 | 0 | **0** |

**Groups moved together** by 0.12 or 0.15 s, 90 to 180 BPM: bent, of 200 (leader / track the worse of the two)

| Beats in the group | 56990e7, middle / end | 5614a9c, middle / end | **This rule, middle / end** |
|---|---|---|---|
| 2 | 16 / 155 | 50 / 0 | **0 / 0** |
| 3 | 81 / 200 | 200 / 200 | **0 / 5** |
| 4 | 145 / 200 | 200 / 200 | **0 / 26** |
| 5 | 181 / 200 | 200 / 200 | **0 / 17** |
| 6 | 194 / 200 | 200 / 200 | **1 / 7** |
| 7 | not run | not run | **42 / 10** |
| 8 | not run | not run | **200 / 10** |
| 9 and more | not run | not run | **200 / 200** |

**What is given up:**
- **More good beats are left out around a gap:** 0.175%, about one in 600. It costs a "mark near", and no wrong bend was seen.
- **A group of 4 or 5 at the very end** is still followed in up to about 1 case of 8, without being named. From one or two tracks it cannot be told from a player who comes in late.
- **In the middle, a group of 7 is bent in about 1 case of 5, and 8 or more beats moved together (two bars of 4) always; at an end, 9 or more**, without being named: leaving them out costs more than two changes of speed. They are taken as the player's. Raising the limit would drop real playing.
- **With beats 20 to 30 ms off, or slow and wavering playing,** 5 to 16% of good beats can be left out: to be looked at on real takes.
- **A real sudden change in the last 8 beats of one track only** is named, and not followed.
- `LinesTest` stays as it is and passes in the prototype. The exception in `ACopyOnItsLeaderIsTogetherAndKeptWhateverItsTempoDoes` for the last beat must go: `leftOut` is always empty.

**Tests to add**, each in the track and in the leader, 20 fixed seeds, 5 ms off, 100 beats, under 1 s in all in debug:

| Test | Limit |
|---|---|
| Two wrong beats: +0.1 +0.1 side by side; +0.12, good, -0.12; +0.15 +0.15 at each end. At 100, 120 and 160 BPM | In the track: `leftOut` is these two. In both: no bend, good beats within 0.03 s |
| One +0.15 before and after a gap of 8 beats, same tempos | The same |
| 3 to 5 beats +0.15 in the middle | The same |
| One 0.1 s off at each place, the ends too, at 60, 90, 120, 180 BPM | `leftOut` is that beat |
| 40 random tracks, waver 2%, 4% wrong by 0.1 to 0.2 s, in the track, then in the leader | At most 1 wrong beat not named; no good beat over 0.05 s off |
| Steady, 25 ms off, no wrong beat | `leftOut` empty |


### What it gives

| Measured | Result |
|---|---|
| AC1, one wavers by 3%, beats 0.015 s off | Stretch 4.9% (median of tracks), 7.3% at most; no beat left out |
| AC2, both waver by 3% | 7.7%, 12.2% at most |
| AC6, steady, a mark on each beat up to 0.03 s off | At most **4.8% at 120 BPM**, 6.4% at 150, **9.3% at 200** |
| AC7, one beat 0.1 s off, 60 to 180 BPM | Left out in 300 of 300 at each tempo, the first and the last beat too. No good beat is left out, also beside a mark 0.1 s off |
| The same, 0.05 s off | About half are left out, the others are kept for a stretch of about 3%. At an end, 0.07 s off: a third to a half are left out |
| Sounds: distance of true beats | 90% within 0.035 s, 98% within 0.048. With one speed: 90% within 0.09 to 0.12. Stretch 14% at most |
| On another beat than played, whole beats | 40 of 1,152 |
| Points, 31 minutes at 200 BPM, 3% | 1,270 at 0.02; 1,000 at 0.03. A song of 5 minutes: under 250 |
| Time for 6,200 beats, 8% of them wrong | `apartFrom` 4 ms here, `matchLines` 34 ms in the probe. Step 6 is 23 of them, with a plain search for each beat; a sorted list should avoid most (assumption) |

The sound adds 12.5 ms at most (0022), so 0.04 s of AC1 holds.

### One leader, and the lanes

- `MatchState.reference` is the track the user chose, else the first in the window with a clear beat or two marks. It no longer depends on `currentId`, and the first **Match all** fixes it. It is not saved: in an opened project the first one leads, and tracks that are together stay together.
- **Lane states** are worked out in `MatchTool.shown`, as `lines` and `marked` are, and kept until the track, its beats or the leader change. So the drawing only reads them. `apartFrom` is measured on beats as heard, through `SpeedMap`; it needs no memory of a tap, so an opened project has them once its beats are found.
- **Together:** no known beat over 0.03 s off. **Mark near:** up to 1 beat in 10 is off, never over 4 in a row; or `unsure`. **A part repeats:** not together, with a repeated part. **Mark two beats:** no known line. Else **apart**. While searching: nothing. (The shares of "mark near", and the 0.08 s and the quarter of a beat above, are *assumed*, not measured: constants to look at on real takes.)

## API

Nothing here is real-time. All C++ is pure, any thread. `matchLines` runs on the worker of `BeatSearch`; `apartFrom` on the main thread, as `marked` does.

```cpp
// beat/Marks.hpp: MarkedBeats gets
Grid known;                      ///< Not steady: the marks and the found beats that hold. Counts as `grid`. linesAcross(known) is drawn.
// beat/Match.hpp: Matched gets `double shift` (beats of the reference at count 0 of the track), match a last parameter
std::optional<Matched> match(const Placed& reference, const Placed& track, bool trackFromMarks = false, bool alongLines = false);

// beat/Lines.hpp (new). md_beat
struct Bend { double time = 0; double by = 0; };  ///< Seconds of the sound, and how much later it goes, both at 100%.
struct LineMatch {
    std::uint32_t tempo = 10000;
    double start = 0;             ///< On the time line, at 0 or later, the first bend included.
    std::vector<Bend> bends;      ///< In order, 1,000 at most. Evenly between two, as recorded outside. Empty: one speed.
    std::vector<double> leftOut;  ///< Times of the known beats that were left out.
    double most = 0;              ///< Largest change of speed, 0.04 is 4%.
    std::size_t leaderGrid = 0, trackGrid = 0;
    double count = 1;             ///< Beats of the leader for one of the track.
};
/// `marks`: times of the beats that are marks. `bend` false: one speed (a repeated part, a count that is not sure).
/// Empty: not sure. Throws std::invalid_argument: a tempo of 0, marks out of order.
[[nodiscard]] std::optional<LineMatch> matchLines(const Placed& leader, const Placed& track, std::span<const double> marks, bool bend,
                                                  std::span<const double> leaderMarks = {});

struct Apart { double most = 0; std::vector<double> far; std::size_t known = 0; bool few = false; };
/// How the track is heard now. far: times of the known beats over 0.03 s from their line. few: "mark near". Empty: no beats in one of them.
[[nodiscard]] std::optional<Apart> apartFrom(const Placed& leader, const Placed& track, std::span<const double> leaderMarks = {});
```

```kotlin
// PlacedSection gets `marks`, the leader's marks in seconds from the section's start: both functions trust them.
// BeatEngine. The leader as matchSections takes it: with sections, `asOne` joins them. Null: not sure, or failed and logged
fun matchLines(leader: List<PlacedSection>, leaderStart: Double, track: PlacedBeats, marks: DoubleArray, bend: Boolean): LineMatch?
fun apartFrom(leader: List<PlacedSection>, leaderStart: Double, track: PlacedBeats): Apart?
// MarkedLines gets `known: FoundBeats`, what both take. beats.strongest: the BPM of `grid`, the lines of `known`
// tracks/LineMatch.kt (new). Pure
internal fun Track.bent(match: LineMatch): Track          // tempo, start and evening; the first point carries the shift, as in 010-11
// tracks/LaneStates.kt (new). Pure
sealed interface LaneState { data object Leads; Together; Apart; MarkTwoBeats; PartRepeats; data class MarkNear(val at: Long) }  // ticks
// MatchState
val lanes: Map<Int, LaneState>                            // empty without the Tempo tool
```

`bent` turns bends into points of the recording as `EvenTool.points` does (cuts between two points included): that function moves to `LineMatch.kt` and both use it.

**Deleted:** `byHand`, `sectionsByHand` and `kept` in `MatchTool` (state, `Step`, session, tools, texts); `marksChanged`; `MatchSaid.Done.apart` and its texts for tracks without sections. A track **with sections** keeps the path of 010, its `evening` included, until part 2.

## Tests

| Where | What | Limit |
|---|---|---|
| `LinesTest` (C++) | AC1, AC2, AC6, AC7, AC8 on made beats, 20 fixed seeds each; no points where one speed is enough; 0:00; 6,200 beats | 0.02 s; the stretches above; 1,000 points; 1 s in all, debug |
| `LinesTest`, wrong beats | The cases [below](#wrong-beats) | Its own table |
| `MarksTest`, `MatchTest`, `BeatsTest` | `known` in the four cases; `alongLines`; one wavering sound whose count slips at 400 | 1 ms; exact count |
| `LineMatchTest` (Kotlin) | `bent`, then `ticksAt` of each beat, also with a cut; **As played** after it | 0.021 s; one tick |
| `MatchToolTest` | One leader for any current track; all are targets; one step; a second tap; a repeated part | `==` |
| `LaneStatesTest` | Each state; moved by 0.1 s, BPM by 2%, Undo; the drawing asks the engine nothing | |
| `NativeBeatsTest` | One match through JNI, project written and read again | `==` |
| Screens | Lane words, second line, "± 4%", 360 dp: **6 new at most**, and those of the deleted texts go | |

## Parts and tasks

**Part 1 is about 1,150 lines added and 480 removed.** It fits one pull request, but I propose two, so that the PO hears it sooner:

| Pull request | The PO can | Lines added |
|---|---|---|
| **1a `hear`** | Tap **Match all** and hear all tracks line on line, those set by hand too; the lines show it. The second line is that of 010 | 780 |
| **1b `see`** | Read in each lane if it is together, and where to mark | 370 |

| Task | What | Files | Lines | Needs |
|---|---|---|---|---|
| **1** | The engine, `kTightness`, JNI; `muffledduck-cli match` writes the bent sound | `beat/`, `bridge/jni/BeatJni.cpp`, `apps/cli/MatchCommand.cpp`, `tracks/{BeatEngine,NativeBeatEngine}`, `fakes/FakeBeats.kt` | +470 | |
| **2** | One leader, all are targets, "Match all" | `tracks/{MatchTool,TracksState,TracksController,TrackHistory,ProjectSession,SectionTool,MarkTool,TrackTempo}`, `ui/tracks/MatchRow`, `ui/Phrases` | +50, -200 | |
| **3** | Line by line, lines from `known` | `tracks/{MatchTool,EvenTool}`, new `LineMatch` | +260, -50 | 1, 2 |
| **4** | Lane states, `marksChanged` deleted | new `tracks/LaneStates`, `tracks/{MatchTool,EvenTool,TracksState}` | +190, -30 | 3 |
| **5** | Words in the lanes, second line, "± 4%" | `ui/tracks/{TrackLanes,MatchRow,TempoPanel}`, `ui/{TempoPhrases,Phrases}` | +180, -200 | the types of 4 |

**In parallel: 1 with 2; then 4 with 5**, once `LaneState` is committed. No file is in both. 3 is alone. 1a changes the JNI: run the nightly checks once before its merge.

- **Part 2 `sections`**, about 350 lines: bends for each section in `matchSections`, the splits held in place. Short ADR of its own, after the PO has judged part 1.
- **Part 3 `find-the-place`**, about 120.

**How the PO hears it soonest.** After task 1, before any app: the PO gives two or three takes of one song in the session, and gets back the leader with each take bent, as WAV. If it limps, stop there: 470 lines spent. Without takes, the first listening is 1a on the phone.

## Objections to the design

1. **AC6 cannot hold at any tempo:** the shorter the beat, the more 0.03 s weighs. *Proposed:* "no part is over 5% from the speed of its section **at 120 BPM or slower, 10% at 200**."
2. **AC7, slow songs.** Withdrawn: with the rule of [Wrong beats](#wrong-beats) it holds from 60 BPM up. The design can drop "at 90 BPM or faster".
3. **"After a count that is not sure, the section keeps one speed."** Beats before that place could be bent, those after not: the two halves would not fit. *Proposed:* "**With** a count that is not sure, the **whole** section keeps one speed, and that place is named."
4. **"Never heard at the same time as the leader: it gets its BPM."** Two such tracks that play together would not be together. *Proposed:* delete this row and "same BPM": the lines of the leader go on past its ends, and all tracks use them. One rule less.
5. **AC6, "the samples are those of the Match of 010":** not where 010 chose a half beat, or moved a track a beat later for a few ms before 0:00. *Proposed:* add "**if it was on the same beats**".
6. **"A mark wins over the found beat next to it"** says nothing of the other found beats. *Proposed:* add "The others stay known, unless the marks contradict them."
7. **"✓ together" cannot know which beat is the right one.** *Proposed*, under *Lanes*: "It says that the lines meet, not that the bars do. A track a beat late: drag it by a beat, then **Match all**."

## Consequences

- **Harder:** wavering tracks now change much more than before. **Undo** and **As played** are the ways back.
- The new `kTightness` also changes the lines that wavering tracks show before any tap.
- **Before ▶,** each bent track needs its splices planned: 0.27 s for 2 minutes here (0022), *assumed* ten times that on a phone, so about 20 s for 7 such tracks the first time. It is done ahead while nothing plays, and the wait is shown.
- **Unknown until real takes:** how the bends sound, above all on drums; how often found beats are wrong in a room; whether violins and voices have a clear beat (3 of 16 made violins that waver by 2 or 3% did); whether 0.02 s is heard; every time on a phone.
