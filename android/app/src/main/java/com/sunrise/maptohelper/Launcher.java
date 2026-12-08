package com.sunrise.maptohelper;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 네이버지도 실행과 카카오 좌표 검색. */
final class Launcher {
    private Launcher() {}

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }

    static Uri routeUri(Store.Dest d) {
        return Uri.parse("nmap://route/public?dlat=" + d.lat + "&dlng=" + d.lng
                + "&dname=" + enc(d.name) + "&appname=" + Store.APPNAME);
    }

    /** 네이버지도에서 이 좌표에 핀을 꽂아 보여 준다. */
    static Uri placeUri(String lat, String lng, String name) {
        return Uri.parse("nmap://place?lat=" + lat + "&lng=" + lng + "&name=" + enc(name) + "&appname=" + Store.APPNAME);
    }

    static Uri searchUri(String q) {
        return Uri.parse("nmap://search?query=" + enc(q) + "&appname=" + Store.APPNAME);
    }

    /** 자동 안내시작 대기를 켜고 네이버지도로 보낸다. */
    static boolean openRoute(Context c, Uri nmapUri, String label) {
        return openRoute(c, nmapUri, label, Store.ARM_MS);
    }

    /** armMs: 안내시작 버튼을 기다리는 시간. 위치 자동 출발은 화면이 잠겨 있을 수 있어 길게 준다. */
    static boolean openRoute(Context c, Uri nmapUri, String label, long armMs) {
        if (Store.autoStart(c)) {
            Store.arm(c, armMs);
            NaviService.kick();
        }
        Store.log(c, "목적지 열기: " + label);
        return openNmap(c, nmapUri);
    }

    static boolean openNmap(Context c, Uri uri) {
        Intent i = new Intent(Intent.ACTION_VIEW, uri)
                .setPackage(Store.NMAP_PKG)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
            return true;
        } catch (ActivityNotFoundException e) {
            Store.disarm(c);
            Toast.makeText(c, "네이버지도 앱이 설치되어 있지 않습니다.", Toast.LENGTH_LONG).show();
            try {
                c.startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("market://details?id=" + Store.NMAP_PKG)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) {}
            return false;
        }
    }

    /** 검색 결과 한 건. */
    static final class Place {
        final String name, addr, lat, lng;
        String category = "";
        Place(String name, String addr, String lat, String lng) { this.name = name; this.addr = addr; this.lat = lat; this.lng = lng; }
    }

    /** 카카오 키워드 검색 (네트워크: 백그라운드 스레드에서 호출). 실패하면 빈 목록. */
    static List<Place> search(String query) {
        List<Place> out = new ArrayList<>();
        HttpURLConnection con = null;
        try {
            URL url = new URL("https://dapi.kakao.com/v2/local/search/keyword.json?size=10&query=" + enc(query));
            con = (HttpURLConnection) url.openConnection();
            con.setConnectTimeout(5000);
            con.setReadTimeout(5000);
            con.setRequestProperty("Authorization", "KakaoAK " + Store.KAKAO_KEY);
            if (con.getResponseCode() != 200) return out;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(con.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            JSONArray docs = new JSONObject(sb.toString()).optJSONArray("documents");
            if (docs == null) return out;
            for (int i = 0; i < docs.length(); i++) {
                JSONObject d = docs.getJSONObject(i);
                String addr = d.optString("road_address_name");
                if (addr.isEmpty()) addr = d.optString("address_name");
                Place pl = new Place(d.optString("place_name"), addr, d.optString("y"), d.optString("x"));
                String cat = d.optString("category_name");          // 예: "교통,수송 > 지하철,전철 > 수도권5호선"
                int gt = cat.lastIndexOf('>');
                pl.category = (gt >= 0 ? cat.substring(gt + 1) : cat).trim();
                out.add(pl);
            }
        } catch (Exception ignored) {
        } finally {
            if (con != null) con.disconnect();
        }
        return out;
    }
}
