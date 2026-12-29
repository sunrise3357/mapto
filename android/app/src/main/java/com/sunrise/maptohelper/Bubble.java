package com.sunrise.maptohelper;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;

/**
 * 다른 앱 위에 떠 있는 남은 역 수 원. 탭 = 네이버지도, 끌기 = 이동, 아래 ✕로 끌기 = 이번 안내 동안 숨김.
 * 크기는 설정에서 28/36/44/56dp. 손으로 잡는 창은 최소 48dp.
 */
final class Bubble {
    private static final int DARK = 0xFF2B2D31;

    private final Context c;
    private final WindowManager wm;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final float dp;
    private Dot dot;
    private WindowManager.LayoutParams lp;
    private Trash trash;
    private boolean userHidden; // ✕로 치운 안내: 알림이 끝날 때까지 다시 안 띄움

    Bubble(Context c) {
        this.c = c;
        wm = c.getSystemService(WindowManager.class);
        dp = c.getResources().getDisplayMetrics().density;
    }

    private int px(float v) { return Math.round(v * dp); }

    static final int NUM = 0, DONE = 1, WALK = 2;

    void show(int left, int color) {
        h.removeCallbacksAndMessages(null);
        if (userHidden) return;
        attach();
        if (dot != null) dot.set(left, color, NUM);
    }

    /** 하차: ✓을 3초 보여 주고, 안내가 계속되면 도보 표시 */
    void done(int color) {
        h.removeCallbacksAndMessages(null);
        if (userHidden) return;
        attach();
        if (dot != null) dot.set(0, color, DONE);
        h.postDelayed(this::walk, 3000);
    }

    /** 숫자가 없는 구간(도보·환승): 걷는 사람 표시. 안내가 끝날 때까지 계속 */
    void walk() {
        h.removeCallbacksAndMessages(null);
        if (userHidden) return;
        attach();
        if (dot != null) dot.set(0, 0, WALK);
    }

    /** 설정에서 크기를 바꾸면 다시 붙인다 */
    void resize() {
        if (dot == null) return;
        int l = dot.left, c0 = dot.color, st = dot.state;
        removeDot();
        attach();
        if (dot != null) dot.set(l, c0, st);
    }

    /** 안내가 끝남: 숨기고 ✕ 상태도 풀기 */
    void end() {
        userHidden = false;
        hide();
    }

    void hide() {
        h.removeCallbacksAndMessages(null);
        removeTrash();
        removeDot();
    }

    private void removeDot() {
        if (dot != null) {
            try { wm.removeView(dot); } catch (Exception ignored) {}
            dot = null;
        }
    }

    /** 보이는 원 지름(dp)과 손으로 잡는 창 크기(dp) */
    private float dia() { return Store.BUBBLE_DP[Store.bubbleSize(c)]; }
    private int box() { return px(Math.max(48, dia() + 8)); }

    private int[] screen() {
        if (Build.VERSION.SDK_INT >= 30) {
            Rect b = wm.getCurrentWindowMetrics().getBounds();
            return new int[]{b.width(), b.height()};
        }
        DisplayMetrics m = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        return new int[]{m.widthPixels, m.heightPixels};
    }

    private static WindowManager.LayoutParams params(int w, int hgt, boolean touchable) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, hgt,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | (touchable ? 0 : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        return p;
    }

    /** 상단 가운데 자리: 상태표시줄 바로 아래 */
    private int topY() {
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        int sb = id > 0 ? c.getResources().getDimensionPixelSize(id) : px(24);
        return sb + px(2);
    }

    private void attach() {
        if (dot != null) return;
        int size = box();
        int[] s = screen();
        lp = params(size, size, true);
        int side = Store.bubbleSide(c);
        lp.x = side == 0 ? px(4) : side == 2 ? (s[0] - size) / 2 : s[0] - size - px(4);
        lp.y = side == 2 ? topY() : Math.round(Store.bubbleY(c) * s[1]);
        dot = new Dot(c);
        try { wm.addView(dot, lp); } catch (Exception e) { dot = null; }
    }

    // ------------------------------------------------------------------ 끌기
    private void showTrash() {
        if (trash != null) return;
        trash = new Trash(c);
        int size = px(64);
        int[] s = screen();
        WindowManager.LayoutParams t = params(size, size, false);
        t.x = (s[0] - size) / 2;
        t.y = s[1] - size - px(72);
        try { wm.addView(trash, t); } catch (Exception e) { trash = null; }
    }

    private void removeTrash() {
        if (trash != null) {
            try { wm.removeView(trash); } catch (Exception ignored) {}
            trash = null;
        }
    }

    private boolean overTrash() {
        int[] s = screen();
        float cx = lp.x + box() / 2f, cy = lp.y + box() / 2f;
        float tx = s[0] / 2f, ty = s[1] - px(72) - px(32);
        return Math.hypot(cx - tx, cy - ty) < px(64);
    }

    private void openNmap() {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(Store.NMAP_PKG);
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { c.startActivity(i); } catch (Exception ignored) {}
    }

