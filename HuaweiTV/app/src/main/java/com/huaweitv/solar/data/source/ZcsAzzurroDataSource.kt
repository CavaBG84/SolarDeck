package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.ZcsAzzurroRegisters
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * Modbus TCP (FC 0x03) data source for ZCS Azzurro / Sofar inverters.
 * Uses HYD / ZSS hybrid registers (0x04xx-0x06xx) as primary profile and
 * falls back automatically to KTL / TLM string registers (0x00xx) when HYD
 * returns a Modbus address exception.
 */
class ZcsAzzurroDataSource(
    private val ipAddress: String,
    private val port: Int = InverterBrand.ZCS_AZZURRO.defaultPort,
    private val unitId: Int = 1,
    private val modbusClient: ModbusTcpClient = ModbusTcpClient()
) : InverterDataSource {

    override val brand: InverterBrand = InverterBrand.ZCS_AZZURRO

    @Volatile
    private var useKtlFallback = false

    override suspend fun connect() {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP ZCS Azzurro mancante")
        }
        modbusClient.ensureConnected(host, port, 200L)
    }

    override suspend fun fetchTelemetry(): SolarTelemetry {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            throw IOException("Indirizzo IP ZCS Azzurro mancante")
        }
        if (!modbusClient.isConnected) {
            modbusClient.ensureConnected(host, port, 200L)
        }

        if (useKtlFallback) {
            return fetchViaKtl()
        }

        return try {
            fetchViaHyd()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ModbusPacket.ModbusException) {
            useKtlFallback = true
            fetchViaKtl()
        }
    }

    private suspend fun fetchViaHyd(): SolarTelemetry {
        // Primary probe: HYD Active Power AC (0x0485). Propagates ModbusException to trigger KTL fallback.
        val activeBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_ACTIVE_POWER, 1)
        val activePowerW = ModbusPacket.parseInt16(activeBytes) * 10

        var gridPowerW = 0
        var hasMeter = false
        try {
            delay(80)
            val gridBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_GRID_POWER, 1)
            // ZCS HYD 0x0488: signed INT16 * 10 W (+ Export / - Import), aligned with SolarDeck convention
            gridPowerW = ModbusPacket.parseInt16(gridBytes) * 10
            hasMeter = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            gridPowerW = 0
            hasMeter = false
        }

        var pv1PowerW = 0
        var pv2PowerW = 0
        var hasPvReading = false
        try {
            delay(80)
            val pv1Bytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_PV1_POWER, 1)
            pv1PowerW = (ModbusPacket.parseUInt16(pv1Bytes) * 10).coerceAtLeast(0)
            hasPvReading = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        try {
            delay(80)
            val pv2Bytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_PV2_POWER, 1)
            pv2PowerW = (ModbusPacket.parseUInt16(pv2Bytes) * 10).coerceAtLeast(0)
            hasPvReading = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        val pvPowerW = if (hasPvReading) (pv1PowerW + pv2PowerW).coerceAtLeast(0) else activePowerW.coerceAtLeast(0)

        var dailyYieldKWh = 0.0
        try {
            delay(80)
            val yieldBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_DAILY_YIELD, 2)
            dailyYieldKWh = (ModbusPacket.parseUInt32(yieldBytes) / 100.0).coerceAtLeast(0.0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        // Battery registers in isolated try/catch so plants without battery degrade cleanly
        var batteryPowerW = 0
        var batterySoc = 0.0
        var hasBattery = false
        try {
            delay(80)
            val batPowerBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_BATTERY_POWER, 1)
            delay(80)
            val batSocBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_HYD_BATTERY_SOC, 1)

            batteryPowerW = ModbusPacket.parseInt16(batPowerBytes) * 10
            batterySoc = ModbusPacket.parseUInt16(batSocBytes).toDouble().coerceIn(0.0, 100.0)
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

    private suspend fun fetchViaKtl(): SolarTelemetry {
        val pv1Bytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_KTL_PV1_POWER, 1)
        val pv1PowerW = (ModbusPacket.parseUInt16(pv1Bytes) * 10).coerceAtLeast(0)

        var pv2PowerW = 0
        try {
            delay(80)
            val pv2Bytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_KTL_PV2_POWER, 1)
            pv2PowerW = (ModbusPacket.parseUInt16(pv2Bytes) * 10).coerceAtLeast(0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        delay(80)
        val activeBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_KTL_ACTIVE_POWER, 1)
        val activePowerW = ModbusPacket.parseInt16(activeBytes) * 10

        var dailyYieldKWh = 0.0
        try {
            delay(80)
            val yieldBytes = modbusClient.readHoldingRegisters(unitId, ZcsAzzurroRegisters.REG_KTL_DAILY_YIELD, 1)
            dailyYieldKWh = (ModbusPacket.parseUInt16(yieldBytes) / 100.0).coerceAtLeast(0.0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        return mapValues(
            pvPowerW = (pv1PowerW + pv2PowerW).coerceAtLeast(0),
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
        useKtlFallback = false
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
