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
    // 홈 화면 상태 블록용 (알림에는 쓰지 않는다)
    static volatile String liveStatus;
    static volatile float liveDist = -1;       // 출발 장소까지 남은 거리(m), 모르면 -1
    static volatile int liveIntervalSec;
    static volatile String livePendingDest;   // 도착해서 길안내를 여는 중이면 목적지 이름
    private static WatchService instance;

    private static final String CH_WATCH = "watch2", CH_FIRE = "fire";
    private static final int NID_WATCH = 1, NID_FIRE = 2, NID_SNOOZE = 3;
    private static final String ACT_STOP_TODAY = "stop_today", ACT_TEST = "test", ACT_SNOOZE = "snooze";
    private static final long FIRE_ARM_MS = 10 * 60_000; // 화면이 잠겨 있어도 풀면 바로 누르도록 10분

    private final Handler h = new Handler(Looper.getMainLooper());
    private LocationManager lm;
    private long lastDistLog, startedAt;
    private Store.Rule pendingRule; // 도착해서 길안내를 연 규칙 (안내 시작을 기다리는 중)
    private boolean testing;
    // 알림에 보여 줄 가장 가까운 장소까지 거리
    private String nearPlace;
    private float nearDist = -1, nearRadius;

    /** 길안내를 열었는데 시간 안에 안내가 시작되지 않으면: 눌러서 여는 알림을 남기고 끝낸다. */
    private final Runnable fireTimeout = () -> {
        if (pendingRule != null) notifyFired(pendingRule);
        finish("안내시작 대기 시간 초과");
    };

    private final Runnable minuteCheck = new Runnable() {
        @Override public void run() {
            if (pendingRule == null && Scheduler.activeNow(WatchService.this).isEmpty()) { finish("시간대 끝"); return; }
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

    /** 네이버지도 안내가 시작됨: 오늘 감시를 끝내고 오늘도출근 알림을 모두 지운다. */
    static void guidanceStarted(Context c, String why) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.cancel(NID_FIRE);
        WatchService s = instance;
        if (s == null || !running) return;
        String today = Store.today();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (Store.Rule r : Scheduler.activeNow(s)) ids.add(r.id);
        if (!ids.isEmpty()) {
            List<Store.Rule> all = Store.rules(s);
            for (Store.Rule r : all) if (ids.contains(r.id)) { r.firedDate = today; r.firedHow = ""; }
            Store.saveRules(s, all);
        }
        Store.clearSnooze(s);
        s.finish("안내 시작됨 (" + why + ")");
        nm.cancel(NID_FIRE);
    }

    /** 감시 알림을 밀어서 지웠을 때 다시 띄운다. */
    static void repost() {
        WatchService s = instance;
        if (s == null || !running) return;
        s.getSystemService(NotificationManager.class).notify(NID_WATCH, s.watchNotification());
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        channels();
        String act = intent == null ? null : intent.getAction();
        instance = this;
        if (!running) startedAt = System.currentTimeMillis();
        if (ACT_TEST.equals(act)) testing = true;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NID_WATCH, watchNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(NID_WATCH, watchNotification());
            }
        } catch (Exception e) {
            Store.log(this, "위치 감시 시작 실패(권한?): " + e.getClass().getSimpleName());
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;

        cancelSnoozeNote(this);

        if (ACT_SNOOZE.equals(act) && pendingRule == null) {
            int min = intent.getIntExtra("min", 30);
            List<String> ids = new java.util.ArrayList<>();
            for (Store.Rule r : Scheduler.activeNow(this)) ids.add(r.id);
            if (!ids.isEmpty()) {
                long until = System.currentTimeMillis() + min * 60_000L;
                Store.setSnooze(this, ids, until);
                finish(min + "분 뒤 다시 확인");
                postSnoozeNote(until);
                return START_NOT_STICKY;
            }
        }

        if (ACT_STOP_TODAY.equals(act)) {
            Store.clearSnooze(this);
            String today = Store.today();
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (Store.Rule r : Scheduler.activeNow(this)) ids.add(r.id);
            List<Store.Rule> all = Store.rules(this);
            for (Store.Rule r : all) if (ids.contains(r.id)) { r.firedDate = today; r.firedHow = "off"; }
            Store.saveRules(this, all);
            finish("오늘은 끄기");
            return START_NOT_STICKY;
        }

        if (ACT_TEST.equals(act)) {
            String id = intent.getStringExtra("rule");
            Store.log(this, "시험: 15초 뒤 실행");
            h.postDelayed(() -> {
                for (Store.Rule r : Store.rules(this)) if (r.id.equals(id)) { fire(r, true); break; }
                if (pendingRule == null && Scheduler.activeNow(this).isEmpty()) finish("시험 끝");
            }, 15_000);
            if (Scheduler.activeNow(this).isEmpty()) return START_NOT_STICKY;
        }

        if (pendingRule != null) return START_STICKY; // 안내 시작 기다리는 중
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
            if (!requestUpdates(Store.secMid(this) * 1000L)) { finish("위치 제공자 없음"); return; }
            List<String> providers = lm.getAllProviders();
            for (String p : providers) {
                if (lm == null) break; // 마지막 위치로 이미 실행·종료된 경우
                Location last = lm.getLastKnownLocation(p);
                if (last != null && System.currentTimeMillis() - last.getTime() < 120_000) onLocationChanged(last);
            }
        } catch (SecurityException e) {
            finish("위치 권한 없음");
        }
    }

    // 거리별 확인 간격 (설정 → 위치 확인 간격): 멀면 드물게, 가까우면 자주.
    // 기준은 화면에 보이는 것과 같은 '출발 장소(역) 중심까지 거리'.
    private long intervalMs;
    private boolean highAcc;

    private long intervalFor(float meters) { return Store.intervalMs(this, meters); }
    private boolean nearTier(float meters) { return meters <= Store.nearKm(this) * 1000; }

    private boolean requestUpdates(long ms) throws SecurityException { return requestUpdates(ms, false); }

    /**
     * 위치 요청을 주어진 간격·정확도로 (다시) 등록한다. 같으면 그대로 둔다.
     * 같은 리스너로 다시 요청하면 기존 요청이 교체되므로 먼저 지우지 않는다 (지우면 첫 위치를 다시 기다리느라 멈춘 것처럼 보임).
     */
    private boolean requestUpdates(long ms, boolean high) throws SecurityException {
        if (lm == null) return false;
        if (ms == intervalMs && high == highAcc) return true;
        boolean any = false;
        if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) {
            android.location.LocationRequest req = new android.location.LocationRequest.Builder(ms)
                    .setQuality(high ? android.location.LocationRequest.QUALITY_HIGH_ACCURACY
                            : android.location.LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                    .setMinUpdateIntervalMillis(Math.min(ms, 5000))
                    .build();
            lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, req, getMainExecutor(), this);
            any = true;
        } else {
            for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                if (lm.getAllProviders().contains(p)) {
                    lm.requestLocationUpdates(p, ms, 0, this, Looper.getMainLooper());
                    any = true;
                }
            }
        }
        if (any) {
            if (intervalMs != 0) Store.log(this, "확인 간격 " + (ms / 1000) + "초" + (high ? " (높은 정확도)" : "") + "로 변경");
            intervalMs = ms;
            highAcc = high;
        }
        return any;
    }

    @Override
    public void onLocationChanged(Location loc) {
        if (pendingRule != null) return;
        List<Store.Rule> active = Scheduler.activeNow(this);
        if (active.isEmpty()) { finish("시간대 끝"); return; }
        long now = System.currentTimeMillis();
        float nearest = Float.MAX_VALUE;
        float nearestCenter = Float.MAX_VALUE; // 확인 간격 기준 (역 중심까지)
        nearPlace = null;
        for (Store.Rule r : active) {
            float[] d = new float[1];
            try {
                Location.distanceBetween(loc.getLatitude(), loc.getLongitude(),
                        Double.parseDouble(r.lat), Double.parseDouble(r.lng), d);
            } catch (Exception e) { continue; }
            if (now - lastDistLog > 60_000) {
                Store.log(this, r.place + "까지 " + Math.round(d[0]) + "m (정확도 " + Math.round(loc.getAccuracy()) + "m)");
            }
            nearestCenter = Math.min(nearestCenter, d[0]);
            if (d[0] <= r.radius) {
                fire(r, false);
                break;
            }
            if (d[0] - r.radius < nearest) {
                nearest = d[0] - r.radius;
                nearPlace = r.place;
                nearDist = d[0];
                nearRadius = r.radius;
            }
        }
        if (now - lastDistLog > 60_000) lastDistLog = now;
        if (pendingRule != null) return;
        if (Scheduler.activeNow(this).isEmpty()) { finish("오늘 할 일 끝"); return; }
        if (nearest != Float.MAX_VALUE) {
            try { requestUpdates(intervalFor(nearestCenter), nearTier(nearestCenter)); } catch (SecurityException e) { finish("위치 권한 없음"); return; }
        }
        // 남은 거리는 알림이 아니라 홈 화면 상태 카드에만 보여 준다 (알림은 고정 문구).
        if (nearPlace != null) {
            liveStatus = nearPlace + "까지 " + fmtDist(nearDist) + " 남음 · " + (intervalMs / 1000) + "초마다 확인";
            liveDist = nearDist;
            liveIntervalSec = (int) (intervalMs / 1000);
        }
    }

    private void fire(Store.Rule r, boolean test) {
        if (!test) {
            List<Store.Rule> all = Store.rules(this);
            for (Store.Rule x : all) if (x.id.equals(r.id)) { x.firedDate = Store.today(); x.firedHow = ""; }
            Store.saveRules(this, all);
        }
        if (!test) Store.clearSnooze(this);
        Store.log(this, (test ? "[시험] " : "") + r.place + " 도착 → " + r.dest + " 길안내 열기");

        // 위치는 더 볼 필요 없음. 감시 알림은 '길안내 여는 중'으로 바꾸고 안내가 시작될 때까지 유지.
        pendingRule = r;
        liveStatus = r.dest + " 길안내 여는 중";
        livePendingDest = r.dest;
        if (lm != null) { try { lm.removeUpdates(this); } catch (Exception ignored) {} lm = null; }
        intervalMs = 0;
        highAcc = false;
        h.removeCallbacks(minuteCheck);
        h.removeCallbacks(fireTimeout);
        h.postDelayed(fireTimeout, FIRE_ARM_MS);
        getSystemService(NotificationManager.class).notify(NID_WATCH, watchNotification());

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
        intervalMs = 0;
        highAcc = false;
        running = false;
        pendingRule = null;
        testing = false;
        liveStatus = null;
        liveDist = -1;
        livePendingDest = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        Scheduler.setAlarm(this); // 다음 알람
    }

    @Override public void onDestroy() {
        if (lm != null) { try { lm.removeUpdates(this); } catch (Exception ignored) {} }
        h.removeCallbacksAndMessages(null);
        running = false;
        if (instance == this) instance = null;
        super.onDestroy();
    }

    // 일부 기기에서 필요한 구형 콜백
    @Override public void onProviderEnabled(String p) {}
    @Override public void onProviderDisabled(String p) {}
    @Override public void onStatusChanged(String p, int s, android.os.Bundle b) {}

    // ---------------------------------------------------------------- 알림
    private void channels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.deleteNotificationChannel("watch"); // 예전 '조용한 알림' 채널
        // 소리·진동 없이, 하지만 '조용한 알림' 칸이 아니라 위쪽에 보이도록 기본 중요도.
        NotificationChannel w = new NotificationChannel(CH_WATCH, "출근 위치 감시 중", NotificationManager.IMPORTANCE_DEFAULT);
        w.setSound(null, null);
        w.enableVibration(false);
        w.setShowBadge(false);
        nm.createNotificationChannel(w);
        nm.createNotificationChannel(new NotificationChannel(CH_FIRE, "자동 출발 알림", NotificationManager.IMPORTANCE_HIGH));
    }

    private Notification watchNotification() {
        String title, body;
        PendingIntent content;
        if (pendingRule != null) {
            title = pendingRule.dest + " 길안내 여는 중";
            body = "잠금을 풀면 안내시작을 누릅니다 · 안 열렸으면 눌러서 열기";
            content = PendingIntent.getActivity(this, 5,
                    LaunchActivity.forDest(this, pendingRule.dest).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        } else {
            List<Store.Rule> act = Scheduler.activeNow(this);
            StringBuilder sb = new StringBuilder();
            for (Store.Rule r : act) {
                if (sb.length() > 0) sb.append("\n");
                sb.append(r.place).append(" → ").append(r.dest).append(" · ").append(Store.Rule.hm(r.end)).append("까지");
            }
            if (testing) title = "오늘도출근 시험 중 (15초 뒤 실행)";
            else title = (act.size() == 1 ? act.get(0).name + " " : "") + "위치 모니터링 중";
            body = sb.length() > 0 ? sb.toString() : "오늘도출근";
            content = PendingIntent.getActivity(this, 4, new Intent(this, MainActivity.class),
                    PendingIntent.FLAG_IMMUTABLE);
        }
        PendingIntent stop = PendingIntent.getService(this, 3,
                new Intent(this, WatchService.class).setAction(ACT_STOP_TODAY),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent again = PendingIntent.getBroadcast(this, 6,
                new Intent(this, Scheduler.class).setAction(Scheduler.ACT_REPOST),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent s30 = snoozeIntent(30), s60 = snoozeIntent(60);
        android.os.Bundle ex = new android.os.Bundle();
        ex.putBoolean("android.requestPromotedOngoing", true); // 안드로이드 16+: 상태표시줄 '실시간 알림'으로 맨 앞에
        Notification.Builder b = new Notification.Builder(this, CH_WATCH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(content)
                .setDeleteIntent(again) // 밀어서 지워도 다시 띄움
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory("navigation")
                .setShowWhen(false)
                .addExtras(ex);
        if (pendingRule == null && !testing) {
            b.addAction(new Notification.Action.Builder(null, "30분 뒤", s30).build());
            b.addAction(new Notification.Action.Builder(null, "1시간 뒤", s60).build());
        }
        return b.addAction(new Notification.Action.Builder(null, "오늘은 끄기", stop).build()).build();
    }

    private PendingIntent snoozeIntent(int min) {
        return PendingIntent.getService(this, 100 + min,
                new Intent(this, WatchService.class).setAction(ACT_SNOOZE).putExtra("min", min),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** 쉬는 동안 남겨 두는 알림: 'HH:MM에 다시 확인' + 지금 다시 시작 / 오늘은 끄기 */
    private void postSnoozeNote(long until) {
        String name = "";
        java.util.Set<String> ids = Store.snoozeIds(this);
        for (Store.Rule r : Store.rules(this)) if (ids.contains(r.id)) { name = r.name + " · "; break; }
        String hm = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.KOREA).format(new java.util.Date(until));
        PendingIntent resume = PendingIntent.getBroadcast(this, 7,
                new Intent(this, Scheduler.class).setAction(Scheduler.ACT_RESUME),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent off = PendingIntent.getBroadcast(this, 8,
                new Intent(this, Scheduler.class).setAction(Scheduler.ACT_OFF),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CH_WATCH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(name + hm + "에 다시 확인")
                .setContentText("그때까지 위치 확인을 쉬어요")
                .setContentIntent(PendingIntent.getActivity(this, 4, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .addAction(new Notification.Action.Builder(null, "지금 다시 시작", resume).build())
                .addAction(new Notification.Action.Builder(null, "오늘은 끄기", off).build())
                .build();
        getSystemService(NotificationManager.class).notify(NID_SNOOZE, n);
    }

    static void cancelSnoozeNote(Context c) {
        c.getSystemService(NotificationManager.class).cancel(NID_SNOOZE);
    }

    private static String fmtDist(float m) {
        return m >= 1000 ? String.format(java.util.Locale.KOREA, "%.1fkm", m / 1000f) : Math.round(m) + "m";
    }

    private void notifyFired(Store.Rule r) {
        PendingIntent open = PendingIntent.getActivity(this, r.id.hashCode(),
                LaunchActivity.forDest(this, r.dest).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CH_FIRE)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(r.dest + " 길안내가 시작되지 않았어요")
                .setContentText(r.place + " 도착 — 눌러서 열기")
                .setContentIntent(open)
                .setAutoCancel(true)
                .setTimeoutAfter(15 * 60_000)
                .build();
        getSystemService(NotificationManager.class).notify(NID_FIRE, n);
    }
}
