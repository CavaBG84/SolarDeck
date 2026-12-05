package com.huaweitv.solar.datasource;

import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Local LAN HTTP/HTTPS JSON data source for Enphase IQ Gateway / Envoy-S
 * (`/production.json?details=1` and optional `/ivp/ensemble/power` for IQ Battery).
 * Pure Java, Android 4.4.4 KitKat (API 19+) compatible.
 */
public class EnphaseDataSource implements InverterDataSource {

    private static final int TIMEOUT_MS = 4500;

    private final String ipAddress;
    private final int port;
    private final String bearerToken;
    private volatile boolean connected = false;
    private volatile HttpURLConnection activeConnection = null;

    public EnphaseDataSource(String ipAddress, int port, String bearerToken) {
        this.ipAddress = ipAddress != null ? ipAddress.trim() : "";
        this.port = port;
        this.bearerToken = bearerToken != null ? bearerToken.trim() : "";
    }

    @Override
    public InverterBrand getBrand() {
        return InverterBrand.ENPHASE;
    }

    @Override
    public void connect() throws Exception {
        if (ipAddress.isEmpty()) {
            connected = false;
            throw new IOException("Indirizzo IP Enphase mancante");
        }
        connected = true;
    }

    @Override
    public SolarTelemetry fetchTelemetry() throws Exception {
        if (ipAddress.isEmpty()) {
            connected = false;
            throw new IOException("Indirizzo IP Enphase mancante");
        }

        String baseUrl = resolveBaseUrl(ipAddress, port, bearerToken);
        String productionUrl = baseUrl + "/production.json?details=1";

        String prodBody = fetchJson(ipAddress, productionUrl);
        ParsedProduction parsed = parseProductionJson(prodBody);

        Double storageW = parsed.storageW;
        Double socPct = parsed.socPct;
        if (storageW == null && socPct == null) {
            try {
                String ensembleUrl = baseUrl + "/ivp/ensemble/power";
                String ensembleBody = fetchJson(ipAddress, ensembleUrl);
                double[] ensemble = parseEnsemblePowerJson(ensembleBody);
                if (!Double.isNaN(ensemble[0])) storageW = ensemble[0];
                if (!Double.isNaN(ensemble[1])) socPct = ensemble[1];
            } catch (InterruptedException ie) {
                throw ie;
            } catch (Exception ignored) {
            }
        }

        connected = true;
        return mapValues(
            parsed.pvW,
            parsed.netConsumptionW,
            parsed.totalConsumptionW,
            storageW,
            parsed.whToday,
            socPct,
            parsed.pvW
        );
    }

