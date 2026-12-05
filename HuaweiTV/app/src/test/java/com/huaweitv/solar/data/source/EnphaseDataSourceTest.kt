package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.model.AppSettings
import com.huaweitv.solar.data.model.InverterBrand
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnphaseDataSourceTest {

    @Test
    fun testMapValuesExportAndIqBatteryCharging() {
        // Enphase /production.json: net-consumption < 0 = export, storage.wNow < 0 = charging
        val telemetry = EnphaseDataSource.mapValues(
            pvW = 4800.4,
            netConsumptionW = -1500.3,
            totalConsumptionW = 2100.2,
            storageW = -1200.0,
            whToday = 16450.0,
            socPct = 78.5,
            activePowerW = 4800.4,
            timestamp = 123456L
        )

        assertEquals(4800, telemetry.pvPowerW)
        assertEquals(4800, telemetry.activePowerW)
        assertEquals(1500, telemetry.gridPowerW)
        assertTrue(telemetry.isGridExporting)
        assertEquals(2100, telemetry.loadPowerW)
        assertEquals(1200, telemetry.batteryPowerW)
        assertTrue(telemetry.isBatteryCharging)
        assertEquals(16.45, telemetry.dailyYieldKWh, 0.001)
        assertEquals(78.5, telemetry.batterySoc, 0.01)
        assertTrue(telemetry.isConnected)
        assertTrue(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
    }

    @Test
    fun testMapValuesImportDischargingAndSolarOnlyWithoutBattery() {
        val discharging = EnphaseDataSource.mapValues(
            pvW = 600.0,
            netConsumptionW = 850.6, // + Import -> SolarDeck -851
            totalConsumptionW = 2400.0,
            storageW = 950.0, // + Discharge -> SolarDeck -950
            whToday = 5200.0,
            socPct = 36.0
        )

        assertEquals(600, discharging.pvPowerW)
        assertEquals(-851, discharging.gridPowerW)
        assertTrue(discharging.isGridImporting)
        assertEquals(-950, discharging.batteryPowerW)
        assertTrue(discharging.isBatteryDischarging)
        assertEquals(2400, discharging.loadPowerW)
        assertEquals(5.2, discharging.dailyYieldKWh, 0.001)
        assertEquals(36.0, discharging.batterySoc, 0.01)
        assertTrue(discharging.hasBattery)
        assertTrue(discharging.hasMeter)

        val solarOnly = EnphaseDataSource.mapValues(
            pvW = 3400.0,
            netConsumptionW = null,
            totalConsumptionW = null,
            storageW = null,
            whToday = 11800.0,
            socPct = null
        )

        assertEquals(3400, solarOnly.pvPowerW)
        assertEquals(3400, solarOnly.activePowerW)
        assertEquals(0, solarOnly.gridPowerW)
        assertEquals(3400, solarOnly.loadPowerW)
        assertEquals(11.8, solarOnly.dailyYieldKWh, 0.001)
        assertEquals(0, solarOnly.batteryPowerW)
        assertEquals(0.0, solarOnly.batterySoc, 0.01)
        assertFalse(solarOnly.hasBattery)
        assertFalse(solarOnly.hasMeter)
    }

    @Test
    fun testBrandOrderFactoryAndMockSupport() = runBlocking {
        val brands = InverterBrand.entries
        val solisIdx = brands.indexOf(InverterBrand.SOLIS)
        assertEquals(InverterBrand.ENPHASE, brands[solisIdx + 1])
        assertEquals("Enphase", InverterBrand.ENPHASE.displayName)
        assertEquals(80, InverterBrand.ENPHASE.defaultPort)
        assertFalse(InverterBrand.ENPHASE.requiresUnitId)

        assertEquals(InverterBrand.ENPHASE, InverterBrand.fromKey("ENPHASE"))
        assertEquals(InverterBrand.ENPHASE, InverterBrand.fromKey("envoy"))
        assertEquals(InverterBrand.ENPHASE, InverterBrand.fromKey("iq_gateway"))

        assertEquals("http://192.168.1.190", EnphaseDataSource.resolveBaseUrl("192.168.1.190", 80, ""))
        assertEquals("https://192.168.1.190", EnphaseDataSource.resolveBaseUrl("192.168.1.190", 443, ""))
        assertEquals("https://192.168.1.190", EnphaseDataSource.resolveBaseUrl("192.168.1.190", 80, "jwt-token"))
        assertEquals("https://192.168.1.190:8443", EnphaseDataSource.resolveBaseUrl("192.168.1.190", 8443, "jwt-token"))

        val liveSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.ENPHASE,
                ipAddress = "192.168.1.190",
                port = 443,
                enphaseToken = "jwt-sample-token"
            )
        )
        assertTrue(liveSource is EnphaseDataSource)
        assertEquals(InverterBrand.ENPHASE, liveSource.brand)

        val mockSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.ENPHASE,
                hasSmartGuard = true,
                mockMode = true
            )
        )
        assertTrue(mockSource is MockDataSource)
        assertEquals(InverterBrand.ENPHASE, mockSource.brand)
        val mockTelemetry = mockSource.fetchTelemetry()
        assertTrue(mockTelemetry.isConnected)
        assertTrue(mockTelemetry.hasBattery)
        assertTrue(mockTelemetry.hasMeter)
        assertFalse(mockTelemetry.hasWallbox)
    }
}
