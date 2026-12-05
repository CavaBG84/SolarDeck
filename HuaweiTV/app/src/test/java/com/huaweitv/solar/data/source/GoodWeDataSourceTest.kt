package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.GoodWeRegisters
import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.model.AppSettings
import com.huaweitv.solar.data.model.InverterBrand
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class GoodWeDataSourceTest {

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
    fun testFetchEtHybridWithBatteryAndMeter() = runBlocking {
        val chargingClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (GoodWeRegisters.REG_ACTIVE_POWER to 2) to int32Bytes(4500),
                (GoodWeRegisters.REG_PV1_POWER to 2) to uint32Bytes(2800L),
                (GoodWeRegisters.REG_PV2_POWER to 2) to uint32Bytes(2400L),
                (GoodWeRegisters.REG_PV3_POWER to 2) to uint32Bytes(GoodWeRegisters.NAN_U32),
                (GoodWeRegisters.REG_PV4_POWER to 2) to uint32Bytes(GoodWeRegisters.NAN_U32),
                (GoodWeRegisters.REG_GRID_POWER to 2) to int32Bytes(1200), // + Export
                (GoodWeRegisters.REG_DAILY_YIELD to 2) to uint32Bytes(184L), // 18.4 kWh
                (GoodWeRegisters.REG_BATTERY_POWER to 2) to int32Bytes(-700), // GoodWe - = Charge -> +700 SolarDeck
                (GoodWeRegisters.REG_BATTERY_SOC to 1) to uint16Bytes(68)
            )
        )

        val charging = GoodWeDataSource("192.168.1.160", 502, GoodWeRegisters.DEFAULT_UNIT_ID, chargingClient)
            .fetchTelemetry()

        assertEquals(5200, charging.pvPowerW)
        assertEquals(4500, charging.activePowerW)
        assertEquals(1200, charging.gridPowerW)
        assertEquals(3300, charging.loadPowerW)
        assertEquals(18.4, charging.dailyYieldKWh, 0.01)
        assertEquals(700, charging.batteryPowerW)
        assertEquals(68.0, charging.batterySoc, 0.01)
        assertTrue(charging.hasBattery)
        assertTrue(charging.hasMeter)

        val dischargingClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (GoodWeRegisters.REG_ACTIVE_POWER to 2) to int32Bytes(3000),
                (GoodWeRegisters.REG_PV1_POWER to 2) to uint32Bytes(1900L),
                (GoodWeRegisters.REG_GRID_POWER to 2) to int32Bytes(-450), // - Import
                (GoodWeRegisters.REG_DAILY_YIELD to 2) to uint32Bytes(125L),
                (GoodWeRegisters.REG_BATTERY_POWER to 2) to int32Bytes(1150), // GoodWe + = Discharge -> -1150 SolarDeck
                (GoodWeRegisters.REG_BATTERY_SOC to 1) to uint16Bytes(42)
            )
        )

        val discharging = GoodWeDataSource("192.168.1.160", 502, GoodWeRegisters.DEFAULT_UNIT_ID, dischargingClient)
            .fetchTelemetry()

        assertEquals(1900, discharging.pvPowerW)
        assertEquals(3000, discharging.activePowerW)
        assertEquals(-450, discharging.gridPowerW)
        assertEquals(3450, discharging.loadPowerW)
        assertEquals(-1150, discharging.batteryPowerW)
        assertEquals(42.0, discharging.batterySoc, 0.01)
        assertTrue(discharging.hasBattery)
        assertTrue(discharging.hasMeter)
    }

    @Test
    fun testFetchDnsStringAndIsolatedBatteryError() = runBlocking {
        val dnsClient = FakeModbusTcpClient(
            holdingRegisters = mapOf(
                (GoodWeRegisters.REG_ACTIVE_POWER to 2) to int32Bytes(3400),
                (GoodWeRegisters.REG_PV1_POWER to 2) to uint32Bytes(3600L),
                (GoodWeRegisters.REG_DAILY_YIELD to 2) to uint32Bytes(142L)
            ),
            errors = mapOf(
                GoodWeRegisters.REG_GRID_POWER to ModbusPacket.ModbusException("No Meter", 0x02),
                GoodWeRegisters.REG_BATTERY_POWER to ModbusPacket.ModbusException("No Battery", 0x02)
            )
        )

        val telemetry = GoodWeDataSource("192.168.1.161", 502, GoodWeRegisters.DEFAULT_UNIT_ID, dnsClient)
            .fetchTelemetry()

        assertEquals(3600, telemetry.pvPowerW)
        assertEquals(3400, telemetry.activePowerW)
        assertEquals(0, telemetry.gridPowerW)
        assertEquals(3400, telemetry.loadPowerW)
        assertEquals(14.2, telemetry.dailyYieldKWh, 0.01)
        assertEquals(0, telemetry.batteryPowerW)
        assertEquals(0.0, telemetry.batterySoc, 0.01)
        assertFalse(telemetry.hasBattery)
        assertFalse(telemetry.hasMeter)
    }

    @Test
    fun testBrandOrderDefaultUnitId247FactoryAndMockSupport() = runBlocking {
        val brands = InverterBrand.entries
        val seIdx = brands.indexOf(InverterBrand.SOLAREDGE)
        assertEquals(InverterBrand.GOODWE, brands[seIdx + 1])
        assertEquals("GoodWe", InverterBrand.GOODWE.displayName)
        assertEquals(502, InverterBrand.GOODWE.defaultPort)
        assertEquals(247, GoodWeRegisters.DEFAULT_UNIT_ID)

        assertEquals(InverterBrand.GOODWE, InverterBrand.fromKey("GOODWE"))
        assertEquals(InverterBrand.GOODWE, InverterBrand.fromKey("goodwe_et"))
        assertEquals(InverterBrand.GOODWE, InverterBrand.fromKey("goodwe_modbus"))

        val liveSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.GOODWE,
                ipAddress = "192.168.1.160",
                port = 502,
                unitId = 247
            )
        )
        assertTrue(liveSource is GoodWeDataSource)
        assertEquals(InverterBrand.GOODWE, liveSource.brand)

        val mockSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.GOODWE,
                hasSmartGuard = true,
                mockMode = true
            )
        )
        assertTrue(mockSource is MockDataSource)
        assertEquals(InverterBrand.GOODWE, mockSource.brand)
        val mockTelemetry = mockSource.fetchTelemetry()
        assertTrue(mockTelemetry.isConnected)
        assertTrue(mockTelemetry.hasBattery)
        assertTrue(mockTelemetry.hasMeter)
        assertFalse(mockTelemetry.hasWallbox)
    }
}
