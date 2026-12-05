package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.GrowattRegisters
import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException
import kotlin.math.roundToInt

/**
 * Modbus TCP (FC 0x04 Read Input Registers) data source for Growatt inverters
 * (MIN-TL-XH, MOD, MID, SPH, SPA series).
 */
class GrowattDataSource(
    private val ipAddress: String,
    private val port: Int = InverterBrand.GROWATT.defaultPort,
    private val unitId: Int = GrowattRegisters.DEFAULT_UNIT_ID,
    private val modbusClient: ModbusTcpClient = ModbusTcpClient()
) : InverterDataSource {

    override val brand: InverterBrand = InverterBrand.GROWATT

    override suspend fun connect() {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP Growatt mancante")
        }
        modbusClient.ensureConnected(host, port, 200L)
    }

    override suspend fun fetchTelemetry(): SolarTelemetry {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP Growatt mancante")
        }
        if (!modbusClient.isConnected) {
            modbusClient.ensureConnected(host, port, 200L)
        }

        // 1. Total PV Power (REG_PV_TOTAL_POWER = 1, UINT32, / 10.0 -> W)
        val pvBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_PV_TOTAL_POWER, 2)
        val rawPv = ModbusPacket.parseUInt32(pvBytes)
        val pvPowerW = if (rawPv == GrowattRegisters.NAN_U32) 0 else tenthsToWatts(rawPv).coerceAtLeast(0)

        // 2. Output AC Active Power (REG_ACTIVE_POWER = 35, UINT32, / 10.0 -> W)
        delay(60)
        val activeBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_ACTIVE_POWER, 2)
        val rawActive = ModbusPacket.parseUInt32(activeBytes)
        val activePowerW = if (rawActive == GrowattRegisters.NAN_U32) 0 else tenthsToWatts(rawActive).coerceAtLeast(0)

        // 3. Daily Yield (REG_DAILY_YIELD = 53, UINT32, / 10.0 -> kWh)
        var dailyYieldKWh = 0.0
        try {
            delay(60)
            val yieldBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_DAILY_YIELD, 2)
            val rawYield = ModbusPacket.parseUInt32(yieldBytes)
            if (rawYield != GrowattRegisters.NAN_U32) {
                dailyYieldKWh = (rawYield / 10.0).coerceAtLeast(0.0)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        // 4. Grid / Meter Power in isolated try/catch (3041/3043 with fallback to 1021 INT32)
        var gridPowerW = 0
        var hasMeter = false
        try {
            delay(80)
            val importBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_GRID_IMPORT, 2)
            val rawImport = ModbusPacket.parseUInt32(importBytes)
            delay(60)
            val exportBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_GRID_EXPORT, 2)
            val rawExport = ModbusPacket.parseUInt32(exportBytes)
            if (rawImport != GrowattRegisters.NAN_U32 && rawExport != GrowattRegisters.NAN_U32) {
                gridPowerW = tenthsToWatts(rawExport - rawImport)
                hasMeter = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: ModbusPacket.ModbusException) {
            try {
                delay(80)
                val meterBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_METER_POWER, 2)
                gridPowerW = tenthsToWatts(ModbusPacket.parseInt32(meterBytes).toLong())
                hasMeter = true
            } catch (e2: CancellationException) {
                throw e2
            } catch (_: Exception) {
                gridPowerW = 0
                hasMeter = false
            }
        } catch (_: Exception) {
            gridPowerW = 0
            hasMeter = false
        }

        // 5. Hybrid Battery (SPH / MIN-XH) in isolated try/catch
        var batteryPowerW = 0
        var batterySoc = 0.0
        var hasBattery = false
        try {
            delay(80)
            val socBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_BATTERY_SOC, 1)
            val rawSoc = ModbusPacket.parseUInt16(socBytes)
            delay(60)
            val disBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_BATTERY_DISCHARGE, 2)
            val rawDis = ModbusPacket.parseUInt32(disBytes)
            delay(60)
            val chgBytes = modbusClient.readInputRegisters(unitId, GrowattRegisters.REG_BATTERY_CHARGE, 2)
            val rawChg = ModbusPacket.parseUInt32(chgBytes)

            if (rawSoc != GrowattRegisters.NAN_U16 &&
                rawDis != GrowattRegisters.NAN_U32 &&
                rawChg != GrowattRegisters.NAN_U32
            ) {
                batteryPowerW = tenthsToWatts(rawChg - rawDis)
                batterySoc = rawSoc.toDouble().coerceIn(0.0, 100.0)
                hasBattery = batterySoc > 0.0 || batteryPowerW != 0
            }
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
        fun tenthsToWatts(rawTenths: Long): Int =
            (rawTenths / 10.0).roundToInt()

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
