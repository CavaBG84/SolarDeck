package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.ViessmannRegisters
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * SunSpec Modbus TCP data source (FC 0x03 Read Holding Registers, Big-Endian)
 * for Viessmann Vitocharge VX3 hybrid systems and Vitovolt inverters.
 */
class ViessmannDataSource(
    private val ipAddress: String,
    private val port: Int = ViessmannRegisters.DEFAULT_PORT,
    private val unitId: Int = ViessmannRegisters.DEFAULT_UNIT_ID,
    private val modbusClient: ModbusTcpClient = ModbusTcpClient()
) : InverterDataSource {

    override val brand: InverterBrand = InverterBrand.VIESSMANN

    override suspend fun connect() {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP Viessmann mancante")
        }
        modbusClient.ensureConnected(host, port, 200L)
    }

    override suspend fun fetchTelemetry(): SolarTelemetry {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP Viessmann mancante")
        }
        if (!modbusClient.isConnected) {
            modbusClient.ensureConnected(host, port, 200L)
        }

        // 1. SunSpec Inverter AC Power (40083 INT16 + 40084 SF)
        val acBytes = modbusClient.readHoldingRegisters(unitId, ViessmannRegisters.REG_AC_POWER, 2)
        val rawAc = ModbusPacket.parseInt16(acBytes, 0)
        val sfAc = ModbusPacket.parseInt16(acBytes, 2)
        val activePowerW = applySunSpecScaleSigned(rawAc, sfAc)?.roundToInt() ?: 0

        // 2. SunSpec Inverter DC Power (40100 INT16 + 40101 SF)
        var pvPowerW = activePowerW.coerceAtLeast(0)
        try {
            delay(80)
            val dcBytes = modbusClient.readHoldingRegisters(unitId, ViessmannRegisters.REG_DC_POWER, 2)
            val rawDc = ModbusPacket.parseInt16(dcBytes, 0)
            val sfDc = ModbusPacket.parseInt16(dcBytes, 2)
            val scaledDc = applySunSpecScaleSigned(rawDc, sfDc)?.roundToInt()
            if (scaledDc != null && scaledDc >= 0) {
                pvPowerW = scaledDc
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        // 3. SunSpec Meter AC Power (40206 INT16 + 40210 SF; + Export / - Import) in isolated try/catch
        var gridPowerW = 0
        var hasMeter = false
        try {
            delay(80)
            val meterBytes = modbusClient.readHoldingRegisters(
                unitId,
                ViessmannRegisters.REG_METER_AC_POWER,
                ViessmannRegisters.REG_METER_AC_POWER_QTY
            )
            if (meterBytes.size >= 10) {
                val sfOffset = (ViessmannRegisters.REG_METER_AC_POWER_SF - ViessmannRegisters.REG_METER_AC_POWER) * 2
                val rawMeter = ModbusPacket.parseInt16(meterBytes, 0)
                val sfMeter = ModbusPacket.parseInt16(meterBytes, sfOffset)
                val scaledMeter = applySunSpecScaleSigned(rawMeter, sfMeter)?.roundToInt()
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

        // 4. SunSpec Storage Model 124 (Vitocharge VX3) in isolated try/catch:
        //    40351 SoC (UINT16) + 40361 SF, 40355 Power (INT16) + 40363 SF (+ Charge / - Discharge)
        var batteryPowerW = 0
        var batterySoc = 0.0
        var hasBattery = false
        try {
            delay(80)
            val storageBytes = modbusClient.readHoldingRegisters(
                unitId,
                ViessmannRegisters.REG_STORAGE_SOC,
                ViessmannRegisters.REG_STORAGE_BLOCK_QTY
            )
            if (storageBytes.size >= ViessmannRegisters.REG_STORAGE_BLOCK_QTY * 2) {
                val socOffset = (ViessmannRegisters.REG_STORAGE_SOC - ViessmannRegisters.REG_STORAGE_SOC) * 2
                val powerOffset = (ViessmannRegisters.REG_STORAGE_POWER - ViessmannRegisters.REG_STORAGE_SOC) * 2
                val socSfOffset = (ViessmannRegisters.REG_STORAGE_SOC_SF - ViessmannRegisters.REG_STORAGE_SOC) * 2
                val powerSfOffset = (ViessmannRegisters.REG_STORAGE_POWER_SF - ViessmannRegisters.REG_STORAGE_SOC) * 2

                val rawSoc = ModbusPacket.parseUInt16(storageBytes, socOffset)
                val sfSoc = ModbusPacket.parseInt16(storageBytes, socSfOffset)
                val rawBatPower = ModbusPacket.parseInt16(storageBytes, powerOffset)
                val sfBatPower = ModbusPacket.parseInt16(storageBytes, powerSfOffset)

                val scaledSoc = applySunSpecScaleUnsigned(rawSoc, sfSoc)
                val scaledBatPower = applySunSpecScaleSigned(rawBatPower, sfBatPower)

                if (scaledSoc != null || scaledBatPower != null) {
                    batterySoc = (scaledSoc ?: 0.0).coerceIn(0.0, 100.0)
                    batteryPowerW = scaledBatPower?.roundToInt() ?: 0
                    hasBattery = batterySoc > 0.0 || batteryPowerW != 0
                }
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
        fun applySunSpecScaleSigned(rawValue: Int, scaleFactor: Int): Double? {
            if (rawValue == ViessmannRegisters.SUNSPEC_INT16_UNIMPL ||
                scaleFactor == ViessmannRegisters.SUNSPEC_INT16_UNIMPL ||
                scaleFactor < -10 ||
                scaleFactor > 10
            ) {
                return null
            }
            return rawValue * 10.0.pow(scaleFactor)
        }

        fun applySunSpecScaleUnsigned(rawValue: Int, scaleFactor: Int): Double? {
            val unsigned = rawValue and 0xFFFF
            if (unsigned == ViessmannRegisters.SUNSPEC_UINT16_UNIMPL ||
                scaleFactor == ViessmannRegisters.SUNSPEC_INT16_UNIMPL ||
                scaleFactor < -10 ||
                scaleFactor > 10
            ) {
                return null
            }
            return unsigned * 10.0.pow(scaleFactor)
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
