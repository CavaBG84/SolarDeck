package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.SungrowRegisters
import com.huaweitv.solar.data.model.AppSettings
import com.huaweitv.solar.data.model.InverterBrand
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SungrowDataSourceTest {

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

    private fun int16Bytes(value: Int): ByteArray = byteArrayOf(
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    private fun uint16Bytes(value: Int): ByteArray = int16Bytes(value)

    private fun int32WordSwappedBytes(value: Int): ByteArray {
        val low = value and 0xFFFF
        val high = (value ushr 16) and 0xFFFF
        return uint16Bytes(low) + uint16Bytes(high)
    }

    private fun uint32WordSwappedBytes(value: Long): ByteArray {
        val low = (value and 0xFFFFL).toInt()
        val high = ((value ushr 16) and 0xFFFFL).toInt()
        return uint16Bytes(low) + uint16Bytes(high)
    }

    @Test
    fun testFetchHybridShWithBatteryAndWordSwapped32BitRegisters() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (SungrowRegisters.REG_PV_POWER to 2) to uint32WordSwappedBytes(70000L), // > 65535 W verifies high word
                (SungrowRegisters.REG_DAILY_YIELD to 1) to uint16Bytes(184),            // 18.4 kWh
                (SungrowRegisters.REG_HYBRID_ACTIVE_POWER to 2) to int32WordSwappedBytes(3450),
                (SungrowRegisters.REG_HYBRID_GRID_POWER to 2) to int32WordSwappedBytes(-650), // 650 W import
                (SungrowRegisters.REG_BATTERY_POWER to 1) to int16Bytes(950),           // +950 W charge
                (SungrowRegisters.REG_BATTERY_SOC to 1) to uint16Bytes(765)             // 76.5%
            )
        )

        val dataSource = SungrowDataSource("192.168.1.130", 502, 1, fakeClient)
        val telemetry = dataSource.fetchTelemetry()

        assertEquals(70000, telemetry.pvPowerW)
        assertEquals(18.4, telemetry.dailyYieldKWh, 0.001)
        assertEquals(3450, telemetry.activePowerW)
        assertEquals(-650, telemetry.gridPowerW)
        assertEquals(4100, telemetry.loadPowerW)
        assertEquals(950, telemetry.batteryPowerW)
        assertEquals(76.5, telemetry.batterySoc, 0.01)
        assertTrue(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
    }

    @Test
    fun testFetchHybridShNegativeBatteryDischargeAndIsolatedError() = runBlocking {
        val dischargingClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (SungrowRegisters.REG_PV_POWER to 2) to uint32WordSwappedBytes(1400L),
                (SungrowRegisters.REG_DAILY_YIELD to 1) to uint16Bytes(95),
                (SungrowRegisters.REG_HYBRID_ACTIVE_POWER to 2) to int32WordSwappedBytes(2200),
                (SungrowRegisters.REG_HYBRID_GRID_POWER to 2) to int32WordSwappedBytes(100),
                (SungrowRegisters.REG_BATTERY_POWER to 1) to int16Bytes(-800), // discharge
                (SungrowRegisters.REG_BATTERY_SOC to 1) to uint16Bytes(420)
            )
        )
        val discharging = SungrowDataSource("192.168.1.130", 502, 1, dischargingClient).fetchTelemetry()
        assertEquals(-800, discharging.batteryPowerW)
        assertEquals(42.0, discharging.batterySoc, 0.01)
        assertEquals(2100, discharging.loadPowerW)
        assertTrue(discharging.hasBattery)

        val noBatClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (SungrowRegisters.REG_PV_POWER to 2) to uint32WordSwappedBytes(2600L),
                (SungrowRegisters.REG_DAILY_YIELD to 1) to uint16Bytes(112),
                (SungrowRegisters.REG_HYBRID_ACTIVE_POWER to 2) to int32WordSwappedBytes(2500),
                (SungrowRegisters.REG_HYBRID_GRID_POWER to 2) to int32WordSwappedBytes(500)
            ),
            errors = mapOf(
                SungrowRegisters.REG_BATTERY_POWER to ModbusPacket.ModbusException("No BMS", 0x02)
            )
        )
        val noBat = SungrowDataSource("192.168.1.130", 502, 1, noBatClient).fetchTelemetry()
        assertEquals(2600, noBat.pvPowerW)
        assertEquals(2500, noBat.activePowerW)
        assertEquals(500, noBat.gridPowerW)
        assertEquals(2000, noBat.loadPowerW)
        assertEquals(0, noBat.batteryPowerW)
        assertEquals(0.0, noBat.batterySoc, 0.01)
        assertFalse(noBat.hasBattery)
        assertTrue(noBat.hasMeter)
    }

    @Test
    fun testFetchFallsBackToStringSgActiveAndGridPower() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            errors = mapOf(
                SungrowRegisters.REG_HYBRID_ACTIVE_POWER to ModbusPacket.ModbusException("Illegal Data Address", 0x02),
                SungrowRegisters.REG_HYBRID_GRID_POWER to ModbusPacket.ModbusException("Illegal Data Address", 0x02),
                SungrowRegisters.REG_BATTERY_POWER to ModbusPacket.ModbusException("Illegal Data Address", 0x02)
            ),
            inputRegisters = mapOf(
                (SungrowRegisters.REG_PV_POWER to 2) to uint32WordSwappedBytes(5620L),
                (SungrowRegisters.REG_DAILY_YIELD to 1) to uint16Bytes(246),
                (SungrowRegisters.REG_STRING_ACTIVE_POWER to 2) to int32WordSwappedBytes(5400),
                (SungrowRegisters.REG_STRING_GRID_POWER to 2) to int32WordSwappedBytes(1200)
            )
        )

        val dataSource = SungrowDataSource("192.168.1.130", 502, 1, fakeClient)
        val telemetry = dataSource.fetchTelemetry()

        assertEquals(5620, telemetry.pvPowerW)
        assertEquals(5400, telemetry.activePowerW)
        assertEquals(1200, telemetry.gridPowerW)
        assertEquals(4200, telemetry.loadPowerW)
        assertEquals(24.6, telemetry.dailyYieldKWh, 0.001)
        assertFalse(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
    }

    @Test
    fun testBrandOrderFactoryAndMockSupport() = runBlocking {
        val brands = InverterBrand.entries
        val zcsIdx = brands.indexOf(InverterBrand.ZCS_AZZURRO)
        assertEquals(InverterBrand.SUNGROW, brands[zcsIdx + 1])
        assertEquals("Sungrow", InverterBrand.SUNGROW.displayName)
        assertEquals(502, InverterBrand.SUNGROW.defaultPort)

        assertEquals(InverterBrand.SUNGROW, InverterBrand.fromKey("SUNGROW"))
        assertEquals(InverterBrand.SUNGROW, InverterBrand.fromKey("sungrow_sh"))
        assertEquals(InverterBrand.SUNGROW, InverterBrand.fromKey("winet"))

        val liveSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.SUNGROW,
                ipAddress = "192.168.1.130",
                port = 502,
                unitId = 1
            )
        )
        assertTrue(liveSource is SungrowDataSource)
        assertEquals(InverterBrand.SUNGROW, liveSource.brand)

        val mockSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.SUNGROW,
                hasSmartGuard = true,
                mockMode = true
            )
        )
        assertTrue(mockSource is MockDataSource)
        assertEquals(InverterBrand.SUNGROW, mockSource.brand)
        val mockTelemetry = mockSource.fetchTelemetry()
        assertTrue(mockTelemetry.isConnected)
        assertTrue(mockTelemetry.hasBattery)
        assertTrue(mockTelemetry.hasMeter)
        assertFalse(mockTelemetry.hasWallbox)
    }
}
