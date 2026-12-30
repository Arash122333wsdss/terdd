package com.voltex.hub;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private TextView txtClock, txtDate, txtBattery, txtWifiTop;
    private TextView txtEsp32Status;
    private final View[] lampCards = new View[4];
    private final TextView[] lampStates = new TextView[4];
    private final TextView[] lampMetas = new TextView[4];
    private final boolean[] isLampOn = new boolean[4];
    private boolean hasLightState = false;
    private boolean lightBusy = false;
    private int lightFails = 0;

    private View bannerAlarm;
    private TextView txtAlarmConn, txtAlarmMode, txtAlarmSub, txtPirState, txtLastAlarmEvent, txtSmsSummary;

    private final Handler uiHandler = new Handler();
    private final ExecutorService lightExecutor = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.US);
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("yyyy/MM/dd", Locale.US);

    private final Runnable clockRunnable = new Runnable() {
        @Override
        public void run() {
            Date now = new Date();
            txtClock.setText(timeFmt.format(now));
            txtDate.setText(dateFmt.format(now));
            updateWifiTop();
            uiHandler.postDelayed(this, 1000);
        }
    };

    private final Runnable lightPollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!lightBusy) {
                requestEsp32("GET", "/api/state", false);
            }
            uiHandler.postDelayed(this, 1500);
        }
    };

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int pct = (level >= 0 && scale > 0) ? (level * 100 / scale) : -1;
            int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean chg = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            txtBattery.setText((pct >= 0 ? pct + "%" : "--") + (chg ? " ⚡" : ""));
        }
    };

    private final BroadcastReceiver alarmUpdateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            renderAlarmUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);

        PinCrypto.ensureDefaultPin(this);

        // شروع خودکار سرویس پس‌زمینه دزدگیر
        startService(new Intent(this, AlarmService.class));

        txtClock = findViewById(R.id.txtClock);
        txtDate = findViewById(R.id.txtDate);
        txtBattery = findViewById(R.id.txtBattery);
        txtWifiTop = findViewById(R.id.txtWifiTop);
        txtEsp32Status = findViewById(R.id.txtEsp32Status);

        lampCards[0] = findViewById(R.id.cardLamp0);
        lampCards[1] = findViewById(R.id.cardLamp1);
        lampCards[2] = findViewById(R.id.cardLamp2);
        lampCards[3] = findViewById(R.id.cardLamp3);

        lampStates[0] = findViewById(R.id.txtLamp0State);
        lampStates[1] = findViewById(R.id.txtLamp1State);
        lampStates[2] = findViewById(R.id.txtLamp2State);
        lampStates[3] = findViewById(R.id.txtLamp3State);

        lampMetas[0] = findViewById(R.id.txtLamp0Meta);
        lampMetas[1] = findViewById(R.id.txtLamp1Meta);
        lampMetas[2] = findViewById(R.id.txtLamp2Meta);
        lampMetas[3] = findViewById(R.id.txtLamp3Meta);

        for (int i = 0; i < 4; i++) {
            final int id = i;
            lampCards[i].setOnClickListener(v -> toggleLamp(id));
        }

        findViewById(R.id.btnAllOn).setOnClickListener(v -> requestEsp32("POST", "/api/all?state=1", true));
        findViewById(R.id.btnAllOff).setOnClickListener(v -> requestEsp32("POST", "/api/all?state=0", true));

        bannerAlarm = findViewById(R.id.bannerAlarm);
        txtAlarmConn = findViewById(R.id.txtAlarmConn);
        txtAlarmMode = findViewById(R.id.txtAlarmMode);
        txtAlarmSub = findViewById(R.id.txtAlarmSub);
        txtPirState = findViewById(R.id.txtPirState);
        txtLastAlarmEvent = findViewById(R.id.txtLastAlarmEvent);
        txtSmsSummary = findViewById(R.id.txtSmsSummary);

        findViewById(R.id.btnArm).setOnClickListener(v -> sendAlarmCmd("arm"));
        findViewById(R.id.btnHome).setOnClickListener(v -> sendAlarmCmd("home"));
        findViewById(R.id.btnDisarm).setOnClickListener(v -> showPinDialog("غیرفعال‌سازی دزدگیر", () -> sendAlarmCmd("disarm")));
        findViewById(R.id.btnTestAlarm).setOnClickListener(v -> sendAlarmCmd("test"));

        findViewById(R.id.btnLog).setOnClickListener(v -> showEventLogDialog());
        findViewById(R.id.btnAdmin).setOnClickListener(v -> showPinDialog("تنظیمات مدیر", this::showAdminMenu));

        renderAlarmUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        registerReceiver(alarmUpdateReceiver, new IntentFilter(AlarmService.ACTION_STATUS_UPDATE));
        uiHandler.post(clockRunnable);
        uiHandler.post(lightPollRunnable);
        renderAlarmUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiHandler.removeCallbacks(clockRunnable);
        uiHandler.removeCallbacks(lightPollRunnable);
        try { unregisterReceiver(batteryReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(alarmUpdateReceiver); } catch (Exception ignored) {}
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        lightExecutor.shutdownNow();
    }

    @Override
    public void onBackPressed() {
        // جلوگیری از خروج ناخواسته در حالت لانچر
    }

    // ===== SMART LIGHTING (ESP32) =====
    private void toggleLamp(int id) {
        if (!hasLightState) {
            Toast.makeText(this, "در حال اتصال به ESP32...", Toast.LENGTH_SHORT).show();
            requestEsp32("GET", "/api/state", false);
            return;
        }
        int next = isLampOn[id] ? 0 : 1;
        requestEsp32("POST", "/api/set?id=" + id + "&state=" + next, true);
    }

    private void requestEsp32(String method, String path, boolean showErr) {
        if (lightBusy) return;
        lightBusy = true;
        final String fullUrl = "http://" + HubConfig.getEsp32Ip(this) + path;
        final String auth = HubConfig.getEsp32AuthHeader(this);

        lightExecutor.execute(() -> {
            HttpURLConnection conn = null;
            String body = null;
            int code = -1;
            try {
                URL url = new URL(fullUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod(method);
                conn.setConnectTimeout(2500);
                conn.setReadTimeout(2500);
                conn.setUseCaches(false);
                conn.setRequestProperty("Authorization", auth);
                if ("POST".equals(method)) {
                    conn.setDoOutput(true);
                    conn.setFixedLengthStreamingMode(0);
                }
                code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    body = sb.toString();
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }

            final int fc = code;
            final String fb = body;
            runOnUiThread(() -> {
                lightBusy = false;
                if (fc >= 200 && fc < 300 && fb != null && applyLightJson(fb)) {
                    lightFails = 0;
                    txtEsp32Status.setText("● متصل (" + HubConfig.getEsp32Ip(this) + ")");
                    txtEsp32Status.setTextColor(getResources().getColor(R.color.status_ok));
                } else {
                    lightFails++;
                    if (fc == 401) {
                        txtEsp32Status.setText("● خطای رمز عبور (401)");
                        txtEsp32Status.setTextColor(getResources().getColor(R.color.voltex_red));
                    } else if (lightFails >= 2 || showErr) {
                        txtEsp32Status.setText("● قطع ارتباط");
                        txtEsp32Status.setTextColor(getResources().getColor(R.color.voltex_red));
                    }
                    if (showErr) {
                        Toast.makeText(this, "فرمان لامپ به ESP32 نرسید (کد: " + fc + ")", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        });
    }

    private boolean applyLightJson(String raw) {
        try {
            JSONArray lamps = new JSONObject(raw).getJSONArray("lamps");
            hasLightState = true;
            for (int i = 0; i < 4 && i < lamps.length(); i++) {
                JSONObject item = lamps.getJSONObject(i);
                boolean on = item.optBoolean("on", false);
                String src = item.optString("src", "boot");
                int ago = item.optInt("ago", 0);

                isLampOn[i] = on;
                lampCards[i].setBackgroundResource(on ? R.drawable.bg_light_on : R.drawable.bg_light_off);
                lampStates[i].setText(on ? "روشن" : "خاموش");
                lampStates[i].setTextColor(getResources().getColor(on ? R.color.voltex_yellow : R.color.text_secondary));
                String srcFa = "wall".equals(src) ? "کلید" : ("app".equals(src) ? "گوشی/تبلت" : "راه‌اندازی");
                String agoFa = ago < 60 ? (ago + "ث") : (ago < 3600 ? ((ago / 60) + "د") : ((ago / 3600) + "س"));
                lampMetas[i].setText(srcFa + " · " + agoFa + " پیش");
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ===== SECURITY ALARM (ESP8266) =====
    private void sendAlarmCmd(String cmd) {
        Intent i = new Intent(this, AlarmService.class);
        i.setAction(AlarmService.ACTION_SEND_CMD);
        i.putExtra(AlarmService.EXTRA_CMD, cmd);
        startService(i);
    }

    private void renderAlarmUi() {
        boolean conn = AlarmService.isLastConnected();
        String mode = AlarmService.getLastMode();
        boolean motion = AlarmService.isLastMotion();
        boolean ready = AlarmService.isLastPirReady();
        int rem = AlarmService.getLastExitRemaining();

        txtAlarmConn.setText(conn ? "● متصل" : "● قطع ارتباط");
        txtAlarmConn.setTextColor(getResources().getColor(conn ? R.color.status_ok : R.color.voltex_yellow));

        if (!conn || "CONNECTION_LOST".equals(mode)) {
            bannerAlarm.setBackgroundResource(R.drawable.bg_light_off);
            txtAlarmMode.setText("CONNECTION LOST");
            txtAlarmMode.setTextColor(getResources().getColor(R.color.voltex_yellow));
            txtAlarmSub.setText("IP دزدگیر: " + HubConfig.getAlarmIp(this));
            txtPirState.setText("سنسور حرکت PIR: غیرمتصل");
        } else if ("ALARM".equals(mode)) {
            bannerAlarm.setBackgroundResource(R.drawable.bg_alarm_red);
            txtAlarmMode.setText("ALARM TRIGGERED!");
            txtAlarmMode.setTextColor(getResources().getColor(R.color.voltex_red));
            txtAlarmSub.setText("هشدار امنیتی فعال شده است");
            txtPirState.setText("سنسور حرکت PIR: حرکت شناسایی شد!");
        } else if ("ARMED".equals(mode)) {
            bannerAlarm.setBackgroundResource(R.drawable.bg_alarm_red);
            txtAlarmMode.setText("SYSTEM ARMED");
            txtAlarmMode.setTextColor(getResources().getColor(R.color.voltex_red));
            txtAlarmSub.setText("سیستم کاملاً مسلح و آماده هشدار");
            txtPirState.setText("سنسور حرکت PIR: " + (motion ? "حرکت!" : (ready ? "بدون حرکت" : "در حال گرم‌شدن")));
        } else if ("ARMING".equals(mode)) {
            bannerAlarm.setBackgroundResource(R.drawable.bg_light_on);
            txtAlarmMode.setText("EXIT DELAY (" + rem + "s)");
            txtAlarmMode.setTextColor(getResources().getColor(R.color.voltex_yellow));
            txtAlarmSub.setText("در حال شمارش معکوس خروج...");
            txtPirState.setText("سنسور حرکت PIR: در حال آماده‌سازی");
        } else if ("HOME".equals(mode)) {
            bannerAlarm.setBackgroundResource(R.drawable.bg_light_on);
            txtAlarmMode.setText("HOME MODE");
            txtAlarmMode.setTextColor(getResources().getColor(R.color.voltex_yellow));
            txtAlarmSub.setText("حالت حضور در خانه");
            txtPirState.setText("سنسور حرکت PIR: " + (motion ? "حرکت" : "بدون حرکت"));
        } else {
            bannerAlarm.setBackgroundResource(R.drawable.bg_light_off);
            txtAlarmMode.setText("SYSTEM DISARMED");
            txtAlarmMode.setTextColor(getResources().getColor(R.color.status_ok));
            txtAlarmSub.setText("سیستم غیرفعال است");
            txtPirState.setText("سنسور حرکت PIR: " + (motion ? "حرکت" : (ready ? "بدون حرکت" : "در حال گرم‌شدن")));
        }

        txtLastAlarmEvent.setText("آخرین رویداد: " + AlarmService.getLastEventText());
        String p1 = HubConfig.getPhone1(this);
        String p2 = HubConfig.getPhone2(this);
        String phones = (p1.isEmpty() && p2.isEmpty()) ? "شماره‌ای ثبت نشده" : (p1 + (p2.isEmpty() ? "" : " | " + p2));
        txtSmsSummary.setText("پیامک: " + AlarmService.getLastSmsStatus() + " (" + phones + ")");
    }

    private void updateWifiTop() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null || !wm.isWifiEnabled()) {
                txtWifiTop.setText("Wi-Fi: خاموش");
                return;
            }
            WifiInfo info = wm.getConnectionInfo();
            String ssid = (info != null && info.getSSID() != null) ? info.getSSID().replace("\"", "") : "";
            if (ssid.isEmpty() || ssid.equals("<unknown ssid>")) {
                txtWifiTop.setText("Wi-Fi: قطع");
            } else {
                txtWifiTop.setText("Wi-Fi: " + ssid);
            }
        } catch (Exception e) {
            txtWifiTop.setText("Wi-Fi: --");
        }
    }

    // ===== DIALOGS & ADMIN =====
    private void showEventLogDialog() {
        List<String> events = new AlarmDbHelper(this).getRecentEvents(40);
        if (events.isEmpty()) {
            Toast.makeText(this, "هنوز رویدادی ثبت نشده است", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] arr = events.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle("تاریخچه رویدادها (۴۰ مورد اخیر)")
                .setItems(arr, null)
                .setPositiveButton("بستن", null)
                .show();
    }

    private void showPinDialog(String title, Runnable onSuccess) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("رمز پیش‌فرض: 1234");
        new AlertDialog.Builder(this)
                .setTitle(title + " (ورود با PIN)")
                .setView(input)
                .setPositiveButton("تأیید", (d, w) -> {
                    if (PinCrypto.verifyPin(this, input.getText().toString().trim())) {
                        onSuccess.run();
                    } else {
                        Toast.makeText(this, "رمز اشتباه است", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("انصراف", null)
                .show();
    }

    private void showAdminMenu() {
        String[] options = {
                "تنظیمات لامپ‌ها (ESP32 IP / رمز)",
                "تنظیمات دزدگیر (ESP8266 IP / توکن / زمان خروج)",
                "تنظیم شماره‌های پیامک (SMS)",
                "ارسال پیامک تست",
                "تغییر رمز مدیر لانچر (PIN)",
                "تنظیمات Wi-Fi",
                "تنظیمات اندروید (خروج کنترل‌شده)"
        };
        new AlertDialog.Builder(this)
                .setTitle("منوی مدیریت VOLTEX HUB")
                .setItems(options, (d, which) -> {
                    if (which == 0) showEsp32Dialog();
                    else if (which == 1) showAlarmConfigDialog();
                    else if (which == 2) showSmsConfigDialog();
                    else if (which == 3) {
                        int n = SmsDispatcher.sendAlertToAll(this, "VOLTEX TEST SMS\nپیامک تست با موفقیت ارسال شد.");
                        Toast.makeText(this, n > 0 ? ("ارسال به " + n + " شماره شروع شد") : "ابتدا شماره معتبر ثبت کنید", Toast.LENGTH_SHORT).show();
                    } else if (which == 4) showChangePinDialog();
                    else if (which == 5) startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
                    else if (which == 6) startActivity(new Intent(Settings.ACTION_SETTINGS));
                })
                .show();
    }

    private void showEsp32Dialog() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(36, 16, 36, 8);
        EditText ip = new EditText(this); ip.setHint("IP: 192.168.1.100"); ip.setText(HubConfig.getEsp32Ip(this));
        EditText user = new EditText(this); user.setHint("نام کاربری: admin"); user.setText(HubConfig.getEsp32User(this));
        EditText pass = new EditText(this); pass.setHint("رمز پنل"); pass.setText(HubConfig.getEsp32Pass(this));
        l.addView(ip); l.addView(user); l.addView(pass);

        new AlertDialog.Builder(this)
                .setTitle("تنظیمات ESP32 (لامپ‌ها)")
                .setView(l)
                .setPositiveButton("ذخیره", (d, w) -> {
                    HubConfig.setEsp32(this, ip.getText().toString(), user.getText().toString(), pass.getText().toString());
                    lightFails = 0;
                    requestEsp32("GET", "/api/state", false);
                    Toast.makeText(this, "ذخیره شد", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("انصراف", null)
                .show();
    }

    private void showAlarmConfigDialog() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(36, 16, 36, 8);
        EditText ip = new EditText(this); ip.setHint("IP: 192.168.4.1"); ip.setText(HubConfig.getAlarmIp(this));
        EditText tok = new EditText(this); tok.setHint("Token"); tok.setText(HubConfig.getAlarmToken(this));
        EditText del = new EditText(this); del.setInputType(InputType.TYPE_CLASS_NUMBER);
        del.setHint("زمان خروج (ثانیه)"); del.setText(String.valueOf(HubConfig.getExitDelaySec(this)));
        l.addView(ip); l.addView(tok); l.addView(del);

        new AlertDialog.Builder(this)
                .setTitle("تنظیمات ESP8266 (دزدگیر)")
                .setView(l)
                .setPositiveButton("ذخیره", (d, w) -> {
                    int sec = HubConfig.DEFAULT_EXIT_DELAY_SEC;
                    try { sec = Integer.parseInt(del.getText().toString().trim()); } catch (Exception ignored) {}
                    HubConfig.setAlarm(this, ip.getText().toString(), tok.getText().toString(), sec);
                    Toast.makeText(this, "ذخیره شد", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("انصراف", null)
                .show();
    }

    private void showSmsConfigDialog() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(36, 16, 36, 8);
        EditText p1 = new EditText(this); p1.setInputType(InputType.TYPE_CLASS_PHONE);
        p1.setHint("شماره اول (مثلاً 0912...)"); p1.setText(HubConfig.getPhone1(this));
        EditText p2 = new EditText(this); p2.setInputType(InputType.TYPE_CLASS_PHONE);
        p2.setHint("شماره دوم"); p2.setText(HubConfig.getPhone2(this));
        EditText cd = new EditText(this); cd.setInputType(InputType.TYPE_CLASS_NUMBER);
        cd.setHint("فاصله هشدار مجدد (ثانیه)"); cd.setText(String.valueOf(HubConfig.getSmsCooldownSec(this)));
        l.addView(p1); l.addView(p2); l.addView(cd);

        new AlertDialog.Builder(this)
                .setTitle("تنظیمات پیامک هشدار (SMS)")
                .setView(l)
                .setPositiveButton("ذخیره", (d, w) -> {
                    int sec = HubConfig.DEFAULT_SMS_COOLDOWN_SEC;
                    try { sec = Integer.parseInt(cd.getText().toString().trim()); } catch (Exception ignored) {}
                    HubConfig.setSms(this, p1.getText().toString(), p2.getText().toString(), sec);
                    renderAlarmUi();
                    Toast.makeText(this, "شماره‌ها ذخیره شدند", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("انصراف", null)
                .show();
    }

    private void showChangePinDialog() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("PIN جدید (۴ تا ۶ رقم)");
        new AlertDialog.Builder(this)
                .setTitle("تغییر رمز مدیر")
                .setView(input)
                .setPositiveButton("ذخیره", (d, w) -> {
                    String np = input.getText().toString().trim();
                    if (np.length() >= 4 && np.length() <= 6) {
                        PinCrypto.setPin(this, np);
                        Toast.makeText(this, "رمز جدید ذخیره شد", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "رمز باید بین ۴ تا ۶ رقم باشد", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("انصراف", null)
                .show();
    }
}
