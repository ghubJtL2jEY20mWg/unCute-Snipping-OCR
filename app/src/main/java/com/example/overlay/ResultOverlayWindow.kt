package com.example.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.R
import com.example.core.QuickActions
import com.example.core.SnipPreferences

/**
 * Compact floating overlay window with true edge-to-edge 1dp white borders
 * drawn in the foreground layer around BOTH the outer overlay window AND the text editing/swipe area.
 */
class ResultOverlayWindow(
    private val context: Context,
    private val windowManager: WindowManager,
    private val prefs: SnipPreferences,
    private val onResnipRequested: () -> Unit,
    private val onClosed: () -> Unit
) {
    private val density = context.resources.displayMetrics.density
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isEditMode = false
    private var currentText = ""
    private var swipedSelection = ""
    private var updatingFromCode = false

    private lateinit var statusLabel: TextView
    private lateinit var autoCloseChip: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var swipeScroll: ScrollView
    private lateinit var swipeView: SwipeSelectTextView
    private lateinit var editView: EditText
    private lateinit var modeToggleBtn: ImageButton
    private lateinit var fontLabel: TextView
    private lateinit var fontSlider: SeekBar

    val isShowing: Boolean get() = rootView != null

    fun show(initialText: String, sourceLabel: String, loading: Boolean = false) {
        currentText = initialText
        swipedSelection = ""
        if (rootView == null) {
            buildAndAttach()
        }
        statusLabel.text = if (loading) context.getString(R.string.label_ocr_running) else sourceLabel
        progressBar.visibility = if (loading) View.VISIBLE else View.INVISIBLE
        updateAutoCloseChip(prefs.state.value.closeOnCopyShare)
        setTextInternal(initialText)
        applyFontSize(prefs.state.value.textSizeSp)
        applyMode(false)
    }

    fun updateOcrResult(text: String, sourceLabel: String) {
        if (rootView == null) {
            show(text, sourceLabel, loading = false)
            return
        }
        currentText = text
        swipedSelection = ""
        statusLabel.text = sourceLabel
        progressBar.visibility = View.INVISIBLE
        setTextInternal(text)
    }

    fun syncPreferences() {
        if (rootView == null) return
        val s = prefs.state.value
        updateAutoCloseChip(s.closeOnCopyShare)
        applyFontSize(s.textSizeSp)
        fontSlider.progress = (s.textSizeSp - 10f).toInt().coerceIn(0, 20)
    }

    fun setTemporarilyHidden(hidden: Boolean) {
        rootView?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
    }

    fun dismiss() {
        val v = rootView ?: return
        hideKeyboard(v)
        runCatching { windowManager.removeView(v) }
        rootView = null
        layoutParams = null
        onClosed()
    }

    private fun buildAndAttach() {
        val state = prefs.state.value
        val screenW = context.resources.displayMetrics.widthPixels
        val screenH = context.resources.displayMetrics.heightPixels
        val widthPx = dp(state.overlayWidthDp).coerceIn(dp(220), screenW - dp(16))
        val heightPx = dp(state.overlayHeightDp).coerceIn(dp(140), screenH - dp(80))
        val borderPx = oneDpPx()

        // Root shell FrameLayout draws the 1dp white border in FOREGROUND so children can NEVER paint over it
        val shell = FrameLayout(context).apply {
            setBackgroundColor(COLOR_BG)
            elevation = dp(10).toFloat()
            foreground = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke(borderPx, Color.WHITE)
            }
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // --- Header (compact draggable bar with Auto-Close toggle) ---
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(2), 0)
            setBackgroundColor(COLOR_HEADER)
        }
        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_ACCENT)
            }
        }
        header.addView(dot, LinearLayout.LayoutParams(dp(7), dp(7)).apply {
            marginEnd = dp(6)
        })
        statusLabel = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(COLOR_TEXT)
            maxLines = 1
            text = "OCR"
        }
        header.addView(statusLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val modeHint = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(COLOR_ACCENT)
            text = ""
        }
        header.addView(modeHint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(5)
        })

        autoCloseChip = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(2), dp(6), dp(2))
            contentDescription = "Auto-close overlay on copy and share"
            setOnClickListener {
                val next = !prefs.state.value.closeOnCopyShare
                prefs.update { it.copy(closeOnCopyShare = next) }
                updateAutoCloseChip(next)
            }
        }
        updateAutoCloseChip(state.closeOnCopyShare)
        header.addView(autoCloseChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(20)).apply {
            marginEnd = dp(2)
        })

        val resnipBtn = makeIconButton(R.drawable.ic_snip, R.string.cd_resnip, COLOR_ACCENT) {
            hideKeyboard(shell)
            onResnipRequested()
        }
        header.addView(resnipBtn, LinearLayout.LayoutParams(dp(28), dp(30)))

        val closeBtn = makeIconButton(R.drawable.ic_close, R.string.cd_close, Color.WHITE) {
            dismiss()
        }
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(28), dp(30)))

        attachDragListener(header)
        container.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32)))

        // --- Fixed 2dp progress track ---
        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.INVISIBLE
            @Suppress("DEPRECATION")
            indeterminateDrawable?.setColorFilter(COLOR_ACCENT, PorterDuff.Mode.SRC_IN)
        }
        container.addView(progressBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(2)))

        // --- Text area: edge-to-edge 1dp white border drawn in FOREGROUND right around the text box ---
        val bodyFrame = FrameLayout(context).apply {
            setBackgroundColor(COLOR_TEXT_BG)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            foreground = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke(borderPx, Color.WHITE)
            }
        }

        swipeView = SwipeSelectTextView(context).apply {
            setTextColor(COLOR_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, state.textSizeSp)
            setLineSpacing(dp(2).toFloat(), 1f)
            hint = context.getString(R.string.hint_capture)
            setHintTextColor(COLOR_MUTED)
            onSelectionChanged = { sel ->
                swipedSelection = sel
                modeHint.text = if (sel.isNotEmpty()) "${sel.length}ch" else ""
            }
        }
        swipeScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            addView(swipeView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        bodyFrame.addView(swipeScroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        editView = EditText(context).apply {
            setTextColor(COLOR_TEXT)
            setHintTextColor(COLOR_MUTED)
            hint = context.getString(R.string.hint_capture)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, state.textSizeSp)
            background = null
            gravity = Gravity.TOP or Gravity.START
            setPadding(0, 0, 0, 0)
            visibility = View.GONE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (!updatingFromCode) {
                        val next = s?.toString() ?: ""
                        currentText = next
                        prefs.update { it.copy(lastCapturedText = next) }
                    }
                }
            })
        }
        bodyFrame.addView(editView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        container.addView(bodyFrame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // --- Compact font-size slider row ---
        val sliderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            setBackgroundColor(COLOR_BG)
        }
        val fontIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_font_size)
            setColorFilter(COLOR_MUTED)
        }
        sliderRow.addView(fontIcon, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(4) })

        fontSlider = SeekBar(context).apply {
            max = 20
            progress = (state.textSizeSp - 10f).toInt().coerceIn(0, 20)
            @Suppress("DEPRECATION")
            progressDrawable?.setColorFilter(COLOR_ACCENT, PorterDuff.Mode.SRC_IN)
            @Suppress("DEPRECATION")
            thumb?.setColorFilter(COLOR_ACCENT, PorterDuff.Mode.SRC_IN)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val sp = (progress + 10).toFloat()
                    applyFontSize(sp)
                    if (fromUser) {
                        prefs.update { it.copy(textSizeSp = sp) }
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        sliderRow.addView(fontSlider, LinearLayout.LayoutParams(0, dp(22), 1f))

        fontLabel = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(COLOR_MUTED)
            text = "${state.textSizeSp.toInt()}sp"
            gravity = Gravity.END
        }
        sliderRow.addView(fontLabel, LinearLayout.LayoutParams(dp(34), LinearLayout.LayoutParams.WRAP_CONTENT))
        container.addView(sliderRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(24)))

        // --- Action bar ---
        val barRule = View(context).apply { setBackgroundColor(Color.WHITE) }
        container.addView(barRule, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, borderPx))

        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(COLOR_HEADER)
            setPadding(dp(2), 0, 0, 0)
        }
        modeToggleBtn = makeIconButton(R.drawable.ic_edit, R.string.cd_toggle_edit, COLOR_TEXT) {
            applyMode(!isEditMode)
        }
        bar.addView(modeToggleBtn, LinearLayout.LayoutParams(0, dp(32), 1f))

        bar.addView(makeIconButton(R.drawable.ic_select_all, R.string.cd_select_all_copy, COLOR_TEXT) {
            if (isEditMode) {
                editView.selectAll()
            } else {
                swipeView.selectAllHighlight()
            }
            if (QuickActions.copyToClipboard(context, activeAllText()) && prefs.state.value.closeOnCopyShare) {
                dismiss()
            }
        }, LinearLayout.LayoutParams(0, dp(32), 1f))

        bar.addView(makeIconButton(R.drawable.ic_copy, R.string.cd_copy, COLOR_ACCENT) {
            if (QuickActions.copyToClipboard(context, activeSelectionOrAll()) && prefs.state.value.closeOnCopyShare) {
                dismiss()
            }
        }, LinearLayout.LayoutParams(0, dp(32), 1f))

        bar.addView(makeIconButton(R.drawable.ic_share, R.string.cd_share, COLOR_TEXT) {
            val txt = activeSelectionOrAll()
            QuickActions.shareText(context, txt)
            if (txt.isNotBlank() && prefs.state.value.closeOnCopyShare) {
                dismiss()
            }
        }, LinearLayout.LayoutParams(0, dp(32), 1f))

        bar.addView(makeIconButton(R.drawable.ic_search, R.string.cd_search, COLOR_TEXT) {
            QuickActions.searchGoogle(context, activeSelectionOrAll())
        }, LinearLayout.LayoutParams(0, dp(32), 1f))

        val resizeGrip = ImageView(context).apply {
            setImageResource(R.drawable.ic_resize)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(4), dp(8), dp(2), dp(2))
            contentDescription = context.getString(R.string.cd_resize)
        }
        attachResizeListener(resizeGrip)
        bar.addView(resizeGrip, LinearLayout.LayoutParams(dp(26), dp(32)))

        container.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(34)))

        // Insert container inside foreground-bordered shell with 0 padding so border sits at very edge
        shell.addView(
            container,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = state.overlayX.coerceIn(0, (screenW - widthPx).coerceAtLeast(0))
            y = state.overlayY.coerceIn(dp(24), (screenH - heightPx).coerceAtLeast(dp(24)))
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        windowManager.addView(shell, params)
        rootView = shell
        layoutParams = params
    }

    private fun updateAutoCloseChip(enabled: Boolean) {
        autoCloseChip.text = if (enabled) "Auto×" else "Keep"
        autoCloseChip.setTextColor(if (enabled) COLOR_ON_ACCENT else COLOR_MUTED)
        autoCloseChip.background = GradientDrawable().apply {
            setColor(if (enabled) COLOR_ACCENT else Color.TRANSPARENT)
            cornerRadius = dp(4).toFloat()
            setStroke(oneDpPx(), if (enabled) COLOR_ACCENT else COLOR_WHITE_HAIRLINE)
        }
    }

    private fun applyMode(edit: Boolean) {
        isEditMode = edit
        if (edit) {
            setTextInternal(currentText)
            swipeScroll.visibility = View.GONE
            editView.visibility = View.VISIBLE
            modeToggleBtn.setImageResource(R.drawable.ic_swipe)
            modeToggleBtn.setColorFilter(COLOR_ACCENT)
            setFocusableWindow(true)
            editView.requestFocus()
            editView.setSelection(editView.text.length)
            editView.post {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                @Suppress("DEPRECATION")
                imm.showSoftInput(editView, InputMethodManager.SHOW_IMPLICIT)
            }
        } else {
            rootView?.let { hideKeyboard(it) }
            setFocusableWindow(false)
            currentText = editView.text?.toString() ?: currentText
            swipeView.setPlainText(currentText)
            editView.visibility = View.GONE
            swipeScroll.visibility = View.VISIBLE
            modeToggleBtn.setImageResource(R.drawable.ic_edit)
            modeToggleBtn.setColorFilter(COLOR_TEXT)
        }
    }

    private fun setFocusableWindow(focusable: Boolean) {
        val v = rootView ?: return
        val p = layoutParams ?: return
        p.flags = if (focusable) {
            p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        runCatching { windowManager.updateViewLayout(v, p) }
    }

    private fun setTextInternal(value: String) {
        updatingFromCode = true
        swipeView.setPlainText(value)
        editView.setText(value)
        updatingFromCode = false
    }

    private fun applyFontSize(sp: Float) {
        swipeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        editView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        fontLabel.text = "${sp.toInt()}sp"
    }

    private fun activeAllText(): String {
        return if (isEditMode) editView.text?.toString() ?: "" else swipeView.getPlainText()
    }

    private fun activeSelectionOrAll(): String {
        if (isEditMode) {
            val s = editView.selectionStart
            val e = editView.selectionEnd
            val txt = editView.text?.toString() ?: ""
            if (s >= 0 && e > s && e <= txt.length) {
                return txt.substring(s, e)
            }
            return txt
        }
        return if (swipedSelection.isNotEmpty()) swipedSelection else swipeView.getPlainText()
    }

    private fun makeIconButton(
        iconRes: Int,
        cdRes: Int,
        tintColor: Int,
        onClick: () -> Unit
    ): ImageButton {
        return ImageButton(context).apply {
            setImageResource(iconRes)
            setColorFilter(tintColor)
            background = ContextCompat.getDrawable(context, android.R.drawable.list_selector_background)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = context.getString(cdRes)
            setOnClickListener { onClick() }
        }
    }

    private fun attachDragListener(handle: View) {
        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        handle.setOnTouchListener { _, event ->
            val p = layoutParams ?: return@setOnTouchListener false
            val v = rootView ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = p.x
                    startY = p.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val screenW = context.resources.displayMetrics.widthPixels
                    val screenH = context.resources.displayMetrics.heightPixels
                    p.x = (startX + (event.rawX - downRawX).toInt()).coerceIn(0, (screenW - p.width).coerceAtLeast(0))
                    p.y = (startY + (event.rawY - downRawY).toInt()).coerceIn(0, (screenH - p.height).coerceAtLeast(0))
                    runCatching { windowManager.updateViewLayout(v, p) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    prefs.update { it.copy(overlayX = p.x, overlayY = p.y) }
                    true
                }
                else -> false
            }
        }
    }

    private fun attachResizeListener(grip: View) {
        var startW = 0
        var startH = 0
        var downRawX = 0f
        var downRawY = 0f
        grip.setOnTouchListener { _, event ->
            val p = layoutParams ?: return@setOnTouchListener false
            val v = rootView ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startW = p.width
                    startH = p.height
                    downRawX = event.rawX
                    downRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val screenW = context.resources.displayMetrics.widthPixels
                    val screenH = context.resources.displayMetrics.heightPixels
                    p.width = (startW + (event.rawX - downRawX).toInt()).coerceIn(dp(220), screenW - dp(8))
                    p.height = (startH + (event.rawY - downRawY).toInt()).coerceIn(dp(140), screenH - dp(48))
                    runCatching { windowManager.updateViewLayout(v, p) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    prefs.update {
                        it.copy(
                            overlayWidthDp = (p.width / density).toInt(),
                            overlayHeightDp = (p.height / density).toInt()
                        )
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun hideKeyboard(view: View) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun dp(value: Int): Int = (value * density).toInt()
    private fun oneDpPx(): Int = (1f * density).toInt().coerceAtLeast(1)

    companion object {
        private val COLOR_BG = Color.argb(245, 16, 16, 14)
        private val COLOR_TEXT_BG = Color.argb(255, 10, 10, 8)
        private val COLOR_HEADER = Color.argb(255, 25, 25, 21)
        private val COLOR_WHITE_HAIRLINE = Color.argb(185, 255, 255, 255)
        private val COLOR_ACCENT = Color.rgb(250, 204, 21) // #FACC15
        private val COLOR_ON_ACCENT = Color.rgb(26, 22, 5)
        private val COLOR_TEXT = Color.rgb(248, 246, 236)
        private val COLOR_MUTED = Color.rgb(180, 174, 148)
    }
}
