package com.huaweitv.solar.data.model

/**
 * Local communication protocol preference for Solplanet (AISWEI) inverters.
 */
enum class SolplanetProtocol(
    val prefValue: String,
    val shortLabel: String
) {
    AUTO("AUTO", "Auto"),
    MODBUS_TCP("MODBUS_TCP", "Modbus TCP"),
    HTTP_API("HTTP_API", "HTTP API");

    companion object {
        fun fromKey(key: String?): SolplanetProtocol {
            if (key.isNullOrBlank()) return AUTO
            return when (key.trim().uppercase()) {
                "MODBUS", "MODBUS_TCP" -> MODBUS_TCP
                "HTTP", "HTTP_API", "API" -> HTTP_API
                else -> AUTO
            }
        }
    }
}
