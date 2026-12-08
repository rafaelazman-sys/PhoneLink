package com.example

import com.example.model.BleProtocol
import com.example.model.CallDirection
import com.example.model.CallRecord
import com.example.model.EspResetConfig
import com.example.service.PhoneDialer
import org.junit.Assert.assertEquals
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
    fun phoneNumberSanitizerPreservesDialableCharacters() {
        assertEquals("+38640123456", PhoneDialer.sanitizePhoneNumber(" +386 40-123/456 "))
        assertEquals("*31#041111222", PhoneDialer.sanitizePhoneNumber("*31#041 111 222"))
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
}