    private String fetchJson(String targetHost, String endpoint) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(TIMEOUT_MS);
        conn.setReadTimeout(TIMEOUT_MS);
        conn.setUseCaches(false);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Connection", "close");
        if (!bearerToken.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        if (conn instanceof HttpsURLConnection) {
            configureLocalGatewayTls((HttpsURLConnection) conn, targetHost);
        }
        activeConnection = conn;

        try {
            int statusCode = conn.getResponseCode();
            if (statusCode < 200 || statusCode >= 300) {
                connected = false;
                throw new IOException("HTTP " + statusCode + " da IQ Gateway Enphase (" + endpoint + ")");
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            try {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
                return sb.toString();
            } finally {
                try {
                    reader.close();
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {
            connected = false;
            throw e;
        } finally {
            if (activeConnection == conn) {
                activeConnection = null;
            }
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void disconnect() {
        connected = false;
        HttpURLConnection conn = activeConnection;
        activeConnection = null;
        if (conn != null) {
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public boolean isConnected() {
        return connected;
    }

    private static final class ParsedProduction {
        final Double pvW;
        final Double netConsumptionW;
        final Double totalConsumptionW;
        final Double storageW;
        final Double whToday;
        final Double socPct;

        ParsedProduction(
            Double pvW,
            Double netConsumptionW,
            Double totalConsumptionW,
            Double storageW,
            Double whToday,
            Double socPct
        ) {
            this.pvW = pvW;
            this.netConsumptionW = netConsumptionW;
            this.totalConsumptionW = totalConsumptionW;
            this.storageW = storageW;
            this.whToday = whToday;
            this.socPct = socPct;
        }
    }

    private static ParsedProduction parseProductionJson(String json) throws IOException {
        JSONObject root;
        try {
            root = new JSONObject(json);
        } catch (Exception e) {
            throw new IOException("Risposta JSON Enphase non valida: " + e.getMessage(), e);
        }

        Double pvW = null;
        Double whToday = null;
        Double inverterFallbackPv = null;
        Double inverterFallbackWhToday = null;

        JSONArray prodArray = root.optJSONArray("production");
        if (prodArray != null) {
            for (int i = 0; i < prodArray.length(); i++) {
                JSONObject item = prodArray.optJSONObject(i);
                if (item == null) continue;
                String type = item.optString("type", "");
                String measurementType = item.optString("measurementType", "");
                int activeCount = item.optInt("activeCount", 0);
                Double wNow = optNullableDouble(item, "wNow");
                Double itemWhToday = optNullableDouble(item, "whToday");

                if (("eim".equals(type) || "production".equals(measurementType)) && activeCount > 0) {
                    if (wNow != null) pvW = wNow;
                    if (itemWhToday != null) whToday = itemWhToday;
                } else if ("inverters".equals(type)) {
                    if (inverterFallbackPv == null && wNow != null) inverterFallbackPv = wNow;
                    if (inverterFallbackWhToday == null && itemWhToday != null) inverterFallbackWhToday = itemWhToday;
                }
            }
        }
        if (pvW == null) pvW = inverterFallbackPv;
        if (whToday == null) whToday = inverterFallbackWhToday;

        Double netConsumptionW = null;
        Double totalConsumptionW = null;
        JSONArray consArray = root.optJSONArray("consumption");
        if (consArray != null) {
            for (int i = 0; i < consArray.length(); i++) {
                JSONObject item = consArray.optJSONObject(i);
                if (item == null) continue;
                int activeCount = item.optInt("activeCount", 1);
                if (activeCount <= 0) continue;
                String measurementType = item.optString("measurementType", "");
                Double wNow = optNullableDouble(item, "wNow");
                if (wNow == null) continue;
                if ("net-consumption".equals(measurementType)) {
                    netConsumptionW = wNow;
                } else if ("total-consumption".equals(measurementType)) {
                    totalConsumptionW = wNow;
                }
            }
        }

        Double storageW = null;
        Double socPct = null;
        JSONArray storageArray = root.optJSONArray("storage");
        if (storageArray != null) {
            for (int i = 0; i < storageArray.length(); i++) {
                JSONObject item = storageArray.optJSONObject(i);
                if (item == null) continue;
                int activeCount = item.optInt("activeCount", 0);
                Double itemSoc = optNullableDouble(item, "percentFull");
                Double itemW = optNullableDouble(item, "wNow");
                if (activeCount > 0 || itemSoc != null) {
                    if (itemW != null) storageW = itemW;
                    if (itemSoc != null) socPct = itemSoc;
                    break;
                }
            }
        }

        return new ParsedProduction(pvW, netConsumptionW, totalConsumptionW, storageW, whToday, socPct);
    }

    private static double[] parseEnsemblePowerJson(String json) {
        Object tokener;
        try {
            tokener = new JSONTokener(json).nextValue();
        } catch (Exception e) {
            return new double[]{Double.NaN, Double.NaN};
        }

        if (tokener instanceof JSONObject) {
            JSONObject obj = (JSONObject) tokener;
            JSONArray devices = obj.optJSONArray("devices");
            if (devices != null && devices.length() > 0) {
                return aggregateEnsembleDevices(devices);
            }
            Double aggMw = optNullableDouble(obj, "agg_p_mw");
            Double w = aggMw != null ? (aggMw / 1000.0) : optNullableDouble(obj, "wNow");
            Double soc = optNullableDouble(obj, "enc_agg_soc");
            if (soc == null) soc = optNullableDouble(obj, "percentFull");
            return new double[]{
                w != null ? w : Double.NaN,
                soc != null ? soc : Double.NaN
            };
        } else if (tokener instanceof JSONArray) {
            return aggregateEnsembleDevices((JSONArray) tokener);
        }
        return new double[]{Double.NaN, Double.NaN};
    }

    private static double[] aggregateEnsembleDevices(JSONArray array) {
        double totalW = 0.0;
        boolean hasPower = false;
        double socSum = 0.0;
        int socCount = 0;

        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj == null) continue;
            Double aggMw = optNullableDouble(obj, "agg_p_mw");
            Double w = aggMw != null ? (aggMw / 1000.0) : optNullableDouble(obj, "wNow");
            if (w != null) {
                totalW += w;
                hasPower = true;
            }
            Double soc = optNullableDouble(obj, "percentFull");
            if (soc == null) soc = optNullableDouble(obj, "soc");
            if (soc != null) {
                socSum += soc;
                socCount++;
            }
        }

        return new double[]{
            hasPower ? totalW : Double.NaN,
            socCount > 0 ? (socSum / socCount) : Double.NaN
        };
    }

    public static String resolveBaseUrl(String host, int port, String bearerToken) {
        String trimmedHost = host != null ? host.trim() : "";
        String trimmedToken = bearerToken != null ? bearerToken.trim() : "";
        int effectivePort = (port > 0 && port <= 65535) ? port : InverterBrand.ENPHASE.defaultPort;
        boolean useHttps = (effectivePort == 443) || !trimmedToken.isEmpty();
        int targetPort = (useHttps && effectivePort == 80) ? 443 : effectivePort;
        String scheme = useHttps ? "https" : "http";
        String hostPort = (targetPort == 80 || targetPort == 443)
            ? trimmedHost
            : (trimmedHost + ":" + targetPort);
        return scheme + "://" + hostPort;
    }

    private static void configureLocalGatewayTls(HttpsURLConnection conn, final String targetHost) throws Exception {
        TrustManager[] localTrustManager = new TrustManager[]{
            new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {}

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {}

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }
        };
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, localTrustManager, new SecureRandom());
        conn.setSSLSocketFactory(sslContext.getSocketFactory());
        conn.setHostnameVerifier(new HostnameVerifier() {
            @Override
            public boolean verify(String hostname, SSLSession session) {
                return hostname != null && hostname.equalsIgnoreCase(targetHost);
            }
        });
    }

    private static Double optNullableDouble(JSONObject obj, String key) {
        if (!obj.has(key) || obj.isNull(key)) return null;
        double v = obj.optDouble(key, Double.NaN);
        return Double.isNaN(v) ? null : v;
    }

    public static SolarTelemetry mapValues(
        Double pvW,
        Double netConsumptionW,
        Double totalConsumptionW,
        Double storageW,
        Double whToday,
        Double socPct,
        Double activePowerW
    ) {
        int pvPowerW = pvW != null ? Math.max(0, (int) Math.round(pvW)) : 0;
        int resolvedActivePowerW = activePowerW != null
            ? (int) Math.round(activePowerW)
            : pvPowerW;
        boolean hasMeter = (netConsumptionW != null);
        int gridPowerW = netConsumptionW != null ? (int) Math.round(-netConsumptionW) : 0;
        int batteryPowerW = storageW != null ? (int) Math.round(-storageW) : 0;
        double batterySoc = socPct != null ? Math.max(0.0, Math.min(100.0, socPct)) : 0.0;
        boolean hasBattery = (socPct != null) || (storageW != null && storageW != 0.0);
        double dailyYieldKWh = whToday != null ? Math.max(0.0, whToday / 1000.0) : 0.0;
        int loadPowerW = totalConsumptionW != null
            ? Math.max(0, (int) Math.round(totalConsumptionW))
            : Math.max(0, resolvedActivePowerW - gridPowerW);

        return new SolarTelemetry(
            pvPowerW,
            resolvedActivePowerW,
            loadPowerW,
            dailyYieldKWh,
            gridPowerW,
            batterySoc,
            batteryPowerW,
            System.currentTimeMillis(),
            true,
            hasBattery,
            hasMeter,
            null
        );
    }
}
