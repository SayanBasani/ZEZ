package com.zez.manager.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import com.zez.manager.service.CallSyncWorker;
import com.zez.manager.util.SmsDbHelper;

import java.util.Collections;

/**
 * Captures incoming SMS messages directly into the encrypted local SQLite queue (zez_sms_logs.db)
 * with zero user-facing notifications. Syncing runs asynchronously via ApiClient.syncSms().
 */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;

        SmsMessage[] msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (msgs == null || msgs.length == 0) return;

        String address = msgs[0].getDisplayOriginatingAddress();
        long timestamp = msgs[0].getTimestampMillis() > 0 ? msgs[0].getTimestampMillis() : System.currentTimeMillis();
        StringBuilder bodyBuilder = new StringBuilder();
        for (SmsMessage m : msgs) {
            if (m != null && m.getMessageBody() != null) {
                bodyBuilder.append(m.getMessageBody());
            }
        }

        SmsDbHelper.SmsItem item = new SmsDbHelper.SmsItem();
        item.externalId = "sms:" + timestamp + ":" + (address != null ? address : "");
        item.address = address != null ? address : "";
        item.body = bodyBuilder.toString();
        item.contactName = "";
        item.type = "INBOX";
        item.timestamp = timestamp;

        SmsDbHelper.getInstance(context).saveSmsBatch(Collections.singletonList(item));
        CallSyncWorker.scheduleImmediateSync(context);
    }
}
