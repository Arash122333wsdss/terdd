package com.voltex.hub;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;

public class HubConfig {
    private static final String PREFS = "voltex_hub_config";

    public static final String DEFAULT_ESP32_IP = "192.168.1.100";
    public static final String DEFAULT_ESP32_USER = "admin";
    public static final String DEFAULT_ESP32_PASS = "adminn";

    public static final String DEFAULT_ALARM_IP = "192.168.1.104";
    public static final String DEFAULT_ALARM_TOKEN = "VTX-9K4M-7P2Q-SEC1";
    public static final int DEFAULT_EXIT_DELAY_SEC = 120; // 2 دقیقه پیش‌فرض
    public static final int DEFAULT_SMS_COOLDOWN_SEC = 60;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String cleanIp(String raw, String fallback) {
        if (raw == null) return fallback;
        String ip = raw.trim();
        if (ip.startsWith("http://")) ip = ip.substring(7);
        if (ip.startsWith("https://")) ip = ip.substring(8);
        if (ip.endsWith("/")) ip = ip.substring(0, ip.length() - 1);
        return ip.isEmpty() ? fallback : ip;
    }

    // ===== ESP32 (Smart Lights) =====
    public static String getEsp32Ip(Context c) {
        return cleanIp(prefs(c).getString("esp32_ip", DEFAULT_ESP32_IP), DEFAULT_ESP32_IP);
    }
    public static String getEsp32User(Context c) {
        return prefs(c).getString("esp32_user", DEFAULT_ESP32_USER);
    }
    public static String getEsp32Pass(Context c) {
        return prefs(c).getString("esp32_pass", DEFAULT_ESP32_PASS);
    }
    public static void setEsp32(Context c, String ip, String user, String pass) {
        prefs(c).edit()
                .putString("esp32_ip", cleanIp(ip, DEFAULT_ESP32_IP))
                .putString("esp32_user", user.trim())
                .putString("esp32_pass", pass)
                .apply();
    }
    public static String getEsp32AuthHeader(Context c) {
        String raw = getEsp32User(c) + ":" + getEsp32Pass(c);
        return "Basic " + Base64.encodeToString(raw.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    // ===== ESP8266 (Alarm) =====
    public static String getAlarmIp(Context c) {
        return cleanIp(prefs(c).getString("alarm_ip", DEFAULT_ALARM_IP), DEFAULT_ALARM_IP);
    }
    public static String getAlarmToken(Context c) {
        return prefs(c).getString("alarm_token", DEFAULT_ALARM_TOKEN);
    }
    public static int getExitDelaySec(Context c) {
        return prefs(c).getInt("exit_delay_sec", DEFAULT_EXIT_DELAY_SEC);
    }
    public static void setAlarm(Context c, String ip, String token, int exitDelaySec) {
        prefs(c).edit()
                .putString("alarm_ip", cleanIp(ip, DEFAULT_ALARM_IP))
                .putString("alarm_token", token.trim())
                .putInt("exit_delay_sec", Math.max(0, Math.min(300, exitDelaySec)))
                .apply();
    }

    // ===== SMS & Call Settings =====
    public static String getPhone1(Context c) {
        return prefs(c).getString("phone_1", "").trim();
    }
    public static String getPhone2(Context c) {
        return prefs(c).getString("phone_2", "").trim();
    }
    public static int getSmsCooldownSec(Context c) {
        return prefs(c).getInt("sms_cooldown_sec", DEFAULT_SMS_COOLDOWN_SEC);
    }
    public static void setSms(Context c, String phone1, String phone2, int cooldownSec) {
        prefs(c).edit()
                .putString("phone_1", phone1.trim())
                .putString("phone_2", phone2.trim())
                .putInt("sms_cooldown_sec", Math.max(15, Math.min(3600, cooldownSec)))
                .apply();
    }
}
