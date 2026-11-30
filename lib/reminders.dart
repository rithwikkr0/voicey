import 'dart:async';

import 'package:flutter/material.dart';

import 'design.dart';
import 'platform.dart';

DateTime? _date(Object? date) =>
    date is String ? DateTime.tryParse(date) : null;

TimeOfDay? _time(Object? time) {
  if (time is! String) return null;
  final parts = time.split(':');
  if (parts.length < 2) return null;
  final hour = int.tryParse(parts[0]);
  final minute = int.tryParse(parts[1]);
  if (hour == null ||
      minute == null ||
      hour < 0 ||
      hour > 23 ||
      minute < 0 ||
      minute > 59) {
    return null;
  }
  return TimeOfDay(hour: hour, minute: minute);
}

String _formatDate(BuildContext context, DateTime date) =>
    MaterialLocalizations.of(context).formatMediumDate(date);

Future<bool> editReminder(
  BuildContext context,
  VoicePlatform platform, {
  RowData? item,
  RowData? proposal,
}) async =>
    await showModalBottomSheet<bool>(
      context: context,
      useSafeArea: true,
      isScrollControlled: true,
      builder: (_) => _ReminderEditor(platform, item: item, proposal: proposal),
    ) ??
    false;

class _ReminderEditor extends StatefulWidget {
  const _ReminderEditor(this.platform, {this.item, this.proposal});
  final VoicePlatform platform;
  final RowData? item;
  final RowData? proposal;
  @override
  State<_ReminderEditor> createState() => _ReminderEditorState();
}

class _ReminderEditorState extends State<_ReminderEditor> {
  late final _task = TextEditingController(
    text: (widget.item ?? widget.proposal)?['task'] as String?,
  );
  late DateTime? _day = _date((widget.item ?? widget.proposal)?['date']);
  late TimeOfDay? _clock = _time((widget.item ?? widget.proposal)?['time']);
  bool _saving = false;
  String? _problem;

  @override
  void dispose() {
    _task.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    final now = DateTime.now();
    final error =
        widget.item?['complete'] == true &&
            _task.text.trim().isNotEmpty &&
            _day != null &&
            _clock != null
        ? null
        : reminderIssue(_task.text, _day, _clock?.hour, _clock?.minute, now);
    setState(() {
      _problem = error;
      _saving = error == null;
    });
    if (error != null) return;
    try {
      await widget.platform.run('saveReminder', {
        'id': widget.item?['id'],
        'task': _task.text.trim(),
        'date': calendarDate(_day!),
        'time':
            '${_clock!.hour.toString().padLeft(2, '0')}:${_clock!.minute.toString().padLeft(2, '0')}',
      });
      if (mounted) Navigator.pop(context, true);
    } catch (error) {
      if (mounted) {
        setState(() {
          _problem = issue(error);
          _saving = false;
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) => Padding(
    padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
    child: SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(22, 24, 22, 28),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(
            widget.item != null
                ? 'Edit reminder'
                : widget.proposal != null
                ? 'Confirm reminder'
                : 'New reminder',
            style: Theme.of(context).textTheme.headlineSmall,
          ),
          const SizedBox(height: 8),
          if (widget.proposal != null)
            const Text(
              'Review the task and confirm the date and time. Fill in anything the draft left unclear.',
            ),
          const SizedBox(height: 12),
          TextField(
            controller: _task,
            maxLength: 300,
            minLines: 1,
            maxLines: 3,
            decoration: const InputDecoration(labelText: 'Task'),
          ),
          OutlinedButton.icon(
            icon: const Icon(Icons.calendar_today_outlined),
            label: Text(
              _day == null ? 'Choose date' : _formatDate(context, _day!),
            ),
            onPressed: _saving
                ? null
                : () async {
                    final now = DateUtils.dateOnly(DateTime.now());
                    final last = DateTime(now.year + 10, 12, 31);
                    final initial = _day;
                    final first =
                        widget.item?['complete'] == true &&
                            initial != null &&
                            initial.isBefore(now)
                        ? initial
                        : now;
                    final day = await showDatePicker(
                      context: context,
                      firstDate: first,
                      lastDate: last,
                      initialDate:
                          initial == null ||
                              initial.isBefore(first) ||
                              initial.isAfter(last)
                          ? now
                          : initial,
                    );
                    if (mounted && day != null) setState(() => _day = day);
                  },
          ),
          OutlinedButton.icon(
            icon: const Icon(Icons.schedule),
            label: Text(
              _clock == null ? 'Choose time' : _clock!.format(context),
            ),
            onPressed: _saving
                ? null
                : () async {
                    final time = await showTimePicker(
                      context: context,
                      initialTime: _clock ?? TimeOfDay.now(),
                    );
                    if (mounted && time != null) setState(() => _clock = time);
                  },
          ),
          if (_problem != null) ...[
            const SizedBox(height: 8),
            Notice(_problem!, error: true),
          ],
          const SizedBox(height: 12),
          FilledButton(
            onPressed: _saving ? null : _save,
            child: Text(_saving ? 'Saving…' : 'Save reminder'),
          ),
          TextButton(
            onPressed: _saving ? null : () => Navigator.pop(context, false),
            child: const Text('Cancel'),
          ),
        ],
      ),
    ),
  );
}

class RemindersPage extends StatefulWidget {
  const RemindersPage(
    this.platform, {
    super.key,
    required this.active,
    required this.onNew,
    required this.onEdit,
  });
  final VoicePlatform platform;
  final bool active;
  final VoidCallback onNew;
  final void Function(RowData) onEdit;
  @override
  State<RemindersPage> createState() => RemindersPageState();
}

class RemindersPageState extends State<RemindersPage>
    with WidgetsBindingObserver {
  late Future<List<RowData>> _list = widget.platform.records('reminders');
  Timer? _clock;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _clock = Timer.periodic(const Duration(seconds: 20), (_) {
      if (mounted && widget.active) refresh();
    });
  }

