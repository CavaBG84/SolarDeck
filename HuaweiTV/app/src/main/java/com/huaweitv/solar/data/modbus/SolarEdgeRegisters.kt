package com.huaweitv.solar.data.modbus

/**
 * Modbus TCP Holding Register mapping (FC 0x03) for SolarEdge inverters:
 * SunSpec Inverter (Model 101/103), Export+Import Meter (Model 201/203),
 * and StorEdge Battery registers (word-swapped IEEE-754 FLOAT32).
 */
object SolarEdgeRegisters {
    const val FC_READ_HOLDING_REGISTERS = 0x03
    const val DEFAULT_PORT = 1502
    const val SUNSPEC_INT16_UNIMPL = -32768 // 0x8000

    // --- SunSpec Inverter Model 101/103 ---
    /** AC Power (INT16, 1 reg) followed immediately by AC Power Scale Factor (INT16 at 40084) */
    const val REG_AC_POWER = 40083

    /** DC Power (INT16, 1 reg) followed immediately by DC Power Scale Factor (INT16 at 40101) */
    const val REG_DC_POWER = 40100

    // --- SunSpec Meter Model 201/203 ---
    /** Total Meter AC Power (INT16 at 40206) and Scale Factor (INT16 at 40210 -> read 5 registers) */
    const val REG_METER_AC_POWER = 40206
    const val REG_METER_AC_POWER_QTY = 5

    // --- StorEdge Battery Extension (0xE1xx, FLOAT32 little-endian word-swapped CDAB) ---
    /** Battery 1 Instantaneous Power (FLOAT32 word-swapped, 2 regs, W; + Charge / - Discharge) */
    const val REG_STOREDGE_BATTERY_POWER = 0xE174

    /** Battery 1 State of Energy / SoC (FLOAT32 word-swapped, 2 regs, %) */
    const val REG_STOREDGE_BATTERY_SOC = 0xE184
}
