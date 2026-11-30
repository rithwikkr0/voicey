import 'dart:async';

import 'package:flutter/material.dart';

import 'design.dart';
import 'platform.dart';
import 'settings.dart';

class ChatPage extends StatefulWidget {
  const ChatPage(
    this.platform,
    this.events,
    this.preferences, {
    super.key,
    required this.active,
    required this.onReminder,
  });
  final VoicePlatform platform;
  final Stream<RowData> events;
  final Preferences preferences;
  final bool active;
  final void Function(RowData proposal) onReminder;
  @override
  State<ChatPage> createState() => ChatPageState();
}

class ChatPageState extends State<ChatPage> {
  final _composer = TextEditingController();
  final _scroll = ScrollController();
  final _draft = DraftHistory();
  final _messages = <({String? text, RowData? image})>[];
  late final StreamSubscription<RowData> _events;
  String? _phase;
  String? _notice;
  String? _tone;
  RowData? _image;
  bool _uncertain = false;
  bool _requesting = false;
  bool _isError = false;
  TextEditingValue? _beforeCapture;
  String? _partial;
  int _draftRevision = 0;

  @override
  void initState() {
    super.initState();
    _events = widget.events.listen(
      _speechEvent,
      onError: (Object _) {
        if (mounted && _phase != null) {
          setState(() {
            if (_partial != null) {
              _draft.rememberTranscript(_composer.text, _partial!);
            }
            _beforeCapture = null;
            _partial = null;
            _phase = null;
            _notice = 'The speech connection was interrupted.';
            _isError = true;
            _uncertain = true;
          });
        }
      },
    );
  }

  @override
  void didUpdateWidget(ChatPage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (!widget.active && oldWidget.active && (_phase != null || _requesting)) {
      _cancel();
    }
    if (!widget.preferences.expressions) _tone = null;
  }

  @override
  void dispose() {
    unawaited(_events.cancel());
    _composer.dispose();
    _scroll.dispose();
    super.dispose();
  }

  void stopIfActive() {
    if (_phase != null || _requesting) _cancel();
  }

  void clearAll() {
    if (_phase != null || _requesting) _cancel();
    setState(() {
      _resetDraft();
      _messages.clear();
    });
  }

  void _resetDraft() {
    _draftRevision++;
    _draft.clear();
    _composer.clear();
    _image = null;
    _uncertain = false;
    _tone = null;
    _notice = null;
    _isError = false;
  }

  void _show(String text, {bool error = false}) {
    if (mounted) {
      setState(() {
        _notice = text;
        _isError = error;
      });
    }
  }

  Future<void> _start() async {
    if (_phase != null || _requesting) return;
    FocusManager.instance.primaryFocus?.unfocus();
    setState(() => _requesting = true);
    try {
      final allowed = await widget.platform.call<bool>('micPermission') == true;
      if (!mounted || !widget.active || !_requesting) return;
      if (!allowed) {
        _show(
          'Microphone permission is off. Allow it in Android settings or type instead.',
          error: true,
        );
        return;
      }
      _beforeCapture = _composer.value;
      _partial = null;
      setState(() {
        _phase = 'Starting microphone…';
        _notice = null;
        _tone = null;
        _uncertain = false;
      });
      await widget.platform.run('startSpeech');
      _scrollToEnd();
    } catch (error) {
      if (mounted) {
        setState(() {
          _phase = null;
          _beforeCapture = null;
          _notice = issue(error);
          _isError = true;
        });
      }
    } finally {
      if (mounted) setState(() => _requesting = false);
    }
  }

  void _speechEvent(RowData event) {
    if (!mounted || _phase == null) return;
    final value = event['text'] as String?;
    switch (event['type']) {
      case 'listening':
        if (_phase != 'Processing…') setState(() => _phase = '● Listening…');
      case 'processing':
        setState(() => _phase = 'Processing…');
      case 'partial':
      case 'result':
      case 'error':
      case 'interrupted':
        final type = event['type'];
        setState(() {
          if (value != null && value.trim().isNotEmpty) {
            _partial = value;
            final before = _beforeCapture ?? const TextEditingValue();
            _composer.value = _insertInto(before, value, separate: true);
          }
          if (type != 'partial') {
            if (_partial != null) {
              _draftRevision++;
              _draft.rememberTranscript(_composer.text, _partial!);
            }
            _phase = null;
            _beforeCapture = null;
            _uncertain =
                event['uncertain'] == true ||
                (type == 'interrupted' || type == 'error') && _partial != null;
            _partial = null;
            _tone = widget.preferences.expressions
                ? event['tone'] as String?
                : null;
            _isError = type == 'error' || type == 'interrupted';
            _notice = type == 'interrupted'
                ? 'The microphone stopped when Voicey left the foreground. Review any partial transcript.'
                : event['message'] as String? ??
                      (_uncertain
                          ? 'Review the uncertain transcript before sending.'
                          : null);
          }
        });
        if (type != 'partial') _scrollToEnd();
    }
  }

  Future<void> _stop() async {
    setState(() => _phase = 'Processing…');
    try {
      await widget.platform.run('stopSpeech');
    } catch (error) {
      _cancel(issue(error));
    }
  }

