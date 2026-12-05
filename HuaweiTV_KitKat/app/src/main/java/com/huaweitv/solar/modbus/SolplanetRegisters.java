package com.huaweitv.solar.modbus;

/**
 * Modbus TCP Register mapping for Solplanet (AISWEI) inverters (native AISWEI Input Registers FC 0x04
 * and SunSpec Holding Registers FC 0x03).
 */
public final class SolplanetRegisters {
    private SolplanetRegisters() {}

    public static final int FC_READ_HOLDING_REGISTERS = 0x03;
    public static final int FC_READ_INPUT_REGISTERS = 0x04;

    // --- Native AISWEI Input Registers (FC 0x04) ---
    /** Daily Yield in kWh (UINT32, 2 registers, divide by 10.0) */
    public static final int REG_AISWEI_DAILY_YIELD = 1302;

    /** Inverter Active Power AC in Watts (INT32, 2 registers) */
    public static final int REG_AISWEI_ACTIVE_POWER = 1318;

    /** Hybrid Battery Charge/Discharge Power in Watts (INT32, 2 registers, optional) */
    public static final int REG_AISWEI_BATTERY_POWER = 1402;

    /** Hybrid Battery SoC in % (UINT16, 1 register, optional) */
    public static final int REG_AISWEI_BATTERY_SOC = 1405;

    /** Smart Meter Grid Active Power in Watts (INT32, 2 registers, optional) */
    public static final int REG_AISWEI_METER_POWER = 1502;

    // --- SunSpec Holding Registers (FC 0x03) fallback ---
    /** SunSpec magic identifier "SunS" (0x53756E53, UINT32, 2 registers) */
    public static final int REG_SUNSPEC_MAGIC = 40000;
    public static final long SUNSPEC_MAGIC_VALUE = 0x53756E53L;

    /** SunSpec Inverter Model Block (101/103) */
    public static final int REG_SUNSPEC_MODEL_ID = 40069;
    public static final int REG_SUNSPEC_AC_POWER = 40083;
    public static final int REG_SUNSPEC_AC_POWER_SF = 40084;
    public static final int REG_SUNSPEC_TOTAL_ENERGY = 40093;
    public static final int REG_SUNSPEC_DC_POWER = 40100;
    public static final int REG_SUNSPEC_DC_POWER_SF = 40101;

    /** HTTP JSON API default dongle port */
    public static final int DEFAULT_HTTP_PORT = 8484;
    public static final int ALT_HTTP_PORT = 80;
}
