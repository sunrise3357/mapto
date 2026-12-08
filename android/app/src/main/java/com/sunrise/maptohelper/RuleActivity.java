package com.sunrise.maptohelper;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;

import java.util.ArrayList;
import java.util.List;

/** 자동 출발 규칙 만들기·고치기 (네이버 길찾기 화면 스타일). */
public class RuleActivity extends BaseActivity {


    private Store.Rule rule;
    private boolean isNew;
    private TextView title, place, dest, start, end;
    private LinearLayout dayRow;
    private TextView placeMap, placeHint;
    private Slider radius;
    private TextView radiusVal, radiusWarn;
    private final List<TextView> dayViews = new ArrayList<>();

    private final ActivityResultLauncher<Intent> pickPlace = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), res -> {
                if (res.getResultCode() != RESULT_OK || res.getData() == null) return;
                Intent d = res.getData();
                rule.place = d.getStringExtra(SearchActivity.R_NAME);
                rule.lat = d.getStringExtra(SearchActivity.R_LAT);
                rule.lng = d.getStringExtra(SearchActivity.R_LNG);
                bind();
            });

    private final ActivityResultLauncher<Intent> addDest = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), res -> {
                if (res.getResultCode() != RESULT_OK) return;
                List<Store.Dest> ds = Store.dests(this);
                if (!ds.isEmpty()) rule.dest = ds.get(ds.size() - 1).name; // 방금 추가한 목적지
                bind();
            });

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_rule);

        String id = getIntent().getStringExtra("id");
        for (Store.Rule r : Store.rules(this)) if (r.id.equals(id)) rule = r;
        isNew = rule == null;
        if (isNew) {
            rule = new Store.Rule();
            rule.id = "r" + System.currentTimeMillis();
            rule.name = Store.rules(this).isEmpty() ? "출근" : "퇴근";
            rule.place = ""; rule.lat = ""; rule.lng = "";
            rule.radius = 300; rule.start = 7 * 60; rule.end = 8 * 60;
            rule.days = Store.Rule.WEEKDAYS;
            rule.enabled = true;
            rule.firedDate = "";
            rule.dest = ""; // 직접 고르게 (실수로 엉뚱한 목적지가 저장되지 않도록)
        }
        if (b != null && savedRule != null) rule = savedRule; // 화면 재생성 시 편집 내용 유지

        title = findViewById(R.id.title);
        place = findViewById(R.id.place);
        placeMap = findViewById(R.id.placeMap);
        placeHint = findViewById(R.id.placeHint);
        placeMap.setOnClickListener(v -> Launcher.openNmap(this, Launcher.placeUri(rule.lat, rule.lng, rule.place)));
        dest = findViewById(R.id.dest);
        start = findViewById(R.id.start);
        end = findViewById(R.id.end);
        radius = findViewById(R.id.radius);
        radiusVal = findViewById(R.id.radiusVal);
        radiusWarn = findViewById(R.id.radiusWarn);
        dayRow = findViewById(R.id.dayRow);

        findViewById(R.id.back).setOnClickListener(v -> finish());
        View del = findViewById(R.id.delete);
        del.setVisibility(isNew ? View.GONE : View.VISIBLE);
        del.setOnClickListener(v -> confirmDelete());
        title.setOnClickListener(v -> rename());
        findViewById(R.id.placeRow).setOnClickListener(v -> pickPlace.launch(new Intent(this, SearchActivity.class)
                .putExtra(SearchActivity.MODE, SearchActivity.MODE_START).putExtra(SearchActivity.QUERY, rule.place)));
        findViewById(R.id.destRow).setOnClickListener(v -> chooseDest());
        start.setOnClickListener(v -> openWheel(editing == 1 ? 0 : 1));
        end.setOnClickListener(v -> openWheel(editing == 2 ? 0 : 2));
        setupWheels();
        findViewById(R.id.radiusMinus).setOnClickListener(v -> { rule.radius = Store.Rule.snapRadius(rule.radius - 50); bind(); });
        findViewById(R.id.radiusPlus).setOnClickListener(v -> { rule.radius = Store.Rule.snapRadius(rule.radius + 50); bind(); });

        buildRadiusTabs();
        buildDays();
        findViewById(R.id.save).setOnClickListener(v -> { if (valid()) saveAndClose(); });
        findViewById(R.id.test).setOnClickListener(v -> {
            if (!valid()) return;
            Store.putRule(this, rule);
            isNew = false;
            Scheduler.schedule(this);
            WatchService.test(this, rule.id);
            toast("15초 뒤 실행합니다. 홈으로 나가거나 화면을 꺼 보세요.");
        });
        bind();
    }

    // 글자 크기 변경 등으로 화면이 다시 만들어져도 편집 중인 내용 유지
    private static Store.Rule savedRule;
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); savedRule = rule; }
    @Override protected void onDestroy() { super.onDestroy(); if (isFinishing()) savedRule = null; }

    private void bind() {
        title.setText(rule.name);
        place.setText(rule.place.isEmpty() ? "출발 장소 검색" : rule.place);
        place.setTextColor(getColor(rule.place.isEmpty() ? R.color.n_text3 : R.color.n_text));
        boolean hasPos = rule.lat != null && !rule.lat.isEmpty();
        placeMap.setVisibility(hasPos ? View.VISIBLE : View.GONE);
        placeHint.setVisibility(hasPos ? View.GONE : View.VISIBLE);
        dest.setText(rule.dest.isEmpty() ? "목적지 고르기" : rule.dest);
        dest.setTextColor(getColor(rule.dest.isEmpty() ? R.color.n_text3 : R.color.n_text));
        start.setText(Store.Rule.hm(rule.start));
        end.setText(Store.Rule.hm(rule.end));
        start.setBackgroundResource(editing == 1 ? R.drawable.n_time_sel : 0);
        end.setBackgroundResource(editing == 2 ? R.drawable.n_time_sel : 0);
        rule.radius = Store.Rule.snapRadius(rule.radius);
        if (radius.getValue() != rule.radius) radius.setValue(rule.radius);
        radiusVal.setText(rule.radius >= 1000 ? "1km" : rule.radius + "m");
        radiusWarn.setVisibility(rule.radius <= 200 ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 7; i++) {
            TextView t = dayViews.get(i);
            boolean on = (rule.days & (1 << i)) != 0;
            t.setBackgroundResource(on ? R.drawable.n_day_on : R.drawable.n_day_off);
            t.setTextColor(on ? 0xFFFFFFFF : getColor(R.color.n_text2));
            t.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void buildRadiusTabs() {
        rule.radius = Store.Rule.snapRadius(rule.radius);
        radius.setValue(rule.radius);
        radius.addOnChangeListener((sl, value, fromUser) -> {
            if (fromUser) { rule.radius = Math.round(value); bind(); }
        });
    }

    private void buildDays() {
        for (int i = 0; i < 7; i++) {
            int bit = 1 << i;
            TextView t = new TextView(this);
            t.setText(Store.Rule.DAY_NAMES[i]);
            t.setTextSize(15);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> { rule.days ^= bit; bind(); });
            // 정사각형 동그라미: 칸 너비에 맞춰 높이도 같게
            FrameLayout cell = new FrameLayout(this);
            int size = dp(40);
            cell.addView(t, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
            dayRow.addView(cell, new LinearLayout.LayoutParams(0, size, 1f));
            dayViews.add(t);
        }
    }

    // ------------------------------------------------------------------ 고르기
    private void rename() {
        EditText et = new EditText(this);
        et.setText(rule.name);
        et.setSelection(et.getText().length());
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setMaxLines(1);
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(24), dp(8), dp(24), 0);
        wrap.addView(et);
        androidx.appcompat.app.AlertDialog d = new MaterialAlertDialogBuilder(this)
                .setTitle("이름")
                .setView(wrap)
                .setPositiveButton("확인", (x, y) -> {
                    String n = et.getText().toString().trim();
                    if (!n.isEmpty()) { rule.name = n; bind(); }
                })
                .setNegativeButton("취소", null)
                .show();
        et.setOnEditorActionListener((v, a, e) -> {
            d.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick();
            return true;
        });
        et.requestFocus();
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    private void chooseDest() {
        List<Store.Dest> ds = Store.dests(this);
        String[] items = new String[ds.size() + 1];
        int sel = -1;
        for (int i = 0; i < ds.size(); i++) {
            items[i] = ds.get(i).name;
            if (items[i].equals(rule.dest)) sel = i;
        }
        items[ds.size()] = "+ 새 목적지 추가";
        new MaterialAlertDialogBuilder(this)
                .setTitle("안내할 목적지")
                .setSingleChoiceItems(items, sel, (dlg, which) -> {
                    dlg.dismiss();
                    if (which == ds.size()) {
                        addDest.launch(new Intent(this, SearchActivity.class).putExtra(SearchActivity.MODE, SearchActivity.MODE_DEST));
                    } else {
                        rule.dest = items[which];
                        bind();
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------ 시간 휠
    private int editing;     // 0: 접힘, 1: 시작, 2: 끝
    private int keepLen;     // 시작을 바꿀 때 유지할 길이(분)
    private Wheel wheelH, wheelM;
    private static final int LAST = 23 * 60 + 55;

    private void setupWheels() {
        wheelH = findViewById(R.id.wheelH);
        wheelM = findViewById(R.id.wheelM);
        String[] hs = new String[24], ms = new String[12];
        for (int i = 0; i < 24; i++) hs[i] = String.format(java.util.Locale.KOREA, "%02d", i);
        for (int i = 0; i < 12; i++) ms[i] = String.format(java.util.Locale.KOREA, "%02d", i * 5);
        wheelH.setItems(hs);
        wheelM.setItems(ms);
        Wheel.OnChange ch = i -> onWheel();
        wheelH.setOnChange(ch);
        wheelM.setOnChange(ch);
    }

    private void openWheel(int which) {
        editing = which;
        View box = findViewById(R.id.wheelBox);
        box.setVisibility(which == 0 ? View.GONE : View.VISIBLE);
        if (which != 0) {
            int m = which == 1 ? rule.start : rule.end;
            keepLen = rule.end - rule.start;
            if (keepLen <= 0) keepLen = 60;
            wheelH.setIndex(m / 60);
            wheelM.setIndex(Math.round((m % 60) / 5f) % 12);
        }
        bind();
    }

    /** 휠이 펼쳐진 채로 다른 곳을 누르면 접는다 (누른 동작은 그대로 전달). */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (editing != 0 && e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                && !hit(findViewById(R.id.wheelBox), e) && !hit(start, e) && !hit(end, e)) {
            openWheel(0);
        }
        return super.dispatchTouchEvent(e);
    }

    private static boolean hit(View v, android.view.MotionEvent e) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        int[] p = new int[2];
        v.getLocationOnScreen(p);
        float x = e.getRawX(), y = e.getRawY();
        return x >= p[0] && x < p[0] + v.getWidth() && y >= p[1] && y < p[1] + v.getHeight();
    }

    private void onWheel() {
        int t = wheelH.index() * 60 + wheelM.index() * 5;
        if (editing == 1) {
            // 시작을 바꾸면 끝이 같은 길이만큼 따라감 (새 규칙은 1시간), 23:55에서 멈춤
            rule.start = t;
            rule.end = Math.min(t + keepLen, LAST);
        } else if (editing == 2) {
            rule.end = t;
        }
        bind();
    }

    // ------------------------------------------------------------------ 저장
    private boolean valid() {
        if (rule.lat == null || rule.lat.isEmpty()) { toast("출발 장소를 골라 주세요"); return false; }
        if (rule.dest == null || rule.dest.isEmpty()) { toast("안내할 목적지를 골라 주세요"); return false; }
        if (rule.end <= rule.start) { toast("끝 시각이 시작보다 늦어야 합니다"); return false; }
        if (rule.days == 0) { toast("요일을 하나 이상 골라 주세요"); return false; }
        return true;
    }

    private void saveAndClose() {
        Store.putRule(this, rule);
        Scheduler.schedule(this);
        if (!Perms.watchReady(this)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("권한이 더 필요해요")
                    .setMessage("자동 출발은 위치 ‘항상 허용’, 알림, 배터리 ‘제한 없음’이 있어야 앱을 열지 않아도 동작해요.")
                    .setPositiveButton("설정으로", (x, y) -> {
                        startActivity(new Intent(this, SettingsActivity.class));
                        finish();
                    })
                    .setNegativeButton("나중에", (x, y) -> finish())
                    .show();
            return;
        }
        toast("저장했습니다");
        finish();
    }

    private void confirmDelete() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(rule.name)
                .setMessage("이 자동 출발 규칙을 삭제할까요?")
                .setPositiveButton("삭제", (x, y) -> {
                    Store.removeRule(this, rule.id);
                    Scheduler.schedule(this);
                    finish();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