    private void release() {
        removeTrash();
        if (dot == null) return;
        if (overTrash()) {
            userHidden = true;
            hide();
            return;
        }
        int[] s = screen();
        int size = box();
        float cx = lp.x + size / 2f, cy = lp.y + size / 2f;
        // 화면 위쪽 1/4 안의 가운데 근처에서 놓으면 상단 가운데, 아니면 가까운 가장자리
        int side = (cy < s[1] * 0.25f && Math.abs(cx - s[0] / 2f) < s[0] * 0.2f) ? 2 : cx < s[0] / 2f ? 0 : 1;
        int toX = side == 0 ? px(4) : side == 2 ? (s[0] - size) / 2 : s[0] - size - px(4);
        int toY = side == 2 ? topY() : Math.max(px(24), Math.min(lp.y, s[1] - size - px(48)));
        Store.setBubblePos(c, side, toY / (float) s[1]);
        int fromX = lp.x, fromY = lp.y;
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f).setDuration(180);
        a.addUpdateListener(an -> {
            if (dot == null) return;
            float t = (float) an.getAnimatedValue();
            lp.x = Math.round(fromX + (toX - fromX) * t);
            lp.y = Math.round(fromY + (toY - fromY) * t);
            try { wm.updateViewLayout(dot, lp); } catch (Exception ignored) {}
        });
        a.start();
    }

    // ------------------------------------------------------------------ 그리기
    /** 남은 역 수 원. 1개면 흰 속 + 호선 색 테두리, 하차면 ✓, 숫자 없는 구간은 걷는 사람. */
    private final class Dot extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), inner = new Paint(Paint.ANTI_ALIAS_FLAG),
                num = new Paint(Paint.ANTI_ALIAS_FLAG), check = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tick = new Path();
        private final android.graphics.drawable.Drawable walker;
        int left, color, state;
        private float downX, downY;
        private int startX, startY;
        private boolean dragging;
        private final int slop;

        Dot(Context ctx) {
            super(ctx);
            setLayerType(LAYER_TYPE_SOFTWARE, null); // 그림자
            inner.setColor(Color.WHITE);
            num.setTextAlign(Paint.Align.CENTER);
            num.setTypeface(Typeface.DEFAULT_BOLD);
            check.setStyle(Paint.Style.STROKE);
            check.setStrokeCap(Paint.Cap.ROUND);
            check.setStrokeJoin(Paint.Join.ROUND);
            walker = ctx.getDrawable(R.drawable.ic_walk).mutate();
            slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
            setContentDescription("남은 역");
        }

        void set(int left, int color, int state) {
            this.left = left;
            this.color = color;
            this.state = state;
            setContentDescription(state == DONE ? "하차" : state == WALK ? "도보 구간" : left + "개 역 남음");
            invalidate();
        }

        /** 밝은 색(9호선·경의중앙 등) 위에는 검정 글자 */
        private boolean light(int c) {
            double r = Color.red(c) / 255.0, g = Color.green(c) / 255.0, b = Color.blue(c) / 255.0;
            return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b) > 0.36;
        }

        private double lin(double v) { return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); }

        @Override
        protected void onDraw(Canvas cv) {
            float d = dia(), k = d / 56f; // 56dp 기준으로 그린 것을 크기에 맞춰 줄임
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = px(d / 2f);
            int base = state == WALK || color == 0 ? DARK : (color | 0xFF000000);
            fill.setColor(base);
            fill.setShadowLayer(px(3 * k + 1), 0, px(1.5f * k), 0x59000000);
            cv.drawCircle(cx, cy, r, fill);
            int ink = light(base) ? 0xFF1E2024 : Color.WHITE;
            if (state == WALK) {
                int a = Math.round(r * 1.15f);
                walker.setTint(ink);
                walker.setBounds(Math.round(cx - a / 2f), Math.round(cy - a / 2f), Math.round(cx + a / 2f), Math.round(cy + a / 2f));
                walker.draw(cv);
                return;
            }
            if (state == DONE) {
                check.setColor(ink);
                check.setStrokeWidth(px(Math.max(2f, 3.5f * k)));
                tick.reset();
                tick.moveTo(cx - px(9 * k), cy);
                tick.rLineTo(px(6 * k), px(6 * k));
                tick.rLineTo(px(12 * k), px(-13 * k));
                cv.drawPath(tick, check);
                return;
            }
            if (left == 1) { // 다음 역 하차: 흰 속
                cv.drawCircle(cx, cy, r - px(Math.max(3f, 6 * k)), inner);
                ink = light(base) ? 0xFF1E2024 : base;
            }
            num.setColor(ink);
            num.setTextSize(px(26 * k));
            String t = left > 99 ? "99" : String.valueOf(left);
            Paint.FontMetrics fm = num.getFontMetrics();
            cv.drawText(t, cx, cy - (fm.ascent + fm.descent) / 2f, num);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = lp.x;
                    startY = lp.y;
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!dragging && Math.hypot(dx, dy) > slop) { dragging = true; showTrash(); }
                    if (dragging) {
                        lp.x = startX + Math.round(dx);
                        lp.y = startY + Math.round(dy);
                        try { wm.updateViewLayout(this, lp); } catch (Exception ignored) {}
                        if (trash != null) trash.hot(overTrash());
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragging) release();
                    else { performClick(); openNmap(); }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) release();
                    return true;
            }
            return super.onTouchEvent(e);
        }

        @Override
        public boolean performClick() { return super.performClick(); }
    }

    /** 끌 때 화면 아래에 나오는 ✕ 자리 */
    private final class Trash extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), x = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean hot;

        Trash(Context ctx) {
            super(ctx);
            x.setColor(Color.WHITE);
            x.setStyle(Paint.Style.STROKE);
            x.setStrokeWidth(px(3));
            x.setStrokeCap(Paint.Cap.ROUND);
        }

        void hot(boolean on) {
            if (on != hot) { hot = on; invalidate(); }
        }

        @Override
        protected void onDraw(Canvas cv) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            bg.setColor(hot ? 0xFFF0443C : 0xCC2B2D31);
            cv.drawCircle(cx, cy, px(hot ? 32 : 26), bg);
            float a = px(8);
            cv.drawLine(cx - a, cy - a, cx + a, cy + a, x);
            cv.drawLine(cx - a, cy + a, cx + a, cy - a, x);
        }
    }
}
