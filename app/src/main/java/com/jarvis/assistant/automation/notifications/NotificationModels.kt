package com.jarvis.assistant.automation.notifications

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.util.UUID

data class IncomingChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val packageName: String,
    val appName: String,
    val sender: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val sbnKey: String,
    val replyAction: Notification.Action? = null,
    val replyRemoteInput: RemoteInput? = null,
    var isRead: Boolean = false,
    var isReplied: Boolean = false,
    var replySentText: String? = null,
    var repliedAtMs: Long? = null
) {
    val canReplyDirectly: Boolean
        get() = replyAction != null && replyRemoteInput != null
}

data class PendingMessageReply(
    val targetMessage: IncomingChatMessage,
    val replyText: String,
    val createdAtMs: Long = System.currentTimeMillis()
)
