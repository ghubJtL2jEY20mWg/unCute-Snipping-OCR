package com.example.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Compact TextView combining two fast selection gestures:
 * 1) Swipe across characters -> continuous highlight & auto-copy on lift.
 * 2) Touch/tap like Windows Shift+Click:
 *    - First tap places a visible yellow anchor caret.
 *    - Next tap extends or shrinks the selection range to that character.
 *    - Tapping the exact same boundary/anchor again unselects cleanly.
 */
class SwipeSelectTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : TextView(context, attrs) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val caretPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(250, 204, 21) // #FACC15
        strokeWidth = 2.5f * context.resources.displayMetrics.density
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }

    private var rawContent: String = ""
    private var anchorOffset: Int = -1
    private var currentOffset: Int = -1
    private var downX = 0f
    private var downY = 0f
    private var downOffset = -1
    private var isDragging = false

    var onSelectionCopied: ((String) -> Unit)? = null
    var onSelectionChanged: ((String) -> Unit)? = null

    fun setPlainText(text: String) {
        rawContent = text
        anchorOffset = -1
        currentOffset = -1
        this.text = text
        onSelectionChanged?.invoke("")
        invalidate()
    }

    fun getPlainText(): String = rawContent

    fun getSelectedSubstring(): String {
        if (anchorOffset < 0 || currentOffset < 0 || rawContent.isEmpty()) return ""
        val s = min(anchorOffset, currentOffset).coerceIn(0, rawContent.length)
        val e = max(anchorOffset, currentOffset).coerceIn(0, rawContent.length)
        return if (e > s) rawContent.substring(s, e) else ""
    }

    fun selectAllHighlight() {
        if (rawContent.isEmpty()) return
        anchorOffset = 0
        currentOffset = rawContent.length
        renderHighlight()
        onSelectionChanged?.invoke(rawContent)
        invalidate()
    }

    fun clearHighlight() {
        anchorOffset = -1
        currentOffset = -1
        text = rawContent
        onSelectionChanged?.invoke("")
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (rawContent.isEmpty() || layout == null) return super.onTouchEvent(event)
        val offset = findOffsetAt(event.x, event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                downOffset = offset
                isDragging = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val movedFar = abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop
                if (!isDragging && movedFar) {
                    isDragging = true
                    anchorOffset = downOffset
                }
                if (isDragging) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    currentOffset = offset
                    renderHighlight()
                    onSelectionChanged?.invoke(getSelectedSubstring())
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (isDragging) {
                    isDragging = false
                    currentOffset = offset
                    val selected = getSelectedSubstring()
                    if (selected.isNotEmpty()) {
                        renderHighlight()
                        onSelectionChanged?.invoke(selected)
                    } else {
                        clearHighlight()
                    }
                    invalidate()
                } else {
                    handleShiftStyleTap(offset)
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                isDragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /**
     * Windows Shift+Click semantics:
     * - No anchor -> place anchor caret at tapped char.
     * - Tap at same offset as anchor (when collapsed) or same as current end -> unselect.
     * - Tap anywhere else -> extend or shrink selection between anchor and tapped offset.
     */
    private fun handleShiftStyleTap(tappedOffset: Int) {
        if (anchorOffset < 0) {
            anchorOffset = tappedOffset
            currentOffset = tappedOffset
            renderHighlight()
            onSelectionChanged?.invoke("")
        } else if (anchorOffset == currentOffset && tappedOffset == anchorOffset) {
            // Unselect caret
            clearHighlight()
            return
        } else if (anchorOffset != currentOffset && tappedOffset == currentOffset) {
            // Tapping selected edge collapses back to anchor (unselect)
            currentOffset = anchorOffset
            renderHighlight()
            onSelectionChanged?.invoke("")
        } else if (anchorOffset != currentOffset && tappedOffset == anchorOffset) {
            // Tapping anchor clears selection completely
            clearHighlight()
            return
        } else {
            // Extend or shrink selection from anchor to tapped offset
            currentOffset = tappedOffset
            renderHighlight()
            onSelectionChanged?.invoke(getSelectedSubstring())
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val textLayout = layout ?: return
        if (anchorOffset >= 0 && anchorOffset <= rawContent.length) {
            drawCaretMarker(canvas, textLayout, anchorOffset, true)
        }
        if (currentOffset >= 0 && currentOffset != anchorOffset && currentOffset <= rawContent.length) {
            drawCaretMarker(canvas, textLayout, currentOffset, false)
        }
    }

    private fun drawCaretMarker(canvas: Canvas, textLayout: android.text.Layout, offset: Int, isAnchor: Boolean) {
        val safeOff = offset.coerceIn(0, textLayout.text.length)
        val line = textLayout.getLineForOffset(safeOff)
        val x = textLayout.getPrimaryHorizontal(safeOff) + totalPaddingLeft - scrollX
        val top = textLayout.getLineTop(line).toFloat() + totalPaddingTop - scrollY
        val bottom = textLayout.getLineBottom(line).toFloat() + totalPaddingTop - scrollY
        canvas.drawLine(x, top, x, bottom, caretPaint)
        val r = 2.6f * context.resources.displayMetrics.density
        canvas.drawCircle(x, if (isAnchor) top else bottom, r, dotPaint)
    }

    private fun findOffsetAt(x: Float, y: Float): Int {
        val textLayout = layout ?: return 0
        val clampedY = (y - totalPaddingTop + scrollY).toInt()
            .coerceIn(0, max(0, textLayout.height - 1))
        val line = textLayout.getLineForVertical(clampedY)
        val clampedX = (x - totalPaddingLeft + scrollX)
            .coerceIn(0f, max(0f, textLayout.width.toFloat()))
        return textLayout.getOffsetForHorizontal(line, clampedX).coerceIn(0, rawContent.length)
    }

    private fun renderHighlight() {
        val s = min(anchorOffset, currentOffset).coerceIn(0, rawContent.length)
        val e = max(anchorOffset, currentOffset).coerceIn(0, rawContent.length)
        if (e <= s) {
            text = rawContent
            return
        }
        val ssb = SpannableStringBuilder(rawContent)
        ssb.setSpan(
            BackgroundColorSpan(HIGHLIGHT_COLOR),
            s,
            e,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        text = ssb
    }

    companion object {
        private val HIGHLIGHT_COLOR = Color.argb(145, 250, 204, 21) // Translucent yellow
    }
}
