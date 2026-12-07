package com.sunrise.maptohelper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.List;

/**
 * 출근 시간대에만 켜지는 위치 감시.
 * 정한 장소(예: 강일역) 반경에 들어오면 목적지(예: 회현역1번출구) 길안내를 열고 안내시작을 누르게 한다.
 */
public class WatchService extends Service implements LocationListener {

    static volatile boolean running;

    private static final String CH_WATCH = "watch", CH_FIRE = "fire";
    private static final int NID_WATCH = 1, NID_FIRE = 2;
    private static final String ACT_STOP_TODAY = "stop_today", ACT_TEST = "test";
    private static final long FIRE_ARM_MS = 10 * 60_000; // 화면이 잠겨 있어도 풀면 바로 누르도록 10분

    private final Handler h = new Handler(Looper.getMainLooper());
    private LocationManager lm;
    private long lastDistLog;

    private final Runnable minuteCheck = new Runnable() {
        @Override public void run() {
            if (Scheduler.activeNow(WatchService.this).isEmpty()) { finish("시간대 끝"); return; }
            h.postDelayed(this, 60_000);
        }
    };

    static void start(Context c) {
        try {
            c.startForegroundService(new Intent(c, WatchService.class));
        } catch (Exception e) {
            Store.log(c, "위치 감시 시작 실패: " + e.getClass().getSimpleName());
        }
    }

