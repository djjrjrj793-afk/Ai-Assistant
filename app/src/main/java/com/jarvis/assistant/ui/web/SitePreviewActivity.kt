package com.jarvis.assistant.ui.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.jarvis.assistant.web.SiteSanitizer
import com.jarvis.assistant.web.SiteStore
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Local preview + editor for a generated page: Preview / Edit source / Save / Export.
 *
 * The page may run its own inline JavaScript, but only inside a sandbox: network loads are blocked (and
 * every request except data:/about: is refused), file and content access are off, there is no native
 * JavaScript bridge, and the page cannot navigate away or open windows.
 */
class SitePreviewActivity : Activity() {

    private lateinit var store: SiteStore
    private lateinit var slug: String
    private lateinit var page: File
    private lateinit var web: WebView
    private lateinit var editor: EditText
    private var editing = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SiteStore(siteRoot(this))
        slug = intent.getStringExtra(EXTRA_SLUG).orEmpty()
        val file = store.resolve(slug)
        if (file == null) {
            Toast.makeText(this, "That website is no longer available.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        page = file

        web = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true            // page's own inline scripts only; see class doc
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.domStorageEnabled = false
            settings.databaseEnabled = false
            settings.setGeolocationEnabled(false)
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            webViewClient = object : WebViewClient() {
                // Only in-page anchors are allowed; every other navigation is refused.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !request.url.toString().startsWith("about:blank#")

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val scheme = request.url.scheme ?: ""
                    if (scheme == "data" || scheme == "about") return null
                    return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    Toast.makeText(this@SitePreviewActivity, "The preview crashed and was closed.", Toast.LENGTH_SHORT).show()
                    finish()
                    return true
                }
            }
        }
        editor = EditText(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setHorizontallyScrolling(true)
            visibility = View.GONE
        }

        fun button(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button("Preview") { showPreview() })
            addView(button("Edit") { showEditor() })
            addView(button("Save") { save() })
            addView(button("Export") { export() })
        }
        val content = FrameLayout(this).apply {
            addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(editor, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            fitsSystemWindows = true
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        })
        loadPreview(page.readText(Charsets.UTF_8))
    }

    private fun loadPreview(html: String) {
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    }

    private fun showPreview() {
        editing = false
        editor.visibility = View.GONE
        web.visibility = View.VISIBLE
        val source = editor.text.toString().ifBlank { page.readText(Charsets.UTF_8) }
        // Same sanitizer and CSP that Save applies, so the preview shows what would actually be stored
        // (and unsaved edits never render raw in the WebView).
        loadPreview(SiteSanitizer.toDocument("Preview", source))
    }

    private fun showEditor() {
        editing = true
        editor.setText(page.readText(Charsets.UTF_8))
        web.visibility = View.GONE
        editor.visibility = View.VISIBLE
    }

    private fun save() {
        if (!editing) { Toast.makeText(this, "Nothing to save. Tap Edit to change the source.", Toast.LENGTH_SHORT).show(); return }
        try {
            val saved = store.update(slug, editor.text.toString())
            if (saved == null) { Toast.makeText(this, "Could not save: the page no longer exists.", Toast.LENGTH_LONG).show(); return }
            editor.setText(page.readText(Charsets.UTF_8)) // show the sanitized version that was actually stored
            Toast.makeText(this, "Saved (unsafe parts, if any, were removed).", Toast.LENGTH_SHORT).show()
        } catch (e: IllegalArgumentException) {
            Toast.makeText(this, "Not saved: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun export() {
        if (editing) { Toast.makeText(this, "Save your edits first, then export.", Toast.LENGTH_SHORT).show(); return }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/html"
            putExtra(Intent.EXTRA_TITLE, "$slug.html")
        }
        try { startActivityForResult(intent, REQUEST_EXPORT) }
        catch (_: Exception) { Toast.makeText(this, "No file picker is available to export to.", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_EXPORT) return
        val uri: Uri = data?.data ?: run {
            if (resultCode != RESULT_OK) Toast.makeText(this, "Export cancelled.", Toast.LENGTH_SHORT).show()
            return
        }
        val message = try {
            contentResolver.openOutputStream(uri, "wt")?.use { it.write(page.readBytes()) }
                ?: throw java.io.IOException("no stream")
            "Exported."
        } catch (e: Exception) {
            "Export failed: ${e.javaClass.simpleName}"
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        if (::web.isInitialized) { (web.parent as? ViewGroup)?.removeView(web); web.destroy() }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SLUG = "slug"
        private const val REQUEST_EXPORT = 4011
        fun siteRoot(context: android.content.Context): File = File(context.filesDir, "sites")
    }
}
