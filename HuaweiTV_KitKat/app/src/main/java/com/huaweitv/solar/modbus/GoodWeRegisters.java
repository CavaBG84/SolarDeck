package com.huaweitv.solar.modbus;

/**
 * Modbus TCP Holding Register mapping (FC 0x03) for GoodWe inverters
 * (ET, EH, ES-G2, EM, DNS, MS series).
 * Standard default Unit ID is 247 (0xF7).
 */
public final class GoodWeRegisters {
    private GoodWeRegisters() {}

    public static final int FC_READ_HOLDING_REGISTERS = 0x03;
    public static final int DEFAULT_UNIT_ID = 247;

    public static final long NAN_U32 = 0xFFFFFFFFL;
    public static final int NAN_U16 = 0xFFFF;

    // --- PV String Powers (UINT32, 2 registers, W) ---
    public static final int REG_PV1_POWER = 35105;
    public static final int REG_PV2_POWER = 35109;
    public static final int REG_PV3_POWER = 35113;
    public static final int REG_PV4_POWER = 35117;

    // --- AC Active Power & Grid Meter (INT32, 2 registers, W) ---
    /** Inverter Active Power AC (INT32, 2 registers, W) */
    public static final int REG_ACTIVE_POWER = 35138;

    /** Total Meter / Grid Power (INT32, 2 registers, W; + Export / - Import) */
    public static final int REG_GRID_POWER = 35140;

    // --- Daily Yield (UINT32, 2 registers, / 10.0 -> kWh) ---
    public static final int REG_DAILY_YIELD = 35193;

    // --- Battery (Hybrid ET / EH / ES / EM) ---
    /** Battery Power (INT32, 2 registers, W; GoodWe native + Discharge / - Charge -> negated for SolarDeck) */
    public static final int REG_BATTERY_POWER = 35182;

    /** Battery SoC in % (UINT16, 1 register) */
    public static final int REG_BATTERY_SOC = 37007;
}
