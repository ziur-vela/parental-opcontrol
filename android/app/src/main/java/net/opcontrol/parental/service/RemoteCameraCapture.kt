// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.view.Surface
import android.view.WindowManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Range
import android.util.Size
import net.opcontrol.parental.core.RemoteCameraMath
import java.io.ByteArrayOutputStream
import kotlin.math.abs

enum class RemoteCameraError {
    IN_USE,
    NO_CAMERA,
    UNAVAILABLE,
    FAILED
}

/**
 * Platform Camera2 capture (no Play services, no extra library). Runs a preview
 * style YUV stream so auto exposure, white balance and focus settle like in a
 * camera app; repeating still-capture requests left the picture almost black.
 * Frames are turned upright here because many cameras only write the rotation
 * as a JPEG tag, which the relay does not keep.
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
    private var fpsRange: Range<Int>? = null
    private var focusMode = CameraMetadata.CONTROL_AF_MODE_OFF
    private var firstFrameAt = 0L
    private var lastFrameAt = 0L
    @Volatile private var exposureReady = false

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
                    val ranges = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                    fpsRange = RemoteCameraMath.pickFpsRange(ranges?.map { it.lower to it.upper }.orEmpty())
                        ?.let { Range(it.first, it.second) }
                    val focusModes = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
                    focusMode = when {
                        CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO in focusModes -> CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                        CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE in focusModes -> CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                        else -> CameraMetadata.CONTROL_AF_MODE_OFF
                    }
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
            val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888)
            val size = chooseSize(sizes) ?: Size(640, 480)
            val imageReader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 3)
            reader = imageReader
            imageReader.setOnImageAvailableListener({ r ->
                val image = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return@setOnImageAvailableListener
                try {
                    val now = SystemClock.elapsedRealtime()
                    if (firstFrameAt == 0L) firstFrameAt = now
                    // Do not send the first dark frames while the exposure settles.
                    val settled = exposureReady || now - firstFrameAt >= EXPOSURE_WAIT_MS
                    if (!closed && settled && now - lastFrameAt >= MIN_FRAME_MS) {
                        lastFrameAt = now
                        onFrame(uprightJpeg(image))
                    }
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
                            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(imageReader.surface)
                                set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                                set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
                                set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
                                set(CaptureRequest.CONTROL_AF_MODE, focusMode)
                                fpsRange?.let { set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
                            }.build()
                            captureSession.setRepeatingRequest(request, exposureCallback, handler)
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

    private val exposureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            if (exposureReady) return
            when (result.get(CaptureResult.CONTROL_AE_STATE)) {
                CameraMetadata.CONTROL_AE_STATE_CONVERGED,
                CameraMetadata.CONTROL_AE_STATE_LOCKED,
                CameraMetadata.CONTROL_AE_STATE_FLASH_REQUIRED -> exposureReady = true
            }
        }
    }

    private fun uprightJpeg(image: Image): ByteArray {
        val out = ByteArrayOutputStream()
        YuvImage(nv21(image), ImageFormat.NV21, image.width, image.height, null)
            .compressToJpeg(Rect(0, 0, image.width, image.height), 90, out)
        val jpeg = out.toByteArray()
        val turn = RemoteCameraMath.uprightRotation(sensorOrientation, displayDegrees(), facing != "back")
        if (turn == 0) return jpeg
        val source = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return jpeg
        val upright = Bitmap.createBitmap(source, 0, 0, source.width, source.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
        out.reset()
        upright.compress(Bitmap.CompressFormat.JPEG, 90, out)
        if (upright !== source) upright.recycle()
        source.recycle()
        return out.toByteArray()
    }

    private fun nv21(image: Image): ByteArray {
        val planes = image.planes
        return RemoteCameraMath.toNv21(
            image.width, image.height,
            RemoteCameraMath.Plane(bytes(planes[0].buffer), planes[0].rowStride, planes[0].pixelStride),
            RemoteCameraMath.Plane(bytes(planes[1].buffer), planes[1].rowStride, planes[1].pixelStride),
            RemoteCameraMath.Plane(bytes(planes[2].buffer), planes[2].rowStride, planes[2].pixelStride)
        )
    }

    private fun bytes(buffer: java.nio.ByteBuffer): ByteArray = ByteArray(buffer.remaining()).also { buffer.get(it) }

    private fun displayDegrees(): Int = try {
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

    private fun chooseSize(sizes: Array<Size>?): Size? {
        if (sizes == null || sizes.isEmpty()) return null
        val filtered = sizes.filter { it.width in 320..1920 && it.height > 0 && it.height < it.width * 2 }
        val pool = filtered.ifEmpty { sizes.toList() }
        return pool.minByOrNull { size ->
            abs(size.width - 640) + abs(size.height - (size.width * 3 / 4))
        }
    }

    private companion object {
        const val EXPOSURE_WAIT_MS = 1_500L
        const val MIN_FRAME_MS = 150L
    }
}
