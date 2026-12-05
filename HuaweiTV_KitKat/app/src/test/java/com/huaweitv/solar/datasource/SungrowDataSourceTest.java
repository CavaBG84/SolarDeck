package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.SungrowRegisters;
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

public class SungrowDataSourceTest {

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

    private static byte[] int16Bytes(int value) {
        return new byte[]{
            (byte) ((value >>> 8) & 0xFF),
            (byte) (value & 0xFF)
        };
    }

    private static byte[] uint16Bytes(int value) {
        return int16Bytes(value);
    }

    private static byte[] int32WordSwappedBytes(int value) {
        int low = value & 0xFFFF;
        int high = (value >>> 16) & 0xFFFF;
        byte[] loBytes = uint16Bytes(low);
        byte[] hiBytes = uint16Bytes(high);
        return new byte[]{loBytes[0], loBytes[1], hiBytes[0], hiBytes[1]};
    }

    private static byte[] uint32WordSwappedBytes(long value) {
        int low = (int) (value & 0xFFFFL);
        int high = (int) ((value >>> 16) & 0xFFFFL);
        byte[] loBytes = uint16Bytes(low);
        byte[] hiBytes = uint16Bytes(high);
        return new byte[]{loBytes[0], loBytes[1], hiBytes[0], hiBytes[1]};
    }

    @Test
    public void testFetchHybridShWithBatteryAndWordSwapped32BitRegisters() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(SungrowRegisters.REG_PV_POWER + ":2", uint32WordSwappedBytes(70000L));
        regs.put(SungrowRegisters.REG_DAILY_YIELD + ":1", uint16Bytes(184));
        regs.put(SungrowRegisters.REG_HYBRID_ACTIVE_POWER + ":2", int32WordSwappedBytes(3450));
        regs.put(SungrowRegisters.REG_HYBRID_GRID_POWER + ":2", int32WordSwappedBytes(-650));
        regs.put(SungrowRegisters.REG_BATTERY_POWER + ":1", int16Bytes(950));
        regs.put(SungrowRegisters.REG_BATTERY_SOC + ":1", uint16Bytes(765));

        FakeModbusTcpClient fakeClient = new FakeModbusTcpClient(regs, new HashMap<>());
        SungrowDataSource dataSource = new SungrowDataSource("192.168.1.130", 502, 1, fakeClient);
        SolarTelemetry telemetry = dataSource.fetchTelemetry();

        assertEquals(70000, telemetry.pvPowerW);
        assertEquals(18.4, telemetry.dailyYieldKWh, 0.001);
        assertEquals(3450, telemetry.activePowerW);
        assertEquals(-650, telemetry.gridPowerW);
        assertEquals(4100, telemetry.loadPowerW);
        assertEquals(950, telemetry.batteryPowerW);
        assertEquals(76.5, telemetry.batterySoc, 0.01);
        assertTrue(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
    }

    @Test
    public void testFetchHybridShNegativeBatteryDischargeAndIsolatedError() throws Exception {
        Map<String, byte[]> dischRegs = new HashMap<>();
        dischRegs.put(SungrowRegisters.REG_PV_POWER + ":2", uint32WordSwappedBytes(1400L));
        dischRegs.put(SungrowRegisters.REG_DAILY_YIELD + ":1", uint16Bytes(95));
        dischRegs.put(SungrowRegisters.REG_HYBRID_ACTIVE_POWER + ":2", int32WordSwappedBytes(2200));
        dischRegs.put(SungrowRegisters.REG_HYBRID_GRID_POWER + ":2", int32WordSwappedBytes(100));
        dischRegs.put(SungrowRegisters.REG_BATTERY_POWER + ":1", int16Bytes(-800));
        dischRegs.put(SungrowRegisters.REG_BATTERY_SOC + ":1", uint16Bytes(420));

        SolarTelemetry discharging = new SungrowDataSource(
            "192.168.1.130", 502, 1, new FakeModbusTcpClient(dischRegs, new HashMap<>())
        ).fetchTelemetry();
        assertEquals(-800, discharging.batteryPowerW);
        assertEquals(42.0, discharging.batterySoc, 0.01);
        assertEquals(2100, discharging.loadPowerW);
        assertTrue(discharging.hasBattery);

        Map<String, byte[]> noBatRegs = new HashMap<>();
        noBatRegs.put(SungrowRegisters.REG_PV_POWER + ":2", uint32WordSwappedBytes(2600L));
        noBatRegs.put(SungrowRegisters.REG_DAILY_YIELD + ":1", uint16Bytes(112));
        noBatRegs.put(SungrowRegisters.REG_HYBRID_ACTIVE_POWER + ":2", int32WordSwappedBytes(2500));
        noBatRegs.put(SungrowRegisters.REG_HYBRID_GRID_POWER + ":2", int32WordSwappedBytes(500));

        Map<Integer, IOException> errors = new HashMap<>();
        errors.put(SungrowRegisters.REG_BATTERY_POWER, new ModbusPacket.ModbusException("No BMS", 0x02));

        SolarTelemetry noBat = new SungrowDataSource(
            "192.168.1.130", 502, 1, new FakeModbusTcpClient(noBatRegs, errors)
        ).fetchTelemetry();
        assertEquals(2600, noBat.pvPowerW);
        assertEquals(2500, noBat.activePowerW);
        assertEquals(500, noBat.gridPowerW);
        assertEquals(2000, noBat.loadPowerW);
        assertEquals(0, noBat.batteryPowerW);
        assertEquals(0.0, noBat.batterySoc, 0.01);
        assertFalse(noBat.hasBattery);
        assertTrue(noBat.hasMeter);
    }

