package com.mpcoe.aquasense;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Lightweight live line chart: turbidity, pH, 5-NTU limit line and AI forecast. */
public class TrendChartView extends View {

    private final List<WaterAI.Reading> data = new ArrayList<>();
    private float forecastNtu = Float.NaN;

    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint turb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ph = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint limit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);

    public TrendChartView(Context c) { super(c); init(); }
    public TrendChartView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        float d = getResources().getDisplayMetrics().density;
        grid.setColor(Color.parseColor("#22355E"));
        grid.setStrokeWidth(1 * d);
        turb.setColor(Color.parseColor("#22D3EE"));
        turb.setStyle(Paint.Style.STROKE);
        turb.setStrokeWidth(2.5f * d);
        ph.setColor(Color.parseColor("#22C55E"));
        ph.setStyle(Paint.Style.STROKE);
        ph.setStrokeWidth(2f * d);
        limit.setColor(Color.parseColor("#EF4444"));
        limit.setStyle(Paint.Style.STROKE);
        limit.setStrokeWidth(1.2f * d);
        limit.setPathEffect(new DashPathEffect(new float[]{8 * d, 6 * d}, 0));
        fc.setColor(Color.parseColor("#FACC15"));
        fc.setStyle(Paint.Style.STROKE);
        fc.setStrokeWidth(2f * d);
        fc.setPathEffect(new DashPathEffect(new float[]{6 * d, 5 * d}, 0));
        txt.setColor(Color.parseColor("#9DB3D9"));
        txt.setTextSize(10 * d);
    }

    public void setData(List<WaterAI.Reading> history, float forecast) {
        data.clear();
        int from = Math.max(0, history.size() - 60);
        data.addAll(history.subList(from, history.size()));
        forecastNtu = forecast;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float d = getResources().getDisplayMetrics().density;
        float left = 30 * d, right = getWidth() - 30 * d, top = 8 * d, bottom = getHeight() - 16 * d;
        float plotRight = right - 24 * d;                 // space for the forecast segment

        for (int i = 0; i <= 4; i++) {
            float y = top + (bottom - top) * i / 4f;
            c.drawLine(left, y, right, y, grid);
        }
        if (data.size() < 2) {
            c.drawText("Waiting for readings…", left + 10 * d, (top + bottom) / 2f, txt);
            return;
        }

        float maxNtu = 10f;
        for (WaterAI.Reading r : data) maxNtu = Math.max(maxNtu, r.ntu * 1.15f);
        if (!Float.isNaN(forecastNtu)) maxNtu = Math.max(maxNtu, forecastNtu * 1.15f);

        // axis labels
        txt.setTextAlign(Paint.Align.RIGHT);
        c.drawText(String.format("%.0f", maxNtu), left - 4 * d, top + 10 * d, txt);
        c.drawText("0", left - 4 * d, bottom, txt);
        txt.setTextAlign(Paint.Align.LEFT);
        c.drawText("14", right + 4 * d, top + 10 * d, txt);
        c.drawText("pH", right + 4 * d, bottom, txt);

        // 5 NTU permissible limit
        float yLim = yFor(5f, maxNtu, top, bottom);
        c.drawLine(left, yLim, right, yLim, limit);
        c.drawText("5 NTU", left + 4 * d, yLim - 3 * d, txt);

        int n = data.size();
        Path pt = new Path(), pf = new Path(), pp = new Path();
        float lastX = 0, lastY = 0;
        for (int i = 0; i < n; i++) {
            float x = left + (plotRight - left) * i / (float) (n - 1);
            float yt = yFor(data.get(i).ntu, maxNtu, top, bottom);
            float yp = top + (bottom - top) * (1f - clamp(data.get(i).ph / 14f));
            if (i == 0) { pt.moveTo(x, yt); pf.moveTo(x, bottom); pf.lineTo(x, yt); pp.moveTo(x, yp); }
            else { pt.lineTo(x, yt); pf.lineTo(x, yt); pp.lineTo(x, yp); }
            lastX = x; lastY = yt;
        }
        pf.lineTo(lastX, bottom);
        pf.close();
        fill.setShader(new LinearGradient(0, top, 0, bottom,
                Color.argb(110, 34, 211, 238), Color.argb(0, 34, 211, 238), Shader.TileMode.CLAMP));
        c.drawPath(pf, fill);
        c.drawPath(pt, turb);
        c.drawPath(pp, ph);

        if (!Float.isNaN(forecastNtu)) {
            float yF = yFor(forecastNtu, maxNtu, top, bottom);
            c.drawLine(lastX, lastY, right, yF, fc);
            c.drawCircle(right, yF, 3.5f * d, fc);
        }
    }

    private float yFor(float v, float max, float top, float bottom) {
        return top + (bottom - top) * (1f - clamp(v / max));
    }

    private static float clamp(float f) { return Math.max(0f, Math.min(1f, f)); }
}
