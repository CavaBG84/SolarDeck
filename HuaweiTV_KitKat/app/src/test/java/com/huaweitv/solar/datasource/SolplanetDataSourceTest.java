package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.SolplanetRegisters;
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

public class SolplanetDataSourceTest {

    private static class FakeSolplanetModbusClient extends ModbusTcpClient {
        private final Map<String, byte[]> inputRegisters;
        private final Map<String, byte[]> holdingRegisters;
        private final Map<Integer, IOException> errors;
        private boolean connected = false;

        FakeSolplanetModbusClient(
            Map<String, byte[]> inputRegisters,
            Map<String, byte[]> holdingRegisters,
            Map<Integer, IOException> errors
        ) {
            this.inputRegisters = inputRegisters;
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
        public synchronized byte[] readInputRegisters(int unitId, int startAddress, int quantity) throws IOException {
            IOException err = errors.get(startAddress);
            if (err != null) throw err;
            byte[] data = inputRegisters.get(startAddress + ":" + quantity);
            if (data == null) throw new IOException("Input register not mapped: " + startAddress);
            return data;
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

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    @Test
    public void testFetchViaAisweiModbusWithHybridBatteryAndMeter() throws Exception {
        Map<String, byte[]> inputRegs = new HashMap<>();
        inputRegs.put(SolplanetRegisters.REG_AISWEI_DAILY_YIELD + ":2", uint32Bytes(145L));
        inputRegs.put(SolplanetRegisters.REG_AISWEI_ACTIVE_POWER + ":2", int32Bytes(3200));
        inputRegs.put(SolplanetRegisters.REG_AISWEI_METER_POWER + ":2", int32Bytes(1200));
        inputRegs.put(SolplanetRegisters.REG_AISWEI_BATTERY_POWER + ":2", int32Bytes(900));
        inputRegs.put(SolplanetRegisters.REG_AISWEI_BATTERY_SOC + ":1", uint16Bytes(76));

        FakeSolplanetModbusClient fakeClient = new FakeSolplanetModbusClient(inputRegs, new HashMap<>(), new HashMap<>());
        SolplanetDataSource dataSource = new SolplanetDataSource("192.168.1.90", 502, 3, SolplanetProtocol.MODBUS_TCP, fakeClient);
        SolarTelemetry telemetry = dataSource.fetchTelemetry();

        assertEquals(3200, telemetry.pvPowerW);
        assertEquals(3200, telemetry.activePowerW);
        assertEquals(14.5, telemetry.dailyYieldKWh, 0.001);
        assertEquals(1200, telemetry.gridPowerW);
        assertEquals(2000, telemetry.loadPowerW);
        assertEquals(76.0, telemetry.batterySoc, 0.01);
        assertEquals(900, telemetry.batteryPowerW);
        assertTrue(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
    }

    @Test
    public void testFetchViaSunSpecModbusFallback() throws Exception {
        Map<Integer, IOException> errors = new HashMap<>();
        errors.put(SolplanetRegisters.REG_AISWEI_DAILY_YIELD, new ModbusPacket.ModbusException("Unsupported", 0x02));

        Map<String, byte[]> holdingRegs = new HashMap<>();
        holdingRegs.put(SolplanetRegisters.REG_SUNSPEC_MAGIC + ":2", uint32Bytes(SolplanetRegisters.SUNSPEC_MAGIC_VALUE));
        holdingRegs.put(SolplanetRegisters.REG_SUNSPEC_AC_POWER + ":2", concat(uint16Bytes(250), uint16Bytes(1)));
        holdingRegs.put(SolplanetRegisters.REG_SUNSPEC_DC_POWER + ":2", concat(uint16Bytes(265), uint16Bytes(1)));

        FakeSolplanetModbusClient fakeClient = new FakeSolplanetModbusClient(new HashMap<>(), holdingRegs, errors);
        SolplanetDataSource dataSource = new SolplanetDataSource("192.168.1.90", 502, 1, SolplanetProtocol.MODBUS_TCP, fakeClient);
        SolarTelemetry telemetry = dataSource.fetchTelemetry();

        assertEquals(2650, telemetry.pvPowerW);
        assertEquals(2500, telemetry.activePowerW);
        assertEquals(2500, telemetry.loadPowerW);
        assertFalse(telemetry.hasBattery);
        assertFalse(telemetry.hasMeter);
    }

    @Test
    public void testBrandResolutionAndFactoryCreation() {
        assertEquals(InverterBrand.SOLPLANET, InverterBrand.fromKey("SOLPLANET"));
        assertEquals(InverterBrand.SOLPLANET, InverterBrand.fromKey("aiswei"));

        AppSettings settings = new AppSettings(
            InverterBrand.SOLPLANET, false, "192.168.1.90", 502, 3, 2, 1,
            SolplanetProtocol.HTTP_API, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource source = InverterDataSourceFactory.create(settings);
        assertTrue(source instanceof SolplanetDataSource);
        assertEquals(InverterBrand.SOLPLANET, source.getBrand());
    }
}
