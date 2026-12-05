package com.huaweitv.solar.data.model

/**
 * Supported inverter brands persisted under SharedPreferences key `inverter_brand`.
 */
enum class InverterBrand(
    val prefValue: String,
    val displayName: String,
    val shortLabel: String,
    val subtitle: String,
    val defaultPort: Int,
    val requiresUnitId: Boolean
) {
    HUAWEI(
        prefValue = "HUAWEI",
        displayName = "Huawei SUN2000 (Modbus TCP)",
        shortLabel = "Huawei SUN2000 (Modbus TCP)",
        subtitle = "SUN2000 + LUNA2000",
        defaultPort = 502,
        requiresUnitId = true
    ),
    FRONIUS(
        prefValue = "FRONIUS",
        displayName = "Fronius (Solar API locale)",
        shortLabel = "Fronius (Solar API locale)",
        subtitle = "FRONIUS SOLAR API v1",
        defaultPort = 80,
        requiresUnitId = false
    ),
    SOLPLANET(
        prefValue = "SOLPLANET",
        displayName = "Solplanet (Modbus / API locale)",
        shortLabel = "Solplanet (Modbus / API)",
        subtitle = "SOLPLANET / AISWEI",
        defaultPort = 502,
        requiresUnitId = true
    ),
    ZCS_AZZURRO(
        prefValue = "ZCS_AZZURRO",
        displayName = "ZCS Azzurro",
        shortLabel = "ZCS Azzurro",
        subtitle = "ZCS AZZURRO (MODBUS TCP)",
        defaultPort = 502,
        requiresUnitId = true
    ),
    SUNGROW(
        prefValue = "SUNGROW",
        displayName = "Sungrow",
        shortLabel = "Sungrow",
        subtitle = "SUNGROW (SH / SG MODBUS TCP)",
        defaultPort = 502,
        requiresUnitId = true
    ),
    SMA(
        prefValue = "SMA",
        displayName = "SMA",
        shortLabel = "SMA",
        subtitle = "SMA (SUNNY BOY / TRIPOWER)",
        defaultPort = 502,
        requiresUnitId = true
    ),
    SOLAREDGE(
        prefValue = "SOLAREDGE",
        displayName = "SolarEdge",
        shortLabel = "SolarEdge",
        subtitle = "SOLAREDGE (SUNSPEC + STOREDGE)",
        defaultPort = 1502,
        requiresUnitId = true
    ),
    GOODWE(
        prefValue = "GOODWE",
        displayName = "GoodWe",
        shortLabel = "GoodWe",
        subtitle = "GOODWE (ET / EH / ES / DNS)",
        defaultPort = 502,
        requiresUnitId = true
    ),
    GROWATT(
        prefValue = "GROWATT",
        displayName = "Growatt",
        shortLabel = "Growatt",
        subtitle = "GROWATT (MIN / MOD / SPH / SPA)",
        defaultPort = 502,
        requiresUnitId = true
    ),
    SOLIS(
        prefValue = "SOLIS",
        displayName = "Solis",
        shortLabel = "Solis",
        subtitle = "SOLIS / GINLONG (RHI / S6 / S5)",
        defaultPort = 502,
        requiresUnitId = true
    ),
    ENPHASE(
        prefValue = "ENPHASE",
        displayName = "Enphase",
        shortLabel = "Enphase",
        subtitle = "ENPHASE (IQ GATEWAY / ENVOY-S)",
        defaultPort = 80,
        requiresUnitId = false
    ),
    VIESSMANN(
        prefValue = "VIESSMANN",
        displayName = "Viessmann",
        shortLabel = "Viessmann",
        subtitle = "VIESSMANN (VITOCHARGE VX3 / VITOVOLT)",
        defaultPort = 502,
        requiresUnitId = true
    );

    companion object {
        fun fromKey(key: String?): InverterBrand {
            if (key.isNullOrBlank()) return HUAWEI
            val normalized = key.trim().uppercase()
            return when (normalized) {
                "FRONIUS", "FRONIUS_SOLAR_API" -> FRONIUS
                "SOLPLANET", "AISWEI", "SOLPLANET_MODBUS", "SOLPLANET_API" -> SOLPLANET
                "ZCS_AZZURRO", "ZCS", "ZUCCHETTI", "AZZURRO", "SOFAR" -> ZCS_AZZURRO
                "SUNGROW", "SUNGROW_SH", "SUNGROW_SG", "WINET" -> SUNGROW
                "SMA", "SUNNY_BOY", "SUNNY_TRIPOWER", "SMA_MODBUS" -> SMA
                "SOLAREDGE", "SE", "STOREDGE", "SOLAREDGE_SUNSPEC" -> SOLAREDGE
                "GOODWE", "GOODWE_ET", "GOODWE_MODBUS" -> GOODWE
                "GROWATT", "GROWATT_MODBUS", "GROWATT_SPH", "GROWATT_MIN" -> GROWATT
                "SOLIS", "GINLONG", "SOLIS_MODBUS", "SOLIS_RHI" -> SOLIS
                "ENPHASE", "ENVOY", "ENVOY_S", "IQ_GATEWAY", "ENPHASE_ENVOY" -> ENPHASE
                "VIESSMANN", "VITOCHARGE", "VITOCHARGE_VX3", "VITOVOLT", "VIESSMANN_SUNSPEC" -> VIESSMANN
                else -> HUAWEI
            }
        }
    }
}
