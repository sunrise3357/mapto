package com.sunrise.maptohelper;

import android.app.Notification;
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
        key = null;
        last = -1;
        color = BUBBLE_BLUE;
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
            color = BUBBLE_BLUE;
            if (left == 1 && last != 1) buzz();
            if (left != last || !text.equals(logged)) {
                logged = text;
                Store.log(this, "버블: " + left + "개 역 (색 " + String.format("#%06X", color & 0xFFFFFF) + ")");
            }
            last = left;
            bubble.show(left, color);
        } else {
            // 숫자가 없음: 알림에 '하차'가 있으면 이번 역 하차(유지), 없으면 도보·환승
            boolean off = text.contains("하차");
            if (!text.equals(logged)) {
                logged = text;
                Store.log(this, "버블: " + (off ? "하차" : "도보 구간") + " — \"" + (text.length() > 80 ? text.substring(0, 80) : text) + "\"");
            }
            if (off) {
                if (last != 0) { buzz(); bubble.done(color); }
                last = 0;
            } else {
                if (last != -2) bubble.walk();
                last = -2;
            }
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

    /** 버블 색은 파랑 고정 (네이버 알림에서 호선 색을 읽을 수 없어서) */
    static final int BUBBLE_BLUE = 0xFF3083F2;

    private void buzz() {
        try {
            Vibrator v = Build.VERSION.SDK_INT >= 31
                    ? getSystemService(VibratorManager.class).getDefaultVibrator()
                    : (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) {}
    }
}
