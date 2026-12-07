package com.sunrise.maptohelper;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class MainActivity extends Activity {
    private static final int GREEN = Color.parseColor("#03C75A");
    private static final int RED = Color.parseColor("#E5484D");

    private LinearLayout root, destBox, ruleBox;
    private TextView serviceStatus, permStatus, watchStatus;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, dp(40));
        sv.addView(root);
        setContentView(sv);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        refreshDests();
        Scheduler.schedule(this);
        refreshRules();
    }

    // ------------------------------------------------------------------ 화면 구성
    private void build() {
        TextView title = text("지도도우미", 24, true);
        title.setTextColor(GREEN);
        root.addView(title);
        root.addView(text("네이버지도 출퇴근 길찾기 + 안내시작 자동 누르기", 14, false));

        // 1. 자동 안내시작 상태
        section("① 자동 안내시작");
        serviceStatus = text("", 15, true);
        root.addView(serviceStatus);
        root.addView(button("접근성 설정 열기 → '지도도우미 자동 안내시작' 켜기", v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        root.addView(hint("켜기 버튼이 회색으로 막혀 있으면: 아래 '앱 정보 열기' → 오른쪽 위 ⋮ → '제한된 설정 허용' 후 다시 켜세요."));
        root.addView(button("앱 정보 열기 (제한된 설정 허용)", v ->
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())))));
        Switch auto = new Switch(this);
        auto.setText("목적지를 열면 '안내시작' 자동으로 누르기");
        auto.setTextSize(15);
        auto.setChecked(Store.autoStart(this));
        auto.setOnCheckedChangeListener((c, on) -> Store.setAutoStart(this, on));
        auto.setPadding(0, dp(8), 0, dp(8));
        root.addView(auto);

        // 2. 목적지
        section("② 목적지");
        root.addView(hint("‘출발’을 누르면 네이버지도 대중교통 길찾기가 열리고, 경로가 뜨면 '안내시작'을 대신 누릅니다. "
                + "‘홈 화면에 추가’를 하면 홈 화면 아이콘 한 번으로 끝납니다."));
        destBox = new LinearLayout(this);
        destBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(destBox);

        LinearLayout addRow = new LinearLayout(this);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        EditText input = new EditText(this);
        input.setHint("새 목적지 (예: 회현역1번출구)");
        input.setSingleLine(true);
        addRow.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button add = button("검색해서 추가", v -> searchAndAdd(input.getText().toString().trim(), input));
        addRow.addView(add);
        root.addView(addRow);

        // 3. 알림 맨 앞 표시
        section("③ 상태표시줄 맨 앞에 표시");
        root.addView(hint("알림 순서는 폰이 '알림 중요도'로 정합니다. 네이버지도 알림 설정에서 "
                + "길안내/도착알림 관련 항목을 모두 '중요(소리·팝업)'로 바꾸면 다른 알림보다 맨 앞에 고정됩니다. "
                + "삼성 One UI 7 이상은 '실시간 알림'(Now bar)도 켜 두세요."));
        root.addView(button("네이버지도 앱 정보 열기 → 알림", v -> openNmapNotificationSettings()));

        // 4. 웹 링크 연동
        section("④ 기존 mapto 웹 링크와 같이 쓰기");
        root.addView(hint("sunrise3357.github.io/mapto/… 링크를 누르면 '연결 프로그램' 창이 뜰 때 "
                + "'지도도우미' → '항상'을 고르세요. 그러면 웹 링크로 열어도 안내시작이 자동으로 눌립니다. "
                + "링크가 브라우저로만 열리면 아래 버튼 → '지원되는 링크 열기'를 켜세요."));
        root.addView(button("이 앱으로 열 링크 설정", v -> openByDefaultSettings()));

        // 5. 위치 자동 출발
        section("⑤ 위치로 자동 출발");
        root.addView(hint("정한 시간에 정한 장소(예: 강일역) 근처에 가면 목적지(예: 회현역1번출구) 길안내를 "
                + "자동으로 열고 안내시작까지 누릅니다. 하루 한 번만 실행되고, 시간대에만 위치를 확인합니다."));
        permStatus = text("", 14, false);
        root.addView(permStatus);
        root.addView(button("권한 설정 (위치 '항상 허용' · 알림 · 배터리)", v -> setupPermissions()));
        watchStatus = text("", 14, true);
        watchStatus.setPadding(0, dp(6), 0, dp(6));
        root.addView(watchStatus);
        ruleBox = new LinearLayout(this);
        ruleBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(ruleBox);
        root.addView(button("+ 자동 출발 규칙 추가", v -> addRuleDialog()));

        // 6. 고급
        section("⑥ 고급 (안 될 때)");
        root.addView(hint("누를 버튼 글자를 한 줄에 한 단계씩 적습니다. 같은 단계의 다른 이름은 | 로 구분합니다. "
                + "예) 둘째 줄에 '확인|시작' 을 적으면 안내시작 뒤에 뜨는 확인 창도 누릅니다."));
        EditText steps = new EditText(this);
        steps.setText(Store.steps(this));
        steps.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        steps.setMinLines(2);
        root.addView(steps);
        root.addView(button("버튼 글자 저장", v -> {
            Store.setSteps(this, steps.getText().toString());
            steps.setText(Store.steps(this));
            toast("저장했습니다");
        }));
        Switch dump = new Switch(this);
        dump.setText("화면 글자 기록 (안 눌릴 때 켜고 한 번 출발해 보기)");
        dump.setChecked(Store.screenLog(this));
        dump.setOnCheckedChangeListener((c, on) -> Store.setScreenLog(this, on));
        dump.setPadding(0, dp(8), 0, dp(8));
        root.addView(dump);
        LinearLayout logRow = new LinearLayout(this);
        logRow.addView(button("기록 보기", v -> showLog()));
        logRow.addView(button("기록 지우기", v -> { Store.clearLog(this); toast("지웠습니다"); }));
        root.addView(logRow);
    }

    private void refreshStatus() {
        boolean on = isServiceEnabled();
        serviceStatus.setText(on ? "● 켜짐 — 자동 안내시작 준비됨" : "● 꺼짐 — 아래 버튼으로 접근성에서 켜 주세요");
        serviceStatus.setTextColor(on ? GREEN : RED);
    }

    private void refreshDests() {
        destBox.removeAllViews();
        List<Store.Dest> list = Store.dests(this);
        if (list.isEmpty()) destBox.addView(hint("목적지가 없습니다. 아래에서 추가하세요."));
        for (Store.Dest d : list) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#F3F5F4"));
            bg.setCornerRadius(dp(12));
            card.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);

            card.addView(text(d.name, 18, true));
            card.addView(hint(d.hasCoord() ? d.lat + ", " + d.lng : "좌표 없음 — 처음 출발할 때 자동 검색"));
            LinearLayout row = new LinearLayout(this);
            Button go = button("출발", v -> {
                Intent i = LaunchActivity.forDest(this, d.name);
                startActivity(i);
            });
            go.setTextColor(Color.WHITE);
            go.getBackground().setTint(GREEN);
            row.addView(go);
            row.addView(button("홈 화면에 추가", v -> pinShortcut(d.name)));
            row.addView(button("삭제", v -> new AlertDialog.Builder(this)
                    .setMessage(d.name + " 을(를) 삭제할까요?")
                    .setPositiveButton("삭제", (x, y) -> { Store.remove(this, d.name); refreshDests(); })
                    .setNegativeButton("취소", null).show()));
            card.addView(row);
            destBox.addView(card, lp);
        }
    }

    // ------------------------------------------------------------------ 위치 자동 출발
    private boolean granted(String perm) {
        return checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private boolean bgLocationOk() {
        return granted(android.Manifest.permission.ACCESS_FINE_LOCATION)
                && (Build.VERSION.SDK_INT < 29 || granted(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION));
    }

    private boolean notifOk() {
        return Build.VERSION.SDK_INT < 33 || granted(android.Manifest.permission.POST_NOTIFICATIONS);
    }

    private boolean batteryOk() {
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void refreshRules() {
        permStatus.setText("위치 항상 허용 " + (bgLocationOk() ? "✔" : "✘")
                + "   알림 " + (notifOk() ? "✔" : "✘")
                + "   배터리 제한 없음 " + (batteryOk() ? "✔" : "✘"));
        permStatus.setTextColor(bgLocationOk() ? Color.parseColor("#1A1A1A") : RED);
        watchStatus.setText(Scheduler.nextText(this));
        watchStatus.setTextColor(WatchService.running ? GREEN : Color.parseColor("#1A1A1A"));

        ruleBox.removeAllViews();
        List<Store.Rule> rules = Store.rules(this);
        if (rules.isEmpty()) ruleBox.addView(hint("규칙이 없습니다. 예) 평일 07:00~08:00, 강일역 반경 300m → 회현역1번출구"));
        String today = Store.today();
        for (Store.Rule r : rules) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#EEF8F2"));
            bg.setCornerRadius(dp(12));
            card.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);

            Switch en = new Switch(this);
            en.setText(r.summary());
            en.setTextSize(15);
            en.setChecked(r.enabled);
            en.setOnCheckedChangeListener((c, on) -> {
                r.enabled = on;
                Store.putRule(this, r);
                Scheduler.schedule(this);
                refreshRules();
            });
            card.addView(en);
            if (today.equals(r.firedDate)) card.addView(hint("오늘은 이미 실행됨"));

            LinearLayout row = new LinearLayout(this);
            row.addView(button("시험 (15초 뒤)", v -> {
                WatchService.test(this, r.id);
                toast("15초 뒤 실행합니다. 홈으로 나가거나 화면을 꺼 보세요.");
            }));
            if (today.equals(r.firedDate)) {
                row.addView(button("오늘 다시 켜기", v -> {
                    r.firedDate = "";
                    Store.putRule(this, r);
                    Scheduler.schedule(this);
                    refreshRules();
                }));
            }
            row.addView(button("삭제", v -> new AlertDialog.Builder(this)
                    .setMessage("이 규칙을 삭제할까요?")
                    .setPositiveButton("삭제", (x, y) -> {
                        Store.removeRule(this, r.id);
                        Scheduler.schedule(this);
                        refreshRules();
                    })
                    .setNegativeButton("취소", null).show()));
            card.addView(row);
            ruleBox.addView(card, lp);
        }
    }

    /** 필요한 권한을 하나씩 차례로 요청한다. */
    private void setupPermissions() {
        if (!granted(android.Manifest.permission.ACCESS_FINE_LOCATION)) {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION}, 10);
            return;
        }
        if (Build.VERSION.SDK_INT >= 29 && !granted(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
            new AlertDialog.Builder(this)
                    .setMessage("출근 시간에 앱을 열지 않아도 위치를 확인하려면, 다음 화면에서 '항상 허용'을 골라 주세요.")
                    .setPositiveButton("다음", (x, y) -> requestPermissions(
                            new String[]{android.Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 11))
                    .setNegativeButton("취소", null).show();
            return;
        }
        if (!notifOk()) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 12);
            return;
        }
        if (!batteryOk()) {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
            return;
        }
        toast("모든 권한 준비됨");
        refreshRules();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        boolean ok = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        refreshRules();
        if (ok) setupPermissions();
        else if (code == 11) toast("설정 → 애플리케이션 → 지도도우미 → 권한 → 위치 → '항상 허용'으로 바꿔 주세요");
        else toast("권한이 없으면 위치 자동 출발이 동작하지 않습니다");
    }

    private static int parseHm(String s) {
        String[] p = s.trim().split("[:시 ]+");
        int h = Integer.parseInt(p[0].trim());
        int m = p.length > 1 && !p[1].trim().isEmpty() ? Integer.parseInt(p[1].replace("분", "").trim()) : 0;
        if (h < 0 || h > 23 || m < 0 || m > 59) throw new IllegalArgumentException();
        return h * 60 + m;
    }

    private void addRuleDialog() {
        List<Store.Dest> dests = Store.dests(this);
        if (dests.isEmpty()) { toast("먼저 ② 목적지를 추가하세요"); return; }

        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(hint("이 장소 근처에 가면"));
        EditText place = new EditText(this);
        place.setText("강일역");
        f.addView(place);
        f.addView(hint("반경 (m)"));
        EditText radius = new EditText(this);
        radius.setText("300");
        radius.setInputType(InputType.TYPE_CLASS_NUMBER);
        f.addView(radius);
        f.addView(hint("이 목적지 안내 시작"));
        android.widget.Spinner sp = new android.widget.Spinner(this);
        String[] names = new String[dests.size()];
        int sel = 0;
        for (int i = 0; i < dests.size(); i++) {
            names[i] = dests.get(i).name;
            if (names[i].equals("회현역1번출구")) sel = i;
        }
        sp.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        sp.setSelection(sel);
        f.addView(sp);
        f.addView(hint("시간대 (시작 ~ 끝)"));
        LinearLayout tr = new LinearLayout(this);
        EditText st = new EditText(this);
        st.setText("07:00");
        EditText en = new EditText(this);
        en.setText("08:00");
        tr.addView(st, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        tr.addView(text(" ~ ", 16, false));
        tr.addView(en, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        f.addView(tr);
        android.widget.CheckBox wd = new android.widget.CheckBox(this);
        wd.setText("평일만 (토·일 제외)");
        wd.setChecked(true);
        f.addView(wd);

        new AlertDialog.Builder(this)
                .setTitle("자동 출발 규칙")
                .setView(f)
                .setPositiveButton("장소 검색 후 저장", (x, y) -> {
                    Store.Rule r = new Store.Rule();
                    try {
                        r.start = parseHm(st.getText().toString());
                        r.end = parseHm(en.getText().toString());
                        r.radius = Math.max(50, Integer.parseInt(radius.getText().toString().trim()));
                    } catch (Exception e) { toast("시간(예: 07:00)이나 반경을 확인하세요"); return; }
                    if (r.end <= r.start) { toast("끝 시각이 시작보다 늦어야 합니다"); return; }
                    r.id = "r" + System.currentTimeMillis();
                    r.place = place.getText().toString().trim();
                    r.dest = names[sp.getSelectedItemPosition()];
                    r.weekdays = wd.isChecked();
                    r.enabled = true;
                    r.firedDate = "";
                    if (r.place.isEmpty()) { toast("장소를 입력하세요"); return; }
                    pickPlaceAndSave(r);
                })
                .setNegativeButton("취소", null).show();
    }

    private void pickPlaceAndSave(Store.Rule r) {
        toast("'" + r.place + "' 검색 중…");
        new Thread(() -> {
            List<Launcher.Place> res = Launcher.search(r.place);
            runOnUiThread(() -> {
                if (res.isEmpty()) { toast("장소를 찾지 못했습니다"); return; }
                String[] items = new String[res.size()];
                for (int i = 0; i < res.size(); i++) items[i] = res.get(i).name + "\n" + res.get(i).addr;
                new AlertDialog.Builder(this)
                        .setTitle("'" + r.place + "' 위치 선택")
                        .setItems(items, (x, which) -> {
                            r.lat = res.get(which).lat;
                            r.lng = res.get(which).lng;
                            Store.putRule(this, r);
                            Scheduler.schedule(this);
                            refreshRules();
                            toast("저장했습니다");
                            if (!bgLocationOk() || !notifOk() || !batteryOk()) setupPermissions();
                        })
                        .setNegativeButton("취소", null).show();
            });
        }).start();
    }

    // ------------------------------------------------------------------ 동작
    private void searchAndAdd(String q, EditText input) {
        if (q.isEmpty()) { toast("목적지 이름을 입력하세요"); return; }
        toast("검색 중…");
        new Thread(() -> {
            List<Launcher.Place> r = Launcher.search(q);
            runOnUiThread(() -> {
                if (r.isEmpty()) {
                    new AlertDialog.Builder(this)
                            .setMessage("검색 결과가 없습니다. 좌표 없이 추가하고, 출발할 때 네이버지도 검색으로 열까요?")
                            .setPositiveButton("추가", (x, y) -> {
                                Store.upsert(this, new Store.Dest(q, "", ""));
                                input.setText("");
                                refreshDests();
                            })
                            .setNegativeButton("취소", null).show();
                    return;
                }
                String[] items = new String[r.size()];
                for (int i = 0; i < r.size(); i++) items[i] = r.get(i).name + "\n" + r.get(i).addr;
                new AlertDialog.Builder(this)
                        .setTitle("'" + q + "' 위치 선택")
                        .setItems(items, (x, which) -> {
                            Launcher.Place p = r.get(which);
                            // 목적지 이름은 입력한 그대로(링크 주소와 같게) 저장한다.
                            Store.upsert(this, new Store.Dest(q, p.lat, p.lng));
                            input.setText("");
                            refreshDests();
                            toast(q + " 추가됨");
                        })
                        .setNegativeButton("취소", null).show();
            });
        }).start();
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

    private void openNmapNotificationSettings() {
        // 최신 안드로이드는 다른 앱의 알림 설정 화면을 바로 열어 주지 않으므로(자기 앱 화면이 뜸)
        // 네이버지도 '앱 정보'를 열고 거기서 '알림'으로 들어가게 한다.
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + Store.NMAP_PKG)));
            Toast.makeText(this, "네이버 지도 앱 정보 → '알림' → 길안내 항목을 '중요'로", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            toast("네이버지도 앱을 찾을 수 없습니다");
        }
    }

    private void openByDefaultSettings() {
        Intent i;
        if (Build.VERSION.SDK_INT >= 31) {
            i = new Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:" + getPackageName()));
        } else {
            i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
        }
        try { startActivity(i); } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    private void showLog() {
        String log = Store.logText(this);
        TextView tv = new TextView(this);
        tv.setText(log.isEmpty() ? "(기록 없음)" : log);
        tv.setTextIsSelectable(true);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setPadding(dp(16), dp(8), dp(16), dp(8));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
        new AlertDialog.Builder(this)
                .setTitle("기록")
                .setView(sv)
                .setPositiveButton("복사", (x, y) -> {
                    ClipboardManager cm = getSystemService(ClipboardManager.class);
                    cm.setPrimaryClip(ClipData.newPlainText("지도도우미 기록", log));
                    toast("복사했습니다");
                })
                .setNegativeButton("닫기", null).show();
    }

    private boolean isServiceEnabled() {
        String on = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null) return false;
        ComponentName me = new ComponentName(this, NaviService.class);
        for (String s : on.split(":")) {
            ComponentName c = ComponentName.unflattenFromString(s);
            if (me.equals(c)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ 작은 도우미
    private void section(String s) {
        TextView t = text(s, 17, true);
        t.setPadding(0, dp(22), 0, dp(6));
        root.addView(t);
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(Color.parseColor("#1A1A1A"));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView hint(String s) {
        TextView t = text(s, 13, false);
        t.setTextColor(Color.parseColor("#666666"));
        t.setPadding(0, dp(2), 0, dp(4));
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(l);
        return b;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
