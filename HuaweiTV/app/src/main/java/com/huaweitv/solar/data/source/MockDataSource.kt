package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.model.InverterBrand
import com.huaweitv.solar.data.model.SolarTelemetry
import kotlin.math.sin
import kotlin.random.Random

/**
 * Simulated [InverterDataSource] for UI testing and demo mode without a physical inverter.
 */
class MockDataSource(
    override val brand: InverterBrand = InverterBrand.HUAWEI,
    private val hasSmartGuard: Boolean = false
) : InverterDataSource {

    @Volatile
    private var connected = false
    private var step = 0.0
    private var baseDailyYield = when (brand) {
        InverterBrand.ZCS_AZZURRO -> 16.40
        InverterBrand.SUNGROW -> 17.10
        InverterBrand.SMA -> 15.60
        InverterBrand.SOLAREDGE -> 18.25
        InverterBrand.GOODWE -> 16.95
        InverterBrand.GROWATT -> 17.40
        InverterBrand.SOLIS -> 16.15
        InverterBrand.ENPHASE -> 18.60
        InverterBrand.VIESSMANN -> 17.80
        else -> 14.85
    }

    override suspend fun connect() {
        connected = true
    }

    override suspend fun fetchTelemetry(): SolarTelemetry {
        if (!connected) connect()
        step += 0.1
        baseDailyYield += 0.01

        val pvBase = when (brand) {
            InverterBrand.ZCS_AZZURRO -> 3800
            InverterBrand.SUNGROW -> 4100
            InverterBrand.SMA -> 3950
            InverterBrand.SOLAREDGE -> 4250
            InverterBrand.GOODWE -> 3900
            InverterBrand.GROWATT -> 4050
            InverterBrand.SOLIS -> 3750
            InverterBrand.ENPHASE -> 4300
            InverterBrand.VIESSMANN -> 4150
            else -> 3500
        }
        val pv = (pvBase + sin(step) * 600 + Random.nextInt(-50, 50)).toInt().coerceAtLeast(0)
        val house = (1600 + sin(step * 0.7) * 400 + Random.nextInt(-30, 30)).toInt().coerceAtLeast(100)
        val batterySoc = (78.5 + sin(step * 0.2) * 4.0).coerceIn(10.0, 100.0)
        val batteryPower = if (pv > house + 800) {
            (1200 + Random.nextInt(-40, 40)).coerceAtLeast(0)
        } else {
            -(600 + Random.nextInt(-20, 20))
        }

        val gridPower = pv - batteryPower - house
        val activePower = house + gridPower
        val showHuaweiWallbox = brand == InverterBrand.HUAWEI && hasSmartGuard
        val wallboxPower = if (showHuaweiWallbox) (3680 + Random.nextInt(-30, 30)).coerceAtLeast(0) else 0
        val wallboxSession = if (showHuaweiWallbox) 6.45 + (step * 0.05) else 0.0

        return SolarTelemetry(
            pvPowerW = pv,
            activePowerW = activePower,
            dailyYieldKWh = baseDailyYield,
            gridPowerW = gridPower,
            batterySoc = batterySoc,
            batteryPowerW = batteryPower,
            loadPowerW = house,
            timestamp = System.currentTimeMillis(),
            isConnected = true,
            hasBattery = true,
            hasMeter = true,
            errorMessage = null,
            wallboxPowerW = wallboxPower,
            wallboxSessionKwh = wallboxSession,
            wallboxStatus = if (showHuaweiWallbox) 4 else 0,
            hasWallbox = showHuaweiWallbox,
            isBackupMode = false
        )
    }

    override fun disconnect() {
        connected = false
    }

    override fun isConnected(): Boolean = connected
}
