package com.jarvis.assistant.ui.lens

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.background.JarvisConversationService
import com.jarvis.assistant.databinding.ActivityVisualLensBinding
import com.jarvis.assistant.vision.CameraStreamer
import com.jarvis.assistant.vision.GeminiVisionClient
import com.jarvis.assistant.vision.LensFocusMode
import com.jarvis.assistant.vision.VisionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class VisualLensActivity : AppCompatActivity() {

    private lateinit var binding: ActivityVisualLensBinding
    private var cameraStreamer: CameraStreamer? = null
    private val visionClient by lazy {
        GeminiVisionClient(apiKeyProvider = { JarvisApp.instance.preferences.apiKey })
    }

    private var currentMode = LensFocusMode.GENERAL
    private var isLiveStreamMode = false
    private var scanLineAnimator: ObjectAnimator? = null
    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var lastResultText: String = ""

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            setupCamera()
        } else {
            Toast.makeText(this, "Camera permission is required to use Visual Lens", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityVisualLensBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupTts()
        setupListeners()

        val initialModeStr = intent.getStringExtra("initial_mode")
        val initialMode = when (initialModeStr?.lowercase()) {
            "ocr" -> LensFocusMode.OCR_DOCUMENT
            "solve" -> LensFocusMode.EXPLAIN_SOLVE
            else -> LensFocusMode.GENERAL
        }
        selectMode(initialMode)
        if (initialModeStr.equals("live", ignoreCase = true)) {
            binding.root.post { toggleLiveStreamMode() }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            setupCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun setupCamera() {
        cameraStreamer = CameraStreamer(this, binding.cameraTextureView).apply {
            onStatusChanged = { status ->
                runOnUiThread {
                    binding.tvLensStatus.text = status
                }
            }
            onError = { error ->
                runOnUiThread {
                    Toast.makeText(this@VisualLensActivity, error, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun setupListeners() {
        binding.btnBack.setOnClickListener {
            finish()
        }

        binding.btnTorch.setOnClickListener {
            val isOn = cameraStreamer?.toggleTorch() ?: false
            binding.btnTorch.setImageResource(if (isOn) R.drawable.ic_flash_on else R.drawable.ic_flash_on)
            binding.btnTorch.setColorFilter(if (isOn) Color.parseColor("#F59E0B") else Color.WHITE)
        }

        binding.btnSwitchCamera.setOnClickListener {
            cameraStreamer?.switchCamera()
            val isFront = cameraStreamer?.isFrontCamera() ?: false
            binding.btnTorch.visibility = if (isFront) View.GONE else View.VISIBLE
        }

        // Mode Chips
        binding.chipInspect.setOnClickListener {
            isLiveStreamMode = false
            selectMode(LensFocusMode.GENERAL)
        }

        binding.chipOcr.setOnClickListener {
            isLiveStreamMode = false
            selectMode(LensFocusMode.OCR_DOCUMENT)
        }

        binding.chipExplain.setOnClickListener {
            isLiveStreamMode = false
            selectMode(LensFocusMode.EXPLAIN_SOLVE)
        }

        binding.chipLiveStream.setOnClickListener {
            toggleLiveStreamMode()
        }

        // Capture / Inspect Button
        binding.btnCapture.setOnClickListener {
            if (isLiveStreamMode) {
                toggleLiveStreamMode()
            } else {
                val customPrompt = binding.etCustomPrompt.text.toString().trim()
                performInspection(customPrompt.ifEmpty { null })
            }
        }

        // Custom Question Input
        binding.btnSendCustomPrompt.setOnClickListener {
            val prompt = binding.etCustomPrompt.text.toString().trim()
            if (prompt.isNotEmpty()) {
                hideKeyboard()
                performInspection(prompt)
            }
        }

        binding.etCustomPrompt.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                val prompt = binding.etCustomPrompt.text.toString().trim()
                if (prompt.isNotEmpty()) {
                    hideKeyboard()
                    performInspection(prompt)
                    true
                } else false
            } else false
        }

        // Result Card actions
        binding.btnDismissResult.setOnClickListener {
            stopSpeaking()
            binding.cardResult.visibility = View.GONE
        }

        binding.btnCopyResult.setOnClickListener {
            if (lastResultText.isNotBlank()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("JARVIS Visual Lens", lastResultText))
                Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnSpeakResult.setOnClickListener {
            if (tts?.isSpeaking == true) {
                stopSpeaking()
            } else {
                speakText(lastResultText)
            }
        }
    }

    private fun selectMode(mode: LensFocusMode) {
        currentMode = mode
        updateChipStyles()
        binding.tvLensStatus.text = when (mode) {
            LensFocusMode.GENERAL -> "Tap shutter to inspect scene"
            LensFocusMode.OBJECT_INSPECT -> "Point at object, device or product to inspect"
            LensFocusMode.OCR_DOCUMENT -> "Point at text or documents to read"
            LensFocusMode.EXPLAIN_SOLVE -> "Point at math, code or diagram to solve"
        }
        binding.etCustomPrompt.hint = when (mode) {
            LensFocusMode.GENERAL -> "Ask about what you see…"
            LensFocusMode.OBJECT_INSPECT -> "Ask about this item or model…"
            LensFocusMode.OCR_DOCUMENT -> "Optional: specify what to extract…"
            LensFocusMode.EXPLAIN_SOLVE -> "Optional: ask a specific question…"
        }
    }

    private fun updateChipStyles() {
        val selectedBg = R.drawable.bg_chip_selected
        val unselectedBg = R.drawable.bg_chip_unselected
        val activeColor = Color.WHITE
        val inactiveColor = Color.parseColor("#94A3B8")

        binding.chipInspect.apply {
            setBackgroundResource(if (!isLiveStreamMode && currentMode == LensFocusMode.GENERAL) selectedBg else unselectedBg)
            setTextColor(if (!isLiveStreamMode && currentMode == LensFocusMode.GENERAL) activeColor else inactiveColor)
        }
        binding.chipOcr.apply {
            setBackgroundResource(if (!isLiveStreamMode && currentMode == LensFocusMode.OCR_DOCUMENT) selectedBg else unselectedBg)
            setTextColor(if (!isLiveStreamMode && currentMode == LensFocusMode.OCR_DOCUMENT) activeColor else inactiveColor)
        }
        binding.chipExplain.apply {
            setBackgroundResource(if (!isLiveStreamMode && currentMode == LensFocusMode.EXPLAIN_SOLVE) selectedBg else unselectedBg)
            setTextColor(if (!isLiveStreamMode && currentMode == LensFocusMode.EXPLAIN_SOLVE) activeColor else inactiveColor)
        }
        binding.chipLiveStream.apply {
            setBackgroundResource(if (isLiveStreamMode) selectedBg else unselectedBg)
            setTextColor(if (isLiveStreamMode) activeColor else inactiveColor)
        }
    }

    private fun toggleLiveStreamMode() {
        val streamer = cameraStreamer ?: return
        if (isLiveStreamMode) {
            // Stop streaming
            isLiveStreamMode = false
            streamer.stopStreaming()
            JarvisConversationService.isCameraStreaming = false
            stopScanLine()
            binding.dotLiveStatus.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#22D3EE"))
            binding.tvLensStatus.text = "Live Stream Stopped"
            selectMode(currentMode)
        } else {
            // Check if conversation service is running
            if (!JarvisConversationService.isServiceRunning()) {
                Toast.makeText(this, "Start JARVIS voice session from Home first to use Live Audio Lens.", Toast.LENGTH_LONG).show()
                return
            }

            isLiveStreamMode = true
            updateChipStyles()
            startScanLine()
            binding.dotLiveStatus.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#10B981"))
            binding.tvLensStatus.text = "Streaming camera live to JARVIS..."

            JarvisConversationService.isCameraStreaming = true
            streamer.startStreaming(intervalMs = 1000L) { jpeg ->
                JarvisConversationService.sendCameraFrame(jpeg)
            }
        }
    }

    private fun performInspection(prompt: String?) {
        val streamer = cameraStreamer ?: return
        val jpeg = streamer.captureCurrentFrameJpeg(quality = 85, maxDimension = 1280)
        if (jpeg == null) {
            Toast.makeText(this, "Could not capture viewfinder frame", Toast.LENGTH_SHORT).show()
            return
        }

        binding.cardResult.visibility = View.GONE
        binding.layoutAnalyzingStatus.visibility = View.VISIBLE
        binding.tvAnalyzingMessage.text = when (currentMode) {
            LensFocusMode.OCR_DOCUMENT -> "Extracting text with Gemini…"
            LensFocusMode.EXPLAIN_SOLVE -> "Solving problem with Gemini…"
            LensFocusMode.OBJECT_INSPECT -> "Identifying object with Gemini…"
            LensFocusMode.GENERAL -> "Analyzing scene with Gemini…"
        }
        startScanLine()

        lifecycleScope.launch {
            val result = visionClient.analyzeImage(jpeg, prompt, currentMode)
            withContext(Dispatchers.Main) {
                stopScanLine()
                binding.layoutAnalyzingStatus.visibility = View.GONE
                when (result) {
                    is VisionResult.Success -> {
                        lastResultText = result.text
                        binding.tvResultHeader.text = "${result.focusMode.title.uppercase()} • ${result.durationMs}ms"
                        binding.tvResultContent.text = result.text
                        binding.cardResult.visibility = View.VISIBLE
                        speakText(result.text)
                    }
                    is VisionResult.Error -> {
                        Toast.makeText(this@VisualLensActivity, result.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun startScanLine() {
        binding.viewScanLine.visibility = View.VISIBLE
        scanLineAnimator?.cancel()
        val height = binding.layoutReticle.height.toFloat().takeIf { it > 0 } ?: 260f
        scanLineAnimator = ObjectAnimator.ofFloat(binding.viewScanLine, "translationY", 0f, height).apply {
            duration = 1400
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
    }

    private fun stopScanLine() {
        scanLineAnimator?.cancel()
        scanLineAnimator = null
        binding.viewScanLine.visibility = View.GONE
    }

    private fun setupTts() {
        tts = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                isTtsReady = true
            }
        }
    }

    private fun speakText(text: String) {
        if (!isTtsReady || text.isBlank()) return
        tts?.speak(text.take(600), TextToSpeech.QUEUE_FLUSH, null, "visual_lens_utterance")
    }

    private fun stopSpeaking() {
        if (tts?.isSpeaking == true) {
            tts?.stop()
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etCustomPrompt.windowToken, 0)
    }

    override fun onResume() {
        super.onResume()
        cameraStreamer?.openCamera()
    }

    override fun onPause() {
        super.onPause()
        if (isLiveStreamMode) {
            toggleLiveStreamMode()
        }
        cameraStreamer?.closeCamera()
        stopSpeaking()
        stopScanLine()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraStreamer?.closeCamera()
        tts?.shutdown()
        tts = null
    }
}
