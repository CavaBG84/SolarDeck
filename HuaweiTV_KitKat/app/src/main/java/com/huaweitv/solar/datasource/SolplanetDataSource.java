package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.SolplanetRegisters;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;
import com.huaweitv.solar.model.SolplanetProtocol;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * Data source for Solplanet (AISWEI) inverters supporting both:
 * 1) Modbus TCP (AISWEI native Input Registers FC 0x04 + SunSpec Holding Registers FC 0x03 fallback)
 * 2) Local Wi-Fi Dongle HTTP JSON API (/getdev.cgi + /getdevdata.cgi)
 *
 * Pure Java, zero external dependencies (Android 4.4.4 KitKat API 19+ compatible).
 */
public class SolplanetDataSource implements InverterDataSource {

    private static final int HTTP_TIMEOUT_MS = 3500;

    private enum Transport {
        MODBUS,
        HTTP
    }

    private final String ipAddress;
    private final int port;
    private final int unitId;
    private final SolplanetProtocol protocol;
    private final ModbusTcpClient modbusClient;

    private volatile boolean connected = false;
    private volatile Transport activeTransport = null;
    private volatile Integer resolvedHttpPort = null;
    private volatile String discoveredSn = null;
    private volatile HttpURLConnection activeConnection = null;

    public SolplanetDataSource(String ipAddress, int port, int unitId, SolplanetProtocol protocol) {
        this(ipAddress, port, unitId, protocol, new ModbusTcpClient());
    }

    public SolplanetDataSource(
        String ipAddress,
        int port,
        int unitId,
        SolplanetProtocol protocol,
        ModbusTcpClient modbusClient
    ) {
        this.ipAddress = ipAddress != null ? ipAddress.trim() : "";
        this.port = port;
        this.unitId = unitId;
        this.protocol = protocol != null ? protocol : SolplanetProtocol.AUTO;
        this.modbusClient = modbusClient;
    }

    @Override
    public InverterBrand getBrand() {
        return InverterBrand.SOLPLANET;
    }

    @Override
    public void connect() throws Exception {
        if (ipAddress.isEmpty()) {
            connected = false;
            throw new IOException("Indirizzo IP Solplanet mancante");
        }
        connected = true;
    }

    @Override
    public SolarTelemetry fetchTelemetry() throws Exception {
        if (ipAddress.isEmpty()) {
            connected = false;
            throw new IOException("Indirizzo IP Solplanet mancante");
        }

        List<Transport> candidates = resolveTransportOrder();
        Exception lastError = null;

        for (Transport transport : candidates) {
            try {
                SolarTelemetry telemetry = (transport == Transport.MODBUS)
                    ? fetchViaModbus(ipAddress)
                    : fetchViaHttp(ipAddress);
                activeTransport = transport;
                connected = true;
                return telemetry;
            } catch (InterruptedException ie) {
                throw ie;
            } catch (Exception e) {
                lastError = e;
                if (transport == Transport.MODBUS) {
                    modbusClient.close();
                }
            }
        }

        activeTransport = null;
        connected = false;
        if (lastError != null) {
            throw lastError;
        }
        throw new IOException("Impossibile comunicare con inverter Solplanet (" + ipAddress + ":" + port + ")");
    }

    private List<Transport> resolveTransportOrder() {
        List<Transport> order = new ArrayList<>(2);
        Transport cached = activeTransport;
        if (cached != null) {
            order.add(cached);
            return order;
        }
        if (protocol == SolplanetProtocol.MODBUS_TCP) {
            order.add(Transport.MODBUS);
        } else if (protocol == SolplanetProtocol.HTTP_API) {
            order.add(Transport.HTTP);
        } else {
            if (port == SolplanetRegisters.DEFAULT_HTTP_PORT || port == SolplanetRegisters.ALT_HTTP_PORT) {
                order.add(Transport.HTTP);
                order.add(Transport.MODBUS);
            } else {
                order.add(Transport.MODBUS);
                order.add(Transport.HTTP);
            }
        }
        return order;
    }