  void _cancel([String message = 'Dictation canceled.']) {
    final before = _beforeCapture;
    setState(() {
      _requesting = false;
      if (before != null) _composer.value = before;
      _beforeCapture = null;
      _partial = null;
      _phase = null;
    });
    unawaited(widget.platform.run('cancelSpeech').catchError((Object _) {}));
    _show(message);
  }

  TextEditingValue _insertInto(
    TextEditingValue current,
    String value, {
    bool separate = false,
  }) {
    final selection = current.selection;
    final start = selection.isValid
        ? selection.start.clamp(0, current.text.length)
        : current.text.length;
    final end = selection.isValid
        ? selection.end.clamp(start, current.text.length)
        : current.text.length;
    final before = current.text.substring(0, start);
    final after = current.text.substring(end);
    final insert =
        separate && before.isNotEmpty && !RegExp(r'\s$').hasMatch(before)
        ? ' $value'
        : value;
    return TextEditingValue(
      text:
          before +
          insert +
          (separate && after.isNotEmpty && !after.startsWith(RegExp(r'\s'))
              ? ' '
              : '') +
          after,
      selection: TextSelection.collapsed(offset: before.length + insert.length),
    );
  }

  void _edit(String value) => _setValue(
    TextEditingValue(
      text: value,
      selection: TextSelection.collapsed(offset: value.length),
    ),
  );

  void _setValue(TextEditingValue value) {
    setState(() {
      _draftRevision++;
      _composer.value = value;
      _draft.edit(value.text);
    });
  }

  Future<void> _tidy() async {
    final before = _composer.text;
    final revision = _draftRevision;
    await runSafely(context, () async {
      final result = await widget.platform.call<String>('correct', {
        'text': before,
      });
      if (!mounted || _draftRevision != revision || result == null) return;
      if (result == before) {
        _show('No local cleanup needed.');
        return;
      }
      _edit(result);
      _show('Local cleanup applied. Review the draft.');
    });
  }

  Future<void> _findReminder() => runSafely(context, () async {
    final revision = _draftRevision;
    final proposal = await widget.platform.record('proposeReminder', {
      'text': _composer.text,
    });
    if (!mounted || !widget.active || revision != _draftRevision) return;
    if (proposal.isEmpty) {
      _show(
        'No clear first-person commitment. You can add a reminder in Reminders.',
      );
    } else {
      FocusManager.instance.primaryFocus?.unfocus();
      widget.onReminder(proposal);
    }
  });

  Future<void> _personalImages() => runSafely(context, () async {
    final items = await widget.platform.records('media');
    if (!mounted) return;
    if (items.isEmpty) {
      _show('Add stickers, GIFs or avatars in Settings → Personal library.');
      return;
    }
    final selection = await showModalBottomSheet<RowData>(
      context: context,
      builder: (context) => SafeArea(
        child: ListView(
          shrinkWrap: true,
          padding: const EdgeInsets.all(16),
          children: [
            Text(
              'Choose a personal image',
              style: Theme.of(context).textTheme.titleLarge,
            ),
            for (final item in items)
              ListTile(
                leading: SizedBox.square(
                  dimension: 42,
                  child: MediaPreview(widget.platform, item),
                ),
                title: Text(item['label'] as String),
                subtitle: Text(item['kind'] as String),
                onTap: () => Navigator.pop(context, item),
              ),
          ],
        ),
      ),
    );
    if (mounted && selection != null) setState(() => _image = selection);
  });

  void _send() {
    final text = _composer.text.trim();
    if (text.isEmpty && _image == null) return;
    FocusManager.instance.primaryFocus?.unfocus();
    setState(() {
      _messages.add((text: text.isEmpty ? null : text, image: _image));
      _resetDraft();
    });
    _scrollToEnd();
  }

