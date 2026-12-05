package com.huaweitv.solar.data.modbus

/**
 * Modbus TCP Holding Register mapping (FC 0x03) for GoodWe inverters
 * (ET, EH, ES-G2, EM, DNS, MS series).
 * Standard default Unit ID is 247 (0xF7).
 */
object GoodWeRegisters {
    const val FC_READ_HOLDING_REGISTERS = 0x03
    const val DEFAULT_UNIT_ID = 247

    const val NAN_U32: Long = 0xFFFFFFFFL
    const val NAN_U16: Int = 0xFFFF

    // --- PV String Powers (UINT32, 2 registers, W) ---
    const val REG_PV1_POWER = 35105
    const val REG_PV2_POWER = 35109
    const val REG_PV3_POWER = 35113
    const val REG_PV4_POWER = 35117

    // --- AC Active Power & Grid Meter (INT32, 2 registers, W) ---
    /** Inverter Active Power AC (INT32, 2 registers, W) */
    const val REG_ACTIVE_POWER = 35138

    /** Total Meter / Grid Power (INT32, 2 registers, W; + Export / - Import) */
    const val REG_GRID_POWER = 35140

    // --- Daily Yield (UINT32, 2 registers, / 10.0 -> kWh) ---
    const val REG_DAILY_YIELD = 35193

    // --- Battery (Hybrid ET / EH / ES / EM) ---
    /** Battery Power (INT32, 2 registers, W; GoodWe native + Discharge / - Charge -> negated for SolarDeck) */
    const val REG_BATTERY_POWER = 35182

    /** Battery SoC in % (UINT16, 1 register) */
    const val REG_BATTERY_SOC = 37007
}
