package com.sunrise.maptohelper;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/** 한 번 해 두면 되는 설정: 접근성, 권한, 고급. */
public class SettingsActivity extends AppCompatActivity {

    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_settings);
        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.setNavigationOnClickListener(v -> finish());
        list = findViewById(R.id.list);
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    private void build() {
        list.removeAllViews();

        section("자동 안내시작");
        boolean acc = Perms.accessibility(this);
        row("접근성 서비스", "‘지도도우미 자동 안내시작’을 켜야 버튼을 대신 누를 수 있어요",
                acc ? "켜짐" : "꺼짐", acc,
                v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        toggleRow("목적지를 열면 자동으로 누르기", null, Store.autoStart(this), on -> Store.setAutoStart(this, on));
        row("접근성 켜기가 막힐 때", "앱 정보 → 오른쪽 위 ⋮ → ‘제한된 설정 허용’", null, true,
                v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))));

        section("자동 출발 권한");
        boolean loc = Perms.bgLocation(this);
        row("위치 ‘항상 허용’", "앱을 열지 않아도 출근 시간에 위치를 확인", loc ? "허용됨" : "필요", loc, v -> askLocation());
        boolean noti = Perms.notif(this);
        row("알림", "모니터링 중 표시", noti ? "허용됨" : "필요", noti, v -> {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 12);
        });
        boolean bat = Perms.battery(this);
        row("배터리 사용량 ‘제한 없음’", "아침 알람이 늦거나 감시가 꺼지지 않도록", bat ? "허용됨" : "필요", bat, v -> {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });

        section("고급");
        row("누를 버튼 글자", Store.steps(this).replace("\n", "  ▸  "), null, true, v -> editSteps());
        toggleRow("화면 글자 기록", "안 눌릴 때 켜고 한 번 출발 → 기록을 복사해 보내기",
                Store.screenLog(this), on -> Store.setScreenLog(this, on));
        row("기록 보기", null, null, true, v -> showLog());

        TextView ver = new TextView(this);
        try {
            ver.setText("지도도우미 " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
        } catch (Exception ignored) {}
        ver.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        ver.setTextColor(MaterialColors.getColor(ver, com.google.android.material.R.attr.colorOnSurfaceVariant));
        ver.setPadding(dp(16), dp(24), dp(16), 0);
        list.addView(ver);
    }

    // ------------------------------------------------------------------ 권한
    private void askLocation() {
        if (!Perms.location(this)) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 10);
            return;
        }
        if (Build.VERSION.SDK_INT >= 29 && !Perms.bgLocation(this)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("위치 ‘항상 허용’")
                    .setMessage("다음 화면에서 ‘항상 허용’을 골라 주세요.")
                    .setPositiveButton("다음", (x, y) -> requestPermissions(
                            new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 11))
                    .setNegativeButton("취소", null)
                    .show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        build();
        boolean ok = res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (code == 10 && ok) askLocation(); // 이어서 '항상 허용'
        if (code == 11 && !ok) toast("설정 → 애플리케이션 → 지도도우미 → 권한 → 위치 → ‘항상 허용’");
        Scheduler.schedule(this);
    }

    // ------------------------------------------------------------------ 고급
    private void editSteps() {
        TextInputLayout til = new TextInputLayout(this, null,
                com.google.android.material.R.attr.textInputOutlinedStyle);
        til.setHint("한 줄 = 한 단계, 같은 단계의 다른 이름은 |");
        TextInputEditText et = new TextInputEditText(til.getContext());
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setText(Store.steps(this));
        til.addView(et);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(dp(24), dp(8), dp(24), 0);
        wrap.addView(til, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        new MaterialAlertDialogBuilder(this)
                .setTitle("누를 버튼 글자")
                .setView(wrap)
                .setPositiveButton("저장", (x, y) -> {
                    Store.setSteps(this, et.getText() == null ? "" : et.getText().toString());
                    build();
                })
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
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("지도도우미 기록", log));
                    toast("복사했습니다");
                })
                .setNeutralButton("지우기", (x, y) -> { Store.clearLog(this); toast("지웠습니다"); })
                .setNegativeButton("닫기", null)
                .show();
    }

    // ------------------------------------------------------------------ 행 만들기
    private void section(String title) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        t.setTextColor(MaterialColors.getColor(t, androidx.appcompat.R.attr.colorPrimary));
        t.setPadding(dp(16), dp(20), dp(16), dp(4));
        list.addView(t);
    }

    /** status: 오른쪽 상태 글자(없으면 null), ok: 상태 색 (false면 빨강). */
    private void row(String title, String sub, String status, boolean ok, View.OnClickListener click) {
        View r = getLayoutInflater().inflate(R.layout.item_setting, list, false);
        ((TextView) r.findViewById(R.id.title)).setText(title);
        if (sub != null) {
            TextView s = r.findViewById(R.id.sub);
            s.setText(sub);
            s.setVisibility(View.VISIBLE);
        }
        if (status != null) {
            TextView st = r.findViewById(R.id.status);
            st.setText(status);
            st.setTextColor(MaterialColors.getColor(st, ok
                    ? androidx.appcompat.R.attr.colorPrimary : androidx.appcompat.R.attr.colorError));
            st.setVisibility(View.VISIBLE);
        }
        r.setOnClickListener(click);
        list.addView(r);
    }

    interface OnToggle { void set(boolean on); }

    private void toggleRow(String title, String sub, boolean checked, OnToggle t) {
        View r = getLayoutInflater().inflate(R.layout.item_setting, list, false);
        ((TextView) r.findViewById(R.id.title)).setText(title);
        if (sub != null) {
            TextView s = r.findViewById(R.id.sub);
            s.setText(sub);
            s.setVisibility(View.VISIBLE);
        }
        r.findViewById(R.id.chevron).setVisibility(View.GONE);
        MaterialSwitch sw = r.findViewById(R.id.toggle);
        sw.setVisibility(View.VISIBLE);
        sw.setChecked(checked);
        r.setOnClickListener(v -> {
            sw.setChecked(!sw.isChecked());
            t.set(sw.isChecked());
        });
        list.addView(r);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
