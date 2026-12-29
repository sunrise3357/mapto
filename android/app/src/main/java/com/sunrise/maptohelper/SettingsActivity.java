package com.sunrise.maptohelper;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

/** 한 번 해 두면 되는 설정: 화면, 접근성, 자동 출발(간격·권한), 고급. */
public class SettingsActivity extends BaseActivity {

    private LinearLayout list, cur; // cur = 지금 채우는 카드

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_settings);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        list = findViewById(R.id.list);
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    private void build() {
        list.removeAllViews();

        section("화면");
        row("글자 크기", null, Store.FONT_NAMES[Store.fontLevel(this)] + " ›", true, v -> fontSheet());

        section("자동 안내시작");
        boolean acc = Perms.accessibility(this);
        row("접근성 서비스", acc ? null : "‘오늘도출근 자동 안내시작’을 켜야 버튼을 대신 눌러요",
                acc ? "켜짐 ›" : "꺼짐 ›", acc,
                v -> startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        toggle("목적지를 열면 자동으로 누르기", null, Store.autoStart(this), on -> Store.setAutoStart(this, on));
        row("접근성 켜기가 막힐 때", "앱 정보 → 오른쪽 위 ⋮ → ‘제한된 설정 허용’", "›", true,
                v -> startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))));

        section("자동 출발");
        row("위치 확인 간격", Store.intervalSummary(this), "›", true, v -> intervalSheet());
        boolean loc = Perms.bgLocation(this);
        row("위치 ‘항상 허용’", null, loc ? "허용됨 ›" : "필요 ›", loc, v -> askLocation());
        boolean noti = Perms.notif(this);
        row("알림", null, noti ? "허용됨 ›" : "필요 ›", noti, v -> {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 12);
        });
        boolean bat = Perms.battery(this);
        row("배터리 ‘제한 없음’", bat ? null : "아침 알람이 늦거나 모니터링이 꺼지지 않도록", bat ? "허용됨 ›" : "필요 ›", bat, v -> {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });

        section("남은 역 버블");
        toggle("네이버지도 안내 중 남은 역 수 띄우기", "길안내 동안 파란 원에 남은 역 수, 하차역에서는 '하차', 도보 구간은 걷는 사람. 탭하면 네이버지도, 아래 ✕로 끌면 숨김",
                Store.bubble(this), on -> { Store.setBubble(this, on); NotiWatch.refresh(); });
        row("버블 크기", null, Store.BUBBLE_NAMES[Store.bubbleSize(this)] + " ›", true, v -> bubbleSizeDialog());
        boolean ov = Perms.overlay(this);
        row("다른 앱 위에 표시", null, ov ? "허용됨 ›" : "필요 ›", ov, v ->
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        boolean na = Perms.notiAccess(this);
        row("알림 접근", na ? null : "네이버지도 알림에서 남은 역 수를 읽어요. 막히면 ‘제한된 설정 허용’ 먼저",
                na ? "허용됨 ›" : "필요 ›", na, v -> openNotiAccess());

        section("고급");
        row("누를 버튼 글자", Store.steps(this).replace("|", " | ").replace("\n", "  ▸  "), "›", true, v -> editSteps());
        toggle("화면 글자 기록", "안 눌릴 때 켜고 한 번 출발 → 기록을 복사해 보내기", Store.screenLog(this), on -> Store.setScreenLog(this, on));
        row("기록 보기", null, "›", true, v -> showLog());

        TextView ver = new TextView(this);
        try { ver.setText("오늘도출근 " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName); } catch (Exception ignored) {}
        ver.setTextSize(12);
        ver.setTextColor(getColor(R.color.n_text3));
        ver.setPadding(dp(28), dp(16), dp(28), 0);
        list.addView(ver);
    }

    private void bubbleSizeDialog() {
        String[] items = new String[Store.BUBBLE_DP.length];
        for (int i = 0; i < items.length; i++) items[i] = Store.BUBBLE_NAMES[i] + " (" + Store.BUBBLE_DP[i] + "dp)";
        new MaterialAlertDialogBuilder(this)
                .setTitle("버블 크기")
                .setSingleChoiceItems(items, Store.bubbleSize(this), (d, which) -> {
                    Store.setBubbleSize(this, which);
                    NotiWatch.resize();
                    d.dismiss();
                    build();
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    private void openNotiAccess() {
        Intent i;
        if (Build.VERSION.SDK_INT >= 30) {
            i = new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                            new android.content.ComponentName(this, NotiWatch.class).flattenToString());
        } else {
            i = new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
        }
        try { startActivity(i); }
        catch (Exception e) { startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
    }

    // ------------------------------------------------------------------ 글자 크기
    private void fontSheet() {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        View v = getLayoutInflater().inflate(R.layout.sheet_font, null);
        sheet.setContentView(v);
        LinearLayout opts = v.findViewById(R.id.opts);
        TextView pvBig = v.findViewById(R.id.pvBig), pvSub = v.findViewById(R.id.pvSub);
        float baseBig = 23, baseSub = 15;
        int[] cur = {Store.fontLevel(this)};
        float sysScale = getResources().getConfiguration().fontScale / Store.FONT_SCALES[cur[0]]; // 폰 자체 글꼴 배율
        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            for (int i = 0; i < opts.getChildCount(); i++) {
                LinearLayout col = (LinearLayout) opts.getChildAt(i);
                TextView big = (TextView) col.getChildAt(0), lab = (TextView) col.getChildAt(1);
                boolean sel = i == cur[0];
                int c = getColor(sel ? R.color.n_acc : R.color.n_text);
                big.setTextColor(c);
                big.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
                big.setBackgroundResource(sel ? R.drawable.n_box : 0);
                lab.setTextColor(getColor(sel ? R.color.n_acc : R.color.n_text2));
            }
            // 미리보기는 고른 크기로 (현재 화면 배율을 빼고 다시 곱함)
            float k = Store.FONT_SCALES[cur[0]] / Store.FONT_SCALES[Store.fontLevel(this)];
            pvBig.setTextSize(baseBig * k);
            pvSub.setTextSize(baseSub * k);
        };
        float[] sample = {13, 15, 17, 19, 21};
        for (int i = 0; i < 5; i++) {
            int level = i;
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView big = new TextView(this);
            big.setText("가");
            big.setGravity(Gravity.CENTER);
            // 견본 '가'는 폰 배율과 상관없이 단계별 크기로
            big.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, sample[i] * Math.min(sysScale, 1.3f));
            col.addView(big, new LinearLayout.LayoutParams(dp(48), dp(48)));
            TextView lab = new TextView(this);
            lab.setText(Store.FONT_NAMES[i]);
            lab.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 12);
            lab.setGravity(Gravity.CENTER);
            col.addView(lab, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            col.setOnClickListener(x -> { cur[0] = level; render[0].run(); });
            opts.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        render[0].run();
        sheet.setOnDismissListener(d -> {
            if (cur[0] != Store.fontLevel(this)) {
                Store.setFontLevel(this, cur[0]);
                recreate(); // 이 화면부터 바로 적용, 홈은 돌아갈 때 적용
            }
        });
        sheet.show();
    }

    // ------------------------------------------------------------------ 위치 확인 간격
    private void intervalSheet() {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        View v = getLayoutInflater().inflate(R.layout.sheet_interval, null);
        sheet.setContentView(v);
        EditText farKm = v.findViewById(R.id.farKm), nearKm = v.findViewById(R.id.nearKm);
        EditText secFar = v.findViewById(R.id.secFar), secMid = v.findViewById(R.id.secMid), secNear = v.findViewById(R.id.secNear);
        TextView midKm = v.findViewById(R.id.midKm);
        Runnable fill = () -> {};
        Runnable updateMid = () -> midKm.setText(txt(nearKm, "1") + " ~ " + txt(farKm, "3") + " km");
        farKm.setText(Store.km(Store.farKm(this)));
        nearKm.setText(Store.km(Store.nearKm(this)));
        secFar.setText(String.valueOf(Store.secFar(this)));
        secMid.setText(String.valueOf(Store.secMid(this)));
        secNear.setText(String.valueOf(Store.secNear(this)));
        updateMid.run();
        android.text.TextWatcher w = new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable e) { updateMid.run(); }
        };
        farKm.addTextChangedListener(w);
        nearKm.addTextChangedListener(w);
        v.findViewById(R.id.reset).setOnClickListener(x -> {
            farKm.setText(Store.km(Store.DEF_FAR_KM));
            nearKm.setText(Store.km(Store.DEF_NEAR_KM));
            secFar.setText(String.valueOf(Store.DEF_SEC_FAR));
            secMid.setText(String.valueOf(Store.DEF_SEC_MID));
            secNear.setText(String.valueOf(Store.DEF_SEC_NEAR));
        });
        v.findViewById(R.id.cancel).setOnClickListener(x -> sheet.dismiss());
        v.findViewById(R.id.save).setOnClickListener(x -> {
            float far, near;
            int sf, sm, sn;
            try {
                far = Float.parseFloat(txt(farKm, ""));
                near = Float.parseFloat(txt(nearKm, ""));
                sf = Integer.parseInt(txt(secFar, ""));
                sm = Integer.parseInt(txt(secMid, ""));
                sn = Integer.parseInt(txt(secNear, ""));
            } catch (Exception e) { toast("숫자를 모두 입력해 주세요"); return; }
            if (near <= 0 || far <= near) { toast("‘가까울 때’ 거리는 ‘멀 때’보다 작아야 해요"); return; }
            if (sf < Store.MIN_SEC || sm < Store.MIN_SEC || sn < Store.MIN_SEC) { toast("간격은 최소 " + Store.MIN_SEC + "초예요"); return; }
            Store.setIntervals(this, far, near, sf, sm, sn);
            sheet.dismiss();
            build();
            toast("다음 위치 확인부터 적용돼요");
        });
        sheet.show();
    }

    private static String txt(EditText e, String def) {
        String s = e.getText().toString().trim();
        return s.isEmpty() ? def : s;
    }

    // ------------------------------------------------------------------ 권한
    private void askLocation() {
        if (!Perms.location(this)) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 10);
            return;
        }
        if (Build.VERSION.SDK_INT >= 29 && !Perms.bgLocation(this)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("위치 ‘항상 허용’")
                    .setMessage("다음 화면에서 ‘항상 허용’을 골라 주세요.")
                    .setPositiveButton("다음", (x, y) -> requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 11))
                    .setNegativeButton("취소", null)
                    .show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        build();
        boolean ok = res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (code == 10 && ok) askLocation();
        if (code == 11 && !ok) toast("설정 → 애플리케이션 → 오늘도출근 → 권한 → 위치 → ‘항상 허용’");
        Scheduler.schedule(this);
    }

    // ------------------------------------------------------------------ 고급
    private void editSteps() {
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setText(Store.steps(this));
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(24), dp(4), dp(24), 0);
        wrap.addView(et);
        new MaterialAlertDialogBuilder(this)
                .setTitle("누를 버튼 글자")
                .setMessage("한 줄 = 한 단계. 같은 단계의 다른 이름은 | 로 구분해요.")
                .setView(wrap)
                .setPositiveButton("저장", (x, y) -> { Store.setSteps(this, et.getText().toString()); build(); })
                .setNeutralButton("기본값", (x, y) -> { Store.setSteps(this, Store.DEFAULT_STEPS); build(); })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showLog() {
        String log = Store.logText(this);
        TextView tv = new TextView(this);
        tv.setText(log.isEmpty() ? "(기록 없음)" : log);
        tv.setTextIsSelectable(true);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setPadding(dp(24), dp(8), dp(24), dp(8));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
        new MaterialAlertDialogBuilder(this)
                .setTitle("기록")
                .setView(sv)
                .setPositiveButton("복사", (x, y) -> {
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("오늘도출근 기록", log));
                    toast("복사했습니다");
                })
                .setNeutralButton("지우기", (x, y) -> { Store.clearLog(this); toast("지웠습니다"); })
                .setNegativeButton("닫기", null)
                .show();
    }

    // ------------------------------------------------------------------ 행 만들기
    /** 구역마다 둥근 카드 하나: 제목이 카드 안 맨 위에 들어간다. */
    private void section(String title) {
        cur = new LinearLayout(this);
        cur.setOrientation(LinearLayout.VERTICAL);
        cur.setBackgroundResource(R.drawable.n_card);
        cur.setClipToOutline(true);
        cur.setPadding(0, 0, 0, dp(4));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(14);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(getColor(R.color.n_text2));
        t.setPadding(dp(20), dp(14), dp(20), dp(4));
        cur.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), dp(list.getChildCount() > 0 ? 10 : 4), dp(16), 0);
        list.addView(cur, lp);
    }

    /** 카드 안 두 번째 행부터 위에 얇은 줄 */
    private void addRow(View r) {
        if (cur.getChildCount() > 1) {
            View line = new View(this);
            line.setBackgroundColor(getColor(R.color.n_line));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
            lp.setMargins(dp(20), 0, dp(20), 0);
            cur.addView(line, lp);
        }
        cur.addView(r);
    }

    private void row(String title, String sub, String value, boolean ok, View.OnClickListener click) {
        View r = getLayoutInflater().inflate(R.layout.item_setting, cur, false);
        ((TextView) r.findViewById(R.id.title)).setText(title);
        if (sub != null) {
            TextView s = r.findViewById(R.id.sub);
            s.setText(sub);
            s.setVisibility(View.VISIBLE);
        }
        TextView val = r.findViewById(R.id.value);
        val.setText(value);
        if (!ok) val.setTextColor(getColor(R.color.n_red));
        else if ("›".equals(value)) val.setTextColor(getColor(R.color.n_text3));
        r.findViewById(R.id.body).setOnClickListener(click);
        addRow(r);
    }

    interface OnToggle { void set(boolean on); }

    private void toggle(String title, String sub, boolean checked, OnToggle t) {
        View r = getLayoutInflater().inflate(R.layout.item_setting, cur, false);
        ((TextView) r.findViewById(R.id.title)).setText(title);
        if (sub != null) {
            TextView s = r.findViewById(R.id.sub);
            s.setText(sub);
            s.setVisibility(View.VISIBLE);
        }
        r.findViewById(R.id.value).setVisibility(View.GONE);
        MaterialSwitch sw = r.findViewById(R.id.toggle);
        sw.setVisibility(View.VISIBLE);
        sw.setChecked(checked);
        r.findViewById(R.id.body).setOnClickListener(v -> { sw.setChecked(!sw.isChecked()); t.set(sw.isChecked()); });
        addRow(r);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
