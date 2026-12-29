package com.sunrise.maptohelper;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * 위치 자동 출발 시간표.
 * 시간대가 시작되면 알람으로 WatchService(위치 감시)를 켜고, 다음 시작 시각 알람을 다시 건다.
 * 재부팅·앱 업데이트 뒤에도 다시 건다.
 */
public final class Scheduler extends BroadcastReceiver {

    static final String ACT_REPOST = "com.sunrise.maptohelper.REPOST";
    static final String ACT_RESUME = "com.sunrise.maptohelper.RESUME";   // 쉬는 중 → 지금 다시 시작
    static final String ACT_OFF = "com.sunrise.maptohelper.OFF_TODAY";   // 쉬는 중 → 오늘은 끄기

    @Override
    public void onReceive(Context c, Intent i) {
        if (ACT_REPOST.equals(i.getAction())) { WatchService.repost(); return; }
        if (ACT_RESUME.equals(i.getAction())) {
            WatchService.cancelSnoozeNote(c);
            Store.setSnooze(c, Store.snoozeIds(c), System.currentTimeMillis());
            Store.log(c, "다시 확인: 지금 다시 시작");
            schedule(c);
            return;
        }
        if (ACT_OFF.equals(i.getAction())) {
            WatchService.cancelSnoozeNote(c);
            java.util.Set<String> ids = Store.snoozeIds(c);
            List<Store.Rule> all = Store.rules(c);
            for (Store.Rule r : all) if (ids.contains(r.id)) { r.firedDate = Store.today(); r.firedHow = "off"; }
            Store.saveRules(c, all);
            Store.clearSnooze(c);
            Store.log(c, "다시 확인: 오늘은 끄기");
            setAlarm(c);
            return;
        }
        Store.log(c, "알람/시스템 신호: " + i.getAction());
        schedule(c);
    }

    static boolean dayOk(Store.Rule r, Calendar cal) {
        return (r.days & Store.Rule.bitOf(cal.get(Calendar.DAY_OF_WEEK))) != 0;
    }

    /** 지금 감시해야 하는 규칙들. */
    static List<Store.Rule> activeNow(Context c) {
        Calendar cal = Calendar.getInstance();
        int now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        String today = Store.today();
        long nowMs = System.currentTimeMillis(), until = Store.snoozeUntil(c);
        java.util.Set<String> snoozed = Store.snoozeIds(c);
        List<Store.Rule> out = new ArrayList<>();
        for (Store.Rule r : Store.rules(c)) {
            if (!r.enabled || today.equals(r.firedDate)) continue;
            boolean mine = snoozed.contains(r.id);
            if (mine && nowMs < until) continue; // 쉬는 중
            boolean window = dayOk(r, cal) && now >= r.start && now < r.end;
            boolean grace = mine && nowMs >= until && nowMs < until + Store.SNOOZE_GRACE_MS; // 오늘만 연장
            if (window || grace) out.add(r);
        }
        return out;
    }

    /** 다음에 감시가 시작될 규칙 (nextStart와 같은 기준). */
    static Store.Rule nextRule(Context c) {
        long at = nextStart(c);
        if (at < 0) return null;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(at);
        int m = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        for (Store.Rule r : Store.rules(c)) if (r.enabled && r.start == m && dayOk(r, cal)) return r;
        return null;
    }

    /** "오늘" / "내일(화)" / "12/12(금)" */
    static String dayText(long at) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(at);
        Calendar today = Calendar.getInstance();
        int diff = cal.get(Calendar.DAY_OF_YEAR) - today.get(Calendar.DAY_OF_YEAR);
        if (diff < 0) diff += today.getActualMaximum(Calendar.DAY_OF_YEAR);
        String[] days = {"", "일", "월", "화", "수", "목", "금", "토"};
        String d = days[cal.get(Calendar.DAY_OF_WEEK)];
        return diff == 0 ? "오늘" : diff == 1 ? "내일(" + d + ")"
                : (cal.get(Calendar.MONTH) + 1) + "/" + cal.get(Calendar.DAY_OF_MONTH) + "(" + d + ")";
    }

    /** 다음에 감시가 시작될 시각(ms). 없으면 -1. */
    static long nextStart(Context c) {
        long best = -1;
        long nowMs = System.currentTimeMillis();
        String today = Store.today();
        for (Store.Rule r : Store.rules(c)) {
            if (!r.enabled) continue;
            for (int d = 0; d <= 7; d++) {
                Calendar cal = Calendar.getInstance();
                cal.add(Calendar.DAY_OF_YEAR, d);
                cal.set(Calendar.HOUR_OF_DAY, r.start / 60);
                cal.set(Calendar.MINUTE, r.start % 60);
                cal.set(Calendar.SECOND, 0);
                cal.set(Calendar.MILLISECOND, 0);
                if (cal.getTimeInMillis() <= nowMs || !dayOk(r, cal)) continue;
                if (d == 0 && today.equals(r.firedDate)) continue;
                if (best < 0 || cal.getTimeInMillis() < best) best = cal.getTimeInMillis();
                break;
            }
        }
        long sn = snoozeAt(c);
        if (sn > 0 && (best < 0 || sn < best)) best = sn;
        return best;
    }

    /** 쉬는 중인 규칙이 있으면 다시 확인할 시각, 없으면 -1 */
    static long snoozeAt(Context c) {
        long until = Store.snoozeUntil(c);
        if (until <= System.currentTimeMillis()) return -1;
        java.util.Set<String> ids = Store.snoozeIds(c);
        String today = Store.today();
        for (Store.Rule r : Store.rules(c)) if (r.enabled && ids.contains(r.id) && !today.equals(r.firedDate)) return until;
        return -1;
    }

    static void schedule(Context c) {
        if (!activeNow(c).isEmpty() && !WatchService.running) WatchService.start(c);
        setAlarm(c);
    }

    /** 다음 시작 시각 알람만 건다 (감시를 끝낼 때 다시 켜지는 일이 없도록). */
    static void setAlarm(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 1,
                new Intent(c, Scheduler.class).setAction("com.sunrise.maptohelper.WATCH_ALARM"),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
        long at = nextStart(c);
        if (at < 0) return;
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
    }

    /** 다음 감시 시작 안내. 예) "내일(화) 07:00 시작 예정" */
    static String nextText(Context c) {
        long at = nextStart(c);
        if (at < 0) return "예정된 모니터링 없음";
        boolean again = at == snoozeAt(c);
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(at);
        Calendar today = Calendar.getInstance();
        int diff = cal.get(Calendar.DAY_OF_YEAR) - today.get(Calendar.DAY_OF_YEAR);
        if (diff < 0) diff += today.getActualMaximum(Calendar.DAY_OF_YEAR);
        String[] days = {"", "일", "월", "화", "수", "목", "금", "토"};
        String d = days[cal.get(Calendar.DAY_OF_WEEK)];
        String when = diff == 0 ? "오늘" : diff == 1 ? "내일(" + d + ")"
                : (cal.get(Calendar.MONTH) + 1) + "/" + cal.get(Calendar.DAY_OF_MONTH) + "(" + d + ")";
        return String.format(java.util.Locale.KOREA, "%s %02d:%02d " + (again ? "다시 확인" : "시작 예정"), when,
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
    }
}
