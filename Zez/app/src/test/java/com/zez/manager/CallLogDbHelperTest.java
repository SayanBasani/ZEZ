package com.zez.manager;

import com.zez.manager.model.AppCallLogItem;
import com.zez.manager.model.CallLogItem;
import com.zez.manager.util.CallLogDbHelper;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CallLogDbHelperTest {

    @Test
    public void resolveExternalIdUsesAndroidPrefixWhenExplicitMissing() {
        CallLogItem item = new CallLogItem("42", "Alice", "+15551234", "INCOMING", 1700000000000L, 12L);
        assertEquals("android:42", CallLogDbHelper.resolveExternalId(item));

        CallLogItem fallback = new CallLogItem();
        fallback.id = "99";
        assertEquals("android:99", CallLogDbHelper.resolveExternalId(fallback));
    }

    @Test
    public void buildAppCallDedupKeyMatchesBackendFields() {
        AppCallLogItem item = new AppCallLogItem(
                "WhatsApp",
                "com.whatsapp",
                "Bob",
                "VOICE",
                "INCOMING",
                0,
                1700000123000L,
                "Incoming voice call"
        );
        assertEquals("com.whatsapp|1700000123000|Bob|INCOMING", CallLogDbHelper.buildAppCallDedupKey(item));
    }
}
