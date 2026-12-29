package com.sunrise.maptohelper;

import android.app.Notification;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 네이버지도 길안내 알림을 읽어서 남은 역 수를 버블로 띄운다.
 * 알림 글자 "하차까지 4개 역"에서 숫자를, 오른쪽 기차 아이콘에서 호선 색을 가져온다.
 */
public class NotiWatch extends NotificationListenerService {

    private static final Pattern LEFT = Pattern.compile("(\\d+)\\s*개\\s*(?:역|정거장)");
    static NotiWatch instance;

    private Bubble bubble;
    private String key;       // 지금 따라가는 네이버지도 알림
    private int last = -1;    // 마지막으로 보여 준 남은 역 수
    private int color;        // 마지막으로 읽은 호선 색 (0 = 모름)
    private String logged = "";
    private String colorFrom = "";  // 색을 어디서 읽었는지 (기록용)
    private String colorAll = "";   // 세 곳에서 읽은 색 전부 (기록용)
    private boolean dumped;         // 색을 못 읽었을 때 알림 내용을 한 번만 기록

    @Override
    public void onListenerConnected() {
        instance = this;
        bubble = new Bubble(this);
        try {
            for (StatusBarNotification s : getActiveNotifications()) onNotificationPosted(s);
        } catch (Exception ignored) {}
    }

    @Override
    public void onListenerDisconnected() {
        if (bubble != null) bubble.hide();
        instance = null;
    }

    @Override
    public void onDestroy() {
        if (bubble != null) bubble.hide();
        instance = null;
        super.onDestroy();
    }

    /** 설정에서 버블 크기를 바꿀 때 */
    static void resize() {
        NotiWatch w = instance;
        if (w != null && w.bubble != null) w.bubble.resize();
    }

    /** 설정에서 버블을 켜고 끌 때 */
    static void refresh() {
        NotiWatch w = instance;
        if (w == null) return;
        if (!w.enabled()) { w.reset(); return; }
        try {
            for (StatusBarNotification s : w.getActiveNotifications()) w.onNotificationPosted(s);
        } catch (Exception ignored) {}
    }

    private boolean enabled() {
        return Store.bubble(this) && Settings.canDrawOverlays(this);
    }

