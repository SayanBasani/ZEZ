package com.zez.manager.alarm;

import android.app.Activity;
import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.zez.manager.MainActivity;
import com.zez.manager.R;
import com.zez.manager.alarm.adapter.AlarmAdapter;
import com.zez.manager.alarm.model.AlarmItem;
import com.zez.manager.alarm.util.AlarmHelper;

import java.util.Calendar;
import java.util.List;

public class AlarmsViewController {

    public static final int RINGTONE_PICKER_REQUEST_CODE = 9010;

    private final MainActivity activity;

    private RecyclerView recyclerAlarms;
    private View layoutAlarmsEmpty;
    private View fabAddAlarm;
    private View layoutAlarmsQuickBar;
    private View layoutAlarmsSelectionBar;
    private TextView tvAlarmsSelCount;
    private TextView tvAlarmsNextCountdown;
    private TextView tvAlarmsSummary;

    private AlarmAdapter alarmAdapter;
    private AlarmItem pendingRingtoneAlarm;
    private TextView pendingRingtoneTextView;

    private boolean bound = false;

    public AlarmsViewController(@NonNull MainActivity activity) {
        this.activity = activity;
    }

    private void ensureBound() {
        if (bound) return;
        android.view.ViewStub stub = activity.findViewById(R.id.stub_alarms);
        if (stub != null) {
            stub.inflate();
        }
        initViews();
        setupListeners();
        bound = true;
    }

    private void initViews() {
        recyclerAlarms = activity.findViewById(R.id.recycler_alarms);
        layoutAlarmsEmpty = activity.findViewById(R.id.layout_alarms_empty);
        fabAddAlarm = activity.findViewById(R.id.fab_add_alarm);
        layoutAlarmsQuickBar = activity.findViewById(R.id.layout_alarms_quick_bar);
        layoutAlarmsSelectionBar = activity.findViewById(R.id.layout_alarms_selection_bar);
        tvAlarmsSelCount = activity.findViewById(R.id.tv_alarms_sel_count);
        tvAlarmsNextCountdown = activity.findViewById(R.id.tv_alarms_next_countdown);
        tvAlarmsSummary = activity.findViewById(R.id.tv_alarms_summary);
    }

