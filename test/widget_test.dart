import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:voicey/main.dart';
import 'package:voicey/platform.dart';
import 'package:voicey/settings.dart';

class FakePlatform implements VoicePlatform {
  final changes = StreamController<RowData>.broadcast();
  final calls = <String>[];
  final settings = <String, Object?>{
    'onboarded': true,
    'language': 'en-IN',
    'expressions': false,
    'emojiSet': 'Everyday',
    'theme': 'system',
    'emojiPalette': ['🙂', '👍', '✨'],
    'emojiSets': {
      'Custom': ['🙂'],
      'Everyday': ['🙂', '👍'],
      'Playful': ['✨'],
    },
  };
  bool mic = true;
  RowData? proposal;

  @override
  Stream<RowData> get events => changes.stream;

  @override
  Future<T?> call<T>(String method, [RowData? arguments]) async {
    calls.add(method);
    final Object? result = switch (method) {
      'settings' => Map.of(settings),
      'saveSettings' => Map.of(settings..addAll(arguments!)),
      'reminders' || 'calibrations' || 'media' => <Object?>[],
      'micPermission' => mic,
      'speechSupport' => 'On-device model installed',
      'imeStatus' => {'enabled': true, 'selected': true},
      'correct' => 'I will call tomorrow.',
      'proposeReminder' => proposal,
      'notifyEnabled' => true,
      _ => null,
    };
    return result as T?;
  }
}

Future<void> start(WidgetTester tester, FakePlatform platform) async {
  tester.view.physicalSize = const Size(390, 850);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  addTearDown(platform.changes.close);
  await tester.pumpWidget(VoiceyApp(platform: platform));
  await tester.pumpAndSettle();
}

Future<void> press(WidgetTester tester, String text) async {
  await tester.pumpAndSettle();
  final target = find.text(text);
  if (target.evaluate().isEmpty) {
    await tester.scrollUntilVisible(
      target,
      160,
      scrollable: find
          .descendant(
            of: find.byType(ListView).first,
            matching: find.byType(Scrollable),
          )
          .first,
    );
  }
  await tester.ensureVisible(target.last);
  await tester.tap(target.last);
  await tester.pumpAndSettle();
}

