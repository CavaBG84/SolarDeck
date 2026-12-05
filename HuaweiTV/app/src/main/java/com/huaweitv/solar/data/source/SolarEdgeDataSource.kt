package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.SolarEdgeRegisters
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * SunSpec Modbus TCP + StorEdge Battery data source (FC 0x03 Read Holding Registers) for SolarEdge inverters.
 */
class SolarEdgeDataSource(
    private val ipAddress: String,
    private val port: Int = SolarEdgeRegisters.DEFAULT_PORT,
    private val unitId: Int = 1,
    private val modbusClient: ModbusTcpClient = ModbusTcpClient()
) : InverterDataSource {

    override val brand: InverterBrand = InverterBrand.SOLAREDGE

    override suspend fun connect() {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP SolarEdge mancante")
        }
        modbusClient.ensureConnected(host, port, 200L)
    }

    override suspend fun fetchTelemetry(): SolarTelemetry {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP SolarEdge mancante")
        }
        if (!modbusClient.isConnected) {
            modbusClient.ensureConnected(host, port, 200L)
        }

        // 1. SunSpec Inverter AC Power (40083 value, 40084 scale factor)
        val acBytes = modbusClient.readHoldingRegisters(unitId, SolarEdgeRegisters.REG_AC_POWER, 2)
        val rawAc = ModbusPacket.parseInt16(acBytes, 0)
        val sfAc = ModbusPacket.parseInt16(acBytes, 2)
        val activePowerW = applySunSpecScale(rawAc, sfAc)?.roundToInt() ?: 0

        // 2. SunSpec Inverter DC Power (40100 value, 40101 scale factor)
        var pvPowerW = activePowerW.coerceAtLeast(0)
        try {
            delay(80)
            val dcBytes = modbusClient.readHoldingRegisters(unitId, SolarEdgeRegisters.REG_DC_POWER, 2)
            val rawDc = ModbusPacket.parseInt16(dcBytes, 0)
            val sfDc = ModbusPacket.parseInt16(dcBytes, 2)
            val scaledDc = applySunSpecScale(rawDc, sfDc)?.roundToInt()
            if (scaledDc != null && scaledDc >= 0) {
                pvPowerW = scaledDc
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        // 3. SunSpec Export+Import Meter AC Power (40206 value, 40210 SF; + Export / - Import)
        var gridPowerW = 0
        var hasMeter = false
        try {
            delay(80)
            val meterBytes = modbusClient.readHoldingRegisters(
                unitId,
                SolarEdgeRegisters.REG_METER_AC_POWER,
                SolarEdgeRegisters.REG_METER_AC_POWER_QTY
            )
            if (meterBytes.size >= 10) {
                val rawMeter = ModbusPacket.parseInt16(meterBytes, 0)
                val sfMeter = ModbusPacket.parseInt16(meterBytes, 8)
                val scaledMeter = applySunSpecScale(rawMeter, sfMeter)?.roundToInt()
                if (scaledMeter != null) {
                    gridPowerW = scaledMeter
                    hasMeter = true
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            gridPowerW = 0
            hasMeter = false
        }

        // 4. StorEdge Battery in isolated try/catch (0xE174 Power, 0xE184 SoC; FLOAT32 word-swapped)
        var batteryPowerW = 0
        var batterySoc = 0.0
        var hasBattery = false
        try {
            delay(80)
            val batPowerBytes = modbusClient.readHoldingRegisters(unitId, SolarEdgeRegisters.REG_STOREDGE_BATTERY_POWER, 2)
            delay(80)
            val batSocBytes = modbusClient.readHoldingRegisters(unitId, SolarEdgeRegisters.REG_STOREDGE_BATTERY_SOC, 2)

            val parsedPower = parseFloat32WordSwapped(batPowerBytes)
            val parsedSoc = parseFloat32WordSwapped(batSocBytes)

            if (parsedPower != null && parsedPower in -100000f..100000f &&
                parsedSoc != null && parsedSoc in 0f..100f
            ) {
                batteryPowerW = parsedPower.roundToInt()
                batterySoc = parsedSoc.toDouble().coerceIn(0.0, 100.0)
                hasBattery = true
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
            dailyYieldKWh = 0.0,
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
        fun applySunSpecScale(rawValue: Int, scaleFactor: Int): Double? {
            if (rawValue == SolarEdgeRegisters.SUNSPEC_INT16_UNIMPL ||
                scaleFactor == SolarEdgeRegisters.SUNSPEC_INT16_UNIMPL ||
                scaleFactor < -10 ||
                scaleFactor > 10
            ) {
                return null
            }
            return rawValue * 10.0.pow(scaleFactor)
        }

        /**
         * SolarEdge StorEdge 32-bit floats store the low 16-bit word in register 0 and high 16-bit word in register 1.
         */
        fun parseFloat32WordSwapped(bytes: ByteArray, offset: Int = 0): Float? {
            val lowWord = ModbusPacket.parseUInt16(bytes, offset) and 0xFFFF
            val highWord = ModbusPacket.parseUInt16(bytes, offset + 2) and 0xFFFF
            val bits = (highWord shl 16) or lowWord
            val value = java.lang.Float.intBitsToFloat(bits)
            return if (value.isNaN() || value.isInfinite()) null else value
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
