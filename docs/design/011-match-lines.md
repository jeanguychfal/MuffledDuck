# 011-match-lines: One tap puts all the tracks together, beat on beat

- **Status:** Approved by the PO on 2026-12-31, with "yes" to question 1
- **ADRs:** [0024](../adr/0024-match-lines.md). Builds on [0022](../adr/0022-marks-and-a-varying-tempo.md) (a speed that varies, as in **Even out**), [0023](../adr/0023-sections.md) and [0019](../adr/0019-automatic-tempo.md)
- **Changes:** [010](010-tempo-marks.md). What is not said here stays as there: marks, BPM, sections, screens

## Goal

The PO, after trying all of 010: "PR10 do something, it just that I'm not sure what it does. What I wanted, is to have several track match together. This is not what I got." And before: "I was expecting the match to match each line of each tempo lines of each track".

1. **One tap, and all the tracks of the window play together, beat on beat.** Today a track gets one speed for each section, so a player who wavers drifts away and back, and tracks set by hand are left out.
2. **The user sees what will move, and which tracks are together.** Today one line of text speaks of the current track.

There is still one BPM for each section to see and to edit. The sound is stretched a little between the beats under it.

## Main path

1. Four tracks, roughly in place. **Tools > Tempo** on any of them. One track **leads**, here "guitar", and never moves. The second line says what the tap will do.
2. **Match all.** Bass and sax go onto the lines of the guitar. The voice has no clear beat: its lane says what to do.
3. **▶**: all are heard at once. Tap "voice", mark two beats, **Match all**: it joins, and the others do not change.

```
 Before                                After one tap
│ Match all: 2 tracks go onto gui… │  │ 2 of 3 together with guitar.     │
│ guitar · leads                   │  │ guitar · leads                   │
│   │▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁▂▅│▂▁▃▅│▁▂   │  │   │▅▃▂▁│▅▂▁▂│▃▂▁▃│▂▁▂▅│▂▁▃▅│▁▂   │
│ bass · apart                     │  │ bass · ✓ together                │
│  │▂▁▂▅▂│▁▂▅▂▁│▂▅▂▁▂│▅▂▁▂▅│▂▁▂    │  │   │▂▁▂▅│▂▁▂▅│▂▁▂▅│▂▁▂▅│▂▁▂▅│▂▁   │
│ sax · apart                      │  │ sax · ✓ together                 │
│    │▃▅▂│▁▃▅▂▁│▃▅▂▁│▃▅▂│▁▃▅▂▁│▃   │  │   │▃▅▂▁│▃▅▂▁│▃▅▂▁│▃▅▂▁│▃▅▂▁│▃▅   │
│ voice · mark two beats           │  │ voice · mark two beats           │
│   ▂▅▃▂▁▃▅▂▁▂▅▃▂▁▃▅▂▁▂▅▃▂▁▃▅▂▁    │  │   ▂▅▃▂▁▃▅▂▁▂▅▃▂▁▃▅▂▁▂▅▃▂▁▃▅▂▁    │
│ [Mark a beat][Match all][⋮][Done]│  │ [Mark a beat][Match all][⋮][Done]│
│ [−] 100 BPM [+]   [to guitar ▾]  │  │ [−] 104 BPM [+]   [to guitar ▾]  │
│      100%                        │  │     104% ± 4%                    │  the most it is stretched
```

The large view is not drawn. No new button or row. Landscape and PC: the same lanes and words, controls as in 010.

## What happens to each track

