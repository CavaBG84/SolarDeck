package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.GoodWeRegisters
import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * Modbus TCP (FC 0x03 Read Holding Registers) data source for GoodWe inverters
 * (ET, EH, ES, EM, DNS, MS series).
 */
class GoodWeDataSource(
    private val ipAddress: String,
    private val port: Int = InverterBrand.GOODWE.defaultPort,
    private val unitId: Int = GoodWeRegisters.DEFAULT_UNIT_ID,
    private val modbusClient: ModbusTcpClient = ModbusTcpClient()
) : InverterDataSource {

    override val brand: InverterBrand = InverterBrand.GOODWE

    override suspend fun connect() {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP GoodWe mancante")
        }
        modbusClient.ensureConnected(host, port, 200L)
    }

    override suspend fun fetchTelemetry(): SolarTelemetry {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP GoodWe mancante")
        }
        if (!modbusClient.isConnected) {
            modbusClient.ensureConnected(host, port, 200L)
        }

        // 1. Active AC Power (INT32, W)
        val activeBytes = modbusClient.readHoldingRegisters(unitId, GoodWeRegisters.REG_ACTIVE_POWER, 2)
        val activePowerW = ModbusPacket.parseInt32(activeBytes)

        // 2. PV String Powers (35105, 35109, 35113, 35117 UINT32, W)
        var pvSum = 0L
        var hasPvRead = false
        val pvRegs = intArrayOf(
            GoodWeRegisters.REG_PV1_POWER,
            GoodWeRegisters.REG_PV2_POWER,
            GoodWeRegisters.REG_PV3_POWER,
            GoodWeRegisters.REG_PV4_POWER
        )
        for (pvReg in pvRegs) {
            try {
                delay(60)
                val pvBytes = modbusClient.readHoldingRegisters(unitId, pvReg, 2)
                val pvVal = ModbusPacket.parseUInt32(pvBytes)
                if (pvVal != GoodWeRegisters.NAN_U32) {
                    pvSum += pvVal
                    hasPvRead = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        val pvPowerW = if (hasPvRead) {
            pvSum.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(0)
        } else {
            activePowerW.coerceAtLeast(0)
        }

        // 3. Grid / Meter Power (35140 INT32, W; + Export / - Import)
        var gridPowerW = 0
        var hasMeter = false
        try {
            delay(80)
            val gridBytes = modbusClient.readHoldingRegisters(unitId, GoodWeRegisters.REG_GRID_POWER, 2)
            gridPowerW = ModbusPacket.parseInt32(gridBytes)
            hasMeter = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            gridPowerW = 0
            hasMeter = false
        }

        // 4. Daily PV Yield (35193 UINT32, / 10.0 -> kWh)
        var dailyYieldKWh = 0.0
        try {
            delay(80)
            val yieldBytes = modbusClient.readHoldingRegisters(unitId, GoodWeRegisters.REG_DAILY_YIELD, 2)
            val rawYield = ModbusPacket.parseUInt32(yieldBytes)
            if (rawYield != GoodWeRegisters.NAN_U32) {
                dailyYieldKWh = (rawYield / 10.0).coerceAtLeast(0.0)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        // 5. Hybrid Battery in isolated try/catch (35182 INT32 negated -> + Charge / - Discharge, 37007 SoC)
        var batteryPowerW = 0
        var batterySoc = 0.0
        var hasBattery = false
        try {
            delay(80)
            val batPowerBytes = modbusClient.readHoldingRegisters(unitId, GoodWeRegisters.REG_BATTERY_POWER, 2)
            val rawBatPower = ModbusPacket.parseInt32(batPowerBytes)

            delay(80)
            val batSocBytes = modbusClient.readHoldingRegisters(unitId, GoodWeRegisters.REG_BATTERY_SOC, 1)
            val rawSoc = ModbusPacket.parseUInt16(batSocBytes)

            if (rawSoc != GoodWeRegisters.NAN_U16) {
                batteryPowerW = -rawBatPower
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
