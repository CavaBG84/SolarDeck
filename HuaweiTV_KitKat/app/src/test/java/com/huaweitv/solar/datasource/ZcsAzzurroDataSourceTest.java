package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.ZcsAzzurroRegisters;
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

public class ZcsAzzurroDataSourceTest {

    private static class FakeModbusTcpClient extends ModbusTcpClient {
        private final Map<String, byte[]> holdingRegisters;
        private final Map<Integer, IOException> errors;
        private boolean connected = false;

        FakeModbusTcpClient(
            Map<String, byte[]> holdingRegisters,
            Map<Integer, IOException> errors
        ) {
            this.holdingRegisters = holdingRegisters;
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
        public synchronized byte[] readHoldingRegisters(int unitId, int startAddress, int quantity) throws IOException {
            IOException err = errors.get(startAddress);
            if (err != null) throw err;
            byte[] data = holdingRegisters.get(startAddress + ":" + quantity);
            if (data == null) throw new IOException("Holding register not mapped: " + startAddress);
            return data;
        }

        @Override
        public synchronized void close() {
            connected = false;
        }
    }

    private static byte[] int16Bytes(int value) {
        return new byte[]{
            (byte) ((value >>> 8) & 0xFF),
            (byte) (value & 0xFF)
        };
    }

    private static byte[] uint16Bytes(int value) {
        return int16Bytes(value);
    }

    private static byte[] uint32Bytes(long value) {
        return new byte[]{
            (byte) ((value >>> 24) & 0xFF),
            (byte) ((value >>> 16) & 0xFF),
            (byte) ((value >>> 8) & 0xFF),
            (byte) (value & 0xFF)
        };
    }

    @Test
    public void testFetchHydProfileWithBatteryAndMeter() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(ZcsAzzurroRegisters.REG_HYD_ACTIVE_POWER + ":1", int16Bytes(320));
        regs.put(ZcsAzzurroRegisters.REG_HYD_GRID_POWER + ":1", int16Bytes(-45));
        regs.put(ZcsAzzurroRegisters.REG_HYD_PV1_POWER + ":1", uint16Bytes(180));
        regs.put(ZcsAzzurroRegisters.REG_HYD_PV2_POWER + ":1", uint16Bytes(160));
        regs.put(ZcsAzzurroRegisters.REG_HYD_DAILY_YIELD + ":2", uint32Bytes(1525L));
        regs.put(ZcsAzzurroRegisters.REG_HYD_BATTERY_POWER + ":1", int16Bytes(75));
        regs.put(ZcsAzzurroRegisters.REG_HYD_BATTERY_SOC + ":1", uint16Bytes(82));

        FakeModbusTcpClient fakeClient = new FakeModbusTcpClient(regs, new HashMap<>());
        ZcsAzzurroDataSource dataSource = new ZcsAzzurroDataSource("192.168.1.120", 502, 1, fakeClient);
        SolarTelemetry telemetry = dataSource.fetchTelemetry();

        assertEquals(3400, telemetry.pvPowerW);
        assertEquals(3200, telemetry.activePowerW);
        assertEquals(-450, telemetry.gridPowerW);
        assertEquals(3650, telemetry.loadPowerW);
        assertEquals(15.25, telemetry.dailyYieldKWh, 0.001);
        assertEquals(750, telemetry.batteryPowerW);
        assertEquals(82.0, telemetry.batterySoc, 0.01);
        assertTrue(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
    }

    @Test
    public void testFetchHydProfileWithIsolatedBatteryErrorDegradesGracefully() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(ZcsAzzurroRegisters.REG_HYD_ACTIVE_POWER + ":1", int16Bytes(250));
        regs.put(ZcsAzzurroRegisters.REG_HYD_GRID_POWER + ":1", int16Bytes(50));
        regs.put(ZcsAzzurroRegisters.REG_HYD_PV1_POWER + ":1", uint16Bytes(260));
        regs.put(ZcsAzzurroRegisters.REG_HYD_PV2_POWER + ":1", uint16Bytes(0));
        regs.put(ZcsAzzurroRegisters.REG_HYD_DAILY_YIELD + ":2", uint32Bytes(1120L));

        Map<Integer, IOException> errors = new HashMap<>();
        errors.put(ZcsAzzurroRegisters.REG_HYD_BATTERY_POWER, new ModbusPacket.ModbusException("No BMS", 0x02));

