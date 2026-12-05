package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.SolisRegisters;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;

import java.io.IOException;

/**
 * Modbus TCP (FC 0x04 Read Input Registers) data source for Solis / Ginlong inverters
 * (RHI / S6-EH hybrid series with automatic fallback to S5 / S6-GR string series).
 * Pure Java, Android 4.4.4 KitKat (API 19+) compatible.
 */
public class SolisDataSource implements InverterDataSource {

    private final String ipAddress;
    private final int port;
    private final int unitId;
    private final ModbusTcpClient modbusClient;
    private volatile boolean useStringFallback = false;

    public SolisDataSource(String ipAddress, int port, int unitId) {
        this(ipAddress, port, unitId, new ModbusTcpClient());
    }

    public SolisDataSource(String ipAddress, int port, int unitId, ModbusTcpClient modbusClient) {
        this.ipAddress = ipAddress != null ? ipAddress.trim() : "";
        this.port = port;
        this.unitId = unitId;
        this.modbusClient = modbusClient;
    }

    @Override
    public InverterBrand getBrand() {
        return InverterBrand.SOLIS;
    }

    @Override
    public void connect() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP Solis mancante");
        }
        modbusClient.ensureConnected(ipAddress, port, 200L);
    }

    @Override
    public SolarTelemetry fetchTelemetry() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP Solis mancante");
        }
        if (!modbusClient.isConnected()) {
            modbusClient.ensureConnected(ipAddress, port, 200L);
        }

        if (useStringFallback) {
            return fetchViaString();
        }

        try {
            return fetchViaHybrid();
        } catch (InterruptedException ie) {
            throw ie;
        } catch (ModbusPacket.ModbusException me) {
            useStringFallback = true;
            return fetchViaString();
        }
    }

    private SolarTelemetry fetchViaHybrid() throws Exception {
        // Primary probes (propagates ModbusException to trigger string fallback on S5/S6-GR)
        byte[] pvBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_PV_POWER, 2);
        long rawPv = ModbusPacket.parseUInt32(pvBytes, 0);
        int pvPowerW = (rawPv == SolisRegisters.NAN_U32)
            ? 0
            : (int) Math.max(0L, Math.min(Integer.MAX_VALUE, rawPv));

        Thread.sleep(60);
        byte[] activeBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_ACTIVE_POWER, 2);
        int activePowerW = ModbusPacket.parseInt32(activeBytes, 0);

        // Daily yield (33035 UINT16, / 10.0 -> kWh)
        double dailyYieldKWh = 0.0;
        try {
            Thread.sleep(60);
            byte[] yieldBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_DAILY_YIELD, 1);
            int rawYield = ModbusPacket.parseUInt16(yieldBytes, 0);
            if (rawYield != SolisRegisters.NAN_U16) {
                dailyYieldKWh = Math.max(0.0, rawYield / 10.0);
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        // Meter / Grid power in isolated try/catch (33130 INT32, + Export / - Import)
        int gridPowerW = 0;
        boolean hasMeter = false;
        try {
            Thread.sleep(80);
            byte[] gridBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_GRID_POWER, 2);
            gridPowerW = ModbusPacket.parseInt32(gridBytes, 0);
            hasMeter = true;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            gridPowerW = 0;
            hasMeter = false;
        }

        // Hybrid Battery in isolated try/catch (33135 DIR, 33139 SoC %, 33149 UINT32 W -> + Charge / - Discharge)
        int batteryPowerW = 0;
        double batterySoc = 0.0;
        boolean hasBattery = false;
        try {
            Thread.sleep(80);
            byte[] dirBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_BATTERY_DIR, 1);
            int batDir = ModbusPacket.parseUInt16(dirBytes, 0);
            Thread.sleep(60);
            byte[] socBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_BATTERY_SOC, 1);
            int rawSoc = ModbusPacket.parseUInt16(socBytes, 0);
            Thread.sleep(60);
            byte[] batPowerBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_BATTERY_POWER, 2);
            long rawBatMag = ModbusPacket.parseUInt32(batPowerBytes, 0);

            if (rawSoc != SolisRegisters.NAN_U16 && rawBatMag != SolisRegisters.NAN_U32) {
                int mag = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, rawBatMag));
                batteryPowerW = (batDir == 1) ? -mag : mag;
                batterySoc = Math.max(0.0, Math.min(100.0, (double) rawSoc));
                hasBattery = batterySoc > 0.0 || batteryPowerW != 0;
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            batteryPowerW = 0;
            batterySoc = 0.0;
            hasBattery = false;
        }

        return mapValues(pvPowerW, activePowerW, dailyYieldKWh, gridPowerW, batterySoc, batteryPowerW, hasBattery, hasMeter);
    }

    private SolarTelemetry fetchViaString() throws Exception {
        byte[] activeBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_STRING_ACTIVE_POWER, 2);
        long rawActive = ModbusPacket.parseUInt32(activeBytes, 0);
        int activePowerW = (rawActive == SolisRegisters.NAN_U32)
            ? 0
            : (int) Math.max(0L, Math.min(Integer.MAX_VALUE, rawActive));

        Thread.sleep(60);
        byte[] pvBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_STRING_PV_POWER, 2);
        long rawPv = ModbusPacket.parseUInt32(pvBytes, 0);
        int pvPowerW = (rawPv == SolisRegisters.NAN_U32)
            ? activePowerW
            : (int) Math.max(0L, Math.min(Integer.MAX_VALUE, rawPv));

        double dailyYieldKWh = 0.0;
        try {
            Thread.sleep(60);
            byte[] yieldBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_STRING_DAILY_YIELD, 1);
            int rawYield = ModbusPacket.parseUInt16(yieldBytes, 0);
            if (rawYield != SolisRegisters.NAN_U16) {
                dailyYieldKWh = Math.max(0.0, rawYield / 10.0);
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        return mapValues(pvPowerW, activePowerW, dailyYieldKWh, 0, 0.0, 0, false, false);
    }

    @Override
    public void disconnect() {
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
        int clampedPv = Math.max(0, pvPowerW);
        double clampedYield = Math.max(0.0, dailyYieldKWh);
        double clampedSoc = Math.max(0.0, Math.min(100.0, batterySoc));
        int loadPowerW = Math.max(0, activePowerW - gridPowerW);
        return new SolarTelemetry(
            clampedPv,
            activePowerW,
            loadPowerW,
            clampedYield,
            gridPowerW,
            clampedSoc,
            batteryPowerW,
            System.currentTimeMillis(),
            true,
            hasBattery,
            hasMeter,
            null
        );
    }
}
