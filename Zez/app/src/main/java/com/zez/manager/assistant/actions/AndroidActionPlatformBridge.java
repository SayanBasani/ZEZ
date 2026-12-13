package com.zez.manager.assistant.actions;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.Settings;

import androidx.core.content.ContextCompat;

import com.zez.manager.MainActivity;
import com.zez.manager.R;
import com.zez.manager.alarm.model.AlarmItem;
import com.zez.manager.alarm.util.AlarmHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Android implementation of {@link ActionPlatformBridge} using explicit intents,
 * PackageManager resolution, ContactsContract, and AlarmHelper.
 */
public final class AndroidActionPlatformBridge implements ActionPlatformBridge {
    private final Context appContext;

    public AndroidActionPlatformBridge(Context context) {
        this.appContext = context.getApplicationContext();
    }

    @Override
    public boolean hasPermission(String permission) {
        if (permission == null || permission.isEmpty()) return false;
        return ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public int getAndroidSdkInt() {
        return Build.VERSION.SDK_INT;
    }

    @Override
    public String resolveLaunchablePackageByAppName(String appName) {
        if (appName == null || appName.trim().isEmpty()) return null;
        String needle = appName.trim().toLowerCase(Locale.US);
        PackageManager pm = appContext.getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(mainIntent, 0);
        String matchedPkg = null;
        for (ResolveInfo info : apps) {
            CharSequence labelSeq = info.loadLabel(pm);
            if (labelSeq == null) continue;
            String label = labelSeq.toString().trim().toLowerCase(Locale.US);
            if (label.equals(needle)) {
                String pkg = info.activityInfo.packageName;
                if (matchedPkg != null && !matchedPkg.equals(pkg)) {
                    return null; // Ambiguous exact match
                }
                matchedPkg = pkg;
            }
        }
        return matchedPkg;
    }

    @Override
    public List<ContactCandidate> searchContactsByName(String nameQuery) {
        List<ContactCandidate> results = new ArrayList<>();
        if (!hasPermission(ContactResolver.PERMISSION_READ_CONTACTS) || nameQuery == null) {
            return results;
        }
        String selection = ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?";
        String[] args = new String[]{"%" + nameQuery.trim() + "%"};
        try (Cursor cursor = appContext.getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                },
                selection,
                args,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")) {
            if (cursor != null) {
                while (cursor.moveToNext() && results.size() < 10) {
                    String name = cursor.getString(0);
                    String number = cursor.getString(1);
                    if (number != null && !number.trim().isEmpty()) {
                        results.add(new ContactCandidate(name, number));
                    }
                }
            }
        }
        return results;
    }

    @Override
    public boolean isPackageInstalled(String packageName) {
        if (packageName == null || packageName.isEmpty()) return false;
        try {
            appContext.getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException ex) {
            return false;
        }
    }

    @Override
    public boolean launchApp(String packageName) {
        if (packageName == null || packageName.isEmpty()) return false;
        Intent launch = appContext.getPackageManager().getLaunchIntentForPackage(packageName);
        if (launch == null) return false;
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return startSafely(launch);
    }

    @Override
    public boolean navigateZezScreen(String screenKey) {
        int tabId;
        if ("ALARMS".equals(screenKey)) {
            tabId = R.id.nav_alarms;
        } else if ("GALLERY".equals(screenKey)) {
            tabId = R.id.nav_gallery;
        } else if ("SETTINGS".equals(screenKey)) {
            tabId = R.id.nav_settings;
        } else {
            tabId = R.id.nav_music;
        }
        Intent intent = new Intent(appContext, MainActivity.class);
        intent.putExtra("extra_open_tab", tabId);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return startSafely(intent);
    }

    @Override
    public boolean openDialer(String phoneNumber) {
        if (phoneNumber == null || phoneNumber.trim().isEmpty()) return false;
        Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phoneNumber.trim())));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return startSafely(intent);
    }

    @Override
    public boolean openSmsDraft(String phoneNumber, String messageBody) {
        if (phoneNumber == null || phoneNumber.trim().isEmpty()) return false;
        Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phoneNumber.trim())));
        intent.putExtra("sms_body", messageBody != null ? messageBody : "");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return startSafely(intent);
    }

    @Override
    public boolean openWhatsAppDraft(String phoneNumber, String messageBody) {
        if (phoneNumber == null || phoneNumber.trim().isEmpty() || !isPackageInstalled("com.whatsapp")) {
            return false;
        }
        String digits = phoneNumber.replaceAll("[^0-9]", "");
        String url = "https://wa.me/" + digits + "?text=" + Uri.encode(messageBody != null ? messageBody : "");
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.setPackage("com.whatsapp");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return startSafely(intent);
    }

    @Override
    public boolean openAndroidSettings(String settingsKey) {
        Intent intent;
        if ("WIFI".equals(settingsKey)) {
            intent = new Intent(Settings.ACTION_WIFI_SETTINGS);
        } else if ("BLUETOOTH".equals(settingsKey)) {
            intent = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
        } else if ("SOUND".equals(settingsKey)) {
            intent = new Intent(Settings.ACTION_SOUND_SETTINGS);
        } else if ("DISPLAY".equals(settingsKey)) {
            intent = new Intent(Settings.ACTION_DISPLAY_SETTINGS);
        } else if ("NOTIFICATIONS".equals(settingsKey)) {
            intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, appContext.getPackageName());
        } else {
            intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", appContext.getPackageName(), null));
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return startSafely(intent);
    }

    @Override
    public boolean createZezAlarm(int hour, int minute, String label) {
        List<AlarmItem> existing = AlarmHelper.getAlarms(appContext);
        long nextId = System.currentTimeMillis();
        AlarmItem item = new AlarmItem();
        item.id = nextId;
        item.hour = hour;
        item.minute = minute;
        item.label = label != null ? label : "ZEZ Assistant Alarm";
        item.isEnabled = true;
        item.isVibrate = true;
        existing.add(item);
        AlarmHelper.saveAlarms(appContext, existing);
        AlarmHelper.scheduleAlarm(appContext, item);
        return true;
    }

    @Override
    public boolean openRecentlyDeletedScreen() {
        Intent intent = new Intent(appContext, com.zez.manager.gallery.RecentlyDeletedActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return startSafely(intent);
    }

    private boolean startSafely(Intent intent) {
        if (intent.resolveActivity(appContext.getPackageManager()) == null) {
            return false;
        }
        try {
            appContext.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException ex) {
            return false;
        }
    }
}
