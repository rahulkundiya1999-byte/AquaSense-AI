"""
AquaSense AI – re-train the Coagulant Dose Advisor from jar-test data.

Model (per coagulant):  removal efficiency (%) = a + b * dose (mg/L)
fitted by least squares on jar_test_phase1.csv (Phase-I black book, Tables 5.4–5.6).

Add new jar-test rows to the CSV (source, coagulant, dose, T0, Tf), run:
    python train_dose_model.py
and copy the printed A[], B[], RMSE[] arrays into
app/src/main/java/com/mpcoe/aquasense/WaterAI.java, then push to GitHub –
the workflow rebuilds the APK automatically.
"""
import numpy as np
import pandas as pd

df = pd.read_csv("jar_test_phase1.csv")
df["eta"] = (df["T0"] - df["Tf"]) / df["T0"] * 100

order = ["Moringa", "Banana Peel", "Cactus", "PAC", "Ferric Chloride"]
A, B, R = [], [], []
for c in order:
    g = df[df.coagulant == c]
    b, a = np.polyfit(g.dose, g.eta, 1)
    rmse = np.sqrt(np.mean((a + b * g.dose - g.eta) ** 2))
    A.append(a); B.append(b); R.append(rmse)
    print(f"{c:16s} eta = {a:7.3f} + {b:7.4f}*dose   RMSE = {rmse:4.2f} %   n = {len(g)}")

fmt = lambda xs, d: ", ".join(f"{x:.{d}f}f" for x in xs)
print("\nstatic final float[] A = {" + fmt(A, 3) + "};")
print("static final float[] B = {" + fmt(B, 4) + "};")
print("static final float[] RMSE = {" + fmt(R, 2) + "};")
