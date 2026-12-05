package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.modbus.ModbusPacket
import com.huaweitv.solar.data.modbus.ModbusTcpClient
import com.huaweitv.solar.data.modbus.SolplanetRegisters
import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import com.huaweitv.solar.data.model.SolplanetProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Data source for Solplanet (AISWEI) inverters supporting both:
 * 1) Modbus TCP (AISWEI native Input Registers FC 0x04 + SunSpec Holding Registers FC 0x03 fallback)
 * 2) Local Wi-Fi Dongle HTTP JSON API (/getdev.cgi + /getdevdata.cgi)
 *
 * Supports explicit selection via [SolplanetProtocol] or automatic fallback ([SolplanetProtocol.AUTO]).
 */
class SolplanetDataSource(
    private val ipAddress: String,
    private val port: Int = 502,
    private val unitId: Int = 1,
    private val protocol: SolplanetProtocol = SolplanetProtocol.AUTO,
    private val modbusClient: ModbusTcpClient = ModbusTcpClient()
) : InverterDataSource {

    private enum class Transport { MODBUS, HTTP }

    override val brand: InverterBrand = InverterBrand.SOLPLANET

    @Volatile
    private var connected = false

    @Volatile
    private var activeTransport: Transport? = null

    @Volatile
    private var resolvedHttpPort: Int? = null

    @Volatile
    private var discoveredSn: String? = null

    @Volatile
    private var activeConnection: HttpURLConnection? = null

    override suspend fun connect() {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            connected = false
            throw IOException("Indirizzo IP Solplanet mancante")
        }
        connected = true
    }

    override suspend fun fetchTelemetry(): SolarTelemetry {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            connected = false
            throw IOException("Indirizzo IP Solplanet mancante")
        }

        val candidates = resolveTransportOrder()
        var lastError: Exception? = null

        for (transport in candidates) {
            try {
                val telemetry = when (transport) {
                    Transport.MODBUS -> fetchViaModbus(host)
                    Transport.HTTP -> fetchViaHttp(host)
                }
                activeTransport = transport
                connected = true
                return telemetry
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (transport == Transport.MODBUS) {
                    modbusClient.close()
                }
            }
        }

        activeTransport = null
        connected = false
        throw lastError ?: IOException("Impossibile comunicare con inverter Solplanet ($host:$port)")
    }

    private fun resolveTransportOrder(): List<Transport> {
        activeTransport?.let { return listOf(it) }
        return when (protocol) {
            SolplanetProtocol.MODBUS_TCP -> listOf(Transport.MODBUS)
            SolplanetProtocol.HTTP_API -> listOf(Transport.HTTP)
            SolplanetProtocol.AUTO -> {
                if (port == SolplanetRegisters.DEFAULT_HTTP_PORT || port == SolplanetRegisters.ALT_HTTP_PORT) {
                    listOf(Transport.HTTP, Transport.MODBUS)
                } else {
                    listOf(Transport.MODBUS, Transport.HTTP)
                }
            }
        }
    }

    private suspend fun fetchViaModbus(host: String): SolarTelemetry {
        val modbusPort = if (port in 1..65535 && port != SolplanetRegisters.DEFAULT_HTTP_PORT && port != SolplanetRegisters.ALT_HTTP_PORT) {
            port
        } else {
            InverterBrand.SOLPLANET.defaultPort
        }
        modbusClient.ensureConnected(host, modbusPort, 200L)

        return try {
            fetchViaAisweiModbus()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fetchViaSunSpecModbus()
        }
    }

    private suspend fun fetchViaAisweiModbus(): SolarTelemetry {
        val yieldBytes = modbusClient.readInputRegisters(unitId, SolplanetRegisters.REG_AISWEI_DAILY_YIELD, 2)
        val dailyYieldKWh = (ModbusPacket.parseUInt32(yieldBytes) / 10.0).coerceAtLeast(0.0)
        delay(100)

        val pacBytes = modbusClient.readInputRegisters(unitId, SolplanetRegisters.REG_AISWEI_ACTIVE_POWER, 2)
        val activePowerW = ModbusPacket.parseInt32(pacBytes)

        var gridPowerW = 0
        var hasMeter = false
        try {
            delay(100)
            val meterBytes = modbusClient.readInputRegisters(unitId, SolplanetRegisters.REG_AISWEI_METER_POWER, 2)
            gridPowerW = ModbusPacket.parseInt32(meterBytes)
            hasMeter = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            gridPowerW = 0
            hasMeter = false
        }

        var batteryPowerW = 0
        var batterySoc = 0.0
        var hasBattery = false
        try {
            delay(100)
            val batPowBytes = modbusClient.readInputRegisters(unitId, SolplanetRegisters.REG_AISWEI_BATTERY_POWER, 2)
            batteryPowerW = ModbusPacket.parseInt32(batPowBytes)
            delay(100)
            val batSocBytes = modbusClient.readInputRegisters(unitId, SolplanetRegisters.REG_AISWEI_BATTERY_SOC, 1)
            batterySoc = ModbusPacket.parseUInt16(batSocBytes).toDouble().coerceIn(0.0, 100.0)
            hasBattery = batterySoc > 0.0 || batteryPowerW != 0
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            batteryPowerW = 0
            batterySoc = 0.0
            hasBattery = false
        }

        return mapModbusValues(
            pvPowerW = activePowerW.coerceAtLeast(0),
            activePowerW = activePowerW,
            dailyYieldKWh = dailyYieldKWh,
            gridPowerW = gridPowerW,
            batterySoc = batterySoc,
            batteryPowerW = batteryPowerW,
            hasBattery = hasBattery,
            hasMeter = hasMeter
        )
    }

    private suspend fun fetchViaSunSpecModbus(): SolarTelemetry {
        val magicBytes = modbusClient.readHoldingRegisters(unitId, SolplanetRegisters.REG_SUNSPEC_MAGIC, 2)
        val magic = ModbusPacket.parseUInt32(magicBytes)
        if (magic != SolplanetRegisters.SUNSPEC_MAGIC_VALUE) {
            throw IOException("Mappa SunSpec Solplanet non trovata (magic=0x${magic.toString(16)})")
        }

        delay(100)
        val acBytes = modbusClient.readHoldingRegisters(unitId, SolplanetRegisters.REG_SUNSPEC_AC_POWER, 2)
        val rawAc = ModbusPacket.parseInt16(acBytes, 0)
        val sfAc = ModbusPacket.parseInt16(acBytes, 2)
        val activePowerW = applySunSpecScale(rawAc, sfAc).roundToInt()

        var pvPowerW = activePowerW.coerceAtLeast(0)
        try {
            delay(100)
            val dcBytes = modbusClient.readHoldingRegisters(unitId, SolplanetRegisters.REG_SUNSPEC_DC_POWER, 2)
            val rawDc = ModbusPacket.parseInt16(dcBytes, 0)
            val sfDc = ModbusPacket.parseInt16(dcBytes, 2)
            val scaledDc = applySunSpecScale(rawDc, sfDc).roundToInt()
            if (scaledDc >= 0) pvPowerW = scaledDc
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        return mapModbusValues(
            pvPowerW = pvPowerW,
            activePowerW = activePowerW,
            dailyYieldKWh = 0.0,
            gridPowerW = 0,
            batterySoc = 0.0,
            batteryPowerW = 0,
            hasBattery = false,
            hasMeter = false
        )
    }

    private suspend fun fetchViaHttp(host: String): SolarTelemetry = withContext(Dispatchers.IO) {
        val httpPorts = buildHttpPortCandidates()
        var lastErr: Exception? = null

        for (httpPort in httpPorts) {
            try {
                val sn = discoveredSn ?: discoverSerialNumber(host, httpPort).also { discoveredSn = it }
                val snQuery = if (!sn.isNullOrBlank()) "&sn=$sn" else ""
                val invJson = httpGet(host, httpPort, "/getdevdata.cgi?device=2$snQuery")

                val meterJson = runCatching {
                    httpGet(host, httpPort, "/getdevdata.cgi?device=3$snQuery")
                }.getOrNull()

                val batteryJson = runCatching {
                    httpGet(host, httpPort, "/getdevdata.cgi?device=4$snQuery")
                }.getOrNull()

                val telemetry = parseHttpPayloads(invJson, meterJson, batteryJson)
                resolvedHttpPort = httpPort
                return@withContext telemetry
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastErr = e
            }
        }

        throw lastErr ?: IOException("Errore HTTP API Solplanet su $host")
    }

    private fun buildHttpPortCandidates(): List<Int> {
        resolvedHttpPort?.let { return listOf(it) }
        val list = mutableListOf<Int>()
        if (port in 1..65535 && port != InverterBrand.SOLPLANET.defaultPort) {
            list.add(port)
        }
        if (SolplanetRegisters.DEFAULT_HTTP_PORT !in list) list.add(SolplanetRegisters.DEFAULT_HTTP_PORT)
        if (SolplanetRegisters.ALT_HTTP_PORT !in list) list.add(SolplanetRegisters.ALT_HTTP_PORT)
        return list
    }

    private fun discoverSerialNumber(host: String, httpPort: Int): String? {
        return runCatching {
            val devJson = httpGet(host, httpPort, "/getdev.cgi?device=2")
            val root = JSONObject(devJson)
            val invArray = root.optJSONArray("inv") ?: return@runCatching null
            if (invArray.length() == 0) return@runCatching null
            val first = invArray.optJSONObject(0) ?: return@runCatching null
            first.optString("isn").takeIf { it.isNotBlank() }
                ?: first.optString("sn").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun httpGet(host: String, httpPort: Int, path: String): String {
        val endpoint = if (httpPort == 80) "http://$host$path" else "http://$host:$httpPort$path"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = HTTP_TIMEOUT_MS
            readTimeout = HTTP_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Connection", "close")
        }
        activeConnection = conn

        try {
            val statusCode = conn.responseCode
            if (statusCode !in 200..299) {
                throw IOException("HTTP $statusCode da Solplanet ($endpoint)")
            }
            return BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
        } finally {
            if (activeConnection === conn) activeConnection = null
            runCatching { conn.disconnect() }
        }
    }

    override fun disconnect() {
        connected = false
        activeTransport = null
        resolvedHttpPort = null
        discoveredSn = null
        modbusClient.close()
        val conn = activeConnection
        activeConnection = null
        if (conn != null) {
            runCatching { conn.disconnect() }
        }
    }

    override fun isConnected(): Boolean = connected || modbusClient.isConnected

    companion object {
        private const val HTTP_TIMEOUT_MS = 3500

        fun applySunSpecScale(raw: Int, scaleFactor: Int): Double {
            if (scaleFactor !in -10..10) return raw.toDouble()
            return raw * 10.0.pow(scaleFactor.toDouble())
        }

        fun mapModbusValues(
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

        /**
         * Parses Solplanet / AISWEI dongle HTTP CGI payloads (`device=2` inverter, optional `device=3` meter,
         * optional `device=4` battery) into unified [SolarTelemetry].
         */
        fun parseHttpPayloads(
            inverterJson: String,
            meterJson: String? = null,
            batteryJson: String? = null,
            timestamp: Long = System.currentTimeMillis()
        ): SolarTelemetry {
            val invRoot = try {
                JSONObject(inverterJson)
            } catch (e: Exception) {
                throw IOException("Risposta JSON Solplanet non valida: ${e.message}", e)
            }

            if (!invRoot.has("pac") && !invRoot.has("etd")) {
                throw IOException("Risposta Solplanet non valida: campi pac/etd mancanti")
            }

            val activePowerW = invRoot.optDouble("pac", 0.0).roundToInt()
            val pvPowerW = if (invRoot.has("ppv") && !invRoot.isNull("ppv")) {
                invRoot.optDouble("ppv", 0.0).roundToInt().coerceAtLeast(0)
            } else {
                activePowerW.coerceAtLeast(0)
            }
            val dailyYieldKWh = (invRoot.optDouble("etd", 0.0) / 10.0).coerceAtLeast(0.0)

            var gridPowerW = 0
            var hasMeter = false
            if (!meterJson.isNullOrBlank()) {
                runCatching {
                    val meterRoot = JSONObject(meterJson)
                    val meterPac = when {
                        meterRoot.has("pac") && !meterRoot.isNull("pac") -> meterRoot.optDouble("pac", Double.NaN)
                        meterRoot.has("p_grid") && !meterRoot.isNull("p_grid") -> meterRoot.optDouble("p_grid", Double.NaN)
                        else -> Double.NaN
                    }
                    if (!meterPac.isNaN() && !meterPac.isInfinite()) {
                        gridPowerW = meterPac.roundToInt()
                        hasMeter = true
                    }
                }
            }

            var batteryPowerW = 0
            var batterySoc = 0.0
            var hasBattery = false
            if (!batteryJson.isNullOrBlank()) {
                runCatching {
                    val batRoot = JSONObject(batteryJson)
                    val rawBatPower = when {
                        batRoot.has("pb") && !batRoot.isNull("pb") -> batRoot.optDouble("pb", Double.NaN)
                        batRoot.has("pbat") && !batRoot.isNull("pbat") -> batRoot.optDouble("pbat", Double.NaN)
                        else -> Double.NaN
                    }
                    val rawSoc = if (batRoot.has("soc") && !batRoot.isNull("soc")) {
                        batRoot.optDouble("soc", Double.NaN)
                    } else {
                        Double.NaN
                    }
                    if (!rawBatPower.isNaN() && !rawBatPower.isInfinite()) {
                        batteryPowerW = rawBatPower.roundToInt()
                        hasBattery = true
                    }
                    if (!rawSoc.isNaN() && !rawSoc.isInfinite()) {
                        batterySoc = rawSoc.coerceIn(0.0, 100.0)
                        hasBattery = true
                    }
                }
            }

            return mapModbusValues(
                pvPowerW = pvPowerW,
                activePowerW = activePowerW,
                dailyYieldKWh = dailyYieldKWh,
                gridPowerW = gridPowerW,
                batterySoc = batterySoc,
                batteryPowerW = batteryPowerW,
                hasBattery = hasBattery,
                hasMeter = hasMeter,
                timestamp = timestamp
            )
        }
    }
}
