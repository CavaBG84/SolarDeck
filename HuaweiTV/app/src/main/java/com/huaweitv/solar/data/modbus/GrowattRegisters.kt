package com.huaweitv.solar.data.modbus

/**
 * Modbus TCP Input Register mapping (FC 0x04) for Growatt inverters
 * (MIN-TL-XH, MOD, MID, SPH, SPA series).
 * Powers are scaled in 0.1 W and energies in 0.1 kWh.
 */
object GrowattRegisters {
    const val FC_READ_INPUT_REGISTERS = 0x04
    const val DEFAULT_UNIT_ID = 1

    const val NAN_U32: Long = 0xFFFFFFFFL
    const val NAN_U16: Int = 0xFFFF

    /** Total PV Input Power (UINT32, 2 registers, / 10.0 -> W) */
    const val REG_PV_TOTAL_POWER = 1

    /** Output AC Active Power (UINT32, 2 registers, / 10.0 -> W) */
    const val REG_ACTIVE_POWER = 35

    /** Daily Generated Energy Eac_today (UINT32, 2 registers, / 10.0 -> kWh) */
    const val REG_DAILY_YIELD = 53

    // --- Grid / Meter ---
    /** Grid Import Power (UINT32, 2 registers, / 10.0 -> W) */
    const val REG_GRID_IMPORT = 3041

    /** Grid Export Power (UINT32, 2 registers, / 10.0 -> W) */
    const val REG_GRID_EXPORT = 3043

    /** Fallback Bidirectional Meter Power (INT32, 2 registers, / 10.0 -> W) */
    const val REG_METER_POWER = 1021

    // --- Hybrid Battery (SPH / MIN-XH) ---
    /** Battery SoC in % (UINT16, 1 register) */
    const val REG_BATTERY_SOC = 3171

    /** Battery Discharge Power (UINT32, 2 registers, / 10.0 -> W) */
    const val REG_BATTERY_DISCHARGE = 3178

    /** Battery Charge Power (UINT32, 2 registers, / 10.0 -> W) */
    const val REG_BATTERY_CHARGE = 3180
}
