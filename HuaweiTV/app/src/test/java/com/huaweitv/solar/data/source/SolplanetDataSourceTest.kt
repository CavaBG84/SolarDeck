package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.SolplanetRegisters
import com.huaweitv.solar.data.model.AppSettings
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolplanetProtocol
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SolplanetDataSourceTest {

    private class FakeSolplanetModbusClient(
        private val inputRegisters: Map<Pair<Int, Int>, ByteArray> = emptyMap(),
        private val holdingRegisters: Map<Pair<Int, Int>, ByteArray> = emptyMap(),
        private val errors: Map<Int, Exception> = emptyMap()
    ) : ModbusTcpClient() {
        private var connected = false
        val inputQueries = mutableListOf<Pair<Int, Int>>()
        val holdingQueries = mutableListOf<Pair<Int, Int>>()

        override val isConnected: Boolean
            get() = connected

        override suspend fun ensureConnected(host: String, port: Int, connectDelayMs: Long) {
            connected = true
        }

        override suspend fun readInputRegisters(unitId: Int, startAddress: Int, quantity: Int): ByteArray {
            inputQueries.add(startAddress to quantity)
            errors[startAddress]?.let { throw it }
            return inputRegisters[startAddress to quantity]
                ?: throw IOException("Input register not mapped: $startAddress")
        }

        override suspend fun readHoldingRegisters(unitId: Int, startAddress: Int, quantity: Int): ByteArray {
            holdingQueries.add(startAddress to quantity)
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
    fun testFetchViaAisweiModbusWithHybridBatteryAndMeter() = runBlocking {
        val fakeClient = FakeSolplanetModbusClient(
            inputRegisters = mapOf(
                (SolplanetRegisters.REG_AISWEI_DAILY_YIELD to 2) to uint32Bytes(145L), // 14.5 kWh
                (SolplanetRegisters.REG_AISWEI_ACTIVE_POWER to 2) to int32Bytes(3200),
                (SolplanetRegisters.REG_AISWEI_METER_POWER to 2) to int32Bytes(1200),  // 1200 W export
                (SolplanetRegisters.REG_AISWEI_BATTERY_POWER to 2) to int32Bytes(900), // 900 W charge
                (SolplanetRegisters.REG_AISWEI_BATTERY_SOC to 1) to uint16Bytes(76)     // 76%
            )
        )

        val dataSource = SolplanetDataSource(
            ipAddress = "192.168.1.90",
            port = 502,
            unitId = 3,
            protocol = SolplanetProtocol.MODBUS_TCP,
            modbusClient = fakeClient
        )
        val telemetry = dataSource.fetchTelemetry()

        assertEquals(3200, telemetry.pvPowerW)
        assertEquals(3200, telemetry.activePowerW)
        assertEquals(14.5, telemetry.dailyYieldKWh, 0.001)
        assertEquals(1200, telemetry.gridPowerW)
        assertEquals(2000, telemetry.loadPowerW)
        assertEquals(76.0, telemetry.batterySoc, 0.01)
        assertEquals(900, telemetry.batteryPowerW)
        assertTrue(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
    }

    @Test
    fun testFetchViaSunSpecModbusFallback() = runBlocking {
        val acBytes = uint16Bytes(250) + uint16Bytes(1) // 250 * 10^1 = 2500 W
        val dcBytes = uint16Bytes(265) + uint16Bytes(1) // 265 * 10^1 = 2650 W
        val fakeClient = FakeSolplanetModbusClient(
            errors = mapOf(
                SolplanetRegisters.REG_AISWEI_DAILY_YIELD to ModbusPacket.ModbusException("Unsupported", 0x02)
            ),
            holdingRegisters = mapOf(
                (SolplanetRegisters.REG_SUNSPEC_MAGIC to 2) to uint32Bytes(SolplanetRegisters.SUNSPEC_MAGIC_VALUE),
                (SolplanetRegisters.REG_SUNSPEC_AC_POWER to 2) to acBytes,
                (SolplanetRegisters.REG_SUNSPEC_DC_POWER to 2) to dcBytes
            )
        )

        val dataSource = SolplanetDataSource(
            ipAddress = "192.168.1.90",
            port = 502,
            unitId = 1,
            protocol = SolplanetProtocol.MODBUS_TCP,
            modbusClient = fakeClient
        )
        val telemetry = dataSource.fetchTelemetry()

        assertEquals(2650, telemetry.pvPowerW)
        assertEquals(2500, telemetry.activePowerW)
        assertEquals(2500, telemetry.loadPowerW)
        assertFalse(telemetry.hasBattery)
        assertFalse(telemetry.hasMeter)
    }

    @Test
    fun testBrandResolutionAndFactoryCreation() {
        assertEquals(InverterBrand.SOLPLANET, InverterBrand.fromKey("SOLPLANET"))
        assertEquals(InverterBrand.SOLPLANET, InverterBrand.fromKey("aiswei"))

        val source = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.SOLPLANET,
                ipAddress = "192.168.1.90",
                port = 502,
                unitId = 3,
                solplanetProtocol = SolplanetProtocol.HTTP_API
            )
        )
        assertTrue(source is SolplanetDataSource)
        assertEquals(InverterBrand.SOLPLANET, source.brand)
    }
}
