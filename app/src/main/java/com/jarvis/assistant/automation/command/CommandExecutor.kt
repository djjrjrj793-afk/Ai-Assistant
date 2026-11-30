package com.jarvis.assistant.automation.command

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.automation.alarm.SystemAlarmManager
import com.jarvis.assistant.automation.alarm.VoiceCountdownTimer
import com.jarvis.assistant.automation.app.AppManagementHelper
import com.jarvis.assistant.automation.call.CallLogManager
import com.jarvis.assistant.automation.clipboard.ClipboardReaderManager
import com.jarvis.assistant.automation.contacts.VoiceContactManager
import com.jarvis.assistant.automation.device.DeviceHealthManager
import com.jarvis.assistant.automation.emergency.EmergencySosManager
import com.jarvis.assistant.automation.focus.FocusModeManager
import com.jarvis.assistant.automation.hardware.DisplayHardwareController
import com.jarvis.assistant.automation.location.LocationTrackerManager
import com.jarvis.assistant.automation.math.UnitConverterEngine
import com.jarvis.assistant.automation.network.NetworkInspectorManager
import com.jarvis.assistant.automation.notes.JarvisNoteManager
import com.jarvis.assistant.automation.notifications.LiveNotificationSpeaker
import com.jarvis.assistant.automation.notifications.NotificationMessageStore
import com.jarvis.assistant.automation.phone.ClapDetectorGuard
import com.jarvis.assistant.automation.phone.PhoneControlManager
import com.jarvis.assistant.automation.prayer.PrayerTimesManager
import com.jarvis.assistant.automation.security.FlipToSilenceGuard
import com.jarvis.assistant.automation.stopwatch.JarvisStopwatchManager
import com.jarvis.assistant.automation.translation.VoiceTranslatorManager
import com.jarvis.assistant.automation.weather.LiveWeatherManager
import com.jarvis.assistant.automation.whatsapp.WhatsAppAssistant
import com.jarvis.assistant.automation.youtube.YouTubeAutomationManager
import com.jarvis.assistant.data.memory.MemoryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CommandExecutor(
    private val context: Context,
    private val phoneManager: PhoneControlManager,
    private val youtubeManager: YouTubeAutomationManager,
    private val whatsappAssistant: WhatsAppAssistant,
    private val memoryManager: MemoryManager
) {
    companion object {
        private const val TAG = "CommandExecutor"
    }

    suspend fun execute(command: JarvisCommand): String = withContext(Dispatchers.Main) {
        Log.i(TAG, "Executing command: $command")
        val isBengali = (context as? JarvisApp)?.preferences?.language.equals("Bengali", ignoreCase = true)

        when (command) {
            // YouTube
            is JarvisCommand.PlayYouTube -> {
                val resolvedSong = memoryManager.resolveSongQuery(command.query)
                memoryManager.trackSongPlay(resolvedSong)
                youtubeManager.playVideo(resolvedSong)
            }
            is JarvisCommand.SearchYouTube -> youtubeManager.searchYouTube(command.query)
            is JarvisCommand.PauseMedia -> {
                youtubeManager.pausePlayback()
                if (isBengali) "গান থামানো হয়েছে।" else "Pausing playback."
            }
            is JarvisCommand.ResumeMedia -> {
                youtubeManager.resumePlayback()
                if (isBengali) "গান চালু করা হয়েছে।" else "Resuming playback."
            }
            is JarvisCommand.NextMedia -> {
                youtubeManager.nextMedia()
                if (isBengali) "পরের গানে চলে যাচ্ছি।" else "Skipping to next."
            }
            is JarvisCommand.PreviousMedia -> {
                youtubeManager.previousMedia()
                if (isBengali) "আগের গানে চলে যাচ্ছি।" else "Playing previous."
            }
            is JarvisCommand.SubscribeChannel -> youtubeManager.subscribeToChannel()
            is JarvisCommand.ToggleFullscreen -> youtubeManager.toggleFullscreen()

            // Phone Controls
            is JarvisCommand.Flash -> phoneManager.setFlashlight(command.enabled)
            is JarvisCommand.Brightness -> {
                if (command.isRelative) {
                    phoneManager.adjustBrightness(command.delta > 0)
                } else {
                    phoneManager.setBrightnessPercent(command.level)
                }
            }
            is JarvisCommand.Volume -> {
                if (command.isRelative) {
                    phoneManager.adjustVolume(command.delta > 0)
                } else {
                    phoneManager.setVolumePercent(command.level)
                }
            }
            is JarvisCommand.OpenApp -> phoneManager.openApp(command.packageName)
            is JarvisCommand.OpenWebUrls -> phoneManager.openMultipleUrls(command.urls)
            is JarvisCommand.PhoneCall -> phoneManager.makePhoneCall(command.contactOrNumber)
            is JarvisCommand.SearchWeb -> phoneManager.searchWeb(command.query)

            // WhatsApp
            is JarvisCommand.WhatsAppMessage -> whatsappAssistant.sendMessageDirectly(command.contact, command.message)
            is JarvisCommand.WhatsAppCall -> whatsappAssistant.makeCall(command.contact, command.video)
            is JarvisCommand.WhatsAppDeleteMessage -> whatsappAssistant.deleteLastMessage(command.contact, command.forEveryone)
            is JarvisCommand.ConfirmAction -> {
                if (NotificationMessageStore.getPendingReply() != null) {
                    if (command.confirmed) {
                        NotificationMessageStore.dispatchPendingReply(context, isBengali).second
                    } else {
                        NotificationMessageStore.clearPendingReply()
                        if (isBengali) "রিপ্লাই পাঠানো বাতিল করা হয়েছে।" else "Reply cancelled."
                    }
                } else if (command.confirmed) {
                    whatsappAssistant.confirmAndSend()
                } else {
                    whatsappAssistant.cancelDraft()
                }
            }
            is JarvisCommand.DisambiguationChoice -> whatsappAssistant.handleDisambiguationChoice(command.choice)

            // Notifications
            is JarvisCommand.ReadNotifications -> {
                NotificationMessageStore.readNotifications(
                    unreadOnly = command.unreadOnly,
                    appFilter = command.appFilter,
                    isBengali = isBengali
                )
            }
            is JarvisCommand.ReplyToNotification -> {
                NotificationMessageStore.stageReply(
                    target = command.target,
                    replyText = command.replyText,
                    isBengali = isBengali
                )
            }
            is JarvisCommand.PostponeNotification -> {
                NotificationMessageStore.postponeNotifications(isBengali = isBengali)
            }

            // Memory
            is JarvisCommand.Remember -> memoryManager.rememberFact(command.text)
            is JarvisCommand.Forget -> memoryManager.forgetFact(command.query)
            is JarvisCommand.WhatDoYouRemember -> memoryManager.getWhatDoYouRemember()
            is JarvisCommand.RecallBirthday -> memoryManager.getBirthdayResponse()
            is JarvisCommand.RecallFavoriteSong -> memoryManager.getFavoriteSongResponse()
            is JarvisCommand.RecallRoutine -> memoryManager.getRoutineResponse()
            is JarvisCommand.GoToBackground -> "Going to background."

            // Battery
            is JarvisCommand.BatteryStatus -> com.jarvis.assistant.automation.battery.BatteryMonitor.getStatusString(isBengali)

            // Calls
            is JarvisCommand.AnswerCall -> com.jarvis.assistant.automation.call.CallAssistantManager.answerCall(context).second
            is JarvisCommand.DeclineCall -> com.jarvis.assistant.automation.call.CallAssistantManager.declineCall(context).second
            is JarvisCommand.DeclineCallWithSms -> com.jarvis.assistant.automation.call.CallAssistantManager.declineAndSendSms(context, command.customMessage).second

            // Screen Navigation & Scroll
            is JarvisCommand.ScrollScreen -> {
                val acc = com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService.instance
                val ok = acc?.performSmartScroll(command.direction) == true
                if (isBengali) {
                    if (ok) (if (command.direction == "down") "নিচে নামানো হয়েছে।" else "উপরে তোলা হয়েছে।")
                    else "স্ক্রোল করা যায়নি, অ্যাক্সেসিবিলিটি সার্ভিস অন আছে কিনা চেক করুন।"
                } else {
                    if (ok) "Scrolled ${command.direction}." else "Could not scroll screen."
                }
            }
            is JarvisCommand.GoBack -> {
                val acc = com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService.instance
                val ok = acc?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) == true
                if (isBengali) (if (ok) "পিছনে যাওয়া হয়েছে।" else "ব্যাক করা যায়নি।") else "Going back."
            }
            is JarvisCommand.GoHome -> {
                val acc = com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService.instance
                val ok = acc?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) == true
                if (isBengali) (if (ok) "হোম স্ক্রিনে যাওয়া হয়েছে।" else "হোমে যাওয়া যায়নি।") else "Going home."
            }

            // Reminders
            is JarvisCommand.SetReminder -> {
                com.jarvis.assistant.automation.reminder.ReminderManager.setReminder(
                    context, command.minutes, command.taskDescription
                ) { alertText ->
                    com.jarvis.assistant.background.JarvisConversationService.speakAnnouncement(alertText)
                }
            }
            is JarvisCommand.ListReminders -> {
                com.jarvis.assistant.automation.reminder.ReminderManager.listReminders()
            }
            is JarvisCommand.StopAlarm -> {
                val stoppedRem = com.jarvis.assistant.automation.reminder.ReminderManager.stopAlarm()
                val stoppedTheft = com.jarvis.assistant.automation.security.AntiTheftGuard.stopAlarm(context)
                if (stoppedRem || stoppedTheft) {
                    if (isBengali) "অ্যালার্ম বন্ধ করা হয়েছে।" else "Alarm stopped."
                } else {
                    if (isBengali) "কোনো সক্রিয় অ্যালার্ম বাজছে না।" else "No active alarm."
                }
            }

            // Daily Briefing
            is JarvisCommand.DailyBriefing -> {
                com.jarvis.assistant.automation.briefing.DailyBriefingManager.generateBriefing(context)
            }

            // Anti-theft Security
            is JarvisCommand.SetAntiTheft -> {
                if (command.enabled) {
                    com.jarvis.assistant.automation.security.AntiTheftGuard.arm { alertText ->
                        com.jarvis.assistant.background.JarvisConversationService.speakAnnouncement(alertText)
                    }
                } else {
                    com.jarvis.assistant.automation.security.AntiTheftGuard.disarm(context)
                }
            }
            is JarvisCommand.AntiTheftStatus -> {
                if (com.jarvis.assistant.automation.security.AntiTheftGuard.isArmed) {
                    if (isBengali) "অ্যান্টি-থেফট সিকিউরিটি বর্তমানে সক্রিয় আছে।" else "Anti-theft security is armed."
                } else {
                    if (isBengali) "অ্যান্টি-থেফট সিকিউরিটি বর্তমানে বন্ধ আছে।" else "Anti-theft security is disarmed."
                }
            }

            // Phone Finder
            is JarvisCommand.FindMyPhone -> {
                com.jarvis.assistant.automation.phone.PhoneFinderManager.startFind(context, phoneManager) { alertText ->
                    com.jarvis.assistant.background.JarvisConversationService.speakAnnouncement(alertText)
                }
            }
            is JarvisCommand.StopFindPhone -> {
                com.jarvis.assistant.automation.phone.PhoneFinderManager.stopFind(context, phoneManager)
            }

            // Good Night Routine
            is JarvisCommand.GoodNightRoutine -> {
                try {
                    phoneManager.setBrightnessPercent(0)
                    phoneManager.setFlashlight(false)
                    youtubeManager.pausePlayback()
                    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
                    audioManager?.ringerMode = android.media.AudioManager.RINGER_MODE_VIBRATE
                } catch (_: Exception) {}
                if (isBengali) {
                    "শুভ রাত্রি নূরনবী। ফোনের আলো কমিয়ে ভাইব্রেট মোড চালু করা হয়েছে। আপনার ঘুম সুন্দর এবং আরামদায়ক হোক।"
                } else {
                    "Good night, Nurnobi. Screen dimmed and phone set to vibrate. Sleep well."
                }
            }

            // Motion Security
            is JarvisCommand.SetMotionSecurity -> {
                if (command.enabled) {
                    com.jarvis.assistant.automation.security.MotionDetectorGuard.arm(context) { alertText ->
                        com.jarvis.assistant.background.JarvisConversationService.speakAnnouncement(alertText)
                    }
                } else {
                    com.jarvis.assistant.automation.security.MotionDetectorGuard.disarm(context)
                }
            }

            // Scheduled Message
            is JarvisCommand.ScheduledMessage -> {
                val delayMillis = (command.minutes.coerceAtLeast(1)) * 60 * 1000L
                val contact = command.contact
                val msg = command.message
                kotlinx.coroutines.CoroutineScope(Dispatchers.Default).launch {
                    kotlinx.coroutines.delay(delayMillis)
                    whatsappAssistant.sendMessageDirectly(contact, msg)
                    com.jarvis.assistant.background.JarvisConversationService.speakAnnouncement(
                        "নূরনবী, শিডিউল অনুযায়ী $contact-কে মেসেজ পাঠিয়ে দেওয়া হয়েছে।"
                    )
                }
                val minsBn = CommandParser.parseBengaliOrAsciiInt(command.minutes.toString())?.let { "$it মিনিট" } ?: "${command.minutes} মিনিট"
                if (isBengali) {
                    "$minsBn পর $contact-কে '$msg' মেসেজটি পাঠিয়ে দেওয়া হবে।"
                } else {
                    "Will send message to $contact in ${command.minutes} minutes."
                }
            }

            // Visual Lens
            is JarvisCommand.OpenVisualLens -> {
                try {
                    val intent = Intent(context, com.jarvis.assistant.ui.lens.VisualLensActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(intent)
                    if (isBengali) "ভিজ্যুয়াল লেন্স ওপেন করা হয়েছে। ক্যামেরার সামনে যেকোনো জিনিস বা লেখা ধরুন।" else "Opening Visual Lens."
                } catch (e: Exception) {
                    if (isBengali) "ভিজ্যুয়াল লেন্স ওপেন করা যায়নি।" else "Failed to open Visual Lens."
                }
            }

            // Voice Math
            is JarvisCommand.CalculateMath -> {
                com.jarvis.assistant.automation.math.VoiceMathEngine.calculate(command.expression, isBengali)
                    ?: (if (isBengali) "হিসাবটি সম্পন্ন করা যায়নি।" else "Could not calculate the expression.")
            }

            // Driving Mode
            is JarvisCommand.SetDrivingMode -> {
                if (command.enabled) {
                    com.jarvis.assistant.automation.driving.DrivingModeManager.enable(context)
                } else {
                    com.jarvis.assistant.automation.driving.DrivingModeManager.disable()
                }
            }

            // WhatsApp Direct Chat Open
            is JarvisCommand.OpenWhatsAppChat -> {
                whatsappAssistant.openChat(command.contact)
            }

            // WiFi Control
            is JarvisCommand.SetWifi -> {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val panelIntent = Intent(Settings.Panel.ACTION_WIFI).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(panelIntent)
                        if (isBengali) "ওয়াইফাই সেটিংস প্যানেল ওপেন করা হয়েছে।" else "Opened Wi-Fi settings panel."
                    } else {
                        @Suppress("DEPRECATION")
                        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
                        wifiManager?.isWifiEnabled = command.enabled
                        if (isBengali) (if (command.enabled) "ওয়াইফাই চালু করা হয়েছে।" else "ওয়াইফাই বন্ধ করা হয়েছে।")
                        else (if (command.enabled) "Wi-Fi turned on." else "Wi-Fi turned off.")
                    }
                } catch (e: Exception) {
                    if (isBengali) "ওয়াইফাই নিয়ন্ত্রণ করা যায়নি।" else "Failed to control Wi-Fi."
                }
            }

            // Bluetooth Control
            is JarvisCommand.SetBluetooth -> {
                try {
                    val btAdapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
                    if (btAdapter != null) {
                        if (command.enabled) {
                            @Suppress("DEPRECATION")
                            btAdapter.enable()
                        } else {
                            @Suppress("DEPRECATION")
                            btAdapter.disable()
                        }
                        if (isBengali) (if (command.enabled) "ব্লুটুথ চালু করা হয়েছে।" else "ব্লুটুথ বন্ধ করা হয়েছে।")
                        else (if (command.enabled) "Bluetooth turned on." else "Bluetooth turned off.")
                    } else {
                        if (isBengali) "ডিভাইসে ব্লুটুথ পাওয়া যায়নি।" else "Bluetooth not supported on this device."
                    }
                } catch (e: Exception) {
                    val btIntent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(btIntent)
                    if (isBengali) "ব্লুটুথ সেটিংস ওপেন করা হয়েছে।" else "Opened Bluetooth settings."
                }
            }

            // Screenshot
            is JarvisCommand.TakeScreenshot -> {
                val service = JarvisAccessibilityService.instance
                if (service != null) {
                    val success = service.performSystemGesture("screenshot")
                    if (success) {
                        if (isBengali) "স্ক্রিনশট নেওয়া হয়েছে।" else "Screenshot taken."
                    } else {
                        if (isBengali) "এই ডিভাইসে স্ক্রিনশট সমর্থন করে না।" else "Screenshot not supported on this Android version."
                    }
                } else {
                    if (isBengali) "স্ক্রিনশট নেওয়ার জন্য অ্যাক্সেসিবিলিটি পারমিশন চালু করুন।" else "Accessibility service is not active for screenshot."
                }
            }

            // Lock Screen
            is JarvisCommand.LockScreen -> {
                val service = JarvisAccessibilityService.instance
                if (service != null) {
                    val success = service.performSystemGesture("lock")
                    if (success) {
                        if (isBengali) "স্ক্রিন লক করা হয়েছে।" else "Screen locked."
                    } else {
                        if (isBengali) "স্ক্রিন লক করা সম্ভব হয়নি।" else "Unable to lock screen."
                    }
                } else {
                    if (isBengali) "স্ক্রিন লক করার জন্য অ্যাক্সেসিবিলিটি পারমিশন চালু করুন।" else "Accessibility service is not active."
                }
            }

            // Quick Settings
            is JarvisCommand.OpenQuickSettings -> {
                val service = JarvisAccessibilityService.instance
                if (service != null) {
                    service.performSystemGesture("quick_settings")
                    if (isBengali) "কুইক সেটিংস খোলা হয়েছে।" else "Quick settings opened."
                } else {
                    if (isBengali) "অ্যাক্সেসিবিলিটি সার্ভিস সক্রিয় নেই।" else "Accessibility service is not active."
                }
            }

            // Notification Shade
            is JarvisCommand.OpenNotificationsShade -> {
                val service = JarvisAccessibilityService.instance
                if (service != null) {
                    service.performSystemGesture("notifications")
                    if (isBengali) "নোটিফিকেশন প্যানেল খোলা হয়েছে।" else "Notification shade opened."
                } else {
                    if (isBengali) "অ্যাক্সেসিবিলিটি সার্ভিস সক্রিয় নেই।" else "Accessibility service is not active."
                }
            }

            // Voice Quick Notes
            is JarvisCommand.SaveNote -> {
                JarvisNoteManager.saveNote(context, command.content, isBengali)
            }
            is JarvisCommand.ReadNotes -> {
                JarvisNoteManager.readNotes(context, isBengali)
            }
            is JarvisCommand.ClearNotes -> {
                JarvisNoteManager.clearNotes(context, isBengali)
            }

            // Sound Profiles (Silent, Vibrate, Normal)
            is JarvisCommand.SetRingerMode -> {
                try {
                    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    if (audioManager != null) {
                        when (command.mode) {
                            "silent" -> {
                                audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
                                if (isBengali) "ফোন সাইলেন্ট মোডে রাখা হয়েছে।" else "Phone set to silent mode."
                            }
                            "vibrate" -> {
                                audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                                if (isBengali) "ফোন ভাইব্রেশন মোডে রাখা হয়েছে।" else "Phone set to vibration mode."
                            }
                            else -> {
                                audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
                                if (isBengali) "ফোন স্বাভাবিক রিং মোডে রাখা হয়েছে।" else "Phone set to normal sound mode."
                            }
                        }
                    } else {
                        if (isBengali) "অডিও ম্যানেজার পাওয়া যায়নি।" else "Audio manager not available."
                    }
                } catch (e: SecurityException) {
                    val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    try { context.startActivity(intent) } catch (_: Exception) {}
                    if (isBengali) "সাইলেন্ট মোড পরিবর্তনের জন্য ডু নট ডিস্টার্ব পারমিশন দিন।" else "Do Not Disturb permission required to change ringer mode."
                } catch (e: Exception) {
                    if (isBengali) "সাউন্ড প্রোফাইল পরিবর্তন করা যায়নি।" else "Could not change sound profile."
                }
            }

            // Emergency SOS
            is JarvisCommand.TriggerEmergencySos -> {
                EmergencySosManager.startSos(context, phoneManager) { announcement ->
                    com.jarvis.assistant.background.JarvisConversationService.speakAnnouncement(announcement)
                }
            }
            is JarvisCommand.StopEmergencySos -> {
                EmergencySosManager.stopSos(context, phoneManager)
            }

            // Hotspot & Data Settings
            is JarvisCommand.OpenHotspotSettings -> {
                try {
                    val intent = Intent().apply {
                        action = Intent.ACTION_MAIN
                        component = ComponentName("com.android.settings", "com.android.settings.TetherSettings")
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(intent)
                    if (isBengali) "হটস্পট সেটিংস খোলা হয়েছে।" else "Opened hotspot settings."
                } catch (e: Exception) {
                    val fallbackIntent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    try {
                        context.startActivity(fallbackIntent)
                        if (isBengali) "ওয়্যারলেস সেটিংস খোলা হয়েছে।" else "Opened wireless settings."
                    } catch (_: Exception) {
                        if (isBengali) "হটস্পট সেটিংস ওপেন করা যায়নি।" else "Could not open hotspot settings."
                    }
                }
            }

            is JarvisCommand.OpenDataSettings -> {
                try {
                    val intent = Intent(Settings.ACTION_DATA_ROAMING_SETTINGS).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(intent)
                    if (isBengali) "মোবাইল ডাটা সেটিংস খোলা হয়েছে।" else "Opened mobile data settings."
                } catch (e: Exception) {
                    val fallbackIntent = Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    try {
                        context.startActivity(fallbackIntent)
                        if (isBengali) "মোবাইল নেটওয়ার্ক সেটিংস খোলা হয়েছে।" else "Opened network settings."
                    } catch (_: Exception) {
                        if (isBengali) "মোবাইল ডাটা সেটিংস ওপেন করা যায়নি।" else "Could not open data settings."
                    }
                }
            }

            // Device Health (Storage & RAM)
            is JarvisCommand.DeviceHealthStatus -> {
                DeviceHealthManager.getMemoryAndStorageReport(context, isBengali)
            }

            // Islamic Prayer Times & Waqt
            is JarvisCommand.CheckPrayerTimes -> {
                PrayerTimesManager.getPrayerReport(isBengali)
            }

            // Stopwatch Control
            is JarvisCommand.StopwatchAction -> {
                when (command.action) {
                    "start" -> JarvisStopwatchManager.start(isBengali)
                    "stop" -> JarvisStopwatchManager.stop(isBengali)
                    "reset" -> JarvisStopwatchManager.reset(isBengali)
                    else -> JarvisStopwatchManager.checkStatus(isBengali)
                }
            }

            // Network Speed & Latency Check
            is JarvisCommand.CheckNetworkSpeed -> {
                NetworkInspectorManager.checkNetworkAndSpeed(context, isBengali)
            }

            // Unit and Currency Converter
            is JarvisCommand.ConvertUnit -> {
                UnitConverterEngine.convert(command.expression, isBengali)
            }

            // System Clock Alarm
            is JarvisCommand.SetClockAlarm -> {
                SystemAlarmManager.setClockAlarm(context, command.expression, isBengali)
            }

            // Call History & Missed Calls
            is JarvisCommand.CheckCallHistory -> {
                CallLogManager.getRecentCallsReport(context, command.missedOnly, isBengali)
            }

            // Live Weather & Forecast
            is JarvisCommand.CheckLiveWeather -> {
                LiveWeatherManager.getWeatherReport(isBengali)
            }

            // Location & GPS
            is JarvisCommand.CheckCurrentLocation -> {
                LocationTrackerManager.getCurrentLocationReport(context, isBengali)
            }

            // App Management (Uninstall / App Info)
            is JarvisCommand.ManageApp -> {
                AppManagementHelper.handleAppAction(context, command.appName, command.action, isBengali)
            }

            // Flip to Silence
            is JarvisCommand.SetFlipToSilence -> {
                FlipToSilenceGuard.setFlipSilenceEnabled(command.enabled, isBengali)
            }

            // Voice Contact Calling & Number Lookup
            is JarvisCommand.VoiceCallContact -> {
                VoiceContactManager.callContact(context, command.contact, isBengali)
            }
            is JarvisCommand.LookupContactNumber -> {
                VoiceContactManager.lookupNumber(context, command.contact, isBengali)
            }

            // Voice Clipboard Reader
            is JarvisCommand.ReadClipboard -> {
                ClipboardReaderManager.readClipboard(context, isBengali)
            }

            // Focus & Study Mode
            is JarvisCommand.SetFocusMode -> {
                if (command.enabled) {
                    FocusModeManager.startFocus(context, command.minutes, { alert ->
                        com.jarvis.assistant.background.JarvisConversationService.speakAnnouncement(alert)
                    }, isBengali)
                } else {
                    FocusModeManager.stopFocus(context, isBengali)
                }
            }
            is JarvisCommand.FocusModeStatus -> {
                FocusModeManager.checkStatus(isBengali)
            }

            // Display & Hardware Settings
            is JarvisCommand.SetAutoRotate -> {
                DisplayHardwareController.setAutoRotate(context, command.enabled, isBengali)
            }
            is JarvisCommand.SetScreenTimeout -> {
                DisplayHardwareController.setScreenTimeout(context, command.seconds, isBengali)
            }
            is JarvisCommand.OpenBatterySaver -> {
                DisplayHardwareController.openBatterySaver(context, isBengali)
            }
            is JarvisCommand.OpenAirplaneMode -> {
                DisplayHardwareController.openAirplaneMode(context, isBengali)
            }

            // Live Incoming Message Announcer
            is JarvisCommand.SetLiveNotificationSpeaker -> {
                LiveNotificationSpeaker.toggleLiveSpeaker(command.enabled, isBengali)
            }

            // Clap to Find Phone
            is JarvisCommand.SetClapToFind -> {
                ClapDetectorGuard.setClapDetectionEnabled(context, phoneManager, command.enabled, isBengali)
            }

            // Countdown Timer
            is JarvisCommand.StartCountdownTimer -> {
                VoiceCountdownTimer.startTimer(context, command.rawExpression, isBengali)
            }

            // Live Voice Translator
            is JarvisCommand.TranslateVoice -> {
                VoiceTranslatorManager.translate(command.rawInput, isBengali)
            }

            // Girlfriend Mode Toggle
            is JarvisCommand.SetGirlfriendMode -> {
                val app = context as? JarvisApp ?: JarvisApp.instance
                if (command.enabled) {
                    app.preferences.personality = com.jarvis.assistant.data.model.GeminiConstants.PERSONALITY_GIRLFRIEND
                    com.jarvis.assistant.background.JarvisConversationService.restartSession()
                    if (isBengali) {
                        "গার্লফ্রেন্ড মোড চালু করা হয়েছে। এখন থেকে সব মেসেজ ও কলের নাম মিষ্টি করে বলে দেওয়া হবে।"
                    } else {
                        "Girlfriend Mode activated. I will announce your messages and calls affectionately."
                    }
                } else {
                    app.preferences.personality = com.jarvis.assistant.data.model.GeminiConstants.PERSONALITY_ASSISTANT
                    com.jarvis.assistant.background.JarvisConversationService.restartSession()
                    if (isBengali) {
                        "গার্লফ্রেন্ড মোড বন্ধ করা হয়েছে। জার্ভিস প্রো মোড সক্রিয়।"
                    } else {
                        "Girlfriend Mode deactivated. Switched back to Jarvis Pro mode."
                    }
                }
            }

            // Touch Guard & God Mode
            is JarvisCommand.SetTouchGuard -> {
                if (command.enabled) {
                    com.jarvis.assistant.automation.security.TouchGuardManager.arm(context, command.isGodMode) { alert ->
                        com.jarvis.assistant.background.JarvisConversationService.speakAnnouncement(alert)
                    }
                } else {
                    com.jarvis.assistant.automation.security.TouchGuardManager.disarm(context)
                }
            }

            // Termux Command Execution
            is JarvisCommand.RunTermuxCommand -> {
                com.jarvis.assistant.automation.termux.TermuxBridgeManager.execute(context, command.command)
            }

            is JarvisCommand.TermuxStatus -> {
                com.jarvis.assistant.automation.termux.TermuxBridgeManager.getStatus(context)
            }

            // Live Wallpaper
            is JarvisCommand.SetLiveWallpaper -> {
                com.jarvis.assistant.automation.wallpaper.JarvisLiveWallpaperService.openWallpaperChooser(context)
            }

            // App Macros
            is JarvisCommand.RunAppMacro -> {
                when (command.macroType) {
                    "chatgpt_image" -> com.jarvis.assistant.automation.macro.AppMacroManager.runChatGPTImageMacro(context, command.prompt)
                    "gemini_image" -> com.jarvis.assistant.automation.macro.AppMacroManager.runGeminiImageMacro(context, command.prompt)
                    "clear_recents" -> com.jarvis.assistant.automation.macro.AppMacroManager.runClearRecentAppsMacro(context)
                    else -> "ম্যাক্রো কমান্ড সম্পন্ন করা হয়েছে।"
                }
            }

            // Secret Intruder Photo
            is JarvisCommand.SecretIntruderPhoto -> {
                com.jarvis.assistant.automation.security.IntruderCaptureManager.captureSecretPhoto(context) { file ->
                    if (file != null) {
                        com.jarvis.assistant.background.JarvisConversationService.speakAnnouncement("গোপনে ছবি তোলা হয়েছে এবং সংরক্ষিত আছে।")
                    }
                }
                if (isBengali) "সামনের ক্যামেরা দিয়ে গোপনে ছবি তোলা হচ্ছে।" else "Capturing secret photo from front camera."
            }

            // IoT & Smart Home Control
            is JarvisCommand.IoTControl -> {
                val prefs = com.jarvis.assistant.data.preferences.AppPreferences(context)
                val mac = prefs.pcMacAddress.ifBlank { "00:1A:2B:3C:4D:5E" }
                val ip = prefs.smartLightIp.ifBlank { "192.168.0.100" }

                when (command.action.lowercase(java.util.Locale.ROOT)) {
                    "pc_on" -> {
                        com.jarvis.assistant.automation.termux.TermuxBridgeManager.executeTermuxCommand(context, "wakeonlan $mac")
                        if (isBengali) "পিসি অন করা হচ্ছে স্যার।" else "Turning on PC, Sir."
                    }
                    "pc_off" -> {
                        com.jarvis.assistant.automation.termux.TermuxBridgeManager.executeTermuxCommand(context, "net rpc shutdown -I $ip -U user%pass")
                        if (isBengali) "পিসি বন্ধ করার কমান্ড পাঠানো হয়েছে স্যার।" else "Shutdown command sent to PC, Sir."
                    }
                    "light_off" -> {
                        com.jarvis.assistant.automation.termux.TermuxBridgeManager.executeTermuxCommand(context, "curl -s -X POST http://$ip/turn_off")
                        if (isBengali) "ল্যাবের লাইট বন্ধ করা হয়েছে।" else "Lab light turned off."
                    }
                    "light_on" -> {
                        com.jarvis.assistant.automation.termux.TermuxBridgeManager.executeTermuxCommand(context, "curl -s -X POST http://$ip/turn_on")
                        if (isBengali) "লাইট চালু করা হয়েছে।" else "Smart light turned on."
                    }
                    else -> {
                        com.jarvis.assistant.automation.termux.TermuxBridgeManager.executeIoTCommand(context, command.action)
                    }
                }
            }

            // Screen Content Awareness / Read Screen
            is JarvisCommand.ReadScreenContent -> {
                val service = com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService.instance
                if (service != null) {
                    val screenText = service.getScreenText()
                    if (screenText.isNotBlank()) {
                        val readableText = if (screenText.length > 600) screenText.take(600) + "..." else screenText
                        if (isBengali) "স্ক্রিনে রয়েছে: $readableText" else "On screen: $readableText"
                    } else {
                        if (isBengali) "স্ক্রিনে কোনো পড়ার মতো টেক্সট পাওয়া যায়নি।" else "No readable text found on screen."
                    }
                } else {
                    if (isBengali) "অ্যাক্সেসিবিলিটি সার্ভিস সক্রিয় নেই।" else "Accessibility service is not active."
                }
            }
        }
    }
}
