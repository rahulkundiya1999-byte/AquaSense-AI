package com.mpcoe.aquasense;

import java.util.List;
import java.util.Locale;

/**
 * On-device AI engine of AquaSense.
 *
 *  1. Rule-based classifier against IS 10500:2012  (Normal / Warning / Alert)
 *  2. Weighted Arithmetic Water Quality Index (WQI) for pH + turbidity
 *  3. Short-term forecast: least-squares linear regression on the recent window
 *  4. Anomaly detection: rolling z-score + stuck-sensor (flat-line) check
 *  5. Coagulant dose advisor: regression model fitted to OUR Phase-I jar tests
 *
 *  Everything runs offline on the phone; no cloud AI service or API key is needed.
 */
public final class WaterAI {

    private WaterAI() {}

    /** One sensor sample. t = epoch milliseconds. */
    public static final class Reading {
        public final long t; public final float ntu; public final float ph;
        public Reading(long t, float ntu, float ph) { this.t = t; this.ntu = ntu; this.ph = ph; }
    }

    // ---------------- 1. Classification (IS 10500:2012) ----------------
    public static final int NORMAL = 0, WARNING = 1, ALERT = 2;

    public static int turbidityStatus(float ntu) {
        if (ntu <= 5f) return NORMAL;          // acceptable 1, permissible 5 NTU
        if (ntu <= 10f) return WARNING;
        return ALERT;
    }

    public static int phStatus(float ph) {
        if (ph >= 6.5f && ph <= 8.5f) return NORMAL;   // IS 10500, no relaxation
        if (ph >= 6.0f && ph <= 9.0f) return WARNING;
        return ALERT;
    }

    /** Overall status = the more severe of the two (same rule as the ESP32). */
    public static int overall(float ntu, float ph) {
        return Math.max(turbidityStatus(ntu), phStatus(ph));
    }

    public static String statusName(int s) {
        return s == NORMAL ? "NORMAL" : s == WARNING ? "WARNING" : "ALERT";
    }

    // ---------------- 2. Water Quality Index ----------------
    /**
     * Weighted arithmetic WQI (Brown et al.): Wi = K/Si, qi = 100(Vi - Videal)/(Si - Videal).
     * pH: S = 8.5, ideal = 7.0 ; Turbidity: S = 5 NTU, ideal = 0.
     */
    public static float wqi(float ntu, float ph) {
        float sPh = 8.5f, sT = 5f;
        float k = 1f / (1f / sPh + 1f / sT);
        float wPh = k / sPh, wT = k / sT;
        float qPh = 100f * Math.abs(ph - 7f) / (sPh - 7f);
        float qT = 100f * Math.max(0f, ntu) / sT;
        return (wPh * qPh + wT * qT) / (wPh + wT);
    }

    public static String wqiClass(float w) {
        if (w <= 25) return "Excellent";
        if (w <= 50) return "Good";
        if (w <= 75) return "Poor";
        if (w <= 100) return "Very Poor";
        return "Unsuitable";
    }

    // ---------------- 3. Forecast (linear regression) ----------------
    public static final class Forecast {
        public float slopePerMin, predicted, r2; public int n; public float minutesTo5 = -1;
    }

    /** Fits NTU = a + b * t(min) on the last `window` points and predicts `aheadMin` ahead. */
    public static Forecast forecast(List<Reading> h, int window, float aheadMin) {
        int n = Math.min(window, h.size());
        if (n < 6) return null;
        List<Reading> w = h.subList(h.size() - n, h.size());
        long t0 = w.get(0).t;
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (Reading r : w) {
            double x = (r.t - t0) / 60000.0, y = r.ntu;
            sx += x; sy += y; sxx += x * x; sxy += x * y;
        }
        double den = n * sxx - sx * sx;
        if (Math.abs(den) < 1e-9) return null;
        double b = (n * sxy - sx * sy) / den, a = (sy - b * sx) / n;
        double mean = sy / n, ssTot = 0, ssRes = 0;
        for (Reading r : w) {
            double x = (r.t - t0) / 60000.0, y = r.ntu, f = a + b * x;
            ssTot += (y - mean) * (y - mean); ssRes += (y - f) * (y - f);
        }
        double xLast = (w.get(n - 1).t - t0) / 60000.0;
        Forecast f = new Forecast();
        f.n = n;
        f.slopePerMin = (float) b;
        f.predicted = (float) Math.max(0, a + b * (xLast + aheadMin));
        f.r2 = ssTot > 1e-9 ? (float) (1 - ssRes / ssTot) : 0f;
        float now = w.get(n - 1).ntu;
        if (b > 0.001 && now < 5f) f.minutesTo5 = (float) ((5f - now) / b);
        return f;
    }

