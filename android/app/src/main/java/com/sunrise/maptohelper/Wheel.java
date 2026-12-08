package com.sunrise.maptohelper;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Scroller;

/**
 * 위아래로 쓸어 고르는 휠. 가운데 줄은 크고 진하게, 멀어질수록 작고 흐리게.
 * 관성으로 돌다가 칸에 맞춰 멈추고, 끝에서 처음으로 이어진다.
 */
public class Wheel extends View {

    public interface OnChange { void changed(int index); }

    private String[] items = {"00"};
    private float pos;              // 연속 위치 (칸 단위)
    private int lastIndex = -1;
    private OnChange listener;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Scroller scroller;
    private VelocityTracker vt;
    private final int touchSlop, minFling, maxFling;
    private float downY, lastY;
    private boolean dragging;

    private final float itemH, bigSize, smallSize;
    private int colorOn, colorOff;

    private static final int VISIBLE = 5;          // 보이는 줄 수
    private static final int BIG = 1_000_000;      // 끝없이 도는 스크롤 범위

    public Wheel(Context c) { this(c, null); }

    public Wheel(Context c, AttributeSet a) {
        super(c, a);
        scroller = new Scroller(c);
        ViewConfiguration vc = ViewConfiguration.get(c);
        touchSlop = vc.getScaledTouchSlop();
        minFling = vc.getScaledMinimumFlingVelocity();
        maxFling = vc.getScaledMaximumFlingVelocity();
        bigSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 34, getResources().getDisplayMetrics());
        smallSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 24, getResources().getDisplayMetrics());
        itemH = bigSize * 1.45f;
        paint.setTextAlign(Paint.Align.CENTER);
        colorOn = c.getColor(R.color.n_text);
        colorOff = c.getColor(R.color.n_text3);
        setFocusable(true);
    }

    public void setItems(String[] items) { this.items = items; invalidate(); }
    public void setOnChange(OnChange l) { listener = l; }

    public void setIndex(int i) {
        scroller.forceFinished(true);
        pos = i;
        lastIndex = index();
        invalidate();
    }

    public int index() {
        int n = items.length;
        return ((Math.round(pos) % n) + n) % n;
    }

    @Override
    protected void onMeasure(int w, int h) {
        paint.setTextSize(bigSize);
        int width = (int) (paint.measureText("00") + bigSize * 1.4f);
        setMeasuredDimension(resolveSize(width, w), resolveSize((int) (itemH * VISIBLE * 0.82f), h));
    }

    @Override
    protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        int n = items.length;
        int base = (int) Math.floor(pos);
        for (int k = -3; k <= 4; k++) {
            int idx = base + k;
            float dist = idx - pos;              // 가운데에서 몇 칸
            float ad = Math.abs(dist);
            if (ad > 2.6f) continue;
            float t = Math.min(ad, 1f);
            paint.setTextSize(bigSize + (smallSize - bigSize) * t);
            paint.setColor(blend(colorOn, colorOff, t));
            paint.setAlpha((int) (255 * Math.max(0f, 1f - 0.38f * Math.max(0f, ad - 0.5f))));
            paint.setTypeface(ad < 0.5f ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            float y = cy + dist * itemH * (1f - 0.08f * Math.min(ad, 2f));
            Paint.FontMetrics fm = paint.getFontMetrics();
            c.drawText(items[((idx % n) + n) % n], cx, y - (fm.ascent + fm.descent) / 2f, paint);
        }
    }

    private static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
        int br = (b >> 16) & 0xff, bg = (b >> 8) & 0xff, bb = b & 0xff;
        return 0xff000000 | ((int) (ar + (br - ar) * t) << 16) | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                scroller.forceFinished(true);
                downY = lastY = e.getY();
                dragging = false;
                getParent().requestDisallowInterceptTouchEvent(true); // 화면 스크롤과 싸우지 않게
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && Math.abs(e.getY() - downY) > touchSlop) dragging = true;
                if (dragging) {
                    pos -= (e.getY() - lastY) / itemH;
                    lastY = e.getY();
                    changed();
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) {
                    // 위아래 줄을 톡 누르면 그 줄로
                    int step = Math.round((e.getY() - getHeight() / 2f) / itemH);
                    if (step != 0) animateTo(Math.round(pos) + step);
                    performClick();
                } else {
                    vt.computeCurrentVelocity(1000, maxFling);
                    float vy = vt.getYVelocity();
                    if (Math.abs(vy) > minFling) {
                        int startY = (int) (pos * itemH);
                        scroller.fling(0, startY, 0, (int) -vy, 0, 0, -BIG, BIG);
                        scroller.setFinalY((int) (Math.round(scroller.getFinalY() / itemH) * itemH)); // 칸에서 멈추게
                        postInvalidateOnAnimation();
                    } else {
                        animateTo(Math.round(pos));
                    }
                }
                // fall through
            case MotionEvent.ACTION_CANCEL:
                if (vt != null) { vt.recycle(); vt = null; }
                getParent().requestDisallowInterceptTouchEvent(false);
                if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) animateTo(Math.round(pos));
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() { return super.performClick(); }

    private void animateTo(int target) {
        int from = (int) (pos * itemH);
        int to = (int) (target * itemH);
        scroller.startScroll(0, from, 0, to - from, 220);
        postInvalidateOnAnimation();
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            pos = scroller.getCurrY() / itemH;
            changed();
            if (scroller.isFinished()) pos = Math.round(pos); // 칸에 딱 맞춤
            postInvalidateOnAnimation();
        }
    }

    private void changed() {
        int i = index();
        if (i != lastIndex) {
            lastIndex = i;
            if (listener != null) listener.changed(i);
        }
    }
}
