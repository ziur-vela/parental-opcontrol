// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.graphics.ImageFormat
import android.view.Surface
import android.view.WindowManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import kotlin.math.abs

enum class RemoteCameraError {
    IN_USE,
    NO_CAMERA,
    UNAVAILABLE,
    FAILED
}

/**
 * Platform Camera2 capture (no Play services, no extra library). Photographs the
 * requested lens at the closest JPEG size to 640 px wide and hands raw JPEG bytes
 * to the session, which scales and relays them.
 */
class RemoteCameraCapture(
    context: Context,
    private val facing: String,
    private val onFrame: (ByteArray) -> Unit,
    private val onError: (RemoteCameraError) -> Unit
) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(CameraManager::class.java)
    private val thread = HandlerThread("opcontrol-remote-camera").apply { start() }
    private val handler = Handler(thread.looper)

    private var closed = false
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var reportedError = false
    private var sensorOrientation = 0

    fun start() {
        handler.post { openInternal() }
    }

    fun close() {
        if (closed) return
        closed = true
        try {
            handler.post {
                try { session?.close() } catch (_: Exception) { }
                session = null
                try { device?.close() } catch (_: Exception) { }
                device = null
                try { reader?.close() } catch (_: Exception) { }
                reader = null
            }
        } catch (_: Exception) {
        }
        try { thread.quitSafely() } catch (_: Exception) {
        }
    }

    private fun fail(error: RemoteCameraError) {
        if (closed || reportedError) return
        reportedError = true
        onError(error)
    }

    private fun openInternal() {
        if (closed) return
        val cameraManager = manager
        if (cameraManager == null) {
            fail(RemoteCameraError.UNAVAILABLE)
            return
        }
        val target = if (facing == "back") CameraMetadata.LENS_FACING_BACK else CameraMetadata.LENS_FACING_FRONT
        var selectedId: String? = null
        var selectedMap: StreamConfigurationMap? = null
        try {
            for (id in cameraManager.cameraIdList) {
                val characteristics = cameraManager.getCameraCharacteristics(id)
                if (characteristics.get(CameraCharacteristics.LENS_FACING) == target) {
                    selectedId = id
                    selectedMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
                    break
                }
            }
        } catch (_: Exception) {
            fail(RemoteCameraError.UNAVAILABLE)
            return
        }
        val cameraId = selectedId
        if (cameraId == null) {
            fail(RemoteCameraError.NO_CAMERA)
            return
        }
        try {
            @Suppress("MissingPermission")
            cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (closed) {
                        try { camera.close() } catch (_: Exception) { }
                        return
                    }
                    device = camera
                    startSession(camera, selectedMap)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    try { camera.close() } catch (_: Exception) { }
                    fail(RemoteCameraError.UNAVAILABLE)
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    try { camera.close() } catch (_: Exception) { }
                    fail(
                        when (error) {
                            CameraDevice.StateCallback.ERROR_CAMERA_IN_USE,
                            CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE -> RemoteCameraError.IN_USE
                            else -> RemoteCameraError.FAILED
                        }
                    )
                }
            }, handler)
        } catch (ex: SecurityException) {
            fail(RemoteCameraError.FAILED)
        } catch (ex: Exception) {
            fail(RemoteCameraError.UNAVAILABLE)
        }
    }

    private fun startSession(camera: CameraDevice, map: StreamConfigurationMap?) {
        try {
            val sizes = map?.getOutputSizes(ImageFormat.JPEG)
            val size = chooseSize(sizes) ?: Size(640, 480)
            val imageReader = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 2)
            reader = imageReader
            imageReader.setOnImageAvailableListener({ r ->
                val image = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return@setOnImageAvailableListener
                try {
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    if (!closed) onFrame(bytes)
                } catch (_: Exception) {
                } finally {
                    try { image.close() } catch (_: Exception) { }
                }
            }, handler)
            camera.createCaptureSession(
                listOf(imageReader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(captureSession: CameraCaptureSession) {
                        if (closed) {
                            try { captureSession.close() } catch (_: Exception) { }
                            return
                        }
                        session = captureSession
                        try {
                            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                addTarget(imageReader.surface)
                                set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation())
                            }.build()
                            captureSession.setRepeatingRequest(request, null, handler)
                        } catch (_: Exception) {
                            fail(RemoteCameraError.FAILED)
                        }
                    }

                    override fun onConfigureFailed(captureSession: CameraCaptureSession) {
                        fail(RemoteCameraError.UNAVAILABLE)
                    }
                },
                handler
            )
        } catch (ex: Exception) {
            fail(RemoteCameraError.UNAVAILABLE)
        }
    }

    private fun jpegOrientation(): Int {
        val degrees = try {
            @Suppress("DEPRECATION")
            when (appContext.getSystemService(WindowManager::class.java)?.defaultDisplay?.rotation ?: Surface.ROTATION_0) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
        } catch (_: Exception) {
            0
        }
        return if (facing == "back") (sensorOrientation + degrees) % 360
        else (sensorOrientation - degrees + 360) % 360
    }

    private fun chooseSize(sizes: Array<Size>?): Size? {
        if (sizes == null || sizes.isEmpty()) return null
        val filtered = sizes.filter { it.width in 320..1920 && it.height > 0 && it.height < it.width * 2 }
        val pool = filtered.ifEmpty { sizes.toList() }
        return pool.minByOrNull { size ->
            abs(size.width - 640) + abs(size.height - (size.width * 3 / 4))
        }
    }
}
