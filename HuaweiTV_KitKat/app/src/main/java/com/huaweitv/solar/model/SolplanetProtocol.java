package com.huaweitv.solar.model;

import java.util.Locale;

/**
 * Local communication protocol preference for Solplanet (AISWEI) inverters.
 */
public enum SolplanetProtocol {
    AUTO("AUTO", "Auto"),
    MODBUS_TCP("MODBUS_TCP", "Modbus TCP"),
    HTTP_API("HTTP_API", "HTTP API");

    public final String prefValue;
    public final String shortLabel;

    SolplanetProtocol(String prefValue, String shortLabel) {
        this.prefValue = prefValue;
        this.shortLabel = shortLabel;
    }

    public static SolplanetProtocol fromKey(String key) {
        if (key == null || key.trim().isEmpty()) {
            return AUTO;
        }
        String normalized = key.trim().toUpperCase(Locale.ROOT);
        if ("MODBUS".equals(normalized) || "MODBUS_TCP".equals(normalized)) {
            return MODBUS_TCP;
        }
        if ("HTTP".equals(normalized) || "HTTP_API".equals(normalized) || "API".equals(normalized)) {
            return HTTP_API;
        }
        return AUTO;
    }
}
