import 'package:flutter/services.dart';

typedef RowData = Map<String, Object?>;

RowData rowData(Object? raw) =>
    (raw as Map?)?.cast<String, Object?>() ?? <String, Object?>{};

abstract interface class VoicePlatform {
  Stream<RowData> get events;
  Future<T?> call<T>(String method, [RowData? arguments]);
}

class AndroidPlatform implements VoicePlatform {
  static const _methods = MethodChannel('voicey/platform');
  static const _events = EventChannel('voicey/events');

  @override
  Stream<RowData> get events => _events.receiveBroadcastStream().map(rowData);

  @override
  Future<T?> call<T>(String method, [RowData? arguments]) =>
      _methods.invokeMethod<T>(method, arguments);
}

extension VoiceReads on VoicePlatform {
  Future<RowData> record(String method, [RowData? arguments]) async =>
      rowData(await call<Object>(method, arguments));

  Future<List<RowData>> records(String method) async =>
      (await call<List<Object?>>(method) ?? []).map(rowData).toList();

  Future<void> run(String method, [RowData? arguments]) async {
    await call<Object>(method, arguments);
  }
}

String issue(Object error) => switch (error) {
  PlatformException(:final message) =>
    message ?? 'Android could not complete that action.',
  _ => 'Android could not complete that action. Try again.',
};

const languages = {
  'en-IN': 'English (India)',
  'hi-IN': 'Hindi',
  'kn-IN': 'Kannada',
  'te-IN': 'Telugu',
  'ta-IN': 'Tamil',
};

const typingLayouts = {'en-IN': 'English QWERTY', 'hi-IN': 'Hindi Devanagari'};

class Preferences {
  Preferences.from(RowData values)
    : language = languages.containsKey(values['language'])
          ? values['language'] as String
          : 'en-IN',
      keyLayout = typingLayouts.containsKey(values['keyLayout'])
          ? values['keyLayout'] as String
          : 'en-IN',
      wordSuggestions = values['wordSuggestions'] != false,
      autoCorrect = values['autoCorrect'] == true,
      keyboardHeight = switch (values['keyboardHeight']) {
        'compact' => 'compact',
        'tall' => 'tall',
        _ => 'standard',
      },
      keyboardTheme = switch (values['keyboardTheme']) {
        'light' => 'light',
        'dark' => 'dark',
        _ => 'system',
      },
      haptics = values['haptics'] != false,
      emojiPalette =
          (values['emojiPalette'] as List?)?.cast<String>() ?? const [],
      expressions = values['expressions'] == true,
      onboarded = values['onboarded'] == true,
      theme = switch (values['theme']) {
        'light' => 'light',
        'dark' => 'dark',
        _ => 'system',
      },
      emojiSet = values['emojiSet'] as String? ?? 'Everyday',
      sets = rowData(
        values['emojiSets'],
      ).map((name, values) => MapEntry(name, (values as List).cast<String>()));

  final String language;
  final String keyLayout;
  final bool wordSuggestions;
  final bool autoCorrect;
  final String keyboardHeight;
  final String keyboardTheme;
  final bool haptics;
  final List<String> emojiPalette;
  final bool expressions;
  final bool onboarded;
  final String theme;
  final String emojiSet;
  final Map<String, List<String>> sets;
  List<String> get emoji =>
      sets[emojiSet] ?? const ['🙂', '😊', '😂', '❤️', '🙏', '👍'];
}

class DraftHistory {
  final _previous = <String>[];
  String text = '';
  String? raw;

  void edit(String next) {
    if (next == text) return;
    if (_previous.length == 40) _previous.removeAt(0);
    _previous.add(text);
    text = next;
  }

  void rememberTranscript(String reviewed, String original) {
    raw = original;
    edit(reviewed);
  }

  String? undo() {
    if (_previous.isEmpty) return null;
    return text = _previous.removeLast();
  }

  void clear() {
    _previous.clear();
    text = '';
    raw = null;
  }
}

String? reminderIssue(
  String task,
  DateTime? date,
  int? hour,
  int? minute,
  DateTime now,
) {
  if (task.trim().isEmpty) return 'Enter a task.';
  if (date == null) return 'Choose a date.';
  if (hour == null || minute == null) return 'Choose a time.';
  if (!DateTime(date.year, date.month, date.day, hour, minute).isAfter(now)) {
    return 'Choose a future date and time.';
  }
  return null;
}

String calendarDate(DateTime date) =>
    '${date.year.toString().padLeft(4, '0')}-${date.month.toString().padLeft(2, '0')}-${date.day.toString().padLeft(2, '0')}';
