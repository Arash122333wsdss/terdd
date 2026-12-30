package com.voltex.hub;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.telephony.SmsMessage;

public class SmsCommandReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !"android.provider.Telephony.SMS_RECEIVED".equals(intent.getAction())) {
            return;
        }
        Bundle bundle = intent.getExtras();
        if (bundle == null) return;

        Object[] pdus = (Object[]) bundle.get("pdus");
        if (pdus == null || pdus.length == 0) return;

        String sender = "";
        StringBuilder bodyBuilder = new StringBuilder();

        for (Object pdu : pdus) {
            SmsMessage msg = SmsMessage.createFromPdu((byte[]) pdu);
            if (msg != null) {
                if (sender.isEmpty() && msg.getOriginatingAddress() != null) {
                    sender = msg.getOriginatingAddress();
                }
                if (msg.getMessageBody() != null) {
                    bodyBuilder.append(msg.getMessageBody());
                }
            }
        }

        // پشتیبانی از ارقام فارسی، عربی و انگلیسی
        String cmd = SmsDispatcher.normalizeDigits(bodyBuilder.toString());
        AlarmDbHelper db = new AlarmDbHelper(context);

        if (!SmsDispatcher.isAuthorizedSender(context, sender)) {
            return;
        }

        if ("12".equals(cmd)) {
            sendAlarmAction(context, "disarm");
            db.logEvent("SMS_CMD_DISARM", "DISARMED", "-", "CODE_12", sender);
            SmsDispatcher.sendSingle(context, sender,
                    "VOLTEX: فرمان 12 دریافت شد ✅\nدزدگیر غیرفعال شد (DISARMED).", 2012);
        } else if ("20".equals(cmd)) {
            sendAlarmAction(context, "arm");
            int delay = HubConfig.getExitDelaySec(context);
            db.logEvent("SMS_CMD_ARM", "ARMING", "-", "CODE_20", sender);
            SmsDispatcher.sendSingle(context, sender,
                    "VOLTEX: فرمان 20 دریافت شد ✅\nشمارش معکوس مسلح‌سازی (" + delay + " ثانیه) شروع شد.", 2020);
        } else if ("15".equals(cmd)) {
            sendAlarmAction(context, "disarm");
            db.logEvent("SMS_CMD_SILENCE", "SILENCED", "-", "CODE_15", sender);
            SmsDispatcher.sendSingle(context, sender,
                    "VOLTEX: فرمان 15 دریافت شد ✅\nهشدار خاموش و دزدگیر ریست شد.", 2015);
        }
    }

    private void sendAlarmAction(Context context, String action) {
        Intent svc = new Intent(context, AlarmService.class);
        svc.setAction(AlarmService.ACTION_SEND_CMD);
        svc.putExtra(AlarmService.EXTRA_CMD, action);
        context.startService(svc);
    }
}
