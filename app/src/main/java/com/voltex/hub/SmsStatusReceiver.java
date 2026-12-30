package com.voltex.hub;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.SmsManager;

public class SmsStatusReceiver extends BroadcastReceiver {
    public static final String ACTION_SENT = "com.voltex.hub.SMS_SENT";
    public static final String ACTION_DELIVERED = "com.voltex.hub.SMS_DELIVERED";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        String phone = intent.getStringExtra("phone");
        if (phone == null) phone = "";
        int code = getResultCode();
        AlarmDbHelper db = new AlarmDbHelper(context);

        if (ACTION_SENT.equals(action)) {
            String status;
            if (code == Activity.RESULT_OK) {
                status = "SENT_OK";
            } else if (code == SmsManager.RESULT_ERROR_NO_SERVICE) {
                status = "SENT_FAIL_NO_SERVICE";
            } else if (code == SmsManager.RESULT_ERROR_RADIO_OFF) {
                status = "SENT_FAIL_RADIO_OFF";
            } else {
                status = "SENT_FAIL_" + code;
            }
            db.logEvent("SMS_SENT", "-", "-", status, phone);
            AlarmService.updateLastSmsStatus(context, phone + ": " + status);
        } else if (ACTION_DELIVERED.equals(action)) {
            String status = (code == Activity.RESULT_OK) ? "DELIVERED_OK" : "DELIVERED_FAIL_" + code;
            db.logEvent("SMS_DELIVERY", "-", "-", status, phone);
            AlarmService.updateLastSmsStatus(context, phone + ": " + status);
        }
    }
}
