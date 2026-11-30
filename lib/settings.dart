import 'dart:async';
import 'dart:typed_data';

import 'package:flutter/material.dart';

import 'design.dart';
import 'platform.dart';

typedef SaveSettings = Future<void> Function(RowData);

class LanguagePanel extends StatefulWidget {
  const LanguagePanel(this.platform, this.preferences, this.save, {super.key});
  final VoicePlatform platform;
  final Preferences preferences;
  final SaveSettings save;

  @override
  State<LanguagePanel> createState() => _LanguagePanelState();
}

class _LanguagePanelState extends State<LanguagePanel> {
  String? _status;
  int _query = 0;

  Future<void> _check({bool download = false}) async {
    final query = ++_query;
    setState(() => _status = 'Checking with Android…');
    String status;
    try {
      status =
          await widget.platform.call<String>(
            download ? 'downloadModel' : 'speechSupport',
            {'language': widget.preferences.language},
          ) ??
          'Android did not report model availability.';
    } catch (error) {
      status = issue(error);
    }
    if (mounted && query == _query) setState(() => _status = status);
  }

  @override
  void didUpdateWidget(LanguagePanel oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.preferences.language != widget.preferences.language) {
      unawaited(_check());
    }
  }

  @override
  Widget build(BuildContext context) => Panel(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        DropdownButtonFormField<String>(
          key: ValueKey(widget.preferences.language),
          initialValue: widget.preferences.language,
          decoration: const InputDecoration(labelText: 'Speech language'),
          isExpanded: true,
          items: languages.entries
              .map((e) => DropdownMenuItem(value: e.key, child: Text(e.value)))
              .toList(),
          onChanged: (value) {
            if (value != null) {
              unawaited(
                runSafely(context, () => widget.save({'language': value})),
              );
            }
          },
        ),
        const SizedBox(height: 12),
        const Text(
          'Choose one language for each recording. Voicey keeps the recognizer’s script. Hinglish, automatic language switching, and translation are unavailable.',
        ),
        if (_status != null) ...[const SizedBox(height: 10), Notice(_status!)],
        const SizedBox(height: 6),
        Wrap(
          spacing: 6,
          children: [
            TextButton(onPressed: _check, child: const Text('Check model')),
            TextButton(
              onPressed: _status == 'Model available for download'
                  ? () => _check(download: true)
                  : null,
              child: const Text('Download model'),
            ),
          ],
        ),
      ],
    ),
  );
}

class PermissionsPanel extends StatelessWidget {
  const PermissionsPanel(this.platform, {super.key});
  final VoicePlatform platform;
  Future<void> _ask(BuildContext context, String method, String label) =>
      runSafely(context, () async {
        final allowed = await platform.call<bool>(method) == true;
        if (context.mounted) {
          feedback(
            context,
            allowed
                ? '$label allowed.'
                : '$label is off. You can change it in Android app settings.',
          );
        }
      });

  @override
  Widget build(BuildContext context) => Panel(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const Text(
          'You can type without permissions. Voicey asks before the first recording or reminder notification.',
        ),
        const SizedBox(height: 8),
        Wrap(
          spacing: 5,
          children: [
            OutlinedButton(
              onPressed: () => _ask(context, 'micPermission', 'Microphone'),
              child: const Text('Allow microphone'),
            ),
            OutlinedButton(
              onPressed: () =>
                  _ask(context, 'notifyPermission', 'Notifications'),
              child: const Text('Allow notifications'),
            ),
            TextButton(
              onPressed: () =>
                  runSafely(context, () => platform.run('appSettings')),
              child: const Text('Android app settings'),
            ),
          ],
        ),
      ],
    ),
  );
}

class SettingsScreen extends StatelessWidget {
  const SettingsScreen(
    this.platform,
    this.events,
    this.preferences,
    this.save,
    this.clearDrafts, {
    super.key,
  });
  final VoicePlatform platform;
  final Stream<RowData> events;
  final Preferences preferences;
  final SaveSettings save;
  final VoidCallback clearDrafts;

