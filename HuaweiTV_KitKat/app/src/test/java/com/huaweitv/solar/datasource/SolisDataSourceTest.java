package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.SolisRegisters;
import com.huaweitv.solar.model.AppSettings;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.ShellyGen;
import com.huaweitv.solar.model.SolarTelemetry;
import com.huaweitv.solar.model.SolplanetProtocol;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class SolisDataSourceTest {

    private static class FakeModbusTcpClient extends ModbusTcpClient {
        private final Map<String, byte[]> inputRegisters;
        private final Map<Integer, IOException> errors;
        private boolean connected = false;
        final List<Integer> queriedAddresses = new ArrayList<>();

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
            queriedAddresses.add(startAddress);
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
    public void testFetchHybridRhiS6WithBatteryDirAndMeter() throws Exception {
        Map<String, byte[]> chargingRegs = new HashMap<>();
        chargingRegs.put(SolisRegisters.REG_HYBRID_PV_POWER + ":2", uint32Bytes(5400L));
        chargingRegs.put(SolisRegisters.REG_HYBRID_ACTIVE_POWER + ":2", int32Bytes(4100));
        chargingRegs.put(SolisRegisters.REG_HYBRID_DAILY_YIELD + ":1", uint16Bytes(214));
        chargingRegs.put(SolisRegisters.REG_HYBRID_GRID_POWER + ":2", int32Bytes(1350));
        chargingRegs.put(SolisRegisters.REG_HYBRID_BATTERY_DIR + ":1", uint16Bytes(0));
        chargingRegs.put(SolisRegisters.REG_HYBRID_BATTERY_SOC + ":1", uint16Bytes(81));
        chargingRegs.put(SolisRegisters.REG_HYBRID_BATTERY_POWER + ":2", uint32Bytes(1200L));

        SolarTelemetry charging = new SolisDataSource(
            "192.168.1.180", 502, SolisRegisters.DEFAULT_UNIT_ID,
            new FakeModbusTcpClient(chargingRegs, new HashMap<>())
        ).fetchTelemetry();

        assertEquals(5400, charging.pvPowerW);
        assertEquals(4100, charging.activePowerW);
        assertEquals(1350, charging.gridPowerW);
        assertEquals(2750, charging.loadPowerW);
        assertEquals(21.4, charging.dailyYieldKWh, 0.01);
        assertEquals(1200, charging.batteryPowerW);
        assertEquals(81.0, charging.batterySoc, 0.01);
        assertTrue(charging.hasBattery);
        assertTrue(charging.hasMeter);

        Map<String, byte[]> dischargingRegs = new HashMap<>();
        dischargingRegs.put(SolisRegisters.REG_HYBRID_PV_POWER + ":2", uint32Bytes(2100L));
        dischargingRegs.put(SolisRegisters.REG_HYBRID_ACTIVE_POWER + ":2", int32Bytes(3200));
        dischargingRegs.put(SolisRegisters.REG_HYBRID_DAILY_YIELD + ":1", uint16Bytes(112));
        dischargingRegs.put(SolisRegisters.REG_HYBRID_GRID_POWER + ":2", int32Bytes(-550));
        dischargingRegs.put(SolisRegisters.REG_HYBRID_BATTERY_DIR + ":1", uint16Bytes(1));
        dischargingRegs.put(SolisRegisters.REG_HYBRID_BATTERY_SOC + ":1", uint16Bytes(39));
        dischargingRegs.put(SolisRegisters.REG_HYBRID_BATTERY_POWER + ":2", uint32Bytes(950L));

        SolarTelemetry discharging = new SolisDataSource(
            "192.168.1.180", 502, SolisRegisters.DEFAULT_UNIT_ID,
            new FakeModbusTcpClient(dischargingRegs, new HashMap<>())
        ).fetchTelemetry();

        assertEquals(2100, discharging.pvPowerW);
        assertEquals(3200, discharging.activePowerW);
        assertEquals(-550, discharging.gridPowerW);
        assertEquals(3750, discharging.loadPowerW);
        assertEquals(-950, discharging.batteryPowerW);
        assertEquals(39.0, discharging.batterySoc, 0.01);
        assertTrue(discharging.hasBattery);
        assertTrue(discharging.hasMeter);
    }

    @Test
    public void testFallbackToStringS5S6OnModbusException() throws Exception {
        Map<String, byte[]> stringRegs = new HashMap<>();
        stringRegs.put(SolisRegisters.REG_STRING_ACTIVE_POWER + ":2", uint32Bytes(3800L));
        stringRegs.put(SolisRegisters.REG_STRING_PV_POWER + ":2", uint32Bytes(3950L));
        stringRegs.put(SolisRegisters.REG_STRING_DAILY_YIELD + ":1", uint16Bytes(167));

        Map<Integer, IOException> stringErrors = new HashMap<>();
        stringErrors.put(SolisRegisters.REG_HYBRID_PV_POWER, new ModbusPacket.ModbusException("Illegal 33057", 0x02));

        FakeModbusTcpClient stringClient = new FakeModbusTcpClient(stringRegs, stringErrors);
        SolisDataSource source = new SolisDataSource(
            "192.168.1.181", 502, SolisRegisters.DEFAULT_UNIT_ID, stringClient
        );
        SolarTelemetry first = source.fetchTelemetry();

        assertEquals(3950, first.pvPowerW);
        assertEquals(3800, first.activePowerW);
        assertEquals(0, first.gridPowerW);
        assertEquals(3800, first.loadPowerW);
        assertEquals(16.7, first.dailyYieldKWh, 0.01);
        assertEquals(0, first.batteryPowerW);
        assertEquals(0.0, first.batterySoc, 0.01);
        assertFalse(first.hasBattery);
        assertFalse(first.hasMeter);

        stringClient.queriedAddresses.clear();
        source.fetchTelemetry();
        assertFalse(stringClient.queriedAddresses.contains(SolisRegisters.REG_HYBRID_PV_POWER));
        assertTrue(stringClient.queriedAddresses.contains(SolisRegisters.REG_STRING_ACTIVE_POWER));
    }

    @Test
    public void testBrandOrderFactoryAndMockSupport() throws Exception {
        InverterBrand[] brands = InverterBrand.values();
        int growattIdx = InverterBrand.GROWATT.ordinal();
        assertEquals(InverterBrand.SOLIS, brands[growattIdx + 1]);
        assertEquals("Solis", InverterBrand.SOLIS.displayName);
        assertEquals(502, InverterBrand.SOLIS.defaultPort);
        assertEquals(1, SolisRegisters.DEFAULT_UNIT_ID);

        assertEquals(InverterBrand.SOLIS, InverterBrand.fromKey("SOLIS"));
        assertEquals(InverterBrand.SOLIS, InverterBrand.fromKey("ginlong"));
        assertEquals(InverterBrand.SOLIS, InverterBrand.fromKey("solis_rhi"));

        InverterDataSource liveSource = InverterDataSourceFactory.create(
            new AppSettings(
                InverterBrand.SOLIS, false, "192.168.1.180", 502, 1, 2, 1,
                SolplanetProtocol.AUTO, 5, false, "en",
                false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
            )
        );
        assertTrue(liveSource instanceof SolisDataSource);
        assertEquals(InverterBrand.SOLIS, liveSource.getBrand());

        InverterDataSource mockSource = InverterDataSourceFactory.create(
            new AppSettings(
                InverterBrand.SOLIS, true, "", 502, 1, 2, 1,
                SolplanetProtocol.AUTO, 5, true, "en",
                false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
            )
        );
        assertTrue(mockSource instanceof MockDataSource);
        assertEquals(InverterBrand.SOLIS, mockSource.getBrand());
        SolarTelemetry mockTelemetry = mockSource.fetchTelemetry();
        assertTrue(mockTelemetry.isConnected);
        assertTrue(mockTelemetry.hasBattery);
        assertTrue(mockTelemetry.hasMeter);
        assertFalse(mockTelemetry.hasWallbox);
    }
}
