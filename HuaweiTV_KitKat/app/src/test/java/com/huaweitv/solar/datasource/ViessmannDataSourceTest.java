package com.huaweitv.solar.datasource;

import com.huaweitv.solar.modbus.ModbusPacket;
import com.huaweitv.solar.modbus.ModbusTcpClient;
import com.huaweitv.solar.modbus.ViessmannRegisters;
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

public class ViessmannDataSourceTest {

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

    private static byte[] storageBlockBytes(int socRaw, int socSf, int powerRaw, int powerSf) {
        int[] regs = new int[ViessmannRegisters.REG_STORAGE_BLOCK_QTY];
        regs[ViessmannRegisters.REG_STORAGE_SOC - ViessmannRegisters.REG_STORAGE_SOC] = socRaw;
        regs[ViessmannRegisters.REG_STORAGE_POWER - ViessmannRegisters.REG_STORAGE_SOC] = powerRaw;
        regs[ViessmannRegisters.REG_STORAGE_SOC_SF - ViessmannRegisters.REG_STORAGE_SOC] = socSf;
        regs[ViessmannRegisters.REG_STORAGE_POWER_SF - ViessmannRegisters.REG_STORAGE_SOC] = powerSf;
        byte[] out = new byte[regs.length * 2];
        for (int i = 0; i < regs.length; i++) {
            byte[] b = int16Bytes(regs[i]);
            out[i * 2] = b[0];
            out[i * 2 + 1] = b[1];
        }
        return out;
    }

    @Test
    public void testFetchVitochargeVx3WithMeterAndChargingBattery() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(ViessmannRegisters.REG_AC_POWER + ":2", sunSpecScaledBytes(360, 1)); // 3600 W
        regs.put(ViessmannRegisters.REG_DC_POWER + ":2", sunSpecScaledBytes(485, 1)); // 4850 W
        regs.put(ViessmannRegisters.REG_METER_AC_POWER + ":" + ViessmannRegisters.REG_METER_AC_POWER_QTY, meterBlockBytes(-45, 1)); // -450 W import
        regs.put(
            ViessmannRegisters.REG_STORAGE_SOC + ":" + ViessmannRegisters.REG_STORAGE_BLOCK_QTY,
            storageBlockBytes(7650, -2, 125, 1) // SoC 76.50 %, +1250 W charge
        );

        SolarTelemetry telemetry = new ViessmannDataSource(
            "192.168.1.180", 502, 1, new FakeModbusTcpClient(regs, new HashMap<>())
        ).fetchTelemetry();

        assertEquals(4850, telemetry.pvPowerW);
        assertEquals(3600, telemetry.activePowerW);
        assertEquals(-450, telemetry.gridPowerW);
        assertTrue(telemetry.isGridImporting());
        assertEquals(4050, telemetry.loadPowerW);
        assertEquals(1250, telemetry.batteryPowerW);
        assertTrue(telemetry.isBatteryCharging());
        assertEquals(76.5, telemetry.batterySoc, 0.01);
        assertTrue(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
        assertTrue(telemetry.isConnected);
    }

    @Test
    public void testFetchVitochargeDischargingAndSunSpecScaleSentinels() throws Exception {
        Map<String, byte[]> dischRegs = new HashMap<>();
        dischRegs.put(ViessmannRegisters.REG_AC_POWER + ":2", sunSpecScaledBytes(2800, 0));
        dischRegs.put(ViessmannRegisters.REG_DC_POWER + ":2", sunSpecScaledBytes(190, 1)); // 1900 W
        dischRegs.put(ViessmannRegisters.REG_METER_AC_POWER + ":" + ViessmannRegisters.REG_METER_AC_POWER_QTY, meterBlockBytes(110, 1)); // +1100 W export
        dischRegs.put(
            ViessmannRegisters.REG_STORAGE_SOC + ":" + ViessmannRegisters.REG_STORAGE_BLOCK_QTY,
            storageBlockBytes(12000, -2, -90, 1) // 120% -> clamped 100.0, -900 W discharge
        );

        SolarTelemetry discharging = new ViessmannDataSource(
            "192.168.1.180", 502, 1, new FakeModbusTcpClient(dischRegs, new HashMap<>())
        ).fetchTelemetry();
        assertEquals(1900, discharging.pvPowerW);
        assertEquals(2800, discharging.activePowerW);
        assertEquals(1100, discharging.gridPowerW);
        assertTrue(discharging.isGridExporting());
        assertEquals(1700, discharging.loadPowerW);
        assertEquals(-900, discharging.batteryPowerW);
        assertTrue(discharging.isBatteryDischarging());
        assertEquals(100.0, discharging.batterySoc, 0.01);
        assertTrue(discharging.hasBattery);
        assertTrue(discharging.hasMeter);

        assertNull(ViessmannDataSource.applySunSpecScaleSigned(ViessmannRegisters.SUNSPEC_INT16_UNIMPL, 0));
        assertNull(ViessmannDataSource.applySunSpecScaleSigned(100, ViessmannRegisters.SUNSPEC_INT16_UNIMPL));
        assertNull(ViessmannDataSource.applySunSpecScaleSigned(100, 11));
        assertNull(ViessmannDataSource.applySunSpecScaleSigned(100, -11));
        assertNull(ViessmannDataSource.applySunSpecScaleUnsigned(ViessmannRegisters.SUNSPEC_UINT16_UNIMPL, 0));
        assertNull(ViessmannDataSource.applySunSpecScaleUnsigned(50, -12));

        Map<String, byte[]> sentinelRegs = new HashMap<>();
        sentinelRegs.put(ViessmannRegisters.REG_AC_POWER + ":2", sunSpecScaledBytes(2500, 0));
        sentinelRegs.put(ViessmannRegisters.REG_DC_POWER + ":2", sunSpecScaledBytes(ViessmannRegisters.SUNSPEC_INT16_UNIMPL, 0));
        sentinelRegs.put(
            ViessmannRegisters.REG_METER_AC_POWER + ":" + ViessmannRegisters.REG_METER_AC_POWER_QTY,
            meterBlockBytes(ViessmannRegisters.SUNSPEC_INT16_UNIMPL, 0)
        );
        sentinelRegs.put(
            ViessmannRegisters.REG_STORAGE_SOC + ":" + ViessmannRegisters.REG_STORAGE_BLOCK_QTY,
            storageBlockBytes(ViessmannRegisters.SUNSPEC_UINT16_UNIMPL, 0, ViessmannRegisters.SUNSPEC_INT16_UNIMPL, 0)
        );

        SolarTelemetry sentinelFallback = new ViessmannDataSource(
            "192.168.1.180", 502, 1, new FakeModbusTcpClient(sentinelRegs, new HashMap<>())
        ).fetchTelemetry();
        assertEquals(2500, sentinelFallback.pvPowerW);
        assertEquals(2500, sentinelFallback.activePowerW);
        assertEquals(0, sentinelFallback.gridPowerW);
        assertEquals(2500, sentinelFallback.loadPowerW);
        assertFalse(sentinelFallback.hasBattery);
        assertFalse(sentinelFallback.hasMeter);
    }

