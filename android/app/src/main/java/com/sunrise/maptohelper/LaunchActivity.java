package com.sunrise.maptohelper;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.util.List;

/**
 * 목적지를 받아 네이버지도로 넘기는 화면 없는 실행기.
 *  - 홈 화면 바로가기와 앱 안의 '출발' 버튼이 쓰는 내부 주소: mapto://go/회현역1번출구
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

        String name = nameFrom(data);
        if (name == null || name.isEmpty()) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }
        go(name);
    }

    /** mapto://go/이름 */
    private static String nameFrom(Uri u) {
        if (!"mapto".equals(u.getScheme())) return null;
        List<String> segs = u.getPathSegments();
        if (!segs.isEmpty()) return segs.get(segs.size() - 1).trim();
        if (u.getHost() != null && !u.getHost().equals("go")) return Uri.decode(u.getHost()).trim();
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
