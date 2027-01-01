package com.example.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fallback/Android 7-10 MediaProjection capture manager.
 * Keeps a single VirtualDisplay + ImageReader alive while authorized so Android 14+
 * single-use virtual display constraints are respected, releasing cleanly on stop.
 */
class ScreenCaptureManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var width = 0
    private var height = 0
    private var densityDpi = DisplayMetrics.DENSITY_DEFAULT

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            release()
        }

        override fun onCapturedContentResize(newWidth: Int, newHeight: Int) {
            if (newWidth > 0 && newHeight > 0 && (newWidth != width || newHeight != height)) {
                recreateSurface(newWidth, newHeight)
            }
        }
    }

    fun start(resultCode: Int, data: Intent): Boolean {
        release()
        return try {
            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mgr.getMediaProjection(resultCode, data) ?: return false
            projection.registerCallback(projectionCallback, mainHandler)

            val metrics = queryDisplaySize()
            width = metrics.first
            height = metrics.second
            densityDpi = metrics.third

            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            val display = projection.createVirtualDisplay(
                "SnipTextCapture",
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                mainHandler
            )
            mediaProjection = projection
            imageReader = reader
            virtualDisplay = display
            _isActive.value = true
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start MediaProjection", t)
            release()
            false
        }
    }

    fun hasActiveProjection(): Boolean = mediaProjection != null && imageReader != null

    fun captureLatestBitmap(): Bitmap? {
        val reader = imageReader ?: return null
        return try {
            val image = reader.acquireLatestImage() ?: return null
            try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * image.width
                val full = Bitmap.createBitmap(
                    image.width + rowPadding / pixelStride,
                    image.height,
                    Bitmap.Config.ARGB_8888
                )
                full.copyPixelsFromBuffer(buffer)
                val cropped = if (rowPadding == 0) {
                    full
                } else {
                    Bitmap.createBitmap(full, 0, 0, image.width, image.height).also {
                        full.recycle()
                    }
                }
                cropped
            } finally {
                image.close()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "captureLatestBitmap failed", t)
            null
        }
    }

    fun release() {
        try {
            virtualDisplay?.release()
        } catch (_: Throwable) {
        }
        virtualDisplay = null

        try {
            imageReader?.close()
        } catch (_: Throwable) {
        }
        imageReader = null

        val proj = mediaProjection
        mediaProjection = null
        if (proj != null) {
            try {
                proj.unregisterCallback(projectionCallback)
                proj.stop()
            } catch (_: Throwable) {
            }
        }
        _isActive.value = false
    }

    private fun recreateSurface(newW: Int, newH: Int) {
        val vd = virtualDisplay ?: return
        try {
            val newReader = ImageReader.newInstance(newW, newH, PixelFormat.RGBA_8888, 2)
            vd.resize(newW, newH, densityDpi)
            vd.surface = newReader.surface
            imageReader?.close()
            imageReader = newReader
            width = newW
            height = newH
        } catch (t: Throwable) {
            Log.e(TAG, "recreateSurface failed", t)
        }
    }

    private fun queryDisplaySize(): Triple<Int, Int, Int> {
        val wm = context.getSystemService(WindowManager::class.java)
        val dm = context.getSystemService(DisplayManager::class.java)
        val dpi = context.resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            Triple(bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1), dpi)
        } else {
            val display = dm.getDisplay(Display.DEFAULT_DISPLAY)
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            display?.getRealMetrics(m)
            val w = if (m.widthPixels > 0) m.widthPixels else context.resources.displayMetrics.widthPixels
            val h = if (m.heightPixels > 0) m.heightPixels else context.resources.displayMetrics.heightPixels
            Triple(w.coerceAtLeast(1), h.coerceAtLeast(1), if (m.densityDpi > 0) m.densityDpi else dpi)
        }
    }

    companion object {
        private const val TAG = "ScreenCaptureManager"
        private val _isActive = MutableStateFlow(false)
        val isActive: StateFlow<Boolean> = _isActive.asStateFlow()
    }
}
