package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.GrowattRegisters;
import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.model.AppSettings;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.ShellyGen;
import com.huaweitv.solar.model.SolarTelemetry;
import com.huaweitv.solar.model.SolplanetProtocol;
import org.junit.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class GrowattDataSourceTest {

    private static class FakeModbusTcpClient extends ModbusTcpClient {
        private final Map<String, byte[]> inputRegisters;
        private final Map<Integer, IOException> errors;
        private boolean connected = false;

        FakeModbusTcpClient(
            Map<String, byte[]> inputRegisters,
            Map<Integer, IOException> errors
        ) {
            this.inputRegisters = inputRegisters;
            this.errors = errors;
        }

        @Override
        public synchronized boolean isConnected() {
            return connected;
        }

        @Override
        public synchronized void ensureConnected(String host, int port, long connectDelayMs) {
            connected = true;
        }

        @Override
        public synchronized byte[] readInputRegisters(int unitId, int startAddress, int quantity) throws IOException {
            IOException err = errors.get(startAddress);
            if (err != null) throw err;
            byte[] data = inputRegisters.get(startAddress + ":" + quantity);
            if (data == null) throw new IOException("Input register not mapped: " + startAddress);
            return data;
        }

        @Override
        public synchronized void close() {
            connected = false;
        }
    }

    private static byte[] int32Bytes(int value) {
        return new byte[]{
            (byte) ((value >>> 24) & 0xFF),
            (byte) ((value >>> 16) & 0xFF),
            (byte) ((value >>> 8) & 0xFF),
            (byte) (value & 0xFF)
        };
    }

    private static byte[] uint32Bytes(long value) {
        return new byte[]{
            (byte) ((value >>> 24) & 0xFF),
            (byte) ((value >>> 16) & 0xFF),
            (byte) ((value >>> 8) & 0xFF),
            (byte) (value & 0xFF)
        };
    }

    private static byte[] uint16Bytes(int value) {
        return new byte[]{
            (byte) ((value >>> 8) & 0xFF),
            (byte) (value & 0xFF)
        };
    }

    @Test
    public void testFetchSphHybridWithBatteryAndGridExportScaling() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(GrowattRegisters.REG_PV_TOTAL_POWER + ":2", uint32Bytes(48500L));
        regs.put(GrowattRegisters.REG_ACTIVE_POWER + ":2", uint32Bytes(42000L));
        regs.put(GrowattRegisters.REG_DAILY_YIELD + ":2", uint32Bytes(196L));
        regs.put(GrowattRegisters.REG_GRID_IMPORT + ":2", uint32Bytes(0L));
        regs.put(GrowattRegisters.REG_GRID_EXPORT + ":2", uint32Bytes(11000L));
        regs.put(GrowattRegisters.REG_BATTERY_SOC + ":1", uint16Bytes(72));
        regs.put(GrowattRegisters.REG_BATTERY_DISCHARGE + ":2", uint32Bytes(0L));
        regs.put(GrowattRegisters.REG_BATTERY_CHARGE + ":2", uint32Bytes(6500L));

        SolarTelemetry telemetry = new GrowattDataSource(
            "192.168.1.170", 502, GrowattRegisters.DEFAULT_UNIT_ID,
            new FakeModbusTcpClient(regs, new HashMap<>())
        ).fetchTelemetry();

        assertEquals(4850, telemetry.pvPowerW);
        assertEquals(4200, telemetry.activePowerW);
        assertEquals(1100, telemetry.gridPowerW);
        assertEquals(3100, telemetry.loadPowerW);
        assertEquals(19.6, telemetry.dailyYieldKWh, 0.01);
        assertEquals(650, telemetry.batteryPowerW);
        assertEquals(72.0, telemetry.batterySoc, 0.01);
        assertTrue(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
    }

    @Test
    public void testFallbackMeter1021AndBatteryDischargeAndStringOnlyProfile() throws Exception {
        Map<String, byte[]> fallbackMeterRegs = new HashMap<>();
        fallbackMeterRegs.put(GrowattRegisters.REG_PV_TOTAL_POWER + ":2", uint32Bytes(25000L));
        fallbackMeterRegs.put(GrowattRegisters.REG_ACTIVE_POWER + ":2", uint32Bytes(34000L));
        fallbackMeterRegs.put(GrowattRegisters.REG_DAILY_YIELD + ":2", uint32Bytes(148L));
        fallbackMeterRegs.put(GrowattRegisters.REG_METER_POWER + ":2", int32Bytes(-6000));
        fallbackMeterRegs.put(GrowattRegisters.REG_BATTERY_SOC + ":1", uint16Bytes(46));
        fallbackMeterRegs.put(GrowattRegisters.REG_BATTERY_DISCHARGE + ":2", uint32Bytes(9200L));
        fallbackMeterRegs.put(GrowattRegisters.REG_BATTERY_CHARGE + ":2", uint32Bytes(0L));

        Map<Integer, IOException> fallbackMeterErrors = new HashMap<>();
        fallbackMeterErrors.put(GrowattRegisters.REG_GRID_IMPORT, new ModbusPacket.ModbusException("No 3041 meter", 0x02));

        SolarTelemetry sphTelemetry = new GrowattDataSource(
            "192.168.1.171", 502, GrowattRegisters.DEFAULT_UNIT_ID,
            new FakeModbusTcpClient(fallbackMeterRegs, fallbackMeterErrors)
        ).fetchTelemetry();

        assertEquals(2500, sphTelemetry.pvPowerW);
        assertEquals(3400, sphTelemetry.activePowerW);
        assertEquals(-600, sphTelemetry.gridPowerW);
        assertEquals(4000, sphTelemetry.loadPowerW);
        assertEquals(14.8, sphTelemetry.dailyYieldKWh, 0.01);
        assertEquals(-920, sphTelemetry.batteryPowerW);
        assertEquals(46.0, sphTelemetry.batterySoc, 0.01);
        assertTrue(sphTelemetry.hasBattery);
        assertTrue(sphTelemetry.hasMeter);

        Map<String, byte[]> stringRegs = new HashMap<>();
        stringRegs.put(GrowattRegisters.REG_PV_TOTAL_POWER + ":2", uint32Bytes(36000L));
        stringRegs.put(GrowattRegisters.REG_ACTIVE_POWER + ":2", uint32Bytes(35000L));
        stringRegs.put(GrowattRegisters.REG_DAILY_YIELD + ":2", uint32Bytes(150L));

        Map<Integer, IOException> stringErrors = new HashMap<>();
        stringErrors.put(GrowattRegisters.REG_GRID_IMPORT, new ModbusPacket.ModbusException("No 3041", 0x02));
        stringErrors.put(GrowattRegisters.REG_METER_POWER, new ModbusPacket.ModbusException("No 1021", 0x02));
        stringErrors.put(GrowattRegisters.REG_BATTERY_SOC, new ModbusPacket.ModbusException("No Battery", 0x02));

        SolarTelemetry stringTelemetry = new GrowattDataSource(
            "192.168.1.172", 502, GrowattRegisters.DEFAULT_UNIT_ID,
            new FakeModbusTcpClient(stringRegs, stringErrors)
        ).fetchTelemetry();

        assertEquals(3600, stringTelemetry.pvPowerW);
        assertEquals(3500, stringTelemetry.activePowerW);
        assertEquals(0, stringTelemetry.gridPowerW);
        assertEquals(3500, stringTelemetry.loadPowerW);
        assertEquals(15.0, stringTelemetry.dailyYieldKWh, 0.01);
        assertEquals(0, stringTelemetry.batteryPowerW);
        assertEquals(0.0, stringTelemetry.batterySoc, 0.01);
        assertFalse(stringTelemetry.hasBattery);
        assertFalse(stringTelemetry.hasMeter);
    }

    @Test
    public void testBrandOrderFactoryAndMockSupport() throws Exception {
        InverterBrand[] brands = InverterBrand.values();
        int goodWeIdx = InverterBrand.GOODWE.ordinal();
        assertEquals(InverterBrand.GROWATT, brands[goodWeIdx + 1]);
        assertEquals("Growatt", InverterBrand.GROWATT.displayName);
        assertEquals(502, InverterBrand.GROWATT.defaultPort);
        assertEquals(1, GrowattRegisters.DEFAULT_UNIT_ID);

        assertEquals(InverterBrand.GROWATT, InverterBrand.fromKey("GROWATT"));
        assertEquals(InverterBrand.GROWATT, InverterBrand.fromKey("growatt_sph"));
        assertEquals(InverterBrand.GROWATT, InverterBrand.fromKey("growatt_min"));

        InverterDataSource liveSource = InverterDataSourceFactory.create(
            new AppSettings(
                InverterBrand.GROWATT, false, "192.168.1.170", 502, 1, 2, 1,
                SolplanetProtocol.AUTO, 5, false, "en",
                false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
            )
        );
        assertTrue(liveSource instanceof GrowattDataSource);
        assertEquals(InverterBrand.GROWATT, liveSource.getBrand());

        InverterDataSource mockSource = InverterDataSourceFactory.create(
            new AppSettings(
                InverterBrand.GROWATT, true, "", 502, 1, 2, 1,
                SolplanetProtocol.AUTO, 5, true, "en",
                false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
            )
        );
        assertTrue(mockSource instanceof MockDataSource);
        assertEquals(InverterBrand.GROWATT, mockSource.getBrand());
        SolarTelemetry mockTelemetry = mockSource.fetchTelemetry();
        assertTrue(mockTelemetry.isConnected);
        assertTrue(mockTelemetry.hasBattery);
        assertTrue(mockTelemetry.hasMeter);
        assertFalse(mockTelemetry.hasWallbox);
    }
}