  @override
  Widget build(BuildContext context) {
    void open(String title, Widget child) => Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => Scaffold(
          appBar: AppBar(title: Text(title)),
          body: child,
        ),
      ),
    );
    return ListView(
      padding: const EdgeInsets.fromLTRB(18, 12, 18, 24),
      children: [
        Section(
          'Voice & input',
          Panel(
            child: Column(
              children: [
                ListTile(
                  leading: const Icon(Icons.keyboard_alt_outlined),
                  title: const Text('Set up Voicey keyboard'),
                  subtitle: const Text('Enable and switch keyboards'),
                  onTap: () => open(
                    'Voicey keyboard',
                    ListView(
                      padding: const EdgeInsets.all(18),
                      children: [KeyboardHelp(platform)],
                    ),
                  ),
                ),
                ListTile(
                  leading: const Icon(Icons.language),
                  title: const Text('Keyboard, language & permissions'),
                  subtitle: Text(languages[preferences.language]!),
                  onTap: () => Navigator.of(context).push(
                    MaterialPageRoute<void>(
                      builder: (_) =>
                          LanguageScreen(platform, preferences, save),
                    ),
                  ),
                ),
                ListTile(
                  leading: const Icon(Icons.graphic_eq),
                  title: const Text('Voice calibration'),
                  subtitle: const Text('Optional, saved on this device'),
                  onTap: () => open(
                    'Voice calibration',
                    CalibrationBody(platform, events),
                  ),
                ),
              ],
            ),
          ),
        ),
        Section(
          'Personalize',
          Panel(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                SwitchListTile(
                  title: const Text('Experimental tone suggestions'),
                  subtitle: const Text(
                    'Suggests how the delivery may sound. You choose whether to use it.',
                  ),
                  value: preferences.expressions,
                  onChanged: (enabled) =>
                      runSafely(context, () => save({'expressions': enabled})),
                ),
                if (preferences.sets.isNotEmpty)
                  Padding(
                    padding: const EdgeInsets.symmetric(vertical: 10),
                    child: DropdownButtonFormField<String>(
                      key: ValueKey(preferences.emojiSet),
                      initialValue:
                          preferences.sets.containsKey(preferences.emojiSet)
                          ? preferences.emojiSet
                          : null,
                      decoration: const InputDecoration(labelText: 'Emoji set'),
                      items: preferences.sets.keys
                          .map(
                            (value) => DropdownMenuItem(
                              value: value,
                              child: Text(value),
                            ),
                          )
                          .toList(),
                      onChanged: (value) {
                        if (value != null) {
                          unawaited(
                            runSafely(context, () => save({'emojiSet': value})),
                          );
                        }
                      },
                    ),
                  ),
                if (preferences.emojiPalette.isNotEmpty)
                  ListTile(
                    leading: const Icon(Icons.emoji_emotions_outlined),
                    title: const Text('Edit custom emoji set'),
                    onTap: () async {
                      final selected = await showDialog<List<String>>(
                        context: context,
                        builder: (_) => CustomEmojiDialog(
                          preferences.emojiPalette,
                          preferences.sets['Custom'] ?? const [],
                        ),
                      );
                      if (selected != null && context.mounted) {
                        await runSafely(
                          context,
                          () => save({
                            'customEmoji': selected,
                            'emojiSet': 'Custom',
                          }),
                        );
                      }
                    },
                  ),
                ListTile(
                  leading: const Icon(Icons.collections_outlined),
                  title: const Text('Personal library'),
                  subtitle: const Text('Stickers, GIFs and avatars'),
                  onTap: () => open('Personal library', MediaBody(platform)),
                ),
              ],
            ),
          ),
        ),
        Section(
          'App & privacy',
          Panel(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                DropdownButtonFormField<String>(
                  key: ValueKey(preferences.theme),
                  initialValue: preferences.theme,
                  decoration: const InputDecoration(labelText: 'Appearance'),
                  items: const [
                    DropdownMenuItem(
                      value: 'system',
                      child: Text('Match phone'),
                    ),
                    DropdownMenuItem(value: 'light', child: Text('Light')),
                    DropdownMenuItem(value: 'dark', child: Text('Dark')),
                  ],
                  onChanged: (value) {
                    if (value != null) {
                      unawaited(
                        runSafely(context, () => save({'theme': value})),
                      );
                    }
                  },
                ),
                ListTile(
                  leading: const Icon(Icons.shield_outlined),
                  title: const Text('Privacy & data deletion'),
                  onTap: () => open(
                    'Privacy & data',
                    PrivacyBody(platform, clearDrafts),
                  ),
                ),
                ListTile(
                  leading: const Icon(Icons.info_outline),
                  title: const Text('Open-source notices'),
                  onTap: () => showLicensePage(
                    context: context,
                    applicationName: 'Voicey',
                    applicationVersion: '1.2.0',
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

class LanguageScreen extends StatefulWidget {
  const LanguageScreen(this.platform, this.initial, this.save, {super.key});
  final VoicePlatform platform;
  final Preferences initial;
  final SaveSettings save;

  @override
  State<LanguageScreen> createState() => _LanguageScreenState();
}

class _LanguageScreenState extends State<LanguageScreen> {
  late Preferences preferences = widget.initial;

  @override
  void initState() {
    super.initState();
    unawaited(_refresh());
  }

  Future<void> _refresh() => runSafely(context, () async {
    final current = await widget.platform.record('settings');
    if (mounted) setState(() => preferences = Preferences.from(current));
  });

  Future<void> _save(RowData settings) async {
    await widget.save(settings);
    if (mounted) await _refresh();
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: const Text('Language & permissions')),
    body: ListView(
      padding: const EdgeInsets.all(18),
      children: [
        Section('Typing', KeyboardTypingPanel(preferences, _save)),
        Section(
          'Keyboard appearance',
          KeyboardAppearancePanel(preferences, _save),
        ),
        Section(
          'Dictation',
          LanguagePanel(widget.platform, preferences, _save),
        ),
        Section('Permissions', PermissionsPanel(widget.platform)),
      ],
    ),
  );
}

class KeyboardTypingPanel extends StatelessWidget {
  const KeyboardTypingPanel(this.preferences, this.save, {super.key});
  final Preferences preferences;
  final SaveSettings save;

  @override
  Widget build(BuildContext context) => Panel(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        DropdownButtonFormField<String>(
          key: ValueKey(preferences.keyLayout),
          initialValue: preferences.keyLayout,
          isExpanded: true,
          decoration: const InputDecoration(labelText: 'Typing layout'),
          items: typingLayouts.entries
              .map(
                (entry) => DropdownMenuItem(
                  value: entry.key,
                  child: Text(entry.value),
                ),
              )
              .toList(),
          onChanged: (value) {
            if (value != null) {
              unawaited(runSafely(context, () => save({'keyLayout': value})));
            }
          },
        ),
        const SizedBox(height: 10),
        const Text(
          'English and Hindi are available for typing. Kannada, Telugu, and Tamil are speech choices where the phone has a model.',
        ),
        SwitchListTile(
          contentPadding: EdgeInsets.zero,
          title: const Text('Word suggestions'),
          subtitle: const Text(
            'Offline English suggestions in compatible editors on Android 12+.',
          ),
          value: preferences.wordSuggestions,
          onChanged: (value) =>
              runSafely(context, () => save({'wordSuggestions': value})),
        ),
        SwitchListTile(
          contentPadding: EdgeInsets.zero,
          title: const Text('Autocorrect'),
          subtitle: const Text(
            'Corrects common English typos. Undo from the keyboard.',
          ),
          value: preferences.autoCorrect,
          onChanged: (value) =>
              runSafely(context, () => save({'autoCorrect': value})),
        ),
      ],
    ),
  );
}

class CustomEmojiDialog extends StatefulWidget {
  const CustomEmojiDialog(this.palette, this.initial, {super.key});
  final List<String> palette;
  final List<String> initial;

  @override
  State<CustomEmojiDialog> createState() => _CustomEmojiDialogState();
}

class _CustomEmojiDialogState extends State<CustomEmojiDialog> {
  late final chosen = [...widget.initial];

  @override
  Widget build(BuildContext context) => AlertDialog(
    title: const Text('Custom emoji set'),
    scrollable: true,
    content: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        Text(
          'Choose up to eight emoji in the order you want them to appear. ${chosen.length} of 8 selected.',
        ),
        const SizedBox(height: 8),
        Wrap(
          spacing: 6,
          runSpacing: 3,
          children: [
            for (final emoji in widget.palette)
              FilterChip(
                label: Text(emoji, style: const TextStyle(fontSize: 20)),
                selected: chosen.contains(emoji),
                onSelected: chosen.length == 8 && !chosen.contains(emoji)
                    ? null
                    : (selected) => setState(() {
                        if (selected) {
                          chosen.add(emoji);
                        } else {
                          chosen.remove(emoji);
                        }
                      }),
              ),
          ],
        ),
      ],
    ),
    actions: [
      TextButton(
        onPressed: () => Navigator.pop(context),
        child: const Text('Cancel'),
      ),
      FilledButton(
        onPressed: () => Navigator.pop(context, chosen),
        child: const Text('Save set'),
      ),
    ],
  );
}

