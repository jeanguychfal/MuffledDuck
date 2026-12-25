# 007-autotune: Autotune: correct the pitch of a track

- **Status:** Agrees with the ADRs, except for the [four points](#for-the-technical-architect) still to settle in 0014. The PO reviews at delivery
- **ADRs:** [0013: the sound](../adr/0013-autotune-sound.md), [0014: autotune in the app](../adr/0014-autotune-in-the-app.md)
- **Builds on:** the tracks window of [005](005-mix.md). What is not mentioned here does not change

## Goal

A musician sang, or played the sax or a guitar melody, a little out of tune. They want the take in tune without recording it again, or they want the robotic effect.
Then, if one note is still wrong, they want to correct that one.

| Part | What it brings | Criteria |
|---|---|---|
| **1. Automatic** | Every note goes to the nearest allowed one. Complete and usable alone | AC1 to AC22 |
| **2. Note by note** | The notes are drawn, and single ones are corrected | AC23 to AC33 |

**Autotune is a setting of the track, like its level, not an edit of a part.** A track has one, or none. It covers the whole track, stays open to change, and is saved nowhere until Export, like the rest.

## Main path

**Part 1**

1. In the tracks window, the voice is the current track. Tap **Autotune**, beside **Mute**. "Finding the notes…", then the track is in tune, to all 12 notes.
2. **▶**: it is heard with the other tracks.
3. Tap **All 12 notes**, choose C and Major, **OK**. Move **Strength**. Each change is heard from the same position.
4. Turn the switch off to hear the original, on again to hear the correction.
5. **Done**. The lane reads "voice · autotune". **Export** includes it.

**Part 2**

6. With **Autotune** open, the large view shows the notes. One went to the wrong place: tap it, then **+**, or drag it up. **▶** plays it.

## Screens

### Portrait, 360 × 640

The bar, the second line, the tracks, the navigator and **▶** are those of 005, in the same places and at the same sizes. Only the panel changes, and in part 2 the large view.

```
 The panel, no selection             Autotune open (part 1)
┌──────────────────────────────┐    ┌──────────────────────────────┐
│ ← [Add a track] [Undo][Export]    │ ← [Add a track] [Undo][Export]
│ Waveform: drag to select.... │    │ Whole track. ▶ to hear, switch off to compare.
│ guitar_E2       |            │    │ guitar_E2       |            │
│┌────────────────|───────────┐│    │┌────────────────|───────────┐│
││voice · autotune[▂▇▅▃▂█▅▃▂▁▂││    ││voice · autotune[▂▇▅▃▂█▅▃▂▁▂││
│└────────────────|───────────┘│    │└────────────────|───────────┘│
│ [−] [═══╔═══╗═══════════] [+]│    │ [−] [═══╔═══╗═══════════] [+]│
│ 0:08.00    voice     0:16.00 │    │ 0:08.00    voice     0:16.00 │
│                 |▂▅█▅▃▂▇▅▃▂▁▂│    │                 |▂▅█▅▃▂▇▅▃▂▁▂│
│                 |▀▀█▀▀▀▀█▀▀▀▀│    │                 |▀▀█▀▀▀▀█▀▀▀▀│
│ ▶ 0:12.34/0:50.35 (Only this)│    │ ▶ 0:12.34/0:50.35 (Only this)│
│ [−] 0:12.34 [+] [Start here][✕]   │ Autotune (●) [C major ▾] [Done]   48 dp
│ −3 dB ───●─── [Mute][Autotune]    │ Strength 50% ──────●──────   │    48
│──────────────────────────────│    │ Natural                      │
└──────────────────────────────┘    └──────────────────────────────┘

 A part is selected: one button more
│ [Trim][Cut][Fade in][Fade out]
│ [Unselect] [Autotune]        │
```

- To make room for **Autotune**, **✕** goes up one row and the word "Start" leaves the portrait panel; "Start here" and the spoken labels still say it. The level's slider gets shorter, about 120 dp. The panel stays 96 dp
  high, so the waveform loses nothing.
- **Autotune** is filled when the track's autotune is on, like **Mute**.
- "Natural" stands under "Strength 50%", in small text, inside the same row.

### The key

A dialog, opened by the button that shows the current choice. Chips, as in Settings.

```
┌───────────────────────────────┐
│ Key                           │
│ (All 12 notes) (•Major) (Minor)
│ (•C) (C♯/D♭) (D) (D♯/E♭) (E)  │
│ (F) (F♯/G♭) (G) (G♯/A♭) (A)   │
│ (A♯/B♭) (B)                   │
│ Concert pitch · written D major    only if the instrument in Settings is the tenor sax
│ A4 = 440.0 Hz                 │
│            (Cancel)  (OK)     │
└───────────────────────────────┘
```

With **All 12 notes**, the twelve keys and the "Concert pitch" line are disabled. If the height is short, the content scrolls and the buttons stay.

### Notes (part 2), 360 × 640

```
 No note chosen                      One note chosen
│ Tap a note. ▶ to hear, switch off to compare.  │ D4, played C♯4 +38 cents     │
│ 0:08.00    voice     0:10.00 │    │ 0:08.00    voice     0:10.00 │
│E4 ───────|───────────────────│    │E4 ───────────────────────────│
│D4 ───────|──────▐███~██▌─────│    │D4 ───────────┃▐███~██▌┃──────│
│C4 ▐██~███▌──────~────────────│    │C4 ▐██~███▌───┃~       ┃──────│
│B3 ───────|───────────▐▒▒▒▌───│    │B3 ───────────┃────────┃▐▒▒▒▌─│
│ ▶ 0:08.90/0:50.35 (Only this)│    │ ▶ 0:08.90/0:50.35 (Only this)│
│ Autotune (●) [C major ▾] [Done]   │ [−] D4 [+]  [Automatic]      │   48 dp
│ Strength 50% ──────●──────   │    │ [Unselect] [Original] [Done] │   48
```

### Landscape, 640 × 360, and a wide window on the PC

```
┌────┬───────────────────────────────────────────┬─────────────────┐
│Tun.│ ←  ▶ 0:12.34 / 0:50.35        [Add a track]  [Undo] [Export]│
│Spe.│ Whole track. ▶ to hear, switch off to...  │ voice           │
│Rec.│ guitar_E2 [▂▅▇▅▃▂█▅|▂▁▂▇▅▃▂▁]             │(This track only)│
│Edit│ voice · autotune   |▂▇▅▃▂█▅▃▂▁▂▇▅▃▂]      │ Autotune    (●) │
│Pia.│ 0:08.00          voice            0:16.00 │ [C major ▾]     │
│Set.│                    |▅█▅▃▂▇▅▃▂▁▂▅▇▅▃▂      │ Strength 50%    │
│    │                    |▀█▀▀▀▀█▀▀▀▀▀▀▀▀▀▀▀    │ Natural         │
│    │                                           │ ───────●─────── │
│    │ [−] [═══╔═══╗═══════════════════════] [+] │ [Done]          │
└────┴───────────────────────────────────────────┴─────────────────┘
```

The column scrolls. When Autotune is closed, its button has a line of its own there: under the level without a selection, under the four edits with one. The PC has the same screens; a narrow window uses the portrait layout.

## Behavior

### Opening, leaving, removing

- **Autotune** opens its controls in the panel. On a track that never had one, **it is turned on at once** with the defaults, as *Trim* acts at once. That is one step of **Undo**.
  Playback pauses while the notes are being found; **▶** starts it again.
- It is reached with or without a selection, and always covers the whole track. Opening it removes the selection, and the second line says "Whole track."
- **Done**, or the phone's back, returns to the usual panel. **←** still closes the tracks. The panel is not data: it closes with the tracks, and survives a rotation.
- **To change it later:** choose the track, tap **Autotune**. Everything is as it was left. Nothing piles up: a change replaces the previous correction, always worked out from the recording.
- **To remove it:** turn the switch off, or **Undo**. Off keeps the settings and the corrected notes; the key and
  the slider are disabled until it is on again.
- Choosing another track keeps the controls open, for that track. If it never had an autotune, its switch is off and nothing changes until it is turned on.

### The two controls

| Control | Values | Default |
|---|---|---|
| **Key** | All 12 notes; or one of the 12 keys, Major or Minor (natural minor) | All 12 notes: right when the key is not known |
| **Strength** | 0 to 100%, by 5 | 50% |

**Strength goes from light to robotic, on one slider.** It first brings the notes in place, then flattens what is inside them.

| Strength | Text | What is heard |
|---|---|---|
| 0% | No change | The original, but for notes placed by hand (part 2) |
| 5 to 45% | Light | Each note goes a part of the way: at 25%, half of it. Vibrato and slides are kept |
| 50% | Natural | Each note is in tune on average. Vibrato and slides are kept |
| 55 to 95% | Tight | In tune, with less and less vibrato and shorter slides |
| 100% | Robotic | Flat notes and sudden steps: the known effect |

- A note has **one** target, the nearest allowed note to its average pitch. It does not jump between two during a vibrato.
- **The key is in concert pitch**, as heard on the piano, because the tracks of a mix share it. For the tenor sax, the dialog also gives the written key, as the Tuner does.
- **A4** is that of Settings when Autotune is first turned on, or when **OK** is tapped in the dialog. Changing Settings alone never changes a track.
- **The user never says what sings or plays.** One range covers the three sounds, from D2 (73 Hz) to E6 (1319 Hz). Notes outside it are left as they are.

### Hearing and comparing

- Each change is in the track at once, and is one step of **Undo**: one use of the slider, one **OK**. While playing, it is heard from the same position after a short silence, as a change of level.
- **The switch compares with the original**, at the same position, with the same level setting. Several switches in a row are one step of **Undo**, or none if it ends as it began.
- **▶**, **This track only** and a selection work as in 005. In part 1, dragging on the waveform while Autotune is open selects what **▶** plays, not what is corrected.

### With trim, cut, fades and the rest

**The order never matters.** The result is the same as if autotune had been done first, on the whole recording, and the edits after it.

| Afterwards or before | What happens |
|---|---|
| **Trim**, **Cut** | The sound that stays keeps its correction, with the same notes. What was removed is no longer shown |
| **Fade in**, **Fade out**, level | They apply to the corrected sound |
| **Undo** of an edit | The sound that comes back is corrected with the present settings |
| Start, moves, other tracks | Nothing moves: autotune never changes the length or the place of a sound |
| The same recording in two tracks | Each has its own autotune. This is also how to use two keys: add it twice, and trim each |

The waveform may keep the shape of the original: only the pitch changes. **The recording's file is never changed.**

### When there is no clear note

| Case | Second line | What is done |
|---|---|---|
| No clear note in the recording | "No clear note found: one note at a time only." | Nothing. The switch stays off and disabled; no step of **Undo** |
| A clear note in less than half of the time where there is sound | "Few clear notes: chords cannot be tuned." | The clear notes are corrected, the rest is left |
| Otherwise | The hint | Breath, consonants, noise and silence are left as they are |

This is judged once, on the whole recording: trimming the track afterwards does not change the message.

**Honest limit:** the app cannot recognize every chord. A strummed one may be taken for a single note, and will then sound wrong. The switch and **Undo** are the way back.

### Notes (part 2)

While Autotune is open, **the notes replace the waveform in the large view**, with the same time line, zoom, scroll and cursor.

- **Switch off:** the notes are dimmed and cannot be changed. Taps and drags do what they do on the waveform, and the panel keeps its switch, also with a selection.
- **No autotune yet on this track, no clear note, or notes still being found:** the waveform stays.

**How they are drawn**

- One row for each semitone, named at the left; if rows are too low for every name, only some have one. Rows outside the key are darker.
- Each note is a bar **at the height of the pitch that is heard**: on a row from 50% up, between two rows below. A thin line shows the pitch that was played, so the distance between them is the correction.
  Over a full bar, the line has the color of the dot, to stay visible.
- **Full bar:** automatic. **Bar with a dot:** placed by hand. **Hollow bar:** left as the original. Never by color alone.
- The rows fit the notes in view, with two more on each side, and at least 8 rows. **Zooming in on a phrase makes them taller.** They do not change during a gesture: a note
  dragged past the last row stays drawn on it until the release, and the second line gives its real place.

**Choosing and correcting**

| Goal | Finger or mouse |
|---|---|
| Choose a note | Tap it, or within 24 dp above or below it. The cursor goes to its start |
| Choose several | Drag sideways: the notes whose middle is in the selection |
| **Move a note** | Drag it up or down, or choose it and use **−** **+**: one semitone for each tap |
| Put the cursor, remove the selection | Tap where there is no note, as on the waveform: outside the selection, this also removes it. Or **Unselect** |
| Zoom, scroll | As in 005 |

- Choosing a note is selecting its part of the sound, so **▶** plays that part alone, as in 005. **Unselect**, then **▶**, plays on from there. There are no grips here: drag again.
- **One semitone is one row, and never less than 16 dp of finger.** On low rows the note thus moves less than the finger. The second line shows the note while it is dragged, as the finger hides it.
- A note can go to any semitone, also outside the key, **up to 5 semitones from what was played**. It stops there.
- With several notes chosen, the panel says "5 notes", and **−** **+** move them all; the first one to reach its limit stops them all. The second line says "5 notes" too, also during a drag.
- During a drag, the name between **−** and **+** waits for the release. At the limit, **−** and **+** stay enabled and do nothing, as **−** does for a track that starts at 0:00.
- **Original** leaves the chosen notes as they were played. **Automatic** gives them back to the key and strength.
- A note placed by hand is fully in place at any strength; the strength then only decides its vibrato, as from 50% up. A new key or strength moves the automatic notes, never the others.
- To correct only a few notes: drag across the whole sound, **Original**, then choose the ones to correct.
- One drag, one tap on **−** or **+**, one **Original** or **Automatic**: one step of **Undo** each. It chooses the notes concerned again.
- A note cut in two by **Cut** is drawn as two bars that change together.
- **Without corrections by hand, part 2 sounds exactly as part 1.**

### Spoken labels

Autotune of *name* (the button and the switch) · Key, C major, change · Strength 50%, Natural · Lane: "*name*, starts at…, autotune". Part 2: One semitone lower, One semitone higher (**−** **+**) · an action **Choose the note here** on the large view, for the note at the cursor. So a note can be corrected without
dragging. With the notes shown, the large view is "Notes, 0:38 long" instead of "Waveform, 0:38 long". The name between **−** and **+** is read aloud each time it changes.

## New texts

**Part 1:** Autotune · autotune (in the lane) · Key · All 12 notes · Major · Minor · Strength *n*% · No change, Light, Natural, Tight, Robotic · Done · Finding the notes… *n*% · Whole track. ▶ to hear, switch off to compare. · Switched off: the original is heard. · No clear note found: one note at a time only. ·
Few clear notes: chords cannot be tuned. · the spoken labels.
**Part 2:** Tap a note. ▶ to hear, switch off to compare. · *D4*, played *C♯4 +38* cents · *n* notes · Automatic · Original · the spoken labels.
All others exist, among them "Concert pitch · written *x*", "A4 = *x* Hz", OK, Cancel and Unselect.

## States

No permission is needed. Opening Autotune clears an error, "Exported" and "Too loud". The second line then shows the first that applies: a take, an error, finding the notes, no clear note, the chosen notes (part 2), exported, too loud,
the selection, few clear notes, the hint. So the name of a note being dragged is never hidden.
While the switch is off, the hint is "Switched off: the original is heard.", with the notes or the waveform.

| State | What the user sees | What they can do |
|---|---|---|
| Never used | **Autotune**, not filled | Tap it |
| Working: finding the notes, the first time on a track | "Finding the notes… 40%". The rest of the window is disabled | Wait, change tab, or give up with **Done** or the phone's back: the track is then unchanged |
| Working: preparing the sound | **❚❚**, in silence, as in 005 | Everything |
| No clear note, or few | The lines [above](#when-there-is-no-clear-note) | Everything else |
| Error: the file cannot be read | "*name* can no longer be read. Remove it." The track is unchanged | As in 005 |
| A take starts | "Stop recording to edit." The search for notes is given up, and the track is unchanged | Stop, then turn the switch on |
| Interrupted (call, app in background) | Playback pauses, the search for notes goes on, everything is kept | Everything on return |

## What to expect, honestly

- **Small corrections sound best.** Up to 1 semitone should be hard to notice at 50%. From about 3 semitones, a voice or a sax sounds processed.
- The timbre is kept: a voice moved up does not sound like a cartoon. But breath, growl and vibrato at high strength may sound rough.
- On some notes the vowel may change slightly, an "o" more than the others on test sounds. The switch lets you compare; a lower strength, or **Original** in part 2, moves the note less or not at all.
- **Guitar:** strings that ring together count as chords. A bend held between two notes is pulled to one of them. For blues notes, use a low strength, or **Original** in part 2.
- **Minor** is the natural one: a raised seventh (G♯ in A minor) is pulled away. Use **All 12 notes** if the melody has one.
- A note more than a quarter tone off goes to the wrong neighbour with **All 12 notes**. The right key helps; part 2 corrects the rest.
- Other instruments, or the room, heard in the recording are moved together with the note, or prevent finding it.
- The limits between notes are found by the app, and cannot be changed. A slide may be cut in a strange place.
- **Two notes played without a gap and less than about 70 cents apart are taken for one**: for example a semitone whose first note is too high and the second too low. They then get one target. A new attack or a breath between them separates them.
- A note longer than 10 seconds is shown, and corrected, in several parts.
- The corrected sound may be a little softer: up to about 2.5 dB on test sounds, for large moves. The level's slider makes up for it.
- **Proved on synthetic sounds only.** Real voices, saxes and guitars are judged by ear, in AC22.

| Wait, 2-minute tracks | Target | Estimated, on a phone **assumed** 10 times slower than the test computer |
|---|---|---|
| Finding the notes, once for each recording | 10 s at most | 2 to 3.5 s |
| **▶** or a change, one tuned track | 3 s at most | About 1.2 s |
| The same, eight tuned tracks | None | 3 to 5 s, twice that if too loud |

Longer sounds take longer in proportion.

## Acceptance criteria

**Test** = automated · **Phone CI** = Android jobs · **Phone**, **PC** = by hand, by the PO. "The three sounds" are test signals like a voice, a tenor sax and a plucked guitar string, one note at a time.
"In tune" is the average pitch of a held note of 0.3 second or more. In AC3, AC4 and AC23, notes that follow each other without a gap are played at least 70 cents apart. All criteria of 005 still hold, except that its screenshots of the panel are made again.

### Part 1, automatic

- **AC1** (Test)**:** **Autotune** is displayed for the current track without a selection and with one. Opening it removes the selection; the correction covers the whole track.
- **AC2** (Test)**:** The first opening turns it on with All 12 notes and 50%, in one step of **Undo**. Later openings change nothing and show the last settings.
- **AC3** (Test)**:** For the three sounds, with notes 10 to 40 cents off, at 50% each held note is within 5 cents of the nearest of the 12 notes. The user never chooses a type of sound.
- **AC4** (Test)**:** In C major, a C♯4 played 20 cents low goes to C4, and one played 20 cents high to D4. In every key, Major and Minor, no held note ends on a note outside the scale.
- **AC5** (Test)**:** At 50%, a vibrato of ±50 cents around a note 30 cents off keeps between 80 and 120% of its width, and its average is in tune within 5 cents. The note has a single target.
- **AC6** (Test)**:** At 25%, a note 40 cents off is 20 cents off, within 5. At 100%, the same vibrato is under ±10 cents. At 0%, without corrections by hand, the samples are those of the track without autotune.
- **AC7** (Test)**:** The corrected sound has exactly as many frames as before, and an attack in it moves by 10 ms at most.
- **AC8** (Test)**:** The test voice moved by 2 semitones keeps its formants, taken together, within 5%. The first two alone, which make the vowel, are within 5% on most notes, not all. Silence and noise without a pitch are not changed audibly: within 1 dB in each octave.
- **AC9** (Test)**:** With A4 = 442 Hz in Settings, notes go to the notes of 442 Hz. Changing Settings afterwards does not change the track until **OK** in the dialog.
- **AC10** (Test)**:** With the tenor sax in Settings, the dialog for C major says "Concert pitch · written D major". With the guitar, that line is absent.
- **AC11** (Test)**:** Autotune then *Trim*, *Cut* and fades gives the same samples as the same edits then autotune. This includes a cut in the middle of a note.
- **AC12** (Test)**:** The switch off gives the samples of the track without autotune, at the same position. On again gives back the same settings and the same sound.
- **AC13** (Test)**:** One use of the slider and one **OK** are one step of **Undo** each, **Cancel** none. Several switches in a row are one step, or none if it ends as it began. Mixed with edits and moves, all is undone in reverse order.
- **AC14** (Test)**:** While playing, a change is heard from the same position, within 0.1 second. **▶** without a selection and **Export** give the same samples. The recording's file is identical, byte for byte.
- **AC15** (Test)**:** Two tracks, also of the same recording, have independent autotunes. Choosing a track that never had one, with the controls open, does not turn it on.
- **AC16** (Test)**:** Noise alone, and silence, give "No clear note found…", a disabled switch and no step of **Undo**, also just after an export or "Too loud". A track with clear notes in less than half of its sounding time gives "Few clear notes…".
- **AC17** (Test)**:** **Done** or the phone's back while the notes are being found, and a take that starts, leave the track unchanged. A rotation and another tab do not stop the search.
- **AC18** (Test)**:** The lane says "autotune" and the button is filled exactly when it is on.
- **AC19** (Phone CI)**:** At 360 × 640 and 640 × 360, at normal text size, no control is cut off, the slider of the level is at least 110 dp wide, and the waveform keeps the heights of AC6 of 005. With large text, everything is reached by scrolling.
- **AC20** (Phone CI)**:** New screenshots in both sizes: Autotune open, the key dialog, finding the notes, no clear note, large text.
- **AC21** (Test)**:** Every control has its spoken label. Every handled error writes a log line, without a name or a path. The screens are written once, in the shared sources.
- **AC22** (Phone, PC)**:** On a real voice, sax and guitar melody: 50% sounds natural, 100% robotic, without clicks. On held notes sung on "a", "e", "i", "o" and "u", low and high, each vowel is still recognized as the same one at 50%, switch on and off. The waits are within the targets above.

### Part 2, note by note

- **AC23** (Test)**:** With Autotune open, the large view shows the notes, each within 1 dp of its place on the common time line, at the height of the pitch that is heard: on a row from 50% up, between two rows below. For the three sounds playing a scale of 8 held notes, each played at least 70 cents from the one before, exactly 8 bars are drawn.
- **AC24** (Test)**:** Without a correction by hand, the sound has the same samples as part 1.
- **AC25** (Test)**:** A tap on a note, or up to 24 dp above or below it, chooses it; the second line gives its name, the note played and the cents. A sideways drag chooses the notes whose middle it covers. A tap where there is no note, outside the selection, removes it. With the switch off, no note can be changed and the switch stays displayed.
- **AC26** (Test)**:** A vertical drag moves the note by whole semitones, at least 16 dp for each. **−** and **+** move it by one. It stops 5 semitones from what was played.
- **AC27** (Test)**:** A note moved by hand is heard in tune with its new place within 5 cents, at any strength from 0 to 100%. The held part of the other notes keeps its pitch within 2 cents.
- **AC28** (Test)**:** **Original** gives the held part of the note its original pitch, within 2 cents. **Automatic** gives back exactly the automatic sound.
- **AC29** (Test)**:** A new key or strength does not move notes placed by hand or left as **Original**. After *Trim* and *Cut*, corrections stay on the same sound.
- **AC30** (Test)**:** Each drag, tap on **−** or **+**, **Original** and **Automatic** is one step of **Undo**, which chooses the notes again.
- **AC31** (Test)**:** A note can be chosen and corrected without dragging or tapping the drawing, with its spoken labels alone.
- **AC32** (Phone CI)**:** Automatic, placed by hand and **Original** differ without color. New screenshots in both sizes: notes, one note chosen, several chosen, zoomed in, switch off, large text.
- **AC33** (Phone)**:** With a 2-minute melody, zoomed to 5 seconds, the wrong note is corrected with one finger at the first or second try.

## For the Technical Architect

The first five objections of 0014 are accepted and written above; the sixth asks for nothing. To settle in 0014, each changing what the user sees:

1. **Opening must also clear "Exported" and "Too loud"**, in every case of `openAutotune`, even without a step. Otherwise they hide "Finding the notes…" and "No clear note found…".
2. **Order of the second line**, as under [States](#states). In 0014, "Few clear notes" comes before the selection: in part 2 it would always hide the name of the chosen note.
3. **Part 2, when the notes cannot be changed:** 0014 does not say what is shown with the switch off, or without an autotune or a clear note. See [Notes](#notes-part-2).
4. **A lone track replaced by another recording** (005, nothing to lose) closes the panel, as closing the window does.

## Choices made for the PO

Each is the simplest good one found. All can be changed. No other question is open.

| # | Choice | Instead of |
|---|---|---|
| 1 | Autotune covers the whole track; part 2 can leave notes as they were | Acting on a selection as *Trim* does: several corrections on one track, to find again later |
| 2 | It is a setting that stays open to change, with a switch | An edit fixed once applied, with **Apply** and **Cancel** |
| 3 | The first tap turns it on | Controls to fill in before hearing anything |
| 4 | One slider, from light to robotic | Two, strength and speed: more to understand, and most combinations are of no use |
| 5 | All 12 notes and 50% to begin | Asking for the key first, or guessing it |
| 6 | Major and natural minor only | Harmonic minor, pentatonic, blues, or a choice of single notes |
| 7 | No question about the instrument | Choosing Voice, Tenor sax or Guitar each time |
| 8 | The key is in concert pitch, with the written key beside it for the tenor sax | The written key, which would differ from the guitar's in the same mix |
| 9 | **✕** goes up one row, "Start" leaves the portrait panel, and the level's slider is shorter | A third row, with a waveform 48 dp lower |
| 10 | The notes replace the waveform while Autotune is open | One more button to switch between the two |
| 11 | Notes move by whole semitones, 5 at most | Cents, and larger moves that sound false |

## Not in this version

- Chords, correction live while recording, harmonies (PRODUCT.md).
- Autotune of only a part in part 1, several keys in one track, guessing the key, other scales.
- Moving a note in time, changing its length, splitting or joining notes, drawing the pitch by hand, setting the vibrato of a single note.
- Saving a preferred key or strength for the next track. Saving the work: [006](../PRODUCT.md#006-projects).
