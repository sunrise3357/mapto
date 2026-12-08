package com.sunrise.maptohelper;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * 네이버 검색창 스타일의 장소 검색.
 *  - MODE_START: 자동 출발의 '출발 장소' 고르기 → 결과를 돌려준다 (이름·좌표)
 *  - MODE_DEST : 목적지 추가 → 입력한 이름 그대로, 고른 위치로 저장한다
 */
public class SearchActivity extends BaseActivity {
    static final String MODE = "mode", MODE_START = "start", MODE_DEST = "dest", QUERY = "query";
    static final String R_NAME = "name", R_LAT = "lat", R_LNG = "lng";

    private EditText query;
    private LinearLayout results;
    private View progress;
    private boolean destMode;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_search);
        destMode = MODE_DEST.equals(getIntent().getStringExtra(MODE));
        query = findViewById(R.id.query);
        results = findViewById(R.id.results);
        progress = findViewById(R.id.progress);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.clear).setOnClickListener(v -> { query.setText(""); results.removeAllViews(); showKeyboard(); });
        findViewById(R.id.dot).setBackgroundResource(destMode ? R.drawable.n_dot_red : R.drawable.n_dot_green);
        query.setHint(destMode ? "목적지 이름 (예: 회현역1번출구)" : "출발 장소 (예: 길동역)");
        ((TextView) findViewById(R.id.caption)).setText(destMode
                ? "목적지 추가 · 입력한 이름 그대로 저장되고, 위치는 아래에서 골라요"
                : "출발 장소 고르기 · 이 장소 근처에 가면 길안내가 시작돼요");
        String q = getIntent().getStringExtra(QUERY);
        if (q != null && !q.isEmpty()) query.setText(q);
        query.setOnEditorActionListener((tv, a, ev) -> {
            if (a == EditorInfo.IME_ACTION_SEARCH || a == EditorInfo.IME_ACTION_DONE) { search(); return true; }
            return false;
        });
        if (q != null && !q.isEmpty() && !destMode) search(); else showKeyboard();
    }

    private void showKeyboard() {
        query.requestFocus();
        query.postDelayed(() -> {
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) imm.showSoftInput(query, InputMethodManager.SHOW_IMPLICIT);
        }, 200);
    }

    private void search() {
        String q = query.getText().toString().trim();
        if (q.isEmpty()) return;
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(query.getWindowToken(), 0);
        progress.setVisibility(View.VISIBLE);
        results.removeAllViews();
        new Thread(() -> {
            List<Launcher.Place> res = Launcher.search(q);
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                if (res.isEmpty()) {
                    TextView t = new TextView(this);
                    t.setText("검색 결과가 없어요. 다른 이름으로 검색해 보세요.");
                    t.setTextSize(14);
                    t.setTextColor(getColor(R.color.n_text2));
                    t.setPadding(dp(16), dp(16), dp(16), dp(16));
                    results.addView(t);
                    return;
                }
                for (Launcher.Place p : res) {
                    View row = getLayoutInflater().inflate(R.layout.item_result, results, false);
                    ((TextView) row.findViewById(R.id.name)).setText(p.name);
                    ((TextView) row.findViewById(R.id.cat)).setText(p.category);
                    ((TextView) row.findViewById(R.id.addr)).setText(p.addr);
                    View.OnClickListener pick = v -> picked(q, p);
                    row.findViewById(R.id.body).setOnClickListener(pick);
                    row.findViewById(R.id.pick).setOnClickListener(pick);
                    row.findViewById(R.id.map).setOnClickListener(v -> Launcher.openNmap(this, Launcher.placeUri(p.lat, p.lng, p.name)));
                    results.addView(row);
                }
            });
        }).start();
    }

    private void picked(String typed, Launcher.Place p) {
        if (destMode) {
            Store.upsert(this, new Store.Dest(typed, p.lat, p.lng));
            Toast.makeText(this, typed + " 추가됨", Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK);
        } else {
            setResult(RESULT_OK, new Intent().putExtra(R_NAME, p.name).putExtra(R_LAT, p.lat).putExtra(R_LNG, p.lng));
        }
        finish();
    }
}
