package com.jarvis.assistant.pc

import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.jarvis.assistant.JarvisApp
import org.json.JSONObject

/**
 * Pair / check / disconnect the optional desktop companion. Status shown here is the result of a real,
 * authenticated request to the PC; "Connected" is never displayed without one.
 */
class PcControlActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private lateinit var host: EditText
    private lateinit var port: EditText
    private lateinit var secret: EditText
    private lateinit var connect: Button
    private lateinit var test: Button
    private lateinit var disconnect: Button

    private val prefs get() = (application as JarvisApp).preferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        fun label(text: String) = TextView(this).apply { this.text = text; setPadding(0, pad / 2, 0, 0) }
        fun field(hint: String, type: Int) = EditText(this).apply { this.hint = hint; inputType = type; setSingleLine(true) }

        status = TextView(this).apply { textSize = 16f; setPadding(0, pad / 2, 0, pad / 2) }
        host = field("PC address, e.g. 192.168.1.20", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        port = field("Port (default 8765)", InputType.TYPE_CLASS_NUMBER)
        secret = field("Pairing secret from the companion", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        connect = Button(this).apply { text = "Pair & connect"; isAllCaps = false; setOnClickListener { onConnect() } }
        test = Button(this).apply { text = "Send test notification to PC"; isAllCaps = false; setOnClickListener { onTest() } }
        disconnect = Button(this).apply { text = "Disconnect and forget this PC"; isAllCaps = false; setOnClickListener { onDisconnect() } }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(TextView(this@PcControlActivity).apply { text = "PC Control"; textSize = 22f })
            addView(TextView(this@PcControlActivity).apply {
                text = "Optional. Needs the JARVIS desktop companion running on your PC (see desktop-companion/README). " +
                    "Traffic is end-to-end encrypted with the pairing secret; only status, notifications and apps you approved on the PC are possible."
                setPadding(0, pad / 2, 0, pad / 2)
            })
            addView(status)
            addView(label("PC address")); addView(host)
            addView(label("Port")); addView(port)
            addView(label("Pairing secret (shown on the PC by `pair`)")); addView(secret)
            addView(connect); addView(test); addView(disconnect)
        }
        setContentView(ScrollView(this).apply {
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })

        host.setText(prefs.pcHost)
        port.setText(prefs.pcPort.toString())
        refreshState()
        if (prefs.isPcPaired()) checkSavedPairing()
    }

    private fun refreshState() {
        val paired = prefs.isPcPaired()
        test.isEnabled = paired
        disconnect.isEnabled = paired
        if (!paired) status.text = "Status: Not connected"
    }

    private fun busy(message: String) {
        status.text = "Status: $message"
        connect.isEnabled = false; test.isEnabled = false; disconnect.isEnabled = false
    }

    private fun done(message: String) {
        status.text = "Status: $message"
        connect.isEnabled = true
        refreshStateButtons()
    }

    private fun refreshStateButtons() {
        val paired = prefs.isPcPaired()
        test.isEnabled = paired
        disconnect.isEnabled = paired
    }

    private fun client(hostText: String, portNumber: Int, secretBytes: ByteArray) =
        PcLinkClient(hostText, portNumber, PcCrypto.deriveKey(secretBytes))

    private fun describe(r: PcResponse): String {
        val d = r.data
        return "Connected to ${d.optString("name", "PC")} (${d.optString("os", "unknown OS")})"
    }

    private fun onConnect() {
        val h = host.text.toString().trim()
        val p = port.text.toString().trim().toIntOrNull() ?: 8765
        PcEndpoint.validate(h, p)?.let { done("Not connected. $it"); return }
        val s = PcCrypto.parseSecret(secret.text.toString())
        if (s == null) { done("Not connected. The pairing secret should be the 43-character code printed by the companion."); return }
        busy("Connecting to $h:$p…")
        Thread {
            val r = client(h, p, s).request("status")
            runOnUiThread {
                if (r.ok) {
                    try {
                        prefs.pcHost = h; prefs.pcPort = p; prefs.pcSecret = secret.text.toString().trim()
                        secret.setText("")
                        done(describe(r))
                    } catch (e: Exception) {
                        done("Connected, but the secret could not be stored securely on this phone, so it was not saved.")
                    }
                } else {
                    done("Not connected. ${r.message}")
                }
            }
        }.start()
    }

    private fun savedClient(): PcLinkClient? {
        val s = PcCrypto.parseSecret(prefs.pcSecret) ?: return null
        return client(prefs.pcHost, prefs.pcPort, s)
    }

    private fun checkSavedPairing() {
        val c = savedClient() ?: run { status.text = "Status: Paired, but the saved secret is unreadable. Disconnect and pair again."; return }
        busy("Checking ${prefs.pcHost}…")
        Thread {
            val r = c.request("status")
            runOnUiThread { done(if (r.ok) describe(r) else "Paired with ${prefs.pcHost}, but not reachable now. ${r.message}") }
        }.start()
    }

    private fun onTest() {
        val c = savedClient() ?: return
        busy("Sending test notification…")
        Thread {
            val r = c.request("notify", JSONObject().put("title", "JARVIS").put("message", "Test notification from your phone."))
            runOnUiThread { done(if (r.ok) "Connected. Notification sent to the PC." else "Notification failed. ${r.message}") }
        }.start()
    }

    private fun onDisconnect() {
        prefs.clearPcPairing()
        secret.setText("")
        host.setText("")
        done("Not connected. This phone no longer has the pairing secret. Run `revoke` on the PC to invalidate it there too.")
    }
}
