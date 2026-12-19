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

The version is shown under the title in the app (e.g. *Version 0.1.12*). It matches the release name on
GitHub.

> If installing says **"App not installed"** or **"conflicts with an existing package"**, the new build
> was signed with a different key. Uninstall MuffledDuck first, then install again. This happens on
> every update until the [signing key](#one-time-create-the-signing-key) is set up.

To test a build from a branch before it is merged: open the workflow run on GitHub (**Actions** tab →
the run), scroll to **Artifacts**, download **muffledduck-apk** (a zip), unzip it on the phone with
**My Files**, and tap the APK.

---

## 4. Test the app

The current app is a pipeline check: it plays a tone through the Gain plugin, from a button or
a one-octave piano keyboard (C4 to B4, with the black keys C♯/D♭, D♯/E♭, F♯/G♭, G♯/A♭, A♯/B♭).

1. Turn the media volume down a little first.
2. Tap **Hold test tone**: you should hear a steady tone (440 Hz). Tap **Stop** to end it.
3. Move **Gain**: the volume changes smoothly, without clicks. At -60 dB it is silent.
4. Move **Tone**: the pitch changes.
5. Press a piano key: the note plays as long as you hold it and stops when you lift your finger,
   without clicks. The label shows the note and its exact pitch (**A4: 440.00 Hz**, C♯4 / D♭4: 277.18 Hz ...).
6. Slide a finger across the keys: the pitch follows. With two fingers, the last key pressed plays;
   lifting it goes back to the other one.
7. Turn the phone sideways (auto-rotate on): only the piano is shown, full screen, with bigger keys.
   Turn it back: the buttons and sliders return where you left them.
8. Plug/unplug headphones or connect Bluetooth while it plays: sound should continue on the new output.
9. Leave the app (home button): the sound stops.

If something sounds wrong, note what you did and the version number, and tell Claude.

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
