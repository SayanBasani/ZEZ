package com.zez.manager.alarm.util;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.zez.manager.MainActivity;
import com.zez.manager.alarm.model.AlarmItem;
import com.zez.manager.alarm.receiver.AlarmReceiver;
import com.zez.manager.util.ApiClient;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

public class AlarmHelper {
    private static final String TAG = "AlarmHelper";
    private static final String PREF_ALARMS = "zez_alarms_pref";
    private static final String KEY_ALARM_LIST = "alarm_list_json";
    private static final String KEY_DELETED_ALARM_IDS = "deleted_alarm_ids_json";
    private static final Gson gson = new Gson();

    public static synchronized List<Long> getDeletedAlarmIdsList(Context context) {
        if (context == null) return new ArrayList<>();
        SharedPreferences prefs = context.getSharedPreferences(PREF_ALARMS, Context.MODE_PRIVATE);
        String json = prefs.getString(KEY_DELETED_ALARM_IDS, null);
        if (json == null || json.trim().isEmpty()) return new ArrayList<>();
        try {
            Type type = new TypeToken<List<Long>>() {}.getType();
            List<Long> list = gson.fromJson(json, type);
            return list != null ? list : new ArrayList<>();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static synchronized void saveDeletedAlarmIdsList(Context context, List<Long> ids) {
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(PREF_ALARMS, Context.MODE_PRIVATE);
        List<Long> trimmed = new ArrayList<>();
        if (ids != null) {
            int start = Math.max(0, ids.size() - 300);
            for (int i = start; i < ids.size(); i++) {
                Long v = ids.get(i);
                if (v != null && v > 0 && !trimmed.contains(v)) {
                    trimmed.add(v);
                }
            }
        }
        prefs.edit().putString(KEY_DELETED_ALARM_IDS, gson.toJson(trimmed)).apply();
    }

    private static synchronized void markAlarmsDeletedLocally(Context context, List<Long> ids) {
        if (context == null || ids == null || ids.isEmpty()) return;
        List<Long> existing = getDeletedAlarmIdsList(context);
        for (Long id : ids) {
            if (id != null && id > 0 && !existing.contains(id)) {
                existing.add(id);
            }
        }
        saveDeletedAlarmIdsList(context, existing);
    }

    private static synchronized void unmarkAlarmDeletedLocally(Context context, long id) {
        if (context == null || id <= 0) return;
        List<Long> existing = getDeletedAlarmIdsList(context);
        if (existing.remove(Long.valueOf(id))) {
            saveDeletedAlarmIdsList(context, existing);
        }
    }

    public static List<AlarmItem> getAlarms(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_ALARMS, Context.MODE_PRIVATE);
        String json = prefs.getString(KEY_ALARM_LIST, null);
        if (json == null || json.trim().isEmpty()) {
            List<AlarmItem> defaults = createDefaultAlarms(context);
            saveAlarms(context, defaults);
            return defaults;
        }

        try {
            Type type = new TypeToken<List<AlarmItem>>() {}.getType();
            List<AlarmItem> list = gson.fromJson(json, type);
            if (list == null) list = new ArrayList<>();
            return list;
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse alarms json", e);
            return new ArrayList<>();
        }
    }

    private static List<AlarmItem> createDefaultAlarms(Context context) {
        List<AlarmItem> list = new ArrayList<>();
        String defRingtoneUri = getDefaultAlarmRingtoneUri(context);
        String defRingtoneTitle = getRingtoneTitle(context, defRingtoneUri);

        AlarmItem a1 = new AlarmItem(
                System.currentTimeMillis(),
                7, 0,
                "Morning Alarm",
                true,
                true,
                defRingtoneUri,
                defRingtoneTitle,
                new boolean[]{false, true, true, true, true, true, false}
        );
        list.add(a1);
        return list;
    }

    public static void saveAlarms(Context context, List<AlarmItem> alarms) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_ALARMS, Context.MODE_PRIVATE);
        String json = gson.toJson(alarms);
        prefs.edit().putString(KEY_ALARM_LIST, json).apply();
    }

    public static void addOrUpdateAlarm(Context context, AlarmItem item) {
        unmarkAlarmDeletedLocally(context, item.id);
        List<AlarmItem> list = getAlarms(context);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == item.id) {
                list.set(i, item);
                found = true;
                break;
            }
        }
        if (!found) {
            list.add(item);
        }
        saveAlarms(context, list);

        if (item.isEnabled) {
            scheduleAlarm(context, item);
        } else {
            cancelAlarm(context, item);
        }
        syncWithBackend(context, null);
    }

    public static void deleteAlarm(Context context, long alarmId) {
        deleteAlarms(context, Collections.singletonList(alarmId));
    }

    public static void deleteAlarms(Context context, List<Long> alarmIds) {
        if (context == null || alarmIds == null || alarmIds.isEmpty()) return;
        markAlarmsDeletedLocally(context, alarmIds);

        List<AlarmItem> list = getAlarms(context);
        for (int i = list.size() - 1; i >= 0; i--) {
            AlarmItem candidate = list.get(i);
            if (alarmIds.contains(candidate.id)) {
                list.remove(i);
                cancelAlarm(context, candidate);
                cancelJitRepeat(context, candidate.id);
            }
        }
        saveAlarms(context, list);
        syncWithBackend(context, null);
    }

    public static void setAlarmEnabled(Context context, long alarmId, boolean enabled) {
        setAlarmsEnabled(context, Collections.singletonList(alarmId), enabled);
    }

    public static void setAlarmsEnabled(Context context, List<Long> alarmIds, boolean enabled) {
        if (context == null || alarmIds == null || alarmIds.isEmpty()) return;
        List<AlarmItem> list = getAlarms(context);
        for (AlarmItem item : list) {
            if (alarmIds.contains(item.id)) {
                item.isEnabled = enabled;
                if (enabled) {
                    scheduleAlarm(context, item);
                } else {
                    cancelAlarm(context, item);
                    cancelJitRepeat(context, item.id);
                }
            }
        }
        saveAlarms(context, list);
        syncWithBackend(context, null);
    }

    public static void scheduleAlarm(Context context, AlarmItem item) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        long triggerTime = calculateNextTriggerTime(item);

        Intent intent = new Intent(context, AlarmReceiver.class);
        intent.setAction(AlarmReceiver.ACTION_FIRE_ALARM);
        intent.putExtra(AlarmReceiver.EXTRA_ALARM_ID, item.id);
        intent.putExtra(AlarmReceiver.EXTRA_ALARM_LABEL, item.label);
        intent.putExtra(AlarmReceiver.EXTRA_RINGTONE_URI, item.ringtoneUri);
        intent.putExtra(AlarmReceiver.EXTRA_VIBRATE, item.isVibrate);
        intent.putExtra(AlarmReceiver.EXTRA_IS_JIT_MODE, item.isJitMode);

        PendingIntent pi = PendingIntent.getBroadcast(
                context,
                (int) (item.id % Integer.MAX_VALUE),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent showIntent = new Intent(context, MainActivity.class);
        showIntent.putExtra("extra_open_tab", com.zez.manager.R.id.nav_alarms);
        PendingIntent showPendingIntent = PendingIntent.getActivity(
                context,
                (int) (item.id % Integer.MAX_VALUE) + 100000,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                AlarmManager.AlarmClockInfo clockInfo = new AlarmManager.AlarmClockInfo(triggerTime, showPendingIntent);
                am.setAlarmClock(clockInfo, pi);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerTime, pi);
            }
            Log.d(TAG, "Scheduled alarm ID: " + item.id + " for timestamp: " + triggerTime);
        } catch (SecurityException se) {
            Log.w(TAG, "Exact alarm permission missing, fallback to setAndAllowWhileIdle/set: " + se.getMessage());
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pi);
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, triggerTime, pi);
                }
            } catch (Exception ignored) {}
        }
    }

    public static void cancelAlarm(Context context, AlarmItem item) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        Intent intent = new Intent(context, AlarmReceiver.class);
        intent.setAction(AlarmReceiver.ACTION_FIRE_ALARM);
        PendingIntent pi = PendingIntent.getBroadcast(
                context,
                (int) (item.id % Integer.MAX_VALUE),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        am.cancel(pi);
        Log.d(TAG, "Cancelled alarm ID: " + item.id);
    }

    public static void rescheduleAllAlarms(Context context) {
        List<AlarmItem> list = getAlarms(context);
        for (AlarmItem item : list) {
            if (item.isEnabled) {
                scheduleAlarm(context, item);
            }
        }
    }

    public static long calculateNextTriggerTime(AlarmItem item) {
        Calendar now = Calendar.getInstance();
        Calendar target = Calendar.getInstance();
        target.set(Calendar.HOUR_OF_DAY, item.hour);
        target.set(Calendar.MINUTE, item.minute);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);

        boolean hasRepeatingDays = false;
        if (item.daysOfWeek != null) {
            for (boolean d : item.daysOfWeek) {
                if (d) { hasRepeatingDays = true; break; }
            }
        }

        if (!hasRepeatingDays) {
            // Once alarm: if today's time has passed, fire tomorrow
            if (target.before(now) || target.equals(now)) {
                target.add(Calendar.DAY_OF_YEAR, 1);
            }
            return target.getTimeInMillis();
        }

        // Repeating on specific days
        for (int i = 0; i < 7; i++) {
            int dayOfWeekCalendar = target.get(Calendar.DAY_OF_WEEK);
            int dayIndex = dayOfWeekCalendar - 1; // 0=Sun .. 6=Sat

            if (item.daysOfWeek[dayIndex] && target.after(now)) {
                return target.getTimeInMillis();
            }
            target.add(Calendar.DAY_OF_YEAR, 1);
        }

        return target.getTimeInMillis();
    }

    /**
     * Finds the enabled alarm scheduled to ring soonest, or null if all alarms are disabled.
     */
    public static AlarmItem findNextEnabledAlarm(List<AlarmItem> alarms) {
        if (alarms == null || alarms.isEmpty()) return null;
        AlarmItem earliest = null;
        long earliestTs = Long.MAX_VALUE;
        for (AlarmItem item : alarms) {
            if (item != null && item.isEnabled) {
                long ts = calculateNextTriggerTime(item);
                if (ts < earliestTs) {
                    earliestTs = ts;
                    earliest = item;
                }
            }
        }
        return earliest;
    }

    /**
     * Formats duration until trigger into a readable countdown such as "Rings in 5 hr 18 min".
     */
    public static String formatCountdown(long triggerAtMillis, long nowMillis) {
        long diffMin = Math.max(0L, (triggerAtMillis - nowMillis + 59_999L) / 60_000L);
        if (diffMin <= 1L) return "Rings in less than 1 min";
        long days = diffMin / (24 * 60);
        long hours = (diffMin % (24 * 60)) / 60;
        long mins = diffMin % 60;
        if (days > 0) {
            return hours > 0
                    ? String.format(java.util.Locale.US, "Rings in %d d %d hr", days, hours)
                    : String.format(java.util.Locale.US, "Rings in %d day%s", days, days == 1 ? "" : "s");
        }
        if (hours > 0 && mins > 0) {
            return String.format(java.util.Locale.US, "Rings in %d hr %d min", hours, mins);
        } else if (hours > 0) {
            return String.format(java.util.Locale.US, "Rings in %d hr", hours);
        } else {
            return String.format(java.util.Locale.US, "Rings in %d min", mins);
        }
    }

    /**
     * Compact countdown pill label such as "5h 18m" or "<1m".
     */
    public static String formatShortCountdown(long triggerAtMillis, long nowMillis) {
        long diffMin = Math.max(0L, (triggerAtMillis - nowMillis + 59_999L) / 60_000L);
        if (diffMin <= 1L) return "<1m";
        long days = diffMin / (24 * 60);
        long hours = (diffMin % (24 * 60)) / 60;
        long mins = diffMin % 60;
        if (days > 0) return days + "d " + hours + "h";
        if (hours > 0) return hours + "h " + mins + "m";
        return mins + "m";
    }

    public static String getDefaultAlarmRingtoneUri(Context context) {
        Uri alert = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (alert == null) {
            alert = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        }
        if (alert == null) {
            alert = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        }
        return alert != null ? alert.toString() : "";
    }

    public static String getRingtoneTitle(Context context, String uriStr) {
        if (uriStr == null || uriStr.trim().isEmpty()) {
            return "Default Alarm Ringtone";
        }
        try {
            Uri uri = Uri.parse(uriStr);
            Ringtone r = RingtoneManager.getRingtone(context, uri);
            if (r != null) {
                String title = r.getTitle(context);
                if (title != null && !title.isEmpty()) {
                    return title;
                }
            }
        } catch (Exception ignored) {}
        return "System Ringtone";
    }

    public static void scheduleJitRepeat(Context context, long alarmId, String label, String ringtoneUri, boolean isVibrate) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        long nextTrigger = System.currentTimeMillis() + 60 * 1000; // repeat in 1 minute

        Intent intent = new Intent(context, AlarmReceiver.class);
        intent.setAction(AlarmReceiver.ACTION_FIRE_ALARM);
        intent.putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId);
        intent.putExtra(AlarmReceiver.EXTRA_ALARM_LABEL, label);
        intent.putExtra(AlarmReceiver.EXTRA_RINGTONE_URI, ringtoneUri);
        intent.putExtra(AlarmReceiver.EXTRA_VIBRATE, isVibrate);
        intent.putExtra(AlarmReceiver.EXTRA_IS_JIT_MODE, true);

        PendingIntent pi = PendingIntent.getBroadcast(
                context,
                (int) ((alarmId + 9999) % Integer.MAX_VALUE),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTrigger, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, nextTrigger, pi);
            }
            Log.d(TAG, "Scheduled Jit mode repeat for alarm: " + alarmId + " in 60s");
        } catch (SecurityException se) {
            am.set(AlarmManager.RTC_WAKEUP, nextTrigger, pi);
        }
    }

    public static void cancelJitRepeat(Context context, long alarmId) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        Intent intent = new Intent(context, AlarmReceiver.class);
        intent.setAction(AlarmReceiver.ACTION_FIRE_ALARM);
        PendingIntent pi = PendingIntent.getBroadcast(
                context,
                (int) ((alarmId + 9999) % Integer.MAX_VALUE),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        am.cancel(pi);
        Log.d(TAG, "Cancelled Jit mode repeat for alarm: " + alarmId);
    }

    public static final String ACTION_SYNC_ALARMS = "com.zez.manager.ACTION_SYNC_ALARMS";
    private static final int PERIODIC_SYNC_REQUEST_CODE = 88881;
    private static final long PERIODIC_SYNC_INTERVAL_MS = 60 * 1000L; // 1 minute

    public static void schedulePeriodicAlarmSync(Context context) {
        if (context == null) return;
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;

            Intent intent = new Intent(context, AlarmReceiver.class);
            intent.setAction(ACTION_SYNC_ALARMS);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    PERIODIC_SYNC_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            long triggerAt = SystemClock.elapsedRealtime() + PERIODIC_SYNC_INTERVAL_MS;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
                } catch (SecurityException se) {
                    am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
                }
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
            }
            Log.d(TAG, "schedulePeriodicAlarmSync: next background alarm sync in 1 minute");
        } catch (Exception e) {
            Log.e(TAG, "Failed to schedule periodic alarm sync: " + e.getMessage(), e);
        }
    }

    public static void syncWithBackend(Context context, Runnable onComplete) {
        List<AlarmItem> localAlarms = getAlarms(context);
        ApiClient.syncAlarms(context, localAlarms, new ApiClient.AlarmSyncCallback() {
            @Override
            public void onSyncComplete(List<AlarmItem> serverActiveAlarms, List<Long> deletedAlarmIds) {
                boolean changed = false;
                List<AlarmItem> current = getAlarms(context);

                // 1. Remove alarms deleted by admin
                if (deletedAlarmIds != null && !deletedAlarmIds.isEmpty()) {
                    for (Long delId : deletedAlarmIds) {
                        for (int i = current.size() - 1; i >= 0; i--) {
                            if (current.get(i).id == delId) {
                                cancelAlarm(context, current.get(i));
                                cancelJitRepeat(context, current.get(i).id);
                                current.remove(i);
                                changed = true;
                            }
                        }
                    }
                }

                // 2. Add or update alarms created/modified by admin (never resurrect alarms deleted by user)
                List<Long> localDeletedIds = getDeletedAlarmIdsList(context);
                if (serverActiveAlarms != null) {
                    for (AlarmItem serverAlarm : serverActiveAlarms) {
                        if (localDeletedIds.contains(serverAlarm.id)) {
                            continue;
                        }
                        boolean exists = false;
                        for (int i = 0; i < current.size(); i++) {
                            if (current.get(i).id == serverAlarm.id) {
                                exists = true;
                                AlarmItem local = current.get(i);
                                if (local.hour != serverAlarm.hour || local.minute != serverAlarm.minute ||
                                        local.isJitMode != serverAlarm.isJitMode || local.isEnabled != serverAlarm.isEnabled ||
                                        !java.util.Objects.equals(local.label, serverAlarm.label)) {
                                    current.set(i, serverAlarm);
                                    if (serverAlarm.isEnabled) {
                                        scheduleAlarm(context, serverAlarm);
                                    } else {
                                        cancelAlarm(context, serverAlarm);
                                    }
                                    changed = true;
                                }
                                break;
                            }
                        }
                        if (!exists) {
                            current.add(serverAlarm);
                            if (serverAlarm.isEnabled) {
                                scheduleAlarm(context, serverAlarm);
                            }
                            changed = true;
                        }
                    }
                }

                if (changed) {
                    saveAlarms(context, current);
                }

                if (onComplete != null) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(onComplete);
                }
            }

            @Override
            public void onError(String error) {
                Log.w(TAG, "Alarm sync failed: " + error);
                if (onComplete != null) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(onComplete);
                }
            }
        });
    }
}
