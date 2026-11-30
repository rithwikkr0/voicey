# Third-party notices

Voicey adds no third-party Flutter plugins, speech models, media packs, or paid service SDKs. `pubspec.lock` records SDK and test dependencies, including transitive Dart packages. The app’s **Settings → Open-source notices** page exposes Flutter’s embedded license registry. See the [Apache 2.0 license](licenses/Apache-2.0.txt) for the wrapper and Apache-licensed components.

| Component | Version | License and source |
| --- | --- | --- |
| Flutter SDK and engine | 3.41.7 | BSD-3-Clause framework and engine third-party notices. [Flutter framework license](https://github.com/flutter/flutter/blob/3.41.7/packages/flutter/LICENSE) · [Engine notices](https://docs.flutter.dev/resources/faq#which-software-licenses-apply-to-flutter-and-its-dependencies) |
| Flutter localizations and Intl | SDK and 0.20.2 | BSD-3-Clause. Formats Material dates and times on Android. [Flutter localization](https://docs.flutter.dev/ui/internationalization) · [Intl license](https://pub.dev/packages/intl/versions/0.20.2/license) |
| Dart SDK | 3.11.5 | BSD-3-Clause and SDK notices. [Dart repository](https://github.com/dart-lang/sdk/blob/main/LICENSE) |
| Flutter Test and Flutter Lints | SDK and 6.0.0 | BSD-3-Clause, development only. [Flutter Test license](https://github.com/flutter/flutter/blob/3.41.7/packages/flutter_test/LICENSE) · [Flutter Lints](https://pub.dev/packages/flutter_lints/license) |
| Kotlin | 2.2.20 | Apache-2.0. Kotlin JVM standard library runs on Android. [Kotlin license](https://github.com/JetBrains/kotlin/blob/master/license/LICENSE.txt) |
| Gradle and Android Gradle Plugin | 8.14.3 and 8.13.2 | Apache-2.0 build tooling. [Gradle license](https://github.com/gradle/gradle/blob/master/LICENSE) · [Android tools source](https://android.googlesource.com/platform/tools/base/) |
| Android embedding dependencies | Flutter embedding 59aa584fdf100e6c78c785d8a5b565d1de4b48ab | Apache-2.0 AndroidX (Core 1.13.1, Activity 1.8.1, Fragment 1.7.1 and Window 1.2.0), Kotlin coroutines 1.7.1, and ReLinker 1.4.5. [AndroidX](https://android.googlesource.com/platform/frameworks/support/) · [Kotlin coroutines](https://github.com/Kotlin/kotlinx.coroutines/blob/master/LICENSE.txt) · [ReLinker](https://github.com/KeepSafe/ReLinker) |
| Material Icons | Flutter SDK asset | Apache-2.0. [Material Icons license](https://github.com/google/material-design-icons/blob/master/LICENSE) |
| Android speech, system fonts, and emoji | Device-dependent | Voicey calls Android APIs and renders Unicode through the platform. Provider models are supplied by the device’s recognition service. [Android on-device speech API](https://developer.android.com/reference/android/speech/SpeechRecognizer#createOnDeviceSpeechRecognizer(android.content.Context)) |

To inspect the full Android dependency graph, run `android\gradlew.bat -p android :app:dependencies --configuration debugRuntimeClasspath`.

The English suggestion vocabulary and explicit typing corrections are authored in this repository. The English and Devanagari layouts use Unicode characters and Android fonts. The keyboard upgrade adds no dictionary download, dependency, or model.

The emoji picker uses system-rendered Unicode symbols with an app-authored name and alias list. There are no bundled sticker or GIF assets.

| QA-only tool | Version or revision | License |
| --- | --- | --- |
| Google ARTEMIS | `351ca8422f7b5b54e80a9c1ce03a222e02415b6b` | Apache-2.0. [Source](https://github.com/google/artemis) |
| Maestro CLI | 2.13.0 | Apache-2.0. [License](https://github.com/mobile-dev-inc/Maestro/blob/main/LICENSE) |

### Speech options reviewed

- **Android on-device recognizer.** Voicey ships no recognizer binary or language weights. Usage requires Android 12+ and a local provider with installed models. The provider controls device support, storage and download size. [Recognition support and model status](https://developer.android.com/reference/android/speech/RecognitionSupport)
- **Vosk.** Apache-2.0 runtime source and Android support. Its catalog lists some separate small models, including Hindi at 42 MB and Telugu at 58 MB, with very different reported error rates. The catalog estimates about 300 MB of runtime memory for a typical small model. It did not establish coverage of all requested languages or reliable Hinglish. [Vosk repository](https://github.com/alphacep/vosk-api) · [Vosk models](https://alphacephei.com/vosk/models)
- **Sherpa-ONNX with Whisper.** Apache-2.0 runtime with Android builds and separately licensed model weights. The multilingual Whisper weights are MIT-licensed upstream. The reviewed int8 encoder and decoder together are about 103 MB before tokens. They add model storage and native inference cost, and this project has no target-device accuracy or latency validation for them. No model was downloaded or added. [Sherpa-ONNX repository](https://github.com/k2-fsa/sherpa-onnx) · [Android support](https://k2-fsa.github.io/sherpa/onnx/android/apk.html) · [Model file sizes](https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny/tree/main) · [Whisper model license](https://github.com/openai/whisper/blob/main/LICENSE)


## Round 2 Docker browser demo

- **Vosk Python SDK 0.3.45 and `vosk-model-small-en-us-0.15`** are Apache-2.0. The SDK's 0.3.45 release dates from 2022. The Compose build downloads the approximately 40 MB model from Alpha Cephei, verifies its pinned SHA-256, and includes Apache-2.0 license text. This is an English model with no validated Indian English, Hindi, or mixed-language accuracy claim for Voicey. It runs on the container CPU and needs no API key. The native Android application still uses the system recognizer. [SDK release](https://pypi.org/project/vosk/0.3.45/) · [Runtime licence](https://github.com/alphacep/vosk-api/blob/master/COPYING) · [Model catalogue](https://alphacephei.com/vosk/models)
- **Python 3.11 and Debian Bookworm** come from Docker’s official `python:3.11-slim-bookworm` image. Python is distributed under the PSF license. The Debian base includes package-specific notices. [Docker image](https://hub.docker.com/_/python) · [Python license](https://docs.python.org/3/license.html)
