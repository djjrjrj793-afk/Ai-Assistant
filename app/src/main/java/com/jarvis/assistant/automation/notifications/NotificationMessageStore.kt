package com.jarvis.assistant.automation.notifications

import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import java.util.LinkedList
import java.util.Locale
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.data.model.GeminiConstants
import kotlinx.coroutines.flow.asStateFlow

object NotificationMessageStore {
    private const val TAG = "NotificationStore"
    private const val MAX_MESSAGES = 50

    private val messages = LinkedList<IncomingChatMessage>()
    @Volatile
    private var pendingReply: PendingMessageReply? = null

    private val _messagesFlow = kotlinx.coroutines.flow.MutableStateFlow<List<IncomingChatMessage>>(emptyList())
    val messagesFlow: kotlinx.coroutines.flow.StateFlow<List<IncomingChatMessage>> = _messagesFlow.asStateFlow()

    @Synchronized
    private fun notifyChanged() {
        _messagesFlow.value = ArrayList(messages)
    }

    @Synchronized
    fun clearAllMessages() {
        messages.clear()
        pendingReply = null
        notifyChanged()
    }

    @Synchronized
    fun removeMessage(id: String) {
        messages.removeAll { it.id == id }
        notifyChanged()
    }

    @Synchronized
    fun addMessage(msg: IncomingChatMessage): Boolean {
        // De-duplicate rapid duplicate notifications (within 10 seconds)
        val isDuplicate = messages.any { existing ->
            existing.packageName == msg.packageName &&
                    existing.sender.equals(msg.sender, ignoreCase = true) &&
                    existing.text.equals(msg.text, ignoreCase = true) &&
                    Math.abs(existing.timestamp - msg.timestamp) < 10000L
        }
        if (isDuplicate) {
            return false
        }

        messages.addFirst(msg)
        while (messages.size > MAX_MESSAGES) {
            messages.removeLast()
        }
        notifyChanged()
        return true
    }

    @Synchronized
    fun getUnreadMessages(): List<IncomingChatMessage> {
        return messages.filter { !it.isRead }
    }

    @Synchronized
    fun getAllRecentMessages(): List<IncomingChatMessage> {
        return ArrayList(messages)
    }

    @Synchronized
    fun markAllAsRead() {
        messages.forEach { it.isRead = true }
        notifyChanged()
    }

    @Synchronized
    fun markAsRead(id: String) {
        messages.find { it.id == id }?.isRead = true
        notifyChanged()
    }

    @Synchronized
    fun findLatestMessageFrom(senderQuery: String?): IncomingChatMessage? {
        if (senderQuery.isNullOrBlank()) {
            return messages.firstOrNull()
        }
        val query = senderQuery.trim().lowercase(Locale.ROOT)
        return messages.firstOrNull {
            it.sender.lowercase(Locale.ROOT).contains(query) ||
                    it.appName.lowercase(Locale.ROOT).contains(query)
        } ?: messages.firstOrNull()
    }

    @Synchronized
    fun setPendingReply(reply: PendingMessageReply?) {
        this.pendingReply = reply
    }

    @Synchronized
    fun getPendingReply(): PendingMessageReply? {
        val p = pendingReply ?: return null
        // Auto-expire pending reply if user took no action for 3 minutes
        if (System.currentTimeMillis() - p.createdAtMs > 180_000L) {
            pendingReply = null
            return null
        }
        return p
    }

    @Synchronized
    fun clearPendingReply() {
        pendingReply = null
    }

    @Volatile
    var testGirlfriendModeOverride: Boolean? = null

