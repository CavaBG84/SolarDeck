package com.huaweitv.solar.data.modbus

/**
 * Modbus TCP Input Register mapping (FC 0x04) for Sungrow inverters.
 * Uses 0-based Modbus addresses (Sungrow spec address - 1) and little-endian word order
 * (low word in first register, high word in second register) for 32-bit values.
 * Covers hybrid SHxxRT / SHxxT series and string SGxxRT / SGxxRS series.
 */
object SungrowRegisters {
    const val FC_READ_INPUT_REGISTERS = 0x04

    // --- Common / PV & Daily Yield (5xxx Input Registers) ---
    /** Daily PV Yield (UINT16, 1 register, / 10.0 -> kWh) */
    const val REG_DAILY_YIELD = 5002

    /** Total PV / DC Power (UINT32 word-swapped, 2 registers, W) */
    const val REG_PV_POWER = 5016

    // --- Active AC Power (Hybrid SH -> String SG fallback) ---
    /** Hybrid SH Total Active AC Power (INT32 word-swapped, 2 registers, W) */
    const val REG_HYBRID_ACTIVE_POWER = 13033

    /** String SG Total Active AC Power fallback (INT32 word-swapped, 2 registers, W) */
    const val REG_STRING_ACTIVE_POWER = 5030

    // --- Grid / Export Power (Hybrid SH -> String SG fallback) ---
    /** Hybrid SH Export / Grid Power (INT32 word-swapped, 2 registers, W; + Export / - Import) */
    const val REG_HYBRID_GRID_POWER = 13009

    /** String SG Grid / Meter Power fallback (INT32 word-swapped, 2 registers, W; + Export / - Import) */
    const val REG_STRING_GRID_POWER = 5082

    // --- Hybrid Battery (isolated try/catch block) ---
    /** Battery Charge/Discharge Power (INT16, 1 register, W; + Charge / - Discharge) */
    const val REG_BATTERY_POWER = 13021

    /** Battery State of Charge (UINT16, 1 register, / 10.0 -> %) */
    const val REG_BATTERY_SOC = 13022
}
