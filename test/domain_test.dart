import 'package:flutter_test/flutter_test.dart';
import 'package:voicey/platform.dart';

void main() {
  test('validates language preferences and keeps privacy defaults', () {
    final defaults = Preferences.from({'language': 'auto', 'theme': 'unknown'});
    expect(defaults.language, 'en-IN');
    expect(defaults.theme, 'system');
    expect(defaults.expressions, false);
    for (final language in languages.keys) {
      expect(Preferences.from({'language': language}).language, language);
    }
  });

  test('undo keeps the raw multilingual transcript', () {
    final draft = DraftHistory()..edit('Hi');
    draft.rememberTranscript('Hi नमस्ते தமிழ்', 'नमस्ते தமிழ்');
    draft.edit('Hi, नमस्ते தமிழ்');
    expect(draft.undo(), 'Hi नमस्ते தமிழ்');
    expect(draft.raw, 'नमस्ते தமிழ்');
    expect(draft.undo(), 'Hi');
    draft.clear();
    expect(draft.raw, isNull);
  });

  test('requires a date, a time and a future local wall time', () {
    final now = DateTime(2026, 11, 29, 10);
    final day = DateTime(2026, 11, 29);
    expect(reminderIssue('Call', null, 11, 30, now), 'Choose a date.');
    expect(reminderIssue('Call', day, null, null, now), 'Choose a time.');
    expect(
      reminderIssue('Call', day, 10, 0, now),
      'Choose a future date and time.',
    );
    expect(reminderIssue('Call', day, 10, 1, now), isNull);
    expect(calendarDate(DateTime(2026, 2, 3)), '2026-02-03');
  });
}
