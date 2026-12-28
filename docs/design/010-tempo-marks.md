# 010-tempo-marks: See the beats at once, mark them by hand, let Match do the rest, section by section if needed

- **Status:** Direction [decided by the PO](#decided-by-the-po) on 2026-12-28, after a mock-up. [One question](#open-question-for-the-po) left. Waiting for the ADR
- **ADRs:** none yet. Builds on [0018](../adr/0018-tempo-by-splices.md) (sound) and [0019](../adr/0019-automatic-tempo.md) (beats)
- **Changes:** Tempo and Automatic tempo of [008](008-sound-tools.md). What is not said here stays as in 008

## Goal

Put two tracks together when the app cannot do it alone, without working out a percentage. The user says **where a beat is**; **Match** does the rest.

**One rule to remember: lines show, Match changes.** Adding, moving or removing a mark never changes the sound.

| Word | What it is | Drawn as |
|---|---|---|
| **Line** | A beat that the app found or worked out | Thin, no handle |
| **Mark** | A beat that the user placed | Three times as thick, with a round **handle** at the bottom |
| **Section** | A part of a track with its own tempo. A track is one section until the user splits it | Starts at a mark of full height, with its number in a **flag** at the top |

## Main path

"sax", a solo, is slower than "guitar".

1. Choose "sax", **Tools > Tempo**. Lines appear on the guitar, in the list and in the large view. The sax has none: "No clear beat in *sax*. Mark two beats."
2. **▶**, and tap **Mark a beat** on four beats in a row. Four marks appear. From the second one on, **thin lines fill the rest of the sax**. "Now mark a late beat too."
3. Pause, go near the end. Tap a beat of the waveform, then **Mark a beat**. All the lines adjust, still evenly spaced. "100.0 BPM, *guitar* 104.0".
4. **Match.** The marks of the sax go onto the lines of the guitar. "104.0 BPM, as *guitar*".
5. **▶** to listen. If a place is wrong, drag its mark or add one there, then **Match** again.

**Two tracks with a clear beat:** open **Tempo**, tap **Match**, as today.

**The sax slows down in the middle** (part 3):

6. With a few marks in each half, **Match** says: "Up to 0.16 s apart. Split near 0:23."
7. Tap the mark near 0:23, then **Split here**. A flag "2" appears on it. Nothing is heard yet.
8. **Match.** The first section is at 104%, the second at 106.1%. Both are on the guitar's lines.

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
│ 100%              [to guitar ▾]  │  │ 100%              [to guitar ▾]  │  48 dp

 After Match                           Part 3: two sections, after Match
│ 104.0 BPM, as guitar             │  │ 104.0 BPM, as guitar             │
│ sax · tempo 104%                 │  │ sax · 2 sections                 │
│    ┃▂▅▃▂┃▃▅▂▁┃▅▃▂▁┃▅▂▁▂│▃▂▁▃│▂▁  │  │    ┃▂▅▃▂│▃▅▂▁┃▅▃▂▁│▅▂▁▂│▃▂▁▃┃▂▁  │
│ 0:00.00      sax        0:04.00  │  │ 0:21.00 sax, section 2/2 0:25.00 │
│    │▂▅▃▂│▃▅▂▁│▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁  │  │    │▂▅▃▂│▃▅▂▁┃2▃▂▁│▅▂▁▂│▃▂▁▃│▂▁  │  a section start: full
│    ┃████┃████┃████┃████│████│██  │  │    ┃████│████┃████│████│████┃██  │  height, number in a flag
│    ●    ●    ●    ●    │    │    │  │    ●    │    ◉    │    │    ●    │  ◉ the cursor is on it
│ ▶ 0:00.00/0:46.20  (Only this)   │  │ ▶ 0:23.00/0:45.70  (Only this)   │
│ [Mark a beat]  [Match]   [Done]  │  │ [Remove mark]  [Match]   [Done]  │
│ 104%              [to guitar ▾]  │  │ 106.1%  [Join]    [to guitar ▾]  │
```

In part 3 the second row is `104%  [Split here]  [to guitar ▾]`, and **Join** takes the place of **Split here** when the cursor is on the start of a section. The cursor on another mark: **Remove mark** and **Split here**.

Landscape and a wide PC window: the drawings are the same, and the column of 208 dp has the controls.

```
┌────┬──────────────────────────────────────┬──────────────────┐
│tabs│ Now mark a late beat too.            │ sax              │
│    │ guitar ▂│▃▂▁▃│▂▁▂▅│▂▁▃▅│▁▂▅▃│▁▃▅ │ [Mark a beat]    │
│    │ sax      ▂┃▃▂▁▃▅┃▁▂▅▃▂┃▃▅▂▁▂┃▃▂▁ │ [Match][to gui…▾]│
│    │  (large view, as above)              │ 100% [Split here]│
│    │ [−] [══╔════╗══════════════════] [+] │ [Done]           │
└────┴──────────────────────────────────────┴──────────────────┘
```

## Behavior

### Lines as soon as Tempo opens

- **On every track, in the list and in the large view, where its beats are heard now.** They are the lines of 008, shown before **Match** and on all lanes. Large view, as today: the reference in the upper half, the current track in the lower half.
- **They appear track by track**, the current one and the reference first. Meanwhile: "Finding the beats… 40%". Nothing waits: play, mark, move, **Done**. By estimate 2 to 4 s for a track of 2 minutes on a phone, up to half a minute for eight.
- **A track without a clear beat has no lines, and its lane says "no clear beat"**, until it has two marks. This is more than 9 solos in 10. The app does not draw a guess.
- When lines would be too close, one in 2, 4, 8… is drawn: 8 dp apart at least in the large view, 16 in a lane. Marks are always drawn. All go when the tool closes.

### Marks: one button, one drag

| To | Do |
|---|---|
| **Add** | **Mark a beat**: a mark at the cursor. While playing, at what is heard when the finger touches the button |
| **Move** | Drag it. Within 16 dp of a mark, at any height, the finger holds the mark. The dotted line of today crosses all tracks |
| **Remove** | Tap it: the cursor goes onto it, and the button reads **Remove mark**. While playing, the button always adds |

- **The button puts the mark on the start of the nearest note within 0.1 second**, if there is a clear one, as nobody taps exactly. A drag puts it exactly where the finger leaves it. A new mark less than 0.15 second from another replaces it.
- **Elsewhere, one finger scrolls the time**, a tap moves the cursor, two fingers zoom, as today. **The drag that stretched the track is removed**: with marks to drag, missing one by a few dp would change the sound. A tap within 8 dp of a thin line puts the cursor on it. **Mark a beat** then confirms that beat.
- Marks belong to the track and stay on their sound through a cut, a copy, a move or another tempo. **They are saved in the project**, unlike the found lines. One mark added, moved or removed is one step of **Undo**. It does not interrupt the playback.
- **Bluetooth headphones** play late, so marks tapped while listening may land late. Tap on the drawing instead, or check them zoomed in.

### How the app fills in the lines

**One section has one tempo, so its lines are evenly spaced.** More marks make it more exact; they never bend it. Without a split, the section is the whole track.

| The section has | Its lines |
|---|---|
| A found beat, no mark | Those found |
| A found beat, one mark | Those found, moved together so that one is on the mark. This corrects a beat found half a beat off |
| A found beat, two marks or more | Placed by the marks. Spaced by them if the first and last are 8 beats apart or more, otherwise as found, which is more exact |
| No found beat, one mark | The mark alone: "Mark one more beat." |
| No found beat, two marks or more | The even spacing that is nearest to all the marks |

- **Marks beside their lines** show that the playing is not even, but not where it changes: one average tempo is off at the start, in the middle and at the end. After **Match**, [the app names the place](#sections-part-3).
- **Marks need not be on every beat.** The app counts the beats between two marks, from the found beat, or else from the marks that are closest together. With two marks only, it takes the count that asks for the smallest change of tempo. The lines show it before **Match**.
- When two marks are too far apart to be sure of the count: "Not sure of the beats near 0:24. Mark one there."

### What Match does

**The first mark goes onto the nearest line of the reference. The next lines follow, one by one.** So the user puts the track roughly in place first, as today.

| Marks in a track of one section | Result |
|---|---|
| None | As today: the same tempo and place |
| One, with a found beat | The found tempo, and that mark on a line of the reference |
| One, no found beat | The track moves so that its mark is on a line. The tempo stays: "On the beat. Mark one more to set the tempo." |
| Two | Both marks are on lines (or the found tempo, as above) |
| Three or more | One tempo, the best for all. If one stays more than 0.05 s away: "Matched on average: beats up to 0.16 s apart." From part 3, if one split helps clearly: "Up to 0.16 s apart. Split near 0:23." |

- **Marks on the reference** correct or replace its lines in the same way. The reference never moves. It is chosen in advance: the first other track with a clear beat **or two marks**.
- **Neither has a clear beat:** mark two beats or more in each. Tap "guitar" in the list, mark, tap "sax", mark, **Match**.
- **Match** changes the other tracks too, as today, each by its own marks if it has some. One step of **Undo**. Half and double tempos still go together.
- **A beat off?** The app still knows beats, not bars. Drag the track in the list by a beat: it sticks to the lines, as today.
- **A result under 90% or over 110% is told, in place of the calm text:** "Large change: 75.3%. Check the marks, or Undo." For a track that is not the current one: "Large change: *bass* 131%. Check it, or Undo." It stays until something else is done. Two marks badly placed and close together do this. Beyond that, the change is also likely to be heard.

### The percentage is information

- It is plain text at the left of the second row, that of the section where the cursor is. It is also in the lane, as today. **The slider, −, + and typing go.**
- **To correct:** a mark late in the track corrects the tempo; a drag in the list corrects the place.
- **"Set by hand" goes too.** It protected a typed number from the next **Match**. Now every tempo comes from the marks and the beats, so a second **Match** finds it again and changes nothing.
- **To leave a track out of Match, or go back to its own tempo:** the last line of the menu **to guitar ▾** is **As recorded**. The track goes to 100%, one step of **Undo**, **Match** leaves it alone, and the button reads **as recorded ▾**. Choosing a track in the menu puts it back in; nothing is heard until **Match**. It is saved in the project.
- **An older project** opens with its tempos and sounds the same, hand-set ones too. They are then like any other: the next **Match** may change them, names the tracks, and **Undo** takes it back.

### Sections (part 3)

- **A section starts on a mark**, because the count of the beats must go on from one to the next. **Split here** splits at the cursor, and first puts a mark there if there is none, as **Mark a beat** does: one step. It is disabled while playing, and less than 2 seconds from an end of the track or of a section.
- **The app says where to split, and never splits by itself.** After a **Match** more than 0.05 s apart, it tries each mark as a split, with at least three marks on each side, the split included, and keeps the one that leaves the marks nearest to their lines. If that at least halves the distance: "Split near 0:23." Otherwise: "Matched on average…". It is only as precise as the marks around the change, and the user may split elsewhere.
- **To move the start of a section, drag its mark. To remove it, tap it, then Join.** **Remove mark** there does both.
- **The section is the one where the cursor is:** tap in it. The name above the large view says "sax, section 2/3", and the number and the second line are its own. The lane says "sax · 3 sections".
- **No gap and no overlap, ever.** A section starts exactly where the one before ends. So another tempo in one moves what follows it in that track. The other tracks never move. **Splitting changes no sound.** Joining two tempos does: the first one goes on until the next **Match**. So does moving a start between two tempos.
- **Match works from the first section to the last**, going on with the count, so all of them stay in step with the reference. The mark at a split counts for both sides.

| The section has, besides the marks at its two ends | Result of **Match** |
|---|---|
| Marks, or a found beat of its own (8 beats) | Its own best tempo, as in the table above |
| Nothing, in the middle | The two ends are two marks: the smallest change that keeps the next section in step |
| Nothing, first or last | It keeps its tempo. The first one moves with its end |
| **As recorded** | 100%. In the middle, the smallest change from 100% that keeps the next one in step: half a beat at most, 1.5% for 20 seconds |

- **What is heard at a split:** the same pitch, and no click. A change of a few percent between two sections should pass unnoticed. **Nobody has listened to it**: the PO does before the screens of part 3.
- **What can be done without it, today:** add the recording twice, trim each one, and match them as two tracks. It takes 2 of the 8 tracks, and level, autotune and moves are done twice. Above all, when the first changes, the second does not follow: a hole or an overlap, often of several beats, which **Match** cannot count. So sections are worth building, but last.

### Without dragging, and spoken

Nothing needs the percentage any more: marks replace it here too. The large view has four more actions: **Next mark**, **Mark before**, **Move the mark earlier**, **Move the mark later** (0.01 s). With the button, everything works without a drag. The second line is read aloud. A lane says "3 marks", "2 sections" or "no clear beat". The number is read as "Tempo of *sax*, 104%". Marks and lines differ by thickness and handle, not by color.

## New texts

Mark a beat · Remove mark · no clear beat (in the lane) · No clear beat in *name*. Mark two beats. · Mark one more beat. · Now mark a late beat too. · Not sure of the beats near *0:24*. Mark one there. · On the beat. Mark one more to set the tempo. · No clear beat in *name*. Mark two beats in it. (the reference) · No clear beat found. Mark two beats in each track. · Marks outside 70 to 150%. Move or remove one. · Large change: *n*%. Check the marks, or Undo. · Large change: *name* *n*%. Check it, or Undo. · As recorded (menu) · as recorded (button) · *n* marks · Next mark · Mark before · Move the mark earlier · Move the mark later

**Part 3:** Split here · Join · *name*, section *n*/*n* · *n* sections (lane) · Up to *n* s apart. Split near *0:23*.

**Removed:** "Drag a beat under the same beat of another track.", "Type a percentage…", and every "Set the tempo by hand." and "…set by hand." The second line keeps its height: long names are shortened as in 008.

## States

| State | What the user sees | What they can do |
|---|---|---|
| Finding the beats | "Finding the beats… 40%", lines track by track | Everything. A tap on **Match** waits for the rest, as today |
| No clear beat, no mark | "No clear beat in *sax*. Mark two beats." | Mark |
| Marks less than 8 beats apart, no found beat; then marked | "Now mark a late beat too."; "100.0 BPM, *guitar* 104.0" | **Match**, less exact in the first case |
| Count not sure | "Not sure of the beats near 0:24. Mark one there." | Mark. **Match** still works, with the likeliest count |
| Reference without beat or marks | "No clear beat in *guitar*. Mark two beats in it." | Mark it, or choose another |
| Marks that cannot be matched | "Marks outside 70 to 150%. Move or remove one." | Nothing has changed. Move or remove one |
| A result under 90% or over 110% | "Large change: 75.3%. Check the marks, or Undo." | Move a mark and **Match** again, or **Undo** |
| One track only | Its lines; **Match** disabled | Mark, add a track |
| A file cannot be read, no room, a take, a call, app in background | As in 008. A mark being dragged goes back | All marks made are kept |

## Parts

| Part | What the user can do with it | Acceptance criteria |
|---|---|---|
| 1 `lines` | See the beats of every track as soon as **Tempo** opens | AC1 to AC6 |
| 2 `marks` | Mark beats by hand and **Match** from them, with one tempo for each track. The percentage is only shown | AC7 to AC23 |
| 3 `sections` | Split a track where its tempo changes, and match each section | AC24 to AC32 |

Until part 2, the drag, the percentage and the texts stay as they are. **Split here** is absent until part 3.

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
- **AC8:** A drag that begins within 16 dp of a mark moves that mark only. Elsewhere it scrolls. Neither changes a tempo, a start or a sample, but for the start of a section between two tempos (part 3).
- **AC9:** A tap on a mark puts the cursor on it and the button reads **Remove mark**; it removes that mark only. While playing, it always reads **Mark a beat**.
- **AC10:** Adding, moving and removing are one step of **Undo** each, and so is a **Match**, tempos and starts together.
- **AC11:** Marks and lines can be told apart in a screenshot without color, in both themes, in a lane too.
- **AC12:** On a track without a found beat, evenly spaced lines fill the whole track as soon as there are two marks. With more, they are the even spacing nearest to all.
- **AC13:** After **Match** with two marks and no found beat, both are within 0.02 s of a line of the reference, the first on the one that was nearest to it.
- **AC14:** With one mark: on a track with a found beat, the mark is within 0.02 s of a line and the tempo is the found one; without, the tempo does not change.
- **AC15:** With four marks on beats in a row and one 70 beats later, each within 0.01 s of its beat, the count between them is right, or "Not sure…" shows.
- **AC16:** Two tracks without a found beat, with two marks or more each, are matched.
- **AC17:** Marks that need less than 70% or more than 150% change nothing. A **Match** that brings a section under 90% or over 110% of the recording gives "Large change…", never the calm text.
- **AC18:** Marks follow cuts, copies, **Undo** and ***Save this sound***, and a project opens again with them. A project without marks or **As recorded** opens in the version of before.
- **AC19:** Adding, moving, removing and matching work with the spoken actions alone. At 360 dp all controls fit on two rows, and with large text none is cut off.
- **AC20:** (Phone, by the PO) A solo of 2 minutes is matched to a guitar in under a minute, with marks alone.
- **AC21:** The percentage is shown and cannot be edited: no slider, **−**, **+**, typing or stretching drag is left. Correcting works with marks, and the drag in the list for the place.
- **AC22:** **As recorded** gives 100% in one step, survives a project, and **Match** leaves that track alone until a track is chosen in the menu. The other tracks are still matched.
- **AC23:** A project with a hand-set tempo exports the same samples as before. A second **Match** right after a first adds no step.

**Part 3**
- **AC24:** **Split here** makes a section at a mark, adding it if needed, in one step, without changing a sample. **Join** and **Remove mark** on its start join it to the one before.
- **AC25:** The end of a section is the start of the next, to the frame, after any **Match**, move of a start, **Undo** or **As recorded**. Other tracks do not move.
- **AC26:** A track of two even sections, 6% apart, with three marks in each: after **Match** every mark is within 0.05 s of a line of the reference, and the start of the second too. The count goes on across the split.
- **AC27:** Four sections in a row do not drift: the start of the last is within 0.05 s of a line, also after a middle section without marks or **As recorded**.
- **AC28:** The number, the second line and the name are those of the section at the cursor. **As recorded** acts on that section only.
- **AC29:** On a steady note, the pitch stays within 5 cents across a split, and no click is added. **▶** and **Export** give the same samples. A track of one section gives those of part 2.
- **AC30:** Sections follow cuts, copies, **Undo**, ***Save this sound*** and the project. Splitting, moving and joining work with the spoken actions.
- **AC31:** (By the PO) Two sections 2, 4 and 8% apart are listened to and accepted before the screens are built.
- **AC32:** A track with one change of tempo of 2% or more, and a mark on every fourth beat within 0.01 s: if **Match** leaves more than 0.05 s, the text names the mark nearest to the change, or the one beside it. Marks that are uneven without one clear change, or fewer than three on a side, give "Matched on average…". Nothing is split without a tap.

## Not in this version

Bars and first beats · a metronome or a fixed grid · typing BPM · choosing by hand the line onto which a mark goes · a tempo of its own between each two marks · a tempo that glides · splitting by itself (the app only names the place).

## Decided by the PO

On 2026-12-28, after trying the mock-up:

- **A tempo of its own between each two marks? No**, "it make no sense". A track can be separated in several sections, each with its own tempo.
- **The slider and the drag that stretches go? Yes.** Percentage is "no great for editing tempo", but "still an intersting stat". The PM reads: shown, never edited, so **−**, **+** and typing go too.
- **A button to add a mark? Yes**, "clearly simple like this (and more accurate)".

## Open question for the PO

1. **May a track alone no longer be slowed down?** Without the percentage, a tempo needs another track to follow. Slowing one recording to practise, possible today, goes away. *Recommended: yes for now*; if you want it, it deserves a tool of its own, later.

## For the Technical Architect

1. **Lines before Match:** `found` is filled only by a tap today. It must be filled track by track, off the main thread. **The search stops while something plays.** Can it go on? If not, lines wait for the pause when **▶** comes first; AC3 must then say so.
2. **What is heard when the button is touched:** does the cursor allow for the delay of the output? Is that delay known with Bluetooth? **Note starts:** can the rises (5 ms) give the nearest clear one, for a sax and a voice? Measure how often it is the wrong one.
3. **Lines from marks, the count, when it is "not sure", and `match` with marks:** pure C++ in `beat/`. The attacks between two marks may help to count. Measure on solos.
4. **Marks as frames of the recording**, and **As recorded** in place of `byHand`, in the track, each step and the project file. Which version of the file, and what an older app does.
5. **Sections:** can each be a `TempoSource` of its own over its part of the sound, one after the other, rather than one that changes tempo? Blend at a split, `SplicePlans`, `Track.ticksAt` and `frameAt`, the waveform drawn by sections, beats found in a section alone, a fit whose start is given by the section before. A start kept as a frame of the recording, and what a cut or a copy across it gives: a copy keeps the tempo of what it repeats. If it costs more than part 2, say so before the PO approves.
6. **Where to split:** each mark tried, both sides fitted going on with the count, in `beat/`. Are three marks a side and half the distance the right limits? Measure with marks that are 0.03 s off.
7. **Size:** is part 2 under 2,000 lines? If not, saving marks in the project becomes a part of its own, right after.
