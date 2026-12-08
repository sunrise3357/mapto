package com.sunrise.maptohelper;

import android.content.Context;
import android.content.res.Configuration;

import androidx.appcompat.app.AppCompatActivity;

/** 모든 화면 공통: 설정의 글자 크기를 폰 글꼴 크기에 곱해서 적용한다. */
public abstract class BaseActivity extends AppCompatActivity {
    private int appliedLevel = -1;

    @Override
    protected void attachBaseContext(Context base) {
        int level = Store.fontLevel(base);
        appliedLevel = level;
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.fontScale = cfg.fontScale * Store.FONT_SCALES[level];
        super.attachBaseContext(base.createConfigurationContext(cfg));
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 설정에서 글자 크기를 바꾸고 돌아오면 다시 그린다
        if (appliedLevel != -1 && appliedLevel != Store.fontLevel(this)) recreate();
    }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
