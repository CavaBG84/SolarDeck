package com.huaweitv.solar.model;

import android.content.SharedPreferences;
import com.huaweitv.solar.repository.SettingsRepository;
import org.junit.Test;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class SettingsModelTest {

    private static class InMemorySharedPreferences implements SharedPreferences {
        private final Map<String, Object> data = new HashMap<>();

        @Override
        public Map<String, ?> getAll() {
            return new HashMap<>(data);
        }

        @Override
        public String getString(String key, String defValue) {
            Object val = data.get(key);
            return val instanceof String ? (String) val : defValue;
        }

        @Override
        public Set<String> getStringSet(String key, Set<String> defValues) {
            return defValues;
        }

        @Override
        public int getInt(String key, int defValue) {
            Object val = data.get(key);
            return val instanceof Integer ? (Integer) val : defValue;
        }

        @Override
        public long getLong(String key, long defValue) {
            Object val = data.get(key);
            return val instanceof Long ? (Long) val : defValue;
        }

        @Override
        public float getFloat(String key, float defValue) {
            Object val = data.get(key);
            return val instanceof Float ? (Float) val : defValue;
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            Object val = data.get(key);
            return val instanceof Boolean ? (Boolean) val : defValue;
        }

        @Override
        public boolean contains(String key) {
            return data.containsKey(key);
        }

        @Override
        public Editor edit() {
            return new Editor() {
                private final Map<String, Object> pending = new HashMap<>();
                private boolean clearAll = false;

                @Override
                public Editor putString(String key, String value) {
                    pending.put(key, value);
                    return this;
                }

                @Override
                public Editor putStringSet(String key, Set<String> values) {
                    return this;
                }

                @Override
                public Editor putInt(String key, int value) {
                    pending.put(key, value);
                    return this;
                }

                @Override
                public Editor putLong(String key, long value) {
                    pending.put(key, value);
                    return this;
                }

                @Override
                public Editor putFloat(String key, float value) {
                    pending.put(key, value);
                    return this;
                }

                @Override
                public Editor putBoolean(String key, boolean value) {
                    pending.put(key, value);
                    return this;
                }

                @Override
                public Editor remove(String key) {
                    pending.put(key, null);
                    return this;
                }

                @Override
                public Editor clear() {
                    clearAll = true;
                    return this;
                }

                @Override
                public boolean commit() {
                    apply();
                    return true;
                }

                @Override
                public void apply() {
                    if (clearAll) data.clear();
                    for (Map.Entry<String, Object> entry : pending.entrySet()) {
                        if (entry.getValue() == null) {
                            data.remove(entry.getKey());
                        } else {
                            data.put(entry.getKey(), entry.getValue());
                        }
                    }
                }
            };
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}

        @Override
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}
    }

    @Test
    public void testDefaultAppSettings() {
        AppSettings settings = new AppSettings();
        assertEquals(InverterBrand.HUAWEI, settings.inverterBrand);
        assertFalse(settings.hasSmartGuard);
        assertEquals(502, settings.port);
        assertEquals(1, settings.unitId);
        assertEquals(2, settings.wallboxUnitId);
        assertEquals(1, settings.froniusDeviceId);
        assertEquals(10, settings.pollingIntervalSeconds);
        assertFalse(settings.mockMode);
        assertEquals("it", settings.languageCode);
        assertEquals(AppLanguage.ITALIAN, settings.getLanguage());

        assertFalse(settings.meterAlarmEnabled);
        assertEquals(3.0, settings.contractPowerKw, 0.001);
        assertTrue(settings.meterAlarmSoundEnabled);

        assertFalse(settings.shellySheddingEnabled);
        assertEquals("", settings.shelly1Name);
        assertEquals("", settings.shelly1Ip);
        assertEquals(0, settings.shelly1Channel);
        assertEquals(ShellyGen.GEN2, settings.shelly1Gen);
        assertEquals(15, settings.shellyTriggerDelaySec);
    }

    @Test
    public void testEffectivePortPerBrand() {
        AppSettings huaweiCustom = new AppSettings("192.168.1.53", 6607, 0, 10, false);
        assertEquals(6607, huaweiCustom.getEffectivePort());
        assertEquals(0, huaweiCustom.unitId);

        AppSettings fronius = new AppSettings(InverterBrand.FRONIUS, "192.168.1.60", 6607, 0, 10, false);
        assertEquals(80, fronius.getEffectivePort());
    }

    @Test
    public void testShellyGenFromKey() {
        assertEquals(ShellyGen.GEN2, ShellyGen.fromKey(null));
        assertEquals(ShellyGen.GEN2, ShellyGen.fromKey(""));
        assertEquals(ShellyGen.GEN2, ShellyGen.fromKey("GEN2"));
        assertEquals(ShellyGen.GEN1, ShellyGen.fromKey("GEN1"));
        assertEquals(ShellyGen.GEN1, ShellyGen.fromKey("gen1"));
        assertEquals(ShellyGen.GEN2, ShellyGen.fromKey("UNKNOWN"));
    }

    @Test
    public void testAppLanguageResolution() {
        assertNull(AppLanguage.fromKey(null));
        assertNull(AppLanguage.fromKey(""));
        assertEquals(AppLanguage.ITALIAN, AppLanguage.fromKey("it"));
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromKey("EN_US"));
        assertEquals(AppLanguage.GERMAN, AppLanguage.fromKey("de-DE"));
        assertEquals(AppLanguage.FRENCH, AppLanguage.fromKey("fr"));
        assertNull(AppLanguage.fromKey("es"));

        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromLocale(Locale.US));
        assertEquals(AppLanguage.GERMAN, AppLanguage.fromLocale(Locale.GERMANY));
        assertEquals(AppLanguage.FRENCH, AppLanguage.fromLocale(Locale.FRANCE));
        assertEquals(AppLanguage.ITALIAN, AppLanguage.fromLocale(new Locale("es", "ES")));

        assertEquals(AppLanguage.FRENCH, AppLanguage.resolve("fr", Locale.US));
        assertEquals(AppLanguage.GERMAN, AppLanguage.resolve(null, Locale.GERMANY));
        assertEquals(AppLanguage.ITALIAN, AppLanguage.resolve("unknown", new Locale("es")));
    }

    @Test
    public void testSaveAndLoadLanguageCodeInPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        String[] codes = new String[]{"it", "en", "de", "fr"};
        for (String code : codes) {
            AppSettings updated = new AppSettings(
                InverterBrand.HUAWEI, "", 502, 1, 1, 10, false,
                code,
                false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
            );
            SettingsRepository.saveToPreferences(prefs, updated);
            AppSettings loaded = SettingsRepository.loadFromPreferences(prefs);
            assertEquals(code, loaded.languageCode);
            assertEquals(code, loaded.getLanguage().code);
        }
    }

    @Test
    public void testSaveAndLoadHasSmartGuardInPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        AppSettings initial = SettingsRepository.loadFromPreferences(prefs);
        assertFalse(initial.hasSmartGuard);
        assertEquals(2, initial.wallboxUnitId);

        AppSettings enabled = new AppSettings(
            InverterBrand.HUAWEI, true, "", 502, 1, 5, 1, 10, false,
            "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        SettingsRepository.saveToPreferences(prefs, enabled);
        AppSettings loadedEnabled = SettingsRepository.loadFromPreferences(prefs);
        assertTrue(loadedEnabled.hasSmartGuard);
        assertEquals(5, loadedEnabled.wallboxUnitId);

        AppSettings disabled = new AppSettings(
            InverterBrand.HUAWEI, false, "", 502, 1, 3, 1, 10, false,
            "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        SettingsRepository.saveToPreferences(prefs, disabled);
        AppSettings loadedDisabled = SettingsRepository.loadFromPreferences(prefs);
        assertFalse(loadedDisabled.hasSmartGuard);
        assertEquals(3, loadedDisabled.wallboxUnitId);
    }

    @Test
    public void testSaveAndLoadSolplanetSettingsInPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        assertEquals(SolplanetProtocol.AUTO, SettingsRepository.loadFromPreferences(prefs).solplanetProtocol);

        AppSettings solplanet = new AppSettings(
            InverterBrand.SOLPLANET, false, "192.168.1.90", 8484, 3, 2, 1,
            SolplanetProtocol.MODBUS_TCP, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        SettingsRepository.saveToPreferences(prefs, solplanet);
        AppSettings loaded = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.SOLPLANET, loaded.inverterBrand);
        assertEquals(8484, loaded.getEffectivePort());
        assertEquals(3, loaded.unitId);
        assertEquals(SolplanetProtocol.MODBUS_TCP, loaded.solplanetProtocol);
    }

    @Test
    public void testSaveAndLoadZcsAzzurroSettingsInPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        AppSettings zcs = new AppSettings(
            InverterBrand.ZCS_AZZURRO, false, "192.168.1.120", 502, 2, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        SettingsRepository.saveToPreferences(prefs, zcs);
        AppSettings loaded = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.ZCS_AZZURRO, loaded.inverterBrand);
        assertEquals(502, loaded.getEffectivePort());
        assertEquals(2, loaded.unitId);
        assertEquals("ZCS Azzurro", loaded.inverterBrand.displayName);
    }

    @Test
    public void testSaveAndLoadSungrowSettingsInPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        AppSettings sungrow = new AppSettings(
            InverterBrand.SUNGROW, false, "192.168.1.130", 502, 1, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        SettingsRepository.saveToPreferences(prefs, sungrow);
        AppSettings loaded = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.SUNGROW, loaded.inverterBrand);
        assertEquals(502, loaded.getEffectivePort());
        assertEquals(1, loaded.unitId);
        assertEquals("Sungrow", loaded.inverterBrand.displayName);
    }

    @Test
    public void testSaveAndLoadSmaSettingsAndDefaultUnitId3InPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        prefs.edit().putString(SettingsRepository.KEY_INVERTER_BRAND, InverterBrand.SMA.prefValue).apply();
        AppSettings defaultSma = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.SMA, defaultSma.inverterBrand);
        assertEquals(502, defaultSma.getEffectivePort());
        assertEquals(3, defaultSma.unitId);

        AppSettings sma = new AppSettings(
            InverterBrand.SMA, false, "192.168.1.140", 502, 3, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        SettingsRepository.saveToPreferences(prefs, sma);
        AppSettings loaded = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.SMA, loaded.inverterBrand);
        assertEquals(502, loaded.getEffectivePort());
        assertEquals(3, loaded.unitId);
        assertEquals("SMA", loaded.inverterBrand.displayName);
    }

    @Test
    public void testSaveAndLoadSolarEdgeSettingsAndDefaultPort1502InPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        prefs.edit().putString(SettingsRepository.KEY_INVERTER_BRAND, InverterBrand.SOLAREDGE.prefValue).apply();
        AppSettings defaultSolarEdge = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.SOLAREDGE, defaultSolarEdge.inverterBrand);
        assertEquals(1502, defaultSolarEdge.getEffectivePort());
        assertEquals(1, defaultSolarEdge.unitId);

        AppSettings solarEdge = new AppSettings(
            InverterBrand.SOLAREDGE, false, "192.168.1.150", 1502, 2, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        SettingsRepository.saveToPreferences(prefs, solarEdge);
        AppSettings loaded = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.SOLAREDGE, loaded.inverterBrand);
        assertEquals(1502, loaded.getEffectivePort());
        assertEquals(2, loaded.unitId);
        assertEquals("SolarEdge", loaded.inverterBrand.displayName);
    }

    @Test
    public void testSaveAndLoadGoodWeSettingsAndDefaultUnitId247InPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        prefs.edit().putString("inverter_brand", "GOODWE").apply();
        AppSettings defaulted = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.GOODWE, defaulted.inverterBrand);
        assertEquals(502, defaulted.getEffectivePort());
        assertEquals(247, defaulted.unitId);

        AppSettings goodWe = new AppSettings(
            InverterBrand.GOODWE, false, "192.168.1.160", 502, 247, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        SettingsRepository.saveToPreferences(prefs, goodWe);

        AppSettings loaded = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.GOODWE, loaded.inverterBrand);
        assertEquals(502, loaded.getEffectivePort());
        assertEquals(247, loaded.unitId);
        assertEquals("GoodWe", loaded.inverterBrand.displayName);
    }

    @Test
    public void testSaveAndLoadGrowattSettingsAndDefaultsInPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        prefs.edit().putString("inverter_brand", "GROWATT").apply();
        AppSettings defaulted = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.GROWATT, defaulted.inverterBrand);
        assertEquals(502, defaulted.getEffectivePort());
        assertEquals(1, defaulted.unitId);

        AppSettings growatt = new AppSettings(
            InverterBrand.GROWATT, false, "192.168.1.170", 502, 2, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        SettingsRepository.saveToPreferences(prefs, growatt);

        AppSettings loaded = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.GROWATT, loaded.inverterBrand);
        assertEquals(502, loaded.getEffectivePort());
        assertEquals(2, loaded.unitId);
        assertEquals("Growatt", loaded.inverterBrand.displayName);
    }

    @Test
    public void testSaveAndLoadSolisSettingsAndDefaultsInPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        prefs.edit().putString("inverter_brand", "SOLIS").apply();
        AppSettings defaulted = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.SOLIS, defaulted.inverterBrand);
        assertEquals(502, defaulted.getEffectivePort());
        assertEquals(1, defaulted.unitId);

        AppSettings solis = new AppSettings(
            InverterBrand.SOLIS, false, "192.168.1.180", 502, 3, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15
        );
        SettingsRepository.saveToPreferences(prefs, solis);

        AppSettings loaded = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.SOLIS, loaded.inverterBrand);
        assertEquals(502, loaded.getEffectivePort());
        assertEquals(3, loaded.unitId);
        assertEquals("Solis", loaded.inverterBrand.displayName);
    }

    @Test
    public void testSaveAndLoadEnphaseSettingsPort80AndTokenInPreferences() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        prefs.edit().putString("inverter_brand", "ENPHASE").apply();
        AppSettings defaulted = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.ENPHASE, defaulted.inverterBrand);
        assertEquals(80, defaulted.getEffectivePort());
        assertEquals("", defaulted.enphaseToken);

        AppSettings enphase = new AppSettings(
            InverterBrand.ENPHASE, false, "192.168.1.190", 443, 1, 2, 1,
            SolplanetProtocol.AUTO, 10, false, "it",
            false, 3.0, true, false, "", "", 0, ShellyGen.GEN2, 15,
            "eyJraWQiOiJ0ZXN0In0.payload.sig"
        );
        SettingsRepository.saveToPreferences(prefs, enphase);

        AppSettings loaded = SettingsRepository.loadFromPreferences(prefs);
        assertEquals(InverterBrand.ENPHASE, loaded.inverterBrand);
        assertEquals(443, loaded.getEffectivePort());
        assertEquals("eyJraWQiOiJ0ZXN0In0.payload.sig", loaded.enphaseToken);
        assertEquals("Enphase", loaded.inverterBrand.displayName);
    }
}
