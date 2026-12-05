package com.huaweitv.solar.data.modbus

/**
 * Modbus TCP Input Register mapping (FC 0x04) for Solis (Ginlong) inverters:
 * - Hybrid profile RHI / S6-EH (33000+)
 * - String fallback profile S5 / S6-GR (3000+)
 */
object SolisRegisters {
    const val FC_READ_INPUT_REGISTERS = 0x04
    const val DEFAULT_UNIT_ID = 1

    const val NAN_U32: Long = 0xFFFFFFFFL
    const val NAN_U16: Int = 0xFFFF

    // --- Hybrid Profile RHI / S6-EH (33000+) ---
    /** Today PV Energy Generation (UINT16, 1 register, / 10.0 -> kWh) */
    const val REG_HYBRID_DAILY_YIELD = 33035

    /** Total PV Input Power (UINT32, 2 registers, W) */
    const val REG_HYBRID_PV_POWER = 33057

    /** Inverter Active AC Power (INT32, 2 registers, W) */
    const val REG_HYBRID_ACTIVE_POWER = 33079

    /** Meter / Grid Active Power (INT32, 2 registers, W; + Export / - Import) */
    const val REG_HYBRID_GRID_POWER = 33130

    /** Battery Direction (UINT16, 1 register: 0 = Charge, 1 = Discharge) */
    const val REG_HYBRID_BATTERY_DIR = 33135

    /** Battery SoC in % (UINT16, 1 register) */
    const val REG_HYBRID_BATTERY_SOC = 33139

    /** Battery Power Magnitude (UINT32, 2 registers, W; signed by REG_HYBRID_BATTERY_DIR) */
    const val REG_HYBRID_BATTERY_POWER = 33149

    // --- String Fallback Profile S5 / S6-GR (3000+) ---
    /** Active AC Power (UINT32, 2 registers, W) */
    const val REG_STRING_ACTIVE_POWER = 3004

    /** Total DC / PV Input Power (UINT32, 2 registers, W) */
    const val REG_STRING_PV_POWER = 3006

    /** Today Energy Generation (UINT16, 1 register, / 10.0 -> kWh) */
    const val REG_STRING_DAILY_YIELD = 3014
}
