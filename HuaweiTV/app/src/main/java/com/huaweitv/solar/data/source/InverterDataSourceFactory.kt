package com.huaweitv.solar.data.source

import com.huaweitv.solar.data.model.AppSettings
import com.huaweitv.solar.data.model.InverterBrand

/**
 * Factory creating the appropriate [InverterDataSource] based on `inverter_brand` settings.
 */
object InverterDataSourceFactory {

    fun create(settings: AppSettings): InverterDataSource {
        if (settings.mockMode) {
            return MockDataSource(settings.inverterBrand, settings.hasSmartGuard)
        }
        return when (settings.inverterBrand) {
            InverterBrand.HUAWEI -> HuaweiDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                unitId = settings.unitId,
                hasSmartGuard = settings.hasSmartGuard,
                wallboxUnitId = settings.wallboxUnitId
            )
            InverterBrand.FRONIUS -> FroniusDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                deviceId = settings.froniusDeviceId
            )
            InverterBrand.SOLPLANET -> SolplanetDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                unitId = settings.unitId,
                protocol = settings.solplanetProtocol
            )
            InverterBrand.ZCS_AZZURRO -> ZcsAzzurroDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                unitId = settings.unitId
            )
            InverterBrand.SUNGROW -> SungrowDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                unitId = settings.unitId
            )
            InverterBrand.SMA -> SmaDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                unitId = settings.unitId
            )
            InverterBrand.SOLAREDGE -> SolarEdgeDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                unitId = settings.unitId
            )
            InverterBrand.GOODWE -> GoodWeDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                unitId = settings.unitId
            )
            InverterBrand.GROWATT -> GrowattDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                unitId = settings.unitId
            )
            InverterBrand.SOLIS -> SolisDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                unitId = settings.unitId
            )
            InverterBrand.ENPHASE -> EnphaseDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                bearerToken = settings.enphaseToken
            )
            InverterBrand.VIESSMANN -> ViessmannDataSource(
                ipAddress = settings.ipAddress,
                port = settings.effectivePort(),
                unitId = settings.unitId
            )
        }
    }
}
