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

/** 다른 앱 위에 떠 있는 남은 역 수 원. 탭 = 네이버지도, 끌기 = 이동, 아래 ✕로 끌기 = 이번 안내 동안 숨김. */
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

    void show(int left, int color) {
        h.removeCallbacksAndMessages(null);
        if (userHidden) return;
        attach();
        dot.set(left, color, false);
    }

    /** 하차: ✓을 보여 주고 3초 뒤 사라짐 */
    void done(int color) {
        if (userHidden || dot == null) return;
        dot.set(0, color, true);
        h.postDelayed(this::hide, 3000);
    }

    /** 숫자가 잠깐 없는 구간(도보·환승): 숨기되 ✕ 상태는 유지 */
    void pause() { hide(); }

    /** 안내가 끝남: 숨기고 ✕ 상태도 풀기 */
    void end() {
        userHidden = false;
        hide();
    }

    void hide() {
        h.removeCallbacksAndMessages(null);
        removeTrash();
        if (dot != null) {
            try { wm.removeView(dot); } catch (Exception ignored) {}
            dot = null;
        }
    }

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

    private void attach() {
        if (dot != null) return;
        int size = px(Dot.BOX);
        int[] s = screen();
        lp = params(size, size, true);
        lp.x = Store.bubbleSide(c) == 0 ? px(4) : s[0] - size - px(4);
        lp.y = Math.round(Store.bubbleY(c) * s[1]);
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
        float cx = lp.x + px(Dot.BOX) / 2f, cy = lp.y + px(Dot.BOX) / 2f;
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
        int size = px(Dot.BOX);
        int side = lp.x + size / 2 < s[0] / 2 ? 0 : 1;
        int to = side == 0 ? px(4) : s[0] - size - px(4);
        lp.y = Math.max(px(24), Math.min(lp.y, s[1] - size - px(48)));
        Store.setBubblePos(c, side, lp.y / (float) s[1]);
        ValueAnimator a = ValueAnimator.ofInt(lp.x, to).setDuration(180);
        a.addUpdateListener(an -> {
            if (dot == null) return;
            lp.x = (int) an.getAnimatedValue();
            try { wm.updateViewLayout(dot, lp); } catch (Exception ignored) {}
        });
        a.start();
    }

    // ------------------------------------------------------------------ 그리기
    /** 남은 역 수 원. 1개면 흰 속 + 호선 색 테두리, 하차면 ✓. */
    private final class Dot extends View {
        static final int BOX = 64, R = 28; // 창 64dp, 원 56dp (그림자 자리)
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), inner = new Paint(Paint.ANTI_ALIAS_FLAG),
                num = new Paint(Paint.ANTI_ALIAS_FLAG), check = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tick = new Path();
        private int left, color;
        private boolean finished;
        private float downX, downY;
        private int startX, startY;
        private boolean dragging;
        private final int slop;

        Dot(Context ctx) {
            super(ctx);
            setLayerType(LAYER_TYPE_SOFTWARE, null); // 그림자
            fill.setShadowLayer(px(3), 0, px(1.5f), 0x59000000);
            inner.setColor(Color.WHITE);
            num.setTextAlign(Paint.Align.CENTER);
            num.setTextSize(px(26));
            num.setTypeface(Typeface.DEFAULT_BOLD);
            check.setStyle(Paint.Style.STROKE);
            check.setStrokeWidth(px(3.5f));
            check.setStrokeCap(Paint.Cap.ROUND);
            check.setStrokeJoin(Paint.Join.ROUND);
            slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
            setContentDescription("남은 역");
        }

        void set(int left, int color, boolean finished) {
            this.left = left;
            this.color = color;
            this.finished = finished;
            setContentDescription(finished ? "하차" : left + "개 역 남음");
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
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = px(R);
            int base = color == 0 ? DARK : (color | 0xFF000000);
            fill.setColor(base);
            cv.drawCircle(cx, cy, r, fill);
            int ink = light(base) ? 0xFF1E2024 : Color.WHITE;
            if (finished) {
                check.setColor(ink);
                tick.reset();
                tick.moveTo(cx - px(9), cy);
                tick.rLineTo(px(6), px(6));
                tick.rLineTo(px(12), px(-13));
                cv.drawPath(tick, check);
                return;
            }
            if (left == 1) { // 다음 역 하차: 흰 속
                cv.drawCircle(cx, cy, r - px(6), inner);
                ink = light(base) ? 0xFF1E2024 : base;
            }
            num.setColor(ink);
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
