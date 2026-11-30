# Architecture

The Flutter app and native input method share a single Android package (`com.voicey.voicey`). Flutter renders onboarding, chat, settings, calibration, the personal library, and reminder editing. The Kotlin input method is independently usable without starting a Flutter engine.

| Module | Responsibility |
| --- | --- |
| `lib/main.dart` | Navigation, settings state, platform events, and notification/IME routes |
| `lib/chat.dart` and `lib/platform.dart` | In-memory transcript and chat state, draft undo, and typed method-channel gateway |
| `lib/settings.dart` and `lib/reminders.dart` | Language and permissions, calibration, personal media, privacy, and reminder confirmation |
| `MainActivity.kt` | `voicey/platform` commands, `voicey/events` events, runtime permissions, Android settings, and file picker |
| `VoiceyIme.kt` and `KeyboardEditing.kt` | Layouts, editor policy, short-lived English suggestions, correction and undo, draft review, and input connection operations |
| `AndroidSpeech.kt` and `Calibration.kt` | On-device Android speech lifecycle and optional local acoustic summaries |
| `VoiceDomain.kt` | Supported language choices, correction provider, experimental delivery estimator, emoji presets, and commitment parsing |
| `VoiceStore.kt`, `MediaLibrary.kt` and `Reminders.kt` | App-private preferences, media and URI grants, reminder persistence, alarms, and notifications |

## Session boundaries

Speech sessions start on a deliberate tap. Each surface creates an Android `SpeechRecognizer` for the selected locale. Partial and final callbacks update the review draft. Cancel, hiding the IME, changing fields, or leaving the app surface tears down that recognizer. Stop asks the recognizer to end capture and waits briefly for its final callback. Errors keep the partial draft if any. The recognizer service owns the microphone during dictation.

The IME types through `InputConnection.commitText` and uses `setComposingText` for eligible English words. It finishes composition on punctuation, panel changes, blur, or dismissal. Restricted fields use direct keys. The emoji search uses the IME’s own keys and never changes the target editor’s focus. The native toolbar switches panels, starts dictation, hands off draft reminders, and opens companion settings. The Flutter bridge reads Android keyboard activation and writes haptic, theme, and height settings. `FieldPolicy` controls the keypad and enter behavior from Android editor flags, and disables enhanced features in restricted fields. `EditorWords` holds the word typed in the active session and one undo record. Before a replacement, Voicey verifies the short word and nearby boundary against the focused caret. On Android 14 and newer it uses `replaceText`. On Android 12 and 13 it uses a batched, checked selection and commit. The IME drops transient text when focus moves or the input view closes. Standard editing keys act on the focused editor or the separate in-memory draft. Rich content requires a matching MIME type and a temporary read grant from Voicey’s provider. The reviewed draft is discarded when its IME session ends. A reminder proposal explicitly handed off to the companion is held in process memory for at most 60 seconds.

Reminder parsing reads only the supplied draft. The confirmation sheet collects a task, date, and local time. Kotlin validates and persists the confirmed record with a UUID and schedules an inexact Android alarm. App startup and broadcasts for reboot, app replacement, and local clock or time-zone changes re-arm future alarms. The date and time stay as local wall time. The notification offers Done, Snooze, and Edit, and the list also offers Delete.

## Correction provider setup

`CorrectionProvider` in `VoiceDomain.kt` is the Kotlin extension point. To add an optional local model, implement the interface and select it in `Corrections.provider` for that build. Leave `LocalCorrection` as the fallback when the provider is unavailable. Keep output editable and preserve the raw transcript. The shipped interface is synchronous, so any provider with slow inference or network I/O also needs an asynchronous adapter on both callers. For a separately configured remote provider, add opt-in before text is sent, show the recipient and data scope, and keep credentials server-side. Voicey ships without a remote endpoint or credential requirement.


## Round 2 browser demo

Docker Compose runs `web/server.py` on port 3000 with Vosk and the bundled English model. The browser uses MediaRecorder to capture short clips, Web Audio to decode and resample them, and an HTTP call to the same-origin speech endpoint. A clip never reaches the server until the user stops or chooses an existing recording. The endpoint caps clip size and concurrent recognition, uses a separate recognizer per request, and keeps samples in memory. The web app is independent of Flutter and Kotlin. Its narrower English reminder parser requires review and explicit confirmation. Browser reminders persist in local site storage and are surfaced in the page.
