# Testing on a PC

Two parts: [the MuffledDuck app on Windows](#the-muffledduck-app-on-windows), with the checks by hand on the
PC and on the phone (those of the tracks and of the import apart, for each, and those of the autotune, of Repeat, of Volume, of Tempo and of Match for both), then [the developer programs](#developer-programs) (tuner and spectrum).

## The MuffledDuck app on Windows

The same screens as the phone, with the computer's microphone and speakers. It needs Windows 10 or 11,
64-bit, Intel or AMD. No installer, no administrator rights and no Java.

### Get it and start it

Download `MuffledDuck-<version>-windows.zip` from the GitHub release page, next to the phone's APK. Before a
change is merged, take **App (zip)** in the comment **Try MuffledDuck** of the pull request instead, signed in to GitHub (GitHub wraps it
in a zip of its own: extract that one first).

1. Right-click the zip, **Properties**, tick **Unblock** if it is there, **OK**.
2. Right-click the zip, **Extract All**. Do not start the app from inside the zip.
3. In the `MuffledDuck` folder, double-click `MuffledDuck.exe`.

If Windows says "Windows protected your PC", click **More info**, then **Run anyway**. It says so because the
app is not signed. A PC with *Smart App Control*, or managed by a company, may refuse it altogether.

To update, extract the new zip and delete the old folder: recordings and settings stay. Recordings are in the
`MuffledDuck` folder of your Music folder; the path is written under the list. The log, for a bug report, is
`%LOCALAPPDATA%\MuffledDuck\muffledduck.log` (`muffledduck.previous.log` for the run before).

Projects are ordinary folders in `Projects`, inside the folder of the recordings. To keep one, copy its folder.

### Checks by hand on the PC

CI has no microphone, no speakers, no graphics card and cannot sleep. In this order:

- [ ] Following the three steps above and nothing else, the window shows within about 5 seconds.
- [ ] **Tuner:** play an instrument. The note and the needle follow as on the phone.
- [ ] **Spectrum:** it follows the instrument and moves without visible jerks for 10 seconds. Maximize the
      window and look again.
- [ ] **Piano:** holding the mouse button sounds a key, sliding changes it, releasing stops it, also when the
      button is released outside the window.
- [ ] **Record:** record, then **Stop**. The take is first in the list. It sounds right with **▶** and in
      another program.
- [ ] Pause, drag the slider, rename, delete. While a take plays, work in another window: it goes on. Press
      **Record** while it plays: playback stops and is not in the new take.
- [ ] **⋮**, **Show in folder:** File Explorer opens with that file selected. Again after renaming the take to
      a name with spaces, accents and `#`.
- [ ] During a take, resize the window, minimize it and work elsewhere for a while. The time goes on and the
      take has no gap.
- [ ] Make the window narrow: the bar moves to the bottom. It cannot be made very small. A dialog stays open,
      with what you typed, while you resize.
- [ ] Close the window with **X** during a take, then start the app again: the take is in the list, plays to the
      end, and there is no message about it.
- [ ] Start the app while it is open: "MuffledDuck is already open." The first window is unchanged.
- [ ] During a take, unplug the microphone (or choose another one in the Windows sound settings): the take
      stops, is saved, and a notice says so.
- [ ] With no microphone, or with it refused in Windows, a banner shows. Plug it in or allow it, click
      **Try again**: it works without a restart.
- [ ] Unplug the headphones while a take plays: the row is never stuck and **▶** works.
- [ ] Start a take and leave the PC alone longer than its screen and sleep delays: the screen stays on.
- [ ] Put the PC to sleep during a take. After waking, the take is saved with the notice, with at most
      1 second recorded after waking.
- [ ] Change the computer's clock during a take: the take goes on.

### Projects: checks by hand on the PC

Have four takes of 2 minutes made on this PC. Most important first.

- [ ] **Save and come back.** Open a take, **Add a track** three times, move one, mute one, set a level, make a cut.
      **Save**, type "Jam", **Save**: the line says "Saved in Jam." Close the window with **X**, start the app:
      "Jam" is under **Projects**. Click it: the same tracks, places, levels, mute and cut. **▶** sounds as before.
- [ ] **Closing gives the work back.** In "Jam", change a level and close the window at once with **X**. Start the app:
      "Not saved: Jam, 4 tracks" is first. **Continue**: the level is as you set it, "Jam · changes not saved".
- [ ] **Ended by the system.** Change something, wait 3 seconds, end MuffledDuck in the Task Manager. Start it:
      **Continue** gives the change back.
- [ ] **The folder.** In the list, **⋮**, **Show in folder:** File Explorer shows the folder of Jam, with a WAV for each
      sound and `project.muffledduck`. Copy the folder to another place, then **⋮**, **Delete** in the app: it is gone
      from the list and from the disk. Copy it back into `Projects`, start the app: it opens.
- [ ] **Your files stay.** Put a text file in a project's folder, then delete the project in the app: the text file and
      the folder stay.
- [ ] **A recordings folder that is in OneDrive** (your Music folder is synchronised; skip if it is not). Save a
      project, wait until OneDrive shows it as synchronised. Choose a track with a cut, **⋮**, **Save this sound…**,
      **Replace it in this project**, **Save**. Go back to the list with **←**, but do not close the app: the former
      file stays until then, for **Undo**. Wait a moment and look in the folder: **the former file is gone**, one WAV
      is there for that sound. If two are left, say so: the app does not see the folder as an ordinary one.
- [ ] **A file in use.** Open a sound of a project in a player that holds it, then **Rename** the project in the list:
      either it works, or "The project could not be changed…" and the old name stays, with all its sounds.
- [ ] After saving, rename and delete the recordings in the **Record** tab: the project still opens and plays.
- [ ] With large tracks (30 minutes if you have them): make a change, **Save as…** a new name, and close the window while it reads **Saving…**. At the
      next start the project opens, or the work is offered; nothing is half.
- [ ] **Autotune in a project.** Open a sung or played take, **Autotune**, choose a key, move one note, **Done**, then
      **Export** it from **⋮** under a name. **Save** as a project and close the window with **X**. Start the app and
      open the project: "Finding the notes…" shows, then the track reads "autotune", the moved note is where you left
      it, and a new **Export** sounds the same.
- [ ] **⋮**, **Save this sound…** on that track, **Replace it in this project**: it sounds corrected, and **Autotune**
      is off. **Undo**: the former sound is back, with its notes, at once.

### Tracks: checks by hand on the PC

Have four takes of 2 minutes made on this PC (their sample rate is then the same), a sound at another rate (a WAV or
MP3 at 44.1 kHz if the takes are at 48 kHz, through **Browse…**), and four more sounds for the eight tracks.

One track:

- [ ] **Record** tab, **⋮**, **Edit** on a take of 2 minutes: the **Edit** tab opens, and the waveform shows within
      about 1 second.
- [ ] Drag to select, move both grips, use **−**, **+**, and click and drag on the navigator: from the whole take down
      to 1 second across. The selection stays on the same sound. The wheel zooms around the pointer.
- [ ] Dragging, zooming and scrolling follow the mouse without visible jerks.
- [ ] **Trim**, **Cut**, **Fade in**, **Fade out** and each **Undo** show their result within 1 second.
- [ ] **▶** plays through the speakers what you see, only the selection if there is one. No click at a cut.

Several tracks:

- [ ] **Add a track** until there are four takes of 2 minutes, then **▶:** the sound starts within 2 seconds. Press **+**
      of the start while it plays: it starts again within 2 seconds, from the same place.
- [ ] Add up to 8 tracks, then **▶:** the sound starts within 4 seconds. Replace one by the sound at the other rate,
      **▶** again, and write down the wait (there is no limit for this case).
- [ ] Drag tracks with the mouse, also to the start or the end of another one, where they stick: they follow the mouse
      without visible jerks, with 8 tracks too. A click without moving only chooses the track.
- [ ] While it plays, open another tab, then come back: it is paused, everything is as it was, and it does not start
      again by itself. Unplug the headphones while it plays: **▶** still works.
- [ ] **⋮**, **Export…**, then listen to the new recording in the **Record** tab and in another program: it is what **▶** played.
      The originals are as before.
- [ ] Delete the file of one track in File Explorer, then **▶:** the line names it, and **✕** removes it.
- [ ] Make the window narrow and low: every control is still reached, by scrolling where needed.
- [ ] With tracks of 30 minutes if you have them, **⋮**, **Export…**, **Export**, and close the window at once: at the next start, the
      export is either complete or absent, and no message shows.

### Autotune: checks by hand, on the PC and on the phone

CI proves the autotune on synthetic sounds only: what real sounds become is judged here, by ear. Do them on each, with
headphones. Have a melody sung, one played on the tenor sax and one on the guitar, one note at a time and a little out
of tune, and one melody of 2 minutes. Have also held notes, about 2 seconds each, sung on "a", "e", "i", "o" and "u",
each vowel on a low and on a high note.

In the **Edit** tab, open a sound, tap **Autotune**, then **▶**. The strength is 50%. The switch compares with the
original at the same place.

- [ ] Voice, sax and guitar melody at **50%**: it sounds natural, each note is in tune, vibrato and slides are still
      there.
- [ ] The same three at **100%**: it sounds robotic, with flat notes and sudden steps.
- [ ] At 50% and at 100%, with each of the three: no click, at the start of a note, between two notes and at the end.
- [ ] Each held vowel, low and high, at 50%, switch on and off: it is still recognized as the same vowel. Write down
      each one that is not, with its note.
- [ ] **Waits**, with the 2-minute melody: the notes are found in 10 seconds at most, once. After that, **▶** or a
      change (switch, key, strength) is heard within 3 seconds.
- [ ] On the phone only, as a search on a PC ends too soon to see it: in Android's settings, set the screen timeout to
      15 seconds. Open a take of 30 minutes, tap **Autotune** and do not touch the phone: the screen stays on, and the
      percentage reaches the end. If it gets there in less than 15 seconds, this says nothing. Then put the timeout back.

#### Note by note, on the PC and on the phone

With the sounds above. With **Autotune** open and the switch on, the large view shows the notes. To zoom, pinch on the
phone, turn the mouse wheel over the notes on the PC, or use **−** and **+** beside the navigator, under or above the
notes. The two times above the notes say which part of the sound is in view.

- [ ] Voice, sax and guitar melody: each note that was sung or played is a bar, at its place in time and at the note that
      is heard. Write down each note that is missing, cut in two or added.
- [ ] The 2-minute melody, zoomed until the two times above the notes are about 5 seconds apart: listen with **▶** for a
      wrong note (if there is none, take any note). On the phone, drag its bar up or down with one finger to the right
      note: the bar under the finger is the one that moves, the line under the top bar names the note on the way, and it
      is on the wanted row at the first or second try. On the PC, the same with the mouse.
- [ ] Tap a note, or just above or below it: the line under the top bar gives its name, the note played and the cents,
      as "D4, played C♯4 +38 cents", and **▶** plays that note alone. The **−** and **+** on each side of its name in the
      panel move it by one semitone, and it stops 5 semitones from what was played.
- [ ] Move a voice, a sax and a guitar note by 1 and then by 3 semitones: it is in tune at its new place and there is no
      click before or after it. Write down how natural it sounds.
- [ ] Press **−** beside the note's name while **▶** plays: the sound starts again from the same place, with the note
      moved.
- [ ] Drag sideways across several notes: the panel says how many ("3 notes"). **−** and **+** move them all.
- [ ] **Original** on a note that was moved: it sounds as sung. **Automatic**: it sounds as before it was moved. **Undo**
      takes back one change at a time and chooses the note again.
- [ ] **Unselect**, or a tap where there is no note, outside the chosen part, and the usual controls of the autotune are back. Change the key and
      the strength: a note that was moved by hand stays where it was put.
- [ ] Tap **Done**, drag on the waveform across a part before a note that was moved and tap **Cut**, then drag across a
      part that holds the note and tap **Trim**: the note is still moved in what **▶** plays, and after **Autotune**
      its bar is still there.
- [ ] Turn the switch off: the bars are dimmed, a drag up or down on one does nothing, and the original is heard. On
      again: the corrections are back.

### Repeat: checks by hand, on the PC and on the phone

CI proves the joints on synthetic sounds only: how a loop of real playing turns is judged here, by ear. Do them on each,
with headphones. Have a take of a few bars played or sung with a metronome in the headphones, so that the metronome is
not in the take, and a take of one hand clap, shorter than 2 seconds.

- [ ] In the **Edit** tab, open the take and drag across one bar, from just before a beat to just before a beat. Zoom in
      on both ends and move the grips there. Tap **Repeat**, then **+** until **Copies** reads 3: the bar is heard four
      times with **▶**. **No click at any of the three joints**, also with the volume turned up.
- [ ] Count or clap along: the four bars stay in rhythm. If the loop limps, tap **Undo**, move an end by a little, and
      **Repeat** again: note how many tries it takes until it turns in rhythm.
- [ ] Tap **Done**, then **▶** from before the bar: the whole take, with no click where the copies begin and end.
      Cut one copy, tap **Undo**, then fade out another: the other copies sound as before.
- [ ] The hand clap, without a selection: **Tools**, **Repeat**, tap the time of **One every** and type 2, then set
      4 copies. Each clap is as sharp as the first, every 2 seconds, with silence between.

### Volume: checks by hand, on the PC and on the phone

CI proves Volume on sounds made by a program only: whether a real take sounds even, and whether the sounds found are
the ones you hear, is judged here, by ear. Do them on each, with headphones. Have a take of 1 to 2 minutes, played or
sung in phrases with a short pause between them, some clearly softer than others and at least one very loud; and a take
of a drum, or of hand claps, some hard and some soft.

- [ ] In the **Edit** tab, open the take of phrases, tap **Tools**, then **Volume**. Within about 1 second (on the
      phone, write the wait down), each sound has a short line across it, a dashed line crosses the waveform, and the
      text under the top bar says how many sounds there are. **They are the phrases you hear:** write down each one that
      is missed, cut in two or joined to the next.
- [ ] Note which phrases are soft and which are loud, then tap **Even out all** and **▶**: **they all sound about
      equally loud**. The lines across the sounds are now at the height of the dashed line; the highest points of the
      waveform need not be. **Undo** gives the take back as it was; **▶** again to compare.
- [ ] Tap a phrase: it is selected. Drag it up, then down, with one finger or the mouse inside the selection: it gets
      taller and shorter as you move, and **▶** plays it louder and softer. **−** and **+** do the same, 1 dB at a
      time. **No click where the phrase begins and ends**, and the other phrases sound as before.
- [ ] Drag sideways to choose the soft half of a long phrase, and make it louder with **+**: it follows. Listen at its
      two ends and write down whether a step is heard.
- [ ] Tap a soft phrase that you have not changed yet and raise it by 12 dB with **+**: write down whether the noise
      that comes up with it is a problem. **Undo**.
- [ ] Tap **←** and, if asked, **Don't save**. Open the take of drums or claps, tap **Tools**, **Volume**, then **Even
      out all**: the soft hits become as loud as the hard ones. That is meant; write down whether it is what you want.
      **Undo**, then tap one soft hit and raise only that one.
- [ ] Tap **←** and, if asked, **Don't save**. Open the take of phrases again, **Save** it as a project, then tap
      **Tools**, **Volume**. Tap the very loud phrase and raise it with **+** until **▶** shows "Too loud: turned down
      by … dB.", with a number of 12 or less, then tap **Done**, **⋮**, **Save this sound…**, **Replace it in this
      project**, **Save**. The text says "Level raised by … dB, to sound the same.", and **▶** sounds as before,
      without distortion. **Undo** brings back the former sound and level.

### Tempo: checks by hand, on the PC and on the phone

CI proves the tempo on sounds made by a program only: whether a real take still sounds well is judged here, by ear. Do
them on each, in this order, with headphones. Have two takes of 2 minutes of the same piece at tempos about 3% apart,
one of them with drums or claps (below, the first take is "guitar" and the second "sax"), and for the last check enough
takes of 2 minutes for eight tracks.

- [ ] In the **Edit** tab, open "guitar", tap **Add a track** and add "sax". Tap "sax", then **Tools**, **Tempo**. The
      text under the top bar says "Drag a beat under the same beat of another track."
- [ ] Drag "sax" in the list, so that its first beat is under that of "guitar". Then drag the large view sideways, from a
      late beat of "sax" to the same beat of "guitar": the beat follows the finger or the mouse, the start of the track
      stays, and a dotted line crosses the large view and both tracks until you let go. Note whether this takes **less
      than a minute**.
- [ ] Tap **▶** from the start and listen to the end: **the two stay together**. Listen to "sax" alone (**This track
      only**): write down whether the change of tempo is heard, as *not heard*, *heard but fine* or *not good*, and
      whether its pitch is the same as before. Then untick **This
      track only**, so that both are heard again.
- [ ] Tap **−** and **+**: 0.1% each; held, they repeat. Move the slider: 1% at a time. Tap the number and type "103,5":
      the track is at 103.5%. Type "200": "Type a percentage from 70 to 150." and nothing changes.
- [ ] Try 90% and 110%, then 70% and 150%, each with **▶**: write down how each sounds. After each **▶**, if "Preparing
      the sound…" shows, note the seconds until the sound (**5 at most** for one track).
- [ ] Tap **Undo** until the tempo is the one you had dragged, then **Done**. The track is named "sax · tempo …%". **⋮**,
      **Export…**: the new recording sounds as **▶** did.
- [ ] **Save** the tracks as a project. Close the app completely (on the phone, swipe it away from the recent apps), start
      it again and open the project: the tempo is there and **▶** sounds the same.
- [ ] Tap "sax", **⋮**, **Save this sound…**, **Replace it in this project**, **Save**. The track is then at 100%, as long
      as before, and **▶** sounds the same. **Undo** brings back the former sound and its tempo.
- [ ] **The wait to measure.** Make a project of **eight tracks of 2 minutes**, set each to **97%** (tap the track,
      **Tools**, **Tempo**, tap the number, type "97", **Done**), and save it. Close the app completely, start it again,
      open the project and tap **▶ at once**. **Write down how many seconds pass until the sound** (with a watch). Over
      **20 seconds**, say so: the preparation is then to be made faster. On the phone this is the number that counts.

### Match: checks by hand, on the PC and on the phone

CI proves **Match** on sounds made by a program only: no take of yours, no phone and no room has been tried. Whether
tracks stay together is judged here, by ear. Do them on each, in this order, with headphones. Have at hand:

- two takes of 2 minutes of one piece, at tempos a few percent apart, both with a clear beat (drums, claps, strumming):
  below "guitar" and "sax";
- a solo of the same piece (a voice or one wind instrument, no beat under it): below "solo";
- if you have them: a bass line, one bar made four times with **Repeat**, and a take that speeds up or slows down.

- [ ] In the **Edit** tab, open "guitar", tap **Add a track** and add "sax". Drag "sax" in the list so that its first
      beat is under that of "guitar", within about a tenth of a second. Note the time: **under a minute** from here to
      the two staying together.
- [ ] Tap "sax", then **Tools**, **Tempo**, then **Match**, once. No question comes. If "Finding the beats…" shows,
      note the seconds it takes (**10 at most** for two takes of 2 minutes).
- [ ] The second line says "… BPM, as guitar". Tap **▶** from the start and listen to the end: **do the two stay
      together?** Write down *yes*, *half a beat off*, *a beat off* or *they drift*. If half a beat or a beat off, drag
      "sax" in the list by that much, and listen again.
- [ ] Correct by hand as needed: drag the large view, **−**, **+**, the slider or the number. Then tap **Undo** until
      the tempo that **Match** set is back (if you corrected nothing, it is there already), and again until "sax" is at
      100%: its tempo and place of before. Tap **Match** again.
- [ ] **By a line.** Tap the number and type a tempo 3% under the one that **Match** set. Zoom in until the lines are
      far apart. In the large view, drag a late line of "sax" (lower half) onto the line of "guitar" that it was on
      (upper half): it sticks there, and the tempo is again about that of **Match**. **▶**: the two stay together.
      **Undo** once: the typed tempo is back. **Undo** again: that of **Match**.
- [ ] Tap **+** once, then tap "guitar" and tap **Match**: the line says "sax was set by hand." and "sax" does not
      change. Tap "sax" and **Match**: it is matched again.
- [ ] **The reference.** Beside the slider a button says **to guitar ▾**. Tap it: the menu lists the tracks, "guitar"
      marked. Choose "sax": no sound and no tempo changes, and the button says **to sax ▾**. Tap "guitar" and
      **Match**: the line says "… BPM, as sax", and nothing moves, as the two are together already (if the tempo or the
      place of "guitar" did change, **Undo** once). Tap "sax", then **to sax ▾**, and choose "guitar" again.
- [ ] **Done**, **⋮**, **Export…**: the new recording sounds as **▶** did. **Save** the tracks as a project, close the
      app completely, open the project: the same tempos and places, and **▶** sounds the same.
- [ ] **A solo.** Remove "sax", so that only "guitar" is left (after opening a project, "sax" counts as set by hand,
      which the line would say too). **Add a track** "solo", tap it, **Tools**, **Tempo**, **Match**. Expected: "No
      clear beat in solo. Set the tempo by hand." and "solo" does not change. If it is matched instead, listen and write
      down whether it is right. Then set it by hand and note whether that is as easy as in the checks of Tempo. Remove
      "solo".
- [ ] **What else you have**, added beside "guitar" one at a time (remove each before the next): the bass line, the
      bar made four times, the take that changes speed. For each, write down what the second line says and, by ear,
      whether it is right. A match said without a warning that sounds wrong is the fault to report.
- [ ] On the phone only: close the app completely, open the project, tap a track, **Tools**, **Tempo**, **Match**, and
      at once, while "Finding the beats…" shows, go to the **Record** tab and tap **Record**. Stop after a few seconds
      and go back to **Edit**: the search was given up, no tempo and no place has changed, and **Match** works. If the
      beats were found before you could tap **Record**, the match is simply done: **Undo** it, and write down that the
      search was too short to interrupt.

### Import: checks by hand on the PC

Have a stereo MP3 of 4 minutes, a WAV, a FLAC and a USB key with a sound on it.

- [ ] **Edit** tab, **Browse…:** the Windows file window opens and shows the .wav, .mp3 and .flac files.
      Typing `*` as the name shows every file. Closing it changes nothing.
- [ ] Import the 4-minute MP3 from the PC's disk: the window opens within 10 seconds, and **▶** plays the song.
- [ ] Import the WAV and the FLAC, then a file from the USB key. Each is in the **Record** tab too, and the file
      it comes from is as before.
- [ ] A file from a synchronised cloud folder that is not downloaded yet (OneDrive) is imported, or an error says
      that it cannot be.
- [ ] A picture renamed to `.mp3` shows "This file cannot be imported. Choose a WAV, MP3 or FLAC sound."
- [ ] Import a sound file of about 30 minutes from a slow USB key, which leaves time, and close the window while the
      bar moves: at the next start nothing of it is in the list, and no message
      shows.

### Import: checks by hand on the phone

Have a stereo MP3 of 4 minutes stored on the phone, a USB key with a sound, and three large sounds (a file of about
30 minutes) in Google Drive that were never opened on the phone: once downloaded, a file is kept on the phone and
imports in a few seconds, so each check below takes a new one. To get them: record about 30 minutes in the Windows app,
then upload three copies of the file to Drive from the PC, under different names.

- [ ] **Edit** tab, **Browse…:** the system's picker opens and shows WAV, MP3 and FLAC files, among all
      others. Closing it changes nothing.
- [ ] Import the 4-minute MP3 from the phone: the window opens within 10 seconds, and **▶** plays the song.
- [ ] Import from the USB key, and one of the large files from Google Drive: the bar moves while the file comes. The
      copy has the file's name.
- [ ] Choose another large file of Google Drive that was never opened, then **Cancel** at once: the first screen is
      back and nothing is added.
- [ ] In airplane mode, choose a third large file that was never opened: an error says that the file cannot be
      imported, and the app goes on. If Drive does not let you choose it, that is fine too.
- [ ] Choose a picture: the error names the three formats.
- [ ] With **Don't keep activities** (developer options) on, import a file: it arrives all the same. Turn the
      option off again.
- [ ] In the developer options, set **Background process limit** to **No background processes**. Open the picker,
      press Home, open another app, then go back to MuffledDuck with the recent apps button and choose a file: it is
      imported. Set the limit back to **Standard limit**.
- [ ] Import a sound file of about 30 minutes from Google Drive (never opened) or from a slow USB key, which leaves
      time. While the bar moves, press Home, wait, come back: it has gone on, or nothing of it is in the list.

The developer options, on the Samsung Galaxy A17: **Settings**, **About phone**, **Software information**, then tap
**Build number** 7 times. They are then at the bottom of **Settings**. When the checks are done, put back what you
changed, then turn **Developer options** off with the switch at the top of that screen.

### Tracks: checks by hand on the phone

Have four takes of 2 minutes made on this phone (their sample rate is then the same), one of 30 minutes, a sound at
another rate (a WAV or MP3 at 44.1 kHz if the takes are at 48 kHz, through **Browse…**), and four more sounds for the
eight tracks.

One track:

- [ ] **Record** tab, **⋮**, **Edit** on a 2-minute take: the **Edit** tab opens, and the waveform shows within 1 second.
- [ ] Drag to select, move both grips, pinch, scroll with two fingers, **−**, **+** and the navigator: from the whole
      take down to 1 second across. The selection stays on the same sound.
- [ ] Dragging, pinching and scrolling follow the finger without visible jerks.
- [ ] **Trim**, **Cut**, **Fade in**, **Fade out** and each **Undo** show their result within 1 second.
- [ ] The 30-minute take opens, can be edited, undone, heard and exported. It may take several seconds; the app
      does not crash.
- [ ] Start playing a take in the **Record** tab, then choose **Edit** on it: the microphone indicator of Android does
      not show.

Several tracks:

- [ ] **Add a track** until there are four takes of 2 minutes, then **▶:** the sound starts within 2 seconds. Press **+**
      of the start or **Mute** while it plays: it starts again within 2 seconds, from the same place.
- [ ] Add up to 8 tracks, then **▶:** the sound starts within 4 seconds. Replace one by the sound at the other rate,
      **▶** again, and write down the wait (there is no limit for this case).
- [ ] Drag tracks with a finger, also to the start or the end of another one, where they stick: they follow the finger
      without visible jerks, with 8 tracks too. A tap only chooses the track. With large text, the list still scrolls.
- [ ] Turn the phone sideways. Set **Level** with a finger: the slider follows it, the value is right, and the sound has
      it when the finger is lifted.
- [ ] Play a selection, then each of these in turn: change tab, press Home, receive a call, start music in another app,
      unplug the headphones. Each pauses it, it never starts again by itself, and everything is as it was.
- [ ] The back gesture: with nothing to lose it returns to the first screen of the **Edit** tab, otherwise it asks first.
      A drag that starts near the edge of the waveform selects and does not go back.
- [ ] **⋮**, **Export…**, **Export**, and press Home at once. Come back: "Exported as Mix. It is in the Record tab.", and the recording plays
      in full there and is what **▶** played.
- [ ] Open the **Export** dialog (**⋮**, **Export…**) and the typed start time, with the keyboard: both fields and their buttons can be used.
- [ ] With TalkBack: every control is spoken, the waveform says its length, position and selection, its slider moves
      the cursor, the three actions of its menu make and remove a selection, and the slider of a track moves it by
      1 second.

### Projects: checks by hand on the phone

Have four takes of 2 minutes made on this phone. Most important first. **Do not uninstall the app: it deletes the
recordings and the projects.** Install the new APK over the old one.

- [ ] **Nothing is lost by the update:** all recordings are there and play, the settings are as before, and the **Edit**
      tab has no **Projects** heading yet.
- [ ] **Save and come back.** Open a take, **Add a track** three times, move one, mute one, set a level, make a cut.
      **Save**, type "Jam", **Save**: "Saved in Jam." Swipe the app away from the recent apps, open it, tap "Jam": the
      same tracks, places, levels, mute and cut, and **▶** sounds as before.
- [ ] **Swiped away with changes.** Change a level, swipe the app away at once. Open it: "Not saved: Jam, 4 tracks".
      **Continue**: the change is there.
- [ ] **Ended by Android.** Change something, press Home, then in **Settings**, **Apps**, **MuffledDuck**,
      **Force stop**. Open the app: **Continue** gives the change back.
- [ ] **A long save.** Save 8 tracks of 2 minutes under a new name (**⋮**, **Save as…**) and note how long
      **Saving…** shows (it should be a few seconds at most). With tracks of 30 minutes if you have them: the screen
      stays on while it saves; press Home during the save, wait, come back: "Saved in …".
- [ ] A call, and a take in the **Record** tab while a project is open: the project is as it was after.
- [ ] After saving, delete one of the recordings in the **Record** tab: the project still opens and plays.
- [ ] **Turn the phone** while the name of a project is being typed, and while **Save this sound…** is open: what was
      typed and chosen stays.
- [ ] **TalkBack**, first screen of the **Edit** tab: each project says "Open project Jam, 4 tracks", its menu is
      spoken, so are **Continue** and **Discard**. In the window: **Save**, **⋮** ("More actions for the tracks"), and
      whether an item is disabled, with its reason.
- [ ] **The largest text size** (**Settings**, **Display**, **Font size and style**), upright and sideways: in the list,
      in the window with a long project name, and in each dialog, every text and button can be read and reached, by
      scrolling where needed. Put the size back.

### Checks by hand on the phone

Without projects, the phone app should be the same as before. In this order:

- [ ] Before updating, note your recordings and change a setting from its usual value.
- [ ] Install the new APK over the installed app, without uninstalling.
- [ ] The setting is still changed.
- [ ] All recordings are listed and play.
- [ ] **Piano:** several fingers and sliding work, the sound stops when the last finger lifts, the keyboard
      looks the same, and a screen reader describes it as before.
- [ ] The other tabs look and behave as before, upright and sideways.

---

## Developer programs

Everything in plan v1 that is not Android-specific runs on the PC: the C++ unit tests, the
`muffledduck-cli` tools (`pitch` on WAV files, live `tuner` in the terminal) and the desktop app
(`muffledduck-desktop`, with Tuner, Spectrum and Settings tabs). The PC uses the **same engine** as
the phone (`dsp/`, `profiles/`, `engine/`); only the microphone adapter differs (miniaudio here, Oboe
on Android).

Commands are given for **Windows** (`.bat` scripts, Visual Studio) first, then Linux.

- [1. Get the programs](#1-get-the-programs)
- [2. Unit tests](#2-unit-tests)
- [3. Pitch of WAV files (CLI)](#3-pitch-of-wav-files-cli)
- [4. Live tuner in the terminal (CLI)](#4-live-tuner-in-the-terminal-cli)
- [5. Desktop app: tuner and spectrum](#5-desktop-app-tuner-and-spectrum)
- [6. Your own recordings (golden files)](#6-your-own-recordings-golden-files)
- [7. Cross-checks with the phone](#7-cross-checks-with-the-phone)
- [8. Linux](#8-linux)
- [Troubleshooting](#troubleshooting)

---

## 1. Get the programs

### Option A: build them (recommended for development)

Needs **Visual Studio 2022** with *Desktop development with C++*, and **Git** on the PATH (Visual
Studio's installer includes it). The first build needs internet: CMake downloads Dear ImGui, ImPlot
and GLFW (pinned versions), then caches them in `build\windows`.

```bat
build.bat
```

It configures, builds (Release) and runs all unit tests. The programs end up in:

| Program | Path |
|---|---|
| CLI | `build\windows\apps\cli\Release\muffledduck-cli.exe` |
| Desktop app | `build\windows\apps\desktop\Release\muffledduck-desktop.exe` |

`run.bat <arguments>` runs the CLI, `run_desktop.bat <arguments>` starts the desktop app.

In Visual Studio (`generate_vs.bat` opens the solution), **F5** starts `muffledduck-desktop`.
To debug the CLI instead, right-click `muffledduck-cli` → *Set as Startup Project*; its F5 arguments
are `tuner --synth 110 --timbre guitar --seconds 10`.

### Option B: download them from CI (no compiler needed)

GitHub → **Actions** → the latest run of the branch → **Artifacts** → **muffledduck-windows** (zip
with both `.exe` files). They need the *Microsoft Visual C++ Redistributable* (already there if Visual
Studio is installed; otherwise get *vc_redist.x64.exe* from Microsoft).

---

## 2. Unit tests

`build.bat` runs them. Expected end of the output:

```
100% tests passed, 0 tests failed out of 152
The following tests did not run:
    GoldenRecordings.EachRecordingGivesTheNoteInItsName (Skipped)
```

The skipped test waits for your own recordings ([section 6](#6-your-own-recordings-golden-files)).
In Visual Studio: *Test → Test Explorer* lists every test (FFT against pocketfft, YIN accuracy,
ring buffer stress test, engine with synthetic signals, ...) and can debug one at a time.

What they cover, by plan step:

| Plan step | Tests (in `tests/`) |
|---|---|
| 0 Setup | `dsp/SignalGeneratorTest`, `io/WavFileTest` |
| 1 Pitch on WAV | `dsp/YinPitchDetectorTest` (A4 ±1 cent, +7 cents, octave errors, noise, silence, E2, C8, A0), `dsp/NoteMathTest`, `dsp/MedianFilterTest`, `dsp/PitchStabilizerTest`, `engine/OfflineAnalysisTest` |
| 2 Live tuner | `engine/SpscRingBufferTest` (wrap-around, overrun, underrun, two-thread stress), `engine/TripleBufferTest`, `engine/AnalysisEngineTest` (whole engine fed by synthetic signals, with and without threads) |
| 3 Spectrum | `dsp/FftTest` (vs pocketfft, inverse, Parseval), `dsp/WindowTest`, `dsp/SpectrumAnalyzerTest` |
| 4 Profiles | `profiles/InstrumentProfileTest` (written D5 = concert C4, A4 setting, windows cover the lowest note, guitar strings) |

---

## 3. Pitch of WAV files (CLI)

The CLI can generate instrument-like test tones, so you can try this without a recording.

```bat
run.bat --tone 82.41 --timbre guitar --seconds 2 guitar_E2.wav
run.bat pitch --instrument guitar guitar_E2.wav
```

Expected: `guitar_E2.wav: E2      82.41 Hz    +0 cents  (string 6 E2 +0 cents)  [98/100 frames voiced]`

| Try | Command | Expected |
|---|---|---|
| Tenor sax, written pitch | `run.bat --tone 233.08 --timbre sax --seconds 1 sax.wav` then `run.bat pitch --instrument tenor-sax sax.wav` | `A#3 233.09 Hz +0 cents (written C5 for tenor-sax)` |
| Detuned note | `run.bat --tone 446 --seconds 1 sharp.wav` then `run.bat pitch sharp.wav` | `A4 ... +23 cents` |
| Another A4 | `run.bat pitch --a4 442 sharp.wav` | `A4 ... +16 cents` |
| Frame by frame | `run.bat pitch --frames guitar_E2.wav` | one line per 20 ms: time, note, Hz, cents, confidence, level |

Any WAV file works (16-bit, 24-bit or float, mono or stereo, any sample rate), including your own
recordings. Phone recorders often save `.m4a`: convert with Audacity (*File → Export → WAV*).

---

## 4. Live tuner in the terminal (CLI)

```bat
run.bat tuner --list-devices
run.bat tuner
```

The line refreshes about 20 times a second:

```
A2    [--------------------|-----------^--------]  +31 c    112.00 Hz  string 5  +31 c
```

`|` is in tune, `^` is your pitch (−50 to +50 cents). **Ctrl+C** stops and prints how many samples
were dropped (should be 0).

| Try | Command |
|---|---|
| Microphone, guitar (default) | `run.bat tuner` |
| Another microphone | `run.bat tuner --device 2` (number from `--list-devices`) |
| Tenor sax (shows the written note, then `(concert ...)`) | `run.bat tuner --instrument tenor-sax` |
| Orchestra at 442 Hz | `run.bat tuner --a4 442` |
| No microphone: test tone | `run.bat tuner --synth 110 --timbre guitar` |
| A recording, looped at real-time speed | `run.bat tuner --wav guitar_E2.wav` |
| One line per reading (to copy into a bug report) | `run.bat tuner --lines --seconds 5` |

With a microphone, play or sing a sustained note, or whistle. A guitar string should settle within
about 0.1 s and stay steady; the note should not flicker between two names when you are between them
(hysteresis).

---

## 5. Desktop app: tuner and spectrum

```bat
run_desktop.bat
```

(or F5 in Visual Studio). The window has three tabs sharing one engine. The FFT only runs while the
**Spectrum** tab is open.

### Checklist

1. **Tuner tab, microphone.** Play a note: big note name (green within ±5 cents, amber within ±15,
   red beyond), cents and Hz, the needle, and on the right the pitch over the last 10 s.
   The status line shows the input, the instrument, A4, the sample rate and the input level.
2. **Settings → Input → Test tone.** Move *Frequency* and *Detune*: the note and needle follow;
   *Detune +20* reads +20 cents. Change *Timbre* (sine, guitar, sax, piano).
3. **Settings → Instrument.**
   - Guitar: the open string you are tuning and its offset (*string 5 (A2) +31 cents*), shown when
     the note is within a semitone of a string.
   - Tenor sax: the **written** note in big letters, *written pitch (concert ...)* below. Untick
     *Show written pitch* to see concert pitch.
4. **A4.** Test tone 440 Hz, A4 slider at 442: the tuner reads about −7.8 cents. *440* resets it.
5. **Spectrum tab.** The log-frequency spectrum with harmonics 1–8 marked from the detected
   fundamental, and the spectrogram scrolling below. Compare timbres: sine (one peak), guitar
   (falling harmonics), sax (2nd and 3rd louder than the fundamental), piano (upper partials slightly
   to the right of the markers: inharmonicity). Then your real instruments.
6. **Window size.** Make the window narrow: the Tuner tab stacks the reading above the history.
7. **WAV file input.** *Settings → Input → WAV file*, type a path, *Load*.
8. **Status.** *Settings → Status*: received samples grow, *dropped* stays 0.

Start options (also for shortcuts): `--synth HZ`, `--timbre sine|guitar|sax|piano`, `--wav FILE`,
`--instrument guitar|tenor-sax`, `--a4 HZ`, `--tab tuner|spectrum|settings`.

---

## 6. Your own recordings (golden files)

Plan step 1 is done when your own guitar and sax recordings give the right note.

1. Record 1–3 s of one sustained note per instrument (phone or PC), save as WAV.
2. Name it `<instrument>_<note>.wav` with the **concert** note: `guitar_E2.wav`, `tenor-sax_C4.wav`
   (that is the written D5 fingering). Details in `tests/golden/README.md`.
3. Check it: `run.bat pitch --instrument guitar tests\golden\guitar_E2.wav`.
4. Copy it into `tests\golden\` and run `build.bat`: the golden test now checks it on every build
   (also in CI once committed: WAV files in that folder are tracked by git).

---

## 7. Cross-checks with the phone

The PC and the phone use the same engine, so they should agree:

- Open the phone's **Piano** tool and hold A4 near the PC microphone: the PC tuner reads **A4,
  about 0 cents** (440 Hz).
- Play `guitar_E2.wav` (or any test tone the CLI made) on the PC speakers: the phone's **Tuner**
  reads the same note as `run.bat pitch` printed for that file.
- Phone in **Settings → Input → Test tone**: the phone analyses its built-in tone without the
  microphone, as the desktop app does with *Test tone*.

---

## 8. Linux

Requirements: CMake 3.22+, a C++20 compiler, Ninja, Git, and for the desktop app
`libglfw3-dev libgl-dev` (Ubuntu/Debian; GLFW is built from source if not installed).
For tests offline, `libgtest-dev` avoids a download.

```bash
cmake --preset dev && cmake --build --preset dev && ctest --preset dev
cli=./build/dev/apps/cli/muffledduck-cli
$cli --tone 82.41 --timbre guitar --seconds 2 guitar_E2.wav
$cli pitch --instrument guitar guitar_E2.wav
$cli tuner                     # microphone (ALSA/PulseAudio/PipeWire)
./build/dev/apps/desktop/muffledduck-desktop --synth 110 --timbre guitar
```

Without the GUI dependencies, configure with `-DMD_BUILD_DESKTOP_GUI=OFF`.

---

## Troubleshooting

| Problem | Fix |
|---|---|
| `could not open the microphone` (CLI) or *Input not running* (desktop) | Windows: *Settings → Privacy & security → Microphone*: turn on *Microphone access* and *Let desktop apps access your microphone*. Check the device with `run.bat tuner --list-devices` and pick it with `--device N`. |
| The tuner shows `--` while you play | Input too quiet (status line level below about −60 dB): move closer, or choose another device. |
| Wrong octave on a very low note | Choose the right instrument: *guitar* listens down to 60 Hz, *tenor sax* to 90 Hz. |
| First build fails while fetching ImGui/GLFW | It needs internet and Git once. Retry `build.bat`; or build without the GUI: `cmake -S . -B build\windows -A x64 -DMD_BUILD_DESKTOP_GUI=OFF`. |
| Desktop window does not open | It needs OpenGL 3.3 (any GPU from the last ten years; on a VM, enable 3D acceleration). |
| `dropped N samples` is not 0 | The PC was too busy for the analysis thread. Report it with the `--lines` output. |
