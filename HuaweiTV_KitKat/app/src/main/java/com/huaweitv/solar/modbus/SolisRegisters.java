package com.huaweitv.solar.modbus;

/**
 * Modbus TCP Input Register mapping (FC 0x04) for Solis (Ginlong) inverters:
 * - Hybrid profile RHI / S6-EH (33000+)
 * - String fallback profile S5 / S6-GR (3000+)
 */
public final class SolisRegisters {
    private SolisRegisters() {}

    public static final int FC_READ_INPUT_REGISTERS = 0x04;
    public static final int DEFAULT_UNIT_ID = 1;

    public static final long NAN_U32 = 0xFFFFFFFFL;
    public static final int NAN_U16 = 0xFFFF;

    // --- Hybrid Profile RHI / S6-EH (33000+) ---
    public static final int REG_HYBRID_DAILY_YIELD = 33035;
    public static final int REG_HYBRID_PV_POWER = 33057;
    public static final int REG_HYBRID_ACTIVE_POWER = 33079;
    public static final int REG_HYBRID_GRID_POWER = 33130;
    public static final int REG_HYBRID_BATTERY_DIR = 33135;
    public static final int REG_HYBRID_BATTERY_SOC = 33139;
    public static final int REG_HYBRID_BATTERY_POWER = 33149;

    // --- String Fallback Profile S5 / S6-GR (3000+) ---
    public static final int REG_STRING_ACTIVE_POWER = 3004;
    public static final int REG_STRING_PV_POWER = 3006;
    public static final int REG_STRING_DAILY_YIELD = 3014;
}
