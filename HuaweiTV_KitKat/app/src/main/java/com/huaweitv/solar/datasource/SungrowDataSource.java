package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.SungrowRegisters;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;

import java.io.IOException;

/**
 * Modbus TCP (FC 0x04 Read Input Registers) data source for Sungrow inverters
 * (hybrid SHxxRT / SHxxT and string SGxxRT / SGxxRS).
 * 32-bit values use little-endian word order (low word in first register, high word in second).
 * Pure Java, Android 4.4.4 KitKat (API 19+) compatible.
 */
public class SungrowDataSource implements InverterDataSource {

    private final String ipAddress;
    private final int port;
    private final int unitId;
    private final ModbusTcpClient modbusClient;

    public SungrowDataSource(String ipAddress, int port, int unitId) {
        this(ipAddress, port, unitId, new ModbusTcpClient());
    }

    public SungrowDataSource(String ipAddress, int port, int unitId, ModbusTcpClient modbusClient) {
        this.ipAddress = ipAddress != null ? ipAddress.trim() : "";
        this.port = port;
        this.unitId = unitId;
        this.modbusClient = modbusClient;
    }

    @Override
    public InverterBrand getBrand() {
        return InverterBrand.SUNGROW;
    }

    @Override
    public void connect() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP Sungrow mancante");
        }
        modbusClient.ensureConnected(ipAddress, port, 200L);
    }

    @Override
    public SolarTelemetry fetchTelemetry() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP Sungrow mancante");
        }
        if (!modbusClient.isConnected()) {
            modbusClient.ensureConnected(ipAddress, port, 200L);
        }

        // 1. Total PV Power (UINT32 word-swapped, W)
        byte[] pvBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_PV_POWER, 2);
        long rawPv = parseUInt32WordSwapped(pvBytes, 0);
        int pvPowerW = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, rawPv));

        // 2. Daily Yield (UINT16, / 10.0 -> kWh)
        double dailyYieldKWh = 0.0;
        try {
            Thread.sleep(80);
            byte[] yieldBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_DAILY_YIELD, 1);
            dailyYieldKWh = Math.max(0.0, ModbusPacket.parseUInt16(yieldBytes, 0) / 10.0);
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        // 3. Active AC Power (INT32 word-swapped: SH 13033 with fallback to SG 5030)
        int activePowerW;
        try {
            Thread.sleep(80);
            byte[] hybridActiveBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_HYBRID_ACTIVE_POWER, 2);
            activePowerW = parseInt32WordSwapped(hybridActiveBytes, 0);
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            Thread.sleep(80);
            byte[] stringActiveBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_STRING_ACTIVE_POWER, 2);
            activePowerW = parseInt32WordSwapped(stringActiveBytes, 0);
        }

        // 4. Grid Power (INT32 word-swapped: SH 13009 with fallback to SG 5082; SolarDeck: + Export / - Import)
        int gridPowerW = 0;
        boolean hasMeter = false;
        try {
            Thread.sleep(80);
            byte[] hybridGridBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_HYBRID_GRID_POWER, 2);
            gridPowerW = parseInt32WordSwapped(hybridGridBytes, 0);
            hasMeter = true;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            try {
                Thread.sleep(80);
                byte[] stringGridBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_STRING_GRID_POWER, 2);
                gridPowerW = parseInt32WordSwapped(stringGridBytes, 0);
                hasMeter = true;
            } catch (InterruptedException ie2) {
                throw ie2;
            } catch (Exception ignored2) {
                gridPowerW = 0;
                hasMeter = false;
            }
        }

        // 5. Hybrid Battery in isolated try/catch (INT16: + Charge / - Discharge, SoC / 10.0)
        int batteryPowerW = 0;
        double batterySoc = 0.0;
        boolean hasBattery = false;
        try {
            Thread.sleep(80);
            byte[] batPowerBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_BATTERY_POWER, 1);
            Thread.sleep(80);
            byte[] batSocBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_BATTERY_SOC, 1);

            batteryPowerW = ModbusPacket.parseInt16(batPowerBytes, 0);
            batterySoc = Math.min(100.0, Math.max(0.0, ModbusPacket.parseUInt16(batSocBytes, 0) / 10.0));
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

    @Override
    public void disconnect() {
        modbusClient.close();
    }

    @Override
    public boolean isConnected() {
        return modbusClient.isConnected();
    }

    /**
     * Sungrow 32-bit Modbus values store the low 16-bit word in register 0 and high 16-bit word in register 1.
     */
    public static long parseUInt32WordSwapped(byte[] bytes, int offset) {
        long lowWord = ModbusPacket.parseUInt16(bytes, offset) & 0xFFFFL;
        long highWord = ModbusPacket.parseUInt16(bytes, offset + 2) & 0xFFFFL;
        return (highWord << 16) | lowWord;
    }

    public static int parseInt32WordSwapped(byte[] bytes, int offset) {
        int lowWord = ModbusPacket.parseUInt16(bytes, offset) & 0xFFFF;
        int highWord = ModbusPacket.parseUInt16(bytes, offset + 2) & 0xFFFF;
        return (highWord << 16) | lowWord;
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
