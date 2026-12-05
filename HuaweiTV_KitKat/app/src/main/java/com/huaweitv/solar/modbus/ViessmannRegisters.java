package com.huaweitv.solar.modbus;

/**
 * Modbus TCP Holding Register mapping (FC 0x03) for Viessmann Vitocharge VX3 & Vitovolt inverters:
 * SunSpec Inverter (Model 101/103), Grid Meter (Model 201/203), and Storage (Model 124).
 */
public final class ViessmannRegisters {
    private ViessmannRegisters() {}

    public static final int FC_READ_HOLDING_REGISTERS = 0x03;
    public static final int DEFAULT_PORT = 502;
    public static final int DEFAULT_UNIT_ID = 1;

    public static final int SUNSPEC_INT16_UNIMPL = -32768; // 0x8000
    public static final int SUNSPEC_UINT16_UNIMPL = 0xFFFF;

    // --- SunSpec Inverter Model 101/103 ---
    /** AC Power (INT16, 1 reg) followed by AC Power Scale Factor (INT16 at 40084) */
    public static final int REG_AC_POWER = 40083;
    public static final int REG_AC_POWER_SF = 40084;

    /** DC Power (INT16, 1 reg) followed by DC Power Scale Factor (INT16 at 40101) */
    public static final int REG_DC_POWER = 40100;
    public static final int REG_DC_POWER_SF = 40101;

    // --- SunSpec Meter Model 201/203 ---
    /** Total Meter AC Power (INT16 at 40206) and Scale Factor (INT16 at 40210 -> read 5 registers) */
    public static final int REG_METER_AC_POWER = 40206;
    public static final int REG_METER_AC_POWER_SF = 40210;
    public static final int REG_METER_AC_POWER_QTY = 5;

    // --- SunSpec Storage Model 124 (Vitocharge VX3) ---
    /** Battery State of Charge (UINT16 at 40351) */
    public static final int REG_STORAGE_SOC = 40351;

    /** Battery Charge/Discharge Power (INT16 at 40355; + Charge / - Discharge) */
    public static final int REG_STORAGE_POWER = 40355;

    /** Battery SoC Scale Factor (INT16 at 40361) */
    public static final int REG_STORAGE_SOC_SF = 40361;

    /** Battery Power Scale Factor (INT16 at 40363) */
    public static final int REG_STORAGE_POWER_SF = 40363;

    /** Contiguous register count covering 40351..40363 */
    public static final int REG_STORAGE_BLOCK_QTY = 13;
}
