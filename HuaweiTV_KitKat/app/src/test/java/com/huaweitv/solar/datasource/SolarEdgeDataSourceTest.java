package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.SolarEdgeRegisters;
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

public class SolarEdgeDataSourceTest {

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

    private static byte[] sunSpecScaledBytes(int raw, int sf) {
        byte[] a = int16Bytes(raw);
        byte[] b = int16Bytes(sf);
        return new byte[]{a[0], a[1], b[0], b[1]};
    }

    private static byte[] meterBlockBytes(int powerRaw, int sf) {
        byte[] p = int16Bytes(powerRaw);
        byte[] s = int16Bytes(sf);
        return new byte[]{p[0], p[1], 0, 0, 0, 0, 0, 0, s[0], s[1]};
    }

    private static byte[] float32WordSwappedBytes(float value) {
        int bits = Float.floatToIntBits(value);
        int low = bits & 0xFFFF;
        int high = (bits >>> 16) & 0xFFFF;
        byte[] loBytes = int16Bytes(low);
        byte[] hiBytes = int16Bytes(high);
        return new byte[]{loBytes[0], loBytes[1], hiBytes[0], hiBytes[1]};
    }

    @Test
    public void testFetchSunSpecWithMeterAndStorEdgeChargingBattery() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(SolarEdgeRegisters.REG_AC_POWER + ":2", sunSpecScaledBytes(350, 1));
        regs.put(SolarEdgeRegisters.REG_DC_POWER + ":2", sunSpecScaledBytes(420, 1));
        regs.put(SolarEdgeRegisters.REG_METER_AC_POWER + ":" + SolarEdgeRegisters.REG_METER_AC_POWER_QTY, meterBlockBytes(-60, 1));
        regs.put(SolarEdgeRegisters.REG_STOREDGE_BATTERY_POWER + ":2", float32WordSwappedBytes(1250.4f));
        regs.put(SolarEdgeRegisters.REG_STOREDGE_BATTERY_SOC + ":2", float32WordSwappedBytes(74.5f));

        SolarTelemetry telemetry = new SolarEdgeDataSource(
            "192.168.1.150", 1502, 1, new FakeModbusTcpClient(regs, new HashMap<>())
        ).fetchTelemetry();

        assertEquals(4200, telemetry.pvPowerW);
        assertEquals(3500, telemetry.activePowerW);
        assertEquals(-600, telemetry.gridPowerW);
        assertEquals(4100, telemetry.loadPowerW);
        assertEquals(1250, telemetry.batteryPowerW);
        assertEquals(74.5, telemetry.batterySoc, 0.01);
        assertTrue(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
    }

    @Test
    public void testFetchStorEdgeDischargingAndIsolatedFailure() throws Exception {
        Map<String, byte[]> dischRegs = new HashMap<>();
        dischRegs.put(SolarEdgeRegisters.REG_AC_POWER + ":2", sunSpecScaledBytes(2900, 0));
        dischRegs.put(SolarEdgeRegisters.REG_DC_POWER + ":2", sunSpecScaledBytes(2000, 0));
        dischRegs.put(SolarEdgeRegisters.REG_METER_AC_POWER + ":" + SolarEdgeRegisters.REG_METER_AC_POWER_QTY, meterBlockBytes(150, 1));
        dischRegs.put(SolarEdgeRegisters.REG_STOREDGE_BATTERY_POWER + ":2", float32WordSwappedBytes(-900.2f));
        dischRegs.put(SolarEdgeRegisters.REG_STOREDGE_BATTERY_SOC + ":2", float32WordSwappedBytes(38.0f));

        SolarTelemetry discharging = new SolarEdgeDataSource(
            "192.168.1.150", 1502, 1, new FakeModbusTcpClient(dischRegs, new HashMap<>())
        ).fetchTelemetry();
        assertEquals(2000, discharging.pvPowerW);
        assertEquals(2900, discharging.activePowerW);
        assertEquals(1500, discharging.gridPowerW);
        assertEquals(1400, discharging.loadPowerW);
        assertEquals(-900, discharging.batteryPowerW);
        assertEquals(38.0, discharging.batterySoc, 0.01);
        assertTrue(discharging.hasBattery);
        assertTrue(discharging.hasMeter);

        Map<String, byte[]> pvRegs = new HashMap<>();
        pvRegs.put(SolarEdgeRegisters.REG_AC_POWER + ":2", sunSpecScaledBytes(310, 1));
        pvRegs.put(SolarEdgeRegisters.REG_DC_POWER + ":2", sunSpecScaledBytes(320, 1));

        Map<Integer, IOException> errors = new HashMap<>();
        errors.put(SolarEdgeRegisters.REG_METER_AC_POWER, new ModbusPacket.ModbusException("No Meter", 0x02));
        errors.put(SolarEdgeRegisters.REG_STOREDGE_BATTERY_POWER, new ModbusPacket.ModbusException("No StorEdge", 0x02));

        SolarTelemetry pvOnly = new SolarEdgeDataSource(
            "192.168.1.150", 1502, 1, new FakeModbusTcpClient(pvRegs, errors)
        ).fetchTelemetry();
        assertEquals(3200, pvOnly.pvPowerW);
        assertEquals(3100, pvOnly.activePowerW);
        assertEquals(3100, pvOnly.loadPowerW);
        assertFalse(pvOnly.hasBattery);
        assertFalse(pvOnly.hasMeter);
    }

    @Test
    public void testBrandOrderFactoryAndMockSupport() throws Exception {
        InverterBrand[] brands = InverterBrand.values();
        int smaIdx = InverterBrand.SMA.ordinal();
        assertEquals(InverterBrand.SOLAREDGE, brands[smaIdx + 1]);
        assertEquals("SolarEdge", InverterBrand.SOLAREDGE.displayName);
        assertEquals(1502, InverterBrand.SOLAREDGE.defaultPort);

        assertEquals(InverterBrand.SOLAREDGE, InverterBrand.fromKey("SOLAREDGE"));
        assertEquals(InverterBrand.SOLAREDGE, InverterBrand.fromKey("storedge"));
        assertEquals(InverterBrand.SOLAREDGE, InverterBrand.fromKey("se"));

        AppSettings liveSettings = new AppSettings(
            InverterBrand.SOLAREDGE, false, "192.168.1.150", 1502, 1, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource liveSource = InverterDataSourceFactory.create(liveSettings);
        assertTrue(liveSource instanceof SolarEdgeDataSource);
        assertEquals(InverterBrand.SOLAREDGE, liveSource.getBrand());

        AppSettings mockSettings = new AppSettings(
            InverterBrand.SOLAREDGE, true, "", 1502, 1, 2, 1,
            SolplanetProtocol.AUTO, 10, true, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource mockSource = InverterDataSourceFactory.create(mockSettings);
        assertTrue(mockSource instanceof MockDataSource);
        assertEquals(InverterBrand.SOLAREDGE, mockSource.getBrand());
        SolarTelemetry mockTelemetry = mockSource.fetchTelemetry();
        assertTrue(mockTelemetry.isConnected);
        assertTrue(mockTelemetry.hasBattery);
        assertTrue(mockTelemetry.hasMeter);
        assertFalse(mockTelemetry.hasWallbox);
    }
}
