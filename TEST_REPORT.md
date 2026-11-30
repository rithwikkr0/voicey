# Voicey 1.2.0 test report

## Environment

Windows with Flutter 3.41.7, Dart 3.11.5, JDK 21, Gradle 8.14.3, Android Gradle Plugin 8.13.2, and Kotlin 2.2.20. The project compiles for Android API 36 and installs from API 26. Testing targets the read-only Android 36 x86-64 emulator `emulator-5554`. Its default portrait viewport is 320 × 640. Early checks also exercised 640 × 320 landscape and a 280 × 520 portrait override.

## Automated checks

- Flutter formatting and analysis passed. [Formatting output](build/qa-evidence/flutter-format.txt) · [Analysis output](build/qa-evidence/flutter-analysis.txt)
- All 13 Flutter tests passed. They cover setup, activation status, preferences, custom emoji ordering, permission denial, partial and failed recognition events, accepting, changing, dismissing and undoing a supplied tone suggestion, reminder confirmation, and capture cancellation when leaving the demo. [Flutter test output](build/qa-evidence/flutter-tests.txt)
- Native Android instrumentation builds compiled the separate external editor fixture. PowerShell and Android logs and screenshots are under `build/qa-evidence`. [Instrumentation build](build/qa-evidence/android-instrumentation-build.txt)

## Debug artifact

The debug build and Android instrumentation build passed. Android’s signature tool verified APK Signature Scheme v2 using the existing debug configuration. The universal APK is `build/app/outputs/flutter-apk/app-debug.apk`, 162,411,184 bytes, with SHA-256 `68f401bae9206fdef43e8efb68e085ba068f493de1313438175be0d35f77ab00`. The APK targets API 36 and includes arm64-v8a, armeabi-v7a and x86_64. [APK build](build/qa-evidence/android-build-final.txt) · [Signature verification](build/qa-evidence/apk-signature.txt)

## ARTEMIS

