package com.sunrise.maptohelper;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 목적지 목록, 설정, 자동 안내시작 대기 상태, 기록을 보관한다. */
final class Store {
    static final String NMAP_PKG = "com.nhn.android.nmap";
    static final String APPNAME = "misa-paragon-route";
    static final String KAKAO_KEY = "ea563b5554a480da606e9a1889174c89";

    /** 단계는 줄로 나누고, 한 단계 안의 후보 글자는 | 로 나눈다. */
    static final String DEFAULT_STEPS = "안내시작|안내 시작";
    static final long ARM_MS = 60_000;      // 목적지를 연 뒤 버튼을 찾는 시간
    static final long NEXT_STEP_MS = 20_000; // 다음 단계를 찾는 시간

    static final class Dest {
        String name, lat, lng;
        Dest(String name, String lat, String lng) { this.name = name; this.lat = lat; this.lng = lng; }
        boolean hasCoord() { return lat != null && !lat.isEmpty() && lng != null && !lng.isEmpty(); }
    }

    private Store() {}

    static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("mapto", Context.MODE_PRIVATE);
    }

    // ---------- 목적지 ----------
    static List<Dest> dests(Context c) {
        String raw = p(c).getString("dests", null);
        List<Dest> out = new ArrayList<>();
        if (raw == null) {
            out.add(new Dest("미사역파라곤", "37.5651612", "127.1942672"));
            out.add(new Dest("회현역1번출구", "", ""));
            saveDests(c, out);
            return out;
        }
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Dest(o.optString("name"), o.optString("lat"), o.optString("lng")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    static void saveDests(Context c, List<Dest> list) {
        JSONArray a = new JSONArray();
        try {
            for (Dest d : list) {
                a.put(new JSONObject().put("name", d.name).put("lat", d.lat).put("lng", d.lng));
            }
        } catch (Exception ignored) {}
        p(c).edit().putString("dests", a.toString()).apply();
    }

    static Dest find(Context c, String name) {
        for (Dest d : dests(c)) if (d.name.equals(name)) return d;
        return null;
    }

    static void upsert(Context c, Dest nd) {
        List<Dest> list = dests(c);
        for (Dest d : list) {
            if (d.name.equals(nd.name)) { d.lat = nd.lat; d.lng = nd.lng; saveDests(c, list); return; }
        }
        list.add(nd);
        saveDests(c, list);
    }

    static void remove(Context c, String name) {
        List<Dest> list = dests(c);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).name.equals(name)) list.remove(i);
        saveDests(c, list);
    }

    // ---------- 설정 ----------
    static boolean autoStart(Context c) { return p(c).getBoolean("autoStart", true); }
    static void setAutoStart(Context c, boolean v) { p(c).edit().putBoolean("autoStart", v).apply(); }

    static boolean screenLog(Context c) { return p(c).getBoolean("screenLog", false); }
    static void setScreenLog(Context c, boolean v) { p(c).edit().putBoolean("screenLog", v).apply(); }

    static String steps(Context c) { return p(c).getString("steps", DEFAULT_STEPS); }
    static void setSteps(Context c, String v) {
        p(c).edit().putString("steps", v == null || v.trim().isEmpty() ? DEFAULT_STEPS : v.trim()).apply();
    }

    static String[][] stepList(Context c) {
        List<String[]> out = new ArrayList<>();
        for (String line : steps(c).split("\n")) {
            List<String> alts = new ArrayList<>();
            for (String s : line.split("\\|")) if (!s.trim().isEmpty()) alts.add(s.trim());
            if (!alts.isEmpty()) out.add(alts.toArray(new String[0]));
        }
        return out.toArray(new String[0][]);
    }

    // ---------- 자동 안내시작 대기 ----------
    static void arm(Context c) {
        p(c).edit().putLong("armUntil", System.currentTimeMillis() + ARM_MS).putInt("step", 0).apply();
    }
    static void disarm(Context c) { p(c).edit().putLong("armUntil", 0).apply(); }
    static boolean armed(Context c) {
        return autoStart(c) && p(c).getLong("armUntil", 0) > System.currentTimeMillis();
    }
    static int step(Context c) { return p(c).getInt("step", 0); }
    static void nextStep(Context c, int next) {
        p(c).edit().putInt("step", next).putLong("armUntil", System.currentTimeMillis() + NEXT_STEP_MS).apply();
    }

    // ---------- 기록 ----------
    private static final int LOG_MAX = 20_000;

    static synchronized void log(Context c, String msg) {
        String t = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA).format(new Date());
        String cur = p(c).getString("log", "");
        String next = cur + "[" + t + "] " + msg + "\n";
        if (next.length() > LOG_MAX) next = next.substring(next.length() - LOG_MAX);
        p(c).edit().putString("log", next).apply();
    }
    static String logText(Context c) { return p(c).getString("log", ""); }
    static void clearLog(Context c) { p(c).edit().remove("log").apply(); }
}
