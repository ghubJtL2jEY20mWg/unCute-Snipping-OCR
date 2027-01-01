package com.example.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.example.accessibility.SnipAccessibilityService
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Full-screen transparent snipping HUD:
 * - While moving cursor (in any direction, straight or diagonal), ALWAYS reads UI text live.
 * - Releasing without entering Box mode captures UI text directly (never accidentally starts OCR).
 * - Pausing deliberately at a spot fills a subtle progress ring; once full (ocrHoldMs), locks
 *   the corner with a haptic tick and enters OCR Box mode for diagonal region selection.
 */
class SnipCanvasView(
    context: Context,
    private val ocrHoldMs: Long,
    private val fromLeftEdge: Boolean,
    private val cursorOffsetXPx: Float,
    private val cursorOffsetYPx: Float,
    private val cursorSpeedFactor: Float,
    private val onHoverRelease: (String) -> Unit,
    private val onRegionRelease: (Rect) -> Unit,
    private val onCancel: () -> Unit
) : View(context) {

    enum class Mode { HOVER, BOX }

    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val cancelEdgePx = 16f * density
    private val minBoxPx = 22f * density
    private val stillSlopPx = 8f * density // Reset hold timer if finger moves more than 8dp

    private var mode = Mode.HOVER
    private var cursorX = 0f
    private var cursorY = 0f
    private var prevRawX = 0f
    private var prevRawY = 0f
    private var holdStartX = 0f
    private var holdStartY = 0f
    private var holdStartMs = 0L
    private var anchorX = 0f
    private var anchorY = 0f
    private var hasOrigin = false
    private var lastHoverQueryTime = 0L

    private var hoverText: String? = null
    private var hoverBounds: Rect? = null
    private val screenOffset = IntArray(2)
    private val cropRect = RectF()
    private val pillRect = RectF()
    private val ringRect = RectF()
    private val clearPath = Path()

    private val tickHoldRunnable = object : Runnable {
        override fun run() {
            if (mode != Mode.HOVER || !hasOrigin) return
            val elapsed = SystemClock.uptimeMillis() - holdStartMs
            if (elapsed >= ocrHoldMs) {
                enterBoxMode(cursorX, cursorY)
            } else {
                if (elapsed >= RING_SHOW_DELAY_MS) {
                    invalidate()
                }
                handler.postDelayed(this, 32L)
            }
        }
    }

    private val dimPaint = Paint().apply {
        color = Color.argb(118, 12, 11, 8)
        style = Paint.Style.FILL
    }
    private val clearPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val boxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(250, 204, 21) // #FACC15
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val hoverFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(54, 250, 204, 21)
        style = Paint.Style.FILL
    }
    private val hoverStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 250, 204, 21)
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(250, 204, 21)
        style = Paint.Style.STROKE
        strokeWidth = 1.9f * density
    }
    private val crosshairShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(215, 0, 0, 0)
        style = Paint.Style.STROKE
        strokeWidth = 3.8f * density
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(238, 22, 21, 16)
        style = Paint.Style.FILL
    }
    private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = (1f * density).coerceAtLeast(1f)
    }
    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * density * resources.configuration.fontScale
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        isClickable = true
        isFocusable = false
    }

    fun handlePointerEvent(rawX: Float, rawY: Float, action: Int) {
        getLocationOnScreen(screenOffset)
        val w = if (width > 0) width.toFloat() else resources.displayMetrics.widthPixels.toFloat()
        val h = if (height > 0) height.toFloat() else resources.displayMetrics.heightPixels.toFloat()

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                hasOrigin = true
                mode = Mode.HOVER
                prevRawX = rawX
                prevRawY = rawY
                cursorX = (rawX + cursorOffsetXPx - screenOffset[0]).coerceIn(4f, w - 4f)
                cursorY = (rawY + cursorOffsetYPx - screenOffset[1]).coerceIn(4f, h - 4f)
                resetHoldTimer()
                queryHoverNode((cursorX + screenOffset[0]).toInt(), (cursorY + screenOffset[1]).toInt())
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                if (!hasOrigin) {
                    handlePointerEvent(rawX, rawY, MotionEvent.ACTION_DOWN)
                    return
                }
                val dxRaw = rawX - prevRawX
                val dyRaw = rawY - prevRawY
                prevRawX = rawX
                prevRawY = rawY

                cursorX = (cursorX + dxRaw * cursorSpeedFactor).coerceIn(4f, w - 4f)
                cursorY = (cursorY + dyRaw * cursorSpeedFactor).coerceIn(4f, h - 4f)

                if (mode == Mode.HOVER) {
                    // Only start OCR box when user genuinely holds still; moving cursor NEVER triggers OCR box
                    val dist = hypot((cursorX - holdStartX).toDouble(), (cursorY - holdStartY).toDouble()).toFloat()
                    if (dist > stillSlopPx) {
                        resetHoldTimer()
                    }
                    queryHoverNode((cursorX + screenOffset[0]).toInt(), (cursorY + screenOffset[1]).toInt())
                }
                invalidate()
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(tickHoldRunnable)
                val nearOriginEdge = (fromLeftEdge && rawX < cancelEdgePx) ||
                    (!fromLeftEdge && rawX > w + screenOffset[0] - cancelEdgePx)
                if (nearOriginEdge) {
                    onCancel()
                    return
                }
                if (mode == Mode.BOX) {
                    val left = (min(anchorX, cursorX) + screenOffset[0]).toInt()
                    val top = (min(anchorY, cursorY) + screenOffset[1]).toInt()
                    val right = (max(anchorX, cursorX) + screenOffset[0]).toInt()
                    val bottom = (max(anchorY, cursorY) + screenOffset[1]).toInt()
                    if ((right - left) >= minBoxPx && (bottom - top) >= minBoxPx) {
                        onRegionRelease(Rect(left, top, right, bottom))
                    } else if (!hoverText.isNullOrBlank()) {
                        onHoverRelease(hoverText!!)
                    } else {
                        onCancel()
                    }
                } else {
                    // Releasing while moving/hovering ALWAYS reads UI text directly (no OCR).
                    // Do one fresh hit-test right at release point so the final text is exact.
                    queryHoverNode((cursorX + screenOffset[0]).toInt(), (cursorY + screenOffset[1]).toInt())
                    val captured = hoverText
                    if (!captured.isNullOrBlank()) {
                        onHoverRelease(captured)
                    } else {
                        onCancel()
                    }
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(tickHoldRunnable)
                onCancel()
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        handlePointerEvent(event.rawX, event.rawY, event.actionMasked)
        return true
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tickHoldRunnable)
        super.onDetachedFromWindow()
    }

    private fun resetHoldTimer() {
        handler.removeCallbacks(tickHoldRunnable)
        holdStartX = cursorX
        holdStartY = cursorY
        holdStartMs = SystemClock.uptimeMillis()
        handler.postDelayed(tickHoldRunnable, 64L)
    }

    private fun enterBoxMode(ax: Float, ay: Float) {
        handler.removeCallbacks(tickHoldRunnable)
        mode = Mode.BOX
        anchorX = ax
        anchorY = ay
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        invalidate()
    }

    private fun queryFullScreenSize(): Pair<Float, Float> {
        return try {
            val wm = context.getSystemService(android.view.WindowManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val b = wm.maximumWindowMetrics.bounds
                b.width().toFloat() to b.height().toFloat()
            } else {
                val dm = context.getSystemService(android.hardware.display.DisplayManager::class.java)
                val display = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY)
                val m = android.util.DisplayMetrics()
                @Suppress("DEPRECATION")
                display?.getRealMetrics(m)
                val rw = if (m.widthPixels > 0) m.widthPixels else resources.displayMetrics.widthPixels
                val rh = if (m.heightPixels > 0) m.heightPixels else resources.displayMetrics.heightPixels
                rw.toFloat() to rh.toFloat()
            }
        } catch (_: Throwable) {
            resources.displayMetrics.widthPixels.toFloat() to resources.displayMetrics.heightPixels.toFloat()
        }
    }

    private fun queryHoverNode(screenX: Int, screenY: Int) {
        val svc = SnipAccessibilityService.instance
        if (svc == null) {
            hoverText = null
            hoverBounds = null
            return
        }
        val res = svc.findTextAt(screenX, screenY)
        hoverText = res?.text
        hoverBounds = res?.bounds
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!hasOrigin) return

        if (mode == Mode.BOX) {
            cropRect.set(
                min(anchorX, cursorX),
                min(anchorY, cursorY),
                max(anchorX, cursorX),
                max(anchorY, cursorY)
            )
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
            if (cropRect.width() > 2f && cropRect.height() > 2f) {
                canvas.drawRect(cropRect, clearPaint)
                canvas.drawRect(cropRect, boxStrokePaint)
                drawCornerBrackets(canvas, cropRect)
            }
            val label = "OCR ${cropRect.width().toInt()}×${cropRect.height().toInt()}"
            drawBadge(canvas, label, cropRect.centerX(), cropRect.top - 10f * density)
        } else {
            hoverBounds?.let { b ->
                val localLeft = (b.left - screenOffset[0]).toFloat()
                val localTop = (b.top - screenOffset[1]).toFloat()
                val localRight = (b.right - screenOffset[0]).toFloat()
                val localBottom = (b.bottom - screenOffset[1]).toFloat()
                canvas.drawRoundRect(
                    localLeft, localTop, localRight, localBottom,
                    4f * density, 4f * density, hoverFillPaint
                )
                canvas.drawRoundRect(
                    localLeft, localTop, localRight, localBottom,
                    4f * density, 4f * density, hoverStrokePaint
                )
            }
            val elapsed = SystemClock.uptimeMillis() - holdStartMs
            val holdFrac = if (elapsed > RING_SHOW_DELAY_MS) {
                ((elapsed - RING_SHOW_DELAY_MS).toFloat() / max(100L, ocrHoldMs - RING_SHOW_DELAY_MS)).coerceIn(0f, 1f)
            } else 0f

            if (holdFrac > 0f) {
                val r = 14f * density
                ringRect.set(cursorX - r, cursorY - r, cursorX + r, cursorY + r)
                canvas.drawArc(ringRect, -90f, holdFrac * 360f, false, ringPaint)
            }

            val preview = hoverText?.replace('\n', ' ')?.trim()
            val label = when {
                holdFrac > 0f -> "Hold → OCR"
                !preview.isNullOrEmpty() -> {
                    val clipped = if (preview.length > 26) preview.take(26) + "…" else preview
                    "UI: $clipped"
                }
                SnipAccessibilityService.instance == null -> "Enable UI Hover in Settings"
                else -> "No UI text · Hold → OCR"
            }
            drawBadge(canvas, label, cursorX, cursorY - 24f * density)
        }

        drawCrosshair(canvas, cursorX, cursorY)
    }

    private fun drawCornerBrackets(canvas: Canvas, rect: RectF) {
        val len = min(16f * density, min(rect.width(), rect.height()) * 0.35f)
        clearPath.reset()
        clearPath.moveTo(rect.left, rect.top + len)
        clearPath.lineTo(rect.left, rect.top)
        clearPath.lineTo(rect.left + len, rect.top)

        clearPath.moveTo(rect.right - len, rect.top)
        clearPath.lineTo(rect.right, rect.top)
        clearPath.lineTo(rect.right, rect.top + len)

        clearPath.moveTo(rect.right, rect.bottom - len)
        clearPath.lineTo(rect.right, rect.bottom)
        clearPath.lineTo(rect.right - len, rect.bottom)

        clearPath.moveTo(rect.left + len, rect.bottom)
        clearPath.lineTo(rect.left, rect.bottom)
        clearPath.lineTo(rect.left, rect.bottom - len)
        canvas.drawPath(clearPath, cornerPaint)
    }

    private fun drawCrosshair(canvas: Canvas, x: Float, y: Float) {
        val arm = 11f * density
        val r = 4.2f * density
        canvas.drawLine(x - arm, y, x + arm, y, crosshairShadowPaint)
        canvas.drawLine(x, y - arm, x, y + arm, crosshairShadowPaint)
        canvas.drawCircle(x, y, r, crosshairShadowPaint)
        canvas.drawLine(x - arm, y, x + arm, y, crosshairPaint)
        canvas.drawLine(x, y - arm, x, y + arm, crosshairPaint)
        canvas.drawCircle(x, y, r, crosshairPaint)
    }

    private fun drawBadge(canvas: Canvas, text: String, centerX: Float, bottomY: Float) {
        val padH = 9f * density
        val padV = 4f * density
        val tw = pillTextPaint.measureText(text)
        val fm = pillTextPaint.fontMetrics
        val th = fm.descent - fm.ascent
        val w = tw + padH * 2f
        val h = th + padV * 2f
        val left = (centerX - w / 2f).coerceIn(6f * density, max(6f * density, width - w - 6f * density))
        val top = (bottomY - h).coerceIn(28f * density, max(28f * density, height - h - 6f * density))
        pillRect.set(left, top, left + w, top + h)
        val radius = h / 2f
        canvas.drawRoundRect(pillRect, radius, radius, pillBgPaint)
        canvas.drawRoundRect(pillRect, radius, radius, pillBorderPaint)
        canvas.drawText(text, left + padH, top + padV - fm.ascent, pillTextPaint)
    }

    companion object {
        private const val RING_SHOW_DELAY_MS = 200L
    }
}
