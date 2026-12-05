package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.ViessmannRegisters
import com.huaweitv.solar.data.model.AppSettings
import com.huaweitv.solar.data.model.InverterBrand
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ViessmannDataSourceTest {

    private class FakeModbusTcpClient(
        private val holdingRegisters: Map<Pair<Int, Int>, ByteArray> = emptyMap(),
        private val errors: Map<Int, Exception> = emptyMap()
    ) : ModbusTcpClient() {
        private var connected = false
        val queries = mutableListOf<Pair<Int, Int>>()

        override val isConnected: Boolean
            get() = connected

        override suspend fun ensureConnected(host: String, port: Int, connectDelayMs: Long) {
            connected = true
        }

        override suspend fun readHoldingRegisters(unitId: Int, startAddress: Int, quantity: Int): ByteArray {
            queries.add(startAddress to quantity)
            errors[startAddress]?.let { throw it }
            return holdingRegisters[startAddress to quantity]
                ?: throw IOException("Holding register not mapped: $startAddress")
        }

        override fun close() {
            connected = false
        }
    }

    private fun int16Bytes(value: Int): ByteArray = byteArrayOf(
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    private fun sunSpecScaledBytes(raw: Int, sf: Int): ByteArray = int16Bytes(raw) + int16Bytes(sf)

    private fun meterBlockBytes(powerRaw: Int, sf: Int): ByteArray =
        int16Bytes(powerRaw) + int16Bytes(0) + int16Bytes(0) + int16Bytes(0) + int16Bytes(sf)

    private fun storageBlockBytes(socRaw: Int, socSf: Int, powerRaw: Int, powerSf: Int): ByteArray {
        val regs = IntArray(ViessmannRegisters.REG_STORAGE_BLOCK_QTY)
        regs[ViessmannRegisters.REG_STORAGE_SOC - ViessmannRegisters.REG_STORAGE_SOC] = socRaw
        regs[ViessmannRegisters.REG_STORAGE_POWER - ViessmannRegisters.REG_STORAGE_SOC] = powerRaw
        regs[ViessmannRegisters.REG_STORAGE_SOC_SF - ViessmannRegisters.REG_STORAGE_SOC] = socSf
        regs[ViessmannRegisters.REG_STORAGE_POWER_SF - ViessmannRegisters.REG_STORAGE_SOC] = powerSf
        var out = ByteArray(0)
        for (reg in regs) {
            out += int16Bytes(reg)
        }
        return out
    }

    @Test
    fun testFetchVitochargeVx3WithMeterAndChargingBattery() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (ViessmannRegisters.REG_AC_POWER to 2) to sunSpecScaledBytes(360, 1), // 3600 W
                (ViessmannRegisters.REG_DC_POWER to 2) to sunSpecScaledBytes(485, 1), // 4850 W
                (ViessmannRegisters.REG_METER_AC_POWER to ViessmannRegisters.REG_METER_AC_POWER_QTY) to meterBlockBytes(-45, 1), // -450 W import
                (ViessmannRegisters.REG_STORAGE_SOC to ViessmannRegisters.REG_STORAGE_BLOCK_QTY) to storageBlockBytes(
                    socRaw = 7650,
                    socSf = -2, // 76.50 %
                    powerRaw = 125,
                    powerSf = 1 // +1250 W charge
                )
            )
        )

        val telemetry = ViessmannDataSource("192.168.1.180", 502, 1, fakeClient).fetchTelemetry()

        assertEquals(4850, telemetry.pvPowerW)
        assertEquals(3600, telemetry.activePowerW)
        assertEquals(-450, telemetry.gridPowerW)
        assertTrue(telemetry.isGridImporting)
        assertEquals(4050, telemetry.loadPowerW)
        assertEquals(1250, telemetry.batteryPowerW)
        assertTrue(telemetry.isBatteryCharging)
        assertEquals(76.5, telemetry.batterySoc, 0.01)
        assertTrue(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
        assertTrue(telemetry.isConnected)
    }

    @Test
    fun testFetchVitochargeDischargingAndSunSpecScaleSentinels() = runBlocking {
        val dischargingClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (ViessmannRegisters.REG_AC_POWER to 2) to sunSpecScaledBytes(2800, 0),
                (ViessmannRegisters.REG_DC_POWER to 2) to sunSpecScaledBytes(190, 1), // 1900 W
                (ViessmannRegisters.REG_METER_AC_POWER to ViessmannRegisters.REG_METER_AC_POWER_QTY) to meterBlockBytes(110, 1), // +1100 W export
                (ViessmannRegisters.REG_STORAGE_SOC to ViessmannRegisters.REG_STORAGE_BLOCK_QTY) to storageBlockBytes(
                    socRaw = 12000,
                    socSf = -2, // 120% -> clamped to 100.0
                    powerRaw = -90,
                    powerSf = 1 // -900 W discharge
                )
            )
        )
        val discharging = ViessmannDataSource("192.168.1.180", 502, 1, dischargingClient).fetchTelemetry()
        assertEquals(1900, discharging.pvPowerW)
        assertEquals(2800, discharging.activePowerW)
        assertEquals(1100, discharging.gridPowerW)
        assertTrue(discharging.isGridExporting)
        assertEquals(1700, discharging.loadPowerW)
        assertEquals(-900, discharging.batteryPowerW)
        assertTrue(discharging.isBatteryDischarging)
        assertEquals(100.0, discharging.batterySoc, 0.01)
        assertTrue(discharging.hasBattery)
        assertTrue(discharging.hasMeter)

        // Sentinel & out-of-range exponent checks
        assertNull(ViessmannDataSource.applySunSpecScaleSigned(ViessmannRegisters.SUNSPEC_INT16_UNIMPL, 0))
        assertNull(ViessmannDataSource.applySunSpecScaleSigned(100, ViessmannRegisters.SUNSPEC_INT16_UNIMPL))
        assertNull(ViessmannDataSource.applySunSpecScaleSigned(100, 11))
        assertNull(ViessmannDataSource.applySunSpecScaleSigned(100, -11))
        assertNull(ViessmannDataSource.applySunSpecScaleUnsigned(ViessmannRegisters.SUNSPEC_UINT16_UNIMPL, 0))
        assertNull(ViessmannDataSource.applySunSpecScaleUnsigned(50, -12))

        val sentinelClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (ViessmannRegisters.REG_AC_POWER to 2) to sunSpecScaledBytes(2500, 0),
                (ViessmannRegisters.REG_DC_POWER to 2) to sunSpecScaledBytes(ViessmannRegisters.SUNSPEC_INT16_UNIMPL, 0),
                (ViessmannRegisters.REG_METER_AC_POWER to ViessmannRegisters.REG_METER_AC_POWER_QTY) to meterBlockBytes(
                    ViessmannRegisters.SUNSPEC_INT16_UNIMPL,
                    0
                ),
                (ViessmannRegisters.REG_STORAGE_SOC to ViessmannRegisters.REG_STORAGE_BLOCK_QTY) to storageBlockBytes(
                    socRaw = ViessmannRegisters.SUNSPEC_UINT16_UNIMPL,
                    socSf = 0,
                    powerRaw = ViessmannRegisters.SUNSPEC_INT16_UNIMPL,
                    powerSf = 0
                )
            )
        )
        val sentinelFallback = ViessmannDataSource("192.168.1.180", 502, 1, sentinelClient).fetchTelemetry()
        assertEquals(2500, sentinelFallback.pvPowerW) // fallback to activePowerW when DC is unimplemented
        assertEquals(2500, sentinelFallback.activePowerW)
        assertEquals(0, sentinelFallback.gridPowerW)
        assertEquals(2500, sentinelFallback.loadPowerW)
        assertFalse(sentinelFallback.hasBattery)
        assertFalse(sentinelFallback.hasMeter)
    }

    @Test
    fun testFallbackWithoutBatteryAndMeter() = runBlocking {
        val vitovoltOnlyClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (ViessmannRegisters.REG_AC_POWER to 2) to sunSpecScaledBytes(310, 1),
                (ViessmannRegisters.REG_DC_POWER to 2) to sunSpecScaledBytes(325, 1)
            ),
            errors = mapOf(
                ViessmannRegisters.REG_METER_AC_POWER to ModbusPacket.ModbusException("No Meter", 0x02),
                ViessmannRegisters.REG_STORAGE_SOC to ModbusPacket.ModbusException("No Storage 124", 0x02)
            )
        )

        val telemetry = ViessmannDataSource("192.168.1.180", 502, 1, vitovoltOnlyClient).fetchTelemetry()
        assertEquals(3250, telemetry.pvPowerW)
        assertEquals(3100, telemetry.activePowerW)
        assertEquals(0, telemetry.gridPowerW)
        assertEquals(3100, telemetry.loadPowerW)
        assertEquals(0, telemetry.batteryPowerW)
        assertEquals(0.0, telemetry.batterySoc, 0.01)
        assertFalse(telemetry.hasBattery)
        assertFalse(telemetry.hasMeter)
    }

    @Test
    fun testBrandOrderFactoryAndMockSupport() = runBlocking {
        val brands = InverterBrand.entries
        val enphaseIdx = brands.indexOf(InverterBrand.ENPHASE)
        assertEquals(InverterBrand.VIESSMANN, brands[enphaseIdx + 1])
        assertEquals("Viessmann", InverterBrand.VIESSMANN.displayName)
        assertEquals(502, InverterBrand.VIESSMANN.defaultPort)
        assertTrue(InverterBrand.VIESSMANN.requiresUnitId)

        assertEquals(InverterBrand.VIESSMANN, InverterBrand.fromKey("VIESSMANN"))
        assertEquals(InverterBrand.VIESSMANN, InverterBrand.fromKey("vitocharge"))
        assertEquals(InverterBrand.VIESSMANN, InverterBrand.fromKey("vitovolt"))

        val liveSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.VIESSMANN,
                ipAddress = "192.168.1.180",
                port = 502,
                unitId = 1
            )
        )
        assertTrue(liveSource is ViessmannDataSource)
        assertEquals(InverterBrand.VIESSMANN, liveSource.brand)

        val mockSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.VIESSMANN,
                hasSmartGuard = true,
                mockMode = true
            )
        )
        assertTrue(mockSource is MockDataSource)
        assertEquals(InverterBrand.VIESSMANN, mockSource.brand)
        val mockTelemetry = mockSource.fetchTelemetry()
        assertTrue(mockTelemetry.isConnected)
        assertTrue(mockTelemetry.hasBattery)
        assertTrue(mockTelemetry.hasMeter)
        assertFalse(mockTelemetry.hasWallbox)
    }
}
