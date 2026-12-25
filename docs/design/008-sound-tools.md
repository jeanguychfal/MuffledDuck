# 008-sound-tools: Repeat a sound, even out volumes, change the tempo

- **Status:** Draft, first round. No ADR yet: every technical limit below is a target, not a measure
- **ADRs:** none yet. [What the architect must answer](#for-the-technical-architect)
- **Builds on:** the tracks window of [005](005-mix.md), with projects ([006](006-projects.md), not in `main` yet) and [autotune](007-autotune.md). What is not mentioned here does not change

[Four choices need the PO](#four-choices-that-need-the-po).

## Goal

A musician has a good bar and wants to hear it four times. Another take has one phrase too soft and one too loud. A sax take is a little slower than the guitar. They fix each of these on the waveform, and hear it at once with the other tracks.

| Part | What it brings | Criteria |
|---|---|---|
| **1. Repeat** | A sound, or a selected part, several times in a row on its track. **Can be delivered first, alone** | AC1 to AC13 |
| **2. Volume** | The sounds of a track at the same volume, one by one or all at once, or any part louder or softer | AC14 to AC25 |
| **3. Tempo** | A whole track slower or faster, at the same pitch | AC26 to AC36 |

Each part is usable without the next ones.

**Everything happens on the large waveform view** (PO). A tool changes the panel under it, and what is drawn on it. It never opens another screen or another graph.

## Main path

**Repeat**

1. Drag across a bar of "drums". The panel shows the edits, with **Repeat** and **Volume**.
2. Tap **Repeat**. The bar is there twice, at once, in the graph. Tap **+** twice: three copies.
3. **▶** plays the bar and its copies, with the other tracks. **Done**.

**Volume**

4. Choose "voice". **Tools > Volume**. The graph marks the 5 sounds it found, each with a line at its volume, and a dashed line: the volume they will share.
5. **Even out all**: the five lines come to the dashed one, and the waveform changes with them. Or tap one sound and **Even out**, or drag it up.

**Tempo**

6. Drag "sax" in the list, so that its first beat is under the guitar's. **Tools > Tempo**.
7. Go to the end of the song. The sax is late. In the graph, **drag its late beat to the left, under the guitar's beat**. The start stays in place, everything between is squeezed. "104.2%".
8. **▶**: both play together, and the sax is still in tune.

## Screens

### Where the buttons go

**With a selection: what acts on the part. Without one: what acts on the track.** The panel keeps its two rows and its 96 dp, so the waveform loses nothing.

```
 No selection                        A part is selected
│ [−] 0:12.34 [+] [Start here][✕]   │ [Trim][Cut][Fade in][Fade out]   48 dp
│ −3 dB ─────●────── [Mute][Tools]  │ [Unselect] [Repeat] [Volume] │   48

 Tools, a menu like ⋮
        ┌─────────────────────┐
        │ Repeat              │
        │ Volume              │
        │ Tempo · 96%         │
        │ Autotune · on       │
        └─────────────────────┘
```

- **Tools** takes the place of **Autotune**, which becomes a line of its menu: four buttons do not fit beside the level. It is filled when the track has a tempo or an autotune that is on, as **Autotune** was.
- **Autotune** and **Tempo** cover the whole track, so they are not offered with a selection. Today **Autotune** is, but it removes the selection.
- Until parts 2 and 3 are delivered, their lines and buttons are absent.

### The three tools, 360 × 640

The bar, the second line, the tracks, the navigator and **▶** stay in place. Only the large view and the panel are drawn here.

```
 Repeat                              Volume, nothing chosen
│ 3 copies, 0:06.00 more       │    │ 5 sounds. Tap one, or even out all.
│ 0:08.00    drums     0:18.00 │    │ 0:00.00    voice     0:20.00 │
│   |▒▒▒▒▒┊▒▒▒▒▒┊▒▒▒▒▒┊▒▒▒▒▒   │    │ ▂▄▂   ▅█▅         ▂  ▃▆▃    │
│ ▂▃|█▅▃▂▁┊█▅▃▂▁┊█▅▃▂▁┊█▅▃▂▁▂▅ │    │╌───╌╌╌███╌╌╌▂▃▂╌╌───╌───╌╌╌╌│ ╌ the shared volume
│ ██|█████┊█████┊█████┊███████ │    │ ███   ███   ───  ███ ███    │ ─ the volume of each
│ ▀▀|█▀▀▀▀┊█▀▀▀▀┊█▀▀▀▀┊█▀▀▀▀▀▀ │    │ ▀▀▀   ▀█▀   ▀▀▀  ▀▀▀ ▀▀▀    │
│   |▒▒▒▒▒┊▒▒▒▒▒┊▒▒▒▒▒┊▒▒▒▒▒   │    │ └1┘   └2┘   └3┘  └4┘ └5┘    │
│ ▶ 0:10.00/0:50.35 (Only this)│    │ ▶ 0:00.00/0:50.35 (Only this)│
│ Copies [−] 3 [+]      [Done] │    │ [Even out all]        [Done] │   48 dp
│ One every [−] 0:02.00 [+]    │    │ Pauses are not changed.      │   48

 Volume, a sound chosen              Tempo
│ 6 dB softer than the shared volume│ 0:48.32 long instead of 0:50.35
│ 0:00.00    voice     0:20.00 │    │ 0:44.00     sax      0:49.00 │
│            ┃▒▒▒▒┃            │    │      ▂   ▂  |▂    ▂          │
│ ▂▄▂   ▅█▅  ┃▒▒▒▒┃ ▂  ▃▆▃    │    │  ▂▅█▅▃▂▇▅▃▂▁█▅▃▂▁▇▅▃▁        │
│╌───╌╌╌███╌╌┃╌╌╌╌┃───╌───╌╌╌╌│    │  ███████████████████         │
│ ███   ███  ┃▄▅▄▂┃███ ███    │    │  ▀▀▀█▀▀▀▀█▀▀█▀▀▀▀█▀▀         │
│ ▀▀▀   ▀█▀ ◖┃▒▒▒▒┃◗▀▀ ▀▀▀    │    │        ⟵ drag a beat ⟶      │
│ ▶ 0:08.00/0:50.35 (Only this)│    │ ▶ 0:46.10/0:50.00 (Only this)│
│ [−] +4 dB [+] [Even out][Done]    │ [−] 104.2% [+]        [Done] │
│ [Unselect]                   │    │ Slower ─────●────── Faster   │
```

The numbers and the arrow are explanations, not drawn. By estimate, each row fits in the 344 dp available at normal text size (AC12 checks it); with large text a row takes two lines and the panel scrolls, as today.

### Landscape, 640 × 360, and a wide window on the PC

```
┌────┬───────────────────────────────────────────┬─────────────────┐
│Tun.│ ←  ▶ 0:12.34 / 0:50.35      [Add a track]  [Undo] [Save]  ⋮ │
│Spe.│ 3 copies, 0:06.00 more                    │ drums           │
│Rec.│ guitar_E2 [▂▅▇▅▃▂█▅|▂▁▂▇▅▃▂▁]             │(This track only)│
│Edit│ drums     [▂▃█▅▃▂▁█|▃▂▁█▅▃▂▁█▅▃▂▁▂▅]      │ Copies          │
│Pia.│ 0:08.00          drums            0:18.00 │ [−]  3  [+]     │
│Set.│   ▂▃|█▅▃▂▁┊█▅▃▂▁┊█▅▃▂▁┊█▅▃▂▁▂▅            │ One every       │
│    │   ▀▀|█▀▀▀▀┊█▀▀▀▀┊█▀▀▀▀┊█▀▀▀▀▀▀            │ [−] 0:02.00 [+] │
│    │ [−] [═══╔═══╗═══════════════════════] [+] │ [Done]          │
└────┴───────────────────────────────────────────┴─────────────────┘
```

The column has the same controls, one under the other, and scrolls. **Tools** is under **Mute**; with a selection, **Repeat** and **Volume** are under the four edits. A narrow PC window uses the portrait layout. The mouse does what one finger does.

## Behavior

### Common to the three

- One tool is open at a time, **Autotune** included. **Done**, or the phone's back, closes it and keeps the result. **←** still closes the tracks.
- Every change is in the track at once: there is no **Apply**. **Undo** takes it back, in the one Undo of the window.
- The other tracks never move. The recording's file is never changed.
- A change makes the project "changes not saved", and the safety copy has it. Opened again, the project looks and sounds the same.
- An open tool survives a rotation and another tab. It is not data: it closes with the tracks.
- 31 minutes stays the end of the time line: a value that would pass it stops there.

### Repeat

**It repeats the selected part or, without a selection, the whole sound of the track. The copies come right after it, on the same track.**

- **The tap adds one copy at once.** Then **−** **+** set how many, from 0 to 99. The number counts the copies, not the original: 3 copies are heard as 4 times.
- **What follows on this track moves later**, by the length of what was added, as **Cut** makes it come earlier. **Honest limit:** the rest of this track is then shifted against the others. To keep only the loop, **Trim** first.
- **One every:** the time from the start of one copy to the start of the next. It begins at the length of the part: **no gap**. A longer time puts silence between: a hand clap of 0.3 second every 2 seconds. A shorter one is not possible.
  Typed or stepped by 0.01 second, as the start of a track. There is no silence after the last copy.
- **The joints** are blended over 0.01 second, as after a **Cut**: no click, and the length is exact, so ten copies do not drift. **Honest limit:** the musical jump stays. A loop turns well if the selection starts just before a beat and ends just before a beat. Zoom in on both ends.
- **While it is open**, the part and its copies are the selection, with a dotted line at each joint and no grips. So **▶** plays them all, and the view widens if they do not fit in it.
- **Done** removes the selection and puts the cursor at the start of the part. The copies are then ordinary sound: cut one, fade the last, or change the volume of the third.
- A drag on the graph, a tap outside the copies, or choosing another track also ends it, like **Done**.
- One use of the tool is one step of **Undo**, whatever the number of taps. At 0 copies there is no step. **Undo** while it is open removes the copies, closes it and gives the selection back.
- It pauses playback, as the other edits do.
- Fades, volumes and corrected notes are copied as they are. **A note corrected later is corrected in every copy**, because all copies are the same part of the recording. For one that differs, add the recording as another track.

### Volume

**Level** is the whole track, and stays as it is. **Volume** is a part of it.

**What is a sound.** The app looks for them when the tool opens: a sound is a stretch clearly louder than the quiet around it, with at least 0.2 second of quiet on both sides, or an end of the track. A shorter pause does not split it.
Nothing is asked of the user, and **a wrong split does no harm: choosing a sound only selects it**, so its grips can be moved, or another part selected by hand.

| Goal | Finger or mouse, in the large view |
|---|---|
| Choose a sound | Tap it. It becomes the selection; the cursor goes to its start |
| Choose any part, or several sounds | Drag sideways, as always |
| **Make it louder or softer** | Drag it up or down, inside the selection: 1 dB for each 6 dp. Or **−** **+**: 1 dB |
| Remove the selection | Tap outside it, or **Unselect** |

**Even out**

- **The shared volume** is the middle one (the median) of the sounds found: some go up, others down, and the track keeps about its place in the mix. The dashed line shows it. It is worked out when the tool opens or when another track is chosen, and does not move while sounds are changed one by one.
- **Even out all** brings every sound to it. **Even out** does it for the selection: each sound whose middle is in it if there are two or more, otherwise the selected part as one sound.
- **Volume is as the ear hears it**, an average over the strongest part of each sound, not the highest point of the waveform. **So the peaks do not all end at the same height:** a drum hit is higher than a held note of the same volume. What lines up is the short line drawn across each sound.
- **Inside a sound nothing is levelled.** It goes up or down as one piece: a phrase sung without a pause, soft then loud, is one sound. Select its soft half by hand.
- **Pauses are not changed**, neither silence nor noise. The change of volume is made in the quiet just beside the sound, without a click. In a part selected by hand, it takes 0.01 second at each end, inside the part; in the middle of a held note the step is heard.
- **Honest limit:** the noise under a raised sound comes up with it. From about 10 dB, hiss may be heard starting and stopping with the sound.
- One change goes from −30 to +18 dB. **Even out** stops there too, and says so.
- The number between **−** and **+** is the change since the part was selected. It starts at 0 dB, as the sound heard now.

**In the graph**

- **The waveform shows these changes**, in the large view, the lane and the navigator, also while the finger drags. The level of the track still does not show, so a quiet track stays readable.
- The scale stays that of the opening. If a raised sound would be higher than the view, the whole track is drawn smaller so that it fits; lowered again, it is drawn as before.

**Too loud.** Nothing is cut off. A sound may pass the maximum in the track; when the mix does, all of it is turned down, with "Too loud: turned down by 4 dB.", as today. *Save this sound* refuses it with its existing message: lower the sound first.

**Undo:** one drag, one use of **−** **+** on the same part without anything between, one **Even out**, one **Even out all**. The selection comes back. While playing, a change is heard from the same position, as a new level.

### Tempo

**A setting of the whole track, like its autotune**: one number, always worked out from the recording, so changing it ten times costs no quality. 100% is as recorded, 110% faster and shorter, 90% slower and longer. **The pitch stays the same.** From 70 to 150%.

| Way | How |
|---|---|
| **Drag the waveform** | The moment under the finger follows it, the start of the track stays: everything between is stretched evenly. Far from the start it is the most precise way; close to it, a small move already meets the limits |
| **Slider** | 1% at a time |
| **−** **+** | 0.1%; held, 10 times a second |
| **Type it** | Tap the number. "104", "103.75" and "103,75" are understood. Otherwise: "Type a percentage from 70 to 150." and nothing changes |

- It is kept and shown to 0.01%: 0.01 second after 2 minutes, at most.
- **To match two tracks:** put the first beats one under the other (drag in the list, which still moves the track), then a late beat (drag in the large view). The lanes above show the other tracks at the same times. Scroll the list if the track to follow is out of sight.
- Opening it removes the selection, and none can be made while it is open: a drag stretches. A tap puts the cursor.
- **Everything on the track is stretched together:** cuts, fades, copies and the silence between them, volumes, notes. The order never matters: a cut made before or after gives the same sound. The start does not move.
- With the tool closed, everything works as before, in the times now heard: selecting, cutting, **One every**.
- The lane says it: "sax · autotune · tempo 104.2%". At 100% it says nothing.
- One drag, one use of the slider, one held button, one typed value: one step of **Undo** each. While playing, it is heard from the same position on the time line, after a short silence.
- Choosing another track keeps the tool open, for that track. So either track can follow the other.

**What to expect, honestly. To be measured by the architect, then judged by ear:**

| Change | Expected |
|---|---|
| Up to about 5% | Hard to notice: the case of the request |
| 5 to 15% | Good for a voice or one instrument. Drum hits and chords may be a little softer or rougher |
| More | Clearly processed, above all when slowed: double hits, a metallic or fluttering sound |

- **One number for the whole track.** If a player speeds up and slows down, it matches at the beat you dragged and around it, not everywhere. The app does not find the tempo or the beats.
- Recordings made on two devices may need 0.01 or 0.02%: this also corrects that.

### With projects and autotune

| Case | What happens |
|---|---|
| **Autotune** | It works on the recording, below everything here. Its notes are drawn where they are now heard, once in each copy. None of the three tools searches the notes again |
| ***Save this sound*** (006) | Builds in the copies, the volumes and the tempo, with the edits and the autotune. What is heard does not change; the track is then at 100%, without edits. A tempo alone is enough to enable it |
| **A project of before** | Opens as it did |
| **A project with one of these tools, in an older version of the app** | Refused, with the message of 006: "…saved by a newer version of the app…". A project without them can still be opened there |
| A sound of the project is missing | The track is flat and keeps everything. **Repeat** and **Volume** are disabled for it, as the edits |
| **1000 edits** on a track (006) | One use of **Repeat**, or one **Even out all**, counts as one. At the limit, **Repeat** and **Volume** are disabled |
| **Export**, **This track only**, *nothing to lose* | As for any other edit |

### Spoken labels

Tools for *name* · Copies, 3 · One copy less, One copy more · One every 0:02.00, change · Volume of the selected part, +4 dB · Softer, Louder · Even out the selected part · Tempo of *name*, 104.2%, change · Slower, Faster (**−** **+**) · Lane: "*name*, starts at…, autotune, tempo 104.2%".
The large view has two more actions with **Volume** open: **Choose the next sound** and **Choose the sound before**. In **Tempo**, **−** **+** and typing replace the drag. A changed value is read aloud.

## New texts

**1:** Tools · Repeat · Copies · One every · *n* copies, *0:06.00* more · No room: a track ends at 31 minutes at the latest.
**2:** Volume · Finding the sounds… · *n* sounds. Tap one, or even out all. · Even out all · Even out · Pauses are not changed. · *n* dB softer than the shared volume · *n* dB louder than the shared volume · At the shared volume · One sound, without a pause. Select a part to change it. · No sound found: select a part to change it. · *n* sounds could not be brought all the way.
**3:** Tempo · tempo *n*% (in the lane) · Slower · Faster · Drag a beat under the same beat of another track. · *0:48.32* long instead of *0:50.35* · Type a percentage from 70 to 150.
And the spoken labels. All others exist: Done, Unselect, Autotune, and the messages of 005 and 006.

## States

No permission is needed. The second line keeps its order: a take, an error, work going on, saved or exported and too loud, then the text of the open tool. Opening a tool clears "Saved", "Exported", "Too loud" and errors, as **Autotune** does.

| State | What the user sees | What they can do |
|---|---|---|
| Empty | No track, so no tools | Open a sound |
| Working: finding the sounds | "Finding the sounds…", the rest disabled | Wait, change tab, or **Done** |
| Working: stretching for **▶** | **❚❚**, in silence, as today. The graph has already changed | Everything |
| No sound found | "No sound found…", **Even out all** disabled | Select by hand, **−** **+** |
| One sound only | "One sound, without a pause…", **Even out all** disabled | The same |
| Sounds too quiet to go all the way | "2 sounds could not be brought all the way." | Tap again, or go on by hand |
| No room for one copy | "No room…", 0 copies, no step | Trim, or move the track earlier |
| Error: the file cannot be read | "*name* can no longer be read. Remove it." The track is unchanged | As in 005 |
| A take starts | "Stop recording to edit." The tool stays, disabled; a search for sounds is given up | Stop, go on |
| Permission refused | None is needed | |
| Interrupted (call, app in background) | Playback pauses, everything is kept | Everything on return |

| Wait, 2-minute track, on a phone | Target |
|---|---|
| A copy more, a new volume: the graph | 0.3 s |
| Finding the sounds | 1 s |
| **▶** or a change, one stretched track | 3 s |
| The same, eight stretched tracks | Not set: to be measured |

## Acceptance criteria

**Test** = automated · **Phone CI** = Android jobs · **Phone**, **PC** = by hand, by the PO. The criteria of 005, 006 and 007 still hold, except that the screenshots of the panel are made again, and that AC1 of 007 becomes AC2 here.

### Part 1, Repeat

- **AC1** (Test)**:** With a selection, the panel has **Repeat** (and **Volume**, once delivered) beside **Unselect**. Without one, **Tools** opens a menu with the tools delivered. No tool opens another screen or a second graph.
- **AC2** (Test)**:** **Autotune** opens from **Tools** in two taps and works as in 007. **Tools** is filled exactly when the track has an autotune that is on, or a tempo other than 100%.
- **AC3** (Test)**:** The first tap on **Repeat** adds one copy of the selection, or of the whole sound without one. **−** and **+** set 0 to 99 copies, and the graph shows them.
- **AC4** (Test)**:** With *n* copies, the track is longer by exactly *n* times the frames of **One every**. What was after the part comes later by the same amount; what was before it, the start of the track and the other tracks do not move.
- **AC5** (Test)**:** Except 5 ms on each side of a joint, every copy has the same samples as the part. The steady tone of AC18 of 003, repeated over whole periods, has no step at a joint larger than twice its own.
- **AC6** (Test)**:** **One every** is never less than the part. Above it, the time between is exact silence, but for the 5 ms at the edges of the copies.
- **AC7** (Test)**:** While it is open, **▶** plays the part and all its copies, all of them are in view, and each joint has its dotted line.
- **AC8** (Test)**:** One use is one step of **Undo**, which gives back the same samples and the selection. At 0 copies there is no step.
- **AC9** (Test)**:** After **Done**, one copy can be selected, cut and faded without changing the others.
- **AC10** (Test)**:** On a tuned track, each copy has the notes of the part, drawn once in each, and a note corrected by hand changes in all.
- **AC11** (Test)**:** A project with copies, saved and opened again, exports the same file, byte for byte. **Continue** after a crash gives the same tracks. *Save this sound* keeps AC17 of 006.
- **AC12** (Phone CI)**:** At 360 × 640 and 640 × 360, at normal text size, no control is cut off and the waveform keeps the heights of AC6 of 005. New screenshots in both sizes: the menu, the panel with a selection, Repeat, and large text.
- **AC13** (Phone, PC)**:** A bar of a real recording repeated 4 times turns without a click, and in rhythm after adjusting the selection.

### Part 2, Volume

- **AC14** (Test)**:** In a test track of 5 tones and noises at different volumes, 0.5 second apart, over noise 40 dB softer, exactly 5 sounds are found, each limit within 0.05 second. Two sounds 0.1 second apart are one.
- **AC15** (Test)**:** After **Even out all**, the measured volumes are within 1 dB of each other, unless a sound met a limit, which is said. A second tap changes nothing and adds no step.
- **AC16** (Test)**:** The shared volume is the median of the sounds when the tool opened, and the dashed line does not move until it is closed or another track is chosen.
- **AC17** (Test)**:** A tap on a sound selects it. **Even out** changes only the selection, by the rule for one or several sounds.
- **AC18** (Test)**:** An upward or downward drag inside the selection changes its volume and selects nothing; a sideways one selects and changes no volume.
- **AC19** (Test)**:** Outside the sounds changed, and more than 0.05 second away from them, the samples are identical. No change adds a click: a steady tone raised by 18 dB has no step larger than twice its own at the new volume.
- **AC20** (Test)**:** The large view, the lane and the navigator show the new heights. The level of the track changes none of them. A raised sound is never drawn cut off.
- **AC21** (Test)**:** A sound above the maximum is heard and exported without flat tops, with the "Too loud" line. *Save this sound* refuses it and changes nothing.
- **AC22** (Test)**:** Silence, or steady noise alone, gives "No sound found…"; music without a pause gives "One sound…". **−** and **+** work on a selection in both.
- **AC23** (Test)**:** Each action listed is one step of **Undo**. *Trim*, *Cut*, *Repeat* and autotune afterwards keep the volumes on the same sound. Projects as in AC11.
- **AC24** (Phone CI, Test)**:** New screenshots in both sizes: sounds found, one chosen, all even, none found, large text. A sound can be chosen and changed without dragging, with its spoken labels alone.
- **AC25** (Phone, PC)**:** On a real take with soft and loud phrases, **Even out all** is judged even by ear, and the sounds found are the expected ones.

### Part 3, Tempo

- **AC26** (Test)**:** At *t*%, the sound lasts its length × 100 / *t*, within one sample. The start of the track and the other tracks do not move.
- **AC27** (Test)**:** At 70, 90, 95, 105, 110 and 150%, a steady note keeps its pitch within 5 cents. At 100%, the samples are those of the track without a tempo.
- **AC28** (Test)**:** Clicks placed regularly over 2 minutes are each within 0.02 second of their expected time: nothing drifts.
- **AC29** (Test)**:** A dragged moment is under the finger at the release, within 1 dp or the rounding to 0.01%, unless a limit is met. The drag selects nothing. In the list, a drag still moves the track.
- **AC30** (Test)**:** The slider, **−** **+** and the typed forms give the values described. An unreadable one shows its message and changes nothing.
- **AC31** (Test)**:** *Trim*, *Cut*, fades, *Repeat*, volumes and autotune give the same samples whether made before or after the tempo, where the same frames of the sound are selected.
- **AC32** (Test)**:** The waveform, the selection, the notes, the cursor and what is heard agree within 0.02 second at any tempo.
- **AC33** (Test)**:** Going from 100 to 90, to 120, then to 95% gives the same samples as going to 95% at once. Two tracks of one recording have independent tempos.
- **AC34** (Test)**:** Each action is one step of **Undo**. Projects as in AC11. *Save this sound* leaves the track at 100%, with the same length, and what is heard is the same.
- **AC35** (Phone CI, Test)**:** New screenshots in both sizes: Tempo, a lane with a long name, autotune and tempo, large text. The tempo can be set without dragging.
- **AC36** (Phone, PC)**:** Two real takes of 2 minutes, 3% apart, one with drums: matched by dragging in under a minute, they stay together to the end, and the change of tempo is hard to hear. The wait is within the target.

For all parts (Test)**:** the recording's file is identical, byte for byte; every handled error writes a log line, without a name or a path; the screens are written once, in the shared sources.

## Four choices that need the PO

The first two are the PM's assumptions, the others the designer's. The document follows the recommendation.

| # | Question | Recommended, and drawn here | Alternatives |
|---|---|---|---|
| A | Where do the copies go? | **One after the other on the same track.** The 8 tracks stay free, and what follows on that track moves later | Each copy on a track of its own: placed and balanced separately, but 7 copies at most, and a long list on a phone. Or over what follows, which is then covered |
| B | How is the tempo set? | **By hand, at the same pitch**: a number, or a beat dragged in the graph | The app finds the tempo of both tracks and matches them: a separate piece of work, which errs on free playing. Or the pitch follows the speed, as on a tape: simpler and cleaner, but no longer in tune |
| C | Same volume: to the ear, or to the eye? | **To the ear.** Sounds seem equally loud; their peaks may differ in height, and a line on each shows its volume | The highest points at the same height: a tidier graph, but a drum hit then sounds softer than a held note |
| D | **Autotune** moves into the **Tools** menu | **Yes**: one tap more, and the waveform keeps its height | A third row of buttons: everything visible, but the waveform loses 48 dp of about 150 with 3 tracks or more |

## Other choices made for the PO

| # | Choice | Instead of |
|---|---|---|
| 1 | The first tap on **Repeat** already adds a copy, then the number is adjusted | A dialog to fill in first |
| 2 | **One every**, to leave silence between copies | Only copies without a gap: a trimmed drum hit could not be repeated on each beat |
| 3 | What follows moves later | A choice each time |
| 4 | The app finds the sounds, and choosing one only selects it | Always selecting by hand; or a sensitivity to set |
| 5 | The shared volume is the middle one | The loudest, which raises the noise of all the others; or a volume to choose. The level of the track then sets the whole |
| 6 | Volume changes show in the waveform, the level of the track does not | Both, and a quiet track becomes hard to see |
| 7 | The tempo is for the whole track | A selected part: what follows would shift, and the sound would jump at the joints |
| 8 | 70 to 150% | A wider range, which sounds bad |

## Order of delivery

1. **Repeat**, with the **Tools** menu. It answers the first request, needs no new sound technique, and is useful alone.
2. **Volume**.
3. **Tempo**: the only part whose quality is unknown. Its technique can be tried on real recordings while part 1 is built. If chords and drums are not good enough up to 5%, the PO decides before its screens are built.

## Not in this version

- Copy and paste elsewhere, copies on other tracks, overlapping copies, splitting a track, changing the notes of a single copy.
- Levelling inside a sound (a compressor), a volume line drawn by hand, removing noise, choosing which sound is the model, the same volume across several tracks.
- Finding the tempo or the beats, a grid, beats per minute, a tempo for a part or one that changes, moving the pitch with the speed.
- An equalizer: "equalize the volumes" is read as the same volume, not as bass and treble.

## For the Technical Architect

1. **Stretching any sound, chords and drums included.** 007 moves single notes only. Which technique keeps the pitch, reads any range alone with the same samples (as 0013), under which license, at what cost for 8 tracks? The quality at 3, 5, 10 and 30%, on real recordings if possible.
2. **Where the tempo sits.** This design needs it last, over the edits: edits, copies and volumes then keep their frames, and AC31 holds by construction. What becomes of every place that turns the time line into frames of the track?
3. **Repeat as one edit** (range, number, time between). How the joints are blended at the start and end of the sound, where there is nothing beyond, without softening an attack. The pieces of `EditedTime` then hold the same part of the recording more than once: bars, choosing and corrections of notes.
4. **Volumes as one edit** that holds many ranges and gains, so that a track of 500 sounds does not reach the limit of 1000 edits. A limit for its size in the project file.
5. **Finding the sounds and measuring their volume:** from the peaks in memory or from the sound? The rule against the background noise, and the measure of volume. Are AC14 and AC15 right?
6. **The number of copies and the volume change live**, 10 times a second when held, while reading a shape may take 0.2 second on a phone. Can the graph be drawn from the shape in memory?
7. **The scale of the waveform** is fixed when a track is added. Here it shrinks when a raised sound would not fit.
8. **Project file:** a new version only when one of these tools is used, limits for a hostile file (99 copies of 99 copies), and a length that stays within 31 minutes.
9. ***Save this sound* at a tempo:** AC17 of 006 (4 steps of 24 bits) after the sound was written and read again.
10. **"Too loud" on *Save this sound*** was for rare files. With **Volume**, any track can meet it.
