package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.model.CallDirection
import com.example.model.CallRecord
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("KlicLink", appName)
    }

    @Test
    fun `esp32 firmware asset exists`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val firmware = context.assets.open("esp32_c3_kliclink.ino").bufferedReader().use { it.readText() }
        assertTrue(firmware.contains("4fafc201-1fb5-459e-8fcc-c5c9c331914b"))
        assertTrue(firmware.contains("SPIFFS"))
        assertTrue(firmware.contains("cfgNoSleep"))
        assertTrue(firmware.contains("updateStatusLed"))
    }

    @Test
    fun `usb web serial html asset exists`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val html = context.assets.open("kliclink_usb.html").bufferedReader().use { it.readText() }
        assertTrue(html.contains("navigator.serial"))
        assertTrue(html.contains("0x303A"))
        assertTrue(html.contains("KlicLink USB Console"))
    }

    @Test
    fun `call record serializes to valid BLE JSON`() {
        val record = CallRecord(
            id = "1733600000_42",
            number = "+38641123456",
            callerName = "Ana Kovačič",
            direction = CallDirection.MISSED,
            timestampSec = 1733600000L,
            durationSec = 0
        )
        val parsed = JSONObject(record.toBleJson())
        assertEquals("1733600000_42", parsed.getString("id"))
        assertEquals("+38641123456", parsed.getString("num"))
        assertEquals("Ana Kovačič", parsed.getString("name"))
        assertEquals("missed", parsed.getString("type"))
        assertEquals(1733600000L, parsed.getLong("ts"))
        assertEquals(0, parsed.getInt("dur"))
    }
}