Google ARTEMIS was installed separately using the official Windows launcher’s dependency workflow, `uv sync --locked`, at revision `351ca8422f7b5b54e80a9c1ce03a222e02415b6b`. Its Doctor confirmed ADB access to the emulator and flagged the absent multimodal credential. The standalone Pro command targeted only `emulator-5554` with `--verification-level checkpoints`. The planner stopped before executing actions because it requires a configured Google model credential. No enabled ARTEMIS helper was installed on a phone. [Official workflow](https://github.com/google/artemis)

Read the [checkpoint plan](qa/artemis-journey.md) and the captured [preflight](build/qa-evidence/artemis/doctor.txt) and [Pro attempt](build/qa-evidence/artemis/pro-attempt.txt). There are no ARTEMIS action traces after the authentication gate.

## Maestro fallback

Maestro 2.13.0 is the Windows fallback. The external-editor flow passed in portrait and landscape and verified Voicey’s toolbar and keyboard dismissal. Its screenshots and action trace are under `build/qa-evidence/maestro/editor-final`. [Editor result](build/qa-evidence/maestro/editor-final.xml) · [Flow source](qa/maestro/editor.yaml)

The fresh-launch companion run reached the chat demo after denying microphone access, granting notifications and skipping calibration. It then stopped at a selector that matched the visible Settings label but missed Android’s combined tab accessibility label. The hierarchy, screenshot and action trace are under `build/qa-evidence/maestro/companion-complete`. [Companion run](build/qa-evidence/maestro/companion-complete.txt) · [Permission state](build/qa-evidence/maestro/companion-permissions.txt)

The continuation used the Android accessibility label and passed keyboard preferences, landscape rotation and relaunch to the chat demo. The updated companion flow calls this continuation. The complete journey was observed across both runs. The combined YAML remains unverified as a single invocation. [Continuation result](build/qa-evidence/maestro/companion-settings.xml) · [Continuation flow](qa/maestro/companion-settings.yaml)

## Native emulator results

All 16 native checks passed on the installed final APK, including eight scenarios that drove the actual system IME in the separate editor. [Instrumentation output](build/qa-evidence/native-final.txt)

- Typing, inline composing text, suggestion selection, opt-in correction and undo, cursor movement, selection replacement, punctuation and symbol pages, newlines, and keeping Send with the receiving app.
- Repeat Delete with release behavior, caps lock by holding Shift, direct Hindi typing with vowel signs, and switching layouts.
- Emoji search, actual emoji insertion into the external editor, recents and clearing them.
- Restricted-field controls for password, PIN, and a private editor.
- An IME reminder opened the editable confirmation without saving. A separate native test delivered an actual notification, exercised Snooze and Done, and deleted the test reminder.
- Local preference persistence, limited grammar rules, language validation, and the experimental tone confidence gate.

In this run, Android offered an English (India) model download, did not report Hindi availability, and returned no exact Kannada, Telugu, or Tamil models. An earlier run offered both English (India) and Hindi. Model support varies by device.

## Additional emulator checks

- Android displayed the system microphone permission dialog when the Voicey mic was tapped in the external editor. After granting permission and tapping Mic again, the IME explained that the selected speech language was unavailable and left the editor empty. Android reported a completed 594 ms microphone access with no active session in the app-ops snapshot. [Permission dialog](build/qa-evidence/keyboard-mic-permission.png) · [Recognition failure](build/qa-evidence/keyboard-dictation-unavailable.png) · [Microphone access](build/qa-evidence/mic-appops.txt)
- Android’s On-screen keyboard settings disabled and re-enabled Voicey after the two platform confirmation dialogs. [Enabled keyboard](build/qa-evidence/keyboard-android-enabled.png) · [ADB verification](build/qa-evidence/keyboard-activation.txt)
- Voicey’s Switch button opened the Android picker. Selecting English (US) changed the active keyboard to Gboard. Selecting Voicey again via ADB restored the test configuration. [Picker](build/qa-evidence/keyboard-android-picker.png) · [Selected IMEs](build/qa-evidence/keyboard-switch.txt)
- The final version rendered in [light](build/qa-evidence/keyboard-final-light.png) and [dark](build/qa-evidence/keyboard-final-dark.png) system themes in the external editor.
- Successful live speech, actual Stop and Cancel during live recognition, real accented or mixed-language speech, and live tone accuracy remain unverified. The emulator had no working on-device recognition model for the selected locale. Widget tests covered partial results, errors and cancellation with supplied events. Rich media reception across third-party apps also remains unverified.

## Captured diagnosis

- The first Android instrumentation run encountered a guest System UI “isn’t responding” dialog that prevented editor focus. [Screenshot](build/qa-evidence/editor-initial.png)
- The editor and Voicey recovered after dismissing the dialog. [Screenshot](build/qa-evidence/editor-recovered.png)
- The revised keyboard was visible in both [landscape](build/qa-evidence/keyboard-landscape.png) and a [280 × 520 viewport](build/qa-evidence/keyboard-small.png). The narrow-screen screenshot prompted a shorter selection label and more room for the gesture indicator.
- The editor displayed Android composing text and Voicey’s proposed spelling change before replacement. [Screenshot](build/qa-evidence/keyboard-correction-preview.png)
- The next run isolated an undo problem when Android delivered an unchanged-caret composing event and a timing-sensitive caps-lock test. The keyboard now preserves undo across that event and supports holding Shift for caps lock, alongside the existing double tap.
- Google Messages initially returned to the probe after a direct compose intent. Opening the synthetic conversation from the Messages list worked. Voicey typed `qa` into its compose field and then cleared it using Delete. No messages were sent. The emulator had no installed handler for Android’s note-creation intent. [Typed draft](build/qa-evidence/messages-typed.png) · [Cleared draft](build/qa-evidence/messages-draft-cleared.png) · [Notes resolution](build/qa-evidence/notes-handler.txt)

## Reproduce the checks

```powershell
flutter pub get
dart format --output=none --set-exit-if-changed lib test
flutter analyze --no-pub
flutter test --no-pub --concurrency=1 --reporter expanded
flutter build apk --debug --no-pub
android\gradlew.bat -p android :app:assembleDebugAndroidTest
adb -s emulator-5554 install -r build/app/outputs/flutter-apk/app-debug.apk
adb -s emulator-5554 install -r -t build/app/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s emulator-5554 shell ime enable com.voicey.voicey/.VoiceyIme
adb -s emulator-5554 shell ime set com.voicey.voicey/.VoiceyIme
adb -s emulator-5554 shell settings put secure show_ime_with_hard_keyboard 1
adb -s emulator-5554 shell pm grant com.voicey.voicey android.permission.POST_NOTIFICATIONS
adb -s emulator-5554 shell am instrument -w -e keyboard true com.voicey.voicey.test/com.voicey.voicey.VoiceyChecks
adb -s emulator-5554 shell am start -W -f 0x10008000 -n com.voicey.voicey.test/com.voicey.voicey.EditorProbeActivity
maestro test --device emulator-5554 qa/maestro/editor.yaml
maestro test --device emulator-5554 qa/maestro/companion.yaml
```

Run the emulator commands only on a test AVD. The companion flow clears Voicey’s data to reproduce first launch. If a hardware keyboard hides the IME, enable Android’s on-screen keyboard setting for connected physical keyboards. Native instrumentation and Maestro use Android testing APIs. Voicey has no Accessibility Service.
