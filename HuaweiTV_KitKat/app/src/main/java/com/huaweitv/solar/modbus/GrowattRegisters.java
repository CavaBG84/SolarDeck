package com.huaweitv.solar.modbus;

/**
 * Modbus TCP Input Register mapping (FC 0x04) for Growatt inverters
 * (MIN-TL-XH, MOD, MID, SPH, SPA series).
 * Powers are scaled in 0.1 W and energies in 0.1 kWh.
 */
public final class GrowattRegisters {
    private GrowattRegisters() {}

    public static final int FC_READ_INPUT_REGISTERS = 0x04;
    public static final int DEFAULT_UNIT_ID = 1;

    public static final long NAN_U32 = 0xFFFFFFFFL;
    public static final int NAN_U16 = 0xFFFF;

    /** Total PV Input Power (UINT32, 2 registers, / 10.0 -> W) */
    public static final int REG_PV_TOTAL_POWER = 1;

    /** Output AC Active Power (UINT32, 2 registers, / 10.0 -> W) */
    public static final int REG_ACTIVE_POWER = 35;

    /** Daily Generated Energy Eac_today (UINT32, 2 registers, / 10.0 -> kWh) */
    public static final int REG_DAILY_YIELD = 53;

    // --- Grid / Meter ---
    public static final int REG_GRID_IMPORT = 3041;
    public static final int REG_GRID_EXPORT = 3043;
    public static final int REG_METER_POWER = 1021;

    // --- Hybrid Battery (SPH / MIN-XH) ---
    public static final int REG_BATTERY_SOC = 3171;
    public static final int REG_BATTERY_DISCHARGE = 3178;
    public static final int REG_BATTERY_CHARGE = 3180;
}
