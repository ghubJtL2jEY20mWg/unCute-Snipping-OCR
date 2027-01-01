package com.example.overlay

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.accessibility.SnipAccessibilityService
import com.example.capture.ScreenCaptureManager
import com.example.capture.ScreenCapturePermissionActivity
import com.example.core.HandleSide
import com.example.core.QuickActions
import com.example.core.SnipPreferences
import com.example.core.SnipPrefsState
import com.example.ocr.OfflineOcrEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

class OverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var windowManager: WindowManager
    private lateinit var prefs: SnipPreferences
    private lateinit var captureManager: ScreenCaptureManager
    private lateinit var ocrEngine: OfflineOcrEngine
    private lateinit var resultWindow: ResultOverlayWindow

    private var edgeHandleView: View? = null
    private var edgeParams: WindowManager.LayoutParams? = null
    private var snipCanvas: SnipCanvasView? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        prefs = SnipPreferences.get(this)
        captureManager = ScreenCaptureManager(this)
        ocrEngine = OfflineOcrEngine.get(this)
        resultWindow = ResultOverlayWindow(
            context = this,
            windowManager = windowManager,
            prefs = prefs,
            onResnipRequested = { startStandaloneSnip() },
            onClosed = { /* edge handle remains active */ }
        )

        createNotificationChannel()
        startForegroundSafe(withMediaProjection = false)

        if (Settings.canDrawOverlays(this)) {
            attachEdgeHandle()
            _isRunning.value = true
            scope.launch {
                prefs.state.collect { state ->
                    updateEdgeHandleAppearance(state)
                    resultWindow.syncPreferences()
                }
            }
        } else {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_TRIGGER_SNIP -> {
                if (Settings.canDrawOverlays(this)) {
                    startStandaloneSnip()
                }
            }

            ACTION_SHOW_TEXT -> {
                val txt = intent.getStringExtra(EXTRA_TEXT) ?: ""
                val src = intent.getStringExtra(EXTRA_SOURCE) ?: "Text"
                if (Settings.canDrawOverlays(this)) {
                    resultWindow.show(txt, src)
                }
            }

            ACTION_PROJECTION_GRANTED -> {
                val code = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (code == Activity.RESULT_OK && data != null) {
                    startForegroundSafe(withMediaProjection = true)
                    captureManager.start(code, data)
                }
            }

            else -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (edgeHandleView == null) {
                    attachEdgeHandle()
                }
                _isRunning.value = true
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        removeSnipCanvas()
        resultWindow.dismiss()
        removeEdgeHandle()
        captureManager.release()
        ocrEngine.release()
        _isRunning.value = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafe(withMediaProjection: Boolean) {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            if (withMediaProjection) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            if (type != 0) {
                startForeground(NOTIFICATION_ID, notification, type)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun attachEdgeHandle() {
        if (edgeHandleView != null) return
        val state = prefs.state.value
        val density = resources.displayMetrics.density

        val barVisual = View(this)
        val container = FrameLayout(this).apply {
            addView(
                barVisual,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            tag = barVisual
            contentDescription = getString(R.string.app_name)
        }

        var downRawX = 0f
        var downRawY = 0f
        var startY = 0
        var snipStarted = false
        var verticalDrag = false
        var validTrigger = false
        val startSnipSlop = 12f * density
        val verticalSlop = 14f * density

        container.setOnTouchListener { view, event ->
            val p = edgeParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val stateNow = prefs.state.value
                    val triggerPx = dp(stateNow.triggerWidthDp).coerceAtLeast(1)
                    val isLeft = stateNow.handleSide == HandleSide.LEFT
                    val localX = event.x
                    validTrigger = if (isLeft) {
                        localX <= triggerPx
                    } else {
                        localX >= (view.width - triggerPx)
                    }
                    if (!validTrigger) return@setOnTouchListener false
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startY = p.y
                    snipStarted = false
                    verticalDrag = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (!validTrigger) return@setOnTouchListener false
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    val isLeft = prefs.state.value.handleSide == HandleSide.LEFT
                    val inwardDx = if (isLeft) dx else -dx

                    if (!snipStarted && !verticalDrag && inwardDx > startSnipSlop) {
                        snipStarted = true
                        showSnipCanvas(isLeft)
                        snipCanvas?.handlePointerEvent(event.rawX, event.rawY, MotionEvent.ACTION_DOWN)
                    } else if (snipStarted) {
                        snipCanvas?.handlePointerEvent(event.rawX, event.rawY, MotionEvent.ACTION_MOVE)
                    } else if (abs(dy) > verticalSlop || verticalDrag) {
                        verticalDrag = true
                        val screenH = resources.displayMetrics.heightPixels
                        val newY = (startY + dy.toInt()).coerceIn(dp(24), (screenH - p.height - dp(24)).coerceAtLeast(dp(24)))
                        p.y = newY
                        runCatching { windowManager.updateViewLayout(container, p) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!validTrigger) return@setOnTouchListener false
                    if (snipStarted) {
                        snipCanvas?.handlePointerEvent(event.rawX, event.rawY, event.actionMasked)
                        snipStarted = false
                    } else if (verticalDrag) {
                        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(1)
                        val pct = ((p.y * 100f) / screenH).toInt().coerceIn(5, 90)
                        prefs.update { it.copy(handlePosYPct = pct) }
                    } else {
                        startStandaloneSnip()
                    }
                    validTrigger = false
                    true
                }

                else -> false
            }
        }

        val initialWidthPx = maxOf(dp(state.visualWidthDp), dp(state.triggerWidthDp)).coerceAtLeast(1)
        val params = WindowManager.LayoutParams(
            initialWidthPx,
            dp(state.handleHeightDp).coerceAtLeast(1),
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = (if (state.handleSide == HandleSide.LEFT) Gravity.START else Gravity.END) or Gravity.TOP
            x = 0
            y = ((resources.displayMetrics.heightPixels * state.handlePosYPct) / 100)
                .coerceIn(dp(24), (resources.displayMetrics.heightPixels - dp(state.handleHeightDp)).coerceAtLeast(dp(24)))
        }

        edgeHandleView = container
        edgeParams = params
        windowManager.addView(container, params)
        updateEdgeHandleAppearance(state)
    }

    private fun updateEdgeHandleAppearance(state: SnipPrefsState) {
        val container = edgeHandleView ?: return
        val params = edgeParams ?: return
        val density = resources.displayMetrics.density
        val alpha = ((state.handleOpacityPct / 100f) * 255f).toInt().coerceIn(25, 255)
        val baseColor = state.triggerColorArgb
        val fillColor = Color.argb(
            alpha,
            Color.red(baseColor),
            Color.green(baseColor),
            Color.blue(baseColor)
        )
        val isLeft = state.handleSide == HandleSide.LEFT

        val visualPx = dp(state.visualWidthDp).coerceAtLeast(1)
        val triggerPx = dp(state.triggerWidthDp).coerceAtLeast(1)
        val cornerR = minOf(dp(8).toFloat(), visualPx / 2f)
        val radii = if (isLeft) {
            floatArrayOf(0f, 0f, cornerR, cornerR, cornerR, cornerR, 0f, 0f)
        } else {
            floatArrayOf(cornerR, cornerR, 0f, 0f, 0f, 0f, cornerR, cornerR)
        }

        val barVisual = container.tag as? View
        barVisual?.layoutParams = FrameLayout.LayoutParams(
            visualPx,
            FrameLayout.LayoutParams.MATCH_PARENT,
            if (isLeft) Gravity.START else Gravity.END
        )
        barVisual?.background = GradientDrawable().apply {
            setColor(fillColor)
            cornerRadii = radii
        }

        params.width = maxOf(visualPx, triggerPx)
        params.height = dp(state.handleHeightDp).coerceAtLeast(1)
        params.gravity = (if (isLeft) Gravity.START else Gravity.END) or Gravity.TOP
        params.y = ((resources.displayMetrics.heightPixels * state.handlePosYPct) / 100)
            .coerceIn(dp(24), (resources.displayMetrics.heightPixels - params.height).coerceAtLeast(dp(24)))
        runCatching { windowManager.updateViewLayout(container, params) }
    }

    private fun startStandaloneSnip() {
        val isLeft = prefs.state.value.handleSide == HandleSide.LEFT
        showSnipCanvas(isLeft)
    }

    private fun showSnipCanvas(fromLeft: Boolean) {
        removeSnipCanvas()
        // Snapshot the underlying screen UI tree BEFORE our overlay covers it
        SnipAccessibilityService.instance?.captureSnapshot()
        val state = prefs.state.value
        val density = resources.displayMetrics.density
        val canvas = SnipCanvasView(
            context = this,
            ocrHoldMs = state.ocrHoldMs.toLong(),
            fromLeftEdge = fromLeft,
            cursorOffsetXPx = state.cursorOffsetXDp * density,
            cursorOffsetYPx = state.cursorOffsetYDp * density,
            cursorSpeedFactor = state.cursorSpeedPct / 100f,
            onHoverRelease = { captured ->
                removeSnipCanvas()
                prefs.update { it.copy(lastCapturedText = captured) }
                resultWindow.show(captured, "UI Text", loading = false)
            },
            onRegionRelease = { rect ->
                removeSnipCanvas()
                performRegionOcr(rect)
            },
            onCancel = {
                removeSnipCanvas()
            }
        )
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        snipCanvas = canvas
        windowManager.addView(canvas, params)
    }

    private fun removeSnipCanvas() {
        SnipAccessibilityService.instance?.clearSnapshot()
        val c = snipCanvas ?: return
        runCatching { windowManager.removeView(c) }
        snipCanvas = null
    }

    private fun performRegionOcr(rect: Rect) {
        val a11y = SnipAccessibilityService.instance
        val canA11yShot = a11y != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val canProjection = captureManager.hasActiveProjection()

        if (!canA11yShot && !canProjection) {
            QuickActions.showBriefToast(this, getString(R.string.toast_need_capture))
            ScreenCapturePermissionActivity.launch(this)
            return
        }

        edgeHandleView?.visibility = View.INVISIBLE
        resultWindow.setTemporarilyHidden(true)

        mainHandler.postDelayed({
            val handleBitmap: (Bitmap?) -> Unit = { full ->
                mainHandler.post {
                    edgeHandleView?.visibility = View.VISIBLE
                    resultWindow.setTemporarilyHidden(false)
                    if (full == null) {
                        QuickActions.showBriefToast(this, getString(R.string.toast_ocr_failed))
                        return@post
                    }
                    runOcrOnRegion(full, rect)
                }
            }

            if (canA11yShot) {
                a11y.takeScreenBitmap { bmp ->
                    if (bmp != null) {
                        handleBitmap(bmp)
                    } else if (canProjection) {
                        handleBitmap(captureManager.captureLatestBitmap())
                    } else {
                        handleBitmap(null)
                    }
                }
            } else {
                handleBitmap(captureManager.captureLatestBitmap())
            }
        }, 70L)
    }

    private fun runOcrOnRegion(fullBitmap: Bitmap, rect: Rect) {
        val left = rect.left.coerceIn(0, fullBitmap.width - 1)
        val top = rect.top.coerceIn(0, fullBitmap.height - 1)
        val right = rect.right.coerceIn(left + 1, fullBitmap.width)
        val bottom = rect.bottom.coerceIn(top + 1, fullBitmap.height)
        val cropped = Bitmap.createBitmap(fullBitmap, left, top, right - left, bottom - top)
        if (cropped !== fullBitmap) {
            fullBitmap.recycle()
        }

        resultWindow.show("", getString(R.string.label_ocr_running), loading = true)

        scope.launch {
            val res = ocrEngine.recognize(
                source = cropped,
                autoUnload = prefs.state.value.autoUnloadOcr
            )
            if (!cropped.isRecycled) cropped.recycle()

            res.onSuccess { text ->
                val final = text.trim()
                if (final.isEmpty()) {
                    resultWindow.updateOcrResult("", "OCR · Empty")
                } else {
                    prefs.update { it.copy(lastCapturedText = final) }
                    resultWindow.updateOcrResult(final, "OCR")
                }
            }.onFailure {
                resultWindow.updateOcrResult("", "OCR error")
                QuickActions.showBriefToast(this@OverlayService, getString(R.string.toast_ocr_failed))
            }
        }
    }

    private fun removeEdgeHandle() {
        val v = edgeHandleView ?: return
        runCatching { windowManager.removeView(v) }
        edgeHandleView = null
        edgeParams = null
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, OverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_snip)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.notification_stop), stopIntent)
            .build()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val ACTION_START = "com.example.action.START"
        const val ACTION_STOP = "com.example.action.STOP"
        const val ACTION_TRIGGER_SNIP = "com.example.action.TRIGGER_SNIP"
        const val ACTION_SHOW_TEXT = "com.example.action.SHOW_TEXT"
        const val ACTION_PROJECTION_GRANTED = "com.example.action.PROJECTION_GRANTED"

        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_SOURCE = "extra_source"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val CHANNEL_ID = "sniptext_overlay"
        private const val NOTIFICATION_ID = 4102

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }

        fun triggerSnip(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_TRIGGER_SNIP }
            ContextCompat.startForegroundService(context, intent)
        }

        fun openResultOverlay(context: Context, text: String, source: String) {
            val intent = Intent(context, OverlayService::class.java).apply {
                action = ACTION_SHOW_TEXT
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_SOURCE, source)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
