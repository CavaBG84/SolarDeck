package com.huaweitv.solar.datasource;

import com.huaweitv.solar.model.InverterBrand;
import com.huaweitv.solar.model.SolarTelemetry;

import java.util.Random;

/**
 * Simulated {@link InverterDataSource} for UI testing and demo mode without a physical inverter.
 */
public class MockDataSource implements InverterDataSource {

    private final InverterBrand brand;
    private final boolean hasSmartGuard;
    private final Random random = new Random();
    private volatile boolean connected = false;
    private double step = 0.0;
    private double baseDailyYield = 14.85;

    public MockDataSource(InverterBrand brand) {
        this(brand, false);
    }

    public MockDataSource(InverterBrand brand, boolean hasSmartGuard) {
        this.brand = brand != null ? brand : InverterBrand.HUAWEI;
        this.hasSmartGuard = hasSmartGuard;
        if (this.brand == InverterBrand.ZCS_AZZURRO) {
            this.baseDailyYield = 16.40;
        } else if (this.brand == InverterBrand.SUNGROW) {
            this.baseDailyYield = 17.10;
        } else if (this.brand == InverterBrand.SMA) {
            this.baseDailyYield = 15.60;
        } else if (this.brand == InverterBrand.SOLAREDGE) {
            this.baseDailyYield = 18.25;
        } else if (this.brand == InverterBrand.GOODWE) {
            this.baseDailyYield = 16.95;
        } else if (this.brand == InverterBrand.GROWATT) {
            this.baseDailyYield = 17.40;
        } else if (this.brand == InverterBrand.SOLIS) {
            this.baseDailyYield = 16.15;
        } else if (this.brand == InverterBrand.ENPHASE) {
            this.baseDailyYield = 18.60;
        } else if (this.brand == InverterBrand.VIESSMANN) {
            this.baseDailyYield = 17.80;
        }
    }

    @Override
    public InverterBrand getBrand() {
        return brand;
    }

    @Override
    public void connect() {
        connected = true;
    }

    @Override
    public SolarTelemetry fetchTelemetry() {
        if (!connected) connect();
        step += 0.1;
        baseDailyYield += 0.01;

        int pvBase = 3500;
        if (brand == InverterBrand.ZCS_AZZURRO) {
            pvBase = 3800;
        } else if (brand == InverterBrand.SUNGROW) {
            pvBase = 4100;
        } else if (brand == InverterBrand.SMA) {
            pvBase = 3950;
        } else if (brand == InverterBrand.SOLAREDGE) {
            pvBase = 4250;
        } else if (brand == InverterBrand.GOODWE) {
            pvBase = 3900;
        } else if (brand == InverterBrand.GROWATT) {
            pvBase = 4050;
        } else if (brand == InverterBrand.SOLIS) {
            pvBase = 3750;
        } else if (brand == InverterBrand.ENPHASE) {
            pvBase = 4300;
        } else if (brand == InverterBrand.VIESSMANN) {
            pvBase = 4150;
        }
        int pv = Math.max(0, (int) (pvBase + Math.sin(step) * 600 + random.nextInt(100) - 50));
        int house = Math.max(100, (int) (1600 + Math.sin(step * 0.7) * 400 + random.nextInt(60) - 30));
        double batterySoc = Math.min(100.0, Math.max(10.0, 78.5 + Math.sin(step * 0.2) * 4.0));

        int batteryPower;
        if (pv > house + 800) {
            batteryPower = Math.max(0, 1200 + random.nextInt(80) - 40);
        } else {
            batteryPower = -(600 + random.nextInt(40) - 20);
        }

        int gridPower = pv - batteryPower - house;
        int activePower = house + gridPower;
        boolean showHuaweiWallbox = (brand == InverterBrand.HUAWEI && hasSmartGuard);
        int wallboxPower = showHuaweiWallbox ? Math.max(0, 3680 + random.nextInt(60) - 30) : 0;
        double wallboxSession = showHuaweiWallbox ? (6.45 + step * 0.05) : 0.0;

        return new SolarTelemetry(
            pv,
            activePower,
            house,
            baseDailyYield,
            gridPower,
            batterySoc,
            batteryPower,
            System.currentTimeMillis(),
            true,
            true,
            true,
            null,
            wallboxPower,
            wallboxSession,
            showHuaweiWallbox ? 4 : 0,
            showHuaweiWallbox,
            false
        );
    }

    @Override
    public void disconnect() {
        connected = false;
    }

    @Override
    public boolean isConnected() {
        return connected;
    }
}