        FakeModbusTcpClient fakeClient = new FakeModbusTcpClient(regs, errors);
        ZcsAzzurroDataSource dataSource = new ZcsAzzurroDataSource("192.168.1.120", 502, 1, fakeClient);
        SolarTelemetry telemetry = dataSource.fetchTelemetry();

        assertEquals(2600, telemetry.pvPowerW);
        assertEquals(2500, telemetry.activePowerW);
        assertEquals(500, telemetry.gridPowerW);
        assertEquals(2000, telemetry.loadPowerW);
        assertEquals(11.20, telemetry.dailyYieldKWh, 0.001);
        assertEquals(0, telemetry.batteryPowerW);
        assertEquals(0.0, telemetry.batterySoc, 0.01);
        assertFalse(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
    }

    @Test
    public void testFetchFallsBackToKtlOnHydAddressException() throws Exception {
        Map<Integer, IOException> errors = new HashMap<>();
        errors.put(ZcsAzzurroRegisters.REG_HYD_ACTIVE_POWER, new ModbusPacket.ModbusException("Illegal Data Address", 0x02));

        Map<String, byte[]> regs = new HashMap<>();
        regs.put(ZcsAzzurroRegisters.REG_KTL_PV1_POWER + ":1", uint16Bytes(120));
        regs.put(ZcsAzzurroRegisters.REG_KTL_PV2_POWER + ":1", uint16Bytes(110));
        regs.put(ZcsAzzurroRegisters.REG_KTL_ACTIVE_POWER + ":1", int16Bytes(215));
        regs.put(ZcsAzzurroRegisters.REG_KTL_DAILY_YIELD + ":1", uint16Bytes(980));

        FakeModbusTcpClient fakeClient = new FakeModbusTcpClient(regs, errors);
        ZcsAzzurroDataSource dataSource = new ZcsAzzurroDataSource("192.168.1.120", 502, 1, fakeClient);
        SolarTelemetry telemetry = dataSource.fetchTelemetry();

        assertEquals(2300, telemetry.pvPowerW);
        assertEquals(2150, telemetry.activePowerW);
        assertEquals(2150, telemetry.loadPowerW);
        assertEquals(9.80, telemetry.dailyYieldKWh, 0.001);
        assertFalse(telemetry.hasBattery);
        assertFalse(telemetry.hasMeter);
    }

    @Test
    public void testBrandOrderFactoryAndMockSupport() throws Exception {
        InverterBrand[] brands = InverterBrand.values();
        int solplanetIdx = InverterBrand.SOLPLANET.ordinal();
        assertEquals(InverterBrand.ZCS_AZZURRO, brands[solplanetIdx + 1]);
        assertEquals("ZCS Azzurro", InverterBrand.ZCS_AZZURRO.displayName);
        assertEquals(502, InverterBrand.ZCS_AZZURRO.defaultPort);

        assertEquals(InverterBrand.ZCS_AZZURRO, InverterBrand.fromKey("ZCS_AZZURRO"));
        assertEquals(InverterBrand.ZCS_AZZURRO, InverterBrand.fromKey("ZCS"));
        assertEquals(InverterBrand.ZCS_AZZURRO, InverterBrand.fromKey("zucchetti"));

        AppSettings liveSettings = new AppSettings(
            InverterBrand.ZCS_AZZURRO, false, "192.168.1.120", 502, 1, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource liveSource = InverterDataSourceFactory.create(liveSettings);
        assertTrue(liveSource instanceof ZcsAzzurroDataSource);
        assertEquals(InverterBrand.ZCS_AZZURRO, liveSource.getBrand());

        AppSettings mockSettings = new AppSettings(
            InverterBrand.ZCS_AZZURRO, true, "", 502, 1, 2, 1,
            SolplanetProtocol.AUTO, 10, true, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource mockSource = InverterDataSourceFactory.create(mockSettings);
        assertTrue(mockSource instanceof MockDataSource);
        assertEquals(InverterBrand.ZCS_AZZURRO, mockSource.getBrand());
        SolarTelemetry mockTelemetry = mockSource.fetchTelemetry();
        assertTrue(mockTelemetry.isConnected);
        assertTrue(mockTelemetry.hasBattery);
        assertTrue(mockTelemetry.hasMeter);
        assertFalse(mockTelemetry.hasWallbox);
    }
}
