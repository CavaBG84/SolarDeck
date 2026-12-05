package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.GoodWeRegisters;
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

public class GoodWeDataSourceTest {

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
    public void testFetchEtHybridWithBatteryAndMeter() throws Exception {
        Map<String, byte[]> chargingRegs = new HashMap<>();
        chargingRegs.put(GoodWeRegisters.REG_ACTIVE_POWER + ":2", int32Bytes(4500));
        chargingRegs.put(GoodWeRegisters.REG_PV1_POWER + ":2", uint32Bytes(2800L));
        chargingRegs.put(GoodWeRegisters.REG_PV2_POWER + ":2", uint32Bytes(2400L));
        chargingRegs.put(GoodWeRegisters.REG_PV3_POWER + ":2", uint32Bytes(GoodWeRegisters.NAN_U32));
        chargingRegs.put(GoodWeRegisters.REG_PV4_POWER + ":2", uint32Bytes(GoodWeRegisters.NAN_U32));
        chargingRegs.put(GoodWeRegisters.REG_GRID_POWER + ":2", int32Bytes(1200));
        chargingRegs.put(GoodWeRegisters.REG_DAILY_YIELD + ":2", uint32Bytes(184L));
        chargingRegs.put(GoodWeRegisters.REG_BATTERY_POWER + ":2", int32Bytes(-700));
        chargingRegs.put(GoodWeRegisters.REG_BATTERY_SOC + ":1", uint16Bytes(68));

        SolarTelemetry charging = new GoodWeDataSource(
            "192.168.1.160", 502, GoodWeRegisters.DEFAULT_UNIT_ID,
            new FakeModbusTcpClient(chargingRegs, new HashMap<>())
        ).fetchTelemetry();

        assertEquals(5200, charging.pvPowerW);
        assertEquals(4500, charging.activePowerW);
        assertEquals(1200, charging.gridPowerW);
        assertEquals(3300, charging.loadPowerW);
        assertEquals(18.4, charging.dailyYieldKWh, 0.01);
        assertEquals(700, charging.batteryPowerW);
        assertEquals(68.0, charging.batterySoc, 0.01);
        assertTrue(charging.hasBattery);
        assertTrue(charging.hasMeter);

        Map<String, byte[]> dischargingRegs = new HashMap<>();
        dischargingRegs.put(GoodWeRegisters.REG_ACTIVE_POWER + ":2", int32Bytes(3000));
        dischargingRegs.put(GoodWeRegisters.REG_PV1_POWER + ":2", uint32Bytes(1900L));
        dischargingRegs.put(GoodWeRegisters.REG_GRID_POWER + ":2", int32Bytes(-450));
        dischargingRegs.put(GoodWeRegisters.REG_DAILY_YIELD + ":2", uint32Bytes(125L));
        dischargingRegs.put(GoodWeRegisters.REG_BATTERY_POWER + ":2", int32Bytes(1150));
        dischargingRegs.put(GoodWeRegisters.REG_BATTERY_SOC + ":1", uint16Bytes(42));

        SolarTelemetry discharging = new GoodWeDataSource(
            "192.168.1.160", 502, GoodWeRegisters.DEFAULT_UNIT_ID,
            new FakeModbusTcpClient(dischargingRegs, new HashMap<>())
        ).fetchTelemetry();

        assertEquals(1900, discharging.pvPowerW);
        assertEquals(3000, discharging.activePowerW);
        assertEquals(-450, discharging.gridPowerW);
        assertEquals(3450, discharging.loadPowerW);
        assertEquals(-1150, discharging.batteryPowerW);
        assertEquals(42.0, discharging.batterySoc, 0.01);
        assertTrue(discharging.hasBattery);
        assertTrue(discharging.hasMeter);
    }

    @Test
    public void testFetchDnsStringAndIsolatedBatteryError() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(GoodWeRegisters.REG_ACTIVE_POWER + ":2", int32Bytes(3400));
        regs.put(GoodWeRegisters.REG_PV1_POWER + ":2", uint32Bytes(3600L));
        regs.put(GoodWeRegisters.REG_DAILY_YIELD + ":2", uint32Bytes(142L));

        Map<Integer, IOException> errors = new HashMap<>();
        errors.put(GoodWeRegisters.REG_GRID_POWER, new ModbusPacket.ModbusException("No Meter", 0x02));
        errors.put(GoodWeRegisters.REG_BATTERY_POWER, new ModbusPacket.ModbusException("No Battery", 0x02));

        SolarTelemetry telemetry = new GoodWeDataSource(
            "192.168.1.161", 502, GoodWeRegisters.DEFAULT_UNIT_ID,
            new FakeModbusTcpClient(regs, errors)
        ).fetchTelemetry();

        assertEquals(3600, telemetry.pvPowerW);
        assertEquals(3400, telemetry.activePowerW);
        assertEquals(0, telemetry.gridPowerW);
        assertEquals(3400, telemetry.loadPowerW);
        assertEquals(14.2, telemetry.dailyYieldKWh, 0.01);
        assertEquals(0, telemetry.batteryPowerW);
        assertEquals(0.0, telemetry.batterySoc, 0.01);
        assertFalse(telemetry.hasBattery);
        assertFalse(telemetry.hasMeter);
    }

    @Test
    public void testBrandOrderDefaultUnitId247FactoryAndMockSupport() throws Exception {
        InverterBrand[] brands = InverterBrand.values();
        int seIdx = InverterBrand.SOLAREDGE.ordinal();
        assertEquals(InverterBrand.GOODWE, brands[seIdx + 1]);
        assertEquals("GoodWe", InverterBrand.GOODWE.displayName);
        assertEquals(502, InverterBrand.GOODWE.defaultPort);
        assertEquals(247, GoodWeRegisters.DEFAULT_UNIT_ID);

        assertEquals(InverterBrand.GOODWE, InverterBrand.fromKey("GOODWE"));
        assertEquals(InverterBrand.GOODWE, InverterBrand.fromKey("goodwe_et"));
        assertEquals(InverterBrand.GOODWE, InverterBrand.fromKey("goodwe_modbus"));

        InverterDataSource liveSource = InverterDataSourceFactory.create(
            new AppSettings(
                InverterBrand.GOODWE, false, "192.168.1.160", 502, 247, 2, 1,
                SolplanetProtocol.AUTO, 5, false, "en",
                false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
            )
        );
        assertTrue(liveSource instanceof GoodWeDataSource);
        assertEquals(InverterBrand.GOODWE, liveSource.getBrand());

        InverterDataSource mockSource = InverterDataSourceFactory.create(
            new AppSettings(
                InverterBrand.GOODWE, true, "", 502, 247, 2, 1,
                SolplanetProtocol.AUTO, 5, true, "en",
                false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
            )
        );
        assertTrue(mockSource instanceof MockDataSource);
        assertEquals(InverterBrand.GOODWE, mockSource.getBrand());
        SolarTelemetry mockTelemetry = mockSource.fetchTelemetry();
        assertTrue(mockTelemetry.isConnected);
        assertTrue(mockTelemetry.hasBattery);
        assertTrue(mockTelemetry.hasMeter);
        assertFalse(mockTelemetry.hasWallbox);
    }
}
