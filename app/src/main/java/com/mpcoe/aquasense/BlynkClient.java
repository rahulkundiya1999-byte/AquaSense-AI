package com.mpcoe.aquasense;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Iterator;

/**
 * Reads the latest datastream values from Blynk IoT Cloud using the Device HTTPS API:
 *   GET https://{server}/external/api/get?token={token}&V0&V1&V2
 * V0 = Turbidity (NTU), V1 = pH, V2 = Status (0/1/2)  — same pins as the ESP32 sketch.
 * Must be called from a background thread.
 */
public final class BlynkClient {

    private BlynkClient() {}

    public static float[] fetch(String server, String token) throws Exception {
        String host = server.trim().replace("https://", "").replace("http://", "");
        if (host.endsWith("/")) host = host.substring(0, host.length() - 1);
        URL url = new URL("https://" + host + "/external/api/get?token=" + token.trim() + "&V0&V1&V2");

        HttpURLConnection con = (HttpURLConnection) url.openConnection();
        con.setConnectTimeout(8000);
        con.setReadTimeout(8000);
        int code = con.getResponseCode();
        BufferedReader br = new BufferedReader(new InputStreamReader(
                code < 400 ? con.getInputStream() : con.getErrorStream()));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        con.disconnect();
        if (code != 200) throw new Exception("Blynk HTTP " + code + ": " + sb);

        JSONObject o = new JSONObject(sb.toString());
        float ntu = Float.NaN, ph = Float.NaN, status = Float.NaN;
        Iterator<String> keys = o.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            float v = (float) o.optDouble(k, Double.NaN);
            switch (k.toUpperCase()) {
                case "V0": ntu = v; break;
                case "V1": ph = v; break;
                case "V2": status = v; break;
                default: break;
            }
        }
        if (Float.isNaN(ntu) || Float.isNaN(ph)) throw new Exception("No V0/V1 data yet – is the ESP32 online?");
        return new float[]{ntu, ph, status};
    }
}