class KeyboardAppearancePanel extends StatelessWidget {
  const KeyboardAppearancePanel(this.preferences, this.save, {super.key});
  final Preferences preferences;
  final SaveSettings save;

  Widget choice(
    BuildContext context,
    String key,
    String label,
    String value,
    Map<String, String> choices,
  ) {
    return DropdownButtonFormField<String>(
      key: ValueKey((key, value)),
      initialValue: value,
      decoration: InputDecoration(labelText: label),
      isExpanded: true,
      items: [
        for (final option in choices.entries)
          DropdownMenuItem(value: option.key, child: Text(option.value)),
      ],
      onChanged: (value) {
        if (value != null) {
          unawaited(runSafely(context, () => save({key: value})));
        }
      },
    );
  }

  @override
  Widget build(BuildContext context) => Panel(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        choice(
          context,
          'keyboardHeight',
          'Keyboard height',
          preferences.keyboardHeight,
          const {'compact': 'Compact', 'standard': 'Standard', 'tall': 'Tall'},
        ),
        const SizedBox(height: 12),
        choice(
          context,
          'keyboardTheme',
          'Keyboard theme',
          preferences.keyboardTheme,
          const {'system': 'Match Android', 'light': 'Light', 'dark': 'Dark'},
        ),
        SwitchListTile(
          contentPadding: EdgeInsets.zero,
          title: const Text('Key haptics'),
          subtitle: const Text('Uses Android’s touch feedback setting.'),
          value: preferences.haptics,
          onChanged: (value) =>
              runSafely(context, () => save({'haptics': value})),
        ),
      ],
    ),
  );
}