    @Test
    public void testFallbackWithoutBatteryAndMeter() throws Exception {
        Map<String, byte[]> regs = new HashMap<>();
        regs.put(ViessmannRegisters.REG_AC_POWER + ":2", sunSpecScaledBytes(310, 1));
        regs.put(ViessmannRegisters.REG_DC_POWER + ":2", sunSpecScaledBytes(325, 1));

        Map<Integer, IOException> errors = new HashMap<>();
        errors.put(ViessmannRegisters.REG_METER_AC_POWER, new ModbusPacket.ModbusException("No Meter", 0x02));
        errors.put(ViessmannRegisters.REG_STORAGE_SOC, new ModbusPacket.ModbusException("No Storage 124", 0x02));

        SolarTelemetry telemetry = new ViessmannDataSource(
            "192.168.1.180", 502, 1, new FakeModbusTcpClient(regs, errors)
        ).fetchTelemetry();
        assertEquals(3250, telemetry.pvPowerW);
        assertEquals(3100, telemetry.activePowerW);
        assertEquals(0, telemetry.gridPowerW);
        assertEquals(3100, telemetry.loadPowerW);
        assertEquals(0, telemetry.batteryPowerW);
        assertEquals(0.0, telemetry.batterySoc, 0.01);
        assertFalse(telemetry.hasBattery);
        assertFalse(telemetry.hasMeter);
    }

    @Test
    public void testBrandOrderFactoryAndMockSupport() throws Exception {
        InverterBrand[] brands = InverterBrand.values();
        int enphaseIdx = InverterBrand.ENPHASE.ordinal();
        assertEquals(InverterBrand.VIESSMANN, brands[enphaseIdx + 1]);
        assertEquals("Viessmann", InverterBrand.VIESSMANN.displayName);
        assertEquals(502, InverterBrand.VIESSMANN.defaultPort);
        assertTrue(InverterBrand.VIESSMANN.requiresUnitId);

        assertEquals(InverterBrand.VIESSMANN, InverterBrand.fromKey("VIESSMANN"));
        assertEquals(InverterBrand.VIESSMANN, InverterBrand.fromKey("vitocharge"));
        assertEquals(InverterBrand.VIESSMANN, InverterBrand.fromKey("vitovolt"));

        AppSettings liveSettings = new AppSettings(
            InverterBrand.VIESSMANN, false, "192.168.1.180", 502, 1, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource liveSource = InverterDataSourceFactory.create(liveSettings);
        assertTrue(liveSource instanceof ViessmannDataSource);
        assertEquals(InverterBrand.VIESSMANN, liveSource.getBrand());

        AppSettings mockSettings = new AppSettings(
            InverterBrand.VIESSMANN, true, "", 502, 1, 2, 1,
            SolplanetProtocol.AUTO, 10, true, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        InverterDataSource mockSource = InverterDataSourceFactory.create(mockSettings);
        assertTrue(mockSource instanceof MockDataSource);
        assertEquals(InverterBrand.VIESSMANN, mockSource.getBrand());
        SolarTelemetry mockTelemetry = mockSource.fetchTelemetry();
        assertTrue(mockTelemetry.isConnected);
        assertTrue(mockTelemetry.hasBattery);
        assertTrue(mockTelemetry.hasMeter);
        assertFalse(mockTelemetry.hasWallbox);
    }
}
