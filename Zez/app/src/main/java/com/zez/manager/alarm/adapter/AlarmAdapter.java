package com.zez.manager.alarm.adapter;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.zez.manager.R;
import com.zez.manager.alarm.model.AlarmItem;
import com.zez.manager.alarm.util.AlarmHelper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class AlarmAdapter extends RecyclerView.Adapter<AlarmAdapter.AlarmViewHolder> {

    public interface OnAlarmClickListener {
        void onAlarmClick(AlarmItem alarm);
        void onAlarmToggle(AlarmItem alarm, boolean isEnabled);
        void onAlarmLongClick(AlarmItem alarm);
        default void onSelectionChanged(int selectedCount, boolean selectionMode) {}
    }

    private List<AlarmItem> alarms = new ArrayList<>();
    private final OnAlarmClickListener listener;
    private final Set<Long> selectedIds = new LinkedHashSet<>();
    private boolean selectionMode = false;

    public AlarmAdapter(OnAlarmClickListener listener) {
        this.listener = listener;
    }

    public void setAlarms(List<AlarmItem> list) {
        this.alarms = (list != null) ? list : new ArrayList<>();
        Set<Long> validIds = new LinkedHashSet<>();
        for (AlarmItem a : this.alarms) {
            if (selectedIds.contains(a.id)) {
                validIds.add(a.id);
            }
        }
        selectedIds.clear();
        selectedIds.addAll(validIds);
        notifyDataSetChanged();
        if (listener != null) {
            listener.onSelectionChanged(selectedIds.size(), selectionMode);
        }
    }

    public boolean isSelectionMode() {
        return selectionMode;
    }

    public void enterSelectionMode() {
        selectionMode = true;
        notifyDataSetChanged();
        if (listener != null) {
            listener.onSelectionChanged(selectedIds.size(), true);
        }
    }

    public void clearSelection() {
        selectionMode = false;
        selectedIds.clear();
        notifyDataSetChanged();
        if (listener != null) {
            listener.onSelectionChanged(0, false);
        }
    }

    public void toggleSelectAll() {
        selectionMode = true;
        if (selectedIds.size() >= alarms.size() && !alarms.isEmpty()) {
            selectedIds.clear();
        } else {
            selectedIds.clear();
            for (AlarmItem a : alarms) {
                selectedIds.add(a.id);
            }
        }
        notifyDataSetChanged();
        if (listener != null) {
            listener.onSelectionChanged(selectedIds.size(), true);
        }
    }

    public List<Long> getSelectedIds() {
        return new ArrayList<>(selectedIds);
    }

    public void toggleSelection(long id) {
        selectionMode = true;
        if (selectedIds.contains(id)) {
            selectedIds.remove(id);
        } else {
            selectedIds.add(id);
        }
        notifyDataSetChanged();
        if (listener != null) {
            listener.onSelectionChanged(selectedIds.size(), true);
        }
    }

    @NonNull
    @Override
    public AlarmViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_alarm, parent, false);
        return new AlarmViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull AlarmViewHolder holder, int position) {
        AlarmItem alarm = alarms.get(position);
        Context ctx = holder.itemView.getContext();
        float density = ctx.getResources().getDisplayMetrics().density;

        int primaryColor = MaterialColors.getColor(holder.itemView, R.attr.colorThemePrimary, Color.parseColor("#2563EB"));
        int borderColor = MaterialColors.getColor(holder.itemView, R.attr.colorThemeBorder, Color.parseColor("#E2E8F0"));
        int mutedColor = MaterialColors.getColor(holder.itemView, R.attr.colorThemeTextMuted, Color.parseColor("#94A3B8"));

        holder.tvTime.setText(alarm.getFormattedTime12());
        holder.tvAmPm.setText(alarm.getAmPm());
        holder.tvLabel.setText(alarm.label != null && !alarm.label.isEmpty() ? alarm.label : "Alarm");
        holder.tvDays.setText(alarm.getDaysDisplay());
        holder.tvRingtone.setText(alarm.ringtoneTitle != null && !alarm.ringtoneTitle.isEmpty()
                ? alarm.ringtoneTitle : "Default Ringtone");

        if (holder.tvJitBadge != null) {
            holder.tvJitBadge.setVisibility(alarm.isJitMode ? View.VISIBLE : View.GONE);
        }

        if (holder.tvCountdown != null) {
            if (alarm.isEnabled && !selectionMode) {
                long nextTrigger = AlarmHelper.calculateNextTriggerTime(alarm);
                holder.tvCountdown.setText(AlarmHelper.formatShortCountdown(nextTrigger, System.currentTimeMillis()));
                holder.tvCountdown.setVisibility(View.VISIBLE);
            } else {
                holder.tvCountdown.setVisibility(View.GONE);
            }
        }

        bindDayDots(holder, alarm, mutedColor);

        holder.switchAlarm.setOnCheckedChangeListener(null);
        holder.switchAlarm.setChecked(alarm.isEnabled);

        float alpha = alarm.isEnabled ? 1.0f : 0.48f;
        holder.tvTime.setAlpha(alpha);
        holder.tvAmPm.setAlpha(alpha);
        holder.tvLabel.setAlpha(alpha);
        holder.tvDays.setAlpha(alpha);
        holder.tvRingtone.setAlpha(alpha);
        if (holder.layoutDayDots != null) holder.layoutDayDots.setAlpha(alpha);

        boolean isSelected = selectedIds.contains(alarm.id);
        if (selectionMode) {
            holder.ivSelectCheck.setVisibility(View.VISIBLE);
            holder.switchAlarm.setVisibility(View.GONE);
            if (isSelected) {
                holder.ivSelectCheck.setColorFilter(primaryColor);
                holder.cardRoot.setStrokeColor(primaryColor);
                holder.cardRoot.setStrokeWidth((int) (2 * density));
            } else {
                holder.ivSelectCheck.setColorFilter(mutedColor);
                holder.cardRoot.setStrokeColor(borderColor);
                holder.cardRoot.setStrokeWidth((int) density);
            }
        } else {
            holder.ivSelectCheck.setVisibility(View.GONE);
            holder.switchAlarm.setVisibility(View.VISIBLE);
            holder.cardRoot.setStrokeColor(borderColor);
            holder.cardRoot.setStrokeWidth((int) density);
        }

        holder.switchAlarm.setOnCheckedChangeListener((buttonView, isChecked) -> {
            alarm.isEnabled = isChecked;
            float newAlpha = isChecked ? 1.0f : 0.48f;
            holder.tvTime.setAlpha(newAlpha);
            holder.tvAmPm.setAlpha(newAlpha);
            holder.tvLabel.setAlpha(newAlpha);
            holder.tvDays.setAlpha(newAlpha);
            holder.tvRingtone.setAlpha(newAlpha);
            if (holder.layoutDayDots != null) holder.layoutDayDots.setAlpha(newAlpha);
            if (holder.tvCountdown != null) {
                if (isChecked) {
                    holder.tvCountdown.setText(AlarmHelper.formatShortCountdown(
                            AlarmHelper.calculateNextTriggerTime(alarm), System.currentTimeMillis()));
                    holder.tvCountdown.setVisibility(View.VISIBLE);
                } else {
                    holder.tvCountdown.setVisibility(View.GONE);
                }
            }
            if (listener != null) {
                listener.onAlarmToggle(alarm, isChecked);
            }
        });

        holder.itemView.setOnClickListener(v -> {
            if (selectionMode) {
                toggleSelection(alarm.id);
            } else if (listener != null) {
                listener.onAlarmClick(alarm);
            }
        });

        holder.itemView.setOnLongClickListener(v -> {
            if (listener != null) {
                listener.onAlarmLongClick(alarm);
            }
            return true;
        });
    }

    private void bindDayDots(AlarmViewHolder holder, AlarmItem alarm, int mutedColor) {
        if (holder.layoutDayDots == null || holder.dayDots == null) return;
        boolean anyDay = false;
        if (alarm.daysOfWeek != null && alarm.daysOfWeek.length == 7) {
            for (boolean d : alarm.daysOfWeek) {
                if (d) { anyDay = true; break; }
            }
        }
        if (!anyDay) {
            holder.layoutDayDots.setVisibility(View.GONE);
            holder.tvDays.setVisibility(View.VISIBLE);
            return;
        }
        holder.layoutDayDots.setVisibility(View.VISIBLE);
        holder.tvDays.setVisibility(View.GONE);
        for (int i = 0; i < 7; i++) {
            TextView dot = holder.dayDots[i];
            if (dot == null) continue;
            boolean active = alarm.daysOfWeek[i];
            if (active) {
                dot.setBackgroundResource(R.drawable.bg_circle_primary);
                dot.setTextColor(Color.WHITE);
            } else {
                dot.setBackgroundResource(R.drawable.bg_pill_unselected);
                dot.setTextColor(mutedColor);
            }
        }
    }

    @Override
    public int getItemCount() {
        return alarms.size();
    }

    public static class AlarmViewHolder extends RecyclerView.ViewHolder {
        MaterialCardView cardRoot;
        ImageView ivSelectCheck;
        TextView tvTime, tvAmPm, tvLabel, tvDays, tvRingtone, tvJitBadge, tvCountdown;
        View layoutDayDots;
        TextView[] dayDots = new TextView[7];
        SwitchMaterial switchAlarm;

        public AlarmViewHolder(@NonNull View itemView) {
            super(itemView);
            cardRoot = itemView.findViewById(R.id.card_alarm_root);
            ivSelectCheck = itemView.findViewById(R.id.iv_alarm_select_check);
            tvTime = itemView.findViewById(R.id.tv_alarm_time);
            tvAmPm = itemView.findViewById(R.id.tv_alarm_ampm);
            switchAlarm = itemView.findViewById(R.id.switch_alarm);
            tvLabel = itemView.findViewById(R.id.tv_alarm_label);
            tvDays = itemView.findViewById(R.id.tv_alarm_days);
            tvRingtone = itemView.findViewById(R.id.tv_alarm_ringtone);
            tvJitBadge = itemView.findViewById(R.id.tv_alarm_jit_badge);
            tvCountdown = itemView.findViewById(R.id.tv_alarm_countdown);
            layoutDayDots = itemView.findViewById(R.id.layout_alarm_day_dots);
            int[] dotIds = {R.id.tv_alarm_d0, R.id.tv_alarm_d1, R.id.tv_alarm_d2, R.id.tv_alarm_d3, R.id.tv_alarm_d4, R.id.tv_alarm_d5, R.id.tv_alarm_d6};
            for (int i = 0; i < 7; i++) dayDots[i] = itemView.findViewById(dotIds[i]);
        }
    }
}