class KeyboardHelp extends StatefulWidget {
  const KeyboardHelp(this.platform, {this.showHelp = true, super.key});
  final VoicePlatform platform;
  final bool showHelp;

  @override
  State<KeyboardHelp> createState() => _KeyboardHelpState();
}

class _KeyboardHelpState extends State<KeyboardHelp>
    with WidgetsBindingObserver {
  RowData _status = const {};

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(_refresh());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) unawaited(_refresh());
  }

  Future<void> _refresh() async {
    try {
      final state = await widget.platform.record('imeStatus');
      if (mounted) setState(() => _status = state);
    } catch (_) {
      if (mounted) setState(() => _status = const {});
    }
  }

  @override
  Widget build(BuildContext context) => Panel(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            Icon(
              _status['selected'] == true
                  ? Icons.check_circle_outline
                  : Icons.keyboard_outlined,
            ),
            const SizedBox(width: 10),
            Expanded(
              child: Text(
                _status['selected'] == true
                    ? 'Voicey is your active keyboard'
                    : _status['enabled'] == true
                    ? 'Voicey is enabled'
                    : 'Keyboard activation',
              ),
            ),
            IconButton(
              tooltip: 'Refresh keyboard status',
              icon: const Icon(Icons.refresh),
              onPressed: _refresh,
            ),
          ],
        ),
        FilledButton.tonalIcon(
          onPressed: () =>
              runSafely(context, () => widget.platform.run('imeSettings')),
          icon: const Icon(Icons.settings_outlined),
          label: const Text('Open keyboard settings'),
        ),
        OutlinedButton(
          onPressed: () =>
              runSafely(context, () => widget.platform.run('imePicker')),
          child: const Text('Switch keyboard'),
        ),
        if (widget.showHelp) ...[
          const SizedBox(height: 8),
          const Text(
            'In a text field, use EN or अ to change the typing layout. Tap Mic to dictate or Draft to compose. Review your text before inserting it.',
          ),
        ],
      ],
    ),
  );
}

class CalibrationBody extends StatefulWidget {
  const CalibrationBody(
    this.platform,
    this.events, {
    super.key,
    this.onContinue,
  });
  final VoicePlatform platform;
  final Stream<RowData> events;
  final VoidCallback? onContinue;

  @override
  State<CalibrationBody> createState() => _CalibrationBodyState();
}

class _CalibrationBodyState extends State<CalibrationBody> {
  late final StreamSubscription<RowData> _events;
  late Future<List<RowData>> _samples = widget.platform.records('calibrations');
  bool _busy = false;
  String? _status;
  String _label = 'Neutral';

