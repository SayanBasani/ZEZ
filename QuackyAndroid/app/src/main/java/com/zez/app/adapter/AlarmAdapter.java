package com.zez.app.adapter;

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
import com.zez.app.R;
import com.zez.app.model.AlarmItem;
import com.zez.app.util.AlarmHelper;
import com.zez.app.util.PreferencesHelper;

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
            listener.onSelectionChanged(selectedIds.size(), selectionMode);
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
        AlarmItem item = alarms.get(position);
        Context ctx = holder.itemView.getContext();
        float density = ctx.getResources().getDisplayMetrics().density;

        int accentColor = PreferencesHelper.getAccentColorInt(ctx);
        int borderColor = MaterialColors.getColor(holder.itemView, R.attr.colorThemeBorder, Color.parseColor("#E2E8F0"));
        int mutedColor = MaterialColors.getColor(holder.itemView, R.attr.colorThemeTextMuted, Color.parseColor("#94A3B8"));

        holder.tvTime.setText(item.getFormattedTime12());
        holder.tvAmPm.setText(item.getAmPm());
        holder.tvLabel.setText(item.label != null && !item.label.isEmpty() ? item.label : "Alarm");
        holder.tvDays.setText(item.getDaysDisplay());
        holder.tvRingtone.setText(item.ringtoneTitle != null && !item.ringtoneTitle.isEmpty()
                ? item.ringtoneTitle : "Default Ringtone");
        if (holder.tvJitBadge != null) {
            holder.tvJitBadge.setVisibility(item.isJitMode ? View.VISIBLE : View.GONE);
        }

        if (holder.tvCountdown != null) {
            if (item.isEnabled && !selectionMode) {
                long nextTrigger = AlarmHelper.calculateNextTriggerTime(item);
                holder.tvCountdown.setText(AlarmHelper.formatShortCountdown(nextTrigger, System.currentTimeMillis()));
                holder.tvCountdown.setVisibility(View.VISIBLE);
            } else {
                holder.tvCountdown.setVisibility(View.GONE);
            }
        }

        bindDayDots(holder, item, mutedColor);

        boolean isSelected = selectionMode && selectedIds.contains(item.id);
        if (holder.ivSelectCheck != null) {
            holder.ivSelectCheck.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            holder.ivSelectCheck.setColorFilter(isSelected ? accentColor : mutedColor);
        }
        if (holder.cardRoot != null) {
            if (isSelected) {
                holder.cardRoot.setStrokeColor(accentColor);
                holder.cardRoot.setStrokeWidth((int) (2 * density));
            } else {
                holder.cardRoot.setStrokeColor(borderColor);
                holder.cardRoot.setStrokeWidth((int) density);
            }
        }

        holder.switchAlarm.setOnCheckedChangeListener(null);
        holder.switchAlarm.setChecked(item.isEnabled);
        holder.switchAlarm.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
        holder.switchAlarm.setOnCheckedChangeListener((btn, isChecked) -> {
            if (listener != null) {
                listener.onAlarmToggle(item, isChecked);
            }
        });

        float alpha = item.isEnabled ? 1.0f : 0.48f;
        holder.tvTime.setAlpha(alpha);
        holder.tvAmPm.setAlpha(alpha);
        holder.tvLabel.setAlpha(alpha);
        holder.tvDays.setAlpha(alpha);
        holder.tvRingtone.setAlpha(alpha);
        if (holder.tvJitBadge != null) holder.tvJitBadge.setAlpha(alpha);
        if (holder.layoutDayDots != null) holder.layoutDayDots.setAlpha(alpha);

        holder.itemView.setOnClickListener(v -> {
            if (selectionMode) {
                toggleSelection(item.id);
            } else if (listener != null) {
                listener.onAlarmClick(item);
            }
        });

        holder.itemView.setOnLongClickListener(v -> {
            if (!selectionMode) {
                toggleSelection(item.id);
            } else if (listener != null) {
                listener.onAlarmLongClick(item);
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
            if (alarm.daysOfWeek[i]) {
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

    static class AlarmViewHolder extends RecyclerView.ViewHolder {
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
            tvLabel = itemView.findViewById(R.id.tv_alarm_label);
            tvDays = itemView.findViewById(R.id.tv_alarm_days);
            tvRingtone = itemView.findViewById(R.id.tv_alarm_ringtone);
            tvJitBadge = itemView.findViewById(R.id.tv_alarm_jit_badge);
            tvCountdown = itemView.findViewById(R.id.tv_alarm_countdown);
            layoutDayDots = itemView.findViewById(R.id.layout_alarm_day_dots);
            switchAlarm = itemView.findViewById(R.id.switch_alarm);
            int[] dotIds = {R.id.tv_alarm_d0, R.id.tv_alarm_d1, R.id.tv_alarm_d2, R.id.tv_alarm_d3, R.id.tv_alarm_d4, R.id.tv_alarm_d5, R.id.tv_alarm_d6};
            for (int i = 0; i < 7; i++) dayDots[i] = itemView.findViewById(dotIds[i]);
        }
    }
}
