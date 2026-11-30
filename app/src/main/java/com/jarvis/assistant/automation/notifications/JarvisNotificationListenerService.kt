package com.jarvis.assistant.automation.notifications

import android.app.Notification
import android.app.RemoteInput
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.jarvis.assistant.background.JarvisConversationService
import java.util.Locale

class JarvisNotificationListenerService : NotificationListenerService() {

    companion object {
        private const val TAG = "JarvisNotifListener"

        private val KNOWN_MESSAGING_APPS = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp",
            "org.telegram.messenger" to "Telegram",
            "org.telegram.messenger.web" to "Telegram",
            "org.telegram.plus" to "Telegram",
            "org.telegram.Biftgram" to "Telegram",
            "org.thunderdog.challegram" to "Telegram",
            "com.facebook.orca" to "Messenger",
            "com.facebook.mlite" to "Messenger",
            "com.facebook.katana" to "Facebook",
            "com.instagram.android" to "Instagram",
            "com.google.android.apps.messaging" to "Messages",
            "com.android.mms" to "Messages",
            "com.samsung.android.messaging" to "Messages",
            "com.coloros.mms" to "Messages",
            "com.heytap.mms" to "Messages",
            "com.oplus.mms" to "Messages",
            "com.vivo.mms" to "Messages",
            "com.transsion.mms" to "Messages",
            "com.truecaller" to "Truecaller",
            "org.thoughtcrime.securesms" to "Signal",
            "com.Slack" to "Slack",
            "com.discord" to "Discord",
            "com.viber.voip" to "Viber",
            "com.imo.android.imoim" to "IMO",
            "com.imo.android.imolite" to "IMO",
            "com.imo.android.imoimbeta" to "IMO",
            "com.imo.android.imoimhd" to "IMO",
            "com.tencent.mm" to "WeChat",
            "com.snapchat.android" to "Snapchat",
            "com.twitter.android" to "X"
        )
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "JarvisNotificationListenerService active")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return // Ignore JARVIS self-notifications

        val notification = sbn.notification ?: return

        // Ignore group summary headers to avoid duplicate spam
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            return
        }

        // Only ignore pure media playback controls or file downloads, NOT messaging chat heads
        val category = notification.category
        if (category == Notification.CATEGORY_PROGRESS || category == Notification.CATEGORY_TRANSPORT || category == Notification.CATEGORY_SERVICE) {
            return
        }

        val isKnownApp = KNOWN_MESSAGING_APPS.containsKey(pkg)
        val isMessageCategory = category == Notification.CATEGORY_MESSAGE ||
                category == Notification.CATEGORY_SOCIAL ||
                category == Notification.CATEGORY_EMAIL

        val hasMessagingStyle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val template = notification.extras?.getString(Notification.EXTRA_TEMPLATE)
            template?.contains("MessagingStyle") == true
        } else false

        if (!isKnownApp && !isMessageCategory && !hasMessagingStyle) {
            return
        }

        val extras = notification.extras ?: return
        var title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        var text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

        // Extract from MessagingStyle if text is empty (standard for WhatsApp & Messenger on Android 7+)
        if (text.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val messagesArray = extras.get("android.messages") as? Array<*>
            if (!messagesArray.isNullOrEmpty()) {
                val lastMsgBundle = messagesArray.lastOrNull() as? Bundle
                if (lastMsgBundle != null) {
                    val msgText = lastMsgBundle.getCharSequence("text")?.toString()?.trim()
                    if (!msgText.isNullOrEmpty()) {
                        text = msgText
                    }
                    val msgSender = lastMsgBundle.getCharSequence("sender")?.toString()?.trim()
                    if (title.isEmpty() && !msgSender.isNullOrEmpty()) {
                        title = msgSender
                    }
                }
            }
        }

        if (title.isEmpty()) {
            title = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()?.trim()
                ?: extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()?.trim()
                ?: KNOWN_MESSAGING_APPS[pkg]
                ?: resolveAppName(pkg)
        }

        if (text.isEmpty()) {
            return
        }

        // Exclude system/sync notifications like "Checking for new messages" or "WhatsApp Web is active"
        val lowerText = text.lowercase(Locale.ROOT)
        if (lowerText.contains("checking for new messages") ||
            lowerText.contains("whatsapp web is currently active") ||
            lowerText.contains("backup in progress") ||
            lowerText.contains("syncing messages")) {
            return
        }

        val appName = KNOWN_MESSAGING_APPS[pkg] ?: resolveAppName(pkg)

        // Find direct reply action and RemoteInput across standard and wearable actions
        var replyAction: Notification.Action? = null
        var replyRemoteInput: RemoteInput? = null

        val actionList = mutableListOf<Notification.Action>()
        notification.actions?.let { actionList.addAll(it) }
        try {
            val wearable = Notification.WearableExtender(notification)
            wearable.actions?.let { actionList.addAll(it) }
        } catch (_: Exception) {}

        for (action in actionList) {
            val inputs = action.remoteInputs
            if (!inputs.isNullOrEmpty()) {
                replyAction = action
                replyRemoteInput = inputs[0]
                break
            }
        }

        val chatMsg = IncomingChatMessage(
            packageName = pkg,
            appName = appName,
            sender = title,
            text = text,
            sbnKey = sbn.key ?: "${pkg}_${System.currentTimeMillis()}",
            replyAction = replyAction,
            replyRemoteInput = replyRemoteInput
        )

        val added = NotificationMessageStore.addMessage(chatMsg)
        if (added) {
            Log.i(TAG, "Captured incoming message from $appName: $title - '${text.take(40)}...'")
            LiveNotificationSpeaker.onNewMessage(appName, title, text, isBengali = true)
        }
    }

    private fun resolveAppName(packageName: String): String {
        return try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }
}