  @override
  void initState() {
    super.initState();
    _events = widget.events.listen((event) {
      if (!mounted) return;
      switch (event['type']) {
        case 'calibrationSaved':
          setState(() {
            _busy = false;
            _status = 'Sample saved on this device.';
            _samples = widget.platform.records('calibrations');
          });
        case 'calibrationError':
          setState(() {
            _busy = false;
            _status = event['message'] as String?;
          });
        case 'calibrationInterrupted':
          if (_busy) {
            setState(() {
              _busy = false;
              _status = 'The recording stopped.';
            });
          }
      }
    });
  }

  @override
  void dispose() {
    unawaited(_events.cancel());
    unawaited(
      widget.platform
          .run('stopCalibration', {'save': false})
          .catchError((Object _) {}),
    );
    super.dispose();
  }

  Future<void> _capture() => runSafely(context, () async {
    final hasMic = await widget.platform.call<bool>('micPermission') == true;
    if (!mounted) return;
    if (!hasMic) {
      setState(
        () => _status =
            'Microphone permission is off. Allow it in Android settings or skip calibration.',
      );
      return;
    }
    await widget.platform.run('startCalibration', {'label': _label});
    if (mounted) {
      setState(() {
        _busy = true;
        _status = null;
      });
    }
  });

  @override
  Widget build(BuildContext context) => ListView(
    padding: const EdgeInsets.all(18),
    children: [
      Section(
        'Label a short sample',
        Panel(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const Text(
                'Record up to five seconds in a tone you choose. Voicey saves a loudness and pause summary for you to review. These samples do not train the estimator.',
              ),
              const SizedBox(height: 14),
              DropdownButtonFormField<String>(
                initialValue: _label,
                decoration: const InputDecoration(labelText: 'Sample label'),
                items: ['Neutral', 'Happy', 'Sad', 'Frustrated', 'Surprised']
                    .map(
                      (label) =>
                          DropdownMenuItem(value: label, child: Text(label)),
                    )
                    .toList(),
                onChanged: _busy
                    ? null
                    : (value) => setState(() => _label = value ?? _label),
              ),
              const SizedBox(height: 10),
              if (_busy) ...[
                const Notice('● Recording sample'),
                const SizedBox(height: 4),
                Wrap(
                  spacing: 8,
                  children: [
                    FilledButton(
                      onPressed: () => runSafely(
                        context,
                        () => widget.platform.run('stopCalibration', {
                          'save': true,
                        }),
                      ),
                      child: const Text('Stop & save'),
                    ),
                    OutlinedButton(
                      onPressed: () => runSafely(context, () async {
                        await widget.platform.run('stopCalibration', {
                          'save': false,
                        });
                        if (mounted) {
                          setState(() {
                            _busy = false;
                            _status = 'Sample discarded.';
                          });
                        }
                      }),
                      child: const Text('Cancel'),
                    ),
                  ],
                ),
              ] else
                FilledButton.icon(
                  onPressed: _capture,
                  icon: const Icon(Icons.mic_none),
                  label: const Text('Record sample'),
                ),
              if (_status != null) Notice(_status!),
            ],
          ),
        ),
      ),
      Section(
        'Saved samples',
        FutureBuilder<List<RowData>>(
          future: _samples,
          builder: (context, snapshot) {
            if (snapshot.hasError) {
              return const Notice(
                'Could not load calibration samples.',
                error: true,
              );
            }
            if (!snapshot.hasData) {
              return const Center(child: CircularProgressIndicator());
            }
            if (snapshot.data!.isEmpty) {
              return const Panel(child: Text('No samples yet.'));
            }
            return Panel(
              child: Column(
                children: [
                  for (final sample in snapshot.data!)
                    ListTile(
                      contentPadding: EdgeInsets.zero,
                      title: Text(sample['label'] as String),
                      subtitle: Text(
                        '${(sample['milliseconds'] as int) / 1000} s · ${sample['quiet']}% quiet frames',
                      ),
                      trailing: IconButton(
                        tooltip: 'Delete sample',
                        icon: const Icon(Icons.delete_outline),
                        onPressed: _busy
                            ? null
                            : () => runSafely(context, () async {
                                await widget.platform.run('deleteCalibration', {
                                  'id': sample['id'],
                                });
                                if (mounted) {
                                  setState(
                                    () => _samples = widget.platform.records(
                                      'calibrations',
                                    ),
                                  );
                                }
                              }),
                      ),
                    ),
                ],
              ),
            );
          },
        ),
      ),
      if (widget.onContinue != null)
        FilledButton(
          onPressed: widget.onContinue,
          child: const Text('Continue to chat'),
        ),
    ],
  );
}

