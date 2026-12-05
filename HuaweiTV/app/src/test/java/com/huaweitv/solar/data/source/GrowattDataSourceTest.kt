package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.GrowattRegisters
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

class GrowattDataSourceTest {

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
    fun testFetchSphHybridWithBatteryAndGridExportScaling() = runBlocking {
        val fakeClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (GrowattRegisters.REG_PV_TOTAL_POWER to 2) to uint32Bytes(48500L), // 4850.0 W
                (GrowattRegisters.REG_ACTIVE_POWER to 2) to uint32Bytes(42000L), // 4200.0 W
                (GrowattRegisters.REG_DAILY_YIELD to 2) to uint32Bytes(196L), // 19.6 kWh
                (GrowattRegisters.REG_GRID_IMPORT to 2) to uint32Bytes(0L),
                (GrowattRegisters.REG_GRID_EXPORT to 2) to uint32Bytes(11000L), // +1100.0 W export
                (GrowattRegisters.REG_BATTERY_SOC to 1) to uint16Bytes(72),
                (GrowattRegisters.REG_BATTERY_DISCHARGE to 2) to uint32Bytes(0L),
                (GrowattRegisters.REG_BATTERY_CHARGE to 2) to uint32Bytes(6500L) // +650.0 W charging
            )
        )

        val telemetry = GrowattDataSource("192.168.1.170", 502, GrowattRegisters.DEFAULT_UNIT_ID, fakeClient)
            .fetchTelemetry()

        assertEquals(4850, telemetry.pvPowerW)
        assertEquals(4200, telemetry.activePowerW)
        assertEquals(1100, telemetry.gridPowerW)
        assertEquals(3100, telemetry.loadPowerW)
        assertEquals(19.6, telemetry.dailyYieldKWh, 0.01)
        assertEquals(650, telemetry.batteryPowerW)
        assertEquals(72.0, telemetry.batterySoc, 0.01)
        assertTrue(telemetry.hasBattery)
        assertTrue(telemetry.hasMeter)
    }

    @Test
    fun testFallbackMeter1021AndBatteryDischargeAndStringOnlyProfile() = runBlocking {
        // 1. Hybrid SPH using fallback REG_METER_POWER (1021, INT32 / 10.0) & discharging battery
        val fallbackMeterClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (GrowattRegisters.REG_PV_TOTAL_POWER to 2) to uint32Bytes(25000L), // 2500 W
                (GrowattRegisters.REG_ACTIVE_POWER to 2) to uint32Bytes(34000L), // 3400 W
                (GrowattRegisters.REG_DAILY_YIELD to 2) to uint32Bytes(148L), // 14.8 kWh
                (GrowattRegisters.REG_METER_POWER to 2) to int32Bytes(-6000), // -600 W import
                (GrowattRegisters.REG_BATTERY_SOC to 1) to uint16Bytes(46),
                (GrowattRegisters.REG_BATTERY_DISCHARGE to 2) to uint32Bytes(9200L), // -920 W discharge
                (GrowattRegisters.REG_BATTERY_CHARGE to 2) to uint32Bytes(0L)
            ),
            errors = mapOf(
                GrowattRegisters.REG_GRID_IMPORT to ModbusPacket.ModbusException("No 3041 meter", 0x02)
            )
        )

        val sphTelemetry = GrowattDataSource("192.168.1.171", 502, GrowattRegisters.DEFAULT_UNIT_ID, fallbackMeterClient)
            .fetchTelemetry()

        assertEquals(2500, sphTelemetry.pvPowerW)
        assertEquals(3400, sphTelemetry.activePowerW)
        assertEquals(-600, sphTelemetry.gridPowerW)
        assertEquals(4000, sphTelemetry.loadPowerW)
        assertEquals(14.8, sphTelemetry.dailyYieldKWh, 0.01)
        assertEquals(-920, sphTelemetry.batteryPowerW)
        assertEquals(46.0, sphTelemetry.batterySoc, 0.01)
        assertTrue(sphTelemetry.hasBattery)
        assertTrue(sphTelemetry.hasMeter)

        // 2. String-only inverter (MOD/MID/TL-X) without meter or battery
        val stringOnlyClient = FakeModbusTcpClient(
            inputRegisters = mapOf(
                (GrowattRegisters.REG_PV_TOTAL_POWER to 2) to uint32Bytes(36000L), // 3600 W
                (GrowattRegisters.REG_ACTIVE_POWER to 2) to uint32Bytes(35000L), // 3500 W
                (GrowattRegisters.REG_DAILY_YIELD to 2) to uint32Bytes(150L) // 15.0 kWh
            ),
            errors = mapOf(
                GrowattRegisters.REG_GRID_IMPORT to ModbusPacket.ModbusException("No 3041", 0x02),
                GrowattRegisters.REG_METER_POWER to ModbusPacket.ModbusException("No 1021", 0x02),
                GrowattRegisters.REG_BATTERY_SOC to ModbusPacket.ModbusException("No Battery", 0x02)
            )
        )

        val stringTelemetry = GrowattDataSource("192.168.1.172", 502, GrowattRegisters.DEFAULT_UNIT_ID, stringOnlyClient)
            .fetchTelemetry()

        assertEquals(3600, stringTelemetry.pvPowerW)
        assertEquals(3500, stringTelemetry.activePowerW)
        assertEquals(0, stringTelemetry.gridPowerW)
        assertEquals(3500, stringTelemetry.loadPowerW)
        assertEquals(15.0, stringTelemetry.dailyYieldKWh, 0.01)
        assertEquals(0, stringTelemetry.batteryPowerW)
        assertEquals(0.0, stringTelemetry.batterySoc, 0.01)
        assertFalse(stringTelemetry.hasBattery)
        assertFalse(stringTelemetry.hasMeter)
    }

    @Test
    fun testBrandOrderFactoryAndMockSupport() = runBlocking {
        val brands = InverterBrand.entries
        val goodWeIdx = brands.indexOf(InverterBrand.GOODWE)
        assertEquals(InverterBrand.GROWATT, brands[goodWeIdx + 1])
        assertEquals("Growatt", InverterBrand.GROWATT.displayName)
        assertEquals(502, InverterBrand.GROWATT.defaultPort)
        assertEquals(1, GrowattRegisters.DEFAULT_UNIT_ID)

        assertEquals(InverterBrand.GROWATT, InverterBrand.fromKey("GROWATT"))
        assertEquals(InverterBrand.GROWATT, InverterBrand.fromKey("growatt_sph"))
        assertEquals(InverterBrand.GROWATT, InverterBrand.fromKey("growatt_min"))

        val liveSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.GROWATT,
                ipAddress = "192.168.1.170",
                port = 502,
                unitId = 1
            )
        )
        assertTrue(liveSource is GrowattDataSource)
        assertEquals(InverterBrand.GROWATT, liveSource.brand)

        val mockSource = InverterDataSourceFactory.create(
            AppSettings(
                inverterBrand = InverterBrand.GROWATT,
                hasSmartGuard = true,
                mockMode = true
            )
        )
        assertTrue(mockSource is MockDataSource)
        assertEquals(InverterBrand.GROWATT, mockSource.brand)
        val mockTelemetry = mockSource.fetchTelemetry()
        assertTrue(mockTelemetry.isConnected)
        assertTrue(mockTelemetry.hasBattery)
        assertTrue(mockTelemetry.hasMeter)
        assertFalse(mockTelemetry.hasWallbox)
    }
}