    // ---------------- 4. Anomaly detection ----------------
    public static String anomaly(List<Reading> h) {
        int n = h.size();
        if (n < 12) return "Learning normal behaviour (" + n + "/12)";
        Reading last = h.get(n - 1);
        if (last.ph < 0 || last.ph > 14 || last.ntu < 0) return "⚠ Sensor fault: reading out of physical range";
        int m = Math.min(30, n - 1);
        double mean = 0, var = 0;
        for (int i = n - 1 - m; i < n - 1; i++) mean += h.get(i).ntu;
        mean /= m;
        for (int i = n - 1 - m; i < n - 1; i++) var += Math.pow(h.get(i).ntu - mean, 2);
        double sd = Math.sqrt(var / m);
        if (sd < 0.0005 && n > 25) return "⚠ Flat signal: sensor may be stuck or disconnected";
        double z = (last.ntu - mean) / Math.max(sd, 0.3);
        if (z > 3) return String.format(Locale.US, "⚠ Sudden turbidity spike (z = %.1f) – check inflow", z);
        if (z < -3) return String.format(Locale.US, "↓ Sudden clearing (z = %.1f) – treatment acting", z);
        return String.format(Locale.US, "✓ No anomaly (z = %.1f)", z);
    }

    // ---------------- 5. Coagulant dose advisor ----------------
    /**
     * Removal efficiency (%) = a + b * dose(mg/L), least-squares fit per coagulant on the
     * Phase-I jar tests (Pimper Dam, Modakaghar Lake, Narvan Lake; doses 10 & 15 mg/L, n = 6 each).
     * Re-fit with ai/train_dose_model.py when new jar-test data are added.
     */
    static final String[] COAG = {"Moringa", "Banana Peel", "Cactus", "PAC", "Ferric Chloride"};
    static final float[] A = {68.869f, 60.955f, 77.355f, 72.445f, 74.070f};
    static final float[] B = {0.9200f, 0.7463f, -0.3468f, 1.0521f, 0.9717f};
    static final float[] RMSE = {0.62f, 3.45f, 5.57f, 1.41f, 4.01f};
    static final float[] RS_PER_KG = {125f, 50f, 20f, 250f, 560f};   // Phase-I cost table (cactus assumed)

    public static float efficiency(int i, float dose) {
        return Math.max(0f, Math.min(99f, A[i] + B[i] * dose));
    }

    /** Returns a formatted table + recommendation for the current raw turbidity. */
    public static String doseAdvice(float ntuRaw, float target) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "Raw water now: %.1f NTU  → target ≤ %.0f NTU%n%n", ntuRaw, target));
        sb.append("Coagulant       Dose  η%   Final  Rs/1000L\n");
        int best = -1; float bestCost = Float.MAX_VALUE, bestDose = 0;
        for (int i = 0; i < COAG.length; i++) {
            float chosen = 15f;
            for (float d = 10f; d <= 15.01f; d += 1f) {               // stay inside tested range
                if (ntuRaw * (1 - efficiency(i, d) / 100f) <= target) { chosen = d; break; }
            }
            float eff = efficiency(i, chosen);
            float fin = ntuRaw * (1 - eff / 100f);
            float cost = chosen / 1000f * RS_PER_KG[i];                // g per 1000 L -> kg x Rs/kg
            sb.append(String.format(Locale.US, "%-15s %4.0f  %4.1f  %5.2f  %6.2f%s%n",
                    COAG[i], chosen, eff, fin, cost, fin <= target ? "" : " ✗"));
            if (fin <= target && cost < bestCost) { best = i; bestCost = cost; bestDose = chosen; }
        }
        sb.append('\n');
        if (ntuRaw <= 1f) {
            sb.append("✓ Water already within 1 NTU – no coagulant needed.");
        } else if (best >= 0) {
            sb.append(String.format(Locale.US, "✦ AI pick: %s @ %.0f mg/L (cheapest option meeting target, ±%.1f%% model error)",
                    COAG[best], bestDose, RMSE[best]));
        } else {
            sb.append("✗ No single coagulant in the tested 10–15 mg/L range meets the target.\n  Use PAC/FeCl₃ at 15 mg/L followed by sand filtration, or run a new jar test.");
        }
        return sb.toString();
    }

    // ---------------- Natural-language summary ----------------
    public static String advice(float ntu, float ph, Forecast f) {
        StringBuilder s = new StringBuilder();
        int st = overall(ntu, ph);
        if (st == NORMAL) s.append("✓ Water is within IS 10500 limits. ");
        if (turbidityStatus(ntu) != NORMAL) s.append("• Turbidity is high – start coagulation–flocculation (see advisor). ");
        if (ph < 6.5f) s.append("• Water is acidic – check coagulant over-dosing (FeCl₃/PAC lower pH) or add lime. ");
        if (ph > 8.5f) s.append("• Water is alkaline – check source / reduce alkaline dosing. ");
        if (ntu > 1f && ntu <= 5f) s.append("• Above 1 NTU acceptable limit; filtration recommended for drinking. ");
        if (f != null && f.minutesTo5 > 0 && f.minutesTo5 < 60)
            s.append(String.format(Locale.US, "• AI predicts 5 NTU will be crossed in ~%.0f min. ", f.minutesTo5));
        s.append("\nNote: pH and turbidity alone cannot prove water is safe to drink (no microbial test).");
        return s.toString();
    }
}
