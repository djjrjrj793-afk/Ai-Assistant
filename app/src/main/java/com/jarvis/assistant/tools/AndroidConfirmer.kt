package com.jarvis.assistant.tools

import android.content.Context
import android.content.Intent
import com.jarvis.assistant.ui.web.ActionConfirmActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Rendezvous between the tool registry and [ActionConfirmActivity]. */
object ConfirmationBroker {
    internal val answers = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    internal val shown = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
}

/**
 * Shows a real dialog to the user. The model never sees or controls the answer: if the dialog cannot
 * be shown (for example Android blocks a background activity launch) the action is NOT performed.
 */
class AndroidConfirmer(
    context: Context,
    private val showTimeoutMs: Long = 4_000L,
    private val answerTimeoutMs: Long = 60_000L
) : Confirmer {
    private val app = context.applicationContext

    override suspend fun confirm(title: String, details: String): ConfirmDecision {
        val id = UUID.randomUUID().toString()
        val answer = CompletableDeferred<Boolean>()
        val shown = CompletableDeferred<Unit>()
        ConfirmationBroker.answers[id] = answer
        ConfirmationBroker.shown[id] = shown
        try {
            try {
                app.startActivity(
                    Intent(app, ActionConfirmActivity::class.java)
                        .putExtra(ActionConfirmActivity.EXTRA_ID, id)
                        .putExtra(ActionConfirmActivity.EXTRA_TITLE, title)
                        .putExtra(ActionConfirmActivity.EXTRA_DETAILS, details)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                )
            } catch (_: Exception) {
                return ConfirmDecision.UNAVAILABLE
            }
            if (withTimeoutOrNull(showTimeoutMs) { shown.await() } == null) return ConfirmDecision.UNAVAILABLE
            val result = withTimeoutOrNull(answerTimeoutMs) { answer.await() } ?: return ConfirmDecision.TIMED_OUT
            return if (result) ConfirmDecision.CONFIRMED else ConfirmDecision.DECLINED
        } finally {
            ConfirmationBroker.answers.remove(id)
            ConfirmationBroker.shown.remove(id)
        }
    }
}
