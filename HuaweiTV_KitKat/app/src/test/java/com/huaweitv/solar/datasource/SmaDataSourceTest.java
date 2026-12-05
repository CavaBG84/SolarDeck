package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.SmaRegisters;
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

public class SmaDataSourceTest {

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

    @Test
    public void testFetchTripowerSmartEnergyWithBatteryAndMeter() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(SmaRegisters.REG_ACTIVE_POWER + ":2", int32Bytes(3800));
        regs.put(SmaRegisters.REG_PV_POWER_1 + ":2", int32Bytes(2600));
        regs.put(SmaRegisters.REG_PV_POWER_2 + ":2", int32Bytes(1800));
        regs.put(SmaRegisters.REG_DAILY_YIELD + ":2", uint32Bytes(19500L));
        regs.put(SmaRegisters.REG_GRID_IMPORT + ":2", uint32Bytes(250L));
        regs.put(SmaRegisters.REG_GRID_EXPORT + ":2", uint32Bytes(0L));
        regs.put(SmaRegisters.REG_BATTERY_SOC + ":2", uint32Bytes(68L));
        regs.put(SmaRegisters.REG_BATTERY_CHARGE_POWER + ":2", uint32Bytes(850L));
        regs.put(SmaRegisters.REG_BATTERY_DISCHARGE_POWER + ":2", uint32Bytes(0L));

        SolarTelemetry telemetry = new SmaDataSource(
            "192.168.1.140", 502, 3, new FakeModbusTcpClient(regs, new HashMap<>())
        ).fetchTelemetry();

        assertEquals(4400, telemetry.pvPowerW);
        assertEquals(3800, telemetry.activePowerW);
        assertEquals(-250, telemetry.gridPowerW);
        assertEquals(4050, telemetry.loadPowerW);
        assertEquals(19.5, telemetry.dailyYieldKWh, 0.001);
        assertEquals(850, telemetry.batteryPowerW);
        assertEquals(68.0, telemetry.batterySoc, 0.01);
        assertTrue(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
    }

    @Test
    public void testFetchTripowerDischargeAndExport() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(SmaRegisters.REG_ACTIVE_POWER + ":2", int32Bytes(3200));
        regs.put(SmaRegisters.REG_PV_POWER_1 + ":2", int32Bytes(2500));
        regs.put(SmaRegisters.REG_PV_POWER_2 + ":2", int32Bytes(SmaRegisters.NAN_S32));
        regs.put(SmaRegisters.REG_DAILY_YIELD + ":2", uint32Bytes(12000L));
        regs.put(SmaRegisters.REG_GRID_IMPORT + ":2", uint32Bytes(0L));
        regs.put(SmaRegisters.REG_GRID_EXPORT + ":2", uint32Bytes(1400L));
        regs.put(SmaRegisters.REG_BATTERY_SOC + ":2", uint32Bytes(45L));
        regs.put(SmaRegisters.REG_BATTERY_CHARGE_POWER + ":2", uint32Bytes(0L));
        regs.put(SmaRegisters.REG_BATTERY_DISCHARGE_POWER + ":2", uint32Bytes(700L));

        SolarTelemetry telemetry = new SmaDataSource(
            "192.168.1.140", 502, 3, new FakeModbusTcpClient(regs, new HashMap<>())
        ).fetchTelemetry();

        assertEquals(2500, telemetry.pvPowerW);
        assertEquals(3200, telemetry.activePowerW);
        assertEquals(1400, telemetry.gridPowerW);
        assertEquals(1800, telemetry.loadPowerW);
        assertEquals(-700, telemetry.batteryPowerW);
        assertEquals(45.0, telemetry.batterySoc, 0.01);
        assertTrue(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
    }

    @Test
    public void testNanSentinelsDegradeCleanlyOnNightStandbyOrPvOnly() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(SmaRegisters.REG_ACTIVE_POWER + ":2", int32Bytes(SmaRegisters.NAN_S32));
        regs.put(SmaRegisters.REG_PV_POWER_1 + ":2", int32Bytes(SmaRegisters.NAN_S32));
        regs.put(SmaRegisters.REG_PV_POWER_2 + ":2", int32Bytes(SmaRegisters.NAN_S32));
        regs.put(SmaRegisters.REG_DAILY_YIELD + ":2", uint32Bytes(SmaRegisters.NAN_U32));
        regs.put(SmaRegisters.REG_GRID_IMPORT + ":2", uint32Bytes(SmaRegisters.NAN_U32));
        regs.put(SmaRegisters.REG_GRID_EXPORT + ":2", uint32Bytes(SmaRegisters.NAN_U32));
        regs.put(SmaRegisters.REG_BATTERY_SOC + ":2", uint32Bytes(SmaRegisters.NAN_U32));
        regs.put(SmaRegisters.REG_BATTERY_CHARGE_POWER + ":2", uint32Bytes(SmaRegisters.NAN_U32));
        regs.put(SmaRegisters.REG_BATTERY_DISCHARGE_POWER + ":2", uint32Bytes(SmaRegisters.NAN_U32));

        SolarTelemetry telemetry = new SmaDataSource(
            "192.168.1.140", 502, 3, new FakeModbusTcpClient(regs, new HashMap<>())
        ).fetchTelemetry();

        assertEquals(0, telemetry.pvPowerW);
        assertEquals(0, telemetry.activePowerW);
        assertEquals(0, telemetry.gridPowerW);
        assertEquals(0, telemetry.loadPowerW);
        assertEquals(0.0, telemetry.dailyYieldKWh, 0.001);
        assertFalse(telemetry.hasBattery);
        assertFalse(telemetry.hasMeter);
    }

    @Test
    public void testBrandOrderFactoryAndMockSupport() throws Exception {
        InverterBrand[] brands = InverterBrand.values();
        int sungrowIdx = InverterBrand.SUNGROW.ordinal();
        assertEquals(InverterBrand.SMA, brands[sungrowIdx + 1]);
        assertEquals("SMA", InverterBrand.SMA.displayName);
        assertEquals(502, InverterBrand.SMA.defaultPort);

        assertEquals(InverterBrand.SMA, InverterBrand.fromKey("SMA"));
        assertEquals(InverterBrand.SMA, InverterBrand.fromKey("sunny_boy"));
        assertEquals(InverterBrand.SMA, InverterBrand.fromKey("sunny_tripower"));

        AppSettings liveSettings = new AppSettings(
            InverterBrand.SMA, false, "192.168.1.140", 502, 3, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource liveSource = InverterDataSourceFactory.create(liveSettings);
        assertTrue(liveSource instanceof SmaDataSource);
        assertEquals(InverterBrand.SMA, liveSource.getBrand());

        AppSettings mockSettings = new AppSettings(
            InverterBrand.SMA, true, "", 502, 3, 2, 1,
            SolplanetProtocol.AUTO, 10, true, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource mockSource = InverterDataSourceFactory.create(mockSettings);
        assertTrue(mockSource instanceof MockDataSource);
        assertEquals(InverterBrand.SMA, mockSource.getBrand());
        SolarTelemetry mockTelemetry = mockSource.fetchTelemetry();
        assertTrue(mockTelemetry.isConnected);
        assertTrue(mockTelemetry.hasBattery);
        assertTrue(mockTelemetry.hasMeter);
        assertFalse(mockTelemetry.hasWallbox);
    }
}
