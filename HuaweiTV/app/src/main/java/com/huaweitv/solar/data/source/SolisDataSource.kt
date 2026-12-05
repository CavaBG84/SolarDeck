package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.SolisRegisters
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * Modbus TCP (FC 0x04 Read Input Registers) data source for Solis / Ginlong inverters
 * (RHI / S6-EH hybrid series with automatic fallback to S5 / S6-GR string series).
 */
class SolisDataSource(
    private val ipAddress: String,
    private val port: Int = InverterBrand.SOLIS.defaultPort,
    private val unitId: Int = SolisRegisters.DEFAULT_UNIT_ID,
    private val modbusClient: ModbusTcpClient = ModbusTcpClient()
) : InverterDataSource {

    override val brand: InverterBrand = InverterBrand.SOLIS

    @Volatile
    private var useStringFallback = false

    override suspend fun connect() {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP Solis mancante")
        }
        modbusClient.ensureConnected(host, port, 200L)
    }

    override suspend fun fetchTelemetry(): SolarTelemetry {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP Solis mancante")
        }
        if (!modbusClient.isConnected) {
            modbusClient.ensureConnected(host, port, 200L)
        }

        if (useStringFallback) {
            return fetchViaString()
        }

        return try {
            fetchViaHybrid()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ModbusPacket.ModbusException) {
            useStringFallback = true
            fetchViaString()
        }
    }

    private suspend fun fetchViaHybrid(): SolarTelemetry {
        // Primary probes (propagates ModbusException to trigger string fallback on S5/S6-GR)
        val pvBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_PV_POWER, 2)
        val rawPv = ModbusPacket.parseUInt32(pvBytes)
        val pvPowerW = if (rawPv == SolisRegisters.NAN_U32) {
            0
        } else {
            rawPv.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(0)
        }

        delay(60)
        val activeBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_ACTIVE_POWER, 2)
        val activePowerW = ModbusPacket.parseInt32(activeBytes)

        // Daily yield (33035 UINT16, / 10.0 -> kWh)
        var dailyYieldKWh = 0.0
        try {
            delay(60)
            val yieldBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_DAILY_YIELD, 1)
            val rawYield = ModbusPacket.parseUInt16(yieldBytes)
            if (rawYield != SolisRegisters.NAN_U16) {
                dailyYieldKWh = (rawYield / 10.0).coerceAtLeast(0.0)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        // Meter / Grid power in isolated try/catch (33130 INT32, + Export / - Import)
        var gridPowerW = 0
        var hasMeter = false
        try {
            delay(80)
            val gridBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_GRID_POWER, 2)
            gridPowerW = ModbusPacket.parseInt32(gridBytes)
            hasMeter = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            gridPowerW = 0
            hasMeter = false
        }

        // Hybrid Battery in isolated try/catch (33135 DIR, 33139 SoC %, 33149 UINT32 W -> + Charge / - Discharge)
        var batteryPowerW = 0
        var batterySoc = 0.0
        var hasBattery = false
        try {
            delay(80)
            val dirBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_BATTERY_DIR, 1)
            val batDir = ModbusPacket.parseUInt16(dirBytes)
            delay(60)
            val socBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_BATTERY_SOC, 1)
            val rawSoc = ModbusPacket.parseUInt16(socBytes)
            delay(60)
            val batPowerBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_HYBRID_BATTERY_POWER, 2)
            val rawBatMag = ModbusPacket.parseUInt32(batPowerBytes)

            if (rawSoc != SolisRegisters.NAN_U16 && rawBatMag != SolisRegisters.NAN_U32) {
                val mag = rawBatMag.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(0)
                batteryPowerW = if (batDir == 1) -mag else mag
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

    private suspend fun fetchViaString(): SolarTelemetry {
        val activeBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_STRING_ACTIVE_POWER, 2)
        val rawActive = ModbusPacket.parseUInt32(activeBytes)
        val activePowerW = if (rawActive == SolisRegisters.NAN_U32) {
            0
        } else {
            rawActive.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(0)
        }

        delay(60)
        val pvBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_STRING_PV_POWER, 2)
        val rawPv = ModbusPacket.parseUInt32(pvBytes)
        val pvPowerW = if (rawPv == SolisRegisters.NAN_U32) {
            activePowerW
        } else {
            rawPv.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(0)
        }

        var dailyYieldKWh = 0.0
        try {
            delay(60)
            val yieldBytes = modbusClient.readInputRegisters(unitId, SolisRegisters.REG_STRING_DAILY_YIELD, 1)
            val rawYield = ModbusPacket.parseUInt16(yieldBytes)
            if (rawYield != SolisRegisters.NAN_U16) {
                dailyYieldKWh = (rawYield / 10.0).coerceAtLeast(0.0)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        return mapValues(
            pvPowerW = pvPowerW,
            activePowerW = activePowerW,
            dailyYieldKWh = dailyYieldKWh,
            gridPowerW = 0,
            batterySoc = 0.0,
            batteryPowerW = 0,
            hasBattery = false,
            hasMeter = false
        )
    }

    override fun disconnect() {
        modbusClient.close()
    }

    override fun isConnected(): Boolean = modbusClient.isConnected

    companion object {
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
