package com.huaweitv.solar.data.modbus

/**
 * Modbus TCP Register mapping for Solplanet (AISWEI) inverters (native AISWEI Input Registers FC 0x04
 * and SunSpec Holding Registers FC 0x03).
 */
object SolplanetRegisters {
    const val FC_READ_HOLDING_REGISTERS = 0x03
    const val FC_READ_INPUT_REGISTERS = 0x04

    // --- Native AISWEI Input Registers (FC 0x04) ---
    /** Daily Yield in kWh (UINT32, 2 registers, scale factor: divide by 10.0) */
    const val REG_AISWEI_DAILY_YIELD = 1302

    /** Inverter Active Power AC in Watts (INT32, 2 registers) */
    const val REG_AISWEI_ACTIVE_POWER = 1318

    /** Hybrid Battery Charge/Discharge Power in Watts (INT32, 2 registers, optional) */
    const val REG_AISWEI_BATTERY_POWER = 1402

    /** Hybrid Battery SoC in % (UINT16, 1 register, optional) */
    const val REG_AISWEI_BATTERY_SOC = 1405

    /** Smart Meter Grid Active Power in Watts (INT32, 2 registers, optional) */
    const val REG_AISWEI_METER_POWER = 1502

    // --- SunSpec Holding Registers (FC 0x03) fallback ---
    /** SunSpec magic identifier "SunS" (0x53756E53, UINT32, 2 registers) */
    const val REG_SUNSPEC_MAGIC = 40000
    const val SUNSPEC_MAGIC_VALUE = 0x53756E53L

    /** SunSpec Inverter Common Model Block (101/103) */
    const val REG_SUNSPEC_MODEL_ID = 40069
    const val REG_SUNSPEC_AC_POWER = 40083
    const val REG_SUNSPEC_AC_POWER_SF = 40084
    const val REG_SUNSPEC_TOTAL_ENERGY = 40093
    const val REG_SUNSPEC_DC_POWER = 40100
    const val REG_SUNSPEC_DC_POWER_SF = 40101

    /** HTTP JSON API default dongle port */
    const val DEFAULT_HTTP_PORT = 8484
    const val ALT_HTTP_PORT = 80
}
