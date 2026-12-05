package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.GrowattRegisters;
import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;

import java.io.IOException;

/**
 * Modbus TCP (FC 0x04 Read Input Registers) data source for Growatt inverters
 * (MIN-TL-XH, MOD, MID, SPH, SPA series).
 * Pure Java, Android 4.4.4 KitKat (API 19+) compatible.
 */
public class GrowattDataSource implements InverterDataSource {

    private final String ipAddress;
    private final int port;
    private final int unitId;
    private final ModbusTcpClient modbusClient;

    public GrowattDataSource(String ipAddress, int port, int unitId) {
        this(ipAddress, port, unitId, new ModbusTcpClient());
    }

    public GrowattDataSource(String ipAddress, int port, int unitId, ModbusTcpClient modbusClient) {
        this.ipAddress = ipAddress != null ? ipAddress.trim() : "";
        this.port = port;
        this.unitId = unitId;
        this.modbusClient = modbusClient;
    }

    @Override
    public InverterBrand getBrand() {
        return InverterBrand.GROWATT;
    }

    @Override
    public void connect() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP Growatt mancante");
        }
        modbusClient.ensureConnected(ipAddress, port, 200L);
    }

    @Override
    public SolarTelemetry fetchTelemetry() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP Growatt mancante");
        }
        if (!modbusClient.isConnected()) {
            modbusClient.ensureConnected(ipAddress, port, 200L);
        }

        // 1. Total PV Power (REG_PV_TOTAL_POWER = 1, UINT32, / 10.0 -> W)
        byte[] pvBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_PV_TOTAL_POWER, 2);
        long rawPv = ModbusPacket.parseUInt32(pvBytes, 0);
        int pvPowerW = (rawPv == GrowattRegisters.NAN_U32) ? 0 : Math.max(0, tenthsToWatts(rawPv));

        // 2. Output AC Active Power (REG_ACTIVE_POWER = 35, UINT32, / 10.0 -> W)
        Thread.sleep(60);
        byte[] activeBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_ACTIVE_POWER, 2);
        long rawActive = ModbusPacket.parseUInt32(activeBytes, 0);
        int activePowerW = (rawActive == GrowattRegisters.NAN_U32) ? 0 : Math.max(0, tenthsToWatts(rawActive));

        // 3. Daily Yield (REG_DAILY_YIELD = 53, UINT32, / 10.0 -> kWh)
        double dailyYieldKWh = 0.0;
        try {
            Thread.sleep(60);
            byte[] yieldBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_DAILY_YIELD, 2);
            long rawYield = ModbusPacket.parseUInt32(yieldBytes, 0);
            if (rawYield != GrowattRegisters.NAN_U32) {
                dailyYieldKWh = Math.max(0.0, rawYield / 10.0);
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        // 4. Grid / Meter Power in isolated try/catch (3041/3043 with fallback to 1021 INT32)
        int gridPowerW = 0;
        boolean hasMeter = false;
        try {
            Thread.sleep(80);
            byte[] importBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_GRID_IMPORT, 2);
            long rawImport = ModbusPacket.parseUInt32(importBytes, 0);
            Thread.sleep(60);
            byte[] exportBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_GRID_EXPORT, 2);
            long rawExport = ModbusPacket.parseUInt32(exportBytes, 0);
            if (rawImport != GrowattRegisters.NAN_U32 && rawExport != GrowattRegisters.NAN_U32) {
                gridPowerW = tenthsToWatts(rawExport - rawImport);
                hasMeter = true;
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (ModbusPacket.ModbusException me) {
            try {
                Thread.sleep(80);
                byte[] meterBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_METER_POWER, 2);
                gridPowerW = tenthsToWatts((long) ModbusPacket.parseInt32(meterBytes, 0));
                hasMeter = true;
            } catch (InterruptedException ie2) {
                throw ie2;
            } catch (Exception ignored) {
                gridPowerW = 0;
                hasMeter = false;
            }
        } catch (Exception ignored) {
            gridPowerW = 0;
            hasMeter = false;
        }

        // 5. Hybrid Battery (SPH / MIN-XH) in isolated try/catch
        int batteryPowerW = 0;
        double batterySoc = 0.0;
        boolean hasBattery = false;
        try {
            Thread.sleep(80);
            byte[] socBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_BATTERY_SOC, 1);
            int rawSoc = ModbusPacket.parseUInt16(socBytes, 0);
            Thread.sleep(60);
            byte[] disBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_BATTERY_DISCHARGE, 2);
            long rawDis = ModbusPacket.parseUInt32(disBytes, 0);
            Thread.sleep(60);
            byte[] chgBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_BATTERY_CHARGE, 2);
            long rawChg = ModbusPacket.parseUInt32(chgBytes, 0);

            if (rawSoc != GrowattRegisters.NAN_U16
                && rawDis != GrowattRegisters.NAN_U32
                && rawChg != GrowattRegisters.NAN_U32) {
                batteryPowerW = tenthsToWatts(rawChg - rawDis);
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

    @Override
    public void disconnect() {
        modbusClient.close();
    }

    @Override
    public boolean isConnected() {
        return modbusClient.isConnected();
    }

    public static int tenthsToWatts(long rawTenths) {
        return (int) Math.round(rawTenths / 10.0);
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
