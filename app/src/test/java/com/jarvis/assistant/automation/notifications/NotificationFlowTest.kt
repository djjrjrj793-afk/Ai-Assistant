package com.jarvis.assistant.automation.notifications

import com.jarvis.assistant.automation.command.CommandParser
import com.jarvis.assistant.automation.command.JarvisCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NotificationFlowTest {

    @Before
    fun setUp() {
        NotificationMessageStore.clearPendingReply()
        val existing = NotificationMessageStore.getAllRecentMessages()
        existing.forEach { it.isRead = true }
    }

    @Test
    fun testMessageDeduplicationAndRetrieval() {
        val now = System.currentTimeMillis()
        val msg1 = IncomingChatMessage(
            packageName = "com.whatsapp",
            appName = "WhatsApp",
            sender = "Alice",
            text = "Are you available now?",
            sbnKey = "wa_key_1",
            timestamp = now
        )
        val added1 = NotificationMessageStore.addMessage(msg1)
        assertTrue(added1)

        // Rapid duplicate should be rejected
        val msgDuplicate = IncomingChatMessage(
            packageName = "com.whatsapp",
            appName = "WhatsApp",
            sender = "Alice",
            text = "Are you available now?",
            sbnKey = "wa_key_1_dup",
            timestamp = now + 500L
        )
        val addedDuplicate = NotificationMessageStore.addMessage(msgDuplicate)
        assertFalse(addedDuplicate)

        // Distinct message should be added
        val msg2 = IncomingChatMessage(
            packageName = "org.telegram.messenger",
            appName = "Telegram",
            sender = "Bob",
            text = "Project update deployed",
            sbnKey = "tg_key_1",
            timestamp = now + 1000L
        )
        val added2 = NotificationMessageStore.addMessage(msg2)
        assertTrue(added2)

        val unread = NotificationMessageStore.getUnreadMessages()
        assertTrue(unread.size >= 2)
        assertEquals("Bob", unread.first().sender)
    }

    @Test
    fun testPostponeAndReadLaterFlow() {
        val msg = IncomingChatMessage(
            packageName = "com.whatsapp",
            appName = "WhatsApp",
            sender = "Rahim",
            text = "Kemon achen?",
            sbnKey = "test_wa_1"
        )
        NotificationMessageStore.addMessage(msg)

        val postponeBn = NotificationMessageStore.postponeNotifications(isBengali = true)
        assertTrue(postponeBn.contains("সেভ করে রাখলাম"))
        assertTrue(postponeBn.contains("মেসেজ শোনাও"))

        // Verify message remains unread
        val unread = NotificationMessageStore.getUnreadMessages()
        assertTrue(unread.any { it.sender == "Rahim" && !it.isRead })

        // Now read aloud in Bengali
        val readOutputBn = NotificationMessageStore.readNotifications(unreadOnly = true, isBengali = true)
        assertTrue(readOutputBn.contains("WhatsApp"))
        assertTrue(readOutputBn.contains("Rahim"))
        assertTrue(readOutputBn.contains("Kemon achen?"))

        // Verified read flag is updated
        assertTrue(msg.isRead)
    }

    @Test
    fun testPendingReplyLifecycle() {
        val msg = IncomingChatMessage(
            packageName = "com.whatsapp",
            appName = "WhatsApp",
            sender = "Boss",
            text = "Send the report ASAP",
            sbnKey = "msg_boss_1"
        )
        NotificationMessageStore.addMessage(msg)

        // Stage reply without reply remote input
        val stageResult = NotificationMessageStore.stageReply("Boss", "I will send it in 10 minutes", isBengali = true)
        // Since mock message doesn't have RemoteInput, it alerts user gracefully
        assertTrue(stageResult.contains("সরাসরি ভয়েস রিপ্লাই সাপোর্ট করে না") || stageResult.contains("পাঠাতে চান"))
    }

    @Test
    fun testCommandParserNotificationScenarios() {
        // 1. Postpone
        val cmdPostponeBn1 = CommandParser.parse("পরে শুনাও").command
        assertTrue(cmdPostponeBn1 is JarvisCommand.PostponeNotification)

        val cmdPostponeBn2 = CommandParser.parse("এখন না").command
        assertTrue(cmdPostponeBn2 is JarvisCommand.PostponeNotification)

        val cmdPostponeEn = CommandParser.parse("read later").command
        assertTrue(cmdPostponeEn is JarvisCommand.PostponeNotification)

        // 2. Read
        val cmdReadBn1 = CommandParser.parse("মেসেজ শোনাও").command
        assertTrue(cmdReadBn1 is JarvisCommand.ReadNotifications)

        val cmdReadBn2 = CommandParser.parse("নতুন কি মেসেজ আছে").command
        assertTrue(cmdReadBn2 is JarvisCommand.ReadNotifications)

        val cmdReadEn = CommandParser.parse("read my messages").command
        assertTrue(cmdReadEn is JarvisCommand.ReadNotifications)

        // 3. Reply
        val cmdReplyBnTarget = CommandParser.parse("রহিম কে রিপ্লাই দাও আমি ভালো আছি").command
        assertTrue(cmdReplyBnTarget is JarvisCommand.ReplyToNotification)
        val r1 = cmdReplyBnTarget as JarvisCommand.ReplyToNotification
        assertEquals("রহিম", r1.target)
        assertEquals("আমি ভালো আছি", r1.replyText)

        val cmdReplyBnDirect = CommandParser.parse("রিপ্লাই দাও আমি এখনই আসছি").command
        assertTrue(cmdReplyBnDirect is JarvisCommand.ReplyToNotification)
        val r2 = cmdReplyBnDirect as JarvisCommand.ReplyToNotification
        assertNull(r2.target)
        assertEquals("আমি এখনই আসছি", r2.replyText)

        val cmdReplyEn = CommandParser.parse("reply to John: I'm on my way").command
        assertTrue(cmdReplyEn is JarvisCommand.ReplyToNotification)
        val r3 = cmdReplyEn as JarvisCommand.ReplyToNotification
        assertEquals("John", r3.target)
        assertEquals("I'm on my way", r3.replyText)

        // 4. Confirmations (Bengali & English)
        val confirmBn = CommandParser.parse("হ্যাঁ", isAwaitingConfirmation = true).command
        assertTrue(confirmBn is JarvisCommand.ConfirmAction && confirmBn.confirmed)

        val sendBn = CommandParser.parse("পাঠাও", isAwaitingConfirmation = true).command
        assertTrue(sendBn is JarvisCommand.ConfirmAction && sendBn.confirmed)

        val cancelBn = CommandParser.parse("না", isAwaitingConfirmation = true).command
        assertTrue(cancelBn is JarvisCommand.ConfirmAction && !cancelBn.confirmed)

        val cancelBn2 = CommandParser.parse("বাতিল", isAwaitingConfirmation = true).command
        assertTrue(cancelBn2 is JarvisCommand.ConfirmAction && !cancelBn2.confirmed)

        // 5. Battery, Call, Scroll & Navigation
        val cmdBatteryBn = CommandParser.parse("ব্যাটারি কত").command
        assertTrue(cmdBatteryBn is JarvisCommand.BatteryStatus)

        val cmdBatteryEn = CommandParser.parse("check battery status").command
        assertTrue(cmdBatteryEn is JarvisCommand.BatteryStatus)

        val cmdAnswerBn = CommandParser.parse("কল ধরো").command
        assertTrue(cmdAnswerBn is JarvisCommand.AnswerCall)

        val cmdDeclineBn = CommandParser.parse("কেটে দাও").command
        assertTrue(cmdDeclineBn is JarvisCommand.DeclineCall)

        val cmdScrollDownBn = CommandParser.parse("নিচে নামাও").command
        assertTrue(cmdScrollDownBn is JarvisCommand.ScrollScreen && cmdScrollDownBn.direction == "down")

        val cmdScrollUpBn = CommandParser.parse("উপরে তোলো").command
        assertTrue(cmdScrollUpBn is JarvisCommand.ScrollScreen && cmdScrollUpBn.direction == "up")

        val cmdBackBn = CommandParser.parse("ব্যাক করো").command
        assertTrue(cmdBackBn is JarvisCommand.GoBack)

        val cmdHomeBn = CommandParser.parse("হোমে যাও").command
        assertTrue(cmdHomeBn is JarvisCommand.GoHome)

        // 6. Media Controls (Bengali)
        val cmdPauseBn = CommandParser.parse("গান থামাও").command
        assertTrue(cmdPauseBn is JarvisCommand.PauseMedia)

        val cmdResumeBn = CommandParser.parse("গান চালাও").command
        assertTrue(cmdResumeBn is JarvisCommand.ResumeMedia)

        val cmdNextBn = CommandParser.parse("পরের গান").command
        assertTrue(cmdNextBn is JarvisCommand.NextMedia)

        val cmdPrevBn = CommandParser.parse("আগের গান").command
        assertTrue(cmdPrevBn is JarvisCommand.PreviousMedia)

        // 7. Daily Briefing
        val cmdBriefingBn = CommandParser.parse("আজকের ব্রিফিং").command
        assertTrue(cmdBriefingBn is JarvisCommand.DailyBriefing)

        val cmdBriefingEn = CommandParser.parse("daily briefing").command
        assertTrue(cmdBriefingEn is JarvisCommand.DailyBriefing)

        // 8. Reminders & Timers
        val cmdRemBn = CommandParser.parse("১০ মিনিট পর মনে করিয়ে দিও ওষুধ খাওয়া").command
        assertTrue(cmdRemBn is JarvisCommand.SetReminder && cmdRemBn.minutes == 10 && cmdRemBn.taskDescription == "ওষুধ খাওয়া")

        val cmdRemEn = CommandParser.parse("remind me in 5 minutes to call mom").command
        assertTrue(cmdRemEn is JarvisCommand.SetReminder && cmdRemEn.minutes == 5 && cmdRemEn.taskDescription == "call mom")

        val cmdListRemBn = CommandParser.parse("রিমাইন্ডার কি আছে").command
        assertTrue(cmdListRemBn is JarvisCommand.ListReminders)

        val cmdStopAlarmBn = CommandParser.parse("অ্যালার্ম বন্ধ করো").command
        assertTrue(cmdStopAlarmBn is JarvisCommand.StopAlarm)

        // 9. Anti-theft Security
        val cmdTheftOnBn = CommandParser.parse("সিকিউরিটি অন করো").command
        assertTrue(cmdTheftOnBn is JarvisCommand.SetAntiTheft && cmdTheftOnBn.enabled)

        val cmdTheftOffBn = CommandParser.parse("সিকিউরিটি অফ করো").command
        assertTrue(cmdTheftOffBn is JarvisCommand.SetAntiTheft && !cmdTheftOffBn.enabled)

        val cmdTheftStatus = CommandParser.parse("security status").command
        assertTrue(cmdTheftStatus is JarvisCommand.AntiTheftStatus)

        // 10. Phone Finder
        val cmdFindBn = CommandParser.parse("জারভিস কোথায় তুমি").command
        assertTrue(cmdFindBn is JarvisCommand.FindMyPhone)

        val cmdFindEn = CommandParser.parse("where are you").command
        assertTrue(cmdFindEn is JarvisCommand.FindMyPhone)

        val cmdStopFindBn = CommandParser.parse("পেয়েছি").command
        assertTrue(cmdStopFindBn is JarvisCommand.StopFindPhone)

        // 11. Decline Call with SMS
        val cmdDeclineSmsBn = CommandParser.parse("কেটে মেসেজ পাঠাও").command
        assertTrue(cmdDeclineSmsBn is JarvisCommand.DeclineCallWithSms)

        val cmdDeclineSmsEn = CommandParser.parse("decline and send sms").command
        assertTrue(cmdDeclineSmsEn is JarvisCommand.DeclineCallWithSms)

        // 12. Good Night Routine
        val cmdNightBn = CommandParser.parse("শুভ রাত্রি").command
        assertTrue(cmdNightBn is JarvisCommand.GoodNightRoutine)

        val cmdNightEn = CommandParser.parse("good night jarvis").command
        assertTrue(cmdNightEn is JarvisCommand.GoodNightRoutine)

        // 13. Motion Security
        val cmdMotionOnBn = CommandParser.parse("মোশন অন করো").command
        assertTrue(cmdMotionOnBn is JarvisCommand.SetMotionSecurity && cmdMotionOnBn.enabled)

        val cmdMotionOffBn = CommandParser.parse("মোশন অফ করো").command
        assertTrue(cmdMotionOffBn is JarvisCommand.SetMotionSecurity && !cmdMotionOffBn.enabled)

        // 14. Scheduled Message
        val cmdSchedBn = CommandParser.parse("১০ মিনিট পর রহিম কে মেসেজ পাঠাও কেমন আছো").command
        assertTrue(cmdSchedBn is JarvisCommand.ScheduledMessage && cmdSchedBn.minutes == 10 && cmdSchedBn.contact == "রহিম" && cmdSchedBn.message == "কেমন আছো")

        val cmdSchedEn = CommandParser.parse("send whatsapp message to Rahul in 5 minutes: hello").command
        assertTrue(cmdSchedEn is JarvisCommand.ScheduledMessage && cmdSchedEn.minutes == 5 && cmdSchedEn.contact.equals("Rahul", ignoreCase = true) && cmdSchedEn.message == "hello")

        // 15. Visual Lens
        val cmdLensBn = CommandParser.parse("ক্যামেরা দিয়ে দেখো").command
        assertTrue(cmdLensBn is JarvisCommand.OpenVisualLens)

        val cmdLensEn = CommandParser.parse("open visual lens").command
        assertTrue(cmdLensEn is JarvisCommand.OpenVisualLens)

        // 16. Voice Math Calculation
        val cmdMathBn = CommandParser.parse("হিসাব করো ৫০০ যোগ ২৫০").command
        assertTrue(cmdMathBn is JarvisCommand.CalculateMath)
        val mathRes1 = com.jarvis.assistant.automation.math.VoiceMathEngine.calculate("৫০০ যোগ ২৫০", isBengali = true)
        assertEquals("হিসাবের ফলাফল হলো ৭৫০।", mathRes1)

        val mathRes2 = com.jarvis.assistant.automation.math.VoiceMathEngine.calculate("৫০০ এর ২০ পার্সেন্ট", isBengali = true)
        assertEquals("হিসাবের ফলাফল হলো ১০০।", mathRes2)

        // 17. Driving Mode
        val cmdDrivingOnBn = CommandParser.parse("ড্রাইভিং মোড অন করো").command
        assertTrue(cmdDrivingOnBn is JarvisCommand.SetDrivingMode && cmdDrivingOnBn.enabled)

        val cmdDrivingOffBn = CommandParser.parse("ড্রাইভিং মোড অফ করো").command
        assertTrue(cmdDrivingOffBn is JarvisCommand.SetDrivingMode && !cmdDrivingOffBn.enabled)

        // 18. Open WhatsApp Chat
        val cmdOpenChatBn = CommandParser.parse("রহিমের চ্যাট খোলো").command
        assertTrue(cmdOpenChatBn is JarvisCommand.OpenWhatsAppChat && cmdOpenChatBn.contact == "রহিম")

        val cmdOpenChatEn = CommandParser.parse("open chat with Rahul").command
        assertTrue(cmdOpenChatEn is JarvisCommand.OpenWhatsAppChat && cmdOpenChatEn.contact.equals("Rahul", ignoreCase = true))

        // 19. WiFi Control
        val cmdWifiOnBn = CommandParser.parse("ওয়াইফাই অন করো").command
        assertTrue(cmdWifiOnBn is JarvisCommand.SetWifi && cmdWifiOnBn.enabled)

        val cmdWifiOffBn = CommandParser.parse("ওয়াইফাই বন্ধ করো").command
        assertTrue(cmdWifiOffBn is JarvisCommand.SetWifi && !cmdWifiOffBn.enabled)

        // 20. Bluetooth Control
        val cmdBtOnBn = CommandParser.parse("ব্লুটুথ অন করো").command
        assertTrue(cmdBtOnBn is JarvisCommand.SetBluetooth && cmdBtOnBn.enabled)

        val cmdBtOffBn = CommandParser.parse("ব্লুটুথ অফ করো").command
        assertTrue(cmdBtOffBn is JarvisCommand.SetBluetooth && !cmdBtOffBn.enabled)

        // 21. Bengali Flashlight
        val cmdFlashOnBn = CommandParser.parse("টর্চ জ্বালাও").command
        assertTrue(cmdFlashOnBn is JarvisCommand.Flash && cmdFlashOnBn.enabled)

        val cmdFlashOffBn = CommandParser.parse("টর্চ বন্ধ করো").command
        assertTrue(cmdFlashOffBn is JarvisCommand.Flash && !cmdFlashOffBn.enabled)

        // 22. Screenshot
        val cmdShotBn = CommandParser.parse("স্ক্রিনশট নাও").command
        assertTrue(cmdShotBn is JarvisCommand.TakeScreenshot)

        val cmdShotEn = CommandParser.parse("take screenshot").command
        assertTrue(cmdShotEn is JarvisCommand.TakeScreenshot)

        // 23. Screen Lock
        val cmdLockBn = CommandParser.parse("স্ক্রিন লক করো").command
        assertTrue(cmdLockBn is JarvisCommand.LockScreen)

        val cmdLockEn = CommandParser.parse("lock screen").command
        assertTrue(cmdLockEn is JarvisCommand.LockScreen)

        // 24. Quick Settings & Notification Shade
        val cmdQsBn = CommandParser.parse("কুইক সেটিংস খোলো").command
        assertTrue(cmdQsBn is JarvisCommand.OpenQuickSettings)

        val cmdQsEn = CommandParser.parse("open quick settings").command
        assertTrue(cmdQsEn is JarvisCommand.OpenQuickSettings)

        val cmdShadeBn = CommandParser.parse("নোটিফিকেশন প্যানেল খোলো").command
        assertTrue(cmdShadeBn is JarvisCommand.OpenNotificationsShade)

        // 25. Voice Quick Notes
        val cmdNoteSaveBn = CommandParser.parse("নোট লেখো বাজারে যেতে হবে").command
        assertTrue(cmdNoteSaveBn is JarvisCommand.SaveNote && cmdNoteSaveBn.content == "বাজারে যেতে হবে")

        val cmdNoteSaveEn = CommandParser.parse("take a note buy milk").command
        assertTrue(cmdNoteSaveEn is JarvisCommand.SaveNote && cmdNoteSaveEn.content == "buy milk")

        val cmdNoteReadBn = CommandParser.parse("আমার নোটগুলো দেখাও").command
        assertTrue(cmdNoteReadBn is JarvisCommand.ReadNotes)

        val cmdNoteClearBn = CommandParser.parse("সব নোট মুছে ফেলো").command
        assertTrue(cmdNoteClearBn is JarvisCommand.ClearNotes)

        // 26. Sound Profiles
        val cmdSilentBn = CommandParser.parse("সাইলেন্ট মোড অন করো").command
        assertTrue(cmdSilentBn is JarvisCommand.SetRingerMode && cmdSilentBn.mode == "silent")

        val cmdVibrateBn = CommandParser.parse("ভাইব্রেশন মোড অন করো").command
        assertTrue(cmdVibrateBn is JarvisCommand.SetRingerMode && cmdVibrateBn.mode == "vibrate")

        val cmdNormalBn = CommandParser.parse("নরমাল সাউন্ড মোড").command
        assertTrue(cmdNormalBn is JarvisCommand.SetRingerMode && cmdNormalBn.mode == "normal")

        // 27. Emergency SOS
        val cmdSosBn1 = CommandParser.parse("বাঁচাও").command
        assertTrue(cmdSosBn1 is JarvisCommand.TriggerEmergencySos)

        val cmdSosBn2 = CommandParser.parse("ইমার্জেন্সি").command
        assertTrue(cmdSosBn2 is JarvisCommand.TriggerEmergencySos)

        val cmdSosEn = CommandParser.parse("emergency sos").command
        assertTrue(cmdSosEn is JarvisCommand.TriggerEmergencySos)

        val cmdStopSosBn = CommandParser.parse("ইমার্জেন্সি বন্ধ করো").command
        assertTrue(cmdStopSosBn is JarvisCommand.StopEmergencySos)

        // 28. Hotspot & Mobile Data
        val cmdHotspotBn = CommandParser.parse("হটস্পট অন করো").command
        assertTrue(cmdHotspotBn is JarvisCommand.OpenHotspotSettings)

        val cmdHotspotEn = CommandParser.parse("open hotspot").command
        assertTrue(cmdHotspotEn is JarvisCommand.OpenHotspotSettings)

        val cmdDataBn = CommandParser.parse("মোবাইল ডাটা সেটিংস").command
        assertTrue(cmdDataBn is JarvisCommand.OpenDataSettings)

        val cmdDataEn = CommandParser.parse("data settings").command
        assertTrue(cmdDataEn is JarvisCommand.OpenDataSettings)

        // 29. Device Health (Storage & RAM)
        val cmdHealthBn = CommandParser.parse("স্টোরেজ কত খালি আছে").command
        assertTrue(cmdHealthBn is JarvisCommand.DeviceHealthStatus)

        val cmdHealthEn = CommandParser.parse("check storage").command
        assertTrue(cmdHealthEn is JarvisCommand.DeviceHealthStatus)

        // 30. Islamic Prayer Times
        val cmdPrayerBn = CommandParser.parse("নামাজের সময়").command
        assertTrue(cmdPrayerBn is JarvisCommand.CheckPrayerTimes)

        val cmdPrayerEn = CommandParser.parse("prayer times").command
        assertTrue(cmdPrayerEn is JarvisCommand.CheckPrayerTimes)

        val prayerSchedule = com.jarvis.assistant.automation.prayer.PrayerTimesManager.calculatePrayerTimes()
        assertTrue(prayerSchedule.fajrMin > 0 && prayerSchedule.maghribMin > prayerSchedule.dhuhrMin)
        val prayerReport = com.jarvis.assistant.automation.prayer.PrayerTimesManager.getPrayerReport(isBengali = true)
        assertTrue(prayerReport.contains("ওয়াক্ত"))

        // 31. Stopwatch Control
        val cmdSwStartBn = CommandParser.parse("স্টপওয়াচ চালু করো").command
        assertTrue(cmdSwStartBn is JarvisCommand.StopwatchAction && cmdSwStartBn.action == "start")

        val cmdSwStopEn = CommandParser.parse("stop stopwatch").command
        assertTrue(cmdSwStopEn is JarvisCommand.StopwatchAction && cmdSwStopEn.action == "stop")

        val cmdSwResetBn = CommandParser.parse("স্টপওয়াচ রিসেট করো").command
        assertTrue(cmdSwResetBn is JarvisCommand.StopwatchAction && cmdSwResetBn.action == "reset")

        com.jarvis.assistant.automation.stopwatch.JarvisStopwatchManager.start(true)
        com.jarvis.assistant.automation.stopwatch.JarvisStopwatchManager.stop(true)
        com.jarvis.assistant.automation.stopwatch.JarvisStopwatchManager.reset(true)

        // 32. Network Speed & Connectivity
        val cmdNetBn = CommandParser.parse("ইন্টারনেট স্পিড কত").command
        assertTrue(cmdNetBn is JarvisCommand.CheckNetworkSpeed)

        val cmdNetEn = CommandParser.parse("test connection").command
        assertTrue(cmdNetEn is JarvisCommand.CheckNetworkSpeed)

        // 33. Unit & Currency Converter
        val cmdUnitBn = CommandParser.parse("৫ কিলোমিটার কত মিটার").command
        assertTrue(cmdUnitBn is JarvisCommand.ConvertUnit)

        val convRes1 = com.jarvis.assistant.automation.math.UnitConverterEngine.convert("৫ কিলোমিটার কত মিটার", isBengali = true)
        assertTrue(convRes1.contains("৫০০০") && convRes1.contains("মিটার"))

        val convRes2 = com.jarvis.assistant.automation.math.UnitConverterEngine.convert("১ ডলার কত টাকা", isBengali = true)
        assertTrue(convRes2.contains("১২২"))

        // 34. System Clock Alarm
        val cmdAlarmBn = CommandParser.parse("কাল সকাল ৬টায় অ্যালার্ম দাও").command
        assertTrue(cmdAlarmBn is JarvisCommand.SetClockAlarm)

        val cmdAlarmEn = CommandParser.parse("set alarm for 7 am").command
        assertTrue(cmdAlarmEn is JarvisCommand.SetClockAlarm)

        // 35. Call History & Missed Calls
        val cmdMissedBn = CommandParser.parse("কোনো মিসড কল আছে").command
        assertTrue(cmdMissedBn is JarvisCommand.CheckCallHistory && cmdMissedBn.missedOnly)

        val cmdHistoryEn = CommandParser.parse("call history").command
        assertTrue(cmdHistoryEn is JarvisCommand.CheckCallHistory && !cmdHistoryEn.missedOnly)

        // 36. Live Weather & Forecast
        val cmdWeatherBn = CommandParser.parse("আজকের আবহাওয়া কেমন").command
        assertTrue(cmdWeatherBn is JarvisCommand.CheckLiveWeather)

        val cmdWeatherEn = CommandParser.parse("weather forecast").command
        assertTrue(cmdWeatherEn is JarvisCommand.CheckLiveWeather)

        // 37. Location & GPS
        val cmdLocBn = CommandParser.parse("আমি এখন কোথায় আছি").command
        assertTrue(cmdLocBn is JarvisCommand.CheckCurrentLocation)

        val cmdLocEn = CommandParser.parse("current location").command
        assertTrue(cmdLocEn is JarvisCommand.CheckCurrentLocation)

        // 38. App Management: Uninstall & App Info
        val cmdUninstallBn = CommandParser.parse("ফেসবুক আনইন্সটল করো").command
        assertTrue(cmdUninstallBn is JarvisCommand.ManageApp && cmdUninstallBn.appName == "ফেসবুক" && cmdUninstallBn.action == "uninstall")

        val cmdUninstallEn = CommandParser.parse("uninstall youtube").command
        assertTrue(cmdUninstallEn is JarvisCommand.ManageApp && cmdUninstallEn.appName == "youtube" && cmdUninstallEn.action == "uninstall")

        val cmdAppInfoBn = CommandParser.parse("হোয়াটসঅ্যাপ এর অ্যাপ ইনফো খোলো").command
        assertTrue(cmdAppInfoBn is JarvisCommand.ManageApp && cmdAppInfoBn.appName == "হোয়াটসঅ্যাপ" && cmdAppInfoBn.action == "info")

        // 39. Flip To Silence
        val cmdFlipOnBn = CommandParser.parse("ফ্লিপ সাইলেন্ট অন করো").command
        assertTrue(cmdFlipOnBn is JarvisCommand.SetFlipToSilence && cmdFlipOnBn.enabled)

        val cmdFlipOffEn = CommandParser.parse("turn off flip to silence").command
        assertTrue(cmdFlipOffEn is JarvisCommand.SetFlipToSilence && !cmdFlipOffEn.enabled)

        // 40. Voice Contact Calling
        val cmdCallBn = CommandParser.parse("রহিমকে কল করো").command
        assertTrue(cmdCallBn is JarvisCommand.VoiceCallContact && cmdCallBn.contact.contains("রহিম"))

        val cmdCallEn = CommandParser.parse("call Rahul").command
        assertTrue(cmdCallEn is JarvisCommand.VoiceCallContact && cmdCallEn.contact.equals("Rahul", ignoreCase = true))

        // 41. Lookup Contact Number
        val cmdNumBn = CommandParser.parse("রহিমের নাম্বার কত").command
        assertTrue(cmdNumBn is JarvisCommand.LookupContactNumber && cmdNumBn.contact.contains("রহিম"))

        val cmdNumEn = CommandParser.parse("number of Mom").command
        assertTrue(cmdNumEn is JarvisCommand.LookupContactNumber && cmdNumEn.contact.equals("Mom", ignoreCase = true))

        // 42. Voice Clipboard Reader
        val cmdClipBn = CommandParser.parse("ক্লিপবোর্ডে কি কপি করা আছে").command
        assertTrue(cmdClipBn is JarvisCommand.ReadClipboard)

        val cmdClipEn = CommandParser.parse("read clipboard").command
        assertTrue(cmdClipEn is JarvisCommand.ReadClipboard)

        // 43. Focus & Study Mode
        val cmdFocusOnBn = CommandParser.parse("ফোকাস মোড অন করো").command
        assertTrue(cmdFocusOnBn is JarvisCommand.SetFocusMode && cmdFocusOnBn.enabled && cmdFocusOnBn.minutes == 25)

        val cmdFocusTimedBn = CommandParser.parse("৩০ মিনিটের জন্য ফোকাস মোড অন করো").command
        assertTrue(cmdFocusTimedBn is JarvisCommand.SetFocusMode && cmdFocusTimedBn.enabled && cmdFocusTimedBn.minutes == 30)

        val cmdFocusTimedEn = CommandParser.parse("start focus mode for 45 mins").command
        assertTrue(cmdFocusTimedEn is JarvisCommand.SetFocusMode && cmdFocusTimedEn.enabled && cmdFocusTimedEn.minutes == 45)

        val cmdFocusOffBn = CommandParser.parse("ফোকাস মোড অফ করো").command
        assertTrue(cmdFocusOffBn is JarvisCommand.SetFocusMode && !cmdFocusOffBn.enabled)

        val cmdFocusStatusBn = CommandParser.parse("ফোকাস মোড কত সময় বাকি").command
        assertTrue(cmdFocusStatusBn is JarvisCommand.FocusModeStatus)

        // 44. Auto-Rotate
        val cmdRotateOnBn = CommandParser.parse("অটো রোটেশন চালু করো").command
        assertTrue(cmdRotateOnBn is JarvisCommand.SetAutoRotate && cmdRotateOnBn.enabled)

        val cmdRotateOffEn = CommandParser.parse("turn off auto rotate").command
        assertTrue(cmdRotateOffEn is JarvisCommand.SetAutoRotate && !cmdRotateOffEn.enabled)

        // 45. Screen Timeout
        val cmdTimeoutBn = CommandParser.parse("স্ক্রিন টাইমআউট ৩০ সেকেন্ড করো").command
        assertTrue(cmdTimeoutBn is JarvisCommand.SetScreenTimeout && cmdTimeoutBn.seconds == 30)

        val cmdTimeoutEn = CommandParser.parse("set screen timeout to 2 mins").command
        assertTrue(cmdTimeoutEn is JarvisCommand.SetScreenTimeout && cmdTimeoutEn.seconds == 120)

        // 46. Battery Saver
        val cmdBatterySaverBn = CommandParser.parse("ব্যাটারি সেভার মোড অন করো").command
        assertTrue(cmdBatterySaverBn is JarvisCommand.OpenBatterySaver)

        val cmdBatterySaverEn = CommandParser.parse("battery saver").command
        assertTrue(cmdBatterySaverEn is JarvisCommand.OpenBatterySaver)

        // 47. Airplane Mode
        val cmdAirplaneBn = CommandParser.parse("ফ্লাইট মোড সেটিংস").command
        assertTrue(cmdAirplaneBn is JarvisCommand.OpenAirplaneMode)

        val cmdAirplaneEn = CommandParser.parse("airplane mode").command
        assertTrue(cmdAirplaneEn is JarvisCommand.OpenAirplaneMode)

        // 48. Live Notification Speaker
        val cmdLiveNotifOnBn = CommandParser.parse("মেসেজ ঘোষণা চালু করো").command
        assertTrue(cmdLiveNotifOnBn is JarvisCommand.SetLiveNotificationSpeaker && cmdLiveNotifOnBn.enabled)

        val cmdLiveNotifOffEn = CommandParser.parse("turn off live notifications").command
        assertTrue(cmdLiveNotifOffEn is JarvisCommand.SetLiveNotificationSpeaker && !cmdLiveNotifOffEn.enabled)

        val speakerResOn = com.jarvis.assistant.automation.notifications.LiveNotificationSpeaker.toggleLiveSpeaker(true, isBengali = true)
        assertTrue(speakerResOn.contains("চালু করা হয়েছে"))
        val speakerResOff = com.jarvis.assistant.automation.notifications.LiveNotificationSpeaker.toggleLiveSpeaker(false, isBengali = true)
        assertTrue(speakerResOff.contains("বন্ধ করা হয়েছে"))

        // 49. Clap to Find Phone
        val cmdClapOnBn = CommandParser.parse("ক্ল্যাপ টু ফাইন্ড চালু করো").command
        assertTrue(cmdClapOnBn is JarvisCommand.SetClapToFind && cmdClapOnBn.enabled)

        val cmdClapOffEn = CommandParser.parse("turn off clap to find").command
        assertTrue(cmdClapOffEn is JarvisCommand.SetClapToFind && !cmdClapOffEn.enabled)

        // 50. Countdown Timer
        val cmdTimerBn = CommandParser.parse("১০ মিনিটের টাইমার দাও").command
        assertTrue(cmdTimerBn is JarvisCommand.StartCountdownTimer)

        val cmdTimerEn = CommandParser.parse("set timer for 30 secs").command
        assertTrue(cmdTimerEn is JarvisCommand.StartCountdownTimer)

        // 51. Voice Translation
        val cmdTransBn = CommandParser.parse("আমি কেমন আছি ইংরেজিতে অনুবাদ করো").command
        assertTrue(cmdTransBn is JarvisCommand.TranslateVoice)

        val cmdTransEn = CommandParser.parse("translate to english hello how are you").command
        assertTrue(cmdTransEn is JarvisCommand.TranslateVoice)

        // 52. Girlfriend Mode (GF Mode) message announcements
        val cmdGfOnBn = CommandParser.parse("gf মোড চালু করো").command
        assertTrue(cmdGfOnBn is JarvisCommand.SetGirlfriendMode && cmdGfOnBn.enabled)

        val cmdGfOffEn = CommandParser.parse("turn off girlfriend mode").command
        assertTrue(cmdGfOffEn is JarvisCommand.SetGirlfriendMode && !cmdGfOffEn.enabled)

        // 53. Touch Guard & God Mode
        val cmdTgOn = CommandParser.parse("টাচ গার্ড চালু করো").command
        assertTrue(cmdTgOn is JarvisCommand.SetTouchGuard && cmdTgOn.enabled && !cmdTgOn.isGodMode)

        val cmdGmOn = CommandParser.parse("গড মোড চালু করো").command
        assertTrue(cmdGmOn is JarvisCommand.SetTouchGuard && cmdGmOn.enabled && cmdGmOn.isGodMode)

        val cmdTgOff = CommandParser.parse("touch guard off").command
        assertTrue(cmdTgOff is JarvisCommand.SetTouchGuard && !cmdTgOff.enabled)

        // 54. Termux Command Runner
        val cmdTermux = CommandParser.parse("টার্মাক্সে python test.py চালাও").command
        assertTrue(cmdTermux is JarvisCommand.RunTermuxCommand && cmdTermux.command.contains("python"))

        val cmdTermuxStat = CommandParser.parse("termux status").command
        assertTrue(cmdTermuxStat is JarvisCommand.TermuxStatus)

        // 55. Live Wallpaper
        val cmdWall = CommandParser.parse("ওয়ালপেপার সেট করো").command
        assertTrue(cmdWall is JarvisCommand.SetLiveWallpaper)

        // 56. App Macros
        val cmdGptMacro = CommandParser.parse("ChatGPT-তে রোবটের ছবি বানাও").command
        assertTrue(cmdGptMacro is JarvisCommand.RunAppMacro && cmdGptMacro.macroType == "chatgpt_image")

        val cmdRecents = CommandParser.parse("ক্লিয়ার রিসেন্ট অ্যাপস").command
        assertTrue(cmdRecents is JarvisCommand.RunAppMacro && cmdRecents.macroType == "clear_recents")

        try {
            // LiveNotificationSpeaker format and toggle
            val announceBn = com.jarvis.assistant.automation.notifications.LiveNotificationSpeaker.formatAnnouncement(
                appName = "WhatsApp",
                sender = "Rahim",
                text = "Kemon achen?",
                isBengali = true
            )
            assertTrue(announceBn.contains("Rahim") && announceBn.contains("WhatsApp") && !announceBn.contains("জান"))

            val toggleBn = com.jarvis.assistant.automation.notifications.LiveNotificationSpeaker.toggleLiveSpeaker(true, isBengali = true)
            assertTrue(toggleBn.contains("চালু করা হয়েছে") && !toggleBn.contains("জান"))

            // NotificationMessageStore postponement
            val postponeBn = com.jarvis.assistant.automation.notifications.NotificationMessageStore.postponeNotifications(isBengali = true)
            assertTrue(postponeBn.contains("সেভ করে রাখলাম") && !postponeBn.contains("জান"))
        } finally {
            com.jarvis.assistant.automation.notifications.NotificationMessageStore.testGirlfriendModeOverride = null
            com.jarvis.assistant.automation.notifications.LiveNotificationSpeaker.resetDuplicateFilter()
        }
    }

    @Test
    fun testClearAndRemoveMessages() {
        NotificationMessageStore.clearAllMessages()
        assertEquals(0, NotificationMessageStore.getAllRecentMessages().size)

        val msg = IncomingChatMessage(
            packageName = "com.facebook.orca",
            appName = "Messenger",
            sender = "David",
            text = "Are you coming today?",
            sbnKey = "msg_fb_1"
        )
        NotificationMessageStore.addMessage(msg)
        assertEquals(1, NotificationMessageStore.getAllRecentMessages().size)
        assertEquals(1, NotificationMessageStore.messagesFlow.value.size)

        NotificationMessageStore.removeMessage(msg.id)
        assertEquals(0, NotificationMessageStore.getAllRecentMessages().size)
        assertEquals(0, NotificationMessageStore.messagesFlow.value.size)
    }

    @Test
    fun testImoAndTelegramMessageHandling() {
        NotificationMessageStore.clearAllMessages()

        val imoMsg = IncomingChatMessage(
            packageName = "com.imo.android.imoim",
            appName = "IMO",
            sender = "Brother",
            text = "Call me when you are free",
            sbnKey = "msg_imo_1"
        )
        val telegramMsg = IncomingChatMessage(
            packageName = "org.telegram.messenger",
            appName = "Telegram",
            sender = "Tech Group",
            text = "Meeting at 5 PM",
            sbnKey = "msg_tg_1"
        )

        NotificationMessageStore.addMessage(imoMsg)
        NotificationMessageStore.addMessage(telegramMsg)

        assertEquals(2, NotificationMessageStore.getAllRecentMessages().size)

        val readImoOnly = NotificationMessageStore.readNotifications(unreadOnly = false, appFilter = "IMO", isBengali = true)
        assertTrue(readImoOnly.contains("IMO") && readImoOnly.contains("Brother"))
        assertFalse(readImoOnly.contains("Tech Group"))

        val readTgOnly = NotificationMessageStore.readNotifications(unreadOnly = false, appFilter = "Telegram", isBengali = true)
        assertTrue(readTgOnly.contains("Telegram") && readTgOnly.contains("Tech Group"))
    }
}