    private void setupListeners() {
        View btnEnterAlarmSel = activity.findViewById(R.id.btn_alarms_enter_select);
        View btnAlarmSelClose = activity.findViewById(R.id.btn_alarms_sel_close);
        View btnAlarmSelAll = activity.findViewById(R.id.btn_alarms_sel_all);
        View btnAlarmSelOn = activity.findViewById(R.id.btn_alarms_sel_on);
        View btnAlarmSelOff = activity.findViewById(R.id.btn_alarms_sel_off);
        View btnAlarmSelDelete = activity.findViewById(R.id.btn_alarms_sel_delete);

        alarmAdapter = new AlarmAdapter(new AlarmAdapter.OnAlarmClickListener() {
            @Override
            public void onAlarmClick(AlarmItem alarm) {
                showEditAlarmDialog(alarm);
            }

            @Override
            public void onAlarmToggle(AlarmItem alarm, boolean isEnabled) {
                AlarmHelper.setAlarmEnabled(activity, alarm.id, isEnabled);
                loadAlarmsData();
            }

            @Override
            public void onAlarmLongClick(AlarmItem alarm) {
                if (alarmAdapter != null && !alarmAdapter.isSelectionMode()) {
                    alarmAdapter.toggleSelection(alarm.id);
                }
            }

            @Override
            public void onSelectionChanged(int selectedCount, boolean selectionMode) {
                if (layoutAlarmsSelectionBar != null) {
                    layoutAlarmsSelectionBar.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
                }
                if (layoutAlarmsQuickBar != null) {
                    boolean hasAlarms = alarmAdapter != null && alarmAdapter.getItemCount() > 0;
                    layoutAlarmsQuickBar.setVisibility(!selectionMode && hasAlarms ? View.VISIBLE : View.GONE);
                }
                if (tvAlarmsSelCount != null) {
                    tvAlarmsSelCount.setText(selectedCount + " selected");
                }
            }
        });

        if (recyclerAlarms != null) {
            recyclerAlarms.setLayoutManager(new LinearLayoutManager(activity));
            recyclerAlarms.setAdapter(alarmAdapter);
        }

        if (fabAddAlarm != null) {
            fabAddAlarm.setOnClickListener(v -> {
                AlarmItem newAlarm = new AlarmItem();
                Calendar cal = Calendar.getInstance();
                cal.add(Calendar.MINUTE, 5);
                newAlarm.hour = cal.get(Calendar.HOUR_OF_DAY);
                newAlarm.minute = cal.get(Calendar.MINUTE);
                newAlarm.ringtoneUri = AlarmHelper.getDefaultAlarmRingtoneUri(activity);
                newAlarm.ringtoneTitle = AlarmHelper.getRingtoneTitle(activity, newAlarm.ringtoneUri);
                showEditAlarmDialog(newAlarm);
            });
        }

        if (btnEnterAlarmSel != null) {
            btnEnterAlarmSel.setOnClickListener(v -> {
                if (alarmAdapter != null) alarmAdapter.enterSelectionMode();
            });
        }
        if (btnAlarmSelClose != null) {
            btnAlarmSelClose.setOnClickListener(v -> {
                if (alarmAdapter != null) alarmAdapter.clearSelection();
            });
        }
        if (btnAlarmSelAll != null) {
            btnAlarmSelAll.setOnClickListener(v -> {
                if (alarmAdapter != null) alarmAdapter.toggleSelectAll();
            });
        }
        if (btnAlarmSelOn != null) {
            btnAlarmSelOn.setOnClickListener(v -> {
                if (alarmAdapter == null) return;
                List<Long> sel = alarmAdapter.getSelectedIds();
                if (sel.isEmpty()) {
                    Toast.makeText(activity, "Select alarms first", Toast.LENGTH_SHORT).show();
                    return;
                }
                AlarmHelper.setAlarmsEnabled(activity, sel, true);
                alarmAdapter.clearSelection();
                loadAlarmsData();
                Toast.makeText(activity, "Activated " + sel.size() + " alarm(s)", Toast.LENGTH_SHORT).show();
            });
        }
        if (btnAlarmSelOff != null) {
            btnAlarmSelOff.setOnClickListener(v -> {
                if (alarmAdapter == null) return;
                List<Long> sel = alarmAdapter.getSelectedIds();
                if (sel.isEmpty()) {
                    Toast.makeText(activity, "Select alarms first", Toast.LENGTH_SHORT).show();
                    return;
                }
                AlarmHelper.setAlarmsEnabled(activity, sel, false);
                alarmAdapter.clearSelection();
                loadAlarmsData();
                Toast.makeText(activity, "Turned off " + sel.size() + " alarm(s)", Toast.LENGTH_SHORT).show();
            });
        }
        if (btnAlarmSelDelete != null) {
            btnAlarmSelDelete.setOnClickListener(v -> {
                if (alarmAdapter == null) return;
                List<Long> sel = alarmAdapter.getSelectedIds();
                if (sel.isEmpty()) {
                    Toast.makeText(activity, "Select alarms first", Toast.LENGTH_SHORT).show();
                    return;
                }
                new MaterialAlertDialogBuilder(activity)
                        .setTitle("Delete Alarms")
                        .setMessage("Delete " + sel.size() + " selected alarm(s)?")
                        .setPositiveButton("Delete", (dialog, which) -> {
                            AlarmHelper.deleteAlarms(activity, sel);
                            alarmAdapter.clearSelection();
                            loadAlarmsData();
                            Toast.makeText(activity, "Deleted " + sel.size() + " alarm(s)", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }
    }

    public void loadAlarmsData() {
        ensureBound();
        List<AlarmItem> list = AlarmHelper.getAlarms(activity);
        if (alarmAdapter != null) {
            alarmAdapter.setAlarms(list);
        }
        boolean hasAlarms = (list != null && !list.isEmpty());
        if (layoutAlarmsEmpty != null) {
            layoutAlarmsEmpty.setVisibility(hasAlarms ? View.GONE : View.VISIBLE);
        }
        if (layoutAlarmsQuickBar != null) {
            boolean inSelection = (alarmAdapter != null && alarmAdapter.isSelectionMode());
            layoutAlarmsQuickBar.setVisibility(hasAlarms && !inSelection ? View.VISIBLE : View.GONE);
        }
        updateHeroSummary(list);
    }

    private void updateHeroSummary(List<AlarmItem> list) {
        if (tvAlarmsNextCountdown == null || tvAlarmsSummary == null) return;
        AlarmItem next = AlarmHelper.findNextEnabledAlarm(list);
        if (next != null) {
            long trigger = AlarmHelper.calculateNextTriggerTime(next);
            tvAlarmsNextCountdown.setText(AlarmHelper.formatCountdown(trigger, System.currentTimeMillis()));
            String lbl = (next.label != null && !next.label.isEmpty()) ? next.label : "Alarm";
            tvAlarmsSummary.setText(lbl + " · " + next.getFormattedTime12() + " " + next.getAmPm()
                    + (next.isJitMode ? " · ⚡ JIT" : ""));
        } else if (list == null || list.isEmpty()) {
            tvAlarmsNextCountdown.setText("No alarms set");
            tvAlarmsSummary.setText("Tap + to create your first alarm");
        } else {
            int count = list.size();
            tvAlarmsNextCountdown.setText("All alarms turned off");
            tvAlarmsSummary.setText(count + " saved alarm" + (count == 1 ? "" : "s") + " · Tap any to enable");
        }
    }

    public void showEditAlarmDialog(AlarmItem alarm) {
        View dialogView = activity.getLayoutInflater().inflate(R.layout.dialog_edit_alarm, null);

        TextView tvDialogTitle = dialogView.findViewById(R.id.tv_dialog_title);
        TextView tvEditorCountdown = dialogView.findViewById(R.id.tv_editor_countdown);
        TimePicker timePicker = dialogView.findViewById(R.id.time_picker);
        TextInputEditText etLabel = dialogView.findViewById(R.id.et_alarm_label);
        LinearLayout rowRingtone = dialogView.findViewById(R.id.row_select_ringtone);
        TextView tvSelectedRingtone = dialogView.findViewById(R.id.tv_selected_ringtone);
        SwitchMaterial switchVibrate = dialogView.findViewById(R.id.switch_vibrate);
        SwitchMaterial switchJitMode = dialogView.findViewById(R.id.switch_jit_mode);

        ToggleButton tbSun = dialogView.findViewById(R.id.tb_sun);
        ToggleButton tbMon = dialogView.findViewById(R.id.tb_mon);
        ToggleButton tbTue = dialogView.findViewById(R.id.tb_tue);
        ToggleButton tbWed = dialogView.findViewById(R.id.tb_wed);
        ToggleButton tbThu = dialogView.findViewById(R.id.tb_thu);
        ToggleButton tbFri = dialogView.findViewById(R.id.tb_fri);
        ToggleButton tbSat = dialogView.findViewById(R.id.tb_sat);

        Button btnDelete = dialogView.findViewById(R.id.btn_dialog_delete);
        Button btnCancel = dialogView.findViewById(R.id.btn_dialog_cancel);
        Button btnSave = dialogView.findViewById(R.id.btn_dialog_save);

        boolean isExisting = false;
        List<AlarmItem> existingList = AlarmHelper.getAlarms(activity);
        for (AlarmItem a : existingList) {
            if (a.id == alarm.id) { isExisting = true; break; }
        }

        tvDialogTitle.setText(isExisting ? "Edit Alarm" : "New Alarm");
        if (isExisting) {
            btnDelete.setVisibility(View.VISIBLE);
        }

        setPickerTime(timePicker, alarm.hour, alarm.minute);

        etLabel.setText(alarm.label);
        tvSelectedRingtone.setText(alarm.ringtoneTitle);
        switchVibrate.setChecked(alarm.isVibrate);
        if (switchJitMode != null) {
            switchJitMode.setChecked(alarm.isJitMode);
        }

        ToggleButton[] dayBtns = {tbSun, tbMon, tbTue, tbWed, tbThu, tbFri, tbSat};
        if (alarm.daysOfWeek != null && alarm.daysOfWeek.length == 7) {
            for (int i = 0; i < 7; i++) {
                dayBtns[i].setChecked(alarm.daysOfWeek[i]);
            }
        }

        Runnable refreshEditorCountdown = () -> {
            if (tvEditorCountdown == null) return;
            AlarmItem preview = new AlarmItem();
            preview.hour = getPickerHour(timePicker);
            preview.minute = getPickerMinute(timePicker);
            preview.daysOfWeek = new boolean[]{
                    tbSun.isChecked(), tbMon.isChecked(), tbTue.isChecked(),
                    tbWed.isChecked(), tbThu.isChecked(), tbFri.isChecked(), tbSat.isChecked()
            };
            long ts = AlarmHelper.calculateNextTriggerTime(preview);
            tvEditorCountdown.setText(AlarmHelper.formatCountdown(ts, System.currentTimeMillis()));
        };
        refreshEditorCountdown.run();

        timePicker.setOnTimeChangedListener((view, hourOfDay, minute) -> refreshEditorCountdown.run());
        CompoundButton.OnCheckedChangeListener dayChange = (b, c) -> refreshEditorCountdown.run();
        for (ToggleButton tb : dayBtns) tb.setOnCheckedChangeListener(dayChange);

        wireTimePresets(dialogView, timePicker);
        wireRepeatPresets(dialogView, dayBtns, refreshEditorCountdown);

        pendingRingtoneAlarm = alarm;
        pendingRingtoneTextView = tvSelectedRingtone;

        rowRingtone.setOnClickListener(v -> {
            Intent intent = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER);
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM);
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Alarm Ringtone");
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true);

            Uri currentUri = (alarm.ringtoneUri != null && !alarm.ringtoneUri.isEmpty())
                    ? Uri.parse(alarm.ringtoneUri)
                    : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentUri);
            activity.startActivityForResult(intent, RINGTONE_PICKER_REQUEST_CODE);
        });

        BottomSheetDialog sheet = new BottomSheetDialog(activity);
        sheet.setContentView(dialogView);
        sheet.setOnShowListener(d -> {
            FrameLayout bs = sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bs != null) {
                bs.setBackgroundResource(android.R.color.transparent);
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bs);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
            }
        });

