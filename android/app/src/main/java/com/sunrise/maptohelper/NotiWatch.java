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
        color = 0;
        if (bubble != null) bubble.end();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || !Store.NMAP_PKG.equals(sbn.getPackageName())) return;
        if (!enabled()) { reset(); return; }
        Notification n = sbn.getNotification();
        String text = textOf(n);
        if (!text.contains("하차")) return; // 길안내 알림이 아님
        Matcher m = LEFT.matcher(text);
        if (m.find()) {
            int left = Integer.parseInt(m.group(1));
            int c = iconColor(n);
            if (c != 0) color = c;
            key = sbn.getKey();
            if (left == 1 && last != 1) buzz();
            if (left != last || !text.equals(logged)) {
                logged = text;
                Store.log(this, "버블: " + left + "개 역 (색 " + (color == 0 ? "모름" : String.format("#%06X", color & 0xFFFFFF)) + ")");
            }
            last = left;
            bubble.show(left, color);
        } else if (sbn.getKey().equals(key)) {
            // 숫자가 사라졌다: 1개 남았다가 없어졌으면 하차, 아니면 (도보·환승 등) 잠시 숨김
            if (last == 1 || last == 0) { bubble.done(color); last = -1; }
            else bubble.pause();
        }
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
