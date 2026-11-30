import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'chat.dart';
import 'design.dart';
import 'platform.dart';
import 'reminders.dart';
import 'settings.dart';

void main() => runApp(VoiceyApp(platform: AndroidPlatform()));

class VoiceyApp extends StatefulWidget {
  const VoiceyApp({super.key, required this.platform});
  final VoicePlatform platform;

  @override
  State<VoiceyApp> createState() => _VoiceyAppState();
}

class _VoiceyAppState extends State<VoiceyApp>
    with WidgetsBindingObserver, SingleTickerProviderStateMixin {
  final _nav = GlobalKey<NavigatorState>();
  final _messenger = GlobalKey<ScaffoldMessengerState>();
  final _chat = GlobalKey<ChatPageState>();
  final _reminders = GlobalKey<RemindersPageState>();
  late final Stream<RowData> _events;
  late final StreamSubscription<RowData> _eventsSubscription;
  Preferences? _preferences;
  bool _loadFailed = false;
  bool _checkingRoute = false;
  bool _editingReminder = false;
  int _step = 0;
  int _tab = 0;
  late final AnimationController _tabMotion;

  void _selectTab(int value) {
    if (_tab == value) return;
    setState(() => _tab = value);
    if (MediaQuery.maybeOf(_nav.currentContext ?? context)?.disableAnimations !=
        true) {
      _tabMotion.forward(from: .75);
    }
  }

  @override
  void initState() {
    super.initState();
    _tabMotion = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 175),
      value: 1,
    );
    WidgetsBinding.instance.addObserver(this);
    _events = widget.platform.events.asBroadcastStream();
    _eventsSubscription = _events.listen((event) {
      if (event['type'] == 'route') unawaited(_route());
    }, onError: (Object _) {});
    unawaited(_load());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _tabMotion.dispose();
    unawaited(_eventsSubscription.cancel());
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) unawaited(_route());
  }

  Future<void> _load() async {
    if (mounted) setState(() => _loadFailed = false);
    try {
      final settings = await widget.platform.record('settings');
      if (!mounted) return;
      setState(() => _preferences = Preferences.from(settings));
      WidgetsBinding.instance.addPostFrameCallback((_) => unawaited(_route()));
    } catch (_) {
      if (mounted) setState(() => _loadFailed = true);
    }
  }

  Future<void> _save(RowData arguments) async {
    final settings = await widget.platform.record('saveSettings', arguments);
    if (mounted) setState(() => _preferences = Preferences.from(settings));
    if (arguments['onboarded'] == true) {
      WidgetsBinding.instance.addPostFrameCallback((_) => unawaited(_route()));
    }
  }

  void _note(String message) =>
      _messenger.currentState?.showSnackBar(SnackBar(content: Text(message)));

  Future<void> _route() async {
    if (_preferences?.onboarded != true || _checkingRoute || _editingReminder) {
      return;
    }
    _checkingRoute = true;
    try {
      final data = await widget.platform.record('consumeRoute');
      if (data.isEmpty || !mounted) return;
      _nav.currentState?.popUntil((route) => route.isFirst);
      _selectTab(
        data['keyboardSettings'] == true &&
                data['proposal'] == null &&
                data['edit'] == null
            ? 2
            : 1,
      );
      final proposal = rowData(data['proposal']);
      if (proposal.isNotEmpty) {
        await _reminder(proposal: proposal);
      } else if (data['edit'] != null) {
        final rows = await widget.platform.records('reminders');
        final items = rows.where((row) => row['id'] == data['edit']);
        if (mounted && items.isNotEmpty) await _reminder(item: items.first);
      }
    } catch (error) {
      _note(issue(error));
    } finally {
      _checkingRoute = false;
    }
  }

  Future<void> _reminder({RowData? item, RowData? proposal}) async {
    final context = _nav.currentContext;
    if (context == null || _editingReminder) return;
    _editingReminder = true;
    try {
      if (!await editReminder(
            context,
            widget.platform,
            item: item,
            proposal: proposal,
          ) ||
          !mounted) {
        return;
      }
      _reminders.currentState?.refresh();
      final enabled = await widget.platform.call<bool>('notifyEnabled') == true;
      if (!mounted) return;
      _note(
        enabled
            ? 'Reminder saved.'
            : 'Reminder saved. Android notifications are off.',
      );
      if (!enabled) {
        final granted =
            await widget.platform.call<bool>('notifyPermission') == true;
        if (mounted && !granted) {
          _note(
            'Allow notifications in Android settings to receive reminder alerts.',
          );
        }
      }
    } catch (error) {
      _note(issue(error));
    } finally {
      _editingReminder = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    final preferences = _preferences;
    return MaterialApp(
      title: 'Voicey',
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      supportedLocales: const [
        Locale('en', 'IN'),
        Locale('en', 'US'),
        Locale('en', 'GB'),
        Locale('en'),
        Locale('hi'),
        Locale('kn'),
        Locale('te'),
        Locale('ta'),
      ],
      debugShowCheckedModeBanner: false,
      navigatorKey: _nav,
      scaffoldMessengerKey: _messenger,
      theme: voiceTheme(Brightness.light),
      darkTheme: voiceTheme(Brightness.dark),
      themeMode: switch (preferences?.theme) {
        'light' => ThemeMode.light,
        'dark' => ThemeMode.dark,
        _ => ThemeMode.system,
      },
      home: Builder(
        builder: (context) {
          if (preferences == null) {
            return Scaffold(
              body: Center(
                child: _loadFailed
                    ? Padding(
                        padding: const EdgeInsets.all(24),
                        child: Column(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            const Notice(
                              'Could not load Voicey settings.',
                              error: true,
                            ),
                            TextButton(
                              onPressed: _load,
                              child: const Text('Try again'),
                            ),
                          ],
                        ),
                      )
                    : const CircularProgressIndicator(),
              ),
            );
          }
          if (!preferences.onboarded) {
            return AnimatedSwitcher(
              duration: MediaQuery.disableAnimationsOf(context)
                  ? Duration.zero
                  : const Duration(milliseconds: 190),
              child: KeyedSubtree(
                key: ValueKey(_step),
                child: _onboarding(context, preferences),
              ),
            );
          }
          return Scaffold(
            appBar: AppBar(
              titleSpacing: 18,
              title: Row(
                children: [
                  const VoiceMark(size: 34),
                  const SizedBox(width: 10),
                  Flexible(
                    child: Text(['Chat demo', 'Reminders', 'Settings'][_tab]),
                  ),
                ],
              ),
              actions: [
                IconButton(
                  tooltip: 'Keyboard help',
                  icon: const Icon(Icons.keyboard_alt_outlined),
                  onPressed: () {
                    _chat.currentState?.stopIfActive();
                    Navigator.of(context).push(
                      MaterialPageRoute<void>(
                        builder: (_) => Scaffold(
                          appBar: AppBar(title: const Text('Voicey keyboard')),
                          body: ListView(
                            padding: const EdgeInsets.all(18),
                            children: [KeyboardHelp(widget.platform)],
                          ),
                        ),
                      ),
                    );
                  },
                ),
              ],
            ),
            body: SafeArea(
              bottom: false,
              child: FadeTransition(
                opacity: _tabMotion,
                child: IndexedStack(
                  index: _tab,
                  children: [
                    ChatPage(
                      widget.platform,
                      _events,
                      preferences,
                      key: _chat,
                      active: _tab == 0,
                      onReminder: (proposal) =>
                          unawaited(_reminder(proposal: proposal)),
                    ),
                    RemindersPage(
                      widget.platform,
                      key: _reminders,
                      active: _tab == 1,
                      onNew: () => unawaited(_reminder()),
                      onEdit: (item) => unawaited(_reminder(item: item)),
                    ),
                    SettingsScreen(
                      widget.platform,
                      _events,
                      preferences,
                      _save,
                      () => _chat.currentState?.clearAll(),
                    ),
                  ],
                ),
              ),
            ),
            bottomNavigationBar: NavigationBar(
              selectedIndex: _tab,
              onDestinationSelected: (value) {
                FocusManager.instance.primaryFocus?.unfocus();
                _selectTab(value);
              },
              destinations: const [
                NavigationDestination(
                  icon: Icon(Icons.chat_bubble_outline),
                  selectedIcon: Icon(Icons.chat_bubble),
                  label: 'Chat',
                ),
                NavigationDestination(
                  icon: Icon(Icons.event_note_outlined),
                  selectedIcon: Icon(Icons.event_note),
                  label: 'Reminders',
                ),
                NavigationDestination(
                  icon: Icon(Icons.settings_outlined),
                  selectedIcon: Icon(Icons.settings),
                  label: 'Settings',
                ),
              ],
            ),
          );
        },
      ),
    );
  }

  Widget _onboarding(BuildContext context, Preferences preferences) {
    final typography = Theme.of(context).textTheme;
    switch (_step) {
      case 0:
        return Scaffold(
          body: SafeArea(
            child: ListView(
              padding: const EdgeInsets.fromLTRB(22, 26, 22, 24),
              children: [
                Row(
                  children: [
                    const VoiceMark(),
                    const SizedBox(width: 11),
                    Text('Voicey', style: typography.titleLarge),
                  ],
                ),
                const SizedBox(height: 24),
                Text('Set up your keyboard', style: typography.headlineSmall),
                const SizedBox(height: 6),
                const Text(
                  'Enable Voicey in Android, then select it in a text field.',
                ),
                const SizedBox(height: 14),
                KeyboardHelp(widget.platform, showHelp: false),
                const SizedBox(height: 20),
                FilledButton.icon(
                  icon: const Icon(Icons.arrow_forward),
                  label: const Text('Get started'),
                  onPressed: () => setState(() => _step = 1),
                ),
              ],
            ),
          ),
        );
      case 1:
        return Scaffold(
          appBar: AppBar(
            title: const Text('Language & permissions'),
            leading: BackButton(onPressed: () => setState(() => _step = 0)),
          ),
          body: ListView(
            padding: const EdgeInsets.all(18),
            children: [
              Section(
                'Dictation',
                LanguagePanel(widget.platform, preferences, _save),
              ),
              Section('Permissions', PermissionsPanel(widget.platform)),
              FilledButton(
                onPressed: () => setState(() => _step = 2),
                child: const Text('Continue'),
              ),
            ],
          ),
        );
      default:
        void finish() =>
            unawaited(runSafely(context, () => _save({'onboarded': true})));
        return Scaffold(
          appBar: AppBar(
            title: const Text('Voice calibration'),
            leading: BackButton(onPressed: () => setState(() => _step = 1)),
            actions: [TextButton(onPressed: finish, child: const Text('Skip'))],
          ),
          body: CalibrationBody(widget.platform, _events, onContinue: finish),
        );
    }
  }
}
