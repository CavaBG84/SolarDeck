package com.huaweitv.solar.data.modbus

/**
 * Modbus TCP Holding Register mapping (FC 0x03) for ZCS Azzurro / Sofar OEM inverters.
 * Covers hybrid HYD / ZSS series (primary profile) and KTL / TLM string series (automatic fallback).
 */
object ZcsAzzurroRegisters {
    const val FC_READ_HOLDING_REGISTERS = 0x03

    // --- ZCS Azzurro HYD / ZSS Hybrid Series (Primary) ---
    /** Inverter Active Power AC (1157, INT16, * 10 W) */
    const val REG_HYD_ACTIVE_POWER = 0x0485

    /** PCC / Grid Active Power (1160, INT16, * 10 W; + Export / - Import) */
    const val REG_HYD_GRID_POWER = 0x0488

    /** PV1 Input Power (1414, UINT16, * 10 W) */
    const val REG_HYD_PV1_POWER = 0x0586

    /** PV2 Input Power (1417, UINT16, * 10 W) */
    const val REG_HYD_PV2_POWER = 0x0589

    /** Battery Charge/Discharge Power (1542, INT16, * 10 W; + Charge / - Discharge) */
    const val REG_HYD_BATTERY_POWER = 0x0606

    /** Battery State of Charge (1544, UINT16, %) */
    const val REG_HYD_BATTERY_SOC = 0x0608

    /** Daily Solar Generation Energy (1668, UINT32, 2 registers, / 100.0 kWh) */
    const val REG_HYD_DAILY_YIELD = 0x0684

    // --- ZCS Azzurro KTL / TLM String Series (Fallback) ---
    /** PV1 Power (10, UINT16, * 10 W) */
    const val REG_KTL_PV1_POWER = 0x000A

    /** PV2 Power (11, UINT16, * 10 W) */
    const val REG_KTL_PV2_POWER = 0x000B

    /** Inverter Active Power AC (12, INT16, * 10 W) */
    const val REG_KTL_ACTIVE_POWER = 0x000C

    /** Daily Solar Generation Energy (25, UINT16, / 100.0 kWh) */
    const val REG_KTL_DAILY_YIELD = 0x0019
}