    /** 위치와 상관없이 seconds초 뒤 첫 번째 규칙을 실행해 본다 (백그라운드 실행 시험). */
    static void test(Context c, String ruleId) {
        c.startForegroundService(new Intent(c, WatchService.class).setAction(ACT_TEST).putExtra("rule", ruleId));
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        channels();
        String act = intent == null ? null : intent.getAction();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NID_WATCH, watchNotification(act), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(NID_WATCH, watchNotification(act));
            }
        } catch (Exception e) {
            Store.log(this, "위치 감시 시작 실패(권한?): " + e.getClass().getSimpleName());
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;

        if (ACT_STOP_TODAY.equals(act)) {
            String today = Store.today();
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (Store.Rule r : Scheduler.activeNow(this)) ids.add(r.id);
            List<Store.Rule> all = Store.rules(this);
            for (Store.Rule r : all) if (ids.contains(r.id)) r.firedDate = today;
            Store.saveRules(this, all);
            finish("오늘은 끄기");
            return START_NOT_STICKY;
        }

        if (ACT_TEST.equals(act)) {
            String id = intent.getStringExtra("rule");
            Store.log(this, "시험: 15초 뒤 실행");
            h.postDelayed(() -> {
                for (Store.Rule r : Store.rules(this)) if (r.id.equals(id)) { fire(r, true); break; }
                if (Scheduler.activeNow(this).isEmpty()) finish("시험 끝");
            }, 15_000);
            if (Scheduler.activeNow(this).isEmpty()) return START_NOT_STICKY;
        }

        List<Store.Rule> active = Scheduler.activeNow(this);
        if (active.isEmpty()) { finish("감시할 규칙 없음"); return START_NOT_STICKY; }
        if (lm == null) startLocation();
        h.removeCallbacks(minuteCheck);
        h.postDelayed(minuteCheck, 60_000);
        return START_STICKY;
    }

    private void startLocation() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            finish("위치 권한 없음");
            return;
        }
        lm = getSystemService(LocationManager.class);
        Store.log(this, "위치 감시 시작");
        try {
            boolean any = false;
            if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, 10_000, 0, this, Looper.getMainLooper());
                any = true;
            } else {
                for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                    if (lm.getAllProviders().contains(p)) {
                        lm.requestLocationUpdates(p, 10_000, 0, this, Looper.getMainLooper());
                        any = true;
                    }
                }
            }
            if (!any) { finish("위치 제공자 없음"); return; }
            for (String p : lm.getAllProviders()) {
                Location last = lm.getLastKnownLocation(p);
                if (last != null && System.currentTimeMillis() - last.getTime() < 120_000) onLocationChanged(last);
            }
        } catch (SecurityException e) {
            finish("위치 권한 없음");
        }
    }

    @Override
    public void onLocationChanged(Location loc) {
        List<Store.Rule> active = Scheduler.activeNow(this);
        if (active.isEmpty()) { finish("시간대 끝"); return; }
        long now = System.currentTimeMillis();
        for (Store.Rule r : active) {
            float[] d = new float[1];
            try {
                Location.distanceBetween(loc.getLatitude(), loc.getLongitude(),
                        Double.parseDouble(r.lat), Double.parseDouble(r.lng), d);
            } catch (Exception e) { continue; }
            if (now - lastDistLog > 60_000) {
                Store.log(this, r.place + "까지 " + Math.round(d[0]) + "m (정확도 " + Math.round(loc.getAccuracy()) + "m)");
            }
            if (d[0] <= r.radius) {
                fire(r, false);
                break;
            }
        }
        if (now - lastDistLog > 60_000) lastDistLog = now;
        if (Scheduler.activeNow(this).isEmpty()) finish("오늘 할 일 끝");
    }

    private void fire(Store.Rule r, boolean test) {
        if (!test) {
            List<Store.Rule> all = Store.rules(this);
            for (Store.Rule x : all) if (x.id.equals(r.id)) x.firedDate = Store.today();
            Store.saveRules(this, all);
        }
        Store.log(this, (test ? "[시험] " : "") + r.place + " 도착 → " + r.dest + " 안내 시작");
        notifyFired(r);

        Store.Dest d = Store.find(this, r.dest);
        if (d != null && d.hasCoord()) {
            Launcher.openRoute(this, Launcher.routeUri(d), r.dest, FIRE_ARM_MS);
            return;
        }
        new Thread(() -> {
            List<Launcher.Place> res = Launcher.search(r.dest);
            h.post(() -> {
                if (res.isEmpty()) { Launcher.openNmap(this, Launcher.searchUri(r.dest)); return; }
                Store.Dest nd = new Store.Dest(r.dest, res.get(0).lat, res.get(0).lng);
                Store.upsert(this, nd);
                Launcher.openRoute(this, Launcher.routeUri(nd), r.dest, FIRE_ARM_MS);
            });
        }).start();
    }

    private void finish(String why) {
        Store.log(this, "위치 감시 종료: " + why);
        h.removeCallbacksAndMessages(null);
        if (lm != null) { try { lm.removeUpdates(this); } catch (Exception ignored) {} lm = null; }
        running = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        Scheduler.setAlarm(this); // 다음 알람
    }

    @Override public void onDestroy() {
        if (lm != null) { try { lm.removeUpdates(this); } catch (Exception ignored) {} }
        h.removeCallbacksAndMessages(null);
        running = false;
        super.onDestroy();
    }

    // 일부 기기에서 필요한 구형 콜백
    @Override public void onProviderEnabled(String p) {}
    @Override public void onProviderDisabled(String p) {}
    @Override public void onStatusChanged(String p, int s, android.os.Bundle b) {}

    // ---------------------------------------------------------------- 알림
    private void channels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel w = new NotificationChannel(CH_WATCH, "출근 위치 감시 중", NotificationManager.IMPORTANCE_LOW);
        w.setShowBadge(false);
        nm.createNotificationChannel(w);
        nm.createNotificationChannel(new NotificationChannel(CH_FIRE, "자동 출발 알림", NotificationManager.IMPORTANCE_HIGH));
    }

    private Notification watchNotification(String act) {
        StringBuilder sb = new StringBuilder();
        for (Store.Rule r : Scheduler.activeNow(this)) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(r.place).append(" → ").append(r.dest).append(" (").append(Store.Rule.hm(r.end)).append("까지)");
        }
        if (ACT_TEST.equals(act)) sb.setLength(0);
        PendingIntent stop = PendingIntent.getService(this, 3,
                new Intent(this, WatchService.class).setAction(ACT_STOP_TODAY),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open = PendingIntent.getActivity(this, 4, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH_WATCH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(ACT_TEST.equals(act) ? "지도도우미 시험 중 (15초 뒤 실행)" : "출근 위치 감시 중")
                .setContentText(sb.length() > 0 ? sb.toString() : "지도도우미")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "오늘은 끄기", stop).build())
                .build();
    }

    private void notifyFired(Store.Rule r) {
        PendingIntent open = PendingIntent.getActivity(this, r.id.hashCode(),
                LaunchActivity.forDest(this, r.dest).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CH_FIRE)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(r.dest + " 길안내 시작")
                .setContentText(r.place + " 도착 — 안 열렸으면 눌러서 열기")
                .setContentIntent(open)
                .setAutoCancel(true)
                .setTimeoutAfter(15 * 60_000)
                .build();
        getSystemService(NotificationManager.class).notify(NID_FIRE, n);
    }
}
