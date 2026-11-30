package com.jarvis.assistant.automation.security

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object IntruderCaptureManager {
    private const val TAG = "IntruderCapture"

    fun captureSecretPhoto(context: Context, onCaptured: ((File?) -> Unit)? = null) {
        val appContext = context.applicationContext
        val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        if (cameraManager == null) {
            Log.e(TAG, "CameraManager not available")
            onCaptured?.invoke(null)
            return
        }

        try {
            val frontCameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
            } ?: cameraManager.cameraIdList.firstOrNull()

            if (frontCameraId == null) {
                Log.e(TAG, "No front camera found")
                onCaptured?.invoke(null)
                return
            }

            val handlerThread = HandlerThread("IntruderCaptureThread").apply { start() }
            val backgroundHandler = Handler(handlerThread.looper)

            val imageReader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2)
            var cameraDevice: CameraDevice? = null

            imageReader.setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)

                    val picturesDir = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "Intruders").apply {
                        if (!exists()) mkdirs()
                    }
                    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val photoFile = File(picturesDir, "intruder_$timestamp.jpg")

                    FileOutputStream(photoFile).use { fos ->
                        fos.write(bytes)
                    }
                    Log.i(TAG, "Secret intruder photo captured successfully: ${photoFile.absolutePath}")
                    onCaptured?.invoke(photoFile)
                } catch (e: Exception) {
                    Log.e(TAG, "Error saving intruder photo: ${e.message}")
                    onCaptured?.invoke(null)
                } finally {
                    image.close()
                    try {
                        cameraDevice?.close()
                        imageReader.close()
                        handlerThread.quitSafely()
                    } catch (_: Exception) {}
                }
            }, backgroundHandler)

            @SuppressLint("MissingPermission")
            val stateCallback = object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    try {
                        val surface = imageReader.surface
                        camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(session: CameraCaptureSession) {
                                try {
                                    val captureBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                        addTarget(surface)
                                        set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                    }
                                    session.capture(captureBuilder.build(), null, backgroundHandler)
                                } catch (e: Exception) {
                                    Log.e(TAG, "Failed capture request: ${e.message}")
                                    camera.close()
                                    handlerThread.quitSafely()
                                    onCaptured?.invoke(null)
                                }
                            }

                            override fun onConfigureFailed(session: CameraCaptureSession) {
                                Log.e(TAG, "Camera session configuration failed")
                                camera.close()
                                handlerThread.quitSafely()
                                onCaptured?.invoke(null)
                            }
                        }, backgroundHandler)
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed creating camera session: ${e.message}")
                        camera.close()
                        handlerThread.quitSafely()
                        onCaptured?.invoke(null)
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    handlerThread.quitSafely()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    Log.e(TAG, "Camera error: $error")
                    camera.close()
                    handlerThread.quitSafely()
                    onCaptured?.invoke(null)
                }
            }

            cameraManager.openCamera(frontCameraId, stateCallback, backgroundHandler)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start intruder capture: ${e.message}")
            onCaptured?.invoke(null)
        }
    }
}
