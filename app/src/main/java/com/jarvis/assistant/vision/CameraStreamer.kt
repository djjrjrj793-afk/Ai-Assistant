package com.jarvis.assistant.vision

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * Robust Camera2 manager for Visual Lens.
 * Handles live TextureView preview, front/back switching, flashlight torch toggle,
 * instant high-resolution snapshot capture, and periodic live streaming to Gemini.
 */
class CameraStreamer(
    private val context: Context,
    private val textureView: TextureView
) {
    companion object {
        private const val TAG = "CameraStreamer"
        private const val STREAM_TARGET_MAX_DIM = 768
    }

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null

    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var currentLensFacing = CameraCharacteristics.LENS_FACING_BACK
    private var isTorchOn = false
    private var previewSize: Size = Size(1280, 720)

    private var isStreaming = false
    private var streamIntervalMs = 1000L
    private var lastStreamFrameTime = 0L
    private var streamCallback: ((ByteArray) -> Unit)? = null

    private var isSurfaceAvailable = false

    var onStatusChanged: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    init {
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                isSurfaceAvailable = true
                startBackgroundThread()
                openCamera()
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                isSurfaceAvailable = false
                closeCamera()
                stopBackgroundThread()
                return true
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                checkStreamFrame()
            }
        }
    }

    private fun startBackgroundThread() {
        if (backgroundThread == null) {
            backgroundThread = HandlerThread("VisualLensCameraThread").apply { start() }
            backgroundHandler = Handler(backgroundThread!!.looper)
        }
    }

    private fun stopBackgroundThread() {
        backgroundThread?.quitSafely()
        try {
            backgroundThread?.join()
        } catch (_: InterruptedException) {}
        backgroundThread = null
        backgroundHandler = null
    }

    @SuppressLint("MissingPermission")
    fun openCamera() {
        if (!isSurfaceAvailable) return
        val cameraId = getCameraId(currentLensFacing) ?: run {
            onError?.invoke("No camera available on this device")
            return
        }

        try {
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val outputSizes = map?.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray()
            previewSize = chooseOptimalSize(outputSizes, textureView.width, textureView.height)

            cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    startPreviewSession()
                    onStatusChanged?.invoke("Camera Active")
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                    onStatusChanged?.invoke("Camera Disconnected")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    val msg = when (error) {
                        ERROR_CAMERA_IN_USE -> "Camera already in use by another app"
                        ERROR_MAX_CAMERAS_IN_USE -> "Maximum cameras in use"
                        ERROR_CAMERA_DISABLED -> "Camera disabled by device policy"
                        ERROR_CAMERA_DEVICE -> "Fatal camera device error"
                        ERROR_CAMERA_SERVICE -> "Camera service error"
                        else -> "Camera error ($error)"
                    }
                    onError?.invoke(msg)
                }
            }, backgroundHandler)
        } catch (e: Exception) {
            Log.e(TAG, "Failed opening camera: ${e.message}", e)
            onError?.invoke("Failed to access camera: ${e.message}")
        }
    }

    private fun startPreviewSession() {
        val device = cameraDevice ?: return
        val surfaceTexture = textureView.surfaceTexture ?: return

        surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
        val previewSurface = Surface(surfaceTexture)

        try {
            previewRequestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }

            @Suppress("DEPRECATION")
            device.createCaptureSession(listOf(previewSurface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    captureSession = session
                    updatePreview()
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    onError?.invoke("Could not configure camera preview session")
                }
            }, backgroundHandler)
        } catch (e: Exception) {
            Log.e(TAG, "Failed starting preview session: ${e.message}", e)
            onError?.invoke("Preview session failed: ${e.message}")
        }
    }

    private fun updatePreview() {
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        try {
            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
        } catch (e: Exception) {
            Log.e(TAG, "Failed setting repeating preview request: ${e.message}", e)
        }
    }

    fun switchCamera() {
        currentLensFacing = if (currentLensFacing == CameraCharacteristics.LENS_FACING_BACK) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        isTorchOn = false
        closeCamera()
        openCamera()
    }

    fun isFrontCamera(): Boolean = currentLensFacing == CameraCharacteristics.LENS_FACING_FRONT

    fun toggleTorch(): Boolean {
        if (currentLensFacing != CameraCharacteristics.LENS_FACING_BACK) {
            return false
        }
        val builder = previewRequestBuilder ?: return false
        val session = captureSession ?: return false

        isTorchOn = !isTorchOn
        try {
            builder.set(
                CaptureRequest.FLASH_MODE,
                if (isTorchOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
            )
            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
            return isTorchOn
        } catch (e: Exception) {
            Log.e(TAG, "Failed toggling torch: ${e.message}", e)
            return false
        }
    }

    fun isTorchActive(): Boolean = isTorchOn

    /**
     * Grabs current preview bitmap from TextureView and compresses to JPEG bytes.
     * Fast, lightweight, and guaranteed to match what the user is seeing in the viewfinder.
     */
    fun captureCurrentFrameJpeg(quality: Int = 85, maxDimension: Int = 1280): ByteArray? {
        val bitmap = textureView.bitmap ?: return null
        return try {
            val scaled = scaleBitmap(bitmap, maxDimension)
            val stream = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            if (scaled != bitmap) scaled.recycle()
            bitmap.recycle()
            stream.toByteArray()
        } catch (e: Exception) {
            Log.e(TAG, "Error capturing frame: ${e.message}", e)
            null
        }
    }

    fun startStreaming(intervalMs: Long = 1000L, onFrame: (ByteArray) -> Unit) {
        this.streamIntervalMs = intervalMs.coerceAtLeast(400L)
        this.streamCallback = onFrame
        this.isStreaming = true
        this.lastStreamFrameTime = 0L
    }

    fun stopStreaming() {
        this.isStreaming = false
        this.streamCallback = null
    }

    fun isStreamingActive(): Boolean = isStreaming

    private fun checkStreamFrame() {
        if (!isStreaming || streamCallback == null) return
        val now = System.currentTimeMillis()
        if (now - lastStreamFrameTime < streamIntervalMs) return
        lastStreamFrameTime = now

        val jpeg = captureCurrentFrameJpeg(quality = 70, maxDimension = STREAM_TARGET_MAX_DIM)
        if (jpeg != null) {
            streamCallback?.invoke(jpeg)
        }
    }

    private fun scaleBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val width = src.width
        val height = src.height
        if (width <= maxDim && height <= maxDim) return src

        val scale = maxDim.toFloat() / maxOf(width, height)
        val dstW = (width * scale).toInt() and 1.inv()
        val dstH = (height * scale).toInt() and 1.inv()
        return Bitmap.createScaledBitmap(src, dstW, dstH, true)
    }

    private fun getCameraId(lensFacing: Int): String? {
        for (id in cameraManager.cameraIdList) {
            val characteristics = cameraManager.getCameraCharacteristics(id)
            if (characteristics.get(CameraCharacteristics.LENS_FACING) == lensFacing) {
                return id
            }
        }
        return cameraManager.cameraIdList.firstOrNull()
    }

    private fun chooseOptimalSize(choices: Array<Size>, targetWidth: Int, targetHeight: Int): Size {
        val target = if (targetWidth > 0 && targetHeight > 0) Size(targetWidth, targetHeight) else Size(1280, 720)
        // Prefer common 720p / 1080p preview sizes
        val filtered = choices.filter { it.width in 800..1920 && it.height in 600..1080 }
        return filtered.minByOrNull {
            Math.abs(it.width * it.height - target.width * target.height)
        } ?: choices.firstOrNull() ?: Size(1280, 720)
    }

    fun closeCamera() {
        try {
            captureSession?.close()
            captureSession = null
            cameraDevice?.close()
            cameraDevice = null
        } catch (e: Exception) {
            Log.e(TAG, "Error closing camera: ${e.message}", e)
        }
    }
}