    private SolarTelemetry fetchViaModbus(String host) throws Exception {
        int modbusPort = (port > 0 && port <= 65535
            && port != SolplanetRegisters.DEFAULT_HTTP_PORT
            && port != SolplanetRegisters.ALT_HTTP_PORT)
            ? port
            : InverterBrand.SOLPLANET.defaultPort;

        modbusClient.ensureConnected(host, modbusPort, 200L);

        try {
            return fetchViaAisweiModbus();
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            return fetchViaSunSpecModbus();
        }
    }

    private SolarTelemetry fetchViaAisweiModbus() throws IOException, InterruptedException {
        byte[] yieldBytes = modbusClient.readInputRegisters(unitId, SolplanetRegisters.REG_AISWEI_DAILY_YIELD, 2);
        double dailyYieldKWh = Math.max(0.0, ModbusPacket.parseUInt32(yieldBytes, 0) / 10.0);
        Thread.sleep(100);

        byte[] pacBytes = modbusClient.readInputRegisters(unitId, SolplanetRegisters.REG_AISWEI_ACTIVE_POWER, 2);
        int activePowerW = ModbusPacket.parseInt32(pacBytes, 0);

        int gridPowerW = 0;
        boolean hasMeter = false;
        try {
            Thread.sleep(100);
            byte[] meterBytes = modbusClient.readInputRegisters(unitId, SolplanetRegisters.REG_AISWEI_METER_POWER, 2);
            gridPowerW = ModbusPacket.parseInt32(meterBytes, 0);
            hasMeter = true;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            gridPowerW = 0;
            hasMeter = false;
        }

        int batteryPowerW = 0;
        double batterySoc = 0.0;
        boolean hasBattery = false;
        try {
            Thread.sleep(100);
            byte[] batPowBytes = modbusClient.readInputRegisters(unitId, SolplanetRegisters.REG_AISWEI_BATTERY_POWER, 2);
            batteryPowerW = ModbusPacket.parseInt32(batPowBytes, 0);
            Thread.sleep(100);
            byte[] batSocBytes = modbusClient.readInputRegisters(unitId, SolplanetRegisters.REG_AISWEI_BATTERY_SOC, 1);
            batterySoc = Math.min(100.0, Math.max(0.0, (double) ModbusPacket.parseUInt16(batSocBytes, 0)));
            hasBattery = (batterySoc > 0.0 || batteryPowerW != 0);
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            batteryPowerW = 0;
            batterySoc = 0.0;
            hasBattery = false;
        }

        return mapModbusValues(
            Math.max(0, activePowerW),
            activePowerW,
            dailyYieldKWh,
            gridPowerW,
            batterySoc,
            batteryPowerW,
            hasBattery,
            hasMeter,
            System.currentTimeMillis()
        );
    }

