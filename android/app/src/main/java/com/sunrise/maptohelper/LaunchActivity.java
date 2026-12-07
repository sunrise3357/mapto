package com.sunrise.maptohelper;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.util.List;

/**
 * 목적지를 받아 네이버지도로 넘기는 화면 없는 실행기.
 *  - 홈 화면 바로가기 / mapto://go/회현역1번출구
 *  - https://sunrise3357.github.io/mapto/회현역1번출구 (앱에서 '지원되는 링크' 허용 시)
 *  - nmap://route/... (웹 mapto 페이지가 여는 주소를 이 앱으로 받도록 '항상' 선택 시)
 */
public class LaunchActivity extends Activity {

    static Intent forDest(android.content.Context c, String name) {
        return new Intent(Intent.ACTION_VIEW, Uri.parse("mapto://go/" + Launcher.enc(name)))
                .setClass(c, LaunchActivity.class);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri data = getIntent().getData();
        if (data == null) { finish(); return; }

        String scheme = data.getScheme() == null ? "" : data.getScheme();
        if (scheme.equals("nmap")) {
            // 웹 mapto 페이지가 연 경로 주소를 그대로 네이버지도에 넘기면서 자동 안내시작만 켠다.
            String dname = data.getQueryParameter("dname");
            Launcher.openRoute(this, data, dname == null ? "(웹 링크)" : dname);
            finish();
            return;
        }

        String name = nameFrom(data);
        if (name == null || name.isEmpty()) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }
        go(name);
    }

    /** mapto://go/이름, mapto://이름, https://.../mapto/이름, ?이름, ?dname=이름 */
    private static String nameFrom(Uri u) {
        for (String k : new String[]{"dname", "dest", "q"}) {
            try {
                String v = u.getQueryParameter(k);
                if (v != null && !v.trim().isEmpty()) return v.trim();
            } catch (Exception ignored) {}
        }
        List<String> segs = u.getPathSegments();
        if (!segs.isEmpty()) {
            String last = segs.get(segs.size() - 1);
            // 파일(mapto-helper.apk, index.html 등)은 목적지가 아니다.
            if (!last.equals("mapto") && !last.matches(".*\\.(apk|html?)$")) return last.trim();
        }
        if ("mapto".equals(u.getScheme()) && u.getHost() != null && !u.getHost().equals("go")) {
            return Uri.decode(u.getHost()).trim();
        }
        String q = u.getEncodedQuery();
        if (q != null && !q.contains("=")) return Uri.decode(q).trim();
        return null;
    }

    private void go(String name) {
        Store.Dest d = Store.find(this, name);
        if (d != null && d.hasCoord()) {
            Launcher.openRoute(this, Launcher.routeUri(d), name);
            finish();
            return;
        }
        Toast.makeText(this, name + " 위치 찾는 중…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            List<Launcher.Place> r = Launcher.search(name);
            runOnUiThread(() -> {
                if (!r.isEmpty()) {
                    Store.Dest nd = new Store.Dest(name, r.get(0).lat, r.get(0).lng);
                    Store.upsert(this, nd);
                    Launcher.openRoute(this, Launcher.routeUri(nd), name);
                } else {
                    Toast.makeText(this, "위치를 못 찾아 네이버지도 검색으로 엽니다.", Toast.LENGTH_LONG).show();
                    Launcher.openNmap(this, Launcher.searchUri(name));
                }
                finish();
            });
        }).start();
    }
}
