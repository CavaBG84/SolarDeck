package com.huaweitv.solar.datasource;

import com.huaweitv.solar.model.AppSettings;
import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolplanetProtocol;

/**
 * Factory creating the appropriate {@link InverterDataSource} based on `inverter_brand` settings.
 */
public final class InverterDataSourceFactory {

    private InverterDataSourceFactory() {}

    public static InverterDataSource create(AppSettings settings) {
        InverterBrand brand = (settings != null && settings.inverterBrand != null)
            ? settings.inverterBrand
            : InverterBrand.HUAWEI;

        if (settings != null && settings.mockMode) {
            return new MockDataSource(brand, settings.hasSmartGuard);
        }
        if (brand == InverterBrand.FRONIUS) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.FRONIUS.defaultPort;
            int deviceId = settings != null ? settings.froniusDeviceId : 1;
            return new FroniusDataSource(ip, port, deviceId);
        }
        if (brand == InverterBrand.SOLPLANET) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.SOLPLANET.defaultPort;
            int unitId = settings != null ? settings.unitId : 1;
            SolplanetProtocol proto = settings != null ? settings.solplanetProtocol : SolplanetProtocol.AUTO;
            return new SolplanetDataSource(ip, port, unitId, proto);
        }
        if (brand == InverterBrand.ZCS_AZZURRO) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.ZCS_AZZURRO.defaultPort;
            int unitId = settings != null ? settings.unitId : 1;
            return new ZcsAzzurroDataSource(ip, port, unitId);
        }
        if (brand == InverterBrand.SUNGROW) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.SUNGROW.defaultPort;
            int unitId = settings != null ? settings.unitId : 1;
            return new SungrowDataSource(ip, port, unitId);
        }
        if (brand == InverterBrand.SMA) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.SMA.defaultPort;
            int unitId = settings != null ? settings.unitId : 3;
            return new SmaDataSource(ip, port, unitId);
        }
        if (brand == InverterBrand.SOLAREDGE) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.SOLAREDGE.defaultPort;
            int unitId = settings != null ? settings.unitId : 1;
            return new SolarEdgeDataSource(ip, port, unitId);
        }
        if (brand == InverterBrand.GOODWE) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.GOODWE.defaultPort;
            int unitId = settings != null ? settings.unitId : 247;
            return new GoodWeDataSource(ip, port, unitId);
        }
        if (brand == InverterBrand.GROWATT) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.GROWATT.defaultPort;
            int unitId = settings != null ? settings.unitId : 1;
            return new GrowattDataSource(ip, port, unitId);
        }
        if (brand == InverterBrand.SOLIS) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.SOLIS.defaultPort;
            int unitId = settings != null ? settings.unitId : 1;
            return new SolisDataSource(ip, port, unitId);
        }
        if (brand == InverterBrand.ENPHASE) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.ENPHASE.defaultPort;
            String token = settings != null && settings.enphaseToken != null ? settings.enphaseToken : "";
            return new EnphaseDataSource(ip, port, token);
        }
        if (brand == InverterBrand.VIESSMANN) {
            String ip = settings != null ? settings.ipAddress : "";
            int port = settings != null ? settings.getEffectivePort() : InverterBrand.VIESSMANN.defaultPort;
            int unitId = settings != null ? settings.unitId : 1;
            return new ViessmannDataSource(ip, port, unitId);
        }
        String ip = settings != null ? settings.ipAddress : "";
        int port = settings != null ? settings.getEffectivePort() : InverterBrand.HUAWEI.defaultPort;
        int unitId = settings != null ? settings.unitId : 0;
        boolean hasSmartGuard = settings != null && settings.hasSmartGuard;
        int wallboxUnitId = settings != null ? settings.wallboxUnitId : 2;
        return new HuaweiDataSource(ip, port, unitId, hasSmartGuard, wallboxUnitId);
    }
}