    @Test
    public void testFetchFallsBackToStringSgActiveAndGridPower() throws Exception {
        Map<Integer, IOException> errors = new HashMap<>();
        errors.put(SungrowRegisters.REG_HYBRID_ACTIVE_POWER, new ModbusPacket.ModbusException("Illegal Data Address", 0x02));
        errors.put(SungrowRegisters.REG_HYBRID_GRID_POWER, new ModbusPacket.ModbusException("Illegal Data Address", 0x02));
        errors.put(SungrowRegisters.REG_BATTERY_POWER, new ModbusPacket.ModbusException("Illegal Data Address", 0x02));

        Map<String, byte[]> regs = new HashMap<>();
        regs.put(SungrowRegisters.REG_PV_POWER + ":2", uint32WordSwappedBytes(5620L));
        regs.put(SungrowRegisters.REG_DAILY_YIELD + ":1", uint16Bytes(246));
        regs.put(SungrowRegisters.REG_STRING_ACTIVE_POWER + ":2", int32WordSwappedBytes(5400));
        regs.put(SungrowRegisters.REG_STRING_GRID_POWER + ":2", int32WordSwappedBytes(1200));

        FakeModbusTcpClient fakeClient = new FakeModbusTcpClient(regs, errors);
        SungrowDataSource dataSource = new SungrowDataSource("192.168.1.130", 502, 1, fakeClient);
        SolarTelemetry telemetry = dataSource.fetchTelemetry();

        assertEquals(5620, telemetry.pvPowerW);
        assertEquals(5400, telemetry.activePowerW);
        assertEquals(1200, telemetry.gridPowerW);
        assertEquals(4200, telemetry.loadPowerW);
        assertEquals(24.6, telemetry.dailyYieldKWh, 0.001);
        assertFalse(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
    }

    @Test
    public void testBrandOrderFactoryAndMockSupport() throws Exception {
        InverterBrand[] brands = InverterBrand.values();
        int zcsIdx = InverterBrand.ZCS_AZZURRO.ordinal();
        assertEquals(InverterBrand.SUNGROW, brands[zcsIdx + 1]);
        assertEquals("Sungrow", InverterBrand.SUNGROW.displayName);
        assertEquals(502, InverterBrand.SUNGROW.defaultPort);

        assertEquals(InverterBrand.SUNGROW, InverterBrand.fromKey("SUNGROW"));
        assertEquals(InverterBrand.SUNGROW, InverterBrand.fromKey("sungrow_sh"));
        assertEquals(InverterBrand.SUNGROW, InverterBrand.fromKey("winet"));

        AppSettings liveSettings = new AppSettings(
            InverterBrand.SUNGROW, false, "192.168.1.130", 502, 1, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource liveSource = InverterDataSourceFactory.create(liveSettings);
        assertTrue(liveSource instanceof SungrowDataSource);
        assertEquals(InverterBrand.SUNGROW, liveSource.getBrand());

        AppSettings mockSettings = new AppSettings(
            InverterBrand.SUNGROW, true, "", 502, 1, 2, 1,
            SolplanetProtocol.AUTO, 10, true, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource mockSource = InverterDataSourceFactory.create(mockSettings);
        assertTrue(mockSource instanceof MockDataSource);
        assertEquals(InverterBrand.SUNGROW, mockSource.getBrand());
        SolarTelemetry mockTelemetry = mockSource.fetchTelemetry();
        assertTrue(mockTelemetry.isConnected);
        assertTrue(mockTelemetry.hasBattery);
        assertTrue(mockTelemetry.hasMeter);
        assertFalse(mockTelemetry.hasWallbox);
    }
}
