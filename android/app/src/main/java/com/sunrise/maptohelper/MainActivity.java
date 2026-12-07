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

    private LinearLayout root, destBox;
    private TextView serviceStatus;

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

        // 5. 고급
        section("⑤ 고급 (안 될 때)");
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
