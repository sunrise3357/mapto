package com.sunrise.maptohelper;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 출퇴근도우미로 목적지를 연 직후(약 1분)에만 동작한다.
 * 네이버지도 화면에서 설정된 글자(기본 '안내시작')의 버튼을 찾아 대신 누른다.
 */
public class NaviService extends AccessibilityService {

    private static NaviService instance;
    private final Handler h = new Handler(Looper.getMainLooper());
    private long lastTry, lastClick, lastDump;
    // 누른 뒤 버튼이 사라졌는지 확인 (안 사라졌으면 다시 누름)
    private long verifyArm;      // 어떤 '목적지 열기'에 대한 확인인지
    private boolean awaitingVerify;
    private int clickTries;
    // 첫 확인 때 이미 버튼이 보이면 이전 경로 화면일 수 있다 → 화면이 바뀐 뒤에 누른다(최대 2.5초 대기).
    private static final long STALE_MAX_MS = 2500;
    private static final long VERIFY_MS = 1500;
    private boolean firstLookDone, staleSeen, freshSignal;
    private static final int MAX_TRIES = 3;
    private int lastDumpSig;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            tryStep();
            if (Store.armed(NaviService.this)) h.postDelayed(this, 500);
        }
    };

    /** 목적지를 열 때 호출: 이벤트가 안 와도 주기적으로 화면을 확인한다. */
    static void kick() {
        NaviService s = instance;
        if (s == null) return;
        s.h.removeCallbacks(s.tick);
        s.h.postDelayed(s.tick, 300);
    }

    static boolean running() { return instance != null; }

    @Override protected void onServiceConnected() {
        instance = this;
        if (Store.armed(this)) kick();
        Scheduler.schedule(this); // 위치 자동 출발 알람 다시 걸기
    }

    @Override public boolean onUnbind(android.content.Intent i) {
        instance = null;
        h.removeCallbacks(tick);
        return super.onUnbind(i);
    }

    @Override public void onInterrupt() {}

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getPackageName() == null || !Store.NMAP_PKG.contentEquals(e.getPackageName())) return;
        if (e.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            onNmapNotification(e);
            return;
        }
        if (!Store.armed(this)) return;
        // 네이버지도 화면 전환 = 새 경로 화면이 뜬 신호
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && firstLookDone) freshSignal = true;
        long now = System.currentTimeMillis();
        if (now - lastTry < 200) return;
        tryStep();
    }

    private void tryStep() {
        lastTry = System.currentTimeMillis();
        if (!Store.armed(this)) return;
        if (lastTry - lastClick < VERIFY_MS) return; // 직전 클릭 후 화면이 바뀔 시간

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null
                || !Store.NMAP_PKG.contentEquals(root.getPackageName())) return;

        if (Store.screenLog(this)) dumpScreen(root);

        String[][] steps = Store.stepList(this);
        int i = Store.step(this);
        if (i >= steps.length) { Store.disarm(this); return; }

        long armedAt = Store.armedAt(this);
        if (verifyArm != armedAt) {
            verifyArm = armedAt;
            awaitingVerify = false;
            clickTries = 0;
            firstLookDone = staleSeen = freshSignal = false;
        }

        AccessibilityNodeInfo target = find(root, steps[i]);

        // 이전 화면에 남아 있던 버튼을 누르지 않기
        if (!firstLookDone) {
            firstLookDone = true;
            staleSeen = target != null;
            if (staleSeen) return;
        }
        if (staleSeen && !freshSignal && lastTry - armedAt < STALE_MAX_MS) {
            if (target == null) freshSignal = true; // 버튼이 한 번 사라짐 → 다음에 보이는 건 새 화면
            return;
        }
        if (awaitingVerify) {
            if (lastTry - lastClick < VERIFY_MS) return;
            if (target == null) {          // 버튼이 사라짐 = 눌린 것
                awaitingVerify = false;
                clickTries = 0;
                stepDone(i, steps.length);
                return;
            }
            if (clickTries >= MAX_TRIES) {
                Store.log(this, "단계 " + (i + 1) + ": " + MAX_TRIES + "번 눌렀는데 화면이 그대로 — 중단");
                awaitingVerify = false;
                clickTries = 0;
                Store.disarm(this);
                return;
            }
        }
        if (target == null) return;

        boolean ok = click(target);
        lastClick = System.currentTimeMillis();
        clickTries++;
        Store.log(this, "단계 " + (i + 1) + " '" + label(target) + "' 누름"
                + (clickTries > 1 ? " (" + clickTries + "번째)" : "") + (ok ? "" : " (실패)"));
        awaitingVerify = true;
    }

    private void stepDone(int i, int total) {
        Store.log(this, "단계 " + (i + 1) + " 확인됨");
        if (i + 1 >= total) {
            Store.disarm(this);
            h.removeCallbacks(tick);
            Toast.makeText(this, "출퇴근도우미: 안내를 시작했습니다", Toast.LENGTH_SHORT).show();
            WatchService.guidanceStarted(this, "안내시작 누름");
        } else {
            Store.nextStep(this, i + 1);
        }
    }

    /** 네이버지도가 길안내 알림을 올리면 = 안내가 시작된 것. 위치 감시를 끄고 알림을 정리한다. */
    private void onNmapNotification(AccessibilityEvent e) {
        if (!WatchService.running) return;
        StringBuilder sb = new StringBuilder();
        for (CharSequence t : e.getText()) if (t != null) sb.append(t).append(' ');
        String txt = sb.toString();
        if (txt.matches("(?s).*(안내|도착|하차|승차|환승|정류장|탑승).*")) {
            WatchService.guidanceStarted(this, "네이버지도 알림: " + txt.trim());
        }
    }

    private static String norm(CharSequence s) {
        return s == null ? "" : s.toString().replaceAll("\\s+", "");
    }

    private static String label(AccessibilityNodeInfo n) {
        CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
        return t == null ? "" : t.toString();
    }

    /** 글자가 정확히 같은 버튼 우선, 없으면 글자를 포함한 짧은 버튼. */
    private static AccessibilityNodeInfo find(AccessibilityNodeInfo root, String[] alts) {
        AccessibilityNodeInfo loose = null;
        for (String alt : alts) {
            String want = norm(alt);
            List<AccessibilityNodeInfo> hits = root.findAccessibilityNodeInfosByText(alt);
            if (hits == null) continue;
            for (AccessibilityNodeInfo n : hits) {
                if (!n.isVisibleToUser()) continue;
                String txt = norm(n.getText()), desc = norm(n.getContentDescription());
                if (txt.equals(want) || desc.equals(want)) return n;
                if (loose == null && ((txt.contains(want) && txt.length() <= want.length() + 4)
                        || (desc.contains(want) && desc.length() <= want.length() + 4))) loose = n;
            }
        }
        return loose;
    }

    /** 눌리는 상위 요소를 찾아 클릭, 안 되면 화면 좌표를 직접 터치. */
    private boolean click(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int d = 0; cur != null && d < 6; d++) {
            if (cur.isClickable() && cur.isEnabled() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            cur = cur.getParent();
        }
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) return false;
        Path p = new Path();
        p.moveTo(r.exactCenterX(), r.exactCenterY());
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build();
        return dispatchGesture(g, null, null);
    }

    /** 화면 글자 기록: 버튼 글자가 다를 때 맞춰 넣을 수 있도록. 같은 화면은 한 번만. */
    private void dumpScreen(AccessibilityNodeInfo root) {
        long now = System.currentTimeMillis();
        if (now - lastDump < 1500) return;
        List<String> lines = new ArrayList<>();
        collect(root, lines, 0);
        int sig = lines.hashCode();
        if (sig == lastDumpSig) return;
        lastDumpSig = sig;
        lastDump = now;
        StringBuilder sb = new StringBuilder("화면 글자 ----\n");
        for (int i = 0; i < lines.size() && i < 120; i++) sb.append("  ").append(lines.get(i)).append('\n');
        Store.log(this, sb.toString());
    }

    private static void collect(AccessibilityNodeInfo n, List<String> out, int depth) {
        if (n == null || depth > 40 || out.size() >= 120) return;
        CharSequence t = n.getText(), d = n.getContentDescription();
        if ((t != null && t.length() > 0) || (d != null && d.length() > 0)) {
            if (n.isVisibleToUser()) {
                out.add((t != null ? t : "") + (d != null && d.length() > 0 ? " [설명:" + d + "]" : "")
                        + (n.isClickable() ? " (눌림)" : ""));
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out, depth + 1);
    }
}
