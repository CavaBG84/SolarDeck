package com.huaweitv.solar.model;

import java.util.Locale;

/**
 * Supported inverter brands persisted under SharedPreferences key `inverter_brand`.
 */
public enum InverterBrand {
    HUAWEI(
        "HUAWEI",
        "Huawei SUN2000 (Modbus TCP)",
        "Huawei SUN2000 (Modbus TCP)",
        "SUN2000 + LUNA2000",
        502,
        true
    ),
    FRONIUS(
        "FRONIUS",
        "Fronius (Solar API locale)",
        "Fronius (Solar API locale)",
        "FRONIUS SOLAR API v1",
        80,
        false
    ),
    SOLPLANET(
        "SOLPLANET",
        "Solplanet (Modbus / API locale)",
        "Solplanet (Modbus / API)",
        "SOLPLANET / AISWEI",
        502,
        true
    ),
    ZCS_AZZURRO(
        "ZCS_AZZURRO",
        "ZCS Azzurro",
        "ZCS Azzurro",
        "ZCS AZZURRO (MODBUS TCP)",
        502,
        true
    ),
    SUNGROW(
        "SUNGROW",
        "Sungrow",
        "Sungrow",
        "SUNGROW (SH / SG MODBUS TCP)",
        502,
        true
    ),
    SMA(
        "SMA",
        "SMA",
        "SMA",
        "SMA (SUNNY BOY / TRIPOWER)",
        502,
        true
    ),
    SOLAREDGE(
        "SOLAREDGE",
        "SolarEdge",
        "SolarEdge",
        "SOLAREDGE (SUNSPEC + STOREDGE)",
        1502,
        true
    ),
    GOODWE(
        "GOODWE",
        "GoodWe",
        "GoodWe",
        "GOODWE (ET / EH / ES / DNS)",
        502,
        true
    ),
    GROWATT(
        "GROWATT",
        "Growatt",
        "Growatt",
        "GROWATT (MIN / MOD / SPH / SPA)",
        502,
        true
    ),
    SOLIS(
        "SOLIS",
        "Solis",
        "Solis",
        "SOLIS / GINLONG (RHI / S6 / S5)",
        502,
        true
    ),
    ENPHASE(
        "ENPHASE",
        "Enphase",
        "Enphase",
        "ENPHASE (IQ GATEWAY / ENVOY-S)",
        80,
        false
    ),
    VIESSMANN(
        "VIESSMANN",
        "Viessmann",
        "Viessmann",
        "VIESSMANN (VITOCHARGE VX3 / VITOVOLT)",
        502,
        true
    );

    public final String prefValue;
    public final String displayName;
    public final String shortLabel;
    public final String subtitle;
    public final int defaultPort;
    public final boolean requiresUnitId;

    InverterBrand(
        String prefValue,
        String displayName,
        String shortLabel,
        String subtitle,
        int defaultPort,
        boolean requiresUnitId
    ) {
        this.prefValue = prefValue;
        this.displayName = displayName;
        this.shortLabel = shortLabel;
        this.subtitle = subtitle;
        this.defaultPort = defaultPort;
        this.requiresUnitId = requiresUnitId;
    }

    public static InverterBrand fromKey(String key) {
        if (key == null || key.trim().isEmpty()) {
            return HUAWEI;
        }
        String normalized = key.trim().toUpperCase(Locale.ROOT);
        if ("FRONIUS".equals(normalized) || "FRONIUS_SOLAR_API".equals(normalized)) {
            return FRONIUS;
        }
        if ("SOLPLANET".equals(normalized)
            || "AISWEI".equals(normalized)
            || "SOLPLANET_MODBUS".equals(normalized)
            || "SOLPLANET_API".equals(normalized)) {
            return SOLPLANET;
        }
        if ("ZCS_AZZURRO".equals(normalized)
            || "ZCS".equals(normalized)
            || "ZUCCHETTI".equals(normalized)
            || "AZZURRO".equals(normalized)
            || "SOFAR".equals(normalized)) {
            return ZCS_AZZURRO;
        }
        if ("SUNGROW".equals(normalized)
            || "SUNGROW_SH".equals(normalized)
            || "SUNGROW_SG".equals(normalized)
            || "WINET".equals(normalized)) {
            return SUNGROW;
        }
        if ("SMA".equals(normalized)
            || "SUNNY_BOY".equals(normalized)
            || "SUNNY_TRIPOWER".equals(normalized)
            || "SMA_MODBUS".equals(normalized)) {
            return SMA;
        }
        if ("SOLAREDGE".equals(normalized)
            || "SE".equals(normalized)
            || "STOREDGE".equals(normalized)
            || "SOLAREDGE_SUNSPEC".equals(normalized)) {
            return SOLAREDGE;
        }
        if ("GOODWE".equals(normalized)
            || "GOODWE_ET".equals(normalized)
            || "GOODWE_MODBUS".equals(normalized)) {
            return GOODWE;
        }
        if ("GROWATT".equals(normalized)
            || "GROWATT_MODBUS".equals(normalized)
            || "GROWATT_SPH".equals(normalized)
            || "GROWATT_MIN".equals(normalized)) {
            return GROWATT;
        }
        if ("SOLIS".equals(normalized)
            || "GINLONG".equals(normalized)
            || "SOLIS_MODBUS".equals(normalized)
            || "SOLIS_RHI".equals(normalized)) {
            return SOLIS;
        }
        if ("ENPHASE".equals(normalized)
            || "ENVOY".equals(normalized)
            || "ENVOY_S".equals(normalized)
            || "IQ_GATEWAY".equals(normalized)
            || "ENPHASE_ENVOY".equals(normalized)) {
            return ENPHASE;
        }
        if ("VIESSMANN".equals(normalized)
            || "VITOCHARGE".equals(normalized)
            || "VITOCHARGE_VX3".equals(normalized)
            || "VITOVOLT".equals(normalized)
            || "VIESSMANN_SUNSPEC".equals(normalized)) {
            return VIESSMANN;
        }
        return HUAWEI;
    }
}
