package com.huaweitv.solar.data.model

import android.content.SharedPreferences
import com.huaweitv.solar.data.repository.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class SettingsModelTest {

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            if (key != null && data.containsKey(key)) data[key] as? String else defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = key != null && data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) data.clear()
                pending.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            }
        }
    }

    @Test
    fun testDefaultAppSettings() {
        val settings = AppSettings()
        assertEquals(InverterBrand.HUAWEI, settings.inverterBrand)
        assertFalse(settings.hasSmartGuard)
        assertEquals(502, settings.port)
        assertEquals(1, settings.unitId)
        assertEquals(2, settings.wallboxUnitId)
        assertEquals(1, settings.froniusDeviceId)
        assertEquals(10, settings.pollingIntervalSeconds)
        assertFalse(settings.mockMode)
        assertEquals("it", settings.languageCode)
        assertEquals(AppLanguage.ITALIAN, settings.appLanguage)

        assertFalse(settings.meterAlarmEnabled)
        assertEquals(3.0, settings.contractPowerKw, 0.001)
        assertTrue(settings.meterAlarmSoundEnabled)

        assertFalse(settings.shellySheddingEnabled)
        assertEquals("", settings.shelly1Name)
        assertEquals("", settings.shelly1Ip)
        assertEquals(0, settings.shelly1Channel)
        assertEquals(ShellyGen.GEN2, settings.shelly1Gen)
        assertEquals(15, settings.shellyTriggerDelaySec)
    }

    @Test
    fun testEffectivePortPerBrand() {
        val huaweiCustom = AppSettings(inverterBrand = InverterBrand.HUAWEI, port = 6607)
        assertEquals(6607, huaweiCustom.effectivePort())

        val fronius = AppSettings(inverterBrand = InverterBrand.FRONIUS, port = 6607)
        assertEquals(80, fronius.effectivePort())
    }

    @Test
    fun testShellyGenFromKey() {
        assertEquals(ShellyGen.GEN2, ShellyGen.fromKey(null))
        assertEquals(ShellyGen.GEN2, ShellyGen.fromKey(""))
        assertEquals(ShellyGen.GEN2, ShellyGen.fromKey("GEN2"))
        assertEquals(ShellyGen.GEN1, ShellyGen.fromKey("GEN1"))
        assertEquals(ShellyGen.GEN1, ShellyGen.fromKey("gen1"))
        assertEquals(ShellyGen.GEN2, ShellyGen.fromKey("UNKNOWN"))
    }

    @Test
    fun testAppLanguageResolution() {
        assertNull(AppLanguage.fromKey(null))
        assertNull(AppLanguage.fromKey(""))
        assertEquals(AppLanguage.ITALIAN, AppLanguage.fromKey("it"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromKey("EN_US"))
        assertEquals(AppLanguage.GERMAN, AppLanguage.fromKey("de-DE"))
        assertEquals(AppLanguage.FRENCH, AppLanguage.fromKey("fr"))
        assertNull(AppLanguage.fromKey("es"))

        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromLocale(Locale.US))
        assertEquals(AppLanguage.GERMAN, AppLanguage.fromLocale(Locale.GERMANY))
        assertEquals(AppLanguage.FRENCH, AppLanguage.fromLocale(Locale.FRANCE))
        assertEquals(AppLanguage.ITALIAN, AppLanguage.fromLocale(Locale("es", "ES")))

        assertEquals(AppLanguage.FRENCH, AppLanguage.resolve("fr", Locale.US))
        assertEquals(AppLanguage.GERMAN, AppLanguage.resolve(null, Locale.GERMANY))
        assertEquals(AppLanguage.ITALIAN, AppLanguage.resolve("unknown", Locale("es")))
    }

    @Test
    fun testSaveAndLoadLanguageCodeInPreferences() {
        val prefs = InMemorySharedPreferences()
        listOf("it", "en", "de", "fr").forEach { code ->
            SettingsRepository.saveToPreferences(prefs, AppSettings(languageCode = code))
            val loaded = SettingsRepository.loadFromPreferences(prefs)
            assertEquals(code, loaded.languageCode)
            assertEquals(code, loaded.appLanguage.code)
        }
    }

    @Test
    fun testSaveAndLoadHasSmartGuardInPreferences() {
        val prefs = InMemorySharedPreferences()
        val initial = SettingsRepository.loadFromPreferences(prefs)
        assertFalse(initial.hasSmartGuard)
        assertEquals(2, initial.wallboxUnitId)

        SettingsRepository.saveToPreferences(
            prefs,
            AppSettings(inverterBrand = InverterBrand.HUAWEI, hasSmartGuard = true, wallboxUnitId = 5)
        )
        val loadedEnabled = SettingsRepository.loadFromPreferences(prefs)
        assertTrue(loadedEnabled.hasSmartGuard)
        assertEquals(5, loadedEnabled.wallboxUnitId)

        SettingsRepository.saveToPreferences(
            prefs,
            AppSettings(inverterBrand = InverterBrand.HUAWEI, hasSmartGuard = false, wallboxUnitId = 3)
        )
        val loadedDisabled = SettingsRepository.loadFromPreferences(prefs)
        assertFalse(loadedDisabled.hasSmartGuard)
        assertEquals(3, loadedDisabled.wallboxUnitId)
    }

    @Test
    fun testSaveAndLoadSolplanetSettingsInPreferences() {
        val prefs = InMemorySharedPreferences()
        assertEquals(SolplanetProtocol.AUTO, SettingsRepository.loadFromPreferences(prefs).solplanetProtocol)

        SettingsRepository.saveToPreferences(
            prefs,
            AppSettings(
                inverterBrand = InverterBrand.SOLPLANET,
                ipAddress = "192.168.1.90",
                port = 8484,
                unitId = 3,
                solplanetProtocol = SolplanetProtocol.HTTP_API
            )
        )
        val loaded = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.SOLPLANET, loaded.inverterBrand)
        assertEquals(8484, loaded.effectivePort())
        assertEquals(3, loaded.unitId)
        assertEquals(SolplanetProtocol.HTTP_API, loaded.solplanetProtocol)
    }

    @Test
    fun testSaveAndLoadZcsAzzurroSettingsInPreferences() {
        val prefs = InMemorySharedPreferences()
        SettingsRepository.saveToPreferences(
            prefs,
            AppSettings(
                inverterBrand = InverterBrand.ZCS_AZZURRO,
                ipAddress = "192.168.1.120",
                port = 502,
                unitId = 2
            )
        )
        val loaded = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.ZCS_AZZURRO, loaded.inverterBrand)
        assertEquals(502, loaded.effectivePort())
        assertEquals(2, loaded.unitId)
        assertEquals("ZCS Azzurro", loaded.inverterBrand.displayName)
    }

    @Test
    fun testSaveAndLoadSungrowSettingsInPreferences() {
        val prefs = InMemorySharedPreferences()
        SettingsRepository.saveToPreferences(
            prefs,
            AppSettings(
                inverterBrand = InverterBrand.SUNGROW,
                ipAddress = "192.168.1.130",
                port = 502,
                unitId = 1
            )
        )
        val loaded = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.SUNGROW, loaded.inverterBrand)
        assertEquals(502, loaded.effectivePort())
        assertEquals(1, loaded.unitId)
        assertEquals("Sungrow", loaded.inverterBrand.displayName)
    }

    @Test
    fun testSaveAndLoadSmaSettingsAndDefaultUnitId3InPreferences() {
        val prefs = InMemorySharedPreferences()
        prefs.edit().putString(SettingsRepository.KEY_INVERTER_BRAND, InverterBrand.SMA.prefValue).apply()
        val defaultSma = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.SMA, defaultSma.inverterBrand)
        assertEquals(502, defaultSma.effectivePort())
        assertEquals(3, defaultSma.unitId)

        SettingsRepository.saveToPreferences(
            prefs,
            AppSettings(
                inverterBrand = InverterBrand.SMA,
                ipAddress = "192.168.1.140",
                port = 502,
                unitId = 3
            )
        )
        val loaded = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.SMA, loaded.inverterBrand)
        assertEquals(502, loaded.effectivePort())
        assertEquals(3, loaded.unitId)
        assertEquals("SMA", loaded.inverterBrand.displayName)
    }

    @Test
    fun testSaveAndLoadSolarEdgeSettingsAndDefaultPort1502InPreferences() {
        val prefs = InMemorySharedPreferences()
        prefs.edit().putString(SettingsRepository.KEY_INVERTER_BRAND, InverterBrand.SOLAREDGE.prefValue).apply()
        val defaultSolarEdge = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.SOLAREDGE, defaultSolarEdge.inverterBrand)
        assertEquals(1502, defaultSolarEdge.effectivePort())
        assertEquals(1, defaultSolarEdge.unitId)

        SettingsRepository.saveToPreferences(
            prefs,
            AppSettings(
                inverterBrand = InverterBrand.SOLAREDGE,
                ipAddress = "192.168.1.150",
                port = 1502,
                unitId = 2
            )
        )
        val loaded = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.SOLAREDGE, loaded.inverterBrand)
        assertEquals(1502, loaded.effectivePort())
        assertEquals(2, loaded.unitId)
        assertEquals("SolarEdge", loaded.inverterBrand.displayName)
    }

    @Test
    fun testSaveAndLoadGoodWeSettingsAndDefaultUnitId247InPreferences() {
        val prefs = InMemorySharedPreferences()
        prefs.edit().putString("inverter_brand", "GOODWE").apply()
        val defaulted = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.GOODWE, defaulted.inverterBrand)
        assertEquals(502, defaulted.effectivePort())
        assertEquals(247, defaulted.unitId)

        val goodWe = AppSettings(
            inverterBrand = InverterBrand.GOODWE,
            ipAddress = "192.168.1.160",
            port = 502,
            unitId = 247,
            pollingIntervalSeconds = 10
        )
        SettingsRepository.saveToPreferences(prefs, goodWe)

        val loaded = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.GOODWE, loaded.inverterBrand)
        assertEquals(502, loaded.effectivePort())
        assertEquals(247, loaded.unitId)
        assertEquals("GoodWe", loaded.inverterBrand.displayName)
    }

    @Test
    fun testSaveAndLoadGrowattSettingsAndDefaultsInPreferences() {
        val prefs = InMemorySharedPreferences()
        prefs.edit().putString("inverter_brand", "GROWATT").apply()
        val defaulted = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.GROWATT, defaulted.inverterBrand)
        assertEquals(502, defaulted.effectivePort())
        assertEquals(1, defaulted.unitId)

        val growatt = AppSettings(
            inverterBrand = InverterBrand.GROWATT,
            ipAddress = "192.168.1.170",
            port = 502,
            unitId = 2,
            pollingIntervalSeconds = 10
        )
        SettingsRepository.saveToPreferences(prefs, growatt)

        val loaded = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.GROWATT, loaded.inverterBrand)
        assertEquals(502, loaded.effectivePort())
        assertEquals(2, loaded.unitId)
        assertEquals("Growatt", loaded.inverterBrand.displayName)
    }

    @Test
    fun testSaveAndLoadSolisSettingsAndDefaultsInPreferences() {
        val prefs = InMemorySharedPreferences()
        prefs.edit().putString("inverter_brand", "SOLIS").apply()
        val defaulted = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.SOLIS, defaulted.inverterBrand)
        assertEquals(502, defaulted.effectivePort())
        assertEquals(1, defaulted.unitId)

        val solis = AppSettings(
            inverterBrand = InverterBrand.SOLIS,
            ipAddress = "192.168.1.180",
            port = 502,
            unitId = 3,
            pollingIntervalSeconds = 10
        )
        SettingsRepository.saveToPreferences(prefs, solis)

        val loaded = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.SOLIS, loaded.inverterBrand)
        assertEquals(502, loaded.effectivePort())
        assertEquals(3, loaded.unitId)
        assertEquals("Solis", loaded.inverterBrand.displayName)
    }

    @Test
    fun testSaveAndLoadEnphaseSettingsPort80AndTokenInPreferences() {
        val prefs = InMemorySharedPreferences()
        prefs.edit().putString("inverter_brand", "ENPHASE").apply()
        val defaulted = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.ENPHASE, defaulted.inverterBrand)
        assertEquals(80, defaulted.effectivePort())
        assertEquals("", defaulted.enphaseToken)

        val enphase = AppSettings(
            inverterBrand = InverterBrand.ENPHASE,
            ipAddress = "192.168.1.190",
            port = 443,
            pollingIntervalSeconds = 10,
            enphaseToken = "eyJraWQiOiJ0ZXN0In0.payload.sig"
        )
        SettingsRepository.saveToPreferences(prefs, enphase)

        val loaded = SettingsRepository.loadFromPreferences(prefs)
        assertEquals(InverterBrand.ENPHASE, loaded.inverterBrand)
        assertEquals(443, loaded.effectivePort())
        assertEquals("eyJraWQiOiJ0ZXN0In0.payload.sig", loaded.enphaseToken)
        assertEquals("Enphase", loaded.inverterBrand.displayName)
    }
}