    fun isGirlfriendMode(): Boolean {
        testGirlfriendModeOverride?.let { return it }
        return try {
            val p = JarvisApp.instance.preferences.personality
            p == GeminiConstants.PERSONALITY_GIRLFRIEND || p == GeminiConstants.PERSONALITY_COMPANION
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun postponeNotifications(isBengali: Boolean): String {
        return if (isBengali) {
            "ঠিক আছে, মেসেজগুলো সেভ করে রাখলাম। পরে শুনতে চাইলে বলবেন 'মেসেজ শোনাও'।"
        } else {
            "Alright, I saved the messages for later. Say 'read my messages' whenever you want to hear them."
        }
    }

    @Synchronized
    fun readNotifications(unreadOnly: Boolean = true, appFilter: String? = null, isBengali: Boolean = false): String {
        val candidates = if (unreadOnly) getUnreadMessages() else getAllRecentMessages()
        val filtered = if (!appFilter.isNullOrBlank()) {
            candidates.filter { it.appName.contains(appFilter, ignoreCase = true) || it.packageName.contains(appFilter, ignoreCase = true) }
        } else {
            candidates
        }

        if (filtered.isEmpty()) {
            return if (isBengali) {
                if (!appFilter.isNullOrBlank()) "$appFilter-এ কোনো নতুন মেসেজ নেই।" else "আপনার কোনো নতুন মেসেজ নেই।"
            } else {
                if (!appFilter.isNullOrBlank()) "You have no new messages on $appFilter." else "You have no unread messages."
            }
        }

        val sb = StringBuilder()
        if (isBengali) {
            sb.append("আপনার ${filtered.size}টি মেসেজ আছে। ")
            filtered.forEach { msg ->
                sb.append("${msg.appName}-এ ${msg.sender} লিখেছেন: \"${msg.text}\"। ")
                msg.isRead = true
            }
            sb.append("উত্তর দিতে চাইলে বলুন 'মেসেজ পাঠাও' বা 'রিপ্লাই দাও' এবং আপনার বার্তা।")
        } else {
            sb.append("You have ${filtered.size} unread message${if (filtered.size > 1) "s" else ""}. ")
            filtered.forEach { msg ->
                sb.append("On ${msg.appName}, ${msg.sender} says: \"${msg.text}\". ")
                msg.isRead = true
            }
            sb.append("To reply, say 'reply' or 'send message' followed by your message.")
        }
        notifyChanged()
        return sb.toString().trim()
    }

    @Synchronized
    fun stageReply(target: String?, replyText: String, isBengali: Boolean = false): String {
        val targetMsg = findLatestMessageFrom(target)
        if (targetMsg == null) {
            return if (isBengali) {
                "রিপ্লাই দেওয়ার মতো কোনো মেসেজ পাওয়া যায়নি।"
            } else {
                "No recent message found to reply to."
            }
        }

        if (targetMsg.replyAction == null || targetMsg.replyRemoteInput == null) {
            return if (isBengali) {
                "${targetMsg.appName} সরাসরি ভয়েস রিপ্লাই সাপোর্ট করে না।"
            } else {
                "${targetMsg.appName} does not support direct voice replies."
            }
        }

        setPendingReply(PendingMessageReply(targetMessage = targetMsg, replyText = replyText))

        return if (isBengali) {
            "আপনি ${targetMsg.appName}-এ ${targetMsg.sender}-কে পাঠাতে চান: \"$replyText\"। এটি কি পাঠিয়ে দেব? হ্যাঁ বা না বলুন।"
        } else {
            "You want to send to ${targetMsg.sender} on ${targetMsg.appName}: \"$replyText\". Should I send it? Say yes to confirm or no to cancel."
        }
    }

    /**
     * Executes the pending reply through Android's Notification RemoteInput.
     * Guaranteed to only send when explicitly confirmed.
     */
    @Synchronized
    fun dispatchPendingReply(context: Context, isBengali: Boolean = false): Pair<Boolean, String> {
        val pending = getPendingReply() ?: return false to (if (isBengali) "কোনো পেন্ডিং রিপ্লাই নেই।" else "No pending reply to send.")
        val target = pending.targetMessage
        val action = target.replyAction
        val remoteInput = target.replyRemoteInput

        if (action == null || remoteInput == null) {
            return false to (if (isBengali) "${target.appName} সরাসরি ভয়েস রিপ্লাই সাপোর্ট করে না।" else "${target.appName} does not support direct voice replies.")
        }

        return try {
            val fillInIntent = Intent().apply {
                val bundle = Bundle()
                bundle.putCharSequence(remoteInput.resultKey, pending.replyText)
                RemoteInput.addResultsToIntent(arrayOf(remoteInput), this, bundle)
            }
            action.actionIntent.send(context, 0, fillInIntent)
            target.isReplied = true
            target.isRead = true
            target.replySentText = pending.replyText
            target.repliedAtMs = System.currentTimeMillis()
            pendingReply = null
            notifyChanged()
            Log.i(TAG, "Successfully sent direct reply to ${target.sender} via ${target.appName}")
            true to (if (isBengali) "${target.appName}-এ ${target.sender}-কে রিপ্লাই পাঠিয়ে দেওয়া হয়েছে।" else "Reply sent to ${target.sender} on ${target.appName}.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed sending reply: ${e.message}", e)
            false to (if (isBengali) "রিপ্লাই পাঠানো যায়নি: ${e.localizedMessage ?: "সমস্যা হয়েছে"}" else "Could not send reply: ${e.localizedMessage ?: "Action failed"}")
        }
    }
}
