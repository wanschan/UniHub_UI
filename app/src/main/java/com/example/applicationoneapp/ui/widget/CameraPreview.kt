package com.example.applicationoneapp.ui.widget

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.max

/**
 * 扫码面板用的后置摄像头实时预览。
 *
 * 只负责取景：不存帧、不识别、不上传。权限由外层 HomePage 申请，
 * 通过 [activate] / [onPermissionResult] / [deactivate] 控制生命周期，
 * 离开扫码 Tab 立刻释放相机，避免后台占用。
 */
@SuppressLint("MissingPermission")
class CameraPreview(context: Context) : TextureView(context) {

    /** 需要申请相机权限时回调，由外层弹系统授权框 */
    var onNeedPermission: (() -> Unit)? = null

    /** 取景真正开始出画面时回调，外层可据此收起「点此开启相机」提示 */
    var onPreviewReady: (() -> Unit)? = null

    /**
     * 预览放大系数，>1 时把画面边缘往取景框外裁，用来收掉画面四周的暗边/黑边。
     * 修改后立即按当前控件尺寸重算 transform。
     */
    var zoom: Float = 1.20f
        set(value) {
            field = value.coerceAtLeast(1f)
            configureTransform(width, height)
        }

    private var wanted = false
    private var granted = false
    private var cameraDevice: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var previewSize: Size? = null
    private var sensorRotation = 90

    private val surfaceListener = object : SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
            configureTransform(w, h)
            tryOpen()
        }

        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
            configureTransform(w, h)
        }

        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
            closeCamera()
            return true
        }

        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
    }

    init {
        surfaceTextureListener = surfaceListener
    }

    /** 进入扫码面板：有权限就开预览，没权限就请求 */
    fun activate() {
        wanted = true
        granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            onNeedPermission?.invoke()
            return
        }
        if (isAvailable) tryOpen()
    }

    fun onPermissionResult(ok: Boolean) {
        granted = ok
        if (ok && wanted && isAvailable) tryOpen()
    }

    /** 离开扫码面板 / Activity 暂停：释放相机 */
    fun deactivate() {
        wanted = false
        closeCamera()
    }

    fun release() {
        deactivate()
        thread?.quitSafely()
        thread = null
        handler = null
    }

    private fun tryOpen() {
        if (!wanted || !granted || cameraDevice != null || !isAvailable) return
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        val ids = try {
            cm.cameraIdList
        } catch (_: CameraAccessException) {
            return
        }
        val id = ids.firstOrNull { cid ->
            cm.getCameraCharacteristics(cid).get(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_BACK
        } ?: ids.firstOrNull() ?: return

        sensorRotation = cm.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        if (thread == null) {
            thread = HandlerThread("uni-hub-camera").apply { start() }
            handler = Handler(thread!!.looper)
        }
        val h = handler ?: return
        try {
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createSession(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                }
            }, h)
        } catch (_: CameraAccessException) {
        } catch (_: SecurityException) {
        }
    }

    private fun createSession(camera: CameraDevice) {
        val texture = surfaceTexture ?: return
        val h = handler ?: return
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        val chars = try {
            cm.getCameraCharacteristics(camera.id)
        } catch (_: CameraAccessException) {
            return
        }
        val sizes = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(SurfaceTexture::class.java)
            ?.takeIf { it.isNotEmpty() } ?: return

        val swapped = when ((context as? Activity)?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0) {
            Surface.ROTATION_90, Surface.ROTATION_270 -> true
            else -> false
        }
        val targetW = if (swapped) max(height, 1) else max(width, 1)
        val targetH = if (swapped) max(width, 1) else max(height, 1)
        val size = sizes.minByOrNull { s ->
            abs(s.width - targetW) + abs(s.height - targetH)
        } ?: sizes.first()
        previewSize = size
        texture.setDefaultBufferSize(size.width, size.height)

        val surface = Surface(texture)
        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        }
        try {
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    session = s
                    configureTransform(width, height)
                    try {
                        s.setRepeatingRequest(request.build(), null, handler)
                        post { onPreviewReady?.invoke() }
                    } catch (_: CameraAccessException) {
                    } catch (_: IllegalStateException) {
                    }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    s.close()
                }
            }, h)
        } catch (_: CameraAccessException) {
        } catch (_: IllegalStateException) {
        }
    }

    /** 让取景框按控件比例居中裁切，并跟随屏幕旋转 */
    private fun configureTransform(viewW: Int, viewH: Int) {
        if (viewW <= 0 || viewH <= 0) return
        val size = previewSize ?: return
        val rotation = (context as? Activity)?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val displayDeg = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val swapped = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        var bw = if (swapped) size.height.toFloat() else size.width.toFloat()
        var bh = if (swapped) size.width.toFloat() else size.height.toFloat()

        val matrix = Matrix()
        val viewRect = RectF(0f, 0f, viewW.toFloat(), viewH.toFloat())
        val bufferRect = RectF(0f, 0f, bw, bh)
        val cx = viewW / 2f
        val cy = viewH / 2f
        bufferRect.offset(cx - bufferRect.centerX(), cy - bufferRect.centerY())
        matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)

        // 缓冲方向与控件方向不一致（如模拟器虚拟摄像头输出横屏 buffer）时补转 90°
        if ((viewH >= viewW) != (bh >= bw)) {
            val t = bw; bw = bh; bh = t
        }

        val scale = max(viewH / bh, viewW / bw) * zoom
        matrix.postScale(scale, scale, cx, cy)
        matrix.postRotate((sensorRotation - displayDeg).toFloat(), cx, cy)
        setTransform(matrix)
    }

    private fun closeCamera() {
        try {
            session?.stopRepeating()
        } catch (_: IllegalStateException) {
        } catch (_: CameraAccessException) {
        }
        session?.close()
        session = null
        cameraDevice?.close()
        cameraDevice = null
    }
}