| Track | After **Match all** | Its lane |
|---|---|---|
| The one that leads | Nothing, ever | leads |
| With a clear beat, or two marks | Each line goes onto a line of the leader | ✓ together |
| No clear beat, or the app is not sure where it goes | Nothing | mark two beats |
| One place cannot be matched | All but that place | mark near *0:24* |
| Never opened in **Tempo** | As the others: the beats of all are searched when the tool opens, and the tap waits for them | |
| BPM set by hand, or an opened project | As the others: **all means all** ([question 1](#open-questions-for-the-po)) | ✓ together |
| With a repeated part | One speed, as its copies share one stretch | ✓ together, or "a part repeats" |

- **Lanes tell the truth at any time, not only after the tap.** "✓ together" is there while every known beat is within 0.03 s of a line of the leader. Move the track or change its BPM and it reads "apart". *Reason:* one glance answers "are they together?", also in a project opened again.
- **"✓ together" says that the lines meet, not that the bars do.** A track a beat late: drag it by a beat, then **Match all**.
- **To bring in a track that is out**, do what its lane says, then **Match all** again. Tracks already together do not change by a sample. "A part repeats": tap **Save this sound** first, or let that track lead: a loop is steady, and good to follow.
- **The leader is one for the window**, whichever track is current. It is the first track with a clear beat or two marks, until the user picks another in **to *guitar* ▾**. (In 010 it depends on the current track.)
- **The tempo of the whole:** set the BPM of the leader, then **Match all**.
- One tap is one step of **Undo**, for all tracks.

## How the lines are matched

- **A known beat is a mark, or a beat that the app hears clearly.** Only these pull the sound. Between two of them it is stretched evenly. *Reason:* the app must not bend music toward a guess. So a line on a line does not prove a beat there: if it sounds off, mark it.
- **Lines now go through the marks**, instead of beside them, and a mark wins over the found beat next to it. The others stay known, unless the marks contradict them. *Reason:* what is drawn is what is matched. The BPM stays the average.
- **A beat that the app finds steady keeps its evenly spaced lines**, used as drawn. Single notes can be up to 0.04 s from them, much of it the instrument.
- **The gentlest stretch that brings each known beat within 0.02 s of its line.** If one speed does it, nothing is stretched. *Reason:* taps are 0.025 s off on average ([0022](../adr/0022-marks-and-a-varying-tempo.md)), and going exactly onto each would make a steady player limp. That 0.02 s is hard to hear is *assumed*; the PO judges.
- **A wrong beat makes the music limp:** a found beat that needs over 10% more or less than its neighbors is left out, and named. A mark is trusted: done, and told as "Large change" (010). A mark beyond 70 to 150% is left out and named; the rest is matched.
- **With a count that is not sure**, the whole section keeps one speed, and that place is named.
- **If the leader wavers, all waver with it.** Before its first line and after its last, its lines go on evenly, and all tracks use them.
- **Double or half counts:** each line that has a partner goes onto it. One in between moves with its neighbors, not to the middle. *Reason:* swing is kept.
- **Sections** keep a BPM each, and meet without a gap.

## Afterwards

- **−**, **+** or a typed BPM: the section goes faster or slower as a whole, stretch kept.
- **Match all** again starts from the recording, never on top of the last result. If nothing changed, there is no step of **Undo**.
- Changing marks changes no sound until the next tap.
- **As played**, in **⋮**, removes the stretch and keeps the BPM and the place: the **Match** of today.
- **Even out stays**, for a track alone or to make the leader steady. A section has one stretch, and the last tap wins. "Even" leaves the lane: "± 4%" under the BPM says it for both.
- After **Match all**, "Try ⋮ Even out" and "Split near" are no longer said, except "Split near" where a track is refused.

## Texts

The lane says what each track needs, so the second line is about all of them. While the user marks a track, it guides the marking, as in 010.

| When | Second line |
|---|---|
| Before | Match all: *2* tracks go onto *guitar*. |
| All together | All together with *guitar*. |
| Some are not | *2* of *3* together with *guitar*. |
| No track can lead | No clear beat found. Mark two beats in each track. (010) |
| A large change | Large change… (010), before the texts above |

**Lane:** leads · apart · ✓ together · mark two beats · mark near *0:24* · a part repeats. **Button:** Match all. **Removed:** "even", "*n* tracks matched.", "*bass* was set by hand.", "Marks changed. Even out again?" ("apart" says it).

Finding the beats, a file that cannot be read, no room, a call, a take: as in 010.

## Parts

| Part | What the user can do with it | Acceptance criteria |
|---|---|---|
| 1 `together`, in two pull requests: `hear`, then `see` | **Match all**, hear several tracks together, then see in the lanes which are. A track with sections gets one speed for each, as today, and its lane says if that is enough | AC1 to AC10 |
| 2 `sections` | The same line by line in a split track | AC11 |
| 3 `find-the-place` | A tap on "mark near *0:24*" goes there, with the pale band of 010 | AC12 |

## Acceptance criteria

- **AC1:** Four tracks, one steady and leading, three wavering by 3%: after one tap, each known beat not named is within 0.02 s of a line of the leader by the plan, 0.04 s in the sound. All three lanes say "✓ together".
- **AC2:** The same with a leader that wavers by 3%. No sample or place of the leader changes, whichever track is current.
- **AC3:** Tracks set by hand, and those of a project just opened, are matched too.
- **AC4:** A track without a beat does not change and says "mark two beats". After two marks and a second tap it is together, and no sample of the others has changed.
- **AC5:** "✓ together" becomes "apart" as soon as a track is moved by 0.1 s or its BPM changes by 2%, and comes back with **Undo**. It can be told from "apart" without color, and is spoken with the name.
- **AC6:** If one speed is enough, the samples are those of the **Match** of 010, if it was on the same beats. A steady track with a mark on every beat, each up to 0.03 s off: no part is over 5% from the speed of its section at 120 BPM or slower, 10% at 200.
- **AC7:** One found beat moved by 0.1 s among good ones, at 90 BPM or faster, is left out and named; the beats beside it are matched. So is a mark beyond 70 to 150%.
- **AC8:** A track counted twice as fast has every second line on a line; an offbeat keeps its share of the gap.
- **AC9:** A second tap changes nothing and adds no step. One **Undo** takes back all tracks. **As played** gives one speed at the BPM and place shown. The result is the same after opening the project again.
- **AC10:** Lines go through the marks. The texts and both rows fit at 360 dp, with names of 6 letters.
- **AC11:** Two sections 6% apart, each wavering by 2%: as AC1, each with its BPM, one starting exactly where the other ends.
- **AC12:** A tap on "mark near *0:24*" makes that track current with the cursor there. After a mark there and **Match all**, the text goes.

## Not in this version

Keeping a track out of **Match all** (use **As played** and the BPM after it) · choosing how strongly to match · a stretch of its own for each copy of a repeated part · keeping a slowing-down on purpose.

## The default: a reserve of the designer

**The PO:** the tap matches every line. **The designer:** agreed, but stretching can do a harm that one speed cannot, when a beat is wrongly found. If real takes limp in part 1, one speed becomes the default again, and line by line a choice in **⋮**.

## Open questions for the PO

1. **Does "all" include the tracks whose BPM you set by hand?** On 2026-12-25 you decided that **Match** leaves them alone. *Recommended:* yes, include them. Every changed track of an opened project counts as set by hand, so **Match** can leave out nearly all of them. **Decided on 2026-12-31: yes.**
2. **After part 1: does it sound right on your own takes?** Part 2 waits for this. *Recommended:* judge **Even out** at the same time, as it is the same way of stretching.
3. **Keep Even out in the menu?** *Recommended:* yes, as only it can make a track steady when it is alone.