Future<bool> confirmDelete(BuildContext context, String text) async =>
    await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Delete data?'),
        content: Text(text),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Delete'),
          ),
        ],
      ),
    ) ??
    false;

class PrivacyBody extends StatelessWidget {
  const PrivacyBody(this.platform, this.clearDrafts, {super.key});
  final VoicePlatform platform;
  final VoidCallback clearDrafts;

  @override
  Widget build(BuildContext context) {
    Future<void> clear(String method, String label) => runSafely(
      context,
      () async {
        if (!await confirmDelete(context, 'Delete $label from this device?')) {
          return;
        }
        await platform.run(method);
        if (context.mounted) feedback(context, 'Deleted $label.');
      },
    );
    return ListView(
      padding: const EdgeInsets.all(18),
      children: [
        const Section(
          'On this device',
          Panel(
            child: Text(
              'Voicey uses Android’s on-device recognizer. Recording starts with a tap. Raw audio is never saved by Voicey. Demo messages and drafts stay in memory. Settings, calibration summaries, reminders and personal images are saved in app-private storage.',
            ),
          ),
        ),
        const Section(
          'Network & apps',
          Panel(
            child: Text(
              'Voicey has no backend. A model download is an explicit request to the Android recognizer. When you insert or share, the receiving app handles that content. Review its sharing settings if needed.',
            ),
          ),
        ),
        Section(
          'Delete local data',
          Panel(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                OutlinedButton(
                  onPressed: () {
                    clearDrafts();
                    feedback(
                      context,
                      'Cleared the demo draft and conversation.',
                    );
                  },
                  child: const Text('Clear demo draft & messages'),
                ),
                OutlinedButton(
                  onPressed: () =>
                      clear('deleteCalibration', 'all calibration samples'),
                  child: const Text('Delete calibration samples'),
                ),
                OutlinedButton(
                  onPressed: () => clear('deleteReminders', 'all reminders'),
                  child: const Text('Delete reminders'),
                ),
                TextButton(
                  onPressed: () => clear('clearEmojiRecents', 'recent emoji'),
                  child: const Text('Clear recent emoji'),
                ),
                OutlinedButton(
                  onPressed: () => clear('deleteMedia', 'all personal images'),
                  child: const Text('Delete personal images'),
                ),
                TextButton(
                  onPressed: () =>
                      runSafely(context, () => platform.run('appSettings')),
                  child: const Text('Android app settings'),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

class MediaBody extends StatefulWidget {
  const MediaBody(this.platform, {super.key});
  final VoicePlatform platform;
  @override
  State<MediaBody> createState() => _MediaBodyState();
}

class _MediaBodyState extends State<MediaBody> {
  late Future<List<RowData>> _items = widget.platform.records('media');
  String _kind = 'Sticker';
  bool _importing = false;

  void _refresh() {
    if (!mounted) return;
    final next = widget.platform.records('media');
    setState(() {
      _items = next;
    });
  }

  Future<void> _rename(RowData media) async {
    final controller = TextEditingController(text: media['label'] as String);
    final value = await showDialog<String>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Rename image'),
        content: TextField(
          controller: controller,
          maxLength: 100,
          decoration: const InputDecoration(labelText: 'Name'),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, controller.text),
            child: const Text('Save'),
          ),
        ],
      ),
    );
    WidgetsBinding.instance.addPostFrameCallback((_) => controller.dispose());
    if (value == null || !mounted) return;
    await runSafely(context, () async {
      await widget.platform.run('renameMedia', {
        'id': media['id'],
        'label': value,
      });
      _refresh();
    });
  }

  @override
  Widget build(BuildContext context) => ListView(
    padding: const EdgeInsets.all(18),
    children: [
      Section(
        'Add to your library',
        Panel(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const Text(
                'Import images you own or have permission to use. Up to 5 MiB per file.',
              ),
              const SizedBox(height: 10),
              DropdownButtonFormField<String>(
                initialValue: _kind,
                decoration: const InputDecoration(labelText: 'Category'),
                items: ['Sticker', 'GIF', 'Avatar']
                    .map(
                      (kind) =>
                          DropdownMenuItem(value: kind, child: Text(kind)),
                    )
                    .toList(),
                onChanged: _importing
                    ? null
                    : (value) => setState(() => _kind = value ?? _kind),
              ),
              const SizedBox(height: 8),
              FilledButton.icon(
                icon: const Icon(Icons.add_photo_alternate_outlined),
                label: Text(_importing ? 'Waiting for image…' : 'Import image'),
                onPressed: _importing
                    ? null
                    : () async {
                        setState(() => _importing = true);
                        await runSafely(context, () async {
                          await widget.platform.run('importMedia', {
                            'kind': _kind,
                          });
                          _refresh();
                        });
                        if (mounted) setState(() => _importing = false);
                      },
              ),
            ],
          ),
        ),
      ),
      FutureBuilder<List<RowData>>(
        future: _items,
        builder: (context, snapshot) {
          if (snapshot.hasError) {
            return const Notice('Could not load personal images.', error: true);
          }
          if (!snapshot.hasData) {
            return const Center(child: CircularProgressIndicator());
          }
          if (snapshot.data!.isEmpty) {
            return const Panel(child: Text('Your library is empty.'));
          }
          return Column(
            children: [
              for (final kind in ['Sticker', 'GIF', 'Avatar'])
                if (snapshot.data!.any((item) => item['kind'] == kind))
                  Section(
                    kind == 'GIF' ? 'GIFs' : '${kind}s',
                    Panel(
                      child: Column(
                        children: [
                          for (final item in snapshot.data!.where(
                            (item) => item['kind'] == kind,
                          ))
                            ListTile(
                              contentPadding: EdgeInsets.zero,
                              leading: SizedBox.square(
                                dimension: 44,
                                child: MediaPreview(widget.platform, item),
                              ),
                              title: Text(item['label'] as String),
                              trailing: PopupMenuButton<String>(
                                tooltip: 'Image actions',
                                onSelected: (action) async {
                                  if (action == 'rename') {
                                    await _rename(item);
                                    return;
                                  }
                                  await runSafely(context, () async {
                                    if (action == 'delete' &&
                                        !await confirmDelete(
                                          context,
                                          'Remove this image from Voicey?',
                                        )) {
                                      return;
                                    }
                                    await widget.platform.run(
                                      action == 'delete'
                                          ? 'deleteMedia'
                                          : 'shareMedia',
                                      {'id': item['id']},
                                    );
                                    if (action == 'delete') _refresh();
                                  });
                                },
                                itemBuilder: (_) => const [
                                  PopupMenuItem(
                                    value: 'rename',
                                    child: Text('Rename'),
                                  ),
                                  PopupMenuItem(
                                    value: 'share',
                                    child: Text('Share'),
                                  ),
                                  PopupMenuItem(
                                    value: 'delete',
                                    child: Text('Delete'),
                                  ),
                                ],
                              ),
                            ),
                        ],
                      ),
                    ),
                  ),
            ],
          );
        },
      ),
    ],
  );
}

class MediaPreview extends StatefulWidget {
  const MediaPreview(this.platform, this.item, {super.key});
  final VoicePlatform platform;
  final RowData item;
  @override
  State<MediaPreview> createState() => _MediaPreviewState();
}

class _MediaPreviewState extends State<MediaPreview> {
  late Future<Uint8List?> _bytes = widget.platform.call<Uint8List>(
    'mediaBytes',
    {'id': widget.item['id']},
  );
  @override
  void didUpdateWidget(MediaPreview oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.item['id'] != widget.item['id']) {
      _bytes = widget.platform.call<Uint8List>('mediaBytes', {
        'id': widget.item['id'],
      });
    }
  }

  @override
  Widget build(BuildContext context) => FutureBuilder<Uint8List?>(
    future: _bytes,
    builder: (context, snapshot) => snapshot.data == null
        ? const Icon(Icons.image_outlined)
        : ClipRRect(
            borderRadius: BorderRadius.circular(8),
            child: Image.memory(
              snapshot.data!,
              fit: BoxFit.cover,
              cacheWidth: 320,
              semanticLabel: widget.item['label'] as String,
              errorBuilder: (_, _, _) =>
                  const Icon(Icons.broken_image_outlined),
            ),
          ),
  );
}
