package com.sunrise.maptohelper;

import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.List;
import java.util.Locale;

/** 홈: 상태, 목적지, 자동 출발. 설정은 SettingsActivity. */
public class MainActivity extends BaseActivity {

    private LinearLayout destList, ruleList, banner, stRoute, stBigRow;
    private TextView bannerText, bannerAction, stLabel, stBig, stUnit, stSub, stFrom, stTo, autoText;
    private View autoDot;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            refreshStatus();
            refreshRulesIfChanged(); // 상태 카드와 규칙 목록이 어긋나지 않게
            h.postDelayed(this, 3000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        destList = findViewById(R.id.destList);
        ruleList = findViewById(R.id.ruleList);
        banner = findViewById(R.id.banner);
        bannerText = findViewById(R.id.bannerText);
        bannerAction = findViewById(R.id.bannerAction);
        stLabel = findViewById(R.id.stLabel);
        stBigRow = findViewById(R.id.stBigRow);
        stBig = findViewById(R.id.stBig);
        stUnit = findViewById(R.id.stUnit);
        stSub = findViewById(R.id.stSub);
        stRoute = findViewById(R.id.stRoute);
        stFrom = findViewById(R.id.stFrom);
        stTo = findViewById(R.id.stTo);
        autoDot = findViewById(R.id.autoDot);
        autoText = findViewById(R.id.autoText);
        findViewById(R.id.settings).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.autoPill).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.addDest).setOnClickListener(v ->
                startActivity(new Intent(this, SearchActivity.class).putExtra(SearchActivity.MODE, SearchActivity.MODE_DEST)));
        findViewById(R.id.addRule).setOnClickListener(v -> {
            if (Store.dests(this).isEmpty()) { toast("먼저 목적지를 추가하세요"); return; }
            startActivity(new Intent(this, RuleActivity.class));
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        Scheduler.schedule(this);
        refreshBanner();
        refreshDests();
        refreshRules();
        h.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(refresher);
    }

    // ------------------------------------------------------------------ 상태
    private boolean anyRule() {
        for (Store.Rule r : Store.rules(this)) if (r.enabled) return true;
        return false;
    }

    private void refreshBanner() {
        String msg = null, act = null;
        Runnable run = null;
        if (!Perms.accessibility(this)) {
            msg = "자동 안내시작이 꺼져 있어요";
            act = "켜기";
            run = () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } else if (anyRule() && !Perms.watchReady(this)) {
            msg = "자동 출발에 필요한 권한이 부족해요";
            act = "설정";
            run = () -> startActivity(new Intent(this, SettingsActivity.class));
        }
        banner.setVisibility(msg == null ? View.GONE : View.VISIBLE);
        if (msg != null) {
            bannerText.setText(msg);
            bannerAction.setText(act);
            Runnable r = run;
            bannerAction.setOnClickListener(v -> r.run());
        }
    }

    private void refreshStatus() {
        boolean auto = Perms.accessibility(this) && Store.autoStart(this);
        autoDot.setBackgroundResource(auto ? R.drawable.n_status_dot : R.drawable.n_status_dot_off);
        autoText.setText(auto ? "자동 안내시작" : "자동 안내시작 꺼짐");

        List<Store.Rule> active = Scheduler.activeNow(this);
        String pending = WatchService.livePendingDest;
        if (WatchService.running && pending != null) {
            // 도착 → 길안내 여는 중
            stLabel.setText("도착했어요");
            show(true, "길안내 여는 중", "");
            setSub(pending + " · 잠금을 풀면 안내시작을 눌러요");
            routeOf(active.isEmpty() ? null : active.get(0));
        } else if (WatchService.running) {
            Store.Rule r = active.isEmpty() ? null : active.get(0);
            stLabel.setText((r != null ? r.name + " " : "") + "모니터링 중");
            float d = WatchService.liveDist;
            if (d < 0) {
                show(true, "…", "");
                setSub("위치 찾는 중" + (r != null ? " · " + Store.Rule.hm(r.end) + "까지" : ""));
            } else {
                if (d >= 1000) show(true, String.format(Locale.KOREA, "%.1f", d / 1000f), "km 남음");
                else show(true, String.valueOf(Math.round(d)), "m 남음");
                setSub((r != null ? Store.Rule.hm(r.end) + "까지 · " : "") + WatchService.liveIntervalSec + "초마다 확인");
            }
            routeOf(r);
        } else if (Scheduler.snoozeAt(this) > 0) {
            long at = Scheduler.snoozeAt(this);
            Store.Rule r = null;
            java.util.Set<String> ids = Store.snoozeIds(this);
            for (Store.Rule x : Store.rules(this)) if (ids.contains(x.id)) { r = x; break; }
            stLabel.setText("잠시 쉬는 중");
            show(true, new java.text.SimpleDateFormat("HH:mm", Locale.KOREA).format(new java.util.Date(at)), "다시 확인");
            setSub((r != null ? r.name + " · " : "") + "그때부터 30분 더 확인");
            routeOf(r);
        } else if (anyRule()) {
            long at = Scheduler.nextStart(this);
            Store.Rule r = Scheduler.nextRule(this);
            stLabel.setText("다음 자동 출발");
            if (at > 0 && r != null) {
                show(true, Store.Rule.hm(r.start), Scheduler.dayText(at));
                setSub(r.name + " · " + Store.Rule.hm(r.end) + "까지 모니터링");
            } else {
                show(false, null, null);
                stSub.setText("예정된 모니터링이 없어요");
            }
            routeOf(r);
        } else {
            stLabel.setText("자동 출발");
            show(false, null, null);
            stSub.setText("정한 시간에 정한 장소 근처에 가면 길안내가 자동으로 시작돼요. 아래에서 추가하세요.");
            routeOf(null);
        }
    }

    /** 큰 숫자 오른쪽 보조 문구: 한 줄에 안 들어가면 글자 중간이 아니라 ' · '에서 나눈다. */
    private void setSub(String t) {
        stSub.setText(t);
        if (stBigRow.getVisibility() != View.VISIBLE || !t.contains(" · ")) return;
        View row = (View) stSub.getParent();
        int w = row.getWidth();
        if (w == 0) { stSub.post(() -> setSub(t)); return; }
        stBigRow.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int avail = w - row.getPaddingLeft() - row.getPaddingRight() - stBigRow.getMeasuredWidth() - dp(12);
        if (stSub.getPaint().measureText(t) > avail) stSub.setText(t.replace(" · ", "\n"));
    }

    private void show(boolean big, String num, String unit) {
        stBigRow.setVisibility(big ? View.VISIBLE : View.GONE);
        // 큰 숫자가 있으면 보조 문구는 오른쪽 정렬, 없으면 왼쪽부터 전체 폭
        stSub.setGravity(big ? android.view.Gravity.END : android.view.Gravity.START);
        ((LinearLayout.LayoutParams) stSub.getLayoutParams()).setMarginStart(big ? dp(12) : 0);
        if (big) {
            stBig.setText(num);
            stUnit.setText(unit);
        }
    }

    private void routeOf(Store.Rule r) {
        stRoute.setVisibility(r == null ? View.GONE : View.VISIBLE);
        if (r != null) {
            stFrom.setText(r.place);
            stTo.setText(r.dest);
        }
    }

    // ------------------------------------------------------------------ 목적지
    private void refreshDests() {
        destList.removeAllViews();
        List<Store.Dest> list = Store.dests(this);
        if (list.isEmpty()) {
            destList.addView(empty("목적지가 없습니다. ‘+ 추가’를 눌러 주세요."));
            return;
        }
        LayoutInflater inf = getLayoutInflater();
        boolean first = true;
        for (Store.Dest d : list) {
            View row = inf.inflate(R.layout.item_dest, destList, false);
            row.findViewById(R.id.divider).setVisibility(first ? View.GONE : View.VISIBLE);
            first = false;
            ((TextView) row.findViewById(R.id.name)).setText(d.name);
            if (!d.hasCoord()) {
                TextView sub = row.findViewById(R.id.sub);
                sub.setText("위치 미확인 — 처음 출발할 때 자동 검색");
                sub.setVisibility(View.VISIBLE);
            }
            row.findViewById(R.id.go).setOnClickListener(v -> startActivity(LaunchActivity.forDest(this, d.name)));
            View more = row.findViewById(R.id.more);
            more.setOnClickListener(v -> {
                PopupMenu pm = new PopupMenu(this, more);
                pm.inflate(R.menu.dest);
                pm.setOnMenuItemClickListener(i -> {
                    if (i.getItemId() == R.id.action_map) Launcher.openNmap(this, d.hasCoord()
                            ? Launcher.placeUri(d.lat, d.lng, d.name) : Launcher.searchUri(d.name));
                    if (i.getItemId() == R.id.action_pin) pinShortcut(d.name);
                    else confirmDeleteDest(d.name);
                    return true;
                });
                pm.show();
            });
            destList.addView(row);
        }
    }

    private void confirmDeleteDest(String name) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(name)
                .setMessage("이 목적지를 삭제할까요?")
                .setPositiveButton("삭제", (x, y) -> { Store.remove(this, name); refreshDests(); })
                .setNegativeButton("취소", null)
                .show();
    }

    private void pinShortcut(String name) {
        ShortcutManager sm = getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            toast("이 홈 화면은 바로가기 추가를 지원하지 않습니다");
            return;
        }
        ShortcutInfo info = new ShortcutInfo.Builder(this, "dest_" + name.hashCode())
                .setShortLabel(name.length() > 10 ? name.substring(0, 10) : name)
                .setLongLabel(name + " 길안내")
                .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                .setIntent(LaunchActivity.forDest(this, name))
                .build();
        sm.requestPinShortcut(info, null);
    }

    // ------------------------------------------------------------------ 자동 출발
    private String ruleSig = "";

    private String ruleSignature() {
        StringBuilder b = new StringBuilder(Store.today());
        for (Store.Rule r : Store.rules(this)) b.append('|').append(r.id).append(r.firedDate).append(r.firedHow).append(r.enabled);
        return b.toString();
    }

    private void refreshRulesIfChanged() {
        if (!ruleSignature().equals(ruleSig)) refreshRules();
    }

    private void refreshRules() {
        ruleSig = ruleSignature();
        ruleList.removeAllViews();
        List<Store.Rule> rules = Store.rules(this);
        if (rules.isEmpty()) {
            ruleList.addView(empty("규칙이 없습니다. 예) 평일 07:00~08:00, 길동역 근처 → 회현역1번출구"));
            return;
        }
        String today = Store.today();
        int blue = getColor(R.color.n_acc), gray = getColor(R.color.n_text3), text2 = getColor(R.color.n_text2);
        LayoutInflater inf = getLayoutInflater();
        boolean first = true;
        for (Store.Rule r : rules) {
            View v = inf.inflate(R.layout.item_rule, ruleList, false);
            v.findViewById(R.id.divider).setVisibility(first ? View.GONE : View.VISIBLE);
            first = false;
            boolean done = today.equals(r.firedDate);
            TextView label = v.findViewById(R.id.label);
            boolean off = done && "off".equals(r.firedHow);
            label.setText(r.name + (done ? (off ? " · 오늘 끔" : " · 오늘 실행 완료") : !r.enabled ? " · 꺼짐" : ""));
            label.setTextColor(done || !r.enabled ? gray : blue);
            TextView again = v.findViewById(R.id.again);
            again.setVisibility(done && r.enabled ? View.VISIBLE : View.GONE);
            again.setOnClickListener(x -> {
                // 오늘 상태를 풀고, 지금 시간대 안이면 바로 모니터링 시작
                r.firedDate = "";
                r.firedHow = "";
                Store.putRule(this, r);
                Scheduler.schedule(this);
                Toast.makeText(this, Scheduler.activeNow(this).isEmpty() ? r.name + " 다시 켰어요" : r.name + " 모니터링을 시작해요", Toast.LENGTH_SHORT).show();
                refreshRules();
                refreshStatus();
            });
            ((TextView) v.findViewById(R.id.time)).setText(Store.Rule.hm(r.start) + " - " + Store.Rule.hm(r.end));

            // 시간 오른쪽 한 줄: 평일 · 반경 100m (요일은 줄임말로)
            SpannableStringBuilder sb = new SpannableStringBuilder();
            String dt = r.days == 0 ? "요일 없음" : r.daysText().replace(" (월~금)", "");
            sb.append(dt);
            sb.setSpan(new ForegroundColorSpan(r.days == 0 ? gray : blue), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int s = sb.length();
            sb.append(" · 반경 ").append(r.radius >= 1000 ? "1km" : r.radius + "m");
            sb.setSpan(new ForegroundColorSpan(text2), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ((TextView) v.findViewById(R.id.days)).setText(sb);

            ((TextView) v.findViewById(R.id.from)).setText(r.place);
            ((TextView) v.findViewById(R.id.to)).setText(r.dest);
            MaterialSwitch sw = v.findViewById(R.id.enabled);
            sw.setChecked(r.enabled);
            sw.setOnCheckedChangeListener((c, on) -> {
                r.enabled = on;
                Store.putRule(this, r);
                Scheduler.schedule(this);
                refreshBanner();
                refreshStatus();
                refreshRules();
            });
            v.findViewById(R.id.body).setOnClickListener(x ->
                    startActivity(new Intent(this, RuleActivity.class).putExtra("id", r.id)));
            ruleList.addView(v);
        }
    }

    // ------------------------------------------------------------------ 작은 도우미
    private TextView empty(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(14);
        t.setTextColor(getColor(R.color.n_text2));
        t.setPadding(dp(16), dp(4), dp(16), dp(14));
        return t;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
