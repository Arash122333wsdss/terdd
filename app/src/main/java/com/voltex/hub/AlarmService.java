package com.voltex.hub;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AlarmService extends Service {
    public static final String ACTION_STATUS_UPDATE = "com.voltex.hub.ALARM_STATUS";
    public static final String ACTION_SEND_CMD = "com.voltex.hub.ALARM_CMD";
    public static final String EXTRA_CMD = "cmd";

    private static volatile String lastMode = "CONNECTION_LOST";
    private static volatile boolean lastConnected = false;
    private static volatile boolean lastMotion = false;
    private static volatile boolean lastPirReady = false;
    private static volatile int lastExitRemaining = 0;
    private static volatile String lastEventText = "رویدادی ثبت نشده";
    private static volatile String lastSmsStatus = "آماده";

    private final Handler handler = new Handler();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private long lastOkMs = 0;
    private long lastSmsSentMs = 0;
    private boolean prevAlarmActive = false;
    private AlarmDbHelper db;

    public static void updateLastSmsStatus(Context context, String status) {
        lastSmsStatus = status;
        Intent i = new Intent(ACTION_STATUS_UPDATE);
        i.setPackage(context.getPackageName());
        context.sendBroadcast(i);
    }

    public static String getLastMode() { return lastMode; }
    public static boolean isLastConnected() { return lastConnected; }
    public static boolean isLastMotion() { return lastMotion; }
    public static boolean isLastPirReady() { return lastPirReady; }
    public static int getLastExitRemaining() { return lastExitRemaining; }
    public static String getLastEventText() { return lastEventText; }
    public static String getLastSmsStatus() { return lastSmsStatus; }

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            pollEsp8266();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        db = new AlarmDbHelper(this);
        startForeground(101, buildNotification("VOLTEX HUB فعال است"));
        handler.post(pollTask);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_SEND_CMD.equals(intent.getAction())) {
            String cmd = intent.getStringExtra(EXTRA_CMD);
            if (cmd != null) {
                sendCommand(cmd);
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(pollTask);
        executor.shutdownNow();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification buildNotification(String text) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent, 0);
        return new Notification.Builder(this)
                .setContentTitle("VOLTEX SECURITY & SMART HOME")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void pollEsp8266() {
        final String urlStr = "http://" + HubConfig.getAlarmIp(this) + "/api/v1/status";
        final String token = HubConfig.getAlarmToken(this);

        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(1500);
                conn.setReadTimeout(1500);
                conn.setUseCaches(false);
                conn.setRequestProperty("X-Voltex-Token", token);

                int code = conn.getResponseCode();
                if (code == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    handleStatusJson(sb.toString());
                    return;
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }

            long now = System.currentTimeMillis();
            if (lastOkMs == 0 || (now - lastOkMs) > 5000) {
                lastConnected = false;
                lastMode = "CONNECTION_LOST";
                broadcastUpdate();
            }
        });
    }

    private void sendCommand(final String cmd) {
        String path = "/api/v1/" + cmd;
        if ("arm".equals(cmd)) {
            path += "?delay=" + HubConfig.getExitDelaySec(this);
        }
        final String urlStr = "http://" + HubConfig.getAlarmIp(this) + path;
        final String token = HubConfig.getAlarmToken(this);

        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(2500);
                conn.setReadTimeout(2500);
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(0);
                conn.setRequestProperty("X-Voltex-Token", token);

                int code = conn.getResponseCode();
                if (code == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    db.logEvent("CMD_" + cmd.toUpperCase(Locale.US), cmd.toUpperCase(Locale.US), "-", "", "");
                    handleStatusJson(sb.toString());
                } else {
                    db.logEvent("CMD_FAIL_" + code, cmd, "-", "", "");
                }
            } catch (Exception e) {
                db.logEvent("CMD_ERR", cmd, "-", e.getMessage(), "");
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private void handleStatusJson(String raw) {
        try {
            JSONObject obj = new JSONObject(raw);
            lastOkMs = System.currentTimeMillis();
            lastConnected = true;
            lastMode = obj.optString("mode", "DISARMED");
            lastMotion = obj.optBoolean("motion", false);
            lastPirReady = obj.optBoolean("pir_ready", true);
            lastExitRemaining = obj.optInt("exit_remaining", 0);
            boolean testAlarm = obj.optBoolean("test_alarm", false);

            boolean isAlarmNow = "ALARM".equals(lastMode);
            if (isAlarmNow && !prevAlarmActive) {
                String t = timeFmt.format(new Date());
                lastEventText = (testAlarm ? "تست هشدار در " : "هشدار حرکت در ") + t;
                db.logEvent(testAlarm ? "TEST_ALARM" : "ALARM_TRIGGERED", lastMode, lastMotion ? "HIGH" : "LOW", "", "");

                long now = System.currentTimeMillis();
                long cooldownMs = HubConfig.getSmsCooldownSec(this) * 1000L;
                if (now - lastSmsSentMs >= cooldownMs || testAlarm) {
                    lastSmsSentMs = now;
                    String msg = testAlarm
                            ? "VOLTEX TEST ALARM\n\nتست هشدار و تماس از پنل اصلی فعال شد.\nلغو/خاموش: 12 یا 15"
                            : "VOLTEX SECURITY ALERT\n\nهشدار امنیتی! حرکت در محیط شناسایی شد.\nخاموش کردن هشدار: 15\nغیرفعال‌سازی: 12";
                    int count = SmsDispatcher.sendAlertToAll(this, msg);
                    lastSmsStatus = (count > 0) ? ("SMS به " + count + " شماره + تماس") : "شماره‌ای تنظیم نشده";

                    // تماس خودکار ۳ ثانیه بعد از ارسال پیامک به شماره اول
                    scheduleEmergencyCall(3000L);
                }
            }
            prevAlarmActive = isAlarmNow;
            broadcastUpdate();
        } catch (Exception ignored) {
        }
    }

    private void scheduleEmergencyCall(long delayMs) {
        final String phone1 = HubConfig.getPhone1(this);
        if (!SmsDispatcher.isValidPhone(phone1)) {
            return;
        }
        handler.postDelayed(() -> {
            try {
                Intent callIntent = new Intent(Intent.ACTION_CALL);
                callIntent.setData(Uri.parse("tel:" + phone1));
                callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(callIntent);
                db.logEvent("AUTO_CALL", lastMode, "-", "CALL_STARTED", phone1);
                updateLastSmsStatus(this, "تماس با " + phone1);
            } catch (Exception e) {
                db.logEvent("AUTO_CALL_ERR", lastMode, "-", e.getMessage(), phone1);
            }
        }, delayMs);
    }

    private void broadcastUpdate() {
        Intent i = new Intent(ACTION_STATUS_UPDATE);
        i.setPackage(getPackageName());
        sendBroadcast(i);
    }
}
