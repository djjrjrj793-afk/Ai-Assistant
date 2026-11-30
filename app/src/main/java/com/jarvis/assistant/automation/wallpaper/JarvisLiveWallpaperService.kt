package com.jarvis.assistant.automation.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.jarvis.assistant.ui.home.MainActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

class JarvisLiveWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine {
        return JarvisWallpaperEngine()
    }

    private inner class JarvisWallpaperEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private var angle1 = 0f
        private var angle2 = 0f
        private var pulse = 0f
        private var pulseDir = 1f
        private var lastTouchTime = 0L

        private val bgPaint = Paint().apply { color = Color.parseColor("#090D16") }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
            style = Paint.Style.FILL
        }
        private val ringPaint1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        private val ringPaint2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#10B981")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 34f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 22f
            textAlign = Paint.Align.CENTER
        }

        private val drawRunner = Runnable { drawFrame() }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                handler.post(drawRunner)
            } else {
                handler.removeCallbacks(drawRunner)
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder?) {
            super.onSurfaceDestroyed(holder)
            visible = false
            handler.removeCallbacks(drawRunner)
        }

        override fun onTouchEvent(event: MotionEvent?) {
            if (event?.action == MotionEvent.ACTION_DOWN) {
                val now = System.currentTimeMillis()
                if (now - lastTouchTime < 400L) {
                    // Double-tap launches JARVIS!
                    val intent = Intent(applicationContext, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    startActivity(intent)
                }
                lastTouchTime = now
            }
            super.onTouchEvent(event)
        }

        private fun drawFrame() {
            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas()
                if (canvas != null) {
                    renderJarvisHologram(canvas)
                }
            } finally {
                if (canvas != null) {
                    try {
                        holder.unlockCanvasAndPost(canvas)
                    } catch (_: Exception) {}
                }
            }

            handler.removeCallbacks(drawRunner)
            if (visible) {
                handler.postDelayed(drawRunner, 33) // ~30 FPS smooth rendering
            }
        }

        private fun renderJarvisHologram(canvas: Canvas) {
            val width = canvas.width.toFloat()
            val height = canvas.height.toFloat()
            val cx = width / 2f
            val cy = height / 2f

            // 1. Cyber Dark Background
            canvas.drawRect(0f, 0f, width, height, bgPaint)

            // 2. Animate rotation angles and pulse
            angle1 = (angle1 + 1.2f) % 360f
            angle2 = (angle2 - 0.9f) % 360f
            pulse += 0.04f * pulseDir
            if (pulse > 1f) { pulse = 1f; pulseDir = -1f }
            if (pulse < 0f) { pulse = 0f; pulseDir = 1f }

            val baseRadius = width.coerceAtMost(height) * 0.28f
            val coreRadius = baseRadius * (0.28f + pulse * 0.06f)

            // 3. Central Glowing Core
            corePaint.alpha = (160 + (pulse * 80)).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, coreRadius, corePaint)

            // 4. Rotating Outer Rings
            canvas.save()
            canvas.rotate(angle1, cx, cy)
            ringPaint1.alpha = 200
            canvas.drawCircle(cx, cy, baseRadius, ringPaint1)
            for (i in 0 until 12) {
                val rad = Math.toRadians((i * 30).toDouble())
                val x1 = cx + (baseRadius - 10) * cos(rad).toFloat()
                val y1 = cy + (baseRadius - 10) * sin(rad).toFloat()
                val x2 = cx + (baseRadius + 10) * cos(rad).toFloat()
                val y2 = cy + (baseRadius + 10) * sin(rad).toFloat()
                canvas.drawLine(x1, y1, x2, y2, ringPaint1)
            }
            canvas.restore()

            // 5. Counter-rotating inner ring
            canvas.save()
            canvas.rotate(angle2, cx, cy)
            ringPaint2.alpha = 180
            val innerRadius = baseRadius * 0.65f
            canvas.drawCircle(cx, cy, innerRadius, ringPaint2)
            for (i in 0 until 8) {
                val rad = Math.toRadians((i * 45).toDouble())
                val x1 = cx + (innerRadius - 6) * cos(rad).toFloat()
                val y1 = cy + (innerRadius - 6) * sin(rad).toFloat()
                val x2 = cx + (innerRadius + 6) * cos(rad).toFloat()
                val y2 = cy + (innerRadius + 6) * sin(rad).toFloat()
                canvas.drawLine(x1, y1, x2, y2, ringPaint2)
            }
            canvas.restore()

            // 6. Time and System Status
            val timeStr = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
            val dateStr = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date())
            canvas.drawText(timeStr, cx, cy - baseRadius - 80f, textPaint)
            canvas.drawText(dateStr, cx, cy - baseRadius - 40f, subTextPaint)

            canvas.drawText("JARVIS • NEURAL ONLINE", cx, cy + baseRadius + 60f, textPaint)
            canvas.drawText("Double-tap screen to activate", cx, cy + baseRadius + 100f, subTextPaint)
        }
    }

    companion object {
        fun openWallpaperChooser(context: Context): String {
            return try {
                val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                    putExtra(
                        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        ComponentName(context, JarvisLiveWallpaperService::class.java)
                    )
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "জার্ভিস লাইভ ওয়ালপেপার প্রিভিউ ওপেন করা হয়েছে। 'Apply' বা 'Set Wallpaper' চাপুন।"
            } catch (_: Exception) {
                try {
                    val fallback = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(fallback)
                    "লাইভ ওয়ালপেপার তালিকা থেকে 'JARVIS Live Wallpaper' নির্বাচন করুন।"
                } catch (e: Exception) {
                    "ওয়ালপেপার পেজ খোলা যায়নি: ${e.localizedMessage ?: "সমস্যা হয়েছে"}"
                }
            }
        }
    }
}
