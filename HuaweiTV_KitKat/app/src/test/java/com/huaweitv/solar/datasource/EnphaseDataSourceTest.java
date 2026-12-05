package com.huaweitv.solar.datasource;

import com.huaweitv.solar.model.AppSettings;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.ShellyGen;
import com.huaweitv.solar.model.SolarTelemetry;
import com.huaweitv.solar.model.SolplanetProtocol;
import org.junit.Test;

import static org.junit.Assert.*;

public class EnphaseDataSourceTest {

    @Test
    public void testMapValuesExportAndIqBatteryCharging() {
        SolarTelemetry telemetry = EnphaseDataSource.mapValues(
            4800.4,
            -1500.3,
            2100.2,
            -1200.0,
            16450.0,
            78.5,
            4800.4
        );

        assertEquals(4800, telemetry.pvPowerW);
        assertEquals(4800, telemetry.activePowerW);
        assertEquals(1500, telemetry.gridPowerW);
        assertTrue(telemetry.isGridExporting());
        assertEquals(2100, telemetry.loadPowerW);
        assertEquals(1200, telemetry.batteryPowerW);
        assertTrue(telemetry.isBatteryCharging());
        assertEquals(16.45, telemetry.dailyYieldKWh, 0.001);
        assertEquals(78.5, telemetry.batterySoc, 0.01);
        assertTrue(telemetry.isConnected);
        assertTrue(telemetry.hasBattery);
        assertTrue(telemetry.hasMeter);
    }

    @Test
    public void testMapValuesImportDischargingAndSolarOnlyWithoutBattery() {
        SolarTelemetry discharging = EnphaseDataSource.mapValues(
            600.0,
            850.6,
            2400.0,
            950.0,
            5200.0,
            36.0,
            600.0
        );

        assertEquals(600, discharging.pvPowerW);
        assertEquals(-851, discharging.gridPowerW);
        assertTrue(discharging.isGridImporting());
        assertEquals(-950, discharging.batteryPowerW);
        assertTrue(discharging.isBatteryDischarging());
        assertEquals(2400, discharging.loadPowerW);
        assertEquals(5.2, discharging.dailyYieldKWh, 0.001);
        assertEquals(36.0, discharging.batterySoc, 0.01);
        assertTrue(discharging.hasBattery);
        assertTrue(discharging.hasMeter);

        SolarTelemetry solarOnly = EnphaseDataSource.mapValues(
            3400.0,
            null,
            null,
            null,
            11800.0,
            null,
            3400.0
        );

        assertEquals(3400, solarOnly.pvPowerW);
        assertEquals(3400, solarOnly.activePowerW);
        assertEquals(0, solarOnly.gridPowerW);
        assertEquals(3400, solarOnly.loadPowerW);
        assertEquals(11.8, solarOnly.dailyYieldKWh, 0.001);
        assertEquals(0, solarOnly.batteryPowerW);
        assertEquals(0.0, solarOnly.batterySoc, 0.01);
        assertFalse(solarOnly.hasBattery);
        assertFalse(solarOnly.hasMeter);
    }

    @Test
    public void testBrandOrderFactoryAndMockSupport() throws Exception {
        InverterBrand[] brands = InverterBrand.values();
        int solisIdx = InverterBrand.SOLIS.ordinal();
        assertEquals(InverterBrand.ENPHASE, brands[solisIdx + 1]);
        assertEquals("Enphase", InverterBrand.ENPHASE.displayName);
        assertEquals(80, InverterBrand.ENPHASE.defaultPort);
        assertFalse(InverterBrand.ENPHASE.requiresUnitId);

        assertEquals(InverterBrand.ENPHASE, InverterBrand.fromKey("ENPHASE"));
        assertEquals(InverterBrand.ENPHASE, InverterBrand.fromKey("envoy"));
        assertEquals(InverterBrand.ENPHASE, InverterBrand.fromKey("iq_gateway"));

        assertEquals("http://192.168.1.190", EnphaseDataSource.resolveBaseUrl("192.168.1.190", 80, ""));
        assertEquals("https://192.168.1.190", EnphaseDataSource.resolveBaseUrl("192.168.1.190", 443, ""));
        assertEquals("https://192.168.1.190", EnphaseDataSource.resolveBaseUrl("192.168.1.190", 80, "jwt-token"));
        assertEquals("https://192.168.1.190:8443", EnphaseDataSource.resolveBaseUrl("192.168.1.190", 8443, "jwt-token"));

        InverterDataSource liveSource = InverterDataSourceFactory.create(
            new AppSettings(
                InverterBrand.ENPHASE, false, "192.168.1.190", 443, 1, 2, 1,
                SolplanetProtocol.AUTO, 5, false, "en",
                false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15, "jwt-sample-token"
            )
        );
        assertTrue(liveSource instanceof EnphaseDataSource);
        assertEquals(InverterBrand.ENPHASE, liveSource.getBrand());

        InverterDataSource mockSource = InverterDataSourceFactory.create(
            new AppSettings(
                InverterBrand.ENPHASE, true, "", 80, 1, 2, 1,
                SolplanetProtocol.AUTO, 5, true, "en",
                false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15, ""
            )
        );
        assertTrue(mockSource instanceof MockDataSource);
        assertEquals(InverterBrand.ENPHASE, mockSource.getBrand());
        SolarTelemetry mockTelemetry = mockSource.fetchTelemetry();
        assertTrue(mockTelemetry.isConnected);
        assertTrue(mockTelemetry.hasBattery);
        assertTrue(mockTelemetry.hasMeter);
        assertFalse(mockTelemetry.hasWallbox);
    }
}
