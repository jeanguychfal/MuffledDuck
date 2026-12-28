# 010-tempo-marks: See the beats at once, mark them by hand, let Match do the rest

- **Status:** Draft, waiting for the PO on the direction and [three questions](#open-questions-for-the-po)
- **ADRs:** none yet. Builds on [0018](../adr/0018-tempo-by-splices.md) (sound) and [0019](../adr/0019-automatic-tempo.md) (beats)
- **Changes:** Tempo and Automatic tempo of [008](008-sound-tools.md). What is not said here stays as in 008

## Goal

Put two tracks together when the app cannot do it alone, without working out a percentage. The user says **where a beat is**; **Match** does the rest.

**One rule to remember: lines show, Match changes.** Adding, moving or removing a line never changes the sound.

| Word | What it is | Drawn as |
|---|---|---|
| **Line** | A beat that the app found or worked out | Thin, no handle |
| **Mark** | A beat that the user placed. It is always right for the app | Three times as thick, with a round **handle** at the bottom |

## Main path

"sax", a solo, is slower than "guitar".

1. Choose "sax", **Tools > Tempo**. Lines appear on the guitar, in the list and in the large view. The sax has none: "No clear beat in *sax*. Mark two beats."
2. **▶**, and tap **Mark a beat** on four beats in a row. Four marks appear. From the second one on, **thin lines fill the rest of the sax**. "Now mark a late beat too."
3. Pause, go near the end. Tap a beat of the waveform, then **Mark a beat**. The lines between the marks spread out evenly again. "100.0 BPM, *guitar* 104.0".
4. **Match.** The marks of the sax go onto the lines of the guitar. "104.0 BPM, as *guitar*".
5. **▶** to listen. If a place is wrong, drag its mark or add one there, then **Match** again.

**Two tracks with a clear beat:** open **Tempo**, tap **Match**, as today.

## Screens

Portrait, 360 × 640. The bar and the navigator do not change and are not drawn. Distances are not to scale.

```
 Tempo just opened                     Four beats marked
│ No clear beat in sax. Mark two … │  │ Now mark a late beat too.        │
│ guitar                           │  │ guitar                           │
│  ▂▅│▂▁▃▅│▁▂▅▃│▁▃▅▂│▂▅▃▂│▃▅▂▁│▅▃  │  │  ▂▅│▂▁▃▅│▁▂▅▃│▁▃▅▂│▂▅▃▂│▃▅▂▁│▅▃  │  the list, on the same
│ sax · no clear beat              │  │ sax                              │  times as the large view
│     ▂▅▃▂▁▃▅▂▁▂▅▃▂▁▃▅▂▁▂▅▃▂▁▃▅▂▁  │  │     ▂┃▃▂▁▃▅┃▁▂▅▃▂┃▃▅▂▁▂┃▃▂▁▃▅│▁  │
│ 0:00.00      sax        0:04.00  │  │ 0:00.00      sax        0:04.00  │
│    │▂▅▃▂│▃▅▂▁│▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁  │  │    │▂▅▃▂│▃▅▂▁│▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁  │  │ guitar, upper half
│     ███████████████████████████  │  │     █┃█████┃█████┃█████┃█████│█  │  ┃ mark, │ line of sax
│                                  │  │      ●     ●     ●     ●     │   │  ● handle
│ ▶ 0:00.00/0:48.00  (Only this)   │  │ ▶ 0:03.40/0:48.00  (Only this)   │
│ [Mark a beat]  [Match]   [Done]  │  │ [Mark a beat]  [Match]   [Done]  │  48 dp
│ [−] 100% [+]      [to guitar ▾]  │  │ [−] 100% [+]      [to guitar ▾]  │  48 dp

 After Match                           The cursor on a mark
│ 104.0 BPM, as guitar             │  │ 104.0 BPM, as guitar             │
│ guitar                           │  │ guitar                           │
│  ▂▅│▂▁▃▅│▁▂▅▃│▁▃▅▂│▂▅▃▂│▃▅▂▁│▅▃  │  │  ▂▅│▂▁▃▅│▁▂▅▃│▁▃▅▂│▂▅▃▂│▃▅▂▁│▅▃  │
│ sax · tempo 104%                 │  │ sax · tempo 104%                 │
│    ┃▂▅▃▂┃▃▅▂▁┃▅▃▂▁┃▅▂▁▂│▃▂▁▃│▂▁  │  │    ┃▂▅▃▂┃▃▅▂▁┃▅▃▂▁┃▅▂▁▂│▃▂▁▃│▂▁  │
│ 0:00.00      sax        0:04.00  │  │ 0:00.00      sax        0:04.00  │
│    │▂▅▃▂│▃▅▂▁│▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁  │  │    │▂▅▃▂│▃▅▂▁│▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁  │
│    ┃████┃████┃████┃████│████│██  │  │    ┃████┃████┃████┃████│████│██  │
│    ●    ●    ●    ●    │    │    │  │    ●    ◉    ●    ●    │    │    │
│ ▶ 0:00.00/0:46.20  (Only this)   │  │ ▶ 0:01.00/0:46.20  (Only this)   │
│ [Mark a beat]  [Match]   [Done]  │  │ [Remove mark]  [Match]   [Done]  │
│ [−] 104% [+]      [to guitar ▾]  │  │ [−] 104% [+]      [to guitar ▾]  │
```

Landscape and a wide PC window: the drawings are the same, and the column of 208 dp has the controls.

```
┌────┬──────────────────────────────────────┬──────────────────┐
│tabs│ Now mark a late beat too.            │ sax              │
│    │ guitar ▂│▃▂▁▃│▂▁▂▅│▂▁▃▅│▁▂▅▃│▁▃▅ │ [Mark a beat]    │
│    │ sax      ▂┃▃▂▁▃▅┃▁▂▅▃▂┃▃▅▂▁▂┃▃▂▁ │ [Match][to gui…▾]│
│    │  (large view, as above)              │ [−] 100% [+]     │
│    │ [−] [══╔════╗══════════════════] [+] │ [Done]           │
└────┴──────────────────────────────────────┴──────────────────┘
```

## Behavior

### Lines as soon as Tempo opens

- **On every track, in the list and in the large view, where its beats are heard now.** They are the lines of 008, shown before **Match** and on all lanes. Large view, as today: the reference in the upper half, the current track in the lower half.
- **They appear track by track**, the current one and the reference first. Meanwhile: "Finding the beats… 40%". Nothing waits: play, mark, move, **Done**. By estimate 2 to 4 s for a track of 2 minutes on a phone, up to half a minute for eight.
- **A track without a clear beat has no lines, and its lane says "no clear beat"**, until it has two marks. This is more than 9 solos in 10. The app does not draw a guess.
- When lines would be too close, one in 2, 4, 8… is drawn: 8 dp apart at least in the large view, 16 in a lane, where they would hide the waveform. Marks are always drawn.
- They go when the tool closes. They follow a move in the list, a cut, a copy and the tempo.

### Marks: one button, one drag

| To | Do |
|---|---|
| **Add** | **Mark a beat**: a mark at the cursor. While playing, at what is heard when the finger touches the button |
| **Move** | Drag it. Within 16 dp of a mark, at any height, the finger holds the mark. The dotted line of today crosses all tracks |
| **Remove** | Tap it: the cursor goes onto it, and the button reads **Remove mark**. While playing, the button always adds |

- **The button puts the mark on the start of the nearest note within 0.1 second**, if there is a clear one, as nobody taps exactly. A drag puts it exactly where the finger leaves it.
- A new mark less than 0.15 second from another replaces it.
- **Elsewhere, one finger scrolls the time**, a tap moves the cursor, two fingers zoom, as today. **The drag that stretched the track is removed**: with marks to drag, missing one by a few dp would change the sound.
- A tap within 8 dp of a thin line puts the cursor on it. **Mark a beat** then confirms that beat.
- Marks belong to the track. They stay on their sound through a cut, a move or another tempo; in a copy, they show in each copy. Two tracks of one recording have their own.
- One mark added, moved or removed is one step of **Undo**. It does not interrupt the playback.
- **They are saved in the project**, unlike the found lines. ***Save this sound*** keeps them on their beats.
- **Bluetooth headphones** play late, so marks tapped while listening may land late. Tap on the drawing instead, or check them zoomed in.

### How the app fills in the lines

| The track has | Its lines |
|---|---|
| A found beat, no mark | Those found |
| A found beat, one mark | Those found, moved together so that one is on the mark. This corrects a beat found half a beat off |
| A found beat, two marks or more | Evenly spaced from mark to mark; beyond, at the found spacing |
| No found beat, one mark | The mark alone: "Mark one more beat." |
| No found beat, two marks or more | Evenly spaced from mark to mark; beyond, at the spacing of the marks nearest to that end |

- **Marks need not be on every beat.** The app counts the beats between two marks, from the found beat, or else from the marks that are closest together. With two marks only, it takes the count that asks for the smallest change of tempo.
- **The count is seen before Match:** if the lines do not fall on the beats, add a mark where they leave them.
- When two marks are too far apart to be sure of the count: "Not sure of the beats near 0:24. Mark one there."

### What Match does

**The first mark goes onto the nearest line of the reference. The next lines follow, one by one.** So the user puts the track roughly in place first, as today.

| Marks in a track that is matched | Result |
|---|---|
| None | As today, to the last detail |
| One, with a found beat | The found tempo, and that mark exactly on a line of the reference |
| One, no found beat | The track moves so that its mark is on a line. The tempo stays: "Moved onto the beat. Mark one more to set the tempo." |
| Two | Tempo and place: both marks are on lines. If a beat was found and they are less than 8 beats apart, the found tempo is kept, as it is more exact |
| Three or more, **part 2** | One tempo, the best for all marks. If one stays more than 0.05 s away: "Matched on average: beats up to 0.12 s apart." |
| Three or more, **part 3** | A tempo from mark to mark: [every mark is on a line](#one-tempo-or-one-from-mark-to-mark) |

- **Marks on the reference** correct or replace its lines in the same way. The reference never moves.
- **Neither has a clear beat:** mark two beats or more in each. Tap "guitar" in the list, mark, tap "sax", mark, **Match**.
- The reference chosen in advance is the first other track with a clear beat **or two marks**.
- **Match** still changes the other tracks too, each by its own marks if it has some, but not those whose percentage was set by hand. One step of **Undo**.
- Half and double tempos still go together.
- **A beat off?** The app still knows beats, not bars. Drag the track in the list by a beat: it sticks to the lines, as today.

### The percentage

It becomes the result, and a last fine correction. **−**, **+** (0.1%) and typing stay, on the second line. **The slider goes**: 1% is too coarse to match by ear, and it was what made the tool look like a percentage to guess.

### One tempo, or one from mark to mark

**Recommended: one from mark to mark, as part 3.** A player does not keep one tempo. With one number, a third mark cannot land, and the lines would not "clip" as asked.

- **What is heard:** the same pitch, and no click or gap where the tempo changes. Differences of 1 to 3% should be hard to notice; above about 5% between neighbours, the music may be heard to push or drag. **This is an expectation: nobody has listened to it.** The PO listens before the screens of part 3, as for 008.
- **A mark in the wrong place is heard**, as a hurry then a wait. Few, well placed marks are better than one on every beat. Marks less than 2 seconds apart therefore share one tempo.
- Before the first mark and after the last, the nearest tempo goes on.
- The number shows the average. **−** and **+** change all of it alike; a typed number gives one tempo to the whole track.
- **What it costs:** the sound engine, the time line and the project file know one tempo for each track today. This is probably as much work as part 2.

### Without dragging, and spoken

The large view has four more actions: **Next mark**, **Mark before**, **Move the mark earlier**, **Move the mark later** (0.01 s). With the button, everything works without a drag. The second line is read aloud. A lane says "3 marks" or "no clear beat". Marks and lines differ by thickness and handle, not by color.

## New texts

Mark a beat · Remove mark · no clear beat (in the lane) · No clear beat in *name*. Mark two beats. · Mark one more beat. · Now mark a late beat too. · Not sure of the beats near *0:24*. Mark one there. · Moved onto the beat. Mark one more to set the tempo. · No clear beat in *name*. Mark two beats in it. (the reference) · No clear beat found. Mark two beats in each track. · Two marks need a tempo outside 70 to 150%. Move one. · *n* marks · Next mark · Mark before · Move the mark earlier · Move the mark later

**Removed:** "Drag a beat under the same beat of another track." and every "Set the tempo by hand." The second line keeps its height: long names are shortened as in 008.

## States

| State | What the user sees | What they can do |
|---|---|---|
| Finding the beats | "Finding the beats… 40%", lines track by track | Everything. A tap on **Match** waits for the rest, as today |
| No clear beat, no mark | "No clear beat in *sax*. Mark two beats." | Mark |
| Marks less than 8 beats apart, no found beat | "Now mark a late beat too." | Mark near the end, or **Match** at once, less exact |
| Marked | "100.0 BPM, *guitar* 104.0" | **Match** |
| Count not sure | "Not sure of the beats near 0:24. Mark one there." | Mark. **Match** still works, with the likeliest count |
| Reference without beat or marks | "No clear beat in *guitar*. Mark two beats in it." | Mark it, or choose another |
| Marks that cannot be matched | "Two marks need a tempo outside 70 to 150%. Move one." | Nothing has changed. Move or remove one |
| One track only | Its lines; **Match** disabled | Mark, add a track |
| A file cannot be read, no room, permission | As in 008 | As in 008 |
| A take, a call, app in background | As in 008. A mark being dragged goes back | All marks made are kept |

## Parts

| Part | What the user can do with it | Acceptance criteria |
|---|---|---|
| 1 `lines` | See the beats of every track as soon as **Tempo** opens | AC1 to AC6 |
| 2 `marks` | Mark beats by hand and **Match** from them, with one tempo for each track | AC7 to AC20 |
| 3 `stretches` | Every mark lands on a line, also when the player speeds up and slows down | AC21 to AC24 |

Until part 2, the drag, the slider and the texts stay as they are.

## Acceptance criteria

**Part 1**

- **AC1:** Opening **Tempo** shows the lines of every track with a clear beat, in its lane and in the large view, without a tap on **Match**. No tempo, start or step of **Undo** changes.
- **AC2:** The lines of a lane are where the beats are heard, within 0.03 s, also after a move, a cut, a copy or another tempo. With one track, its lines show.
- **AC3:** Each track gets its lines when its own search ends, the current one and the reference first. Meanwhile **▶**, moving, choosing a track and **Done** work.
- **AC4:** A track without a clear beat has no line and its lane says "no clear beat"; this is not said while it is still being searched.
- **AC5:** Lines are 8 dp apart or more in the large view and 16 in a lane. Closing the tool removes them.
- **AC6:** With no mark, **Match** gives the same tempos, starts and steps as before this feature.

**Part 2**

- **AC7:** **Mark a beat** adds a mark at the cursor, or while playing at what is heard when the button is touched; on the clear note start nearest within 0.1 s, else exactly there. The playback goes on.
- **AC8:** A drag that begins within 16 dp of a mark moves that mark only. Elsewhere it scrolls. Neither changes a tempo, a start or a sample.
- **AC9:** A tap on a mark puts the cursor on it and the button reads **Remove mark**; it removes that mark only. While playing, it always reads **Mark a beat**.
- **AC10:** Adding, moving and removing are one step of **Undo** each, and so is a **Match**, tempos and starts together.
- **AC11:** Marks and lines can be told apart in a screenshot without color, in both themes, in a lane too.
- **AC12:** On a track without a found beat, lines fill the whole track as soon as there are two marks, evenly spaced between them.
- **AC13:** After **Match** with two marks and no found beat, both are within 0.02 s of a line of the reference, the first on the one that was nearest to it.
- **AC14:** With one mark: on a track with a found beat, the mark is within 0.02 s of a line and the tempo is the found one; without, the tempo does not change.
- **AC15:** With four marks on beats in a row and one 70 beats later, each within 0.01 s of its beat, the count between them is right, or "Not sure…" shows.
- **AC16:** Two tracks without a found beat, with two marks or more each, are matched.
- **AC17:** Marks that need less than 70% or more than 150% change nothing, and the line says so.
- **AC18:** Marks follow cuts, copies, **Undo** and ***Save this sound***, and a project opens again with them. A project without marks opens in the version of before.
- **AC19:** Adding, moving, removing and matching work with the spoken actions alone. At 360 dp all controls fit on two rows, and with large text none is cut off.
- **AC20:** (Phone, by the PO) A solo of 2 minutes is matched to a guitar in under a minute, without touching the percentage.

**Part 3**

- **AC21:** After **Match**, every mark 2 s or more from its neighbours is within 0.02 s of a line of the reference, and the others within 0.05 s if they were that near to an even beat.
- **AC22:** On a steady note, the pitch stays within 5 cents, and no click is added where the tempo changes. ▶ and **Export** give the same samples.
- **AC23:** A track with no mark, one or two has one tempo, with the same samples as in part 2.
- **AC24:** (By the PO) Listened to and accepted, before its screens, at 1, 3 and 5% between neighbours.

## Not in this version

Bars and first beats · a metronome or a fixed grid · typing BPM · choosing by hand the line onto which a mark goes · a tempo that glides from mark to mark · more than one tempo in a track without marks.

## Open questions for the PO

1. **Should every mark land exactly, by giving each stretch between marks its own tempo (part 3)?** *Recommended: yes*, after you have tried part 2. It is the only way for a player who speeds up and slows down. It costs about as much as part 2, and a badly placed mark is heard.
2. **May the slider and the drag that stretches the track go?** *Recommended: yes.* Marks do the same job. **−**, **+** and typing stay for a fine correction.
3. **Is a button right for adding a mark, rather than a tap on the waveform?** *Recommended: the button.* It also works while listening, and a tap still says where **▶** starts. A tap would save one gesture, but add marks by accident.

## For the Technical Architect

1. **Lines before Match:** `found` is filled only by a tap today. It must be filled track by track, off the main thread.
2. **The search stops while something plays.** Can it go on? If not, lines wait for the pause when **▶** comes first; AC3 must then say so.
3. **What is heard when the button is touched:** does the cursor allow for the delay of the output? Is that delay known with Bluetooth?
4. **Note starts:** can the rises (5 ms) give the nearest clear one, for a sax and a voice? Measure how often it is the wrong one.
5. **Lines from marks, the count, when it is "not sure", and `match` with marks:** pure C++ in `beat/`. The attacks between two marks may help to count. Measure on solos.
6. **Marks as frames of the recording**, in the track, each step and the project file. Which version of the file, and what an older app does.
7. **Part 3:** can `TempoSource` follow a broken line instead of `r n`, with its splices and `SplicePlans`? `Track.ticksAt` and `frameAt` are the only conversions, but the waveform is drawn as one even stretch.
8. **Size:** is part 2 under 2,000 lines? If not, saving marks in the project becomes a part of its own, right after.
