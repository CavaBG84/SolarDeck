package com.huaweitv.solar.modbus;

/**
 * Native SMA Modbus TCP Input Register mapping (FC 0x04, Unit ID default 3, Big-Endian 32-bit).
 * Covers Sunny Boy, Sunny Tripower and Sunny Tripower Smart Energy series, including SMA NaN sentinels.
 */
public final class SmaRegisters {
    private SmaRegisters() {}

    public static final int FC_READ_INPUT_REGISTERS = 0x04;
    public static final int DEFAULT_UNIT_ID = 3;

    /** SMA NaN sentinel for signed 32-bit (S32) registers */
    public static final int NAN_S32 = Integer.MIN_VALUE; // 0x80000000

    /** SMA NaN sentinel for unsigned 32-bit (U32) registers */
    public static final long NAN_U32 = 0xFFFFFFFFL;

    /** Daily Yield (U32, 2 registers, Wh -> / 1000.0 kWh) */
    public static final int REG_DAILY_YIELD = 30535;

    /** DC Power Input A / Total PV Power (S32, 2 registers, W) */
    public static final int REG_PV_POWER_1 = 30773;

    /** DC Power Input B (S32, 2 registers, W; optional dual-MPPT) */
    public static final int REG_PV_POWER_2 = 30961;

    /** Total Active AC Power (S32, 2 registers, W) */
    public static final int REG_ACTIVE_POWER = 30775;

    /** Power drawn from grid / Grid Import (U32, 2 registers, W) */
    public static final int REG_GRID_IMPORT = 30865;

    /** Power fed into grid / Grid Export (U32, 2 registers, W) */
    public static final int REG_GRID_EXPORT = 30867;

    /** Battery State of Charge (U32, 2 registers, %) */
    public static final int REG_BATTERY_SOC = 30845;

    /** Battery Charging Power (U32, 2 registers, W) */
    public static final int REG_BATTERY_CHARGE_POWER = 31393;

    /** Battery Discharging Power (U32, 2 registers, W) */
    public static final int REG_BATTERY_DISCHARGE_POWER = 31395;
}
