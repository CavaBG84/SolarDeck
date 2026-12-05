package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.SolarEdgeRegisters;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;

import java.io.IOException;

/**
 * SunSpec Modbus TCP + StorEdge Battery data source (FC 0x03 Read Holding Registers) for SolarEdge inverters.
 * Pure Java, Android 4.4.4 KitKat (API 19+) compatible.
 */
public class SolarEdgeDataSource implements InverterDataSource {

    private final String ipAddress;
    private final int port;
    private final int unitId;
    private final ModbusTcpClient modbusClient;

    public SolarEdgeDataSource(String ipAddress, int port, int unitId) {
        this(ipAddress, port, unitId, new ModbusTcpClient());
    }

    public SolarEdgeDataSource(String ipAddress, int port, int unitId, ModbusTcpClient modbusClient) {
        this.ipAddress = ipAddress != null ? ipAddress.trim() : "";
        this.port = port;
        this.unitId = unitId;
        this.modbusClient = modbusClient;
    }

    @Override
    public InverterBrand getBrand() {
        return InverterBrand.SOLAREDGE;
    }

    @Override
    public void connect() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP SolarEdge mancante");
        }
        modbusClient.ensureConnected(ipAddress, port, 200L);
    }

    @Override
    public SolarTelemetry fetchTelemetry() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP SolarEdge mancante");
        }
        if (!modbusClient.isConnected()) {
            modbusClient.ensureConnected(ipAddress, port, 200L);
        }

        // 1. SunSpec Inverter AC Power (40083 value, 40084 scale factor)
        byte[] acBytes = modbusClient.readHoldingRegisters(unitId, SolarEdgeRegisters.REG_AC_POWER, 2);
        int rawAc = ModbusPacket.parseInt16(acBytes, 0);
        int sfAc = ModbusPacket.parseInt16(acBytes, 2);
        Double scaledAc = applySunSpecScale(rawAc, sfAc);
        int activePowerW = scaledAc != null ? (int) Math.round(scaledAc) : 0;

        // 2. SunSpec Inverter DC Power (40100 value, 40101 scale factor)
        int pvPowerW = Math.max(0, activePowerW);
        try {
            Thread.sleep(80);
            byte[] dcBytes = modbusClient.readHoldingRegisters(unitId, SolarEdgeRegisters.REG_DC_POWER, 2);
            int rawDc = ModbusPacket.parseInt16(dcBytes, 0);
            int sfDc = ModbusPacket.parseInt16(dcBytes, 2);
            Double scaledDc = applySunSpecScale(rawDc, sfDc);
            if (scaledDc != null) {
                int roundedDc = (int) Math.round(scaledDc);
                if (roundedDc >= 0) {
                    pvPowerW = roundedDc;
                }
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        // 3. SunSpec Export+Import Meter AC Power (40206 value, 40210 SF; + Export / - Import)
        int gridPowerW = 0;
        boolean hasMeter = false;
        try {
            Thread.sleep(80);
            byte[] meterBytes = modbusClient.readHoldingRegisters(
                unitId,
                SolarEdgeRegisters.REG_METER_AC_POWER,
                SolarEdgeRegisters.REG_METER_AC_POWER_QTY
            );
            if (meterBytes.length >= 10) {
                int rawMeter = ModbusPacket.parseInt16(meterBytes, 0);
                int sfMeter = ModbusPacket.parseInt16(meterBytes, 8);
                Double scaledMeter = applySunSpecScale(rawMeter, sfMeter);
                if (scaledMeter != null) {
                    gridPowerW = (int) Math.round(scaledMeter);
                    hasMeter = true;
                }
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            gridPowerW = 0;
            hasMeter = false;
        }

        // 4. StorEdge Battery in isolated try/catch (0xE174 Power, 0xE184 SoC; FLOAT32 word-swapped)
        int batteryPowerW = 0;
        double batterySoc = 0.0;
        boolean hasBattery = false;
        try {
            Thread.sleep(80);
            byte[] batPowerBytes = modbusClient.readHoldingRegisters(unitId, SolarEdgeRegisters.REG_STOREDGE_BATTERY_POWER, 2);
            Thread.sleep(80);
            byte[] batSocBytes = modbusClient.readHoldingRegisters(unitId, SolarEdgeRegisters.REG_STOREDGE_BATTERY_SOC, 2);

            Float parsedPower = parseFloat32WordSwapped(batPowerBytes, 0);
            Float parsedSoc = parseFloat32WordSwapped(batSocBytes, 0);

            if (parsedPower != null && parsedPower >= -100000f && parsedPower <= 100000f
                && parsedSoc != null && parsedSoc >= 0f && parsedSoc <= 100f) {
                batteryPowerW = Math.round(parsedPower);
                batterySoc = Math.min(100.0, Math.max(0.0, parsedSoc.doubleValue()));
                hasBattery = true;
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
            batteryPowerW = 0;
            batterySoc = 0.0;
            hasBattery = false;
        }

        return mapValues(pvPowerW, activePowerW, 0.0, gridPowerW, batterySoc, batteryPowerW, hasBattery, hasMeter);
    }

    @Override
    public void disconnect() {
        modbusClient.close();
    }

    @Override
    public boolean isConnected() {
        return modbusClient.isConnected();
    }

    public static Double applySunSpecScale(int rawValue, int scaleFactor) {
        if (rawValue == SolarEdgeRegisters.SUNSPEC_INT16_UNIMPL
            || scaleFactor == SolarEdgeRegisters.SUNSPEC_INT16_UNIMPL
            || scaleFactor < -10
            || scaleFactor > 10) {
            return null;
        }
        return rawValue * Math.pow(10.0, scaleFactor);
    }

    public static Float parseFloat32WordSwapped(byte[] bytes, int offset) {
        int lowWord = ModbusPacket.parseUInt16(bytes, offset) & 0xFFFF;
        int highWord = ModbusPacket.parseUInt16(bytes, offset + 2) & 0xFFFF;
        int bits = (highWord << 16) | lowWord;
        float value = Float.intBitsToFloat(bits);
        return (Float.isNaN(value) || Float.isInfinite(value)) ? null : value;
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
