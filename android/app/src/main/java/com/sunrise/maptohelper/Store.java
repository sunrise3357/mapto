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
    static final String DEFAULT_STEPS = "안내시작|안내 시작|바로 안내시작|바로안내시작";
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

    static boolean bubble(Context c) { return p(c).getBoolean("bubble", true); }
    static void setBubble(Context c, boolean v) { p(c).edit().putBoolean("bubble", v).apply(); }
    static final int[] BUBBLE_DP = {28, 36, 44, 56};
    static final String[] BUBBLE_NAMES = {"아주 작게", "작게", "보통", "크게"};
    static int bubbleSize(Context c) { return Math.max(0, Math.min(3, p(c).getInt("bubbleSize", 0))); }
    static void setBubbleSize(Context c, int v) { p(c).edit().putInt("bubbleSize", v).apply(); }
    /** 버블 위치: x는 0(왼쪽)/1(오른쪽), y는 화면 높이 비율 */
    static int bubbleSide(Context c) { return p(c).getInt("bubbleSide", 1); }
    static float bubbleY(Context c) { return p(c).getFloat("bubbleY", 0.35f); }
    // 다시 확인(미루기): until까지 쉬고, until부터 until+30분까지는 감시 시간이 지나도 오늘만 연장
    static final long SNOOZE_GRACE_MS = 30 * 60_000;
    static long snoozeUntil(Context c) { return p(c).getLong("snoozeUntil", 0); }
    static java.util.Set<String> snoozeIds(Context c) {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (String x : p(c).getString("snoozeIds", "").split(",")) if (!x.isEmpty()) out.add(x);
        return out;
    }
    static void setSnooze(Context c, java.util.Collection<String> ids, long until) {
        p(c).edit().putLong("snoozeUntil", until).putString("snoozeIds", android.text.TextUtils.join(",", ids)).apply();
    }
    static void clearSnooze(Context c) { p(c).edit().remove("snoozeUntil").remove("snoozeIds").apply(); }

    static void setBubblePos(Context c, int side, float y) { p(c).edit().putInt("bubbleSide", side).putFloat("bubbleY", y).apply(); }

    static boolean screenLog(Context c) { return p(c).getBoolean("screenLog", false); }
    static void setScreenLog(Context c, boolean v) { p(c).edit().putBoolean("screenLog", v).apply(); }

    static String steps(Context c) {
        String v = p(c).getString("steps", DEFAULT_STEPS);
        // 갤럭시 폴드 펼친 화면은 '바로 안내시작' — 예전에 저장된 설정에도 한 번 더해 준다.
        if (!p(c).getBoolean("stepsFoldAdded", false)) {
            String[] lines = v.split("\n", -1);
            if (!lines[0].replaceAll("\\s+", "").contains("바로안내시작")) {
                lines[0] = lines[0] + "|바로 안내시작|바로안내시작";
                v = String.join("\n", lines);
            }
            p(c).edit().putString("steps", v).putBoolean("stepsFoldAdded", true).apply();
        }
        return v;
    }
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

    // ---------- 화면: 글자 크기 ----------
    static final String[] FONT_NAMES = {"더 작게", "작게", "보통", "크게", "더 크게"};
    static final float[] FONT_SCALES = {0.85f, 0.92f, 1.0f, 1.1f, 1.2f};
    static int fontLevel(Context c) { return Math.max(0, Math.min(4, p(c).getInt("fontLevel", 2))); }
    static void setFontLevel(Context c, int v) { p(c).edit().putInt("fontLevel", v).apply(); }

    // ---------- 위치 확인 간격 (모든 규칙 공통) ----------
    static final float DEF_FAR_KM = 3f, DEF_NEAR_KM = 1f;
    static final int DEF_SEC_FAR = 60, DEF_SEC_MID = 20, DEF_SEC_NEAR = 10, MIN_SEC = 5;
    static float farKm(Context c) { return p(c).getFloat("farKm", DEF_FAR_KM); }
    static float nearKm(Context c) { return p(c).getFloat("nearKm", DEF_NEAR_KM); }
    static int secFar(Context c) { return p(c).getInt("secFar", DEF_SEC_FAR); }
    static int secMid(Context c) { return p(c).getInt("secMid", DEF_SEC_MID); }
    static int secNear(Context c) { return p(c).getInt("secNear", DEF_SEC_NEAR); }
    static void setIntervals(Context c, float far, float near, int sf, int sm, int sn) {
        p(c).edit().putFloat("farKm", far).putFloat("nearKm", near)
                .putInt("secFar", sf).putInt("secMid", sm).putInt("secNear", sn).apply();
    }
    /** 남은 거리(m)에 맞는 확인 간격(ms) */
    static long intervalMs(Context c, float meters) {
        int sec = meters > farKm(c) * 1000 ? secFar(c) : meters > nearKm(c) * 1000 ? secMid(c) : secNear(c);
        return Math.max(MIN_SEC, sec) * 1000L;
    }
    static String km(float v) {
        return v == Math.round(v) ? String.valueOf(Math.round(v)) : String.valueOf(v);
    }
    static String intervalSummary(Context c) {
        return km(farKm(c)) + "km 넘게 " + secFar(c) + "초 · " + km(nearKm(c)) + "~" + km(farKm(c)) + "km " + secMid(c)
                + "초 · " + km(nearKm(c)) + "km 이내 " + secNear(c) + "초";
    }

    // ---------- 자동 안내시작 대기 ----------
    static void arm(Context c) { arm(c, ARM_MS); }
    static void arm(Context c, long ms) {
        long now = System.currentTimeMillis();
        p(c).edit().putLong("armUntil", now + ms).putLong("armedAt", now).putInt("step", 0).apply();
    }
    static void disarm(Context c) { p(c).edit().putLong("armUntil", 0).apply(); }
    static boolean armed(Context c) {
        return autoStart(c) && p(c).getLong("armUntil", 0) > System.currentTimeMillis();
    }
    static long armedAt(Context c) { return p(c).getLong("armedAt", 0); }
    static int step(Context c) { return p(c).getInt("step", 0); }
    static void nextStep(Context c, int next) {
        p(c).edit().putInt("step", next).putLong("armUntil", System.currentTimeMillis() + NEXT_STEP_MS).apply();
    }

    // ---------- 위치 자동 출발 규칙 ----------
    static final class Rule {
        String id, name, place, lat, lng, dest, firedDate;
        String firedHow = ""; // "off": 알림에서 오늘은 끄기, 그 외: 실행 완료
        int radius, start, end; // start/end: 0시부터 분
        int days;               // 요일 비트: 월=1, 화=2, 수=4, 목=8, 금=16, 토=32, 일=64
        boolean enabled;

        static final int WEEKDAYS = 0b0011111, EVERYDAY = 0b1111111;
        static final String[] DAY_NAMES = {"월", "화", "수", "목", "금", "토", "일"};

        JSONObject json() throws Exception {
            return new JSONObject().put("id", id).put("name", name).put("place", place).put("lat", lat).put("lng", lng)
                    .put("dest", dest).put("firedDate", firedDate == null ? "" : firedDate).put("firedHow", firedHow == null ? "" : firedHow)
                    .put("radius", radius).put("start", start).put("end", end)
                    .put("days", days).put("enabled", enabled);
        }

        static Rule from(JSONObject o) {
            Rule r = new Rule();
            r.id = o.optString("id"); r.name = o.optString("name", "출근");
            r.place = o.optString("place");
            r.lat = o.optString("lat"); r.lng = o.optString("lng");
            r.dest = o.optString("dest"); r.firedDate = o.optString("firedDate"); r.firedHow = o.optString("firedHow");
            r.radius = snapRadius(o.optInt("radius", 300)); r.start = o.optInt("start", 420); r.end = o.optInt("end", 480);
            // 예전 '평일만' 설정을 요일 비트로 옮김
            r.days = o.has("days") ? o.optInt("days", WEEKDAYS) : (o.optBoolean("weekdays", true) ? WEEKDAYS : EVERYDAY);
            r.enabled = o.optBoolean("enabled", true);
            return r;
        }

        /** Calendar.DAY_OF_WEEK(일=1..토=7) → 비트 */
        static int bitOf(int calDow) { return 1 << ((calDow + 5) % 7); }

        static String hm(int m) { return String.format(Locale.KOREA, "%02d:%02d", m / 60, m % 60); }

        String daysText() {
            if (days == EVERYDAY) return "매일";
            if (days == WEEKDAYS) return "평일 (월~금)";
            if (days == 0b1100000) return "주말";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 7; i++) if ((days & (1 << i)) != 0) sb.append(sb.length() > 0 ? " " : "").append(DAY_NAMES[i]);
            return sb.length() > 0 ? sb.toString() : "요일 없음";
        }

        /** 100m ~ 1km, 50m 단계. */
        static int snapRadius(int r) {
            int v = (int) Math.round(r / 50.0) * 50;
            return Math.max(100, Math.min(1000, v));
        }

        String route() { return place + " " + radius + "m → " + dest; }
    }

    static List<Rule> rules(Context c) {
        List<Rule> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("rules", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Rule.from(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    static void saveRules(Context c, List<Rule> list) {
        JSONArray a = new JSONArray();
        try { for (Rule r : list) a.put(r.json()); } catch (Exception ignored) {}
        p(c).edit().putString("rules", a.toString()).apply();
    }

    static void putRule(Context c, Rule nr) {
        List<Rule> list = rules(c);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(nr.id)) { list.set(i, nr); saveRules(c, list); return; }
        }
        list.add(nr);
        saveRules(c, list);
    }

    static void removeRule(Context c, String id) {
        List<Rule> list = rules(c);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id.equals(id)) list.remove(i);
        saveRules(c, list);
    }

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(new Date()); }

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