  void _scrollToEnd() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (_scroll.hasClients) {
        unawaited(
          _scroll.animateTo(
            _scroll.position.maxScrollExtent,
            duration: const Duration(milliseconds: 220),
            curve: Curves.easeOut,
          ),
        );
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final capturing = _phase != null;
    final editable = !capturing && !_requesting;
    final hasText = _composer.text.trim().isNotEmpty;
    return ListView(
      controller: _scroll,
      padding: const EdgeInsets.fromLTRB(18, 8, 18, 24),
      children: [
        for (final message in _messages)
          Align(
            alignment: Alignment.centerRight,
            child: Container(
              margin: const EdgeInsets.only(left: 26, bottom: 10),
              padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 14),
              decoration: BoxDecoration(
                color: colors.primaryContainer,
                borderRadius: BorderRadius.circular(18),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.end,
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (message.image != null)
                    SizedBox(
                      height: 126,
                      width: 160,
                      child: MediaPreview(widget.platform, message.image!),
                    ),
                  if (message.text != null)
                    SelectableText(
                      message.text!,
                      style: TextStyle(color: colors.onPrimaryContainer),
                    ),
                ],
              ),
            ),
          ),
        Text('Your draft', style: theme.textTheme.titleLarge),
        const SizedBox(height: 8),
        TextField(
          controller: _composer,
          readOnly: !editable,
          minLines: 2,
          maxLines: 5,
          keyboardType: TextInputType.multiline,
          textCapitalization: TextCapitalization.sentences,
          onChanged: (text) => setState(() {
            _draftRevision++;
            _draft.edit(text);
          }),
          decoration: InputDecoration(
            hintText: 'Type a message…',
            labelText: _uncertain ? 'Review uncertain transcript' : 'Message',
            border: OutlineInputBorder(borderRadius: BorderRadius.circular(18)),
          ),
        ),
        if (_image != null)
          ListTile(
            leading: SizedBox.square(
              dimension: 42,
              child: MediaPreview(widget.platform, _image!),
            ),
            title: Text(_image!['label'] as String),
            trailing: IconButton(
              tooltip: 'Remove image',
              onPressed: editable ? () => setState(() => _image = null) : null,
              icon: const Icon(Icons.close),
            ),
          ),
        const SizedBox(height: 8),
        if (_notice != null) ...[
          Notice(_notice!, error: _isError),
          const SizedBox(height: 8),
        ],
        if (capturing) ...[
          Notice(_phase!),
          Wrap(
            spacing: 8,
            children: [
              FilledButton(
                onPressed: _phase == 'Processing…' ? null : _stop,
                child: const Text('Stop'),
              ),
              OutlinedButton(onPressed: _cancel, child: const Text('Cancel')),
            ],
          ),
        ] else ...[
          Wrap(
            spacing: 8,
            runSpacing: 4,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              FilledButton.icon(
                style: FilledButton.styleFrom(
                  backgroundColor: mint,
                  foregroundColor: brandGreen,
                ),
                icon: const Icon(Icons.mic_none),
                label: Text(_requesting ? 'Checking…' : 'Dictate'),
                onPressed: editable ? _start : null,
              ),
              FilledButton.tonalIcon(
                icon: const Icon(Icons.arrow_upward),
                label: const Text('Send in demo'),
                onPressed: editable && (hasText || _image != null)
                    ? _send
                    : null,
              ),
            ],
          ),
          Padding(
            padding: const EdgeInsets.only(top: 6),
            child: Text(
              '${languages[widget.preferences.language]} · On-device speech',
              style: theme.textTheme.bodySmall,
            ),
          ),
          if (_tone != null && widget.preferences.expressions) ...[
            const SizedBox(height: 8),
            Panel(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    'May sound ${_tone!.toLowerCase()}',
                    style: theme.textTheme.titleMedium,
                  ),
                  const Text('Experimental delivery estimate'),
                  Wrap(
                    spacing: 8,
                    children: [
                      TextButton(
                        onPressed: () {
                          _setValue(
                            _insertInto(
                              _composer.value,
                              _tone == 'Energetic' ? ' ✨' : ' 🙂',
                            ),
                          );
                          setState(() => _tone = null);
                        },
                        child: const Text('Add emoji'),
                      ),
                      TextButton(
                        onPressed: () {
                          setState(() => _tone = null);
                          _show('Choose an emoji below.');
                        },
                        child: const Text('Change'),
                      ),
                      TextButton(
                        onPressed: () => setState(() => _tone = null),
                        child: const Text('Dismiss'),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ],
          if (hasText || _draft.raw != null)
            Wrap(
              spacing: 5,
              children: [
                TextButton(
                  onPressed: editable && hasText ? _tidy : null,
                  child: const Text('Tidy'),
                ),
                TextButton(
                  onPressed: editable
                      ? () {
                          final text = _draft.undo();
                          if (text != null) {
                            setState(() {
                              _draftRevision++;
                              _composer.value = TextEditingValue(
                                text: text,
                                selection: TextSelection.collapsed(
                                  offset: text.length,
                                ),
                              );
                            });
                          }
                        }
                      : null,
                  child: const Text('Undo'),
                ),
                if (_draft.raw != null)
                  TextButton(
                    onPressed: editable ? () => _edit(_draft.raw!) : null,
                    child: const Text('Raw transcript'),
                  ),
                TextButton(
                  onPressed: editable && hasText ? _findReminder : null,
                  child: const Text('Find reminder'),
                ),
                TextButton(
                  onPressed: editable ? () => setState(_resetDraft) : null,
                  child: const Text('Clear draft'),
                ),
              ],
            ),
          if (hasText)
            Text(
              'Tidy does local spacing and basic English formatting.',
              style: theme.textTheme.bodySmall,
            ),
          const SizedBox(height: 10),
          Wrap(
            children: [
              for (final emoji in widget.preferences.emoji)
                IconButton(
                  tooltip: 'Insert $emoji',
                  onPressed: editable
                      ? () => _setValue(_insertInto(_composer.value, emoji))
                      : null,
                  icon: Text(emoji, style: const TextStyle(fontSize: 20)),
                ),
              IconButton(
                tooltip: 'Add personal image',
                onPressed: editable ? _personalImages : null,
                icon: const Icon(Icons.add_photo_alternate_outlined),
              ),
            ],
          ),
        ],
      ],
    );
  }
}
