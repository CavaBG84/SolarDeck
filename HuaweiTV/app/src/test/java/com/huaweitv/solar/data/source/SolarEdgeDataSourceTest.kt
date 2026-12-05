package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.SolarEdgeRegisters
import com.huaweitv.solar.data.model.AppSettings
import com.huaweitv.solar.data.model.InverterBrand
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SolarEdgeDataSourceTest {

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

    private fun float32WordSwappedBytes(value: Float): ByteArray {
        val bits = java.lang.Float.floatToIntBits(value)
        val low = bits and 0xFFFF
        val high = (bits ushr 16) and 0xFFFF
        return int16Bytes(low) + int16Bytes(high)
    }

    @Test
    fun testFetchSunSpecWithMeterAndStorEdgeChargingBattery() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (SolarEdgeRegisters.REG_AC_POWER to 2) to sunSpecScaledBytes(350, 1), // 3500 W
                (SolarEdgeRegisters.REG_DC_POWER to 2) to sunSpecScaledBytes(420, 1), // 4200 W
                (SolarEdgeRegisters.REG_METER_AC_POWER to SolarEdgeRegisters.REG_METER_AC_POWER_QTY) to meterBlockBytes(-60, 1), // -600 W import
                (SolarEdgeRegisters.REG_STOREDGE_BATTERY_POWER to 2) to float32WordSwappedBytes(1250.4f),
                (SolarEdgeRegisters.REG_STOREDGE_BATTERY_SOC to 2) to float32WordSwappedBytes(74.5f)
            )
        )

        val telemetry = SolarEdgeDataSource("192.168.1.150", 1502, 1, fakeClient).fetchTelemetry()

        assertEquals(4200, telemetry.pvPowerW)
        assertEquals(3500, telemetry.activePowerW)
        assertEquals(-600, telemetry.gridPowerW)
        assertEquals(4100, telemetry.loadPowerW)
        assertEquals(1250, telemetry.batteryPowerW)
        assertEquals(74.5, telemetry.batterySoc, 0.01)
        assertTrue(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
    }

    @Test
    fun testFetchStorEdgeDischargingAndIsolatedFailure() = runBlocking {
        val dischargingClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (SolarEdgeRegisters.REG_AC_POWER to 2) to sunSpecScaledBytes(2900, 0),
                (SolarEdgeRegisters.REG_DC_POWER to 2) to sunSpecScaledBytes(2000, 0),
                (SolarEdgeRegisters.REG_METER_AC_POWER to SolarEdgeRegisters.REG_METER_AC_POWER_QTY) to meterBlockBytes(150, 1), // +1500 W export
                (SolarEdgeRegisters.REG_STOREDGE_BATTERY_POWER to 2) to float32WordSwappedBytes(-900.2f),
                (SolarEdgeRegisters.REG_STOREDGE_BATTERY_SOC to 2) to float32WordSwappedBytes(38.0f)
            )
        )
        val discharging = SolarEdgeDataSource("192.168.1.150", 1502, 1, dischargingClient).fetchTelemetry()
        assertEquals(2000, discharging.pvPowerW)
        assertEquals(2900, discharging.activePowerW)
        assertEquals(1500, discharging.gridPowerW)
        assertEquals(1400, discharging.loadPowerW)
        assertEquals(-900, discharging.batteryPowerW)
        assertEquals(38.0, discharging.batterySoc, 0.01)
        assertTrue(discharging.hasBattery)
        assertTrue(discharging.hasMeter)

        val pvOnlyClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (SolarEdgeRegisters.REG_AC_POWER to 2) to sunSpecScaledBytes(310, 1),
                (SolarEdgeRegisters.REG_DC_POWER to 2) to sunSpecScaledBytes(320, 1)
            ),
            errors = mapOf(
                SolarEdgeRegisters.REG_METER_AC_POWER to ModbusPacket.ModbusException("No Meter", 0x02),
                SolarEdgeRegisters.REG_STOREDGE_BATTERY_POWER to ModbusPacket.ModbusException("No StorEdge", 0x02)
            )
        )
        val pvOnly = SolarEdgeDataSource("192.168.1.150", 1502, 1, pvOnlyClient).fetchTelemetry()
        assertEquals(3200, pvOnly.pvPowerW)
        assertEquals(3100, pvOnly.activePowerW)
        assertEquals(3100, pvOnly.loadPowerW)
        assertFalse(pvOnly.hasBattery)
        assertFalse(pvOnly.hasMeter)
    }

    @Test
    fun testBrandOrderFactoryAndMockSupport() = runBlocking {
        val brands = InverterBrand.entries
        val smaIdx = brands.indexOf(InverterBrand.SMA)
        assertEquals(InverterBrand.SOLAREDGE, brands[smaIdx + 1])
        assertEquals("SolarEdge", InverterBrand.SOLAREDGE.displayName)
        assertEquals(1502, InverterBrand.SOLAREDGE.defaultPort)

        assertEquals(InverterBrand.SOLAREDGE, InverterBrand.fromKey("SOLAREDGE"))
        assertEquals(InverterBrand.SOLAREDGE, InverterBrand.fromKey("storedge"))
        assertEquals(InverterBrand.SOLAREDGE, InverterBrand.fromKey("se"))

        val liveSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.SOLAREDGE,
                ipAddress = "192.168.1.150",
                port = 1502,
                unitId = 1
            )
        )
        assertTrue(liveSource is SolarEdgeDataSource)
        assertEquals(InverterBrand.SOLAREDGE, liveSource.brand)

        val mockSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.SOLAREDGE,
                hasSmartGuard = true,
                mockMode = true
            )
        )
        assertTrue(mockSource is MockDataSource)
        assertEquals(InverterBrand.SOLAREDGE, mockSource.brand)
        val mockTelemetry = mockSource.fetchTelemetry()
        assertTrue(mockTelemetry.isConnected)
        assertTrue(mockTelemetry.hasBattery)
        assertTrue(mockTelemetry.hasMeter)
        assertFalse(mockTelemetry.hasWallbox)
    }
}
