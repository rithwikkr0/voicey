# Voicey

Voicey is an Android system keyboard with a Flutter companion app. The keyboard types into the focused editor, previews English word corrections, and includes private draft review and reminder detection. The companion handles setup, language and privacy preferences, expression sets, reminders, and the chat demo.

## Build for Bharat Round 2 browser demo

```sh
docker compose up --build
```

Open **http://localhost:3000** in a current Chromium browser. The container listens on `0.0.0.0:3000` and Compose publishes port 3000 on host loopback. No `.env`, account, cloud endpoint, or API key is required. The first build needs internet access to obtain the base image, Python packages, and the approximately 40 MB Vosk English model. Then recognition runs inside the container.

When the backend label shows **Vosk · English · local server**, select **Start microphone** and allow the browser prompt. Speak an English test message such as “I’m excited. I’ll send the photos tomorrow,” select **Stop and transcribe**, and edit the draft. Select **Find reminder**, choose a time and explicitly confirm. Select **Send in demo** to add your reviewed message to the local chat. If a browser cannot access a microphone, choose a short audio file or type. You can also try the Android companion below on a phone with an installed on-device speech model. The browser version covers English voice drafts and in-page reminders. Tone estimates and Android notifications are native features.

The browser transmits the clip only to the running Voicey instance. Microphone capture requires a secure browser context such as localhost or HTTPS. Review [privacy](PRIVACY.md) and [dependency notices](THIRD_PARTY_NOTICES.md) for data and model details. Stop the service with `docker compose down`.

Run the real-browser regression while Compose is up using `node qa/round2-web.cjs /path/to/spoken-test.wav` with Playwright available and a short WAV containing “I will send the photos tomorrow.” That test routes the fixture through Chromium’s microphone capture and Vosk. Test recordings are kept outside Git.

## Prerequisites

- Flutter 3.41.7 with Dart 3.11.5, JDK 21, Android SDK Platform 36, and Android platform tools. The Gradle wrapper pins 8.14.3. Flutter selects the Android NDK version.
- Android 8.0 (API 26) or newer for direct typing, the app, and reminders. English word suggestions and autocorrect need Android 12 (API 31) and an editor that supports safe verified replacement.
- Dictation needs Android 12 or newer, an on-device speech service, and an installed model for the selected speech language. Checking and downloading models in Voicey needs Android 13 (API 33).
- On Windows, set `JAVA_HOME` to JDK 21 and add `flutter` and `adb` to `PATH`.

## Run and build

Run these commands at the project root.

```powershell
flutter doctor -v
flutter pub get
flutter devices
flutter run
flutter build apk --debug
```

The APK is at `build/app/outputs/flutter-apk/app-debug.apk`. With one Android device or emulator connected, install it using `adb install -r build/app/outputs/flutter-apk/app-debug.apk`. The Android debug configuration signs the debug APK. Release signing is unconfigured.

## Activate and use Voicey

1. Open the companion app and complete onboarding. Calibration is optional.
2. Go to **Settings → Set up Voicey keyboard → Open keyboard settings** and enable **Voicey keyboard**. Open a text field and select it from Android’s keyboard picker.
3. Use **EN** or **अ** to change the typing layout. The English QWERTY layout has shift, double-tap or hold Shift for caps lock, punctuation, and two symbol pages. The Hindi layout types Devanagari directly. Use the bottom-row **अ** key for vowels and marks or **क** for consonants. Use the arrow keys to move the cursor and **Sel** to extend a selection where the editor supports it. **Switch** opens the Android picker. Hold **Delete** for repeat deletion. The gear opens Voicey settings.
4. Set your default layout and English word features under **Settings → Keyboard, language & permissions**. Tap a suggestion to use it. Autocorrect is opt-in. The toolbar shows a proposed correction before the keyboard applies it. Immediately after a correction, **Undo correction** or Delete restores your original spelling. Passwords, PINs, and other restricted editors use direct keys.
5. Tap **Mic** to dictate. The keyboard asks for microphone permission when needed. After the first grant, return to the editor and tap **Mic** again. Review the transcript with **Tidy**, **Undo**, or **Raw** before **Insert**. **Draft** also lets you review text typed inside Voicey before inserting it. Use the target app’s send control.
6. Open the emoji picker to browse categories, search English names, or use and clear **Recent**. Choose an emoji preset or edit the **Custom** set in **Settings → Personalize**. Import your own sticker, GIF, or avatar in **Personal library**. The keyboard’s image button inserts into compatible editors and offers Android Share if the field declines the image.
7. Tap **Reminder** in a reviewed draft to check for a commitment. Confirm the editable task, date, and time in the companion before a local alert is scheduled. Android may require notification permission.

Under **Settings → Keyboard, language & permissions → Keyboard appearance**, set the key height, choose a keyboard theme, or disable haptics. The companion appearance is configurable separately. Android’s animation and touch-feedback preferences still apply.

## Languages and troubleshooting

| Capability | Supported |
| --- | --- |
| Direct typing | English QWERTY and Hindi Devanagari |
| Local word suggestions and autocorrect | English with a small built-in vocabulary and explicit typo pairs |
| On-device dictation | English (India), Hindi, Kannada, Telugu, and Tamil where Android provides an installed model |
| Transliteration, automatic speech switching, and Kannada, Telugu or Tamil key layouts | Unavailable |

- **Dictation unavailable or unclear.** In **Settings → Keyboard, language & permissions → Dictation**, select a speech language and tap **Check model**. If Android offers a download, tap **Download model** and check again later. Review any partial transcript or type instead. Use Android app settings to restore microphone permission after a denial.
- **The keyboard stays hidden.** On the emulator, turn on Android’s on-screen keyboard setting for connected hardware keyboards. Confirm Voicey is the selected IME.
- **A spelling correction was unavailable.** Confirm the English layout and check the word settings. Some editor types and older Android versions use direct typing. Text remains editable in the target app.
- **No reminder alert.** Check Voicey’s notification permission and its Reminders channel. Battery-saving modes may defer alerts.
- **Gradle cannot start.** Check the JDK in `flutter doctor -v`. If a required SDK reports an unaccepted license, run `flutter doctor --android-licenses`.

See [architecture](ARCHITECTURE.md), [privacy](PRIVACY.md), [dependencies and notices](THIRD_PARTY_NOTICES.md), [limitations](LIMITATIONS.md), and the [test report](TEST_REPORT.md).

