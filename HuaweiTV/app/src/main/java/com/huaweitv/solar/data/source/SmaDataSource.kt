package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.SmaRegisters
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * Native SMA Modbus TCP (FC 0x04) data source supporting Sunny Boy, Sunny Tripower,
 * and Sunny Tripower Smart Energy inverters with SMA NaN sentinel filtering.
 */
class SmaDataSource(
    private val ipAddress: String,
    private val port: Int = InverterBrand.SMA.defaultPort,
    private val unitId: Int = SmaRegisters.DEFAULT_UNIT_ID,
    private val modbusClient: ModbusTcpClient = ModbusTcpClient()
) : InverterDataSource {

    override val brand: InverterBrand = InverterBrand.SMA

    override suspend fun connect() {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP SMA mancante")
        }
        modbusClient.ensureConnected(host, port, 200L)
    }

    override suspend fun fetchTelemetry(): SolarTelemetry {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP SMA mancante")
        }
        if (!modbusClient.isConnected) {
            modbusClient.ensureConnected(host, port, 200L)
        }

        // 1. Active AC Power (S32, W; NaN 0x80000000 -> 0 W during night standby)
        val activeBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_ACTIVE_POWER, 2)
        val activePowerW = parseS32OrNull(activeBytes) ?: 0

        // 2. DC PV Power (S32, Input A + optional Input B; NaN -> 0)
        var pvSum = 0
        var hasPvRead = false
        try {
            delay(80)
            val pv1Bytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_PV_POWER_1, 2)
            pvSum += (parseS32OrNull(pv1Bytes) ?: 0).coerceAtLeast(0)
            hasPvRead = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        try {
            delay(80)
            val pv2Bytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_PV_POWER_2, 2)
            pvSum += (parseS32OrNull(pv2Bytes) ?: 0).coerceAtLeast(0)
            hasPvRead = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        val pvPowerW = if (hasPvRead) pvSum.coerceAtLeast(0) else activePowerW.coerceAtLeast(0)

        // 3. Daily Yield (U32, Wh / 1000.0 -> kWh)
        var dailyYieldKWh = 0.0
        try {
            delay(80)
            val yieldBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_DAILY_YIELD, 2)
            dailyYieldKWh = ((parseU32OrNull(yieldBytes) ?: 0L) / 1000.0).coerceAtLeast(0.0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        // 4. Grid Power (30865 Import / 30867 Export -> SolarDeck convention: + Export / - Import)
        var gridPowerW = 0
        var hasMeter = false
        var importW: Int? = null
        var exportW: Int? = null
        try {
            delay(80)
            val importBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_GRID_IMPORT, 2)
            importW = parseU32OrNull(importBytes)?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()?.coerceAtLeast(0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        try {
            delay(80)
            val exportBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_GRID_EXPORT, 2)
            exportW = parseU32OrNull(exportBytes)?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()?.coerceAtLeast(0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        if (importW != null || exportW != null) {
            gridPowerW = (exportW ?: 0) - (importW ?: 0)
            hasMeter = true
        }

        // 5. Hybrid Battery (Sunny Tripower Smart Energy) in isolated try/catch with NaN filtering
        var batteryPowerW = 0
        var batterySoc = 0.0
        var hasBattery = false
        var socVal: Double? = null
        var chargeVal: Int? = null
        var dischargeVal: Int? = null

        try {
            delay(80)
            val socBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_BATTERY_SOC, 2)
            socVal = parseU32OrNull(socBytes)?.toDouble()?.coerceIn(0.0, 100.0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        try {
            delay(80)
            val chargeBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_BATTERY_CHARGE_POWER, 2)
            chargeVal = parseU32OrNull(chargeBytes)?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()?.coerceAtLeast(0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        try {
            delay(80)
            val dischargeBytes = modbusClient.readInputRegisters(unitId, SmaRegisters.REG_BATTERY_DISCHARGE_POWER, 2)
            dischargeVal = parseU32OrNull(dischargeBytes)?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()?.coerceAtLeast(0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        if (socVal != null || chargeVal != null || dischargeVal != null) {
            batteryPowerW = (chargeVal ?: 0) - (dischargeVal ?: 0)
            batterySoc = socVal ?: 0.0
            hasBattery = true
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
        fun parseS32OrNull(bytes: ByteArray, offset: Int = 0): Int? {
            val value = ModbusPacket.parseInt32(bytes, offset)
            return if (value == SmaRegisters.NAN_S32) null else value
        }

        fun parseU32OrNull(bytes: ByteArray, offset: Int = 0): Long? {
            val value = ModbusPacket.parseUInt32(bytes, offset)
            return if (value == SmaRegisters.NAN_U32) null else value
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
