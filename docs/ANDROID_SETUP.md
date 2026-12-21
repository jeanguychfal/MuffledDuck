# Android setup guide

How to get MuffledDuck builds onto your phone (tested target: **Samsung Galaxy A17**), and how to keep
them updated. Builds are produced automatically by GitHub Actions. You never need Android Studio just to
test.

- [1. Prepare the phone (once)](#1-prepare-the-phone-once)
- [2. Install a build](#2-install-a-build)
- [3. Update to a newer build](#3-update-to-a-newer-build)
- [4. Test the app](#4-test-the-app)
- [One-time: create the signing key](#one-time-create-the-signing-key)
- [Optional: USB debugging and logs](#optional-usb-debugging-and-logs)
- [Troubleshooting](#troubleshooting)

---

## 1. Prepare the phone (once)

### 1.1 Sign in to GitHub on the phone

The repository is **private**, so the download links only work when you are signed in.
Open **Chrome** (or Samsung Internet) on the phone, go to <https://github.com> and sign in.
Tip: bookmark <https://github.com/jeanguychfal/muffledduck/releases/latest>, or add it to the home
screen (browser menu → *Add to Home screen*).

### 1.2 Turn off Auto Blocker (Samsung only)

Samsung's **Auto Blocker** refuses every app that doesn't come from an app store.

1. **Settings** → **Security and privacy** → **Auto Blocker**
2. Turn it **off**. You can turn it back on after installing, but it must be off for each update.

### 1.3 Allow your browser to install apps

Android asks for this the first time you open an APK. You can also set it in advance:

1. **Settings** → **Apps** → **⋮** (top right) → **Special access** → **Install unknown apps**
2. Pick the browser you will download with (**Chrome** or **Samsung Internet**, and **My Files**
   if you open APKs from the Downloads folder).
3. Turn on **Allow from this source**.

---

## 2. Install a build

1. On the phone, open <https://github.com/jeanguychfal/muffledduck/releases/latest>.
2. Under **Assets**, tap **`MuffledDuck-0.1.N.apk`**.
3. When the download finishes, tap **Open** in the notification or browser bar.
4. Tap **Install**.
5. **Google Play Protect** may say it doesn't recognize the developer. Tap **More details** →
   **Install anyway**. This is expected for apps that are not on the Play Store.
6. Open **MuffledDuck** from the app drawer.

---

## 3. Update to a newer build

Every merge into `main` creates a new release with a higher version number. To update, repeat
[section 2](#2-install-a-build) with the newest APK: Android keeps the app and replaces it.

The version is shown in the app under *Settings → About* (e.g. *Version 0.1.12*). It matches the release name on
GitHub.

> If installing says **"App not installed"** or **"conflicts with an existing package"**, the new build
> was signed with a different key. Uninstall MuffledDuck first, then install again. This happens on
> every update until the [signing key](#one-time-create-the-signing-key) is set up.

To test a build from a branch before it is merged: open the workflow run on GitHub (**Actions** tab →
the run), scroll to **Artifacts**, download **muffledduck-apk** (a zip), unzip it on the phone with
**My Files**, and tap the APK.

---

## 4. Test the app

The app is a toolbox with four tools: **Tuner**, **Spectrum**, **Piano** and **Settings**. In portrait
they are in a bar at the bottom; turn the phone sideways and they move to a rail on the left.

The first time, Android asks for the **microphone**: tap *While using the app*. If you refused, a red
banner offers *Allow* (it opens the app's system settings if Android no longer asks).

Checklist (note the version from *Settings → About* if something is wrong):

1. **Tuner, guitar.** Play the low E string: **E2**, the needle, *String 6 (E2) ±N cents*. Tune it:
   the note turns green within ±5 cents. Do the other strings (A2 D3 G3 B3 E4).
2. **Tuner, tenor sax.** Tap *Tenor sax (B♭)*. Play a written D5 (low D with the octave key): the
   app shows **D5** (written) and *Written pitch · concert C4*. Turn off *Written pitch* to see C4.
3. **A4.** Tap **+** until *A4 = 442.0 Hz*: a note in tune at 440 now reads about −8 cents.
4. **Pitch over time.** Hold a note with vibrato: the strip under the needle draws it.
5. **Spectrum.** Open *Spectrum* while playing: the spectrum with harmonics 1–8 marked, the
   spectrogram scrolling, and the tuner reading at the top left. Guitar and sax look different.
6. **Rotate while playing** (auto-rotate on): Tuner and Spectrum go full screen with the rail; the
   instrument and A4 controls move behind the **⚙** button (a sheet). The reading must not stop or
   jump when you turn the phone, and the tab you were on stays selected.
7. **Switch tabs while playing** (Tuner ↔ Spectrum): no gap in the reading.
8. **Background.** Press home, wait, come back: the reading resumes within a moment. (Android shows
   the microphone indicator only while the Tuner or Spectrum is open.)
9. **Microphone permission denied.** Uninstall/reinstall or revoke the permission in Android
   settings, refuse it: the red banner appears; *Allow* fixes it.
10. **Settings.** Choose *Test tone*: the tuner analyses a built-in tone without the microphone
    (move the slider: the note follows). Switch back to *Microphone*. Theme: System/Light/Dark.
    *About* shows the input's sample rate, dropped samples (should stay 0) and input starts.
    *Tuner response → Smoothing* (default 20 readings = 400 ms, range 5 to 50): higher makes the needle and the
    pitch line steadier but slower to follow a drift; a new note still shows at once.
    *Readings* (default 50 per second): higher gives a quicker, smoother line for more battery.
11. **Piano tool.** Your reference keyboard (C4–B4). Full screen in landscape.
12. Plug in a headset with a microphone while the tuner runs: it continues on the new microphone.

Cross-check with the PC (same engine): see [TESTING_ON_PC.md, section 7](TESTING_ON_PC.md#7-cross-checks-with-the-phone).

If something sounds or reads wrong, note what you did and the version number, and tell Claude.
`adb logcat -s MuffledDuck` (see below) shows the microphone's sample rate and any audio error.

---

## One-time: create the signing key

Android only installs an update over an existing app if both are signed with the **same key**. CI reads
that key from four repository secrets. Until they exist, every build uses a temporary key (and you must
uninstall before each update).

Claude could not create these secrets from its cloud session (GitHub blocks that part of the API there),
so do this once on your PC.

### A. Generate the key

You need `keytool`, which comes with any Java JDK and with Android Studio
(Windows: `C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe`).

```bash
keytool -genkeypair -keystore muffledduck-release.jks -storetype PKCS12 -alias muffledduck -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=MuffledDuck"
```

It asks for a password twice. Choose a strong one and keep it in your password manager.

**Back up `muffledduck-release.jks` and the password somewhere safe** (password manager, encrypted
drive). If you lose them, you can still make a new key, but the phone will need one uninstall. **Never
commit the `.jks` file** (`.gitignore` already blocks it).

### B. Convert it to text

Windows (PowerShell), copies the result to the clipboard:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("muffledduck-release.jks")) | Set-Clipboard
```

Linux:

```bash
base64 -w0 muffledduck-release.jks
```

macOS:

```bash
base64 -i muffledduck-release.jks | pbcopy
```

### C. Add the four secrets on GitHub

Repository → **Settings** → **Secrets and variables** → **Actions** → **New repository secret**:

| Name | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | the text from step B |
| `ANDROID_KEYSTORE_PASSWORD` | the password from step A |
| `ANDROID_KEY_PASSWORD` | the same password |
| `ANDROID_KEY_ALIAS` | `muffledduck` |

With the GitHub CLI instead (run in the folder with the key):

```bash
base64 -w0 muffledduck-release.jks | gh secret set ANDROID_KEYSTORE_BASE64 -R jeanguychfal/muffledduck
```

```bash
gh secret set ANDROID_KEYSTORE_PASSWORD -R jeanguychfal/muffledduck
```

```bash
gh secret set ANDROID_KEY_PASSWORD -R jeanguychfal/muffledduck
```

```bash
gh secret set ANDROID_KEY_ALIAS -R jeanguychfal/muffledduck --body muffledduck
```

The next build is signed with this key. Uninstall any earlier MuffledDuck from the phone once, install
the new build, and from then on updates install directly over it. The **Android APK** job's log no
longer shows the warning *"No signing key secret"*.

---

## Optional: USB debugging and logs

Only needed to read the app's logs or install from a computer.

1. **Settings** → **About phone** → **Software information** → tap **Build number** 7 times.
2. **Settings** → **Developer options** → turn on **USB debugging**.
3. Install the Android platform tools on your PC
   (<https://developer.android.com/tools/releases/platform-tools>), connect the phone by USB and accept
   the prompt on the phone.

Install a downloaded APK:

```bash
adb install -r MuffledDuck-0.1.N.apk
```

Show the audio engine's log (sample rate, buffer size, errors):

```bash
adb logcat -s MuffledDuck
```

---

## Troubleshooting

| Symptom | Fix |
|---|---|
| The APK link gives 404 | Sign in to GitHub in that browser (private repository). |
| "Blocked by Auto Blocker" | Turn Auto Blocker off (section 1.2). |
| "For your security, your phone is not allowed to install unknown apps from this source" | Tap **Settings** in the dialog and allow the browser (section 1.3). |
| "App not installed" / "conflicts with an existing package" | Different signing key: uninstall MuffledDuck, then install. Set up the signing key to stop this. |
| "Unsafe app blocked" by Play Protect | **More details** → **Install anyway**. |
| No sound | Check media volume (not ringtone volume), Gain above -60 dB, and Bluetooth output. Run `adb logcat -s MuffledDuck`. |
| Toast "Could not open the audio output" | Another app may hold the audio device. Close it and try again, then send the logcat output to Claude. |