    private void reset() {
        dumped = false;
        key = null;
        last = -1;
        color = 0;
        if (bubble != null) bubble.end();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || !Store.NMAP_PKG.equals(sbn.getPackageName())) return;
        if (!enabled()) { reset(); return; }
        Notification n = sbn.getNotification();
        String text = textOf(n);
        boolean nav = sbn.getKey().equals(key) || text.contains("하차") || hasEndAction(n);
        if (!nav) return; // 길안내 알림이 아님
        key = sbn.getKey();
        Matcher m = LEFT.matcher(text);
        if (m.find()) {
            int left = Integer.parseInt(m.group(1));
            int c = lineColor(n);
            if (c != 0) color = c;
            if (left == 1 && last != 1) buzz();
            if (left != last || !text.equals(logged)) {
                logged = text;
                Store.log(this, "버블: " + left + "개 역 (색 " + (color == 0 ? "모름" : String.format("#%06X", color & 0xFFFFFF) + ", " + colorFrom) + ") — " + colorAll);
            }
            last = left;
            bubble.show(left, color);
        } else {
            // 숫자가 없는 구간: 1개 남았다가 없어졌으면 하차(✓ 후 도보), 아니면 도보·환승
            if (!text.equals(logged)) { logged = text; Store.log(this, "버블: 도보 구간"); }
            if (last == 1) bubble.done(color);
            else if (last != -2) bubble.walk();
            last = -2;
        }
    }

    /** 네이버지도 길안내 알림에는 '안내종료' 버튼이 있다 */
    private static boolean hasEndAction(Notification n) {
        if (n.actions == null) return false;
        for (Notification.Action a : n.actions) {
            if (a.title != null && a.title.toString().replace(" ", "").contains("안내종료")) return true;
        }
        return false;
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null && sbn.getKey().equals(key)) reset();
    }

    private static String textOf(Notification n) {
        Bundle e = n.extras;
        if (e == null) return "";
        StringBuilder b = new StringBuilder();
        for (String k : new String[]{Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT}) {
            CharSequence cs = e.getCharSequence(k);
            if (cs != null) b.append(cs).append('\n');
        }
        CharSequence[] lines = e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (lines != null) for (CharSequence l : lines) b.append(l).append('\n');
        return b.toString();
    }

    /**
     * 호선 색 찾기. 순서대로:
     * 1) 진행 막대 구간 색 (안드로이드 16 진행 알림: 지금 타는 구간의 색)
     * 2) 큰 아이콘(기차 아이콘)에서 가장 많이 쓰인 선명한 색
     * 3) 알림 강조색 (네이버 초록이면 무시)
     */
    private int lineColor(Notification n) {
        Bundle e = n.extras;
        colorAll = "구간 " + hex(segmentColor(e)) + " · 아이콘 " + hex(iconColor(n)) + " · 알림색 " + hex(n.color)
                + " · " + segmentDump(e);
        int c = segmentColor(e);
        if (c != 0) { colorFrom = "구간"; return c; }
        c = iconColor(n);
        if (c != 0) { colorFrom = "아이콘"; return c; }
        c = n.color;
        if (c != 0 && c != Notification.COLOR_DEFAULT && vivid(c) && !nearNaverGreen(c)) { colorFrom = "알림색"; return c; }
        if (!dumped && e != null) { // 다음에 고칠 수 있게 무엇이 들어 있었는지 남긴다
            dumped = true;
            StringBuilder b = new StringBuilder("버블: 색 못 읽음. 알림 키 =");
            for (String k : e.keySet()) b.append(' ').append(k);
            b.append(" / 큰 아이콘 ").append(n.getLargeIcon() == null ? "없음" : "있음");
            b.append(" / 강조색 ").append(String.format("#%06X", n.color & 0xFFFFFF));
            Store.log(this, b.toString());
        }
        return 0;
    }

    private static String hex(int c) { return c == 0 ? "없음" : String.format("#%06X", c & 0xFFFFFF); }

    /** 진행 막대 정보: 현재 위치와 구간별 길이·색 */
    @SuppressWarnings("deprecation")
    private static String segmentDump(Bundle e) {
        if (e == null) return "알림 내용 없음";
        Object o = e.get("android.progressSegments");
        StringBuilder b = new StringBuilder("진행 ").append(e.getInt("android.progress", -1)).append('/').append(e.getInt("android.progressMax", -1));
        if (!(o instanceof java.util.List)) return b.append(" 구간 없음").toString();
        b.append(" 구간");
        for (Object x : (java.util.List<?>) o) {
            if (!(x instanceof Bundle)) continue;
            Bundle seg = (Bundle) x;
            b.append(" [").append(seg.getInt("length", 0));
            for (String k : seg.keySet()) if (k.toLowerCase().contains("color")) b.append(' ').append(hex(seg.getInt(k, 0)));
            b.append(']');
        }
        return b.toString();
    }

    private static boolean vivid(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        return hsv[1] >= 0.3f && hsv[2] >= 0.25f;
    }

    private static boolean nearNaverGreen(int c) {
        return Math.abs(Color.red(c) - 0x03) + Math.abs(Color.green(c) - 0xC7) + Math.abs(Color.blue(c) - 0x5A) < 60;
    }

    /** 진행 막대 구간 목록에서 지금 위치가 속한 구간의 색 */
    @SuppressWarnings("deprecation")
    private static int segmentColor(Bundle e) {
        if (e == null) return 0;
        Object o = e.get("android.progressSegments");
        if (!(o instanceof java.util.List)) return 0;
        java.util.List<?> list = (java.util.List<?>) o;
        int progress = e.getInt("android.progress", -1);
        int at = 0, firstVivid = 0;
        for (Object x : list) {
            if (!(x instanceof Bundle)) continue;
            Bundle seg = (Bundle) x;
            int len = seg.getInt("length", 0);
            int col = seg.getInt("colorInt", 0);
            if (col == 0) for (String k : seg.keySet()) if (k.toLowerCase().contains("color")) col = seg.getInt(k, 0);
            boolean ok = col != 0 && vivid(col);
            if (ok && firstVivid == 0) firstVivid = col;
            if (progress >= 0 && progress >= at && progress < at + len && ok) return col;
            at += len;
        }
        return firstVivid;
    }

    /** 알림의 큰 아이콘(호선 기차 아이콘)에서 가장 많이 쓰인 선명한 색. 못 찾으면 0. */
    private int iconColor(Notification n) {
        try {
            Icon icon = n.getLargeIcon();
            if (icon == null) return 0;
            Drawable d = icon.loadDrawable(this);
            if (d == null) return 0;
            int s = 48;
            Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bm);
            d.setBounds(0, 0, s, s);
            d.draw(cv);
            int[] px = new int[s * s];
            bm.getPixels(px, 0, s, 0, 0, s, s);
            bm.recycle();
            int bins = 36;
            int[] cnt = new int[bins];
            long[] r = new long[bins], g = new long[bins], bl = new long[bins];
            float[] hsv = new float[3];
            for (int p : px) {
                if (Color.alpha(p) < 200) continue;
                Color.colorToHSV(p, hsv);
                if (hsv[1] < 0.3f || hsv[2] < 0.25f) continue; // 흰 기차 그림·회색 테두리는 빼고
                int i = Math.min(bins - 1, (int) (hsv[0] / 360f * bins));
                cnt[i]++;
                r[i] += Color.red(p); g[i] += Color.green(p); bl[i] += Color.blue(p);
            }
            int best = -1;
            for (int i = 0; i < bins; i++) if (best < 0 || cnt[i] > cnt[best]) best = i;
            if (best < 0 || cnt[best] < 20) return 0;
            int k = cnt[best];
            return Color.rgb((int) (r[best] / k), (int) (g[best] / k), (int) (bl[best] / k));
        } catch (Exception e) {
            return 0;
        }
    }

    private void buzz() {
        try {
            Vibrator v = Build.VERSION.SDK_INT >= 31
                    ? getSystemService(VibratorManager.class).getDefaultVibrator()
                    : (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) {}
    }
}
