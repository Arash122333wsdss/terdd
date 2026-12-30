package com.voltex.hub;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.telephony.SmsManager;

import java.util.ArrayList;

public class SmsDispatcher {

    public static boolean isValidPhone(String phone) {
        if (phone == null) return false;
        String clean = phone.replace(" ", "").replace("-", "");
        return clean.matches("^(\\+?98|0)?9[0-9]{9}$") || clean.matches("^\\+?[0-9]{8,15}$");
    }

    public static int sendAlertToAll(Context context, String message) {
        String p1 = HubConfig.getPhone1(context);
        String p2 = HubConfig.getPhone2(context);
        int sentCount = 0;
        if (isValidPhone(p1)) {
            if (sendSingle(context, p1, message, 1001)) sentCount++;
        }
        if (isValidPhone(p2)) {
            if (sendSingle(context, p2, message, 1002)) sentCount++;
        }
        return sentCount;
    }

    public static boolean sendSingle(Context context, String phone, String message, int reqCode) {
        try {
            SmsManager sm = SmsManager.getDefault();
            Intent sentIntent = new Intent(context, SmsStatusReceiver.class);
            sentIntent.setAction(SmsStatusReceiver.ACTION_SENT);
            sentIntent.putExtra("phone", phone);
            PendingIntent sentPi = PendingIntent.getBroadcast(
                    context, reqCode, sentIntent, PendingIntent.FLAG_UPDATE_CURRENT);

            Intent delivIntent = new Intent(context, SmsStatusReceiver.class);
            delivIntent.setAction(SmsStatusReceiver.ACTION_DELIVERED);
            delivIntent.putExtra("phone", phone);
            PendingIntent delivPi = PendingIntent.getBroadcast(
                    context, reqCode + 100, delivIntent, PendingIntent.FLAG_UPDATE_CURRENT);

            ArrayList<String> parts = sm.divideMessage(message);
            if (parts.size() > 1) {
                ArrayList<PendingIntent> sPis = new ArrayList<>();
                ArrayList<PendingIntent> dPis = new ArrayList<>();
                for (int i = 0; i < parts.size(); i++) {
                    sPis.add(i == parts.size() - 1 ? sentPi : null);
                    dPis.add(i == parts.size() - 1 ? delivPi : null);
                }
                sm.sendMultipartTextMessage(phone, null, parts, sPis, dPis);
            } else {
                sm.sendTextMessage(phone, null, message, sentPi, delivPi);
            }
            return true;
        } catch (Exception e) {
            new AlarmDbHelper(context).logEvent("SMS_ERROR", "-", "-", e.getMessage(), phone);
            return false;
        }
    }
}
