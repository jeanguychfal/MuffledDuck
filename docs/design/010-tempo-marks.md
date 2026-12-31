# 010-tempo-marks: See the beats, mark them by hand, set the BPM, let Match do the rest

- **Status:** [Approved by the PO](#decided-by-the-po) on 2026-12-28, after a mock-up. Aligned with the ADR, in [ten slices](#slices)
- **ADRs:** [0022](../adr/0022-marks-and-a-varying-tempo.md), and [0023](../adr/0023-sections.md) for sections. Builds on [0018](../adr/0018-tempo-by-splices.md) (sound) and [0019](../adr/0019-automatic-tempo.md) (beats)
- **Changes:** Tempo and Automatic tempo of [008](008-sound-tools.md). What is not said here stays as in 008

## Goal

Set the tempo of a track in BPM, alone or with others, also when the app cannot find its beat. The user says **where a beat is**; the app does the rest.

**The rule to remember: lines and marks show, buttons change.** Adding or moving a mark is silent. **Match**, the **BPM** and **Even out** change the sound.

| Word | What it is | Drawn as |
|---|---|---|
| **Tempo** | Beats per minute, BPM: how many lines go by in a minute, as heard | A number |
| **Line** | A beat that the app found or worked out | Thin, no handle |
| **Mark** | A beat that the user placed | Three times as thick, with a round **handle** at the bottom |
| **Section** | A part of a track with its own tempo. A track is one section until the user splits it | Starts at a mark of full height, with its number in a **flag** at the top |

## Main path

"sax", a solo, is slower than "guitar".

1. Choose "sax", **Tools > Tempo**. Lines appear on the guitar, in the list and in the large view. The sax has none: "No clear beat in *sax*. Mark two beats."
2. **▶**, and tap **Mark a beat** on four beats in a row. From the second one on, **thin lines fill the rest of the sax**, and its BPM appears. "Now mark a beat near 0:09."
3. Pause. Tap the beat that you hear near there, then **Mark a beat**. The lines adjust. "100.0 BPM, *guitar* 104.0. Next near 0:19." Each mark reaches further. **Go on until the lines stay on the beats**: a steady player needs few, one who wavers about one every 16 beats.
4. **Match.** The sax goes onto the lines of the guitar. "104.0 BPM, as *guitar*". If a place is wrong, drag its mark or add one, then **Match** again.

- **Two tracks with a clear beat:** open **Tempo**, tap **Match**, as today.
- **Slower or faster, also with one track:** once there is a BPM, tap **−** or **+**, or tap the number and type "90". Same pitch.
- **The sax is uneven:** mark more beats. "97 to 103 BPM, *guitar* 104.0". **⋮ > Even out**: every mark goes onto its line, and the sax is steady.
- **The music itself changes tempo in the middle:** **Match** says "Up to 0.16 s apart. Split near 0:23." Tap the mark near 0:23, **⋮ > Split here**, then **Match**: 104% before it, 106.1% after it, both at 104 BPM.

## Screens

Portrait, 360 × 640. The bar, the guitar's lane, the navigator and the line of **▶** are not drawn. Distances are not to scale.

```
 Tempo just opened                     Four beats marked
│ No clear beat in sax. Mark two … │  │ Now mark a beat near 0:09.       │
│ sax · no clear beat              │  │ sax                              │  the list, on the same
│     ▂▅▃▂▁▃▅▂▁▂▅▃▂▁▃▅▂▁▂▅▃▂▁▃▅▂▁  │  │     ▂┃▃▂▁▃▅┃▁▂▅▃▂┃▃▅▂▁▂┃▃▂▁▃▅│▁  │  times as the large view
│ 0:00.00      sax        0:04.00  │  │ 0:00.00      sax        0:04.00  │
│    │▂▅▃▂│▃▅▂▁│▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁  │  │    │▂▅▃▂│▃▅▂▁│▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁  │  │ guitar, upper half
│     ███████████████████████████  │  │     █┃█████┃█████┃█████┃█████│█  │  ┃ mark, │ line of sax
│                                  │  │      ●     ●     ●     ●     │   │  ● handle
│ [Mark a beat] [Match] [⋮] [Done] │  │ [Mark a beat] [Match] [⋮] [Done] │  48 dp
│ [−]  – BPM  [+]   [to guitar ▾]  │  │ [−] 100 BPM [+]   [to guitar ▾]  │  48 dp
│                                  │  │      100%                        │  small, under the BPM

 Matched, but played unevenly          After Even out
│ Up to 0.08 s apart. Try ⋮ Even … │  │ 104.0 BPM, as guitar             │
│ sax · tempo 104%                 │  │ sax · tempo 104% · even          │
│    ┃▅▃▂▁│┃▂▁┃│▃▂▁▃┃▂▁▂▅│▂▁▃▅│▁▂  │  │    ┃▅▃▂▁┃▅▂▁▂┃▃▂▁▃┃▂▁▂▅│▂▁▃▅│▁▂  │  marks beside their lines, then on them
│    │▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁▂▅│▂▁▃▅│▁▂  │  │    │▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁▂▅│▂▁▃▅│▁▂  │
│    ┃████│┃██┃│████┃████│████│██  │  │    ┃████┃████┃████┃████│████│██  │
│    ●    │●  ●│    ●    │    │    │  │    ●    ●    ●    ●    │    │    │
│ [Mark a beat] [Match] [⋮] [Done] │  │ [Mark a beat] [Match] [⋮] [Done] │
│ [−] 104 BPM [+]   [to guitar ▾]  │  │ [−] 104 BPM [+]   [to guitar ▾]  │
│      104%                        │  │      104%                        │

 ⋮, for the section at the cursor
 ┌───────────────────────────┐
 │ Even out                  │  or "As played", once evened
 │ Split here                │  or "Join with section 1", on the start of section 2
 │ Original tempo            │  back to 100%
 │ Count double · 208 BPM    │  twice as many lines, the same sound
 │ Count half · 52 BPM       │
 └───────────────────────────┘
```

**Two rows at all times, and nothing appears or moves under the finger.** What is used at each visit is on them; what is used once is in **⋮**, and the second line names it when it helps. A third row would take 48 dp from the waveform, where beats are marked. What cannot be used is disabled.

Landscape and a wide PC window: the drawings are the same. The column of 208 dp has the controls.

```
┌────┬──────────────────────────────────────┬──────────────────┐
│tabs│ 97 to 103 BPM, guitar 104.0          │ sax              │
│    │ guitar ▂│▃▂▁▃│▂▁▂▅│▂▁▃▅│▁▂▅▃│▁▃▅ │ [Mark a beat][⋮] │
│    │ sax      ▂┃▃▂▁▃▅┃▁▂▅▃▂┃▃▅▂▁▂┃▃▂▁ │ [−] 100 BPM [+]  │
│    │  (large view, as above)              │ [Match][to gui…▾]│
│    │ [−] [══╔════╗══════════════════] [+] │ [Done]           │
└────┴──────────────────────────────────────┴──────────────────┘
```

## Behavior

### Lines as soon as Tempo opens

- **On every track, in the list and in the large view, where its beats are heard now**, before any **Match**. Large view, as today: the reference in the upper half, the current track in the lower half.
- **They appear track by track**, the current one and the reference first. Meanwhile: "Finding the beats… 40%". Nothing waits: play, mark, move, **Done**. By estimate 2 to 4 s for a track of 2 minutes on a phone, up to half a minute for eight.
- **A track without a clear beat has no lines, and its lane says "no clear beat"**, until it has two marks. This is more than 9 solos in 10. The app does not draw a guess.
- When lines would be too close, one in 2, 4, 8… is drawn: 8 dp apart at least in the large view, 16 in a lane. Marks are always drawn. All go when the tool closes.

### Marks: one button, one drag

| To | Do |
|---|---|
| **Add** | **Mark a beat**: a mark at the cursor. While playing, at what is heard when the finger touches the button |
| **Move** | Drag it. Within 16 dp of a mark, at any height, the finger holds the mark. A dotted line crosses all tracks |
| **Remove** | Tap it: the cursor goes onto it, and the button reads **Remove mark**. While playing, the button always adds |

- **The mark is exactly at the cursor, or at what is heard at the touch.** The app does not move it to a note: on solos, that made more marks wrong ([0022](../adr/0022-marks-and-a-varying-tempo.md)). **Bluetooth headphones** play late, so marks tapped while listening may land late. Tap on the drawing instead, or check them zoomed in. A new mark less than 0.15 second from another replaces it.
- **Elsewhere, one finger scrolls the time**, a tap moves the cursor, two fingers zoom. **The drag that stretched the track is removed.** A tap within 8 dp of a thin line puts the cursor on it; **Mark a beat** then confirms that beat.
- Marks stay on their sound through a cut, a move or another tempo, and **are saved in the project**. A mark in a repeated part is one mark, shown in each copy. One added, moved or removed is one step of **Undo**, and does not interrupt the playback.

### How the app fills in the lines

**One section has one tempo, so its lines are evenly spaced.** More marks make it more exact; they never bend it.

| The section has | Its lines |
|---|---|
| A found beat, no mark | Those found |
| A found beat, one mark | Those found, moved together so that one is on the mark. This corrects a beat found half a beat off |
| A found beat, two marks or more | Placed by the marks. Spaced by them if the first and last are 8 beats apart or more, otherwise as found, which is more exact |
| No found beat, one mark | The mark alone: "Mark one more beat." |
| No found beat, two marks or more | The even spacing that is nearest to all the marks |

- **Marks need not be on every beat.** The app counts the beats between two marks, from the found beat, or else from the marks that are closest together. With two marks only, it takes the count that asks for the smallest change of tempo; on a track alone, the count nearest to 100 BPM. The lines show it at once.
- **The app names the place of the next mark**, as a mark far away cannot be counted: after 70 beats, right in 1 case of 4. The place is up to twice as far as what is marked, 16 beats at most, then before the first mark. Under 8 beats: "Now mark a beat near 0:09." After: "100.0 BPM, *guitar* 104.0. Next near 0:19." It goes away with the next **Match**, or when the marks reach both ends.
- **It is shown on the waveform too**: a pale band two beats wide, at the bottom of the large view and of the lane. It says *about here*, not *here*: the beat is to be found by ear. Marked further anyway, and not sure of the count: "Not sure of the beats near 0:24. Mark one there." **Match** still works, with the likeliest count.
- **Uneven playing shows as marks beside their lines.** With three marks or more, and one more than 0.02 s from its line, the second line gives the slowest and the fastest tempo between two marks: "97 to 103 BPM, *guitar* 104.0".

### The BPM

- **− and + go to the next whole number**; held, they go on. **Tap the number to type it**, "104" or "103,5". The start of the section stays, what follows it in the track moves. One use is one step of **Undo**. From 70 to 150% of the recording, as today. Outside: "Type a tempo from 70 to 150 BPM.", with the two limits of that section.
- **It needs a tempo**: a found beat or two marks. Before that, "– BPM", disabled, and the second line says what to mark. No other track is needed. **The percentage is a small number under it**, to read only. The lane keeps it.
- **Twice or half what you feel?** The beat is what the lines show, and the app may count 60 where you tap 120. **⋮ > Count double** and **Count half** change the lines and the number of the whole track, never the sound. **Match** never needs them: half and double go together. Until the user chooses, a track is counted as near as possible to the reference, as today.
- **Original tempo** brings the section back to 100%, as a BPM set by hand. **A BPM set by hand is respected**, as a percentage is today: **Match** always does the section at the cursor, and leaves alone the other tracks and sections set by hand. It names them: "*bass* was set by hand." Older projects open as they do today.

### What Match does

**The first mark goes onto the nearest line of the reference. The next lines follow, one by one.** So the user puts the track roughly in place first, as today.

| Marks in a track of one section | Result |
|---|---|
| None | As today: the same tempo and place |
| One, with a found beat | The found tempo, and that mark on a line of the reference |
| One, no found beat | The track moves so that its mark is on a line: "On the beat. Mark one more to set the tempo." |
| Two | Both marks are on lines (or the found tempo, as above) |
| Three or more | One tempo, the best for all. If a mark stays more than 0.05 s away, the second line says it and what helps |

- **What helps:** the app tries each mark as a split, with at least three marks on each side, that mark included. If one brings the distance down to a third or less: "Up to 0.16 s apart. Split near 0:23." Otherwise: "Up to 0.08 s apart. Try ⋮ Even out." It names a place well for a steady player, less so for one who wavers. It never splits or evens by itself. The place is named too when **Match** refuses the track because no single tempo fits it.
- **Marks on the reference** correct or replace its lines in the same way. The reference never moves. It is chosen in advance: the first other track with a clear beat **or two marks**. **Neither has a clear beat:** mark two beats or more in each. Tap "guitar" in the list, mark, tap "sax", mark, **Match**.
- **A beat off?** The app knows beats, not bars. Drag the track in the list by a beat: it sticks to the lines, as today.
- **A result under 90% or over 110% is told, in place of the calm text:** "Large change: 75.3%. Check the marks, or Undo." For another track: "Large change: *bass* 131%. Check it, or Undo." Two marks badly placed and close together do this.

### Even out

**Every mark goes onto its line.** The sound between two marks is stretched or squeezed by what it needs, so the beats become equally long, at the BPM already shown: the average, which does not change. The whole changes by a few hundredths of a second.

- **It needs three marks in the section.** In a track with a repeated part, the time over a joint is not evened: ***Save this sound*** first. Otherwise the line of the menu is disabled and says "Even out · needs 3 marks". One step of **Undo**, never automatic. After it, "even" is in the lane.
- **Then it stays even:** a new BPM or a **Match** stretches all of it alike, and on a steady reference every mark lands on a line. **To go back:** **⋮ > As played**, at any time, unless the track would then end after 31 minutes: "No room: a track ends at 31 minutes at the latest." The BPM and the place are kept.
- **No part ever leaves 70 to 150% of the recording, so the track stays even:** the limits of the BPM of an evened track are those at which its most stretched part gets there. A **Match** that needs more changes nothing in that track: "Marks too close or too far near 0:24. Move one, then Even out again." When that track is not the current one, its name comes first, shortened as elsewhere: "bass: Marks too close or too far near 0:24. Move one, then Even out again."
- **Marks added, moved or removed later change no sound.** The line says "Marks changed. Even out again?" and the menu offers **Even out** again. Splitting or joining keeps what is heard, too. Before the first mark and after the last, the playing stays as it is, at the tempo of the section. Between two marks far apart, only the average is made even: **mark the beats where it wavers.**
- **What is heard:** the same pitch, and a steady beat. Changes of 1 to 5% should be hard to notice. What the player did on purpose, slowing at the end of a phrase, goes too. **A mark in the wrong place makes the music limp there**: 0.03 s on a single beat is already 5%. **Nobody has listened to it yet**: the PO does first.
- A part stretched by more than 10% from the rest: "Large change near 0:24: 18%. Check that mark, or Undo." One that would leave 70 to 150% of the recording: nothing is done, "Marks too close or too far near 0:24. Move one."

### Sections

**For music that changes tempo.** For a player who only wavers, **Even out** is enough.

- **A section starts on a mark**, so that the count of the beats goes on. **Split here** splits at the cursor, and first puts a mark there if there is none: one step. Disabled while playing, and less than 2 seconds from an end of the track or of a section. **To move the start of a section, drag its mark:** the line stays under the finger. Where a repeated part plays the same sound earlier, moving the start changes that earlier copy too, so the line can land away from the finger, even the other way. **To remove it, tap it, then Join with section *n***, or **Remove mark**.
- **The section is the one where the cursor is:** tap in it. The name above the large view says "sax, section 2/3"; the BPM, the second line and the menu are its own. The lane says "sax · 3 sections".
- **A section heard twice**, by a repeat across a split: **Match** does the sections up to it. ***Save this sound*** first to do the rest. After such a **Match**, the line of that track says that not all sections matched, and to try that.
- **No gap and no overlap, ever.** A section starts exactly where the one before ends, so a new tempo moves what follows. The other tracks never move. Splitting changes no sound. Joining two tempos, or moving a start between them, does: the first tempo goes on until the next **Match**.
- **Match works from the first section to the last**, going on with the count, so all stay in step. The mark at a split counts for both sides.

| The section has, besides the marks at its two ends | Result of **Match** |
|---|---|
| Marks, or a found beat of its own (8 beats) | Its own best tempo |
| Nothing, in the middle | The smallest change that keeps the next section in step |
| Nothing, first or last | It keeps its tempo. The first one moves with its end |
| A BPM set by hand, cursor elsewhere | It is kept, until the project is opened again. In the middle, changed by half a beat over its length at most (1.5% for 20 s), to keep the next one in step |

### Without dragging, and spoken

The large view has four more actions: **Next mark**, **Mark before**, **Move the mark earlier**, **Move the mark later** (0.01 s). With the buttons and the menu, everything works without a drag. The BPM is read as "Tempo of *sax*, 104 BPM, 104%, change". Marks and lines differ by thickness and handle, not by color.

## New texts

By [slice](#slices). The second line keeps its height, as in 008.

- **1:** no clear beat (lane)
- **2:** Mark a beat · Remove mark · No clear beat in *name*. Mark two beats. · Mark one more beat. · Now mark a beat near *0:09*. · Next near *0:19*. (after the BPM) · *n* to *n* BPM, *name* *n* · Not sure of the beats near *0:24*. Mark one there. **Removed:** the slider, "Drag a beat under…", "Set the tempo by hand."
- **4:** *n* BPM · – BPM · Type a tempo from *n* to *n* BPM. · Original tempo · Tempo of *name*, *n* BPM, *n*%, change. **Removed:** "Type a percentage…"
- **5:** On the beat. Mark one more to set the tempo. · No clear beat in *name*. Mark two beats in it. (the reference) · No clear beat found. Mark two beats in each track. · Large change: *n*%. Check the marks, or Undo. · Large change: *name* *n*%. Check it, or Undo.
- **6:** *n* marks · the four spoken actions
- **7:** Even out · Even out · needs 3 marks · As played · even (lane) · Up to *n* s apart. Try ⋮ Even out. · Marks changed. Even out again? · Large change near *0:24*: *n*%. Check that mark, or Undo. · Marks too close or too far near *0:24*. Move one.
- **8:** Count double · Count half; **9:** Split here · Join with section *n* · *name*, section *n*/*n* · *n* sections (lane); **10:** Up to *n* s apart. Split near *0:23*. (after a **Match**, also one that refused the track)
- **After 10:** Not all matched. Save this sound, then Match. A narrow line, or after another warning (also "Large change"): Not all sections matched. Of another track: *name*: before it.

## States

| State | What the user sees | What they can do |
|---|---|---|
| Finding the beats | "Finding the beats… 40%", lines track by track | Everything. A tap on **Match** waits for the rest |
| No clear beat, no mark | "No clear beat in *sax*. Mark two beats.", "– BPM" | Mark |
| Marks less than 8 beats apart, no found beat | "Now mark a beat near 0:09.", and a pale band there | Mark there. **Match** and BPM work, less exact |
| Reference without beat or marks | "No clear beat in *guitar*. Mark two beats in it." | Mark it, or choose another |
| A file cannot be read, no room, a take, a call, app in background | As in 008. A mark being dragged goes back | All marks made are kept |

## Slices

Each is one small pull request that the PO can use alone. The criteria keep their numbers. Sizes, tasks and order: [0022](../adr/0022-marks-and-a-varying-tempo.md).

| Slice | What the user can do with it | Acceptance criteria |
|---|---|---|
| 0 `listen` | The PO hears an uneven take made even. Files only | AC20 |
| 1 `lines` | See the beats of every track as soon as **Tempo** opens | AC1 to AC5 |
| 2 `marks` | Mark beats by hand, see the lines and the BPM, and **Match** a solo | AC11 to AC16, but the drag and the single mark |
| 3 `keep-marks` | Find the marks again in a saved project | AC18 |
| 4 `bpm` | Set the tempo in BPM, also of a track alone | AC6, AC7, AC9, AC10 |
| 5 `match-help` | **Match** with one mark, be warned of a large change | AC15 with one mark, AC17 |
| 6 `move-marks` | Drag a mark, and do everything with the spoken actions | AC12, AC19 |
| 7 `even-out` | Make uneven playing steady | AC21 to AC25 |
| 8 `count` | **Count double** and **Count half** | AC8 |
| 9 `sections` | Split a track where its tempo changes. Two pull requests ([0023](../adr/0023-sections.md)): **9a** split and set the BPM of each part, **9b** **Match** and **Even out** by section | 9a: AC26, AC27, AC29, AC31. 9b: AC28 |
| 10 `split-advice` | Be told where to split | AC30 |

| The panel after slice | Row 1 | Row 2 |
|---|---|---|
| 2 | `[Mark a beat] [Match] [Done]` | `[−] 100% [+]  [to guitar ▾]`. The percentage is still typed and stepped by 0.1, as today. The BPM is only in the second line |
| 4 | `[Mark a beat] [Match] [⋮] [Done]` | `[−] 100 BPM [+]  [to guitar ▾]`, as in the sketches. **⋮** has **Original tempo** only; slices 7 to 9 add their lines |

- **Marks are lost when the window closes, from slice 2 to slice 3.** The tempo and the place are saved, not the marks, and nothing says so. A user who has marked a whole solo will be surprised. **Merge 3 right after 2, before any other**, and say it in the pull request of 2.
- Until slice 5, a wrong match shows only by its percentage. Until 6, a mark is moved by removing it and adding another. Until 7 and 10, **Match** says "Matched on average…", as today.

## Acceptance criteria

**Slice 1**
- **AC1:** Opening **Tempo** shows the lines of every track with a clear beat, in its lane and in the large view, without a tap. No tempo, start or step of **Undo** changes. **Match** gives the same results as before.
- **AC2:** The lines are where the beats are heard, within 0.03 s, also after a move, a cut, a copy or another tempo, and with one track.
- **AC3:** Each track gets its lines when its own search ends, the current one and the reference first. Meanwhile **▶**, moving, choosing a track and **Done** work.
- **AC4:** A track without a clear beat has no line and its lane says "no clear beat", not while it is still being searched.
- **AC5:** Lines are 8 dp apart or more in the large view and 16 in a lane. Closing the tool removes them.
**Slice 2**
- **AC11:** **Mark a beat** adds a mark at the cursor, or while playing exactly at what is heard when the button is touched. The playback goes on.
- **AC12:** (Its first sentence with slice 6.) A drag within 16 dp of a mark moves that mark only. Elsewhere it scrolls. Adding, moving and removing change no sample, and are one step of **Undo** each. A tap on a mark, then **Remove mark**, removes that one.
- **AC13:** Marks and lines can be told apart without color, in both themes, in a lane too.
- **AC14:** Without a found beat, two marks fill the track with evenly spaced lines and give a BPM that can be changed. More marks give the even spacing nearest to all.
- **AC15:** After **Match** with two marks and no found beat, both are within 0.02 s of a line of the reference, the first on the nearest one. (Marks twice as fast as the reference, as on eighth notes: every second one is halfway between two lines.) (Slice 5) With one mark on a found beat, that mark is, at the found tempo. Two tracks without a found beat, with two marks each, are matched.
- **AC16:** With four marks in a row, then one at each place that the app names, 0.03 s off at most, for 110 s and a player who wavers by 2%: no count that the app is sure of is wrong. One mark 70 beats further gives the right count or "Not sure…". The place is named in the second line and shown by the band.
**Slice 3**
- **AC18:** Marks follow cuts, copies, ***Save this sound*** and the project. A project with marks opens in the version of before with the same sound, without them.
**Slice 4**
- **AC6:** On one track with a found beat of 100 BPM, typing 90 gives 90% within 0.1%, at the same pitch and start. The BPM shown is that of the lines heard, within 0.1.
- **AC7:** **−** and **+** go to the next whole BPM, and stop at 70 and 150% of the recording. One use is one step of **Undo**. The percentage cannot be edited.
- **AC9:** A BPM set by hand is left alone by a **Match** from another track, and named. A project of before exports the same samples.
- **AC10:** Without a tempo the place reads "– BPM" and is disabled.
**Slice 5, with the end of AC15**
- **AC17:** A result under 90% or over 110% gives "Large change…", never the calm text.
**Slice 6, with the start of AC12**
- **AC19:** (Test, then by the PO) All works with the spoken actions alone, and fits on two rows at 360 dp. A solo of 2 minutes played steadily is matched to a guitar in under a minute.
**Slice 7, and 0**
- **AC20:** (By the PO) An uneven take, evened, is listened to and accepted before the screens are built.
- **AC21:** After **Even out**, in a track without a repeated part, every mark is within 0.02 s of its line. The BPM shown and the first line do not move, unless the track would then begin before 0:00: it begins there. In a section that another one follows, the BPM may move a little, so that the next ones stay in step: under 1% in 99% of tracks (review of 010-24), more with marks far from the beat in a short section. In the last of several sections, the first mark stays in place, not the first line. Pitch within 5 cents, no click, the same samples in **▶** and **Export**.
- **AC22:** After a new BPM or a **Match** to a steady reference, every mark is still within 0.02 s of its line, and after the **Match** of a line of the reference.
- **AC23:** It is one step of **Undo**. **As played** gives the samples of the same BPM without it, also after opening the project again.
- **AC24:** Marks changed afterwards change no sample until **Even out** is tapped again.
- **AC25:** A part outside 70 to 150% changes nothing and is named; one more than 10% from the rest is told.
**Slice 8**
- **AC8:** **Count double** and **Count half** change the lines and the number, and no sample. They stay after a **Match** and in the project.
**Slice 9**
- **AC26:** **Split here** makes a section, adding the mark if needed, in one step, without changing a sample. **Join** and **Remove mark** on its start join it to the one before.
- **AC27:** The end of a section is the start of the next, to the frame, after any change. Other tracks do not move.
- **AC28:** Two even sections, 6% apart, with three marks in each, four beats apart or less, or whose count the app is sure of: after **Match** every mark is within 0.05 s of a line of the reference. Four in a row do not drift, also with a middle one without marks or set by hand.
- **AC29:** The BPM, the second line, the name and the menu are those of the section at the cursor.
- **AC31:** Sections follow cuts, copies, **Undo**, ***Save this sound*** and the project, and work with the spoken actions.
**Slice 10**
- **AC30:** With one change of 2% or more between two parts played steadily, and a mark on every fourth beat, the place named is the mark nearest to it or the one beside. Without one clear change, **Even out** is named. Nothing is split without a tap. A change of 2% in a short take, whose marks are 0.05 s apart or less, needs no advice.

## Not in this version

Bars and first beats · a metronome or a fixed grid · evening from found beats, without marks · evening by half · a tempo that glides · choosing the line onto which a mark goes · splitting by itself.

## Decided by the PO

- (All on 2026-12-28.) **A tempo of its own between each two marks? No**, "it make no sense". A track can be separated in several sections, each with its own tempo.
- **The slider and the drag go? Yes.** Percentage is "still an intersting stat": shown, never edited.
- **A button to add a mark? Yes**, "clearly simple like this (and more accurate)".
- **A track alone can no longer be slowed down? No:** "Once I have a tempo, I should be able to adjust the tempo". Tempo is beats per minute. Checked: this is its usual definition in music, and the number depends on which note is counted as the beat, hence **Count double** and **Count half**.
- **Even out:** "Once mark of a section are added, I should be able to egalized the tempo of a section." Confirmed: the playing itself becomes steady, not only the marks.
