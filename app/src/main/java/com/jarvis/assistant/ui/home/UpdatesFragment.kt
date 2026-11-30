package com.jarvis.assistant.ui.home

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.automation.notifications.IncomingChatMessage
import com.jarvis.assistant.automation.notifications.NotificationMessageStore
import com.jarvis.assistant.databinding.FragmentUpdatesBinding
import com.jarvis.assistant.util.PermissionHelper
import com.jarvis.assistant.util.ThemeManager
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UpdatesFragment : Fragment() {

    private var _binding: FragmentUpdatesBinding? = null
    private val binding get() = _binding!!

    private var currentFilterApp: String? = null // null means "All"
    private var cachedMessages: List<IncomingChatMessage> = emptyList()

    private val supportedApps = listOf(
        "WhatsApp",
        "Telegram",
        "IMO",
        "Messenger",
        "Instagram",
        "Messages"
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentUpdatesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        ThemeManager.applyDynamicBackground(binding.root)

        setupActions()
        setupVoiceSettingsCard()
        setupCategoryChips()
        observeMessages()
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            ThemeManager.applyDynamicBackground(binding.root)
            checkNotificationPermission()
            setupVoiceSettingsCard()
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            binding.root.visibility = View.VISIBLE
            ThemeManager.applyDynamicBackground(binding.root)
            checkNotificationPermission()
            setupVoiceSettingsCard()
        } else if (hidden && _binding != null) {
            binding.root.visibility = View.GONE
        }
    }

    private fun setupActions() {
        binding.btnClearAllUpdates.setOnClickListener {
            NotificationMessageStore.clearAllMessages()
        }

        binding.btnToggleVoiceSettings.setOnClickListener {
            val isVisible = binding.cardVoiceSettings.visibility == View.VISIBLE
            binding.cardVoiceSettings.visibility = if (isVisible) View.GONE else View.VISIBLE
        }

        binding.btnGrantNotificationPermission.setOnClickListener {
            PermissionHelper.openNotificationListenerSettings(requireContext())
        }

        checkNotificationPermission()
    }

    private fun checkNotificationPermission() {
        val hasPermission = PermissionHelper.hasNotificationListenerPermission(requireContext())
        binding.cardPermissionWarning.visibility = if (hasPermission) View.GONE else View.VISIBLE
    }

    private fun setupVoiceSettingsCard() {
        val container = binding.layoutAppSwitches
        container.removeAllViews()
        val prefs = (requireActivity().application as? JarvisApp)?.preferences ?: return
        val ctx = requireContext()

        supportedApps.forEach { appName ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(6)
                    bottomMargin = dp(6)
                }
            }

            val icon = TextView(ctx).apply {
                text = getAppEmoji(appName)
                textSize = 16f
                setPadding(0, 0, dp(10), 0)
            }
            row.addView(icon)

            val textContainer = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val title = TextView(ctx).apply {
                text = appName
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(themeColor(R.attr.themeTextPrimary))
            }
            textContainer.addView(title)

            val statusText = TextView(ctx).apply {
                textSize = 11f
                val enabled = prefs.isAppAnnouncementEnabled(appName)
                text = if (enabled) "মেসেজ আসলে মুখে বলবে (Speaking ON)" else "নিঃশব্দ (Muted / Off)"
                setTextColor(if (enabled) 0xFF22C55E.toInt() else themeColor(R.attr.themeTextMuted))
            }
            textContainer.addView(statusText)
            row.addView(textContainer)

            val toggle = Switch(ctx).apply {
                isChecked = prefs.isAppAnnouncementEnabled(appName)
                setOnCheckedChangeListener { _, isChecked ->
                    prefs.setAppAnnouncementEnabled(appName, isChecked)
                    statusText.text = if (isChecked) "মেসেজ আসলে মুখে বলবে (Speaking ON)" else "নিঃশব্দ (Muted / Off)"
                    statusText.setTextColor(if (isChecked) 0xFF22C55E.toInt() else themeColor(R.attr.themeTextMuted))
                }
            }
            row.addView(toggle)

            container.addView(row)
        }
    }

    private fun setupCategoryChips() {
        val chipContainer = binding.layoutCategoryChips
        chipContainer.removeAllViews()
        val ctx = requireContext()

        val categories = listOf("All" to "All (সব)") + supportedApps.map { it to it }

        categories.forEach { (appKey, label) ->
            val isSelected = (currentFilterApp == null && appKey == "All") || (currentFilterApp == appKey)
            val chip = TextView(ctx).apply {
                text = label
                textSize = 12f
                setTypeface(typeface, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(8)
                }

                if (isSelected) {
                    setTextColor(themeColor(R.attr.themeAccent))
                    background = ContextCompat.getDrawable(ctx, R.drawable.bg_chip_selected)
                } else {
                    setTextColor(themeColor(R.attr.themeTextPrimary))
                    background = ContextCompat.getDrawable(ctx, R.drawable.bg_chip_unselected)
                }

                setOnClickListener {
                    currentFilterApp = if (appKey == "All") null else appKey
                    setupCategoryChips()
                    filterAndRenderMessages()
                }
            }
            chipContainer.addView(chip)
        }
    }

    private fun observeMessages() {
        viewLifecycleOwner.lifecycleScope.launch {
            NotificationMessageStore.messagesFlow.collectLatest { messages ->
                cachedMessages = messages
                filterAndRenderMessages()
            }
        }
    }

    private fun filterAndRenderMessages() {
        val filtered = if (currentFilterApp.isNullOrBlank()) {
            cachedMessages
        } else {
            cachedMessages.filter { it.appName.equals(currentFilterApp, ignoreCase = true) }
        }

        val list = binding.updatesList
        list.removeAllViews()

        if (filtered.isEmpty()) {
            binding.layoutEmptyUpdates.visibility = View.VISIBLE
            val appLabel = currentFilterApp ?: "Inbox"
            binding.tvEmptyTitle.text = if (currentFilterApp != null) "No $appLabel Messages" else "No Messages Yet"
            binding.tvEmptySubtitle.text = if (currentFilterApp != null) {
                "Incoming messages from $appLabel will appear here."
            } else {
                "Incoming messages from WhatsApp, Telegram, IMO, Messenger and SMS will appear here."
            }
            binding.tvUpdatesSubtitle.text = if (currentFilterApp != null) "0 messages in $appLabel" else "No incoming messages yet"
            return
        }

        binding.layoutEmptyUpdates.visibility = View.GONE
        val repliedCount = filtered.count { it.isReplied }
        val categoryLabel = currentFilterApp ?: "All"
        binding.tvUpdatesSubtitle.text = "$categoryLabel: ${filtered.size} message${if (filtered.size > 1) "s" else ""} • $repliedCount replied"

        filtered.forEach { msg ->
            list.addView(createMessageCard(msg))
        }
    }

    private fun createMessageCard(msg: IncomingChatMessage): View {
        val ctx = requireContext()
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_jarvis_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
        }

        // Header Row: App Badge | Sender Name | Time | Delete Button
        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // App Badge with app icon
        val appBadge = TextView(ctx).apply {
            text = "${getAppEmoji(msg.appName)} ${msg.appName}"
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getAppColor(msg.appName))
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_jarvis_chip)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        headerRow.addView(appBadge)

        // Sender Name
        val senderView = TextView(ctx).apply {
            text = msg.sender
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(themeColor(R.attr.themeTextPrimary))
            setPadding(dp(8), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(senderView)

        // Time
        val timeView = TextView(ctx).apply {
            text = formatRelativeTime(msg.timestamp)
            textSize = 11f
            setTextColor(themeColor(R.attr.themeTextMuted))
            setPadding(dp(4), 0, dp(6), 0)
        }
        headerRow.addView(timeView)

        // Individual Delete button
        val deleteBtn = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(themeColor(R.attr.themeTextMuted))
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            setOnClickListener {
                NotificationMessageStore.removeMessage(msg.id)
            }
        }
        headerRow.addView(deleteBtn)

        card.addView(headerRow)

        // Message text
        val messageBody = TextView(ctx).apply {
            text = msg.text
            textSize = 14f
            setTextColor(themeColor(R.attr.themeTextPrimary))
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextIsSelectable(true)
            setPadding(0, dp(8), 0, dp(4))
        }
        card.addView(messageBody)

        // Sent Voice Reply box (if available) - "কি রিপ্লাই দিয়েছে সেইটাও দেখা যেন যায়"
        if (msg.isReplied && !msg.replySentText.isNullOrBlank()) {
            val replyBox = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(ctx, R.drawable.bg_badge_action)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(8)
                }
            }

            val replyHeader = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val verifiedIcon = ImageView(ctx).apply {
                setImageResource(R.drawable.ic_verified_badge)
                setColorFilter(0xFF22C55E.toInt())
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(14))
            }
            replyHeader.addView(verifiedIcon)

            val replyLabel = TextView(ctx).apply {
                text = "  Sent Voice Reply (পাঠানো রিপ্লাই)"
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(0xFF22C55E.toInt())
            }
            replyHeader.addView(replyLabel)

            replyBox.addView(replyHeader)

            val replyText = TextView(ctx).apply {
                text = "\"${msg.replySentText}\""
                textSize = 13f
                setTypeface(typeface, Typeface.ITALIC)
                setTextColor(themeColor(R.attr.themeTextPrimary))
                setPadding(0, dp(4), 0, 0)
                setTextIsSelectable(true)
            }
            replyBox.addView(replyText)

            if (msg.repliedAtMs != null) {
                val repliedTime = TextView(ctx).apply {
                    text = "Delivered " + formatRelativeTime(msg.repliedAtMs!!)
                    textSize = 10f
                    setTextColor(themeColor(R.attr.themeTextMuted))
                    setPadding(0, dp(2), 0, 0)
                }
                replyBox.addView(repliedTime)
            }

            card.addView(replyBox)
        } else {
            // Footnote row: Status and Reply status
            val footnoteRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(4)
                }
            }

            val statusFootnote = TextView(ctx).apply {
                text = if (!msg.isRead) "• Unread" else "• Read"
                textSize = 11f
                setTextColor(if (!msg.isRead) themeColor(R.attr.themeAccent) else themeColor(R.attr.themeTextMuted))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            footnoteRow.addView(statusFootnote)

            if (msg.replyAction != null && msg.replyRemoteInput != null) {
                val canReplyBadge = TextView(ctx).apply {
                    text = "Voice Reply Supported 🎙️"
                    textSize = 10f
                    setTextColor(themeColor(R.attr.themeTextMuted))
                }
                footnoteRow.addView(canReplyBadge)
            }

            card.addView(footnoteRow)
        }

        return card
    }

    private fun getAppEmoji(appName: String): String {
        return when (appName.lowercase(Locale.ROOT)) {
            "whatsapp", "whatsapp business" -> "💬"
            "telegram" -> "✈️"
            "imo" -> "📞"
            "messenger" -> "⚡"
            "instagram" -> "📷"
            "messages", "sms" -> "✉️"
            else -> "📱"
        }
    }

    private fun getAppColor(appName: String): Int {
        return when (appName.lowercase(Locale.ROOT)) {
            "whatsapp", "whatsapp business" -> 0xFF25D366.toInt()
            "telegram" -> 0xFF0088CC.toInt()
            "imo" -> 0xFF00B2FF.toInt()
            "messenger" -> 0xFF0084FF.toInt()
            "instagram" -> 0xFFE1306C.toInt()
            "messages", "sms" -> 0xFFF59E0B.toInt()
            else -> themeColor(R.attr.themeAccent)
        }
    }

    private fun formatRelativeTime(timestamp: Long): String {
        val now = System.currentTimeMillis()
        val diff = now - timestamp
        return when {
            diff < 45_000L -> "Just now"
            diff < 3600_000L -> "${diff / 60_000L}m ago"
            diff < 86400_000L -> "${diff / 3600_000L}h ago"
            else -> SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(timestamp))
        }
    }

    private fun themeColor(attribute: Int): Int {
        val value = TypedValue()
        requireContext().theme.resolveAttribute(attribute, value, true)
        return value.data
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
