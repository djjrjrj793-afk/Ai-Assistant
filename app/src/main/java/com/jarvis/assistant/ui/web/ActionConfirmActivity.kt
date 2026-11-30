package com.jarvis.assistant.ui.web

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import com.jarvis.assistant.tools.ConfirmationBroker

/**
 * Transparent host for a plain-text confirmation dialog. Text comes from the model, so it is only ever
 * shown as plain text. Leaving the dialog any other way than "Confirm" counts as declining.
 */
class ActionConfirmActivity : Activity() {
    private var id: String = ""
    private var answered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getStringExtra(EXTRA_ID).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().take(80)
        val details = intent.getStringExtra(EXTRA_DETAILS).orEmpty().take(1200)
        if (ConfirmationBroker.answers[id] == null) { finish(); return }
        ConfirmationBroker.shown[id]?.complete(Unit)

        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(details)
            .setCancelable(true)
            .setPositiveButton("Confirm") { _, _ -> answer(true) }
            .setNegativeButton("Cancel") { _, _ -> answer(false) }
            .setOnCancelListener { answer(false) }
            .setOnDismissListener { if (!answered) answer(false) }
            .show()
    }

    private fun answer(value: Boolean) {
        if (answered) return
        answered = true
        ConfirmationBroker.answers[id]?.complete(value)
        finish()
    }

    override fun onDestroy() {
        if (!answered) { answered = true; ConfirmationBroker.answers[id]?.complete(false) }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_DETAILS = "details"
    }
}
