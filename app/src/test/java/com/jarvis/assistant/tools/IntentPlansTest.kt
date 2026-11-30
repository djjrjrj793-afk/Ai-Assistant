package com.jarvis.assistant.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentPlansTest {
    @Test fun `phone numbers are normalized and ussd or junk is rejected`() {
        assertEquals("+15551234567", PhoneNumbers.normalize(" +1 (555) 123-4567 "))
        assertEquals("112", PhoneNumbers.normalize("112"))
        for (bad in listOf("*#06#", "*21*123#", "12", "+", "call me", "123;456", "1234567890123456", "tel:123", ""))
            assertNull(bad, PhoneNumbers.normalize(bad))
    }

    @Test fun `settings screens are an allowlist of real settings actions`() {
        assertTrue(SettingsScreens.actions.values.all { it.startsWith("android.settings.") })
        assertEquals("android.settings.WIFI_SETTINGS", SettingsScreens.actions["wifi"])
        assertNull(SettingsScreens.actions["factory_reset"])
    }

    @Test fun `maps uri encodes the query and rejects control characters`() {
        assertEquals("geo:0,0?q=coffee%20near%20me%20%26%20wifi", MapsPlan.geoUri("coffee near me & wifi"))
        assertNull(MapsPlan.geoUri("   "))
        assertNull(MapsPlan.geoUri("a\u0000b"))
        assertNull(MapsPlan.geoUri("x".repeat(MapsPlan.MAX_QUERY + 1)))
    }

    @Test fun `sms plan validates number and message`() {
        assertEquals("smsto:+15551234567", SmsPlan.smsUri("+1 555 123 4567"))
        assertNull(SmsPlan.smsUri("*#06#"))
        assertTrue(SmsPlan.validMessage("hello"))
        assertFalse(SmsPlan.validMessage("  "))
        assertFalse(SmsPlan.validMessage("x".repeat(SmsPlan.MAX_MESSAGE + 1)))
    }

    @Test fun `whatsapp click-to-chat link uses the official format`() {
        assertEquals("https://wa.me/15551234567?text=Hi%20there%21", WhatsAppPlan.chatLink("+1 (555) 123-4567", "Hi there!"))
        assertNull(WhatsAppPlan.chatLink("abc", "hi"))
        assertNull(WhatsAppPlan.chatLink("15551234567", " "))
        assertNull(WhatsAppPlan.chatLink("123", "hi"))
        assertNotNull(WhatsAppPlan.chatLink("15551234567", "ok"))
    }
}
