# Privacy

| Data | Processing and storage |
| --- | --- |
| Dictation audio | Android’s on-device recognition service processes a short session after a tap. Voicey keeps no raw audio file. |
| Calibration audio | Voicey samples up to five seconds in memory and stores only the user label, duration, overall loudness and quiet-frame summary. |
| Transcripts, drafts, demo messages | Memory only. The app’s privacy screen clears its demo draft and messages. The IME draft ends when its keyboard session ends. |
| Keyboard word features | In ordinary editors, the current English word typed with Voicey and its last reversible correction live in memory. Before replacing text, Voicey checks that short word and its boundary against the focused cursor. An explicit arrow-key tap can briefly check nearby character boundaries to move the cursor or extend a selection in an ordinary editor. |
| Recent emoji | Up to 24 explicitly selected emoji are saved in app-private preferences. Clear them in the keyboard’s Recent category or in the companion privacy screen. Search text is kept in memory while the picker is open. |
| Settings and reminders | App-private Android preferences. Reminders store the confirmed task, local date/time, status and identifier. |
| Personal images | Copies of the selected files in app-private storage. Use the library or the privacy screen to remove them. |

Voicey uses the Android app sandbox and disables app backup. Reminder notifications use Android’s private lock-screen visibility. Voicey has no telemetry, accounts, external grammar provider, or built-in cloud transcription. The release manifest omits Internet permission. Flutter debug/profile manifests include Internet permission for development tooling. Android may use a network connection to download a language model when the user requests it.

When you tap Insert or Share, Android hands the selected text or image to the receiving app. That app applies its own storage and sending rules. Voicey requests microphone access for dictation and calibration, notification permission for reminder alerts, and boot-completed access to restore future alarms. It uses Android’s picker for user-selected images. Voicey has no Accessibility Service, clipboard history, keystroke log, or typing history. It does not inspect other app screens or conversations. Passwords, PINs, addresses, private editors, and other fields marked as restricted disable dictation, drafts, images, suggestions, correction, and editor text queries.

Use **Settings → Privacy & data deletion** to clear demo data, calibration summaries, reminders, or personal images. Use Android app settings to revoke permissions or clear the entire app’s storage.


## Round 2 browser demo

Microphone capture begins only after a tap and microphone permission. On Stop, the browser sends a short clip to the same Voicey instance that serves the page. Vosk processes it in memory. The service keeps no clip, transcript history, or request body logs. Cancel stops the capture or ignores a pending result. Typed drafts and demo chat messages live in the current tab. Confirmed browser reminders store the task and scheduled local time in site storage. Clear site data to delete them. Browser reminders show an in-page alert while Voicey is open. Android notifications use the separate native reminder implementation.
