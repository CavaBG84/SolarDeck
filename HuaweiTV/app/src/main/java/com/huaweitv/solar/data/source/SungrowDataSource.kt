package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.SungrowRegisters
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * Modbus TCP (FC 0x04 Read Input Registers) data source for Sungrow inverters
 * (hybrid SHxxRT / SHxxT and string SGxxRT / SGxxRS).
 * 32-bit values use little-endian word order (low word in first register, high word in second).
 */
class SungrowDataSource(
    private val ipAddress: String,
    private val port: Int = InverterBrand.SUNGROW.defaultPort,
    private val unitId: Int = 1,
    private val modbusClient: ModbusTcpClient = ModbusTcpClient()
) : InverterDataSource {

    override val brand: InverterBrand = InverterBrand.SUNGROW

    override suspend fun connect() {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP Sungrow mancante")
        }
        modbusClient.ensureConnected(host, port, 200L)
    }

    override suspend fun fetchTelemetry(): SolarTelemetry {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP Sungrow mancante")
        }
        if (!modbusClient.isConnected) {
            modbusClient.ensureConnected(host, port, 200L)
        }

        // 1. Total PV Power (UINT32 word-swapped, W)
        val pvBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_PV_POWER, 2)
        val pvPowerW = parseUInt32WordSwapped(pvBytes).coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(0)

        // 2. Daily Yield (UINT16, / 10.0 -> kWh)
        var dailyYieldKWh = 0.0
        try {
            delay(80)
            val yieldBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_DAILY_YIELD, 1)
            dailyYieldKWh = (ModbusPacket.parseUInt16(yieldBytes) / 10.0).coerceAtLeast(0.0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        // 3. Active AC Power (INT32 word-swapped: SH 13033 with fallback to SG 5030)
        delay(80)
        val activePowerW = try {
            val hybridActiveBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_HYBRID_ACTIVE_POWER, 2)
            parseInt32WordSwapped(hybridActiveBytes)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            delay(80)
            val stringActiveBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_STRING_ACTIVE_POWER, 2)
            parseInt32WordSwapped(stringActiveBytes)
        }

        // 4. Grid Power (INT32 word-swapped: SH 13009 with fallback to SG 5082; SolarDeck: + Export / - Import)
        var gridPowerW = 0
        var hasMeter = false
        try {
            delay(80)
            val hybridGridBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_HYBRID_GRID_POWER, 2)
            gridPowerW = parseInt32WordSwapped(hybridGridBytes)
            hasMeter = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            try {
                delay(80)
                val stringGridBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_STRING_GRID_POWER, 2)
                gridPowerW = parseInt32WordSwapped(stringGridBytes)
                hasMeter = true
            } catch (e2: CancellationException) {
                throw e2
            } catch (_: Exception) {
                gridPowerW = 0
                hasMeter = false
            }
        }

        // 5. Hybrid Battery in isolated try/catch (INT16: + Charge / - Discharge, SoC / 10.0)
        var batteryPowerW = 0
        var batterySoc = 0.0
        var hasBattery = false
        try {
            delay(80)
            val batPowerBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_BATTERY_POWER, 1)
            delay(80)
            val batSocBytes = modbusClient.readInputRegisters(unitId, SungrowRegisters.REG_BATTERY_SOC, 1)

            batteryPowerW = ModbusPacket.parseInt16(batPowerBytes)
            batterySoc = (ModbusPacket.parseUInt16(batSocBytes) / 10.0).coerceIn(0.0, 100.0)
            hasBattery = batterySoc > 0.0 || batteryPowerW != 0
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            batteryPowerW = 0
            batterySoc = 0.0
            hasBattery = false
        }

        return mapValues(
            pvPowerW = pvPowerW,
            activePowerW = activePowerW,
            dailyYieldKWh = dailyYieldKWh,
            gridPowerW = gridPowerW,
            batterySoc = batterySoc,
            batteryPowerW = batteryPowerW,
            hasBattery = hasBattery,
            hasMeter = hasMeter
        )
    }

    override fun disconnect() {
        modbusClient.close()
    }

    override fun isConnected(): Boolean = modbusClient.isConnected

    companion object {
        /**
         * Sungrow 32-bit Modbus values store the low 16-bit word in register 0 and high 16-bit word in register 1.
         */
        fun parseUInt32WordSwapped(bytes: ByteArray, offset: Int = 0): Long {
            val lowWord = ModbusPacket.parseUInt16(bytes, offset).toLong() and 0xFFFFL
            val highWord = ModbusPacket.parseUInt16(bytes, offset + 2).toLong() and 0xFFFFL
            return (highWord shl 16) or lowWord
        }

        fun parseInt32WordSwapped(bytes: ByteArray, offset: Int = 0): Int {
            val lowWord = ModbusPacket.parseUInt16(bytes, offset) and 0xFFFF
            val highWord = ModbusPacket.parseUInt16(bytes, offset + 2) and 0xFFFF
            return (highWord shl 16) or lowWord
        }

        fun mapValues(
            pvPowerW: Int,
            activePowerW: Int,
            dailyYieldKWh: Double,
            gridPowerW: Int,
            batterySoc: Double,
            batteryPowerW: Int,
            hasBattery: Boolean,
            hasMeter: Boolean,
            timestamp: Long = System.currentTimeMillis()
        ): SolarTelemetry {
            val loadPowerW = (activePowerW - gridPowerW).coerceAtLeast(0)
            return SolarTelemetry(
                pvPowerW = pvPowerW.coerceAtLeast(0),
                activePowerW = activePowerW,
                dailyYieldKWh = dailyYieldKWh.coerceAtLeast(0.0),
                gridPowerW = gridPowerW,
                batterySoc = batterySoc.coerceIn(0.0, 100.0),
                batteryPowerW = batteryPowerW,
                loadPowerW = loadPowerW,
                timestamp = timestamp,
                isConnected = true,
                hasBattery = hasBattery,
                hasMeter = hasMeter,
                errorMessage = null
            )
        }
    }
}
