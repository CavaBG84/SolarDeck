package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.ZcsAzzurroRegisters
import com.huaweitv.solar.data.model.AppSettings
import com.huaweitv.solar.data.model.InverterBrand
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ZcsAzzurroDataSourceTest {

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

    private fun uint16Bytes(value: Int): ByteArray = int16Bytes(value)

    private fun uint32Bytes(value: Long): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    @Test
    fun testFetchHydProfileWithBatteryAndMeter() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (ZcsAzzurroRegisters.REG_HYD_ACTIVE_POWER to 1) to int16Bytes(320),   // 3200 W
                (ZcsAzzurroRegisters.REG_HYD_GRID_POWER to 1) to int16Bytes(-45),    // -450 W import
                (ZcsAzzurroRegisters.REG_HYD_PV1_POWER to 1) to uint16Bytes(180),    // 1800 W
                (ZcsAzzurroRegisters.REG_HYD_PV2_POWER to 1) to uint16Bytes(160),    // 1600 W
                (ZcsAzzurroRegisters.REG_HYD_DAILY_YIELD to 2) to uint32Bytes(1525L),// 15.25 kWh
                (ZcsAzzurroRegisters.REG_HYD_BATTERY_POWER to 1) to int16Bytes(75),  // +750 W charge
                (ZcsAzzurroRegisters.REG_HYD_BATTERY_SOC to 1) to uint16Bytes(82)    // 82%
            )
        )

        val dataSource = ZcsAzzurroDataSource(
            ipAddress = "192.168.1.120",
            port = 502,
            unitId = 1,
            modbusClient = fakeClient
        )
        val telemetry = dataSource.fetchTelemetry()

        assertEquals(3400, telemetry.pvPowerW)
        assertEquals(3200, telemetry.activePowerW)
        assertEquals(-450, telemetry.gridPowerW)
        assertEquals(3650, telemetry.loadPowerW)
        assertEquals(15.25, telemetry.dailyYieldKWh, 0.001)
        assertEquals(750, telemetry.batteryPowerW)
        assertEquals(82.0, telemetry.batterySoc, 0.01)
        assertTrue(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
    }

    @Test
    fun testFetchHydProfileWithIsolatedBatteryErrorDegradesGracefully() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (ZcsAzzurroRegisters.REG_HYD_ACTIVE_POWER to 1) to int16Bytes(250),
                (ZcsAzzurroRegisters.REG_HYD_GRID_POWER to 1) to int16Bytes(50),
                (ZcsAzzurroRegisters.REG_HYD_PV1_POWER to 1) to uint16Bytes(260),
                (ZcsAzzurroRegisters.REG_HYD_PV2_POWER to 1) to uint16Bytes(0),
                (ZcsAzzurroRegisters.REG_HYD_DAILY_YIELD to 2) to uint32Bytes(1120L)
            ),
            errors = mapOf(
                ZcsAzzurroRegisters.REG_HYD_BATTERY_POWER to ModbusPacket.ModbusException("No BMS", 0x02)
            )
        )

        val dataSource = ZcsAzzurroDataSource("192.168.1.120", 502, 1, fakeClient)
        val telemetry = dataSource.fetchTelemetry()

        assertEquals(2600, telemetry.pvPowerW)
        assertEquals(2500, telemetry.activePowerW)
        assertEquals(500, telemetry.gridPowerW)
        assertEquals(2000, telemetry.loadPowerW)
        assertEquals(11.20, telemetry.dailyYieldKWh, 0.001)
        assertEquals(0, telemetry.batteryPowerW)
        assertEquals(0.0, telemetry.batterySoc, 0.01)
        assertFalse(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
    }

    @Test
    fun testFetchFallsBackToKtlOnHydAddressException() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            errors = mapOf(
                ZcsAzzurroRegisters.REG_HYD_ACTIVE_POWER to ModbusPacket.ModbusException("Illegal Data Address", 0x02)
            ),
            holdingRegisters = mapOf(
                (ZcsAzzurroRegisters.REG_KTL_PV1_POWER to 1) to uint16Bytes(120),    // 1200 W
                (ZcsAzzurroRegisters.REG_KTL_PV2_POWER to 1) to uint16Bytes(110),    // 1100 W
                (ZcsAzzurroRegisters.REG_KTL_ACTIVE_POWER to 1) to int16Bytes(215),  // 2150 W
                (ZcsAzzurroRegisters.REG_KTL_DAILY_YIELD to 1) to uint16Bytes(980)   // 9.80 kWh
            )
        )

        val dataSource = ZcsAzzurroDataSource("192.168.1.120", 502, 1, fakeClient)
        val telemetry = dataSource.fetchTelemetry()

        assertEquals(2300, telemetry.pvPowerW)
        assertEquals(2150, telemetry.activePowerW)
        assertEquals(2150, telemetry.loadPowerW)
        assertEquals(9.80, telemetry.dailyYieldKWh, 0.001)
        assertFalse(telemetry.hasBattery)
        assertFalse(telemetry.hasMeter)
    }

    @Test
    fun testBrandOrderFactoryAndMockSupport() = runBlocking {
        val brands = InverterBrand.entries
        val solplanetIdx = brands.indexOf(InverterBrand.SOLPLANET)
        assertEquals(InverterBrand.ZCS_AZZURRO, brands[solplanetIdx + 1])
        assertEquals("ZCS Azzurro", InverterBrand.ZCS_AZZURRO.displayName)
        assertEquals(502, InverterBrand.ZCS_AZZURRO.defaultPort)

        assertEquals(InverterBrand.ZCS_AZZURRO, InverterBrand.fromKey("ZCS_AZZURRO"))
        assertEquals(InverterBrand.ZCS_AZZURRO, InverterBrand.fromKey("ZCS"))
        assertEquals(InverterBrand.ZCS_AZZURRO, InverterBrand.fromKey("zucchetti"))

        val liveSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.ZCS_AZZURRO,
                ipAddress = "192.168.1.120",
                port = 502,
                unitId = 1
            )
        )
        assertTrue(liveSource is ZcsAzzurroDataSource)
        assertEquals(InverterBrand.ZCS_AZZURRO, liveSource.brand)

        val mockSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.ZCS_AZZURRO,
                hasSmartGuard = true,
                mockMode = true
            )
        )
        assertTrue(mockSource is MockDataSource)
        assertEquals(InverterBrand.ZCS_AZZURRO, mockSource.brand)
        val mockTelemetry = mockSource.fetchTelemetry()
        assertTrue(mockTelemetry.isConnected)
        assertTrue(mockTelemetry.hasBattery)
        assertTrue(mockTelemetry.hasMeter)
        assertFalse(mockTelemetry.hasWallbox)
    }
}
