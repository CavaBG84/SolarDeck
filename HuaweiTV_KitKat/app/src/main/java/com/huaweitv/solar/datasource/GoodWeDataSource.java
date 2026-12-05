package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.GoodWeRegisters;
import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;

import java.io.IOException;

/**
 * Modbus TCP (FC 0x03 Read Holding Registers) data source for GoodWe inverters
 * (ET, EH, ES, EM, DNS, MS series).
 * Pure Java, Android 4.4.4 KitKat (API 19+) compatible.
 */
public class GoodWeDataSource implements InverterDataSource {

    private final String ipAddress;
    private final int port;
    private final int unitId;
    private final ModbusTcpClient modbusClient;

    public GoodWeDataSource(String ipAddress, int port, int unitId) {
        this(ipAddress, port, unitId, new ModbusTcpClient());
    }

    public GoodWeDataSource(String ipAddress, int port, int unitId, ModbusTcpClient modbusClient) {
        this.ipAddress = ipAddress != null ? ipAddress.trim() : "";
        this.port = port;
        this.unitId = unitId;
        this.modbusClient = modbusClient;
    }

    @Override
    public InverterBrand getBrand() {
        return InverterBrand.GOODWE;
    }

    @Override
    public void connect() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP GoodWe mancante");
        }
        modbusClient.ensureConnected(ipAddress, port, 200L);
    }

    @Override
    public SolarTelemetry fetchTelemetry() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP GoodWe mancante");
        }
        if (!modbusClient.isConnected()) {
            modbusClient.ensureConnected(ipAddress, port, 200L);
        }

        // 1. Active AC Power (INT32, W)
        byte[] activeBytes = modbusClient.readHoldingRegisters(unitId, GoodWeRegisters.REG_ACTIVE_POWER, 2);
        int activePowerW = ModbusPacket.parseInt32(activeBytes, 0);

        // 2. PV String Powers (35105, 35109, 35113, 35117 UINT32, W)
        long pvSum = 0L;
        boolean hasPvRead = false;
        int[] pvRegs = new int[]{
            GoodWeRegisters.REG_PV1_POWER,
            GoodWeRegisters.REG_PV2_POWER,
            GoodWeRegisters.REG_PV3_POWER,
            GoodWeRegisters.REG_PV4_POWER
        };
        for (int pvReg : pvRegs) {
            try {
                Thread.sleep(60);
                byte[] pvBytes = modbusClient.readHoldingRegisters(unitId, pvReg, 2);
                long pvVal = ModbusPacket.parseUInt32(pvBytes, 0);
                if (pvVal != GoodWeRegisters.NAN_U32) {
                    pvSum += pvVal;
                    hasPvRead = true;
                }
            } catch (InterruptedException ie) {
                throw ie;
            } catch (Exception ignored) {
            }
        }
        int pvPowerW = hasPvRead
            ? (int) Math.max(0L, Math.min(Integer.MAX_VALUE, pvSum))
            : Math.max(0, activePowerW);

        // 3. Grid / Meter Power (35140 INT32, W; + Export / - Import)
        int gridPowerW = 0;
        boolean hasMeter = false;
        try {
            Thread.sleep(80);
            byte[] gridBytes = modbusClient.readHoldingRegisters(unitId, GoodWeRegisters.REG_GRID_POWER, 2);
            gridPowerW = ModbusPacket.parseInt32(gridBytes, 0);
            hasMeter = true;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            gridPowerW = 0;
            hasMeter = false;
        }

        // 4. Daily PV Yield (35193 UINT32, / 10.0 -> kWh)
        double dailyYieldKWh = 0.0;
        try {
            Thread.sleep(80);
            byte[] yieldBytes = modbusClient.readHoldingRegisters(unitId, GoodWeRegisters.REG_DAILY_YIELD, 2);
            long rawYield = ModbusPacket.parseUInt32(yieldBytes, 0);
            if (rawYield != GoodWeRegisters.NAN_U32) {
                dailyYieldKWh = Math.max(0.0, rawYield / 10.0);
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        // 5. Hybrid Battery in isolated try/catch (35182 INT32 negated -> + Charge / - Discharge, 37007 SoC)
        int batteryPowerW = 0;
        double batterySoc = 0.0;
        boolean hasBattery = false;
        try {
            Thread.sleep(80);
            byte[] batPowerBytes = modbusClient.readHoldingRegisters(unitId, GoodWeRegisters.REG_BATTERY_POWER, 2);
            int rawBatPower = ModbusPacket.parseInt32(batPowerBytes, 0);

            Thread.sleep(80);
            byte[] batSocBytes = modbusClient.readHoldingRegisters(unitId, GoodWeRegisters.REG_BATTERY_SOC, 1);
            int rawSoc = ModbusPacket.parseUInt16(batSocBytes, 0);

            if (rawSoc != GoodWeRegisters.NAN_U16) {
                batteryPowerW = -rawBatPower;
                batterySoc = Math.min(100.0, Math.max(0.0, (double) rawSoc));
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
