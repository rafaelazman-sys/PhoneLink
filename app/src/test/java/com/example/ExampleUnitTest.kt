package com.example

import com.example.data.AppSettings
import com.example.model.BleProtocol
import com.example.model.CallDirection
import com.example.model.CallRecord
import com.example.model.EspDeviceConfig
import com.example.model.EspResetConfig
import com.example.model.EspStatusInfo
import com.example.model.SmsForwardConfig
import com.example.service.PhoneDialer
import com.example.service.SmsForwarder
import com.example.ui.i18n.AppStringsCatalog
import com.example.ui.i18n.DataViewLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun bleProtocolUuidsAreValid() {
        assertEquals("4fafc201-1fb5-459e-8fcc-c5c9c331914b", BleProtocol.SERVICE_UUID.toString())
        assertEquals("beb5483e-36e1-4688-b7f5-ea07361b26a8", BleProtocol.CHAR_CALL_UUID.toString())
        assertEquals("beb5483f-36e1-4688-b7f5-ea07361b26a8", BleProtocol.CHAR_STATUS_UUID.toString())
        assertEquals("beb54840-36e1-4688-b7f5-ea07361b26a8", BleProtocol.CHAR_TIME_UUID.toString())
        assertEquals("beb54841-36e1-4688-b7f5-ea07361b26a8", BleProtocol.CHAR_CONFIG_UUID.toString())
    }

    @Test
    fun defaultResetConfigMatchesSpec() {
        val cfg = EspResetConfig()
        assertEquals(9, cfg.pin)
        assertEquals(3, cfg.promptSec)
        assertEquals(5, cfg.holdSec)
    }

    @Test
    fun appSettingsAlwaysRunDefaultsToEnabled() {
        val settings = AppSettings()
        assertTrue(settings.backgroundServiceEnabled)
        assertTrue(settings.autoReconnectEnabled)
        assertTrue(settings.autoSyncEnabled)
    }

    @Test
    fun espStatusAndDeviceConfigDefaultsMatchFirmware() {
        val status = EspStatusInfo()
        assertFalse(status.wifiConnected)
        assertFalse(status.bleConnected)
        assertEquals("KlicLink-ESP32C3", status.deviceName)
        assertEquals("kliclink", status.hostname)
        assertEquals("72x40", status.oledMode)
        assertEquals(9, status.resetPin)

        val deviceCfg = EspDeviceConfig()
        assertEquals("KlicLink-ESP32C3", deviceCfg.deviceName)
        assertEquals("kliclink", deviceCfg.hostname)
        assertEquals("CET-1CEST,M3.5.0,M10.5.0/3", deviceCfg.tzPosix)
        assertEquals("72x40", deviceCfg.oledMode)
    }

    @Test
    fun phoneNumberSanitizerPreservesDialableCharacters() {
        assertEquals("+38640123456", PhoneDialer.sanitizePhoneNumber(" +386 40-123/456 "))
        assertEquals("*31#041111222", PhoneDialer.sanitizePhoneNumber("*31#041 111 222"))
    }

    @Test
    fun smsLoopProtectionDetectsEquivalentNumbers() {
        assertTrue(SmsForwarder.isSamePhoneNumber("041 123 456", "+38641123456"))
        assertTrue(SmsForwarder.isSamePhoneNumber("1234", "1234"))
        assertFalse(SmsForwarder.isSamePhoneNumber("+38641123456", "+38640999888"))
    }

    @Test
    fun smsShouldForwardRespectsToggleLoopAndFilter() {
        val disabledCfg = SmsForwardConfig(enabled = false, targetNumber = "+38641123456")
        assertFalse(SmsForwarder.shouldForward("+38640111222", "Zdravo", disabledCfg))

        val loopCfg = SmsForwardConfig(enabled = true, targetNumber = "+38641123456")
        assertFalse(SmsForwarder.shouldForward("041123456", "Test", loopCfg))

        val filteredCfg = SmsForwardConfig(
            enabled = true,
            targetNumber = "+38641123456",
            keywordFilter = "koda, račun"
        )
        assertTrue(SmsForwarder.shouldForward("+38640111222", "Varnostna KODA: 9912", filteredCfg))
        assertFalse(SmsForwarder.shouldForward("+38640111222", "Navadno sporočilo", filteredCfg))

        val openCfg = SmsForwardConfig(enabled = true, targetNumber = "+38641123456")
        assertTrue(SmsForwarder.shouldForward("+38640111222", "Navadno sporočilo", openCfg))
    }

    @Test
    fun smsForwardedTextIncludesSenderWhenEnabled() {
        val prev = KlicLinkContainer.currentLanguageCode
        try {
            KlicLinkContainer.currentLanguageCode = "en"
            assertEquals(
                "SMS from Ana (+38640111222):\nŽivjo",
                SmsForwarder.buildForwardedText("+38640111222", "Ana", "Živjo", includeSender = true)
            )
            KlicLinkContainer.currentLanguageCode = "sl"
            assertEquals(
                "SMS od Ana (+38640111222):\nŽivjo",
                SmsForwarder.buildForwardedText("+38640111222", "Ana", "Živjo", includeSender = true)
            )
            assertEquals(
                "SMS od +38640111222:\nŽivjo",
                SmsForwarder.buildForwardedText("+38640111222", null, "Živjo", includeSender = true)
            )
            assertEquals(
                "Živjo",
                SmsForwarder.buildForwardedText("+38640111222", "Ana", "Živjo", includeSender = false)
            )
        } finally {
            KlicLinkContainer.currentLanguageCode = prev
        }
    }

    @Test
    fun callDirectionLabelsAndWireValuesMatch() {
        assertEquals("incoming", CallDirection.INCOMING.wireValue)
        assertEquals("missed", CallDirection.MISSED.wireValue)
        assertEquals("outgoing", CallDirection.OUTGOING.wireValue)
        val rec = CallRecord(
            id = "1_2",
            number = "+38640111222",
            callerName = "Janez",
            direction = CallDirection.MISSED,
            timestampSec = 1733600000L,
            durationSec = 15
        )
        assertTrue(rec.number.startsWith("+386"))
        assertEquals(15, rec.durationSec)
    }

    @Test
    fun autoDoneDefaultsMatchTwoMinutesSpec() {
        val settings = AppSettings()
        assertTrue(settings.autoDoneEnabled)
        assertEquals(120, settings.autoDoneSec)

        val status = EspStatusInfo()
        assertTrue(status.autoDoneEnabled)
        assertEquals(120, status.autoDoneSec)
    }

    @Test
    fun multiLanguageCatalogProvidesAllLanguages() {
        val en = AppStringsCatalog.forCode("en")
        val sl = AppStringsCatalog.forCode("sl")
        val de = AppStringsCatalog.forCode("de")
        val hr = AppStringsCatalog.forCode("hr")
        assertEquals("Connection", en.navConnection)
        assertEquals("Povezava", sl.navConnection)
        assertEquals("Verbindung", de.navConnection)
        assertEquals("Veza", hr.navConnection)

        listOf(en, sl, de, hr).forEach { s ->
            assertTrue(s.callRinging.isNotBlank())
            assertTrue(s.sendUsbHtmlEmail.isNotBlank())
            s.hardwareSavedMsg.format("BLE")
            s.hardwareSaveFailedMsg.format("kliclink.local", "err")
            s.usbHtmlExportError.format("err")
            s.fileSavedToast.format("esp32.ino")
            s.fileCopiedToast.format("esp32.ino")
            s.firmwareLoadError.format("esp32.ino")
            s.notifServiceConnected.format("KlicLink", 512)
            s.notifServiceConnecting.format("KlicLink")
            s.notifServiceError.format("timeout")
            s.bleScanFinished.format(3)
            s.bleScanFailed.format(1)
            s.bleInvalidMac.format("AA:BB")
            s.bleDisconnectedStatus.format(8)
            s.bleMtuDiscovering.format(256)
            s.bleGattDiscoveryError.format(133)
            s.bleGattReady.format(512)
            s.bleWebDialLog.format("+38640111222")
            s.blePacketSentLog.format(64)
            s.syncSyncedCount.format(2)
            s.syncSingleCallSent.format("+38640111222")
            s.autoDoneSavedBoth.format("120s")
            s.autoDoneSavedEsp.format("kliclink.local")
            s.wifiNoneFound.format("BLE")
            s.wifiFoundCount.format(4, "BLE")
            s.wifiScanFailed.format("err")
            s.wifiSentReboot.format("MyWiFi")
            s.wifiSaveFailed.format("HTTP", "timeout")
            s.deviceSavedReboot.format("kliclink")
            s.deviceSavedHttp.format("kliclink.local")
            s.deviceSaveFailed.format("HTTP", "err")
            s.espConnectBleReboot.format("kliclink.local")
            s.statusRefreshed.format("BLE")
            s.resetTimersSavedReboot.format(3, 5, 9)
            s.resetTimersSavedHttp.format("kliclink.local")
            s.savedLocalNeedLink.format("kliclink.local")
            s.smsSavedHttp.format("kliclink.local")
            s.settingsReadSuccess.format("kliclink.local")
            s.settingsReadFailed.format("kliclink.local", "err")
            s.factoryResetFailed.format("err")
        }
    }

    @Test
    fun hardwareAndKeepAwakeDefaultsMatchSpec() {
        val settings = AppSettings()
        assertTrue(settings.keepAwakeEnabled)

        val dev = EspDeviceConfig()
        assertEquals(8, dev.ledPin)
        assertTrue(dev.ledActiveLow)
        assertEquals(15, dev.ledHeartbeatSec)
        assertTrue(dev.noSleep)

        val status = EspStatusInfo()
        assertEquals(8, status.ledPin)
        assertTrue(status.ledActiveLow)
        assertEquals(15, status.ledHeartbeatSec)
        assertTrue(status.noSleep)
        assertFalse(status.ringing)
    }

    @Test
    fun dataViewLayoutParsingIsRobust() {
        assertEquals(DataViewLayout.PORTRAIT, DataViewLayout.fromCode("portrait"))
        assertEquals(DataViewLayout.LANDSCAPE, DataViewLayout.fromCode("landscape"))
        assertEquals(DataViewLayout.AUTO, DataViewLayout.fromCode("auto"))
        assertEquals(DataViewLayout.PORTRAIT, DataViewLayout.fromCode("unknown"))
    }
}
