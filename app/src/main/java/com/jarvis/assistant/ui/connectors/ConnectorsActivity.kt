package com.jarvis.assistant.ui.connectors

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jarvis.assistant.connectors.AuthKind
import com.jarvis.assistant.connectors.ConnectorCatalog
import com.jarvis.assistant.connectors.ConnectorFlow
import com.jarvis.assistant.connectors.ConnectorInput
import com.jarvis.assistant.connectors.ConnectorSpec
import com.jarvis.assistant.connectors.ConnectorStatus
import com.jarvis.assistant.connectors.ConnectorStore
import com.jarvis.assistant.connectors.ConnectorVerifier
import com.jarvis.assistant.connectors.EncryptedSecretStorage
import com.jarvis.assistant.connectors.OkHttpExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * Connectors directory. A connector shows "Connected" only after a real request to the service succeeded with the
 * stored credential (see [ConnectorStore]); everything else is labelled honestly.
 */
class ConnectorsActivity : AppCompatActivity() {

    private sealed class Row {
        data class Header(val label: String) : Row()
        data class Item(val spec: ConnectorSpec, val status: ConnectorStatus, val testing: Boolean) : Row()
    }

    private enum class Filter { ALL, CONNECTED, NOT_CONNECTED }

    private val bg = Color.parseColor("#000000")
    private val card = Color.parseColor("#121216")
    private val red = Color.parseColor("#E5252A")
    private val muted = Color.parseColor("#9A9AA5")

    private var store: ConnectorStore? = null
    private val verifier = ConnectorVerifier(OkHttpExecutor())
    private val testing = HashSet<String>()
    private var filter = Filter.ALL
    private var query = ""

    private lateinit var subtitle: TextView
    private lateinit var list: RecyclerView
    private lateinit var empty: TextView
    private val adapter = RowAdapter()
    private val chips = HashMap<Filter, TextView>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int, strokeColor: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = EncryptedSecretStorage.create(this)?.let { ConnectorStore(it) }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = bg
        window.navigationBarColor = bg

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = false

