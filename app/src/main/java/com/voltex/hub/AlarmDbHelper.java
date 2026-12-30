package com.voltex.hub;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class AlarmDbHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "voltex_events.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE = "events";
    private static final int MAX_EVENTS = 500;

    private final SimpleDateFormat tsFmt = new SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.US);

    public AlarmDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "ts TEXT, "
                + "event_type TEXT, "
                + "alarm_mode TEXT, "
                + "pir_state TEXT, "
                + "sms_status TEXT, "
                + "target TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE);
        onCreate(db);
    }

    public synchronized void logEvent(String type, String mode, String pir, String smsStatus, String target) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("ts", tsFmt.format(new Date()));
        cv.put("event_type", type);
        cv.put("alarm_mode", mode);
        cv.put("pir_state", pir);
        cv.put("sms_status", smsStatus);
        cv.put("target", target);
        db.insert(TABLE, null, cv);

        // نگهداری ۵۰۰ رویداد اخیر
        db.execSQL("DELETE FROM " + TABLE + " WHERE id NOT IN ("
                + "SELECT id FROM " + TABLE + " ORDER BY id DESC LIMIT " + MAX_EVENTS + ")");
    }

    public synchronized List<String> getRecentEvents(int limit) {
        List<String> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT ts, event_type, alarm_mode, sms_status, target FROM "
                + TABLE + " ORDER BY id DESC LIMIT " + limit, null);
        try {
            while (c.moveToNext()) {
                String line = c.getString(0) + " | " + c.getString(1)
                        + " [" + c.getString(2) + "]";
                String sms = c.getString(3);
                String target = c.getString(4);
                if (sms != null && !sms.isEmpty()) {
                    line += "\nSMS: " + sms + (target != null && !target.isEmpty() ? " -> " + target : "");
                }
                list.add(line);
            }
        } finally {
            c.close();
        }
        return list;
    }
}
