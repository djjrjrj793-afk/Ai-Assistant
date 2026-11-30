package com.jarvis.assistant.ui.settings

import com.jarvis.assistant.security.DeveloperInfo
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.data.model.GeminiConstants
import com.jarvis.assistant.databinding.FragmentSettingsBinding
import com.jarvis.assistant.automation.security.TouchGuardManager
import com.jarvis.assistant.automation.driving.DrivingModeManager
import com.jarvis.assistant.automation.termux.TermuxBridgeManager
import com.jarvis.assistant.automation.wallpaper.JarvisLiveWallpaperService
import com.jarvis.assistant.ui.memory.MemoryActivity
import com.jarvis.assistant.ui.permission.PermissionActivity
import com.jarvis.assistant.ui.voice.VoiceEnrollmentActivity

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private val preferences by lazy { JarvisApp.instance.preferences }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)

        loadUserData()
        setupClickListeners()
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
            loadUserData()
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            binding.root.visibility = View.VISIBLE
            com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
            loadUserData()
        } else if (hidden && _binding != null) {
            binding.root.visibility = View.GONE
        }
    }

    private fun loadUserData() {
        val userName = preferences.userName.ifBlank { "Rehaan" }
        binding.tvProfileName.text = userName
        binding.tvProfileSubtitle.text = "JARVIS OPERATOR • PRIMARY USER"

        // Owner Voice Profile Status
        val hasVoiceProfile = preferences.hasOwnerVoiceProfile()
        if (hasVoiceProfile) {
            binding.tvOwnerVoiceBadge.text = "ACTIVE"
            binding.tvOwnerVoiceBadge.setTextColor(Color.parseColor("#10B981"))
            binding.tvOwnerVoiceBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.tvOwnerVoiceSubtitle.text = "Voice Profile Active • Only you can speak"

            binding.tvProfileVoiceStatus.text = "VOICE ENROLLED"
            binding.tvProfileVoiceStatus.setTextColor(Color.parseColor("#10B981"))
            binding.chipProfileVoiceStatus.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.ivProfileVoiceBadgeIcon.setImageResource(R.drawable.ic_verified_badge)
            binding.ivProfileVoiceBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#10B981"))
        } else {
            binding.tvOwnerVoiceBadge.text = "SETUP"
            binding.tvOwnerVoiceBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.tvOwnerVoiceBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.tvOwnerVoiceSubtitle.text = "Not enrolled • Tap to record voice profile"

            binding.tvProfileVoiceStatus.text = "ENROLL VOICE"
            binding.tvProfileVoiceStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.chipProfileVoiceStatus.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.ivProfileVoiceBadgeIcon.setImageResource(R.drawable.ic_settings_owner_voice)
            binding.ivProfileVoiceBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), R.color.accent_sapphire)
            )
        }

        // Language
        binding.tvCurrentLanguage.text = preferences.language

        // Persona & Voice
        val currentPersona = preferences.personality
        val currentVoice = preferences.voice
        binding.tvCurrentPersona.text = "$currentPersona • Voice: $currentVoice"
        binding.tvProfilePersonaChip.text = currentPersona.uppercase()

        // Silent Execution Mode
        binding.switchSilentMode.isChecked = preferences.isSilentExecutionMode

        // Model
        val modelDisplay = preferences.aiModel.removePrefix("models/")
        binding.tvCurrentModel.text = "$modelDisplay • Live WebSocket"

        // Theme
        binding.tvCurrentTheme.text = when (preferences.appTheme) {
            "dark" -> "Dark Theme"
            "red" -> "Red Theme"
            "sunset" -> "Sunset Theme"
            "custom" -> "Custom (${preferences.customThemeColor})"
            else -> "Light Theme"
        }

        // Section 4: Security & Advanced Automation
        binding.switchTouchGuard.isChecked = TouchGuardManager.isArmed
        binding.switchGodMode.isChecked = TouchGuardManager.isGodMode
        binding.switchDrivingMode.isChecked = DrivingModeManager.isDrivingMode
        val termuxInstalled = TermuxBridgeManager.isTermuxInstalled(requireContext())
        binding.tvTermuxBridgeStatus.text = if (termuxInstalled) "Termux installed & ready (Tap to test)" else "Termux not installed (Tap for details)"
    }

    private fun setupClickListeners() {
        // Profile Card -> Change Name
        binding.cardProfile.setOnClickListener {
            showEditNameDialog()
        }

        // Voice Status Chip on Profile Card -> Opens Voice Enrollment
        binding.chipProfileVoiceStatus.setOnClickListener {
            startActivity(Intent(requireContext(), VoiceEnrollmentActivity::class.java))
        }

        // Section 1: AI & Voice Intelligence
        binding.rowOwnerVoice.setOnClickListener {
            startActivity(Intent(requireContext(), VoiceEnrollmentActivity::class.java))
        }

        binding.rowLanguage.setOnClickListener {
            showLanguageDialog()
        }

        binding.rowPersonaVoice.setOnClickListener {
            startActivity(Intent(requireContext(), PersonaActivity::class.java))
        }

        binding.switchSilentMode.setOnCheckedChangeListener { _, isChecked ->
            preferences.isSilentExecutionMode = isChecked
            val msg = if (isChecked) "Silent Execution Mode Enabled" else "Silent Execution Mode Disabled"
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }

        // Section 2: System & Intelligence Data
        binding.rowApiConnection.setOnClickListener {
            startActivity(Intent(requireContext(), ApiConnectionActivity::class.java))
        }

        binding.rowMemory.setOnClickListener {
            startActivity(Intent(requireContext(), MemoryActivity::class.java))
        }

        binding.rowPermissions.setOnClickListener {
            startActivity(Intent(requireContext(), PermissionActivity::class.java))
        }

        binding.rowOverlayAvatars.setOnClickListener {
            startActivity(Intent(requireContext(), OverlayAvatarActivity::class.java))
        }

        binding.rowApplications.setOnClickListener {
            startActivity(Intent(requireContext(), HandsFreeActivity::class.java))
        }

        // Section 3: Appearance & Security
        binding.rowAppTheme.setOnClickListener {
            ThemeSelectionBottomSheet.newInstance().show(childFragmentManager, ThemeSelectionBottomSheet.TAG)
        }

        binding.rowPrivacyPolicy.setOnClickListener {
            startActivity(Intent(requireContext(), PrivacyShieldActivity::class.java))
        }

        binding.rowConnectors.setOnClickListener {
            startActivity(Intent(requireContext(), com.jarvis.assistant.ui.connectors.ConnectorsActivity::class.java))
        }

        binding.rowPcControl.setOnClickListener {
            startActivity(Intent(requireContext(), com.jarvis.assistant.pc.PcControlActivity::class.java))
        }

        binding.rowAppIdentity.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("JARVIS App Identity")
                .setMessage(com.jarvis.assistant.security.AppIdentityVerifier.report(requireContext()))
                .setPositiveButton("Close", null)
                .show()
        }

        // Section 4: Security & Automation (Maya Features)
        binding.switchTouchGuard.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                val res = TouchGuardManager.arm(requireContext(), binding.switchGodMode.isChecked) { alert ->
                    activity?.runOnUiThread {
                        Toast.makeText(context, alert, Toast.LENGTH_LONG).show()
                    }
                }
                Toast.makeText(requireContext(), res, Toast.LENGTH_SHORT).show()
            } else {
                val res = TouchGuardManager.disarm(requireContext())
                binding.switchGodMode.isChecked = false
                Toast.makeText(requireContext(), res, Toast.LENGTH_SHORT).show()
            }
        }

        binding.switchGodMode.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                binding.switchTouchGuard.isChecked = true
                val res = TouchGuardManager.arm(requireContext(), true) { alert ->
                    activity?.runOnUiThread {
                        Toast.makeText(context, alert, Toast.LENGTH_LONG).show()
                    }
                }
                Toast.makeText(requireContext(), "গড মোড সক্রিয়: সাইরেন জোরপূর্বক বাজবে!", Toast.LENGTH_SHORT).show()
            } else if (TouchGuardManager.isArmed) {
                TouchGuardManager.arm(requireContext(), false) { alert ->
                    activity?.runOnUiThread {
                        Toast.makeText(context, alert, Toast.LENGTH_LONG).show()
                    }
                }
                Toast.makeText(requireContext(), "গড মোড নিষ্ক্রিয় করা হয়েছে (সাধারণ টাচ গার্ড চালু)।", Toast.LENGTH_SHORT).show()
            }
        }

        binding.switchDrivingMode.setOnCheckedChangeListener { _, isChecked ->
            val res = if (isChecked) {
                DrivingModeManager.enable(requireContext())
            } else {
                DrivingModeManager.disable()
            }
            Toast.makeText(requireContext(), res, Toast.LENGTH_SHORT).show()
        }

        binding.rowTermuxBridge.setOnClickListener {
            val status = TermuxBridgeManager.getStatus(requireContext())
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Termux Linux Bridge")
                .setMessage("$status\n\nআপনি ভয়েস কমান্ডের মাধ্যমে টার্মাক্স কমান্ড বা স্ক্রিপ্ট চালাতে পারেন। উদাহরণ: 'টার্মাক্স রান করো ls -la'")
                .setPositiveButton("কমান্ড টেস্ট করুন") { _, _ ->
                    val out = TermuxBridgeManager.execute(requireContext(), "uname -a")
                    Toast.makeText(requireContext(), out, Toast.LENGTH_LONG).show()
                }
                .setNegativeButton("বন্ধ করুন", null)
                .show()
        }

        binding.rowLiveWallpaper.setOnClickListener {
            JarvisLiveWallpaperService.openWallpaperChooser(requireContext())
        }

        // Social Media Community Buttons
        binding.btnSocialTelegram.setOnClickListener {
            openUrl(DeveloperInfo.TELEGRAM_URL)
        }

        binding.btnSocialInstagram.setOnClickListener {
            openUrl(DeveloperInfo.INSTAGRAM_URL)
        }

        binding.btnSocialYoutube.setOnClickListener {
            openUrl(DeveloperInfo.YOUTUBE_URL)
        }

        binding.tvFooterCredit.setOnClickListener {
            openUrl(DeveloperInfo.TELEGRAM_URL)
        }
    }

    private fun showLanguageDialog() {
        val languages = GeminiConstants.SUPPORTED_LANGUAGES.toTypedArray()
        val currentIndex = languages.indexOfFirst { it.equals(preferences.language, ignoreCase = true) }.let { if (it >= 0) it else 0 }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Select Conversation Language")
            .setSingleChoiceItems(languages, currentIndex) { dialog, which ->
                val chosen = languages[which]
                preferences.language = chosen
                binding.tvCurrentLanguage.text = chosen
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showWakeWordDialog() {
        val ai = com.jarvis.assistant.util.AiName.parse(preferences.aiName)
        val wakeLine = if (ai.isCustom) {
            val fallback = if (ai.spokenNames.isEmpty() || preferences.keepJarvisWakeWord) " (plus 'Jarvis' as fallback)" else ""
            "• Wake Words: '${ai.displayName}', 'Hey ${ai.displayName}'$fallback"
        } else {
            "• Wake Words: 'Jarvis', 'Hey Jarvis'"
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Wake Words & Sensitivity")
            .setMessage("$wakeLine\n• Acoustic Trigger: Double Clap detection\n• Standby Mode: Low-power local Vosk offline engine\n\nThe offline engine is English-only and has a fixed vocabulary, so a custom name only wakes the phone if the engine can recognise it. Change the AI Name under Persona & Voice. When standby listening is active, ${ai.displayName} awakens upon hearing the wake word.")
            .setPositiveButton("Got It", null)
            .show()
    }

    private fun showAppAutomationDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Autonomous App Automation")
            .setMessage("Jarvis is integrated with your device capabilities:\n\n• WhatsApp: Hands-free messaging & calls\n• YouTube: Search and playback automation\n• Phone Controls: Flashlight, Volume, Brightness, Bluetooth\n• Apps & Tools: Launch, search, and manage apps via voice")
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showEditNameDialog() {
        val input = EditText(requireContext()).apply {
            setText(preferences.userName.ifBlank { "Rehaan" })
            setSelection(text.length)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Operator Name")
            .setMessage("Enter the name Jarvis should use to address you:")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotBlank()) {
                    preferences.userName = newName
                    loadUserData()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "Unable to open link", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
