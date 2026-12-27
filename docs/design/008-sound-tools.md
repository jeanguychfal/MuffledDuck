# 008-sound-tools: Repeat a sound, even out volumes, change the tempo, by hand or automatically

- **Status:** Approved by the PO on 2026-12-25, with the recommended choices. Agrees with the ADRs
- **ADRs:** [0016: the tools](../adr/0016-sound-tools.md), [0017: the volume of sounds](../adr/0017-volume-of-sounds.md), [0018: the tempo](../adr/0018-tempo-by-splices.md), [0019: automatic tempo](../adr/0019-automatic-tempo.md), all proposed
- **Builds on:** the tracks window of [005](005-mix.md), with projects ([006](006-projects.md)) and [autotune](007-autotune.md). What is not mentioned here does not change

[Three choices need the PO](#three-choices-that-need-the-po). Automatic tempo is [decided](#decided-by-the-po). The work is 27 small tasks: 7 for each of parts 1 to 3, 6 for part 4, and one more only if the phone is too slow.

**Parts 3 and 4 have been measured on sounds made by a program. Nobody has listened to them, and no take of the PO was tried.** So the PO [listens once](#one-round-of-listening), before the screens of these two parts are built.

## Goal

A musician has a good bar and wants to hear it four times. Another take has one phrase too soft and one too loud. A sax take is a little slower than the guitar. They fix each of these on the waveform, and hear it at once with the other tracks.

| Part | What it brings | Criteria |
|---|---|---|
| **1. Repeat** | A sound, or a selected part, several times in a row on its track. **Can be delivered first, alone** | AC1 to AC13 |
| **2. Volume** | The sounds of a track at the same volume, one by one or all at once, or any part louder or softer | AC14 to AC25 |
| **3. Tempo** | A whole track slower or faster, at the same pitch, by hand | AC26 to AC37 |
| **4. Automatic tempo** | **Match**: one tap finds the beats and brings the tracks to the same tempo. The result can always be corrected by hand | AC38 to AC52 |

Each part is usable without the next ones. Part 4 is a button more in the tool of part 3.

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

**Automatic tempo**, instead of 6 and 7

9. Another take, "guitar 2", is a little slower than "guitar". Drag it so that the first beats are one under the other, within about 0.1 second: zoom in for that. **Tools > Tempo**. The panel says "to guitar". **One tap on Match.** "guitar 2" is at 104.2%, its beats under the guitar's. Lines show the beats of both.
10. **▶**. Near the end it comes a little early. **Correct it there, from the value the app set:** tap **−** twice, 104.0%, or drag one of its beat lines onto the guitar's. There is nothing to undo first, and the app does not touch the value again.

**With a solo sax or voice, expect to do it by hand**, as in 6 and 7: **Match** finds no clear beat in more than 9 of 10.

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
- Until parts 2 and 3 are delivered, their lines and buttons are absent. So are **Match** and the choice beside it until part 4.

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

### Automatic tempo, 360 × 640

```
 Before                              After one tap on Match, zoomed in
│ 0:50.35 long                 │    │ 100.4 BPM, as guitar         │
│ 0:00.00   guitar 2   0:58.00 │    │ 0:44.00   guitar 2   0:49.00 │
│                              │    │  ╎    ╎    ╎    ╎    ╎    ╎  │ ╎ upper half: beats of guitar
│      ▂   ▂  |▂    ▂          │    │  ╎█▅▃▂╎█▅▃▂╎█▅▃▂╎█▅▃▂╎█▅▃▂╎  │
│  ▂▅█▅▃▂▇▅▃▂▁█▅▃▂▁▇▅▃▁        │    │──│████│████│████│████│████│──│
│  ███████████████████         │    │  │▀▀  │▀▀  │▀▀  │▀▀  │▀▀  │  │ │ lower half: beats of guitar 2
│  ▀▀▀█▀▀▀▀█▀▀█▀▀▀▀█▀▀         │    │  │    │    │    │    │    │  │
│ ▶ 0:46.10/0:58.00 (Only this)│    │ ▶ 0:46.10/0:50.00 (Only this)│
│ [−] 100% [+]   [Match] [Done]│    │ [−] 104.2% [+] [Match] [Done]│   48 dp
│ ─────●─────── [to guitar ▾]  │    │ ──────●────── [to guitar ▾]  │   48
```

- **Matched, the two halves make one line. Not matched, they are side by side**, at a distance that changes along the track. When the app has counted one track between the beats, a right match has its lines exactly halfway, everywhere. So nothing depends on color, and it is seen while correcting.
- **to guitar ▾** opens a menu of the tracks, with the present one marked. It is only needed to change the reference. A long name is shortened.
- To make room for it, the words "Slower" and "Faster" leave the slider's row in portrait, once part 4 is there. The spoken labels keep them.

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

The column has the same controls, one under the other, and scrolls. **Tools** is under **Mute**; with a selection, **Repeat** and **Volume** are under the four edits. **Match** and **to guitar ▾** are above **Done**. A narrow PC window uses the portrait layout. The mouse does what one finger does.

## Behavior

### Common to the three

- One tool is open at a time, **Autotune** included. **Done**, or the phone's back, closes it and keeps the result. **←** still closes the tracks.
- Every change is in the track at once: there is no **Apply**. **Undo** takes it back, in the one Undo of the window.
- The other tracks never move, except with **Match**, whose purpose it is. The recording's file is never changed.
- A change makes the project "changes not saved", and the safety copy has it. Opened again, the project looks and sounds the same.
- An open tool survives a rotation and another tab. It is not data: it closes with the tracks.
- 31 minutes stays the end of the time line: a value that would pass it stops there.

### Repeat

**It repeats the selected part or, without a selection, the whole sound of the track. The copies come right after it, on the same track.**

- **The tap adds one copy at once.** Then **−** **+** set how many, from 0 to 99. The number counts the copies, not the original: 3 copies are heard as 4 times.
- **What follows on this track moves later**, by the length of what was added, as **Cut** makes it come earlier. **Honest limit:** the rest of this track is then shifted against the others. To keep only the loop, **Trim** first.
- **One every:** the time from the start of one copy to the start of the next. It begins at the length of the part: **no gap**. A longer time puts silence between: a hand clap of 0.3 second every 2 seconds. A shorter one is not possible.
  Typed or stepped by 0.01 second, as the start of a track. There is no silence after the last copy.
- **The joints** are blended over 0.01 second, as after a **Cut**: no click, and the length is exact, so ten copies do not drift. A copy of the very start of a sound has nothing before it to blend with: the part fades out in its last 5 ms, and the copy starts as recorded, so a drum hit stays sharp. **Honest limits:** if the recording starts abruptly, that is heard at each copy; and the musical jump stays. A loop turns well if the selection starts just before a beat and ends just before a beat. Zoom in on both ends.
- **While it is open**, the part and its copies are the selection, with a dotted line at each joint and no grips. So **▶** plays them all, and the view widens if they do not fit in it.
- **Done** removes the selection and puts the cursor at the start of the part. The copies are then ordinary sound: cut one, fade the last, or change the volume of the third.
- A drag on the graph, a tap outside the copies, or choosing another track also ends it, like **Done**.
- One use of the tool is one step of **Undo**, whatever the number of taps. At 0 copies there is no step. **Undo** while it is open removes the copies, closes it and gives the selection back.
- It pauses playback, as the other edits do.
- Fades, volumes and corrected notes are copied as they are. **A note corrected later is corrected in every copy**, because all copies are the same part of the recording. For one that differs, add the recording as another track.

### Volume

**Level** is the whole track, and stays as it is. **Volume** is a part of it.

**What is a sound.** The app looks for them when the tool opens: a sound is a stretch clearly louder than the quiet around it, with at least 0.2 second of quiet on both sides, or an end of the track. A shorter pause does not split it. A sound less than about 10 dB above the background noise, or 35 dB softer than the loudest ones, may be missed: select it by hand.
Nothing is asked of the user, and **a wrong split does no harm: choosing a sound only selects it**, so its grips can be moved, or another part selected by hand.

| Goal | Finger or mouse, in the large view |
|---|---|
| Choose a sound | Tap it. It becomes the selection; the cursor goes to its start |
| Choose any part, or several sounds | Drag sideways, as always |
| **Make it louder or softer** | Drag it up or down, inside the selection: 1 dB for each 6 dp. Or **−** **+**: 1 dB |
| Remove the selection | Tap outside it, or **Unselect** |

**Even out**

- **The shared volume** is the middle one (the median) of the sounds found: some go up, others down, and the track keeps about its place in the mix. The dashed line shows it. It is worked out when the tool opens, when another track is chosen, or when **Undo** goes back to before the opening, and does not move while sounds are changed one by one.
- **Even out all** brings every sound to it. **Even out** does it for the selection: each sound whose middle is in it if there are two or more, otherwise the selected part as one sound.
- **Volume is as the ear hears it**, an average over the strongest part of each sound, not the highest point of the waveform. **So the peaks do not all end at the same height:** a drum hit is higher than a held note of the same volume. What lines up is the short line drawn across each sound.
- **Inside a sound nothing is levelled.** It goes up or down as one piece: a phrase sung without a pause, soft then loud, is one sound. Select its soft half by hand.
- **Honest limit, on drums: the accents are levelled too.** Each hit with a pause around it is a sound, so a soft hit gets the volume of an accent, and the playing sounds flatter. **Undo**, or even out only the hits you choose.
- **With an autotune that is on**, sounds may end about 1.5 dB apart where notes are moved far, 2.5 at most: volumes are measured without the correction.
- **Pauses are not changed**, neither silence nor noise. The change of volume is made in the quiet just beside the sound, without a click. In a part selected by hand, it takes 0.01 second at each end, inside the part; in the middle of a held note the step is heard. Between two parts changed by hand end to end, the old volume comes back for 0.02 second: heard only in a held note. Select both together to avoid it.
- **Honest limit:** the noise under a raised sound comes up with it. From about 10 dB, hiss may be heard starting and stopping with the sound.
- One change goes from −30 to +18 dB. **Even out** stops there too, and says so.
- The number between **−** and **+** is the change since the part was selected. It starts at 0 dB, as the sound heard now.

**In the graph**

- **The waveform shows these changes**, in the large view, the lane and the navigator, also while the finger drags. The level of the track still does not show, so a quiet track stays readable.
- The scale stays that of the opening. If a raised sound would be higher than the view, the whole track is drawn smaller so that it fits; lowered again, it is drawn as before.

**Too loud.** Nothing is cut off. A sound may pass the maximum in the track; when the mix does, all of it is turned down, with "Too loud: turned down by 4 dB.", as today. *Save this sound* works too: [see below](#with-projects-and-autotune).

**Undo:** one drag, one use of **−** **+** on the same part without anything between, one **Even out**, one **Even out all**. The selection comes back. While playing, a change is heard from the same position, as a new level.

### Tempo

**A setting of the whole track, like its autotune**: one number, always worked out from the recording, so changing it ten times costs no quality. 100% is as recorded, 110% faster and shorter, 90% slower and longer. **The pitch stays the same.** From 70 to 150%.

| Way | How |
|---|---|
| **Drag the waveform** | The moment under the finger follows it, the start of the track stays: everything between is stretched evenly. Far from the start it is the most precise way; close to it, a small move already meets the limits |
| **Slider** | 1% at a time |
| **−** **+** | 0.1%; held, 10 times a second |
| **Type it** | Tap the number. "104", "103.75" and "103,75" are understood. Otherwise: "Type a percentage from 70 to 150." and nothing changes |

- **While a beat is dragged, a dotted vertical line follows the finger, across the large view and all the tracks**, so the beat can be put exactly under that of another track. It goes at the release.
- It is kept and shown to 0.01%: 0.01 second after 2 minutes, at most.
- **To match two tracks:** put the first beats one under the other (drag in the list, which still moves the track), then a late beat (drag in the large view). The lanes above show the other tracks at the same times. Scroll the list if the track to follow is out of sight.
- Opening it removes the selection, and none can be made while it is open: a drag stretches. A tap puts the cursor.
- **Everything on the track is stretched together:** cuts, fades, copies and the silence between them, volumes, notes. The order never matters: a cut made before or after gives the same sound. The start does not move.
- With the tool closed, everything works as before, in the times now heard: selecting, cutting, **One every**.
- The lane says it: "sax · autotune · tempo 104.2%". At 100% it says nothing.
- One drag, one use of the slider, one held button, one typed value: one step of **Undo** each. While playing, it is heard from the same position on the time line, after [the wait](#states).
- Choosing another track keeps the tool open, for that track. So either track can follow the other. **Moving a track in the list, and Undo, keep it open too:** matching goes back and forth between the start and a late beat.

**What to expect, honestly.** The app skips or repeats a few milliseconds here and there, where it should be heard least. Between two of these places, the sound is the recording itself.

| Change | Places in 1 second | Expected, to be judged by ear |
|---|---|---|
| Up to about 5% | 2 at 3% | Hard to notice: the case of the request |
| 5 to 15% | 7 at 10% | Good for a voice or one instrument. A dense mix may be a little rough |
| More | 20 to 35 at 70 and 150% | Clearly processed: a flutter or a roughness |

- **Measured** ([0018](../adr/0018-tempo-by-splices.md)), on drums, guitar, piano, sax, bass and a band made by a program: as close to the ideal as the best library tried, and better than two others. Pitch within 1 cent, no drum hit lost, hits within about 3 ms of their place from 95 to 105%.
- **Not known:** how it sounds to an ear, on a take of the PO, or with the noise of a room: none was tried. The times on a phone are estimates. The weakest case should be a full band in one recording.
- **So the PO [listens first](#one-round-of-listening).** If it is not good enough at 5%, another technique is tried in the same way.
- Below a guitar's lowest string (a bass), the pitch may be up to 10 cents off at 70 and 150%. From 90 to 110% it is right.
- **One number for the whole track.** If a player speeds up and slows down, it matches at the beat you dragged and around it, not everywhere. **Match** has the same limit.
- Recordings made on two devices may need 0.01 or 0.02%: this also corrects that.

### Automatic tempo

**With Tempo open, one tap on Match brings the tracks to the tempo of the reference, at the same pitch. No dialog, no confirmation.** The result is an ordinary tempo, as if it had been set by hand.

**Which tracks change**

- **The reference never changes.** Its beats are taken as they are heard now, with its own tempo. A muted track can be the reference.
- **It is chosen in advance, so that one tap is enough:** the first track of the list other than the current one. So the track for which **Tempo** was opened is the one that changes. If the app finds no clear beat in it, it takes the next track that has one, and the second line names it.
- **The user can change it** with **to guitar ▾**, before or after. Choosing changes no sound: **Match** is the tap that does. A reference chosen by the user is never replaced. After a **Match**, the reference stays the same for all tracks, until another one is chosen or it is removed.
- **All the other tracks are matched to it, not only the current one**, but for those [set by hand](#correcting-the-result-by-hand). With two tracks, that is the other one. As this changes tracks that are out of sight, **the second line names them**: "guitar 2, bass matched." With more than three, it gives their number. The list shows the new tempo of each.

**What is set**

- **Both the tempo and the place.** Beats at the same speed but beside each other would still sound wrong. So the track is also moved, to the nearest beats. **What the user placed is kept:** its first beat heard with the reference moves by half a beat at most, or by less than one beat if the track would start before 0:00.
- **The app finds beats, not bars.** It cannot know which beat of the sax goes with which of the guitar. **Put the tracks in place first, first beat under first beat, within about a tenth of a second.** Further away, one match in 7 of drums and guitars, and one in 3 with a bass, is half a beat or a beat off. If one ends so, drag it in the list: with the lines shown and at least 16 dp apart, its beats stick to those of the reference, within 8 dp.
- **Half or double is no mistake here:** if the app counts 60 in one track and 120 in the other, they already go together. It takes the match nearest to 100%, so there is no ×2 or ÷2 to set.
- One **Match** is one step of **Undo**, tempos and places of all tracks together. Playback pauses while the beats are being found. A second **Match** that finds the same changes nothing.
- The app starts looking for the beats when **Tempo** opens, so that the tap is answered at once or soon. Until the tap, nothing shows and nothing changes.

#### Correcting the result by hand

- **Everything of [Tempo](#tempo) works at once, in the same panel, from the value the app set:** drag, slider, **−** **+**, typed number. Nothing to undo, switch off or confirm first. **Undo** after a correction goes back to the app's value, and once more to the value before **Match**.
- **The app never changes a tempo by itself.** Not when the reference is moved, edited or gets another tempo, not when a track is added, not when a project is opened. Only a tap on **Match** does.
- **Match leaves alone the other tracks that were set by hand**: those whose tempo the user was the last to change, 100% included. It names them. **The current track is always matched**, unless it is the reference, as that is what is asked: to match a corrected track again, choose it, then **Match**. After a project is opened, every tempo other than 100% counts as set by hand.
- The second line helps: "99.8 BPM, guitar 100.4", then "100.4 BPM, as guitar" when they agree within 0.1.

#### The lines

- They show the beats that **Match** used, in the large view: the reference in the upper half, the current track in the lower half. If the current track is the reference, its lines have the full height. They appear with the first **Match**, not before, and only while **Tempo** is open.
- **There is one gesture, so no line can be moved by mistake:** in **Tempo**, a sideways drag always stretches the track. If lines are drawn at least 32 dp apart and the finger is within 16 dp of one of the track's, that **line** is held, and sticks within 8 dp to a line of the reference. Otherwise the waveform is held, as in part 3. The dotted line shows what is held.
- When lines would be less than 8 dp apart, only one in 2, 4, 8… is drawn.
- **A line in the wrong place cannot be moved by itself.** Moving one of 200 would change nothing in the result. What is corrected is the result: the tempo, or the place of the track.
- They follow cuts, copies and the tempo. They are kept as long as the window is open, not in the project. After opening it again, **Match** finds them again.
- **BPM** (beats a minute) is shown, not typed. It is the app's count: it may be half or double yours. Both tracks are given in the same count, that of the reference.

**Decided by the PM on 2026-12-27**, after the review of the lines (task 27):

- **In the list, the ends of the other tracks, 0:00 and the cursor come first:** a start sticks to a line only if none of these is within 8 dp. Lines count only if the track and the reference are at the same tempo within 0.1 BPM, or half or double: two grids that differ match nothing that is seen.
- **A line is told from the waveform by its brightness**, in both themes: it has an edge on each side in the colour of the background. At least 3 to 1 between the line and its edge, and between the edge and the waveform.
- **A drag in the list back to where it started** leaves the track where it was, with no step of **Undo**, as in the large view: where the finger went down, and between there and where the drag was recognized.
- **A line right after the start of the track is not held:** only one at least 16 dp from the start, and none with the finger before the start. The waveform is then held, or nothing.
- **Thinned lines stay matched after a cut or a copy:** those drawn of the current track are the ones beside the drawn ones of the reference. Before and
  after it, and over its silences, every so many.

#### When the app is not sure, it changes nothing

A wrong match costs more than none. Each track is judged alone.

| Case | Second line | What is done |
|---|---|---|
| Clear beats, steady | "100.4 BPM, as guitar" | Matched |
| Clear beats, but the playing speeds up or slows down: after the match, beats are 0.05 to 0.3 second apart somewhere | "Matched on average: beats up to 0.12 s apart." | Matched. **One percentage cannot do better.** Correct it for the part that matters |
| In a track: fewer than 8 beats, copies included; no regular beat; two answers about as good; less than half of the beats within 0.1 second, or some more than 0.3 apart; or a tempo outside 70 to 150% | "No clear beat in *sax*. Set the tempo by hand." | That track does not change. The lines of the reference are shown, to drag against |
| In the reference that the user chose, or in every track | "No clear beat in *guitar*. Match to another track." or "No clear beat found. Set the tempo by hand." | Nothing, no step |
| Three tracks or more | "*guitar 2*, *drums* matched. No clear beat in *voice*. *bass* was set by hand." Long names are shortened | As it says. Choosing a track shows its own line |
| A file cannot be read | "*name* can no longer be read. Remove it." | That track is left out, the others are matched |

**Decided by the PM on 2026-12-26**, after the review of the window (task 26):

- **"Set the tempo by hand." goes away once it was done.** A track that **Match** could not place, and whose tempo the user has set by hand, has the ordinary line of a track at a tempo: its length, or its BPM if a beat was found in it, with "as *name*" as for any track. Right after a tap that could not place it, the line says "No clear beat in *name*." without the advice.
- **The line stays short.** Of the tracks set by hand, or without a clear beat, at most two are named, then "and *n* more": "*sax*, *bass* and 3 more were set by hand.", "No clear beat in *sax*, *bass* and 3 more." One or two set by hand are told in a sentence each.
- **The waveform never moves for a sentence** (PM, 2026-12-27). With **Tempo** open, the second line is as high as "Drag a beat under the same beat of another track." at the same width and text size. A longer sentence of **Match** takes the longest form that fits in that height: at most two names and "and *n* more", else one name and "and *n* more", else counts alone ("7 tracks matched. 6 were set by hand."), else it ends with an ellipsis. Where a kind has one track, its name is shortened more (20, 12, then 8 letters) before the count; where another track of the window would read the same so cut, as two takes of a day, the count is used. A screen reader says the full form. Errors and the other messages are never cut.
- **Large text in portrait:** **Done** stays whole on the first line of the panel, and **Match** goes under it.

**What to expect, honestly**

**Measured on tracks made by a program** ([0019](../adr/0019-automatic-tempo.md#measured)): random patterns for drums, strummed guitar, bass, band and solo, up to 15% apart, placed as asked above.

| Pair | Beats together, within 0.04 second | **Wrong while sure** | "No clear beat" |
|---|---|---|---|
| Drums, strummed guitar | 99% | 1% | 0 |
| A band with drums, guitar or a band | 99% | under 1% | 0 |
| **A bass** with any of these | 76% | **19%** | 5% |
| **A solo** with any of these | 6% | under 1% | **94%** |

- **Not tried: any take of the PO, any phone, any room noise.** The nearest to real playing: of 40 classical piano pieces played by people, the app was sure of 7, and wrong for 2 of these. Real takes may do worse than the table.
- **"Wrong" is nearly always the place, not the tempo:** half a beat or a beat off. The lines then stay at one distance, often none, but it sounds wrong: only the ear tells. Drag the track in the list by half a beat or a beat; its lines stick to those of the reference. A large change of tempo is also a sign: three beats taken for two.
- **One bar repeated** by part 1 is a poor base: wrong for 1 bass in 3, and sure of it, but for 1 or 2 drums or guitars in 30. A longer take is safer.
- **The tempo** is right within 0.03% for 95% of the pairs: 0.02 second at the ends of 2 minutes.
- **Playing that speeds up or slows down:** 4% over 30 to 60 seconds is matched on average; over 2 minutes, the app says "No clear beat".
- A cut in the middle of a bar breaks the beat, for the app as for the ear. Match first, then cut.

### With projects and autotune

| Case | What happens |
|---|---|
| **Autotune** | It works on the recording, below everything here. Its notes are drawn where they are now heard, once in each copy. None of the three tools searches the notes again |
| ***Save this sound*** (006) | Builds in the copies, the volumes and the tempo, with the edits and the autotune. What is heard does not change; the track is then at 100%, without edits. A tempo alone is enough to enable it |
| ***Save this sound*, when a raised sound passes the maximum** | The sound is written turned down by a whole number of dB, and the **level** of the track goes up by as much: the same is heard. "Saved in *Jam*. Level raised by 4 dB, to sound the same." **Undo** takes both back. If the level would pass +12 dB, it is refused with the message of 006, and nothing changes |
| **A project of before** | Opens as it did |
| **A project with one of these tools, in an older version of the app** | Refused, with the message of 006: "…saved by a newer version of the app…". A project without them can still be opened there |
| **After Match** | The project keeps the tempos and the starts, as if set by hand. Not the lines, nor which track was the reference |
| A sound of the project is missing | The track is flat and keeps everything. **Repeat** and **Volume** are disabled for it, as the edits. **Match** leaves it out, and it cannot be the reference |
| **1000 edits** on a track (006) | One use of **Repeat**, or one **Even out all**, counts as one. At the limit, **Repeat** and **Volume** are disabled. So is **Volume** at 8000 changes of volume on one track, counting each sound |
| **Export**, **This track only**, *nothing to lose* | As for any other edit |

### Spoken labels

Tools for *name* · Copies, 3 · One copy less, One copy more · One every 0:02.00, change · Volume of the selected part, +4 dB · Softer, Louder · Even out the selected part · Tempo of *name*, 104.2%, change · Slower, Faster (**−** **+**) · Lane: "*name*, starts at…, autotune, tempo 104.2%".
The large view has two more actions with **Volume** open: **Choose the next sound** and **Choose the sound before**. In **Tempo**, **−** **+** and typing replace the drag, also after **Match**, and the second line is read aloud. A changed value is read aloud. Part 4: Match the tracks to *guitar* · Match to *guitar*, change (**to guitar ▾**).

## New texts

**1:** Tools · Repeat · Copies · One every · *n* copies, *0:06.00* more · No room: a track ends at 31 minutes at the latest.
**2:** Volume · Finding the sounds… · *n* sounds. Tap one, or even out all. · Even out all · Even out · Pauses are not changed. · *n* dB softer than the shared volume · *n* dB louder than the shared volume · At the shared volume · One sound, without a pause. Select a part to change it. · No sound found: select a part to change it. · *n* sounds could not be brought all the way. · Saved in *name*. Level raised by *n* dB, to sound the same.
**3:** Tempo · tempo *n*% (in the lane) · Slower · Faster · Drag a beat under the same beat of another track. · *0:48.32* long instead of *0:50.35* · Type a percentage from 70 to 150. · Preparing the sound… *n*%
**4:** Match · to *name* · Finding the beats… *n*% · *n* BPM, as *name* · *n* BPM, *name* *n* · *n* BPM · Matched on average: beats up to *n* s apart. · No clear beat in *name*. Set the tempo by hand. · No clear beat in *name*. Match to another track. · No clear beat found. Set the tempo by hand. · *name*, *name* matched. · *n* tracks matched. · *name* was set by hand. · No clear beat in *name*. · *name*, *name* and *n* more were set by hand. · No clear beat in *name*, *name* and *n* more. · 1 track matched. · 1 was set by hand. · *n* were set by hand. · No clear beat in 1 track. · No clear beat in *n* tracks. · Set the tempo by hand.
And the spoken labels. All others exist: Done, Unselect, Autotune, and the messages of 005 and 006.

## States

No permission is needed. The second line shows the first that applies: a take; opening, saving or exporting; an error; "Preparing the sound…"; "Finding…"; saved, exported or too loud; then the text of the open tool. Opening a tool clears "Saved", "Exported", "Too loud" and errors, as **Autotune** does.

| State | What the user sees | What they can do |
|---|---|---|
| Empty | No track, so no tools | Open a sound |
| Working: finding the sounds | "Finding the sounds…", the rest disabled | Wait, change tab, or **Done** |
| Working: stretching for **▶** | **❚❚**, in silence, as today. After 1 second: "Preparing the sound… 40%". The graph has already changed | Everything; **❚❚** gives it up |
| One track only | **Match** disabled, no choice beside it | Add a track, or set the tempo by hand |
| Working: finding the beats | "Finding the beats… 40%", the rest disabled | Wait, change tab, or give up with **Done** or the phone's back: nothing has changed |
| No clear beat, or beats that are not steady | [The lines above](#when-the-app-is-not-sure-it-changes-nothing) | Everything, by hand first |
| A matched track would end after 31 minutes | "No room: a track ends at 31 minutes at the latest." | That track does not change. Trim, or set it by hand |
| No sound found: silence, or all of it very soft (under −55 dB) | "No sound found…", **Even out all** disabled | Select by hand, **−** **+** |
| One sound only: music without a pause, or loud steady noise, which the app cannot tell from a held note | "One sound, without a pause…", **Even out all** disabled | The same |
| Sounds too quiet to go all the way | "2 sounds could not be brought all the way." | Tap again, or go on by hand |
| No room for one copy | "No room…", 0 copies, no step | Trim, or move the track earlier |
| Error: the file cannot be read | "*name* can no longer be read. Remove it." The track is unchanged. With **Volume** open, the second line keeps this message and only **Done** is enabled | As in 005 |
| A take starts | "Stop recording to edit." The tool stays, disabled; a search for sounds or beats is given up | Stop, go on |
| Permission refused | None is needed | |
| Interrupted (call, app in background) | Playback pauses, everything is kept | Everything on return |

| Wait, 2-minute tracks, on a phone | Target | Estimated, on a phone **assumed** 10 times slower than the test computer |
|---|---|---|
| A copy more, a new volume: the graph | 0.3 s | Not measured |
| Finding the sounds | 1 s | Not measured |
| Finding the beats, once for each recording while the window is open | 5 s for one track, so 10 s for two | 2 to 3.5 s for one, 17 to 27 for eight. 35 to 50 s for one of 31 minutes |
| **▶** or a new tempo, one stretched track | 5 s | 2 to 5 s |
| Eight stretched tracks, the first time | 20 s | 15 to 36 s |
| The same again, one of them changed | None | 4 to 9 s |

**Honest limit:** "the first time" comes back each time a project is opened. Moving, muting or levelling a stretched track costs no more than today. Longer sounds take longer in proportion.

## Acceptance criteria

**Test** = automated · **Phone CI** = Android jobs · **Phone**, **PC** = by hand, by the PO. "The same file, byte for byte" is on one device: at another tempo than 100%, a phone and a PC may differ by a few milliseconds here and there, which should not be heard. The criteria of 005, 006 and 007 still hold, except that AC17 and AC20 of 006 change with AC21 here, that the screenshots of the panel are made again, and that AC1 of 007 becomes AC2 here.

### Part 1, Repeat

- **AC1** (Test)**:** With a selection, the panel has **Repeat** (and **Volume**, once delivered) beside **Unselect**. Without one, **Tools** opens a menu with the tools delivered. No tool opens another screen or a second graph.
- **AC2** (Test)**:** **Autotune** opens from **Tools** in two taps and works as in 007. **Tools** is filled exactly when the track has an autotune that is on, or a tempo other than 100%.
- **AC3** (Test)**:** The first tap on **Repeat** adds one copy of the selection, or of the whole sound without one. **−** and **+** set 0 to 99 copies, and the graph shows them.
- **AC4** (Test)**:** With *n* copies, the track is longer by exactly *n* times the frames of **One every**. What was after the part comes later by the same amount; what was before it, the start of the track and the other tracks do not move.
- **AC5** (Test)**:** Except 5 ms on each side of a joint or, for a copy of the start of the sound, 5 ms before it only, every copy has the same samples as the part. The steady tone of AC18 of 003, repeated over whole periods, has no step at a joint larger than twice its own.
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
- **AC15** (Test)**:** After **Even out all**, the measured volumes are within 1 dB of each other, unless a sound met a limit, which is said, or an autotune is on: then within 2.5 dB. A second tap changes nothing and adds no step.
- **AC16** (Test)**:** The shared volume is the median of the sounds when the tool opened, and the dashed line moves only when it is opened again, another track is chosen, or **Undo** goes back to before the opening.
- **AC17** (Test)**:** A tap on a sound selects it. **Even out** changes only the selection, by the rule for one or several sounds.
- **AC18** (Test)**:** An upward or downward drag inside the selection changes its volume and selects nothing; a sideways one selects and changes no volume.
- **AC19** (Test)**:** Outside the sounds changed, and more than 0.05 second away from them, the samples are identical. No change adds a click: a steady tone raised by 18 dB has no step larger than twice its own at the new volume.
- **AC20** (Test)**:** The large view, the lane and the navigator show the new heights. The level of the track changes none of them. A raised sound is never drawn cut off.
- **AC21** (Test)**:** A sound above the maximum is heard and exported without flat tops, with the "Too loud" line. *Save this sound* turns it down and raises the level by the same whole number of dB: what is heard keeps the 4 steps of AC17 of 006, and **Undo** gives back the sound and the level. Past +12 dB it is refused and nothing changes.
- **AC22** (Test)**:** Silence, or a track wholly under −55 dB, gives "No sound found…"; music without a pause, or louder steady noise, gives "One sound…". **−** and **+** work on a selection in both.
- **AC23** (Test)**:** Each action listed is one step of **Undo**. *Trim*, *Cut*, *Repeat* and autotune afterwards keep the volumes on the same sound. Projects as in AC11.
- **AC24** (Phone CI, Test)**:** New screenshots in both sizes: sounds found, one chosen, all even, none found, large text. A sound can be chosen and changed without dragging, with its spoken labels alone.
- **AC25** (Phone, PC)**:** On a real take with soft and loud phrases, **Even out all** is judged even by ear, and the sounds found are the expected ones.

### Part 3, Tempo

**The screens of parts 3 and 4 are built only after the PO's answers** to the [round of listening](#one-round-of-listening).

- **AC26** (Test)**:** At *t*%, the sound lasts its length × 100 / *t*, within one sample. The start of the track and the other tracks do not move.
- **AC27** (Test)**:** At 70, 90, 95, 105, 110 and 150%, a steady note of 55 Hz or more keeps its pitch within 5 cents. At 100%, the samples are those of the track without a tempo.
- **AC28** (Test)**:** Clicks placed regularly over 2 minutes are each within 0.02 second of their expected time: nothing drifts.
- **AC29** (Test)**:** A dragged moment is under the finger at the release, within 1 dp or the rounding to 0.01%, unless a limit is met. The drag selects nothing. In the list, a drag still moves the track; that and **Undo** leave the tool open.
  - A view never goes past the time line. So after the release a zoomed view moves only by the least that keeps it inside, with its zoom kept; when there is room, it does not move (decision of the PM, task 008-18).
- **AC30** (Test)**:** The slider, **−** **+** and the typed forms give the values described. An unreadable one shows its message and changes nothing.
- **AC31** (Test)**:** *Trim*, *Cut*, fades, *Repeat*, volumes and autotune give the same samples whether made before or after the tempo, where the same frames of the sound are selected.
- **AC32** (Test)**:** The waveform, the selection, the notes, the cursor and what is heard agree within 0.02 second of heard time from 90 to 110%, and 0.05 beyond.
- **AC33** (Test)**:** Going from 100 to 90, to 120, then to 95% gives the same samples as going to 95% at once. Two tracks of one recording have independent tempos.
- **AC34** (Test)**:** Each action is one step of **Undo**. Projects as in AC11. *Save this sound* leaves the track at 100%, with the same length, and what is heard is the same. The text and percentage show when **▶** waits more than 1 second.
- **AC35** (Phone CI, Test)**:** New screenshots in both sizes: Tempo, a lane with a long name, autotune and tempo, large text. The tempo can be set without dragging.
- **AC36** (Phone, PC)**:** Two real takes of 2 minutes, 3% apart, one with drums: matched by dragging in under a minute, they stay together to the end, and the change of tempo is hard to hear. The waits for one stretched track, and for as many as the PO really uses, are within the targets.
- **AC37** (Test)**:** During the drag of a beat, one dotted line crosses the large view and every visible track at the time of what is held, within 1 dp. It is gone after the release, and after a drag that is given up.

### Part 4, Automatic tempo

"Test tracks" are made by a program: drums, a strummed guitar and a bass line, 60 to 180 BPM, 30 seconds to 2 minutes, with hits up to 0.01 second off. Pairs are up to 15% apart, first beats within a fifth of a beat of each other.

**Matching**

- **AC38** (Test)**: One tap.** With two test tracks or more, **Tempo** just opened and nothing else touched, a single tap on **Match** ends with the tracks matched. No menu, dialog, question or second tap comes in between, and no other screen or graph.
- **AC39** (Test)**:** Of the pairs of drums and strummed guitar, at least 9 in 10 have their beats within 0.04 second from the first to the last, and at most 1 in 20 is matched wrongly. With a bass, at least 3 in 4, and at most 1 in 5 wrongly. The rest say "No clear beat". No tempo is wrong by more than 0.1% in a pair said to be matched, but for 1 in 100.
- **AC40** (Test)**:** The reference keeps its tempo, place and samples. The first beat of a matched track that is heard with the reference, or its first beat if none is, moves by half a beat at most, within 0.05 second, or by less than one where the track would start before 0:00. This also holds for a track with 10 seconds of silence before its first beat. A track that speeds up or slows down may move by up to 0.3 second more, as all its beats are fitted and not only the first ones.
- **AC41** (Test)**:** The reference chosen in advance is the first track other than the current one, or the next with a clear beat. One chosen by the user is used, and never replaced. Choosing it changes no tempo.
- **AC42** (Test)**:** **Match** changes every track with clear beats, but the reference and the other tracks set by hand, in one step of **Undo** for all tempos and starts. The second line names the tracks matched, up to three, or gives their number, and names those left out. A second **Match** right after adds no step. Two tracks counted at 60 and 120 BPM are matched at 100%, within 0.1%.
- **AC43** (Test)**:** Noise, a held note, silence, a track of fewer than 8 beats with its copies, and clicks at random times give "No clear beat…", and that track does not change. If no track changes, there is no step.
- **AC44** (Test)**:** A track that speeds up evenly by 4% over 30 to 60 seconds is matched "on average" or gives "No clear beat", and the number of seconds shown is right within 0.06.

**Correcting by hand**

- **AC45** (Test)**:** Right after **Match**, with no other action, each of the drag, the slider, **−**, **+** and a typed number changes the tempo, starting from the matched value. **+** after 104.2% gives 104.3%.
- **AC46** (Test)**:** The app never changes a tempo without a tap on **Match**: not by adding, moving, editing, muting or removing a track, a new tempo or choice of the reference, closing and opening the tool, another tab, saving, opening the project again, or **Continue**. Only **Undo**, and *Save this sound* which brings it to 100%, also change it, when tapped. A tempo corrected by hand is not changed by **Match** either, unless its track is the current one.
- **AC47** (Test)**:** After **Match** and one correction, **Undo** gives the matched tempo, and a second one the tempo and start of before.
- **AC48** (Test)**:** The second line follows each correction, and says "as *name*" exactly when the two BPM, in the same count, are within 0.1. This holds for tracks counted at 60 and 120.

**Lines, projects, display**

- **AC49** (Test)**:** The lines are those that **Match** used: after a match said to be steady, those of the two halves are within 0.05 second of each other, or of halfway between two. For hits with a sharp attack they are at the beats that are heard, within 0.03 second from 90 to 110%, after cuts, copies and any tempo. A held line sticks to one of the reference within 8 dp. A drag in the large view never moves a line without the sound.
- **AC50** (Test)**:** A project saved after **Match** opens with the same tempos and starts, and exports the same file, byte for byte. Its file has nothing that part 3 does not have.
- **AC51** (Phone CI, Test)**:** New screenshots in both sizes: before, the menu of the reference, matched, corrected, on average, no clear beat, large text. No control is cut off, and the waveform keeps its height. Matching and correcting work with the spoken labels alone. **Done** during the search, and a take, leave everything unchanged.
- **AC52** (Phone, PC)**:** On the PO's own takes: two with a clear beat are matched, and corrected if needed, in under a minute, and stay together to the end. For a solo, setting it by hand is as easy as in AC36. The wait for the beats is within the target.

For all parts (Test)**:** the recording's file is identical, byte for byte; every handled error writes a log line, without a name or a path; the screens are written once, in the shared sources.

## Decided by the PO

On 2026-12-25. This was choice B.

- The tempo is set by hand **and** automatically.
- Automatic tempo adjusts the tracks **when asked, in one tap**. The app never changes a tempo on its own.
- When it is wrong, the user adjusts it by hand.

That the pitch stays the same is still the PM's assumption.

## Three choices that need the PO

**The PO approved the recommendations on 2026-12-25.** The document and the ADRs follow the recommendations. The costs are the architect's estimates ([0016](../adr/0016-sound-tools.md#if-the-po-chooses-otherwise)). As recommended, there are 27 small tasks: 7 for each of parts 1 to 3, 6 for part 4, and one more in part 3 only if the phone is too slow.

| # | Question | Recommended, and drawn here |
|---|---|---|
| A | Where do the copies go? | **One after the other on the same track.** The 8 tracks stay free, and what follows on that track moves later |
| C | Same volume: to the ear, or to the eye? | **To the ear.** Sounds seem equally loud; their peaks may differ in height, and a line on each shows its volume |
| D | **Autotune** moves into the **Tools** menu | **Yes**: one tap more, and the waveform keeps its height |

| # | Other answer | What it gives | Cost, against the recommended |
|---|---|---|---|
| A | Each copy on a track of its own | Placed and balanced separately, but 7 copies at most, and a long list on a phone | About 2 tasks instead of 7 |
| | Over what follows on the track | Nothing moves, but what follows is covered | Half a task more |
| C | The highest points at the same height | A tidier graph, but a drum hit then sounds softer than a held note | About half a task less |
| D | A third row of buttons | Everything visible, but the waveform loses 48 dp of about 150 with 3 tracks or more | The same |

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
| 9 | *Save this sound* turns a sound that is too loud down, and raises the level of the track by as much | The refusal of 006: evening out would often end there, and "lower it first" undoes the work. About half a task more, in part 2 |
| 10 | A vertical line follows the finger across all the tracks while a beat is dragged (part 3). Offered to the PO, who did not answer | No line: the beat is compared by eye from one track to the other |
| 11 | **Match** sets the tempo and lines up the nearest beats | The tempo only, and the start is moved by hand |
| 12 | The one tap matches all tracks to the reference, and the second line names them | Only the current track: one tap for each, nothing changes out of sight, half a task less |
| 13 | The reference is the first track other than the current one, and can be changed | Always the first track; or asking each time, which is a second tap |
| 14 | A drag in **Tempo** always changes the sound; a wrong line cannot be moved alone | A mode to move lines without the sound: easy to confuse on a phone, and one line hardly changes the result |
| 15 | No ×2 and ÷2: half and double match in the same way | Two more buttons, that would only change the number of lines and the BPM |
| 16 | Not sure: nothing changes | A guess to accept or refuse |
| 17 | **Match** leaves the other tracks set by hand | Matching them too, and losing the correction |

## Order of delivery

1. **Repeat**, with the **Tools** menu. It answers the first request, needs no new sound technique, and is useful alone.
2. **Volume**.
3. **Tempo**, by hand: its quality is unknown. Its sound (task 14) is made beside part 1, as files to listen to.
4. **Automatic tempo**, last: it needs the tool, the drag and the sound of part 3, which are also how its result is corrected. How well beats are found is the second unknown (task 23, also beside part 1). If it must be smaller, the sticking of lines goes first.

### One round of listening

**Once, while part 1 is built, and before the screens of parts 3 and 4.** Details in [0018](../adr/0018-tempo-by-splices.md#the-po-listens-task-14-before-any-tempo-screen) and [0019](../adr/0019-automatic-tempo.md#the-trial-together-with-that-of-task-14).

| | Part 3: the sound at another tempo | Part 4: the beats |
|---|---|---|
| **The PO gives**, as WAV from the **Record** tab, attached to the session | Three takes of 1 to 2 minutes: a voice or a sax alone; a guitar or a piano with chords; something with drums, or a band | The same three, and **two takes of one song** at slightly different speeds, with roughly when both start together. If a bass is often used, one of them with a bass |
| **The PO gets back**, as sound files | 30 seconds of each take, as recorded and at 95, 97, 103, 105 and 110% | Each take with a soft tick on every beat found. The two takes together, before and after **Match**. A table of the numbers |
| **The PO answers** | For each: *not heard*, *heard but fine*, *not good* | For each: *right*, *wrong*, *no beat found*. Are the ticks where you tap your foot? Do the two takes stay together? |
| **Good enough if** | Nothing is *not good* from 95 to 105% | The ticks are right on the drums and the chords, the pair stays together, and nothing the app is sure of is wrong |
| **Otherwise** | Another technique is tried on the same takes, and the PO listens again | The settings are tried once more on these takes. Then the PO chooses: a larger finder, whose cost is not known, or the feature without part 4 |

- Parts 1 and 2 do not wait for the answers, and part 3 does not depend on those of part 4.
- **The takes stay private:** nothing made from them goes into the repository, which is public.
- Five takes can show that it fails, not how often it works. AC36 and AC52 look again on the phone.

## Not in this version

- Copy and paste elsewhere, copies on other tracks, overlapping copies, splitting a track, changing the notes of a single copy.
- Levelling inside a sound (a compressor), a volume line drawn by hand, removing noise, choosing which sound is the model, the same volume across several tracks.
- A tempo for a part, or one that follows a player who speeds up and slows down; moving the pitch with the speed.
- For automatic tempo: moving, adding or removing a beat line, ×2 and ÷2, bars and first beats, typing BPM, a metronome or a fixed grid, placing cuts or copies on beats, matching to a recording that is not a track, matching only some of the tracks.
- An equalizer: "equalize the volumes" is read as the same volume, not as bass and treble.

## For the Technical Architect

The points of the first two rounds are settled in [0016](../adr/0016-sound-tools.md#answers-to-the-designer) to 0018.

**Answers to the [six objections of 0019](../adr/0019-automatic-tempo.md#objections-to-the-design)**

| # | Answer |
|---|---|
| 1 | Accepted: "guitar 2" in the main path and the drawing, and the sentence on solos |
| 2 | Accepted: AC39. One wrong in 5 with a bass is a lot. It is acceptable because one drag corrects it, and the PO is told before approving |
| 3 | Accepted: "within about a tenth of a second", with what happens further away |
| 4 | Accepted: AC44 |
| 5 | Accepted as a sentence. 16 beats is refused: the bar repeated 4 times that was measured has 16, so it would stay wrong |
| 6 | Accepted: all tracks, and the second line names them. The PO asked to "adjust them" in one tap |

**Corrected in 0019** on 2026-12-25, as asked. Both change what is heard or seen:

1. **The first beat must stay, not the start.** As we read it, in `match`, "the start moves by half a step at most". But a new tempo at a fixed start moves everything after it: with 5 seconds of silence before the first beat, 4% moves that beat by 0.2 second. This is more than the tenth of a second asked of the user, so the place found can be half a beat off though the user placed it well. The nearest place must be judged at the first beat heard with the reference. AC40 says so.
2. **The lines and BPM shown must be those of the beats that the match used.** `Matched` has `referenceGrid` and `trackGrid`, but `BeatMatch` drops them, and `FoundBeats` has the lines and BPM of the strongest grid only. When another one was used, or 60 is matched to 120, the two halves would not line up after a right match, and "as *guitar*" would never show. AC48 and AC49 say so.