void main() {
  testWidgets(
    'keyboard appearance applies independent height, theme and haptic settings',
    (tester) async {
      final changes = <String, Object?>{};
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: KeyboardAppearancePanel(Preferences.from(const {}), (
              values,
            ) async {
              changes.addAll(values);
            }),
          ),
        ),
      );
      await press(tester, 'Standard');
      await press(tester, 'Compact');
      await press(tester, 'Match Android');
      await press(tester, 'Dark');
      await press(tester, 'Key haptics');
      expect(changes, {
        'keyboardHeight': 'compact',
        'keyboardTheme': 'dark',
        'haptics': false,
      });
    },
  );

  testWidgets('onboarding shows real keyboard activation controls and status', (
    tester,
  ) async {
    final platform = FakePlatform()..settings['onboarded'] = false;
    await start(tester, platform);
    expect(find.text('Set up your keyboard'), findsOneWidget);
    expect(find.text('Voicey is your active keyboard'), findsOneWidget);
    await press(tester, 'Open keyboard settings');
    expect(platform.calls, contains('imeSettings'));
    await press(tester, 'Switch keyboard');
    expect(platform.calls, contains('imePicker'));
  });

  testWidgets(
    'keyboard preferences keep typing and speech language independent',
    (tester) async {
      final platform = FakePlatform();
      await start(tester, platform);
      await press(tester, 'Settings');
      await press(tester, 'Keyboard, language & permissions');
      await press(tester, 'English QWERTY');
      await press(tester, 'Hindi Devanagari');
      await press(tester, 'Word suggestions');
      await press(tester, 'Autocorrect');
      expect(platform.settings['keyLayout'], 'hi-IN');
      expect(platform.settings['language'], 'en-IN');
      expect(platform.settings['wordSuggestions'], false);
      expect(platform.settings['autoCorrect'], true);
    },
  );

  testWidgets('custom emoji selection saves the chosen order', (tester) async {
    final platform = FakePlatform();
    await start(tester, platform);
    await press(tester, 'Settings');
    await tester.drag(find.byType(ListView).last, const Offset(0, -490));
    await tester.pumpAndSettle();
    await press(tester, 'Edit custom emoji set');
    final dialog = find.byType(AlertDialog);
    for (final choice in ['✨', '👍']) {
      await tester.tap(
        find.descendant(of: dialog, matching: find.text(choice)),
      );
      await tester.pumpAndSettle();
    }
    await press(tester, 'Save set');
    expect(platform.settings['customEmoji'], ['🙂', '✨', '👍']);
    expect(platform.settings['emojiSet'], 'Custom');
  });

  testWidgets('onboards, chooses a real language and skips calibration', (
    tester,
  ) async {
    final platform = FakePlatform()..settings['onboarded'] = false;
    await start(tester, platform);
    await press(tester, 'Get started');
    await press(tester, 'English (India)');
    await press(tester, 'Kannada');
    expect(platform.settings['language'], 'kn-IN');
    await press(tester, 'Continue');
    await press(tester, 'Skip');
    expect(find.text('Chat demo'), findsOneWidget);
    expect(platform.calls, isNot(contains('micPermission')));
  });

  testWidgets('permission denial leaves typing and the demo send usable', (
    tester,
  ) async {
    final platform = FakePlatform()..mic = false;
    await start(tester, platform);
    await tester.enterText(find.byType(TextField), 'ನಮಸ್ಕಾರ');
    await press(tester, 'Dictate');
    expect(find.textContaining('Microphone permission is off'), findsOneWidget);
    expect(platform.calls, isNot(contains('startSpeech')));
    await press(tester, 'Send in demo');
    expect(find.text('ನಮಸ್ಕಾರ'), findsOneWidget);
  });

  testWidgets(
    'real event payloads keep partial text and support undo and raw restore',
    (tester) async {
      final platform = FakePlatform();
      await start(tester, platform);
      await press(tester, 'Dictate');
      platform.changes.add({'type': 'listening'});
      platform.changes.add({'type': 'partial', 'text': 'i will call tomorrow'});
      platform.changes.add({
        'type': 'error',
        'message': 'I couldn’t hear that clearly. Try again or type instead.',
      });
      await tester.pumpAndSettle();
      expect(find.textContaining('I couldn’t hear'), findsOneWidget);
      await press(tester, 'Tidy');
      expect(find.text('I will call tomorrow.'), findsOneWidget);
      await press(tester, 'Undo');
      expect(find.text('i will call tomorrow'), findsOneWidget);
      await press(tester, 'Raw transcript');
      expect(find.text('i will call tomorrow'), findsOneWidget);
    },
  );

  testWidgets(
    'optional tone suggestion can be dismissed, accepted, changed, or undone',
    (tester) async {
      final platform = FakePlatform();
      await start(tester, platform);
      await press(tester, 'Dictate');
      platform.changes.add({
        'type': 'result',
        'text': 'Hello there',
        'tone': 'Energetic',
      });
      await tester.pumpAndSettle();
      expect(find.text('May sound energetic'), findsNothing);
      await press(tester, 'Settings');
      await press(tester, 'Experimental tone suggestions');
      await press(tester, 'Chat');
      await press(tester, 'Dictate');
      platform.changes.add({
        'type': 'result',
        'text': 'Good morning',
        'tone': 'Energetic',
      });
      await tester.pumpAndSettle();
      expect(find.text('May sound energetic'), findsOneWidget);
      await press(tester, 'Dismiss');
      expect(find.text('May sound energetic'), findsNothing);
      expect(find.textContaining('✨'), findsNothing);

      await press(tester, 'Clear draft');
      await press(tester, 'Dictate');
      platform.changes.add({
        'type': 'result',
        'text': 'See you soon',
        'tone': 'Energetic',
      });
      await tester.pumpAndSettle();
      await press(tester, 'Add emoji');
      final composer = tester.widget<TextField>(find.byType(TextField));
      expect(composer.controller!.text, 'See you soon ✨');
      await press(tester, 'Undo');
      expect(composer.controller!.text, 'See you soon');

      await press(tester, 'Clear draft');
      await press(tester, 'Dictate');
      platform.changes.add({
        'type': 'result',
        'text': 'Good to go',
        'tone': 'Energetic',
      });
      await tester.pumpAndSettle();
      await press(tester, 'Change');
      expect(composer.controller!.text, 'Good to go');
      await tester.pump(const Duration(seconds: 5));
      await tester.pumpAndSettle();
      await press(tester, '👍');
      expect(composer.controller!.text, 'Good to go👍');
    },
  );

  testWidgets('reminder proposal requires unknown time and explicit save', (
    tester,
  ) async {
    final platform = FakePlatform()
      ..proposal = {
        'task': 'Send the photos',
        'date': calendarDate(DateTime.now().add(const Duration(days: 1))),
        'time': null,
      };
    await start(tester, platform);
    await tester.enterText(
      find.byType(TextField),
      'I’ll send the photos tomorrow',
    );
    await press(tester, 'Find reminder');
    expect(find.text('Confirm reminder'), findsOneWidget);
    expect(platform.calls, isNot(contains('saveReminder')));
    await press(tester, 'Save reminder');
    expect(find.text('Choose a time.'), findsOneWidget);
    await press(tester, 'Choose time');
    final timePicker = find.byType(TimePickerDialog);
    expect(timePicker, findsOneWidget);
    await press(tester, 'OK');
    await press(tester, 'Save reminder');
    expect(
      platform.calls.where((name) => name == 'saveReminder'),
      hasLength(1),
    );
  });

  testWidgets(
    'leaving chat cancels the microphone and empty errors invent no draft',
    (tester) async {
      final platform = FakePlatform();
      await start(tester, platform);
      await press(tester, 'Dictate');
      platform.changes.add({
        'type': 'error',
        'message': 'I couldn’t hear that clearly.',
      });
      await tester.pumpAndSettle();
      expect(
        tester.widget<TextField>(find.byType(TextField)).controller!.text,
        isEmpty,
      );
      await press(tester, 'Dictate');
      await press(tester, 'Reminders');
      expect(platform.calls, contains('cancelSpeech'));
    },
  );
}