        btnCancel.setOnClickListener(v -> sheet.dismiss());

        btnDelete.setOnClickListener(v -> {
            AlarmHelper.deleteAlarm(activity, alarm.id);
            sheet.dismiss();
            loadAlarmsData();
        });

        btnSave.setOnClickListener(v -> {
            alarm.hour = getPickerHour(timePicker);
            alarm.minute = getPickerMinute(timePicker);
            alarm.label = etLabel.getText() != null && !etLabel.getText().toString().trim().isEmpty()
                    ? etLabel.getText().toString().trim()
                    : "Alarm";
            alarm.isVibrate = switchVibrate.isChecked();
            if (switchJitMode != null) {
                alarm.isJitMode = switchJitMode.isChecked();
            }
            alarm.isEnabled = true;

            alarm.daysOfWeek = new boolean[]{
                    tbSun.isChecked(), tbMon.isChecked(), tbTue.isChecked(),
                    tbWed.isChecked(), tbThu.isChecked(), tbFri.isChecked(), tbSat.isChecked()
            };

            AlarmHelper.addOrUpdateAlarm(activity, alarm);
            sheet.dismiss();
            loadAlarmsData();
        });

        sheet.show();
    }

    private void wireTimePresets(View root, TimePicker timePicker) {
        View p15 = root.findViewById(R.id.btn_preset_15m);
        View p30 = root.findViewById(R.id.btn_preset_30m);
        View p6 = root.findViewById(R.id.btn_preset_6am);
        View p7 = root.findViewById(R.id.btn_preset_7am);
        View p8 = root.findViewById(R.id.btn_preset_8am);
        View p22 = root.findViewById(R.id.btn_preset_10pm);

        if (p15 != null) p15.setOnClickListener(v -> {
            Calendar c = Calendar.getInstance(); c.add(Calendar.MINUTE, 15);
            setPickerTime(timePicker, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        });
        if (p30 != null) p30.setOnClickListener(v -> {
            Calendar c = Calendar.getInstance(); c.add(Calendar.MINUTE, 30);
            setPickerTime(timePicker, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        });
        if (p6 != null) p6.setOnClickListener(v -> setPickerTime(timePicker, 6, 0));
        if (p7 != null) p7.setOnClickListener(v -> setPickerTime(timePicker, 7, 0));
        if (p8 != null) p8.setOnClickListener(v -> setPickerTime(timePicker, 8, 0));
        if (p22 != null) p22.setOnClickListener(v -> setPickerTime(timePicker, 22, 0));
    }

    private void wireRepeatPresets(View root, ToggleButton[] dayBtns, Runnable refresh) {
        View btnOnce = root.findViewById(R.id.btn_days_once);
        View btnWeek = root.findViewById(R.id.btn_days_weekdays);
        View btnDaily = root.findViewById(R.id.btn_days_daily);
        if (btnOnce != null) btnOnce.setOnClickListener(v -> {
            for (ToggleButton tb : dayBtns) tb.setChecked(false);
            refresh.run();
        });
        if (btnWeek != null) btnWeek.setOnClickListener(v -> {
            boolean[] monFri = {false, true, true, true, true, true, false};
            for (int i = 0; i < 7; i++) dayBtns[i].setChecked(monFri[i]);
            refresh.run();
        });
        if (btnDaily != null) btnDaily.setOnClickListener(v -> {
            for (ToggleButton tb : dayBtns) tb.setChecked(true);
            refresh.run();
        });
    }

    private void setPickerTime(TimePicker tp, int hour, int minute) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            tp.setHour(hour);
            tp.setMinute(minute);
        } else {
            tp.setCurrentHour(hour);
            tp.setCurrentMinute(minute);
        }
    }

    private int getPickerHour(TimePicker tp) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? tp.getHour() : tp.getCurrentHour();
    }

    private int getPickerMinute(TimePicker tp) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? tp.getMinute() : tp.getCurrentMinute();
    }

    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (!bound) return;
        if (requestCode == RINGTONE_PICKER_REQUEST_CODE && resultCode == Activity.RESULT_OK && data != null) {
            Uri uri = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            if (pendingRingtoneAlarm != null) {
                if (uri != null) {
                    pendingRingtoneAlarm.ringtoneUri = uri.toString();
                    pendingRingtoneAlarm.ringtoneTitle = AlarmHelper.getRingtoneTitle(activity, uri.toString());
                } else {
                    pendingRingtoneAlarm.ringtoneUri = "";
                    pendingRingtoneAlarm.ringtoneTitle = "Silent";
                }
                if (pendingRingtoneTextView != null) {
                    pendingRingtoneTextView.setText(pendingRingtoneAlarm.ringtoneTitle);
                }
            }
        }
    }

    public boolean onBackPressed() {
        if (!bound) return false;
        if (alarmAdapter != null && alarmAdapter.isSelectionMode()) {
            alarmAdapter.clearSelection();
            return true;
        }
        return false;
    }

    public void onResume() {
        if (!bound) return;
        loadAlarmsData();
        AlarmHelper.syncWithBackend(activity, this::loadAlarmsData);
    }
}
