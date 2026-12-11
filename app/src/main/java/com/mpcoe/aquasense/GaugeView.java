package com.mpcoe.aquasense;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/** Animated 240-degree arc gauge drawn with the Android Canvas (no libraries). */
public class GaugeView extends View {

    private static final float START = 150f, SWEEP = 240f;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    private float min = 0f, max = 100f, shown = 0f;
    private String label = "", unit = "", valueText = "—";
    private int color = Color.parseColor("#22D3EE");
    private ValueAnimator anim;

    public GaugeView(Context c) { super(c); init(); }
    public GaugeView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(Color.parseColor("#22355E"));
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeCap(Paint.Cap.ROUND);
        big.setColor(Color.WHITE);
        big.setTextAlign(Paint.Align.CENTER);
        big.setFakeBoldText(true);
        small.setColor(Color.parseColor("#9DB3D9"));
        small.setTextAlign(Paint.Align.CENTER);
    }

    public void setup(String label, String unit, float min, float max) {
        this.label = label; this.unit = unit; this.min = min; this.max = max;
        invalidate();
    }

    public void setColor(int c) { color = c; invalidate(); }

    /** Animates the needle smoothly to the new value. */
    public void setValue(float v, String text) {
        valueText = text;
        float target = Math.max(min, Math.min(max, v));
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(shown, target);
        anim.setDuration(700);
        anim.addUpdateListener(a -> { shown = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight();
        float size = Math.min(w, h);
        float stroke = size * 0.085f;
        float pad = stroke + 6;
        float cx = w / 2f, cy = h / 2f + size * 0.04f;
        float r = size / 2f - pad;
        box.set(cx - r, cy - r, cx + r, cy + r);

        track.setStrokeWidth(stroke);
        c.drawArc(box, START, SWEEP, false, track);

        float frac = (max > min) ? (shown - min) / (max - min) : 0f;
        glow.setStrokeWidth(stroke * 1.9f);
        glow.setColor(color);
        glow.setAlpha(45);
        arc.setStrokeWidth(stroke);
        arc.setColor(color);
        if (frac > 0.001f) {
            c.drawArc(box, START, SWEEP * frac, false, glow);
            c.drawArc(box, START, SWEEP * frac, false, arc);
        }

        big.setTextSize(size * 0.20f);
        c.drawText(valueText, cx, cy + size * 0.06f, big);
        small.setTextSize(size * 0.085f);
        c.drawText(unit, cx, cy + size * 0.17f, small);
        small.setTextSize(size * 0.09f);
        c.drawText(label, cx, cy + r + stroke * 0.3f, small);
    }
}
