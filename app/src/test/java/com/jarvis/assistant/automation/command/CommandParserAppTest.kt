package com.jarvis.assistant.automation.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserAppTest {

    @Test
    fun testOpenAppInEnglish() {
        val result = CommandParser.parse("open YouTube")
        assertNotNull(result.command)
        assertTrue(result.command is JarvisCommand.OpenApp)
        assertEquals("youtube", (result.command as JarvisCommand.OpenApp).packageName.lowercase())
    }

    @Test
    fun testOpenAppInBengaliPrefixAndSuffix() {
        // Bengali suffix
        val r1 = CommandParser.parse("ফেসবুক ওপেন করো")
        assertNotNull(r1.command)
        assertTrue(r1.command is JarvisCommand.OpenApp)
        assertEquals("ফেসবুক", (r1.command as JarvisCommand.OpenApp).packageName)

        val r2 = CommandParser.parse("ইউটিউব খোলো")
        assertNotNull(r2.command)
        assertTrue(r2.command is JarvisCommand.OpenApp)
        assertEquals("ইউটিউব", (r2.command as JarvisCommand.OpenApp).packageName)

        // Bengali prefix
        val r3 = CommandParser.parse("ওপেন করো হোয়াটসঅ্যাপ")
        assertNotNull(r3.command)
        assertTrue(r3.command is JarvisCommand.OpenApp)
        assertEquals("হোয়াটসঅ্যাপ", (r3.command as JarvisCommand.OpenApp).packageName)

        // Bengali with noise "অ্যাপটি"
        val r4 = CommandParser.parse("টেলিগ্রাম অ্যাপটি চালু করো")
        assertNotNull(r4.command)
        assertTrue(r4.command is JarvisCommand.OpenApp)
        assertEquals("টেলিগ্রাম", (r4.command as JarvisCommand.OpenApp).packageName)
    }

    @Test
    fun testUninstallAppInBengaliVariations() {
        // Standard "আনইন্সটল করো"
        val r1 = CommandParser.parse("ফেসবুক আনইন্সটল করো")
        assertNotNull(r1.command)
        assertTrue(r1.command is JarvisCommand.ManageApp)
        val cmd1 = r1.command as JarvisCommand.ManageApp
        assertEquals("ফেসবুক", cmd1.appName)
        assertEquals("uninstall", cmd1.action)

        // Spaced "আন ইস্টল করো"
        val r2 = CommandParser.parse("ফেসবুক আন ইস্টল করো")
        assertNotNull(r2.command)
        assertTrue(r2.command is JarvisCommand.ManageApp)
        val cmd2 = r2.command as JarvisCommand.ManageApp
        assertEquals("ফেসবুক", cmd2.appName)
        assertEquals("uninstall", cmd2.action)

        // Prefix "আনইন্সটল করো ফেসবুক"
        val r3 = CommandParser.parse("আনইন্সটল করো ফেসবুক")
        assertNotNull(r3.command)
        assertTrue(r3.command is JarvisCommand.ManageApp)
        val cmd3 = r3.command as JarvisCommand.ManageApp
        assertEquals("ফেসবুক", cmd3.appName)
        assertEquals("uninstall", cmd3.action)

        // "ডিলিট করো"
        val r4 = CommandParser.parse("ফেসবুক অ্যাপটি ডিলিট করো")
        assertNotNull(r4.command)
        assertTrue(r4.command is JarvisCommand.ManageApp)
        val cmd4 = r4.command as JarvisCommand.ManageApp
        assertEquals("ফেসবুক", cmd4.appName)
        assertEquals("uninstall", cmd4.action)
    }

    @Test
    fun testUninstallAppInEnglish() {
        val result = CommandParser.parse("uninstall Facebook")
        assertNotNull(result.command)
        assertTrue(result.command is JarvisCommand.ManageApp)
        val cmd = result.command as JarvisCommand.ManageApp
        assertEquals("facebook", cmd.appName.lowercase())
        assertEquals("uninstall", cmd.action)
    }

    @Test
    fun testIoTCommandsInEnglishAndBengali() {
        val r1 = CommandParser.parse("পিসি অন")
        assertNotNull(r1.command)
        assertTrue(r1.command is JarvisCommand.IoTControl)
        assertEquals("pc_on", (r1.command as JarvisCommand.IoTControl).action)

        val r2 = CommandParser.parse("pc on")
        assertNotNull(r2.command)
        assertTrue(r2.command is JarvisCommand.IoTControl)
        assertEquals("pc_on", (r2.command as JarvisCommand.IoTControl).action)

        val r3 = CommandParser.parse("লাইট অফ")
        assertNotNull(r3.command)
        assertTrue(r3.command is JarvisCommand.IoTControl)
        assertEquals("light_off", (r3.command as JarvisCommand.IoTControl).action)

        val r4 = CommandParser.parse("light on")
        assertNotNull(r4.command)
        assertTrue(r4.command is JarvisCommand.IoTControl)
        assertEquals("light_on", (r4.command as JarvisCommand.IoTControl).action)
    }

    @Test
    fun testReadScreenInEnglishAndBengali() {
        val r1 = CommandParser.parse("read screen")
        assertNotNull(r1.command)
        assertTrue(r1.command is JarvisCommand.ReadScreenContent)

        val r2 = CommandParser.parse("স্ক্রিন পড়ো")
        assertNotNull(r2.command)
        assertTrue(r2.command is JarvisCommand.ReadScreenContent)

        val r3 = CommandParser.parse("স্ক্রিনের লেখা পড়ো")
        assertNotNull(r3.command)
        assertTrue(r3.command is JarvisCommand.ReadScreenContent)
    }

    @Test
    fun testImageGenerationMacro() {
        val r1 = CommandParser.parse("একটি সুন্দর বিড়ালের ছবি বানাও")
        assertNotNull(r1.command)
        assertTrue(r1.command is JarvisCommand.RunAppMacro)
        val macro = r1.command as JarvisCommand.RunAppMacro
        assertEquals("gemini_image", macro.macroType)
    }
}