  @override
  void didUpdateWidget(RemindersPage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.active && !oldWidget.active) refresh();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (widget.active && state == AppLifecycleState.resumed) refresh();
  }

  @override
  void dispose() {
    _clock?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  void refresh() {
    if (!mounted) return;
    final next = widget.platform.records('reminders');
    setState(() {
      _list = next;
    });
  }

  @override
  Widget build(BuildContext context) => FutureBuilder<List<RowData>>(
    future: _list,
    builder: (context, snapshot) {
      final rows = snapshot.data ?? [];
      final now = DateTime.now().millisecondsSinceEpoch;
      final groups = {
        'Upcoming': rows.where(
          (row) => row['complete'] != true && (row['epoch'] as int) > now,
        ),
        'Missed': rows.where(
          (row) => row['complete'] != true && (row['epoch'] as int) <= now,
        ),
        'Completed': rows.where((row) => row['complete'] == true),
      };
      return ListView(
        padding: const EdgeInsets.fromLTRB(18, 12, 18, 24),
        children: [
          FilledButton.icon(
            onPressed: widget.onNew,
            icon: const Icon(Icons.add),
            label: const Text('New reminder'),
          ),
          const SizedBox(height: 16),
          const Notice(
            'Android may deliver local notifications after the chosen time to save battery.',
          ),
          const SizedBox(height: 16),
          if (snapshot.hasError) ...[
            const Notice('Could not load reminders.', error: true),
            TextButton(onPressed: refresh, child: const Text('Try again')),
          ] else if (!snapshot.hasData)
            const Center(child: CircularProgressIndicator())
          else
            for (final group in groups.entries)
              Section(
                group.key,
                Panel(
                  child: group.value.isEmpty
                      ? Text(switch (group.key) {
                          'Upcoming' => 'No upcoming reminders.',
                          'Missed' => 'No missed reminders.',
                          _ => 'No completed reminders.',
                        })
                      : Column(
                          children: [
                            for (final item in group.value)
                              ListTile(
                                contentPadding: EdgeInsets.zero,
                                title: Text(item['task'] as String),
                                subtitle: Text(
                                  '${_formatDate(context, _date(item['date'])!)} · ${_time(item['time'])!.format(context)}',
                                ),
                                trailing: PopupMenuButton<String>(
                                  tooltip: 'Reminder actions',
                                  onSelected: (action) =>
                                      runSafely(context, () async {
                                        if (action == 'edit') {
                                          widget.onEdit(item);
                                          return;
                                        }
                                        await widget.platform.run(
                                          'reminderAction',
                                          {'id': item['id'], 'action': action},
                                        );
                                        refresh();
                                      }),
                                  itemBuilder: (_) => [
                                    if (item['complete'] != true) ...[
                                      const PopupMenuItem(
                                        value: 'done',
                                        child: Text('Done'),
                                      ),
                                      const PopupMenuItem(
                                        value: 'snooze',
                                        child: Text('Snooze 10 min'),
                                      ),
                                    ],
                                    const PopupMenuItem(
                                      value: 'edit',
                                      child: Text('Edit'),
                                    ),
                                    const PopupMenuItem(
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
  );
}
