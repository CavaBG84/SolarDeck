package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.SolisRegisters
import com.huaweitv.solar.data.model.AppSettings
import com.huaweitv.solar.data.model.InverterBrand
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SolisDataSourceTest {

    private class FakeModbusTcpClient(
        private val inputRegisters: Map<Pair<Int, Int>, ByteArray> = emptyMap(),
        private val errors: Map<Int, Exception> = emptyMap()
    ) : ModbusTcpClient() {
        private var connected = false
        val queries = mutableListOf<Pair<Int, Int>>()

        override val isConnected: Boolean
            get() = connected

        override suspend fun ensureConnected(host: String, port: Int, connectDelayMs: Long) {
            connected = true
        }

        override suspend fun readInputRegisters(unitId: Int, startAddress: Int, quantity: Int): ByteArray {
            queries.add(startAddress to quantity)
            errors[startAddress]?.let { throw it }
            return inputRegisters[startAddress to quantity]
                ?: throw IOException("Input register not mapped: $startAddress")
        }

        override fun close() {
            connected = false
        }
    }

    private fun int32Bytes(value: Int): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    private fun uint32Bytes(value: Long): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    private fun uint16Bytes(value: Int): ByteArray = byteArrayOf(
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    @Test
    fun testFetchHybridRhiS6WithBatteryDirAndMeter() = runBlocking {
        val chargingClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (SolisRegisters.REG_HYBRID_PV_POWER to 2) to uint32Bytes(5400L),
                (SolisRegisters.REG_HYBRID_ACTIVE_POWER to 2) to int32Bytes(4100),
                (SolisRegisters.REG_HYBRID_DAILY_YIELD to 1) to uint16Bytes(214),
                (SolisRegisters.REG_HYBRID_GRID_POWER to 2) to int32Bytes(1350), // + Export
                (SolisRegisters.REG_HYBRID_BATTERY_DIR to 1) to uint16Bytes(0), // 0 = Charge
                (SolisRegisters.REG_HYBRID_BATTERY_SOC to 1) to uint16Bytes(81),
                (SolisRegisters.REG_HYBRID_BATTERY_POWER to 2) to uint32Bytes(1200L) // +1200 W
            )
        )

        val charging = SolisDataSource("192.168.1.180", 502, SolisRegisters.DEFAULT_UNIT_ID, chargingClient)
            .fetchTelemetry()

        assertEquals(5400, charging.pvPowerW)
        assertEquals(4100, charging.activePowerW)
        assertEquals(1350, charging.gridPowerW)
        assertEquals(2750, charging.loadPowerW)
        assertEquals(21.4, charging.dailyYieldKWh, 0.01)
        assertEquals(1200, charging.batteryPowerW)
        assertEquals(81.0, charging.batterySoc, 0.01)
        assertTrue(charging.hasBattery)
        assertTrue(charging.hasMeter)

        val dischargingClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (SolisRegisters.REG_HYBRID_PV_POWER to 2) to uint32Bytes(2100L),
                (SolisRegisters.REG_HYBRID_ACTIVE_POWER to 2) to int32Bytes(3200),
                (SolisRegisters.REG_HYBRID_DAILY_YIELD to 1) to uint16Bytes(112),
                (SolisRegisters.REG_HYBRID_GRID_POWER to 2) to int32Bytes(-550), // - Import
                (SolisRegisters.REG_HYBRID_BATTERY_DIR to 1) to uint16Bytes(1), // 1 = Discharge
                (SolisRegisters.REG_HYBRID_BATTERY_SOC to 1) to uint16Bytes(39),
                (SolisRegisters.REG_HYBRID_BATTERY_POWER to 2) to uint32Bytes(950L) // -> -950 W
            )
        )

        val discharging = SolisDataSource("192.168.1.180", 502, SolisRegisters.DEFAULT_UNIT_ID, dischargingClient)
            .fetchTelemetry()

        assertEquals(2100, discharging.pvPowerW)
        assertEquals(3200, discharging.activePowerW)
        assertEquals(-550, discharging.gridPowerW)
        assertEquals(3750, discharging.loadPowerW)
        assertEquals(-950, discharging.batteryPowerW)
        assertEquals(39.0, discharging.batterySoc, 0.01)
        assertTrue(discharging.hasBattery)
        assertTrue(discharging.hasMeter)
    }

    @Test
    fun testFallbackToStringS5S6OnModbusException() = runBlocking {
        val stringClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (SolisRegisters.REG_STRING_ACTIVE_POWER to 2) to uint32Bytes(3800L),
                (SolisRegisters.REG_STRING_PV_POWER to 2) to uint32Bytes(3950L),
                (SolisRegisters.REG_STRING_DAILY_YIELD to 1) to uint16Bytes(167)
            ),
            errors = mapOf(
                SolisRegisters.REG_HYBRID_PV_POWER to ModbusPacket.ModbusException("Illegal 33057", 0x02)
            )
        )

        val source = SolisDataSource("192.168.1.181", 502, SolisRegisters.DEFAULT_UNIT_ID, stringClient)
        val first = source.fetchTelemetry()

        assertEquals(3950, first.pvPowerW)
        assertEquals(3800, first.activePowerW)
        assertEquals(0, first.gridPowerW)
        assertEquals(3800, first.loadPowerW)
        assertEquals(16.7, first.dailyYieldKWh, 0.01)
        assertEquals(0, first.batteryPowerW)
        assertEquals(0.0, first.batterySoc, 0.01)
        assertFalse(first.hasBattery)
        assertFalse(first.hasMeter)

        // Cached fallback skips 33057 on subsequent polls
        stringClient.queries.clear()
        source.fetchTelemetry()
        assertFalse(stringClient.queries.any { it.first == SolisRegisters.REG_HYBRID_PV_POWER })
        assertTrue(stringClient.queries.any { it.first == SolisRegisters.REG_STRING_ACTIVE_POWER })
    }

    @Test
    fun testBrandOrderFactoryAndMockSupport() = runBlocking {
        val brands = InverterBrand.entries
        val growattIdx = brands.indexOf(InverterBrand.GROWATT)
        assertEquals(InverterBrand.SOLIS, brands[growattIdx + 1])
        assertEquals("Solis", InverterBrand.SOLIS.displayName)
        assertEquals(502, InverterBrand.SOLIS.defaultPort)
        assertEquals(1, SolisRegisters.DEFAULT_UNIT_ID)

        assertEquals(InverterBrand.SOLIS, InverterBrand.fromKey("SOLIS"))
        assertEquals(InverterBrand.SOLIS, InverterBrand.fromKey("ginlong"))
        assertEquals(InverterBrand.SOLIS, InverterBrand.fromKey("solis_rhi"))

        val liveSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.SOLIS,
                ipAddress = "192.168.1.180",
                port = 502,
                unitId = 1
            )
        )
        assertTrue(liveSource is SolisDataSource)
        assertEquals(InverterBrand.SOLIS, liveSource.brand)

        val mockSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.SOLIS,
                hasSmartGuard = true,
                mockMode = true
            )
        )
        assertTrue(mockSource is MockDataSource)
        assertEquals(InverterBrand.SOLIS, mockSource.brand)
        val mockTelemetry = mockSource.fetchTelemetry()
        assertTrue(mockTelemetry.isConnected)
        assertTrue(mockTelemetry.hasBattery)
        assertTrue(mockTelemetry.hasMeter)
        assertFalse(mockTelemetry.hasWallbox)
    }
}
