package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.math.roundToInt

/**
 * Local LAN HTTP/HTTPS JSON data source for Enphase IQ Gateway / Envoy-S
 * (`/production.json?details=1` and optional `/ivp/ensemble/power` for IQ Battery).
 * Supports optional Bearer token authentication (Envoy firmware 7.x/8.x).
 */
class EnphaseDataSource(
    private val ipAddress: String,
    private val port: Int = InverterBrand.ENPHASE.defaultPort,
    private val bearerToken: String = ""
) : InverterDataSource {

    override val brand: InverterBrand = InverterBrand.ENPHASE

    @Volatile
    private var connected = false

    @Volatile
    private var activeConnection: HttpURLConnection? = null

    override suspend fun connect() {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            connected = false
            throw IOException("Indirizzo IP Enphase mancante")
        }
        connected = true
    }

    override suspend fun fetchTelemetry(): SolarTelemetry = withContext(Dispatchers.IO) {
        val host = ipAddress.trim()
        if (host.isEmpty()) {
            connected = false
            throw IOException("Indirizzo IP Enphase mancante")
        }

        val baseUrl = resolveBaseUrl(host, port, bearerToken)
        val productionUrl = "$baseUrl/production.json?details=1"

        val prodBody = fetchJson(host, productionUrl)
        val parsed = parseProductionJson(prodBody)

        // If /production.json has no storage reading, probe /ivp/ensemble/power in isolated try/catch
        var storageW = parsed.storageW
        var socPct = parsed.socPct
        if (storageW == null && socPct == null) {
            try {
                val ensembleUrl = "$baseUrl/ivp/ensemble/power"
                val ensembleBody = fetchJson(host, ensembleUrl)
                val ensemble = parseEnsemblePowerJson(ensembleBody)
                storageW = ensemble.first
                socPct = ensemble.second
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        connected = true
        mapValues(
            pvW = parsed.pvW,
            netConsumptionW = parsed.netConsumptionW,
            totalConsumptionW = parsed.totalConsumptionW,
            storageW = storageW,
            whToday = parsed.whToday,
            socPct = socPct
        )
    }

    private fun fetchJson(targetHost: String, endpoint: String): String {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Connection", "close")
            val token = bearerToken.trim()
            if (token.isNotEmpty()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (this is HttpsURLConnection) {
                configureLocalGatewayTls(this, targetHost)
            }
        }
        activeConnection = conn

        return try {
            val statusCode = conn.responseCode
            if (statusCode !in 200..299) {
                connected = false
                throw IOException("HTTP $statusCode da IQ Gateway Enphase ($endpoint)")
            }
            BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { reader ->
                reader.readText()
            }
        } catch (e: Exception) {
            connected = false
            throw e
        } finally {
            if (activeConnection === conn) {
                activeConnection = null
            }
            runCatching { conn.disconnect() }
        }
    }

    override fun disconnect() {
        connected = false
        val conn = activeConnection
        activeConnection = null
        if (conn != null) {
            runCatching { conn.disconnect() }
        }
    }

    override fun isConnected(): Boolean = connected

    private data class ParsedProduction(
        val pvW: Double?,
        val netConsumptionW: Double?,
        val totalConsumptionW: Double?,
        val storageW: Double?,
        val whToday: Double?,
        val socPct: Double?
    )

    companion object {
        private const val TIMEOUT_MS = 4500

        /**
         * Resolves HTTP vs HTTPS base URL for Enphase IQ Gateway / Envoy-S.
         * Uses HTTPS when port == 443 or a Bearer token is supplied (Envoy FW 7.x/8.x).
         */
        fun resolveBaseUrl(host: String, port: Int, bearerToken: String = ""): String {
            val trimmedHost = host.trim()
            val effectivePort = if (port in 1..65535) port else InverterBrand.ENPHASE.defaultPort
            val useHttps = effectivePort == 443 || bearerToken.trim().isNotEmpty()
            val targetPort = if (useHttps && effectivePort == 80) 443 else effectivePort
            val scheme = if (useHttps) "https" else "http"
            val hostPort = if (targetPort == 80 || targetPort == 443) trimmedHost else "$trimmedHost:$targetPort"
            return "$scheme://$hostPort"
        }

        private fun configureLocalGatewayTls(conn: HttpsURLConnection, targetHost: String) {
            val localTrustManager = arrayOf<TrustManager>(
                object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                }
            )
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, localTrustManager, SecureRandom())
            conn.sslSocketFactory = sslContext.socketFactory
            conn.hostnameVerifier = HostnameVerifier { hostname, _ ->
                hostname != null && hostname.equals(targetHost, ignoreCase = true)
            }
        }

        private fun parseProductionJson(json: String): ParsedProduction {
            val root = try {
                JSONObject(json)
            } catch (e: Exception) {
                throw IOException("Risposta JSON Enphase non valida: ${e.message}", e)
            }

            var pvW: Double? = null
            var whToday: Double? = null
            var inverterFallbackPv: Double? = null
            var inverterFallbackWhToday: Double? = null

            val prodArray = root.optJSONArray("production")
            if (prodArray != null) {
                for (i in 0 until prodArray.length()) {
                    val item = prodArray.optJSONObject(i) ?: continue
                    val type = item.optString("type", "")
                    val measurementType = item.optString("measurementType", "")
                    val activeCount = item.optInt("activeCount", 0)
                    val wNow = item.optNullableDouble("wNow")
                    val itemWhToday = item.optNullableDouble("whToday")

                    if ((type == "eim" || measurementType == "production") && activeCount > 0) {
                        if (wNow != null) pvW = wNow
                        if (itemWhToday != null) whToday = itemWhToday
                    } else if (type == "inverters") {
                        if (inverterFallbackPv == null && wNow != null) inverterFallbackPv = wNow
                        if (inverterFallbackWhToday == null && itemWhToday != null) inverterFallbackWhToday = itemWhToday
                    }
                }
            }
            if (pvW == null) pvW = inverterFallbackPv
            if (whToday == null) whToday = inverterFallbackWhToday

            var netConsumptionW: Double? = null
            var totalConsumptionW: Double? = null
            val consArray = root.optJSONArray("consumption")
            if (consArray != null) {
                for (i in 0 until consArray.length()) {
                    val item = consArray.optJSONObject(i) ?: continue
                    val activeCount = item.optInt("activeCount", 1)
                    if (activeCount <= 0) continue
                    val measurementType = item.optString("measurementType", "")
                    val wNow = item.optNullableDouble("wNow") ?: continue
                    when (measurementType) {
                        "net-consumption" -> netConsumptionW = wNow
                        "total-consumption" -> totalConsumptionW = wNow
                    }
                }
            }

            var storageW: Double? = null
            var socPct: Double? = null
            val storageArray = root.optJSONArray("storage")
            if (storageArray != null) {
                for (i in 0 until storageArray.length()) {
                    val item = storageArray.optJSONObject(i) ?: continue
                    val activeCount = item.optInt("activeCount", 0)
                    val itemSoc = item.optNullableDouble("percentFull")
                    val itemW = item.optNullableDouble("wNow")
                    if (activeCount > 0 || itemSoc != null) {
                        if (itemW != null) storageW = itemW
                        if (itemSoc != null) socPct = itemSoc
                        break
                    }
                }
            }

            return ParsedProduction(
                pvW = pvW,
                netConsumptionW = netConsumptionW,
                totalConsumptionW = totalConsumptionW,
                storageW = storageW,
                whToday = whToday,
                socPct = socPct
            )
        }

        private fun parseEnsemblePowerJson(json: String): Pair<Double?, Double?> {
            val tokener = try {
                JSONTokener(json).nextValue()
            } catch (_: Exception) {
                return null to null
            }

            return when (tokener) {
                is JSONObject -> {
                    val devices = tokener.optJSONArray("devices")
                    if (devices != null && devices.length() > 0) {
                        aggregateEnsembleDevices(devices)
                    } else {
                        val aggMw = tokener.optNullableDouble("agg_p_mw")
                        val w = aggMw?.div(1000.0) ?: tokener.optNullableDouble("wNow")
                        val soc = tokener.optNullableDouble("enc_agg_soc") ?: tokener.optNullableDouble("percentFull")
                        w to soc
                    }
                }
                is JSONArray -> aggregateEnsembleDevices(tokener)
                else -> null to null
            }
        }

        private fun aggregateEnsembleDevices(array: JSONArray): Pair<Double?, Double?> {
            var totalW = 0.0
            var hasPower = false
            var socSum = 0.0
            var socCount = 0

            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val aggMw = obj.optNullableDouble("agg_p_mw")
                val w = aggMw?.div(1000.0) ?: obj.optNullableDouble("wNow")
                if (w != null) {
                    totalW += w
                    hasPower = true
                }
                val soc = obj.optNullableDouble("percentFull") ?: obj.optNullableDouble("soc")
                if (soc != null) {
                    socSum += soc
                    socCount++
                }
            }
            val avgSoc = if (socCount > 0) socSum / socCount else null
            return (if (hasPower) totalW else null) to avgSoc
        }

        private fun JSONObject.optNullableDouble(key: String): Double? {
            if (!has(key) || isNull(key)) return null
            val v = optDouble(key, Double.NaN)
            return if (v.isNaN()) null else v
        }

        /**
         * Maps raw Enphase IQ Gateway values into SolarDeck's normalized [SolarTelemetry] conventions:
         * - `netConsumptionW`: Enphase + Import / - Export -> negated to SolarDeck + Export / - Import
         * - `storageW`: Enphase + Discharge / - Charge -> negated to SolarDeck + Charge / - Discharge
         * - `whToday`: divided by 1000.0 -> dailyYieldKWh
         */
        fun mapValues(
            pvW: Double?,
            netConsumptionW: Double?,
            totalConsumptionW: Double?,
            storageW: Double?,
            whToday: Double?,
            socPct: Double?,
            activePowerW: Double? = pvW,
            timestamp: Long = System.currentTimeMillis()
        ): SolarTelemetry {
            val pvPowerW = (pvW ?: 0.0).roundToInt().coerceAtLeast(0)
            val resolvedActivePowerW = (activePowerW ?: pvW ?: 0.0).roundToInt()
            val hasMeter = netConsumptionW != null
            val gridPowerW = if (netConsumptionW != null) (-netConsumptionW).roundToInt() else 0
            val batteryPowerW = if (storageW != null) (-storageW).roundToInt() else 0
            val batterySoc = (socPct ?: 0.0).coerceIn(0.0, 100.0)
            val hasBattery = socPct != null || (storageW != null && storageW != 0.0)
            val dailyYieldKWh = ((whToday ?: 0.0) / 1000.0).coerceAtLeast(0.0)
            val loadPowerW = if (totalConsumptionW != null) {
                totalConsumptionW.roundToInt().coerceAtLeast(0)
            } else {
                (resolvedActivePowerW - gridPowerW).coerceAtLeast(0)
            }

            return SolarTelemetry(
                pvPowerW = pvPowerW,
                activePowerW = resolvedActivePowerW,
                dailyYieldKWh = dailyYieldKWh,
                gridPowerW = gridPowerW,
                batterySoc = batterySoc,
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
