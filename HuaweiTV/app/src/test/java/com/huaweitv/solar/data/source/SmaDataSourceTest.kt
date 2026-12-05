package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.SmaRegisters
import com.huaweitv.solar.data.model.AppSettings
import com.huaweitv.solar.data.model.InverterBrand
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SmaDataSourceTest {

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

    @Test
    fun testFetchTripowerSmartEnergyWithBatteryAndMeter() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (SmaRegisters.REG_ACTIVE_POWER to 2) to int32Bytes(3800),
                (SmaRegisters.REG_PV_POWER_1 to 2) to int32Bytes(2600),
                (SmaRegisters.REG_PV_POWER_2 to 2) to int32Bytes(1800),
                (SmaRegisters.REG_DAILY_YIELD to 2) to uint32Bytes(19500L), // 19.5 kWh
                (SmaRegisters.REG_GRID_IMPORT to 2) to uint32Bytes(250L),
                (SmaRegisters.REG_GRID_EXPORT to 2) to uint32Bytes(0L),
                (SmaRegisters.REG_BATTERY_SOC to 2) to uint32Bytes(68L),
                (SmaRegisters.REG_BATTERY_CHARGE_POWER to 2) to uint32Bytes(850L),
                (SmaRegisters.REG_BATTERY_DISCHARGE_POWER to 2) to uint32Bytes(0L)
            )
        )

        val telemetry = SmaDataSource("192.168.1.140", 502, 3, fakeClient).fetchTelemetry()

        assertEquals(4400, telemetry.pvPowerW)
        assertEquals(3800, telemetry.activePowerW)
        assertEquals(-250, telemetry.gridPowerW)
        assertEquals(4050, telemetry.loadPowerW)
        assertEquals(19.5, telemetry.dailyYieldKWh, 0.001)
        assertEquals(850, telemetry.batteryPowerW)
        assertEquals(68.0, telemetry.batterySoc, 0.01)
        assertTrue(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
    }

    @Test
    fun testFetchTripowerDischargeAndExport() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (SmaRegisters.REG_ACTIVE_POWER to 2) to int32Bytes(3200),
                (SmaRegisters.REG_PV_POWER_1 to 2) to int32Bytes(2500),
                (SmaRegisters.REG_PV_POWER_2 to 2) to int32Bytes(SmaRegisters.NAN_S32),
                (SmaRegisters.REG_DAILY_YIELD to 2) to uint32Bytes(12000L),
                (SmaRegisters.REG_GRID_IMPORT to 2) to uint32Bytes(0L),
                (SmaRegisters.REG_GRID_EXPORT to 2) to uint32Bytes(1400L),
                (SmaRegisters.REG_BATTERY_SOC to 2) to uint32Bytes(45L),
                (SmaRegisters.REG_BATTERY_CHARGE_POWER to 2) to uint32Bytes(0L),
                (SmaRegisters.REG_BATTERY_DISCHARGE_POWER to 2) to uint32Bytes(700L)
            )
        )

        val telemetry = SmaDataSource("192.168.1.140", 502, 3, fakeClient).fetchTelemetry()

        assertEquals(2500, telemetry.pvPowerW)
        assertEquals(3200, telemetry.activePowerW)
        assertEquals(1400, telemetry.gridPowerW)
        assertEquals(1800, telemetry.loadPowerW)
        assertEquals(-700, telemetry.batteryPowerW)
        assertEquals(45.0, telemetry.batterySoc, 0.01)
        assertTrue(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
    }

    @Test
    fun testNanSentinelsDegradeCleanlyOnNightStandbyOrPvOnly() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (SmaRegisters.REG_ACTIVE_POWER to 2) to int32Bytes(SmaRegisters.NAN_S32),
                (SmaRegisters.REG_PV_POWER_1 to 2) to int32Bytes(SmaRegisters.NAN_S32),
                (SmaRegisters.REG_PV_POWER_2 to 2) to int32Bytes(SmaRegisters.NAN_S32),
                (SmaRegisters.REG_DAILY_YIELD to 2) to uint32Bytes(SmaRegisters.NAN_U32),
                (SmaRegisters.REG_GRID_IMPORT to 2) to uint32Bytes(SmaRegisters.NAN_U32),
                (SmaRegisters.REG_GRID_EXPORT to 2) to uint32Bytes(SmaRegisters.NAN_U32),
                (SmaRegisters.REG_BATTERY_SOC to 2) to uint32Bytes(SmaRegisters.NAN_U32),
                (SmaRegisters.REG_BATTERY_CHARGE_POWER to 2) to uint32Bytes(SmaRegisters.NAN_U32),
                (SmaRegisters.REG_BATTERY_DISCHARGE_POWER to 2) to uint32Bytes(SmaRegisters.NAN_U32)
            )
        )

        val telemetry = SmaDataSource("192.168.1.140", 502, 3, fakeClient).fetchTelemetry()

        assertEquals(0, telemetry.pvPowerW)
        assertEquals(0, telemetry.activePowerW)
        assertEquals(0, telemetry.gridPowerW)
        assertEquals(0, telemetry.loadPowerW)
        assertEquals(0.0, telemetry.dailyYieldKWh, 0.001)
        assertFalse(telemetry.hasBattery)
        assertFalse(telemetry.hasMeter)
    }

    @Test
    fun testBrandOrderFactoryAndMockSupport() = runBlocking {
        val brands = InverterBrand.entries
        val sungrowIdx = brands.indexOf(InverterBrand.SUNGROW)
        assertEquals(InverterBrand.SMA, brands[sungrowIdx + 1])
        assertEquals("SMA", InverterBrand.SMA.displayName)
        assertEquals(502, InverterBrand.SMA.defaultPort)

        assertEquals(InverterBrand.SMA, InverterBrand.fromKey("SMA"))
        assertEquals(InverterBrand.SMA, InverterBrand.fromKey("sunny_boy"))
        assertEquals(InverterBrand.SMA, InverterBrand.fromKey("sunny_tripower"))

        val liveSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.SMA,
                ipAddress = "192.168.1.140",
                port = 502,
                unitId = 3
            )
        )
        assertTrue(liveSource is SmaDataSource)
        assertEquals(InverterBrand.SMA, liveSource.brand)

        val mockSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.SMA,
                hasSmartGuard = true,
                mockMode = true
            )
        )
        assertTrue(mockSource is MockDataSource)
        assertEquals(InverterBrand.SMA, mockSource.brand)
        val mockTelemetry = mockSource.fetchTelemetry()
        assertTrue(mockTelemetry.isConnected)
        assertTrue(mockTelemetry.hasBattery)
        assertTrue(mockTelemetry.hasMeter)
        assertFalse(mockTelemetry.hasWallbox)
    }
}
