package com.sunrise.maptohelper;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;

import java.util.List;

/** 자동 출발 규칙 만들기·고치기. */
public class RuleActivity extends AppCompatActivity {

    private Store.Rule rule;
    private boolean isNew;
    private TextInputEditText name, place;
    private LinearLayout results;
    private View progress;
    private MaterialButtonToggleGroup radius;
    private ChipGroup dests;
    private MaterialButtonToggleGroup days;
    private static final int[] DAY_IDS = {R.id.d0, R.id.d1, R.id.d2, R.id.d3, R.id.d4, R.id.d5, R.id.d6};
    private Button start, end;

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
            rule.name = Store.rules(this).isEmpty() ? "출근" : "";
            rule.place = ""; rule.lat = ""; rule.lng = "";
            rule.radius = 300; rule.start = 7 * 60; rule.end = 8 * 60;
            rule.days = Store.Rule.WEEKDAYS;
            rule.enabled = true;
            rule.firedDate = "";
            List<Store.Dest> ds = Store.dests(this);
            rule.dest = ds.isEmpty() ? "" : ds.get(0).name;
            for (Store.Dest d : ds) if (d.name.equals("회현역1번출구")) rule.dest = d.name;
        }

        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.setTitle(isNew ? "자동 출발 추가" : "자동 출발 편집");
        tb.setNavigationOnClickListener(v -> finish());
        if (!isNew) {
            tb.inflateMenu(R.menu.rule);
            tb.setOnMenuItemClickListener(i -> { confirmDelete(); return true; });
        }

        name = findViewById(R.id.name);
        name.setText(rule.name);

        // 장소: 엔터 = 검색, 결과는 화면 안 목록
        place = findViewById(R.id.place);
        results = findViewById(R.id.results);
        progress = findViewById(R.id.progress);
        place.setOnEditorActionListener((tv, a, ev) -> {
            if (a == EditorInfo.IME_ACTION_SEARCH || a == EditorInfo.IME_ACTION_DONE) { search(); return true; }
            return false;
        });
        if (!rule.place.isEmpty()) {
            place.setText(rule.place);
            showSelected(new Launcher.Place(rule.place, "저장된 위치", rule.lat, rule.lng));
        }

        radius = findViewById(R.id.radius);
        radius.check(rule.radius <= 150 ? R.id.r150 : rule.radius >= 500 ? R.id.r500 : R.id.r300);

        dests = findViewById(R.id.dests);
        for (Store.Dest d : Store.dests(this)) {
            Chip c = (Chip) getLayoutInflater().inflate(R.layout.chip_filter, dests, false);
            c.setText(d.name);
            c.setId(View.generateViewId());
            c.setChecked(d.name.equals(rule.dest));
            dests.addView(c);
        }

        start = findViewById(R.id.start);
        end = findViewById(R.id.end);
        updateTimes();
        start.setOnClickListener(v -> pickTime(true));
        end.setOnClickListener(v -> pickTime(false));

        days = findViewById(R.id.days);
        for (int i = 0; i < 7; i++) if ((rule.days & (1 << i)) != 0) days.check(DAY_IDS[i]);

        findViewById(R.id.save).setOnClickListener(v -> { if (collect()) saveAndClose(); });
        findViewById(R.id.test).setOnClickListener(v -> {
            if (!collect()) return;
            Store.putRule(this, rule);
            Scheduler.schedule(this);
            WatchService.test(this, rule.id);
            toast("15초 뒤 실행합니다. 홈으로 나가거나 화면을 꺼 보세요.");
        });
    }

    // ------------------------------------------------------------------ 장소 검색
    private void search() {
        String q = place.getText() == null ? "" : place.getText().toString().trim();
        if (q.isEmpty()) return;
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(place.getWindowToken(), 0);
        progress.setVisibility(View.VISIBLE);
        results.removeAllViews();
        new Thread(() -> {
            List<Launcher.Place> res = Launcher.search(q);
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                if (res.isEmpty()) {
                    TextView t = new TextView(this);
                    t.setText("검색 결과가 없습니다.");
                    t.setPadding(8, 24, 8, 8);
                    results.addView(t);
                    return;
                }
                for (Launcher.Place p : res) {
                    View row = row(p, false);
                    row.setOnClickListener(x -> {
                        rule.place = p.name;
                        rule.lat = p.lat;
                        rule.lng = p.lng;
                        place.setText(p.name);
                        showSelected(p);
                    });
                    results.addView(row);
                }
            });
        }).start();
    }

    private void showSelected(Launcher.Place p) {
        results.removeAllViews();
        results.addView(row(p, true));
    }

    private View row(Launcher.Place p, boolean checked) {
        View row = getLayoutInflater().inflate(R.layout.item_place, results, false);
        ((TextView) row.findViewById(R.id.name)).setText(p.name);
        ((TextView) row.findViewById(R.id.addr)).setText(p.addr);
        ((RadioButton) row.findViewById(R.id.radio)).setChecked(checked);
        return row;
    }

    // ------------------------------------------------------------------ 시간
    private void updateTimes() {
        start.setText(Store.Rule.hm(rule.start));
        end.setText(Store.Rule.hm(rule.end));
    }

    private void pickTime(boolean isStart) {
        int m = isStart ? rule.start : rule.end;
        MaterialTimePicker p = new MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setHour(m / 60)
                .setMinute(m % 60)
                .setTitleText(isStart ? "시작 시각" : "끝 시각")
                .build();
        p.addOnPositiveButtonClickListener(v -> {
            int nm = p.getHour() * 60 + p.getMinute();
            if (isStart) rule.start = nm; else rule.end = nm;
            updateTimes();
        });
        p.show(getSupportFragmentManager(), "time");
    }

    // ------------------------------------------------------------------ 저장
    private boolean collect() {
        String n = name.getText() == null ? "" : name.getText().toString().trim();
        rule.name = n.isEmpty() ? "자동 출발" : n;
        if (rule.lat == null || rule.lat.isEmpty()) { toast("출발 장소를 검색해서 골라 주세요"); return false; }
        int rid = radius.getCheckedButtonId();
        rule.radius = rid == R.id.r150 ? 150 : rid == R.id.r500 ? 500 : 300;
        int cid = dests.getCheckedChipId();
        if (cid == View.NO_ID) { toast("안내할 목적지를 골라 주세요"); return false; }
        rule.dest = ((Chip) findViewById(cid)).getText().toString();
        if (rule.end <= rule.start) { toast("끝 시각이 시작보다 늦어야 합니다"); return false; }
        int mask = 0;
        List<Integer> on = days.getCheckedButtonIds();
        for (int i = 0; i < 7; i++) if (on.contains(DAY_IDS[i])) mask |= 1 << i;
        if (mask == 0) { toast("요일을 하나 이상 골라 주세요"); return false; }
        rule.days = mask;
        return true;
    }

    private void saveAndClose() {
        Store.putRule(this, rule);
        Scheduler.schedule(this);
        if (!Perms.watchReady(this)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("권한이 더 필요해요")
                    .setMessage("자동 출발은 위치 '항상 허용', 알림, 배터리 '제한 없음'이 있어야 앱을 열지 않아도 동작합니다.")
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
