package com.sunrise.maptohelper;

import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;

import java.util.List;

/** 홈: 매일 쓰는 것만 (상태, 목적지, 자동 출발). 설정은 SettingsActivity. */
public class MainActivity extends AppCompatActivity {

    private LinearLayout destList, ruleList;
    private MaterialCardView banner;
    private TextView bannerText, statusAuto, statusWatchTitle, statusWatch;
    private Button bannerAction;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            refreshStatus();
            h.postDelayed(this, 3000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.inflateMenu(R.menu.main);
        tb.setOnMenuItemClickListener(i -> {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        });
        destList = findViewById(R.id.destList);
        ruleList = findViewById(R.id.ruleList);
        banner = findViewById(R.id.banner);
        bannerText = findViewById(R.id.bannerText);
        bannerAction = findViewById(R.id.bannerAction);
        statusAuto = findViewById(R.id.statusAuto);
        statusWatchTitle = findViewById(R.id.statusWatchTitle);
        statusWatch = findViewById(R.id.statusWatch);
        findViewById(R.id.addDest).setOnClickListener(v -> addDestSheet());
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
    private void refreshBanner() {
        boolean hasRules = false;
        for (Store.Rule r : Store.rules(this)) if (r.enabled) { hasRules = true; break; }
        String msg = null, act = null;
        Runnable run = null;
        if (!Perms.accessibility(this)) {
            msg = "자동 안내시작이 꺼져 있어요";
            act = "켜기";
            run = () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } else if (hasRules && !Perms.watchReady(this)) {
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
        boolean on = Perms.accessibility(this) && Store.autoStart(this);
        statusAuto.setText(on ? "● 자동 안내시작 켜짐" : "○ 자동 안내시작 꺼짐");

        List<Store.Rule> active = Scheduler.activeNow(this);
        if (WatchService.running) {
            String name = active.size() == 1 ? active.get(0).name + " " : "";
            statusWatchTitle.setText(name + "위치 모니터링 중");
            String live = WatchService.liveStatus;
            statusWatch.setText(live != null ? live : "위치 찾는 중…");
        } else {
            boolean any = false;
            for (Store.Rule r : Store.rules(this)) if (r.enabled) { any = true; break; }
            statusWatchTitle.setText(any ? "자동 출발" : "자동 출발 규칙 없음");
            statusWatch.setText(any ? Scheduler.nextText(this) : "아래에서 추가하면 정한 시간·장소에서 길안내가 자동으로 시작돼요");
        }
    }

    // ------------------------------------------------------------------ 목적지
    private void refreshDests() {
        destList.removeAllViews();
        List<Store.Dest> list = Store.dests(this);
        if (list.isEmpty()) {
            destList.addView(emptyText("목적지가 없습니다. ‘추가’를 눌러 주세요."));
            return;
        }
        LayoutInflater inf = getLayoutInflater();
        for (Store.Dest d : list) {
            View card = inf.inflate(R.layout.item_dest, destList, false);
            ((TextView) card.findViewById(R.id.name)).setText(d.name);
            if (!d.hasCoord()) {
                TextView sub = card.findViewById(R.id.sub);
                sub.setText("위치 미확인 — 처음 출발할 때 자동 검색");
                sub.setVisibility(View.VISIBLE);
            }
            card.findViewById(R.id.go).setOnClickListener(v -> startActivity(LaunchActivity.forDest(this, d.name)));
            View more = card.findViewById(R.id.more);
            more.setOnClickListener(v -> {
                PopupMenu pm = new PopupMenu(this, more);
                pm.inflate(R.menu.dest);
                pm.setOnMenuItemClickListener(i -> {
                    if (i.getItemId() == R.id.action_pin) pinShortcut(d.name);
                    else confirmDeleteDest(d.name);
                    return true;
                });
                pm.show();
            });
            destList.addView(card);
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

    private void addDestSheet() {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        View v = getLayoutInflater().inflate(R.layout.sheet_add_dest, null);
        sheet.setContentView(v);
        TextInputEditText q = v.findViewById(R.id.query);
        View progress = v.findViewById(R.id.progress);
        LinearLayout results = v.findViewById(R.id.results);
        Runnable search = () -> {
            String text = q.getText() == null ? "" : q.getText().toString().trim();
            if (text.isEmpty()) return;
            progress.setVisibility(View.VISIBLE);
            results.removeAllViews();
            new Thread(() -> {
                List<Launcher.Place> res = Launcher.search(text);
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    if (res.isEmpty()) {
                        results.addView(emptyText("검색 결과가 없습니다."));
                        return;
                    }
                    for (Launcher.Place p : res) {
                        View row = placeRow(results, p, false);
                        row.setOnClickListener(x -> {
                            Store.upsert(this, new Store.Dest(text, p.lat, p.lng));
                            sheet.dismiss();
                            refreshDests();
                            toast(text + " 추가됨");
                        });
                        results.addView(row);
                    }
                });
            }).start();
        };
        q.setOnEditorActionListener((tv, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_SEARCH || id == EditorInfo.IME_ACTION_DONE) { search.run(); return true; }
            return false;
        });
        sheet.setOnShowListener(x -> q.requestFocus());
        sheet.show();
    }

    View placeRow(LinearLayout parent, Launcher.Place p, boolean checked) {
        View row = getLayoutInflater().inflate(R.layout.item_place, parent, false);
        ((TextView) row.findViewById(R.id.name)).setText(p.name);
        ((TextView) row.findViewById(R.id.addr)).setText(p.addr);
        ((RadioButton) row.findViewById(R.id.radio)).setChecked(checked);
        return row;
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
    private void refreshRules() {
        ruleList.removeAllViews();
        List<Store.Rule> rules = Store.rules(this);
        if (rules.isEmpty()) {
            ruleList.addView(emptyText("규칙이 없습니다. 예) 평일 07:00~08:00, 길동역 근처 → 회현역1번출구"));
            return;
        }
        String today = Store.today();
        LayoutInflater inf = getLayoutInflater();
        for (Store.Rule r : rules) {
            View card = inf.inflate(R.layout.item_rule, ruleList, false);
            ((TextView) card.findViewById(R.id.title)).setText(r.name + "  " + Store.Rule.hm(r.start) + "~" + Store.Rule.hm(r.end));
            ((TextView) card.findViewById(R.id.days)).setText(r.daysText());
            ((TextView) card.findViewById(R.id.route)).setText(r.route());
            if (today.equals(r.firedDate)) {
                TextView note = card.findViewById(R.id.note);
                note.setText("오늘은 실행 완료");
                note.setVisibility(View.VISIBLE);
            }
            MaterialSwitch sw = card.findViewById(R.id.enabled);
            sw.setChecked(r.enabled);
            sw.setOnCheckedChangeListener((c, on) -> {
                r.enabled = on;
                Store.putRule(this, r);
                Scheduler.schedule(this);
                refreshBanner();
                refreshStatus();
            });
            card.setOnClickListener(v -> startActivity(new Intent(this, RuleActivity.class).putExtra("id", r.id)));
            ruleList.addView(card);
        }
    }

    // ------------------------------------------------------------------ 작은 도우미
    private TextView emptyText(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        t.setTextColor(com.google.android.material.color.MaterialColors.getColor(t,
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        int p = Math.round(8 * getResources().getDisplayMetrics().density);
        t.setPadding(p / 2, p, p / 2, p);
        return t;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