        // Header
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(8)) }
        val back = TextView(this).apply {
            text = "\u2190"; textSize = 24f; setTextColor(Color.WHITE); setPadding(0, 0, dp(16), 0)
            contentDescription = "Back"; setOnClickListener { finish() }
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply { text = "Connectors"; textSize = 22f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD) })
        subtitle = TextView(this).apply { textSize = 13f; setTextColor(muted) }
        titles.addView(subtitle)
        header.addView(back); header.addView(titles)
        root.addView(header)

        // Search
        val search = EditText(this).apply {
            hint = "Search connectors..."; setHintTextColor(muted); setTextColor(Color.WHITE); textSize = 15f
            background = rounded(card, 14); setPadding(dp(16), dp(12), dp(16), dp(12)); inputType = InputType.TYPE_CLASS_TEXT
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty().trim(); refresh() }
            })
        }
        root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(16), dp(4), dp(16), dp(8)) })

        // Filter chips
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), 0, dp(16), dp(8)) }
        listOf(Filter.ALL to "All", Filter.CONNECTED to "Connected", Filter.NOT_CONNECTED to "Not Connected").forEach { (f, label) ->
            val chip = TextView(this).apply {
                text = label; textSize = 13f; setPadding(dp(16), dp(8), dp(16), dp(8))
                setOnClickListener { filter = f; refresh() }
            }
            chips[f] = chip
            chipRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
        root.addView(chipRow)

        if (store == null) {
            root.addView(TextView(this).apply {
                text = "Secure storage is unavailable on this device, so API keys cannot be saved. Nothing is stored in plain text."
                setTextColor(Color.parseColor("#FF8A80")); textSize = 13f; setPadding(dp(16), dp(4), dp(16), dp(8))
            })
        }

        empty = TextView(this).apply { text = "No connectors match."; setTextColor(muted); gravity = Gravity.CENTER; visibility = View.GONE; setPadding(0, dp(32), 0, 0) }
        list = RecyclerView(this).apply { layoutManager = LinearLayoutManager(this@ConnectorsActivity); adapter = this@ConnectorsActivity.adapter; clipToPadding = false; setPadding(dp(16), 0, dp(16), dp(24)) }
        root.addView(empty)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        refresh()
    }

    private fun statusOf(spec: ConnectorSpec): ConnectorStatus = store?.status(spec) ?: (if (spec.auth == AuthKind.OAUTH_REQUIRED) ConnectorStatus.OAuthRequired else ConnectorStatus.NotConfigured)

    private fun refresh() {
        val all = ConnectorCatalog.all
        subtitle.text = "${store?.connectedCount(all) ?: 0} of ${all.size} connected"
        chips.forEach { (f, chip) ->
            val selected = f == filter
            chip.background = rounded(if (selected) red else card, 20)
            chip.setTextColor(if (selected) Color.WHITE else Color.parseColor("#C8C8D0"))
        }
        val rows = ArrayList<Row>()
        com.jarvis.assistant.connectors.ConnectorCategory.values().forEach { category ->
            val items = all.filter { it.category == category }.filter { spec ->
                val status = statusOf(spec)
                val matchesFilter = when (filter) {
                    Filter.ALL -> true
                    Filter.CONNECTED -> status.isConnected
                    Filter.NOT_CONNECTED -> !status.isConnected
                }
                matchesFilter && (query.isEmpty() || spec.name.contains(query, true) || spec.description.contains(query, true))
            }
            if (items.isNotEmpty()) {
                rows.add(Row.Header(category.label))
                items.forEach { rows.add(Row.Item(it, statusOf(it), it.id in testing)) }
            }
        }
        adapter.submit(rows)
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showDetails(spec: ConnectorSpec) {
        val s = store
        val status = statusOf(spec)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(4)) }
        fun label(text: String, color: Int = muted, size: Float = 13f) = TextView(this).apply { this.text = text; setTextColor(color); textSize = size; setPadding(0, 0, 0, dp(8)) }

        box.addView(label(spec.description, Color.WHITE, 14f))
        spec.usedBy?.let { box.addView(label("Used by JARVIS: $it")) }
        spec.note?.let { box.addView(label(it)) }
        val statusLine = when (status) {
            is ConnectorStatus.Connected -> "Verified ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(status.verifiedAtMs))}"
            is ConnectorStatus.Failed -> "Last check failed: ${status.reason}"
            ConnectorStatus.SavedUnverified -> "A credential is saved but has not been verified."
            ConnectorStatus.NotConfigured -> "Not connected."
            ConnectorStatus.OAuthRequired -> "Requires OAuth setup that is not available in this app."
        }
        box.addView(label(statusLine, if (status.isConnected) Color.parseColor("#35D07F") else muted))

        if (spec.auth == AuthKind.OAUTH_REQUIRED) {
            AlertDialog.Builder(this).setTitle(spec.name).setView(box).setPositiveButton("OK", null).show()
            return
        }
        if (s == null) {
            box.addView(label("Secure storage is unavailable, so a key cannot be saved.", Color.parseColor("#FF8A80")))
            AlertDialog.Builder(this).setTitle(spec.name).setView(box).setPositiveButton("OK", null).show()
            return
        }

        fun input(hint: String, secret: Boolean) = EditText(this).apply {
            this.hint = hint; setHintTextColor(muted); setTextColor(Color.WHITE); textSize = 15f
            background = rounded(Color.parseColor("#1B1B21"), 12); setPadding(dp(14), dp(10), dp(14), dp(10))
            inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val urlField = if (spec.auth == AuthKind.SECRET_AND_URL) input("Server address, e.g. https://homeassistant.local:8123", false).also {
            it.setText(s.baseUrl(spec.id).orEmpty()); box.addView(it)
        } else null
        val secretField = input(
            if (status == ConnectorStatus.NotConfigured) spec.secretLabel else "Saved (${ConnectorInput.mask(s.secret(spec.id))}) - paste a new one to replace",
            true
        )
        box.addView(secretField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        val builder = AlertDialog.Builder(this).setTitle(spec.name).setView(box)
            .setPositiveButton(if (spec.canVerify) "Save & test" else "Save", null)
            .setNegativeButton("Cancel", null)
        if (status != ConnectorStatus.NotConfigured) builder.setNeutralButton("Remove") { _, _ -> s.remove(spec.id); refresh(); toast("${spec.name} removed.") }
        val dialog = builder.create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typed = secretField.text.toString().trim()
            val url = urlField?.text?.toString()
            val saved = when {
                typed.isNotEmpty() -> s.save(spec, typed, url)
                status != ConnectorStatus.NotConfigured && s.secret(spec.id) != null -> s.save(spec, s.secret(spec.id)!!, url ?: s.baseUrl(spec.id))
                else -> "Paste a key first."
            }
            if (saved != null) { toast(saved); return@setOnClickListener }
            dialog.dismiss()
            if (spec.canVerify) runTest(spec) else toast(ConnectorFlow.apply(s, spec, com.jarvis.assistant.connectors.VerifyResult.NotVerifiable))
            refresh()
        }
    }

    private fun runTest(spec: ConnectorSpec) {
        val s = store ?: return
        if (!testing.add(spec.id)) { toast("Already testing ${spec.name}."); return }
        val secret = s.secret(spec.id) ?: run { testing.remove(spec.id); return }
        val url = s.baseUrl(spec.id)
        refresh()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { verifier.verify(spec, secret, url) }
            val message = ConnectorFlow.apply(s, spec, result)
            testing.remove(spec.id)
            refresh()
            toast(message)
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private inner class RowAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<Row> = emptyList()
        fun submit(new: List<Row>) { rows = new; notifyDataSetChanged() }
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = if (viewType == 0) TextView(parent.context).apply {
                setTextColor(muted); textSize = 13f; setPadding(dp(4), dp(16), 0, dp(8)); layoutParams = RecyclerView.LayoutParams(-1, -2)
            } else LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = rounded(card, 16)
                setPadding(dp(14), dp(14), dp(14), dp(14)); layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            }
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Header -> (holder.itemView as TextView).text = row.label
                is Row.Item -> bindItem(holder.itemView as LinearLayout, row)
            }
        }

        private fun bindItem(view: LinearLayout, row: Row.Item) {
            view.removeAllViews()
            val avatar = TextView(view.context).apply {
                text = row.spec.name.first().toString(); setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
                setTypeface(null, Typeface.BOLD); background = rounded(Color.parseColor("#22222A"), 24)
            }
            view.addView(avatar, LinearLayout.LayoutParams(dp(44), dp(44)))
            val text = LinearLayout(view.context).apply { orientation = LinearLayout.VERTICAL }
            text.addView(TextView(view.context).apply { this.text = row.spec.name; setTextColor(Color.WHITE); textSize = 16f; setTypeface(null, Typeface.BOLD) })
            text.addView(TextView(view.context).apply { this.text = row.spec.description; setTextColor(muted); textSize = 12f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            view.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12); marginEnd = dp(8) })
            val (label, color) = when {
                row.testing -> "Testing..." to Color.parseColor("#C8C8D0")
                row.status is ConnectorStatus.Connected -> "Connected" to Color.parseColor("#35D07F")
                row.status is ConnectorStatus.SavedUnverified -> "Saved, unverified" to Color.parseColor("#E0A030")
                row.status is ConnectorStatus.Failed -> "Check failed" to Color.parseColor("#FF6B6B")
                row.status is ConnectorStatus.OAuthRequired -> "Setup required" to muted
                else -> "Not connected" to muted
            }
            view.addView(TextView(view.context).apply {
                this.text = label; setTextColor(color); textSize = 11f; setPadding(dp(10), dp(5), dp(10), dp(5)); background = rounded(Color.parseColor("#1F1F26"), 12)
            })
            view.setOnClickListener { showDetails(row.spec) }
        }
    }
}