    private SolarTelemetry fetchViaSunSpecModbus() throws IOException, InterruptedException {
        byte[] magicBytes = modbusClient.readHoldingRegisters(unitId, SolplanetRegisters.REG_SUNSPEC_MAGIC, 2);
        long magic = ModbusPacket.parseUInt32(magicBytes, 0);
        if (magic != SolplanetRegisters.SUNSPEC_MAGIC_VALUE) {
            throw new IOException("Mappa SunSpec Solplanet non trovata (magic=0x" + Long.toHexString(magic) + ")");
        }

        Thread.sleep(100);
        byte[] acBytes = modbusClient.readHoldingRegisters(unitId, SolplanetRegisters.REG_SUNSPEC_AC_POWER, 2);
        int rawAc = ModbusPacket.parseInt16(acBytes, 0);
        int sfAc = ModbusPacket.parseInt16(acBytes, 2);
        int activePowerW = (int) Math.round(applySunSpecScale(rawAc, sfAc));

        int pvPowerW = Math.max(0, activePowerW);
        try {
            Thread.sleep(100);
            byte[] dcBytes = modbusClient.readHoldingRegisters(unitId, SolplanetRegisters.REG_SUNSPEC_DC_POWER, 2);
            int rawDc = ModbusPacket.parseInt16(dcBytes, 0);
            int sfDc = ModbusPacket.parseInt16(dcBytes, 2);
            int scaledDc = (int) Math.round(applySunSpecScale(rawDc, sfDc));
            if (scaledDc >= 0) {
                pvPowerW = scaledDc;
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {}

        return mapModbusValues(
            pvPowerW,
            activePowerW,
            0.0,
            0,
            0.0,
            0,
            false,
            false,
            System.currentTimeMillis()
        );
    }

    private SolarTelemetry fetchViaHttp(String host) throws Exception {
        List<Integer> httpPorts = buildHttpPortCandidates();
        Exception lastErr = null;

        for (int httpPort : httpPorts) {
            try {
                String sn = discoveredSn;
                if (sn == null) {
                    sn = discoverSerialNumber(host, httpPort);
                    discoveredSn = sn;
                }
                String snQuery = (sn != null && !sn.trim().isEmpty()) ? ("&sn=" + sn) : "";
                String invJson = httpGet(host, httpPort, "/getdevdata.cgi?device=2" + snQuery);

                String meterJson = null;
                try {
                    meterJson = httpGet(host, httpPort, "/getdevdata.cgi?device=3" + snQuery);
                } catch (Exception ignored) {}

                String batteryJson = null;
                try {
                    batteryJson = httpGet(host, httpPort, "/getdevdata.cgi?device=4" + snQuery);
                } catch (Exception ignored) {}

                SolarTelemetry telemetry = parseHttpPayloads(invJson, meterJson, batteryJson, System.currentTimeMillis());
                resolvedHttpPort = httpPort;
                return telemetry;
            } catch (Exception e) {
                lastErr = e;
            }
        }

        if (lastErr != null) {
            throw lastErr;
        }
        throw new IOException("Errore HTTP API Solplanet su " + host);
    }

    private List<Integer> buildHttpPortCandidates() {
        List<Integer> list = new ArrayList<>(3);
        Integer cached = resolvedHttpPort;
        if (cached != null) {
            list.add(cached);
            return list;
        }
        if (port > 0 && port <= 65535 && port != InverterBrand.SOLPLANET.defaultPort) {
            list.add(port);
        }
        if (!list.contains(SolplanetRegisters.DEFAULT_HTTP_PORT)) {
            list.add(SolplanetRegisters.DEFAULT_HTTP_PORT);
        }
        if (!list.contains(SolplanetRegisters.ALT_HTTP_PORT)) {
            list.add(SolplanetRegisters.ALT_HTTP_PORT);
        }
        return list;
    }

    private String discoverSerialNumber(String host, int httpPort) {
        try {
            String devJson = httpGet(host, httpPort, "/getdev.cgi?device=2");
            JSONObject root = new JSONObject(devJson);
            JSONArray invArray = root.optJSONArray("inv");
            if (invArray == null || invArray.length() == 0) {
                return null;
            }
            JSONObject first = invArray.optJSONObject(0);
            if (first == null) return null;
            String isn = first.optString("isn", "");
            if (!isn.trim().isEmpty()) return isn.trim();
            String sn = first.optString("sn", "");
            return !sn.trim().isEmpty() ? sn.trim() : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String httpGet(String host, int httpPort, String path) throws IOException {
        String endpoint = (httpPort == 80)
            ? ("http://" + host + path)
            : ("http://" + host + ":" + httpPort + path);

        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(HTTP_TIMEOUT_MS);
        conn.setReadTimeout(HTTP_TIMEOUT_MS);
        conn.setUseCaches(false);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Connection", "close");
        activeConnection = conn;

        try {
            int statusCode = conn.getResponseCode();
            if (statusCode < 200 || statusCode >= 300) {
                throw new IOException("HTTP " + statusCode + " da Solplanet (" + endpoint + ")");
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
            }
            return sb.toString();
        } finally {
            if (activeConnection == conn) {
                activeConnection = null;
            }
            try {
                conn.disconnect();
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void disconnect() {
        connected = false;
        activeTransport = null;
        resolvedHttpPort = null;
        discoveredSn = null;
        modbusClient.close();
        HttpURLConnection conn = activeConnection;
        activeConnection = null;
        if (conn != null) {
            try {
                conn.disconnect();
            } catch (Exception ignored) {}
        }
    }

    @Override
    public boolean isConnected() {
        return connected || modbusClient.isConnected();
    }

    public static double applySunSpecScale(int raw, int scaleFactor) {
        if (scaleFactor < -10 || scaleFactor > 10) {
            return raw;
        }
        return raw * Math.pow(10.0, scaleFactor);
    }

    public static SolarTelemetry mapModbusValues(
        int pvPowerW,
        int activePowerW,
        double dailyYieldKWh,
        int gridPowerW,
        double batterySoc,
        int batteryPowerW,
        boolean hasBattery,
        boolean hasMeter,
        long timestamp
    ) {
        int loadPowerW = Math.max(0, activePowerW - gridPowerW);
        return new SolarTelemetry(
            Math.max(0, pvPowerW),
            activePowerW,
            loadPowerW,
            Math.max(0.0, dailyYieldKWh),
            gridPowerW,
            Math.min(100.0, Math.max(0.0, batterySoc)),
            batteryPowerW,
            timestamp,
            true,
            hasBattery,
            hasMeter,
            null
        );
    }

    public static SolarTelemetry parseHttpPayloads(
        String inverterJson,
        String meterJson,
        String batteryJson,
        long timestamp
    ) throws IOException {
        JSONObject invRoot;
        try {
            invRoot = new JSONObject(inverterJson);
        } catch (Exception e) {
            throw new IOException("Risposta JSON Solplanet non valida: " + e.getMessage(), e);
        }

        if (!invRoot.has("pac") && !invRoot.has("etd")) {
            throw new IOException("Risposta Solplanet non valida: campi pac/etd mancanti");
        }

        int activePowerW = (int) Math.round(invRoot.optDouble("pac", 0.0));
        int pvPowerW = (invRoot.has("ppv") && !invRoot.isNull("ppv"))
            ? Math.max(0, (int) Math.round(invRoot.optDouble("ppv", 0.0)))
            : Math.max(0, activePowerW);
        double dailyYieldKWh = Math.max(0.0, invRoot.optDouble("etd", 0.0) / 10.0);

        int gridPowerW = 0;
        boolean hasMeter = false;
        if (meterJson != null && !meterJson.trim().isEmpty()) {
            try {
                JSONObject meterRoot = new JSONObject(meterJson);
                double meterPac = Double.NaN;
                if (meterRoot.has("pac") && !meterRoot.isNull("pac")) {
                    meterPac = meterRoot.optDouble("pac", Double.NaN);
                } else if (meterRoot.has("p_grid") && !meterRoot.isNull("p_grid")) {
                    meterPac = meterRoot.optDouble("p_grid", Double.NaN);
                }
                if (!Double.isNaN(meterPac) && !Double.isInfinite(meterPac)) {
                    gridPowerW = (int) Math.round(meterPac);
                    hasMeter = true;
                }
            } catch (Exception ignored) {}
        }

        int batteryPowerW = 0;
        double batterySoc = 0.0;
        boolean hasBattery = false;
        if (batteryJson != null && !batteryJson.trim().isEmpty()) {
            try {
                JSONObject batRoot = new JSONObject(batteryJson);
                double rawBatPower = Double.NaN;
                if (batRoot.has("pb") && !batRoot.isNull("pb")) {
                    rawBatPower = batRoot.optDouble("pb", Double.NaN);
                } else if (batRoot.has("pbat") && !batRoot.isNull("pbat")) {
                    rawBatPower = batRoot.optDouble("pbat", Double.NaN);
                }
                double rawSoc = (batRoot.has("soc") && !batRoot.isNull("soc"))
                    ? batRoot.optDouble("soc", Double.NaN)
                    : Double.NaN;
                if (!Double.isNaN(rawBatPower) && !Double.isInfinite(rawBatPower)) {
                    batteryPowerW = (int) Math.round(rawBatPower);
                    hasBattery = true;
                }
                if (!Double.isNaN(rawSoc) && !Double.isInfinite(rawSoc)) {
                    batterySoc = Math.min(100.0, Math.max(0.0, rawSoc));
                    hasBattery = true;
                }
            } catch (Exception ignored) {}
        }

        return mapModbusValues(
            pvPowerW,
            activePowerW,
            dailyYieldKWh,
            gridPowerW,
            batterySoc,
            batteryPowerW,
            hasBattery,
            hasMeter,
            timestamp
        );
    }
}
