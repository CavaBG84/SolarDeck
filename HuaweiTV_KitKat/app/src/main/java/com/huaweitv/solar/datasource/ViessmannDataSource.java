package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.ViessmannRegisters;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;

import java.io.IOException;

/**
 * SunSpec Modbus TCP data source (FC 0x03 Read Holding Registers, Big-Endian)
 * for Viessmann Vitocharge VX3 hybrid systems and Vitovolt inverters.
 * Pure Java, Android 4.4.4 KitKat (API 19+) compatible.
 */
public class ViessmannDataSource implements InverterDataSource {

    private final String ipAddress;
    private final int port;
    private final int unitId;
    private final ModbusTcpClient modbusClient;

    public ViessmannDataSource(String ipAddress, int port, int unitId) {
        this(ipAddress, port, unitId, new ModbusTcpClient());
    }

    public ViessmannDataSource(String ipAddress, int port, int unitId, ModbusTcpClient modbusClient) {
        this.ipAddress = ipAddress != null ? ipAddress.trim() : "";
        this.port = port;
        this.unitId = unitId;
        this.modbusClient = modbusClient;
    }

    @Override
    public InverterBrand getBrand() {
        return InverterBrand.VIESSMANN;
    }

    @Override
    public void connect() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP Viessmann mancante");
        }
        modbusClient.ensureConnected(ipAddress, port, 200L);
    }

    @Override
    public SolarTelemetry fetchTelemetry() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP Viessmann mancante");
        }
        if (!modbusClient.isConnected()) {
            modbusClient.ensureConnected(ipAddress, port, 200L);
        }

        // 1. SunSpec Inverter AC Power (40083 INT16 + 40084 SF)
        byte[] acBytes = modbusClient.readHoldingRegisters(unitId, ViessmannRegisters.REG_AC_POWER, 2);
        int rawAc = ModbusPacket.parseInt16(acBytes, 0);
        int sfAc = ModbusPacket.parseInt16(acBytes, 2);
        Double scaledAc = applySunSpecScaleSigned(rawAc, sfAc);
        int activePowerW = scaledAc != null ? (int) Math.round(scaledAc) : 0;

        // 2. SunSpec Inverter DC Power (40100 INT16 + 40101 SF)
        int pvPowerW = Math.max(0, activePowerW);
        try {
            Thread.sleep(80);
            byte[] dcBytes = modbusClient.readHoldingRegisters(unitId, ViessmannRegisters.REG_DC_POWER, 2);
            int rawDc = ModbusPacket.parseInt16(dcBytes, 0);
            int sfDc = ModbusPacket.parseInt16(dcBytes, 2);
            Double scaledDc = applySunSpecScaleSigned(rawDc, sfDc);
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

        // 3. SunSpec Meter AC Power (40206 INT16 + 40210 SF; + Export / - Import) in isolated try/catch
        int gridPowerW = 0;
        boolean hasMeter = false;
        try {
            Thread.sleep(80);
            byte[] meterBytes = modbusClient.readHoldingRegisters(
                unitId,
                ViessmannRegisters.REG_METER_AC_POWER,
                ViessmannRegisters.REG_METER_AC_POWER_QTY
            );
            if (meterBytes.length >= 10) {
                int sfOffset = (ViessmannRegisters.REG_METER_AC_POWER_SF - ViessmannRegisters.REG_METER_AC_POWER) * 2;
                int rawMeter = ModbusPacket.parseInt16(meterBytes, 0);
                int sfMeter = ModbusPacket.parseInt16(meterBytes, sfOffset);
                Double scaledMeter = applySunSpecScaleSigned(rawMeter, sfMeter);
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

        // 4. SunSpec Storage Model 124 (Vitocharge VX3) in isolated try/catch:
        //    40351 SoC (UINT16) + 40361 SF, 40355 Power (INT16) + 40363 SF (+ Charge / - Discharge)
        int batteryPowerW = 0;
        double batterySoc = 0.0;
        boolean hasBattery = false;
        try {
            Thread.sleep(80);
            byte[] storageBytes = modbusClient.readHoldingRegisters(
                unitId,
                ViessmannRegisters.REG_STORAGE_SOC,
                ViessmannRegisters.REG_STORAGE_BLOCK_QTY
            );
            if (storageBytes.length >= ViessmannRegisters.REG_STORAGE_BLOCK_QTY * 2) {
                int socOffset = (ViessmannRegisters.REG_STORAGE_SOC - ViessmannRegisters.REG_STORAGE_SOC) * 2;
                int powerOffset = (ViessmannRegisters.REG_STORAGE_POWER - ViessmannRegisters.REG_STORAGE_SOC) * 2;
                int socSfOffset = (ViessmannRegisters.REG_STORAGE_SOC_SF - ViessmannRegisters.REG_STORAGE_SOC) * 2;
                int powerSfOffset = (ViessmannRegisters.REG_STORAGE_POWER_SF - ViessmannRegisters.REG_STORAGE_SOC) * 2;

                int rawSoc = ModbusPacket.parseUInt16(storageBytes, socOffset);
                int sfSoc = ModbusPacket.parseInt16(storageBytes, socSfOffset);
                int rawBatPower = ModbusPacket.parseInt16(storageBytes, powerOffset);
                int sfBatPower = ModbusPacket.parseInt16(storageBytes, powerSfOffset);

                Double scaledSoc = applySunSpecScaleUnsigned(rawSoc, sfSoc);
                Double scaledBatPower = applySunSpecScaleSigned(rawBatPower, sfBatPower);

                if (scaledSoc != null || scaledBatPower != null) {
                    batterySoc = Math.min(100.0, Math.max(0.0, scaledSoc != null ? scaledSoc : 0.0));
                    batteryPowerW = scaledBatPower != null ? (int) Math.round(scaledBatPower) : 0;
                    hasBattery = batterySoc > 0.0 || batteryPowerW != 0;
                }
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

    public static Double applySunSpecScaleSigned(int rawValue, int scaleFactor) {
        if (rawValue == ViessmannRegisters.SUNSPEC_INT16_UNIMPL
            || scaleFactor == ViessmannRegisters.SUNSPEC_INT16_UNIMPL
            || scaleFactor < -10
            || scaleFactor > 10) {
            return null;
        }
        return rawValue * Math.pow(10.0, scaleFactor);
    }

    public static Double applySunSpecScaleUnsigned(int rawValue, int scaleFactor) {
        int unsigned = rawValue & 0xFFFF;
        if (unsigned == ViessmannRegisters.SUNSPEC_UINT16_UNIMPL
            || scaleFactor == ViessmannRegisters.SUNSPEC_INT16_UNIMPL
            || scaleFactor < -10
            || scaleFactor > 10) {
            return null;
        }
        return unsigned * Math.pow(10.0, scaleFactor);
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
