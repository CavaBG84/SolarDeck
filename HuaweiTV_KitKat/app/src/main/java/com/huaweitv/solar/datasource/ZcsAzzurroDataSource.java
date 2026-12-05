package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.ZcsAzzurroRegisters;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;

import java.io.IOException;

/**
 * Modbus TCP (FC 0x03) data source for ZCS Azzurro / Sofar inverters.
 * Uses HYD / ZSS hybrid registers (0x04xx-0x06xx) as primary profile and
 * falls back automatically to KTL / TLM string registers (0x00xx) when HYD
 * returns a Modbus address exception.
 * Pure Java, Android 4.4.4 KitKat (API 19+) compatible.
 */
public class ZcsAzzurroDataSource implements InverterDataSource {

    private final String ipAddress;
    private final int port;
    private final int unitId;
    private final ModbusTcpClient modbusClient;
    private volatile boolean useKtlFallback = false;

    public ZcsAzzurroDataSource(String ipAddress, int port, int unitId) {
        this(ipAddress, port, unitId, new ModbusTcpClient());
    }

    public ZcsAzzurroDataSource(String ipAddress, int port, int unitId, ModbusTcpClient modbusClient) {
        this.ipAddress = ipAddress != null ? ipAddress.trim() : "";
        this.port = port;
        this.unitId = unitId;
        this.modbusClient = modbusClient;
    }

    @Override
    public InverterBrand getBrand() {
        return InverterBrand.ZCS_AZZURRO;
    }

    @Override
    public void connect() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP ZCS Azzurro mancante");
        }
        modbusClient.ensureConnected(ipAddress, port, 200L);
    }

    @Override
    public SolarTelemetry fetchTelemetry() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP ZCS Azzurro mancante");
        }
        if (!modbusClient.isConnected()) {
            modbusClient.ensureConnected(ipAddress, port, 200L);
        }

        if (useKtlFallback) {
            return fetchViaKtl();
        }

        try {
            return fetchViaHyd();
        } catch (ModbusPacket.ModbusException e) {
            useKtlFallback = true;
            return fetchViaKtl();
        }
    }

    private SolarTelemetry fetchViaHyd() throws Exception {
        byte[] activeBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_ACTIVE_POWER, 1);
        int activePowerW = ModbusPacket.parseInt16(activeBytes, 0) * 10;

        int gridPowerW = 0;
        boolean hasMeter = false;
        try {
            Thread.sleep(80);
            byte[] gridBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_GRID_POWER, 1);
            // ZCS HYD 0x0488: signed INT16 * 10 W (+ Export / - Import), aligned with SolarDeck convention
            gridPowerW = ModbusPacket.parseInt16(gridBytes, 0) * 10;
            hasMeter = true;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            gridPowerW = 0;
            hasMeter = false;
        }

        int pv1PowerW = 0;
        int pv2PowerW = 0;
        boolean hasPvReading = false;
        try {
            Thread.sleep(80);
            byte[] pv1Bytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_PV1_POWER, 1);
            pv1PowerW = Math.max(0, ModbusPacket.parseUInt16(pv1Bytes, 0) * 10);
            hasPvReading = true;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        try {
            Thread.sleep(80);
            byte[] pv2Bytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_PV2_POWER, 1);
            pv2PowerW = Math.max(0, ModbusPacket.parseUInt16(pv2Bytes, 0) * 10);
            hasPvReading = true;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        int pvPowerW = hasPvReading ? Math.max(0, pv1PowerW + pv2PowerW) : Math.max(0, activePowerW);

        double dailyYieldKWh = 0.0;
        try {
            Thread.sleep(80);
            byte[] yieldBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_DAILY_YIELD, 2);
            dailyYieldKWh = Math.max(0.0, ModbusPacket.parseUInt32(yieldBytes, 0) / 100.0);
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        // Battery registers in isolated try/catch so plants without battery degrade cleanly
        int batteryPowerW = 0;
        double batterySoc = 0.0;
        boolean hasBattery = false;
        try {
            Thread.sleep(80);
            byte[] batPowerBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_BATTERY_POWER, 1);
            Thread.sleep(80);
            byte[] batSocBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_BATTERY_SOC, 1);

            batteryPowerW = ModbusPacket.parseInt16(batPowerBytes, 0) * 10;
            batterySoc = Math.min(100.0, Math.max(0.0, (double) ModbusPacket.parseUInt16(batSocBytes, 0)));
            hasBattery = batterySoc > 0.0 || batteryPowerW != 0;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            batteryPowerW = 0;
            batterySoc = 0.0;
            hasBattery = false;
        }

        return mapValues(pvPowerW, activePowerW, dailyYieldKWh, gridPowerW, batterySoc, batteryPowerW, hasBattery, hasMeter);
    }

    private SolarTelemetry fetchViaKtl() throws Exception {
        byte[] pv1Bytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_KTL_PV1_POWER, 1);
        int pv1PowerW = Math.max(0, ModbusPacket.parseUInt16(pv1Bytes, 0) * 10);

        int pv2PowerW = 0;
        try {
            Thread.sleep(80);
            byte[] pv2Bytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_KTL_PV2_POWER, 1);
            pv2PowerW = Math.max(0, ModbusPacket.parseUInt16(pv2Bytes, 0) * 10);
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        Thread.sleep(80);
        byte[] activeBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_KTL_ACTIVE_POWER, 1);
        int activePowerW = ModbusPacket.parseInt16(activeBytes, 0) * 10;

        double dailyYieldKWh = 0.0;
        try {
            Thread.sleep(80);
            byte[] yieldBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_KTL_DAILY_YIELD, 1);
            dailyYieldKWh = Math.max(0.0, ModbusPacket.parseUInt16(yieldBytes, 0) / 100.0);
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        return mapValues(Math.max(0, pv1PowerW + pv2PowerW), activePowerW, dailyYieldKWh, 0, 0.0, 0, false, false);
    }

    @Override
    public void disconnect() {
        useKtlFallback = false;
        modbusClient.close();
    }

    @Override
    public boolean isConnected() {
        return modbusClient.isConnected();
    }

    public static SolarTelemetry mapValues(
        int pvPowerW,
        int activePowerW,
        double dailyYieldKWh,
        int gridPowerW,
        double batterySoc,
        int batteryPowerW,
        boolean hasBattery,
        boolean hasMeter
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
            System.currentTimeMillis(),
            true,
            hasBattery,
            hasMeter,
            null
        );
    }
}
