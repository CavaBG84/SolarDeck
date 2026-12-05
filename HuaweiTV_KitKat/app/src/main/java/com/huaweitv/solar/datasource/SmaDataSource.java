package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.SmaRegisters;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;

import java.io.IOException;

/**
 * Native SMA Modbus TCP (FC 0x04) data source supporting Sunny Boy, Sunny Tripower,
 * and Sunny Tripower Smart Energy inverters with SMA NaN sentinel filtering.
 * Pure Java, Android 4.4.4 KitKat (API 19+) compatible.
 */
public class SmaDataSource implements InverterDataSource {

    private final String ipAddress;
    private final int port;
    private final int unitId;
    private final ModbusTcpClient modbusClient;

    public SmaDataSource(String ipAddress, int port, int unitId) {
        this(ipAddress, port, unitId, new ModbusTcpClient());
    }

    public SmaDataSource(String ipAddress, int port, int unitId, ModbusTcpClient modbusClient) {
        this.ipAddress = ipAddress != null ? ipAddress.trim() : "";
        this.port = port;
        this.unitId = unitId;
        this.modbusClient = modbusClient;
    }

    @Override
    public InverterBrand getBrand() {
        return InverterBrand.SMA;
    }

    @Override
    public void connect() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP SMA mancante");
        }
        modbusClient.ensureConnected(ipAddress, port, 200L);
    }

    @Override
    public SolarTelemetry fetchTelemetry() throws Exception {
        if (ipAddress.isEmpty()) {
            throw new IOException("Indirizzo IP SMA mancante");
        }
        if (!modbusClient.isConnected()) {
            modbusClient.ensureConnected(ipAddress, port, 200L);
        }

        // 1. Active AC Power (S32, W; NaN 0x80000000 -> 0 W during night standby)
        byte[] activeBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_ACTIVE_POWER, 2);
        Integer parsedActive = parseS32OrNull(activeBytes, 0);
        int activePowerW = parsedActive != null ? parsedActive : 0;

        // 2. DC PV Power (S32, Input A + optional Input B; NaN -> 0)
        int pvSum = 0;
        boolean hasPvRead = false;
        try {
            Thread.sleep(80);
            byte[] pv1Bytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_PV_POWER_1, 2);
            Integer pv1 = parseS32OrNull(pv1Bytes, 0);
            if (pv1 != null) pvSum += Math.max(0, pv1);
            hasPvRead = true;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        try {
            Thread.sleep(80);
            byte[] pv2Bytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_PV_POWER_2, 2);
            Integer pv2 = parseS32OrNull(pv2Bytes, 0);
            if (pv2 != null) pvSum += Math.max(0, pv2);
            hasPvRead = true;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        int pvPowerW = hasPvRead ? Math.max(0, pvSum) : Math.max(0, activePowerW);

        // 3. Daily Yield (U32, Wh / 1000.0 -> kWh)
        double dailyYieldKWh = 0.0;
        try {
            Thread.sleep(80);
            byte[] yieldBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_DAILY_YIELD, 2);
            Long rawYield = parseU32OrNull(yieldBytes, 0);
            if (rawYield != null) {
                dailyYieldKWh = Math.max(0.0, rawYield / 1000.0);
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        // 4. Grid Power (30865 Import / 30867 Export -> SolarDeck convention: + Export / - Import)
        int gridPowerW = 0;
        boolean hasMeter = false;
        Integer importW = null;
        Integer exportW = null;
        try {
            Thread.sleep(80);
            byte[] importBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_GRID_IMPORT, 2);
            Long rawImport = parseU32OrNull(importBytes, 0);
            if (rawImport != null) {
                importW = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, rawImport));
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        try {
            Thread.sleep(80);
            byte[] exportBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_GRID_EXPORT, 2);
            Long rawExport = parseU32OrNull(exportBytes, 0);
            if (rawExport != null) {
                exportW = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, rawExport));
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        if (importW != null || exportW != null) {
            gridPowerW = (exportW != null ? exportW : 0) - (importW != null ? importW : 0);
            hasMeter = true;
        }

        // 5. Hybrid Battery (Sunny Tripower Smart Energy) with NaN filtering
        int batteryPowerW = 0;
        double batterySoc = 0.0;
        boolean hasBattery = false;
        Double socVal = null;
        Integer chargeVal = null;
        Integer dischargeVal = null;

        try {
            Thread.sleep(80);
            byte[] socBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_BATTERY_SOC, 2);
            Long rawSoc = parseU32OrNull(socBytes, 0);
            if (rawSoc != null) {
                socVal = Math.min(100.0, Math.max(0.0, rawSoc.doubleValue()));
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        try {
            Thread.sleep(80);
            byte[] chargeBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_BATTERY_CHARGE_POWER, 2);
            Long rawCharge = parseU32OrNull(chargeBytes, 0);
            if (rawCharge != null) {
                chargeVal = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, rawCharge));
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        try {
            Thread.sleep(80);
            byte[] dischargeBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_BATTERY_DISCHARGE_POWER, 2);
            Long rawDischarge = parseU32OrNull(dischargeBytes, 0);
            if (rawDischarge != null) {
                dischargeVal = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, rawDischarge));
            }
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Exception ignored) {
        }

        if (socVal != null || chargeVal != null || dischargeVal != null) {
            batteryPowerW = (chargeVal != null ? chargeVal : 0) - (dischargeVal != null ? dischargeVal : 0);
            batterySoc = socVal != null ? socVal : 0.0;
            hasBattery = true;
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

    public static Integer parseS32OrNull(byte[] bytes, int offset) {
        int value = ModbusPacket.parseInt32(bytes, offset);
        return value == SmaRegisters.NAN_S32 ? null : value;
    }

    public static Long parseU32OrNull(byte[] bytes, int offset) {
        long value = ModbusPacket.parseUInt32(bytes, offset);
        return value == SmaRegisters.NAN_U32 ? null : value;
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
