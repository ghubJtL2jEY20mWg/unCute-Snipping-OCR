package com.example.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

enum class HandleSide { LEFT, RIGHT }

data class SnipPrefsState(
    val handleSide: HandleSide = HandleSide.RIGHT,
    val visualWidthDp: Int = 5,
    val triggerWidthDp: Int = 22,
    val handleHeightDp: Int = 110,
    val handleOpacityPct: Int = 75,
    val handlePosYPct: Int = 45,
    val triggerColorArgb: Int = DEFAULT_TRIGGER_COLOR,
    val cursorOffsetXDp: Int = 0,
    val cursorOffsetYDp: Int = 0,
    val cursorSpeedPct: Int = 100,
    val ocrHoldMs: Int = 650,
    val textSizeSp: Float = 14f,
    val autoUnloadOcr: Boolean = true,
    val closeOnCopyShare: Boolean = false,
    val lastCapturedText: String = "",
    val overlayWidthDp: Int = 310,
    val overlayHeightDp: Int = 200,
    val overlayX: Int = 24,
    val overlayY: Int = 180
) {
    fun toJson(): String {
        return JSONObject().apply {
            put("version", 1)
            put("handleSide", handleSide.name)
            put("visualWidthDp", visualWidthDp)
            put("triggerWidthDp", triggerWidthDp)
            put("handleHeightDp", handleHeightDp)
            put("handleOpacityPct", handleOpacityPct)
            put("handlePosYPct", handlePosYPct)
            put("triggerColorArgb", triggerColorArgb)
            put("cursorOffsetXDp", cursorOffsetXDp)
            put("cursorOffsetYDp", cursorOffsetYDp)
            put("cursorSpeedPct", cursorSpeedPct)
            put("ocrHoldMs", ocrHoldMs)
            put("textSizeSp", textSizeSp.toDouble())
            put("autoUnloadOcr", autoUnloadOcr)
            put("closeOnCopyShare", closeOnCopyShare)
            put("overlayWidthDp", overlayWidthDp)
            put("overlayHeightDp", overlayHeightDp)
            put("overlayX", overlayX)
            put("overlayY", overlayY)
        }.toString(2)
    }

    companion object {
        const val DEFAULT_TRIGGER_COLOR: Int = 0xFFFACC15.toInt() // Yellow
        val TRIGGER_COLOR_PRESETS: List<Int> = listOf(
            0xFFFACC15.toInt(), // Yellow
            0xFFFFFFFF.toInt(), // White
            0xFF22D3EE.toInt(), // Cyan
            0xFF4ADE80.toInt(), // Green
            0xFFFB923C.toInt(), // Orange
            0xFFF87171.toInt(), // Red
            0xFFC084FC.toInt(), // Purple
            0xFF18181B.toInt()  // Black
        )

        fun fromJson(raw: String, fallback: SnipPrefsState): SnipPrefsState {
            val obj = JSONObject(raw)
            val sideName = obj.optString("handleSide", fallback.handleSide.name)
            val side = runCatching { HandleSide.valueOf(sideName) }.getOrDefault(fallback.handleSide)
            return fallback.copy(
                handleSide = side,
                visualWidthDp = obj.optInt("visualWidthDp", fallback.visualWidthDp).coerceIn(1, 48),
                triggerWidthDp = obj.optInt("triggerWidthDp", fallback.triggerWidthDp).coerceIn(1, 48),
                handleHeightDp = obj.optInt("handleHeightDp", fallback.handleHeightDp).coerceIn(1, 280),
                handleOpacityPct = obj.optInt("handleOpacityPct", fallback.handleOpacityPct).coerceIn(10, 100),
                handlePosYPct = obj.optInt("handlePosYPct", fallback.handlePosYPct).coerceIn(5, 90),
                triggerColorArgb = obj.optInt("triggerColorArgb", fallback.triggerColorArgb),
                cursorOffsetXDp = obj.optInt("cursorOffsetXDp", fallback.cursorOffsetXDp).coerceIn(-120, 120),
                cursorOffsetYDp = obj.optInt("cursorOffsetYDp", fallback.cursorOffsetYDp).coerceIn(-120, 120),
                cursorSpeedPct = obj.optInt("cursorSpeedPct", fallback.cursorSpeedPct).coerceIn(25, 300),
                ocrHoldMs = obj.optInt("ocrHoldMs", fallback.ocrHoldMs).coerceIn(300, 1600),
                textSizeSp = obj.optDouble("textSizeSp", fallback.textSizeSp.toDouble()).toFloat().coerceIn(10f, 30f),
                autoUnloadOcr = obj.optBoolean("autoUnloadOcr", fallback.autoUnloadOcr),
                closeOnCopyShare = obj.optBoolean("closeOnCopyShare", fallback.closeOnCopyShare),
                overlayWidthDp = obj.optInt("overlayWidthDp", fallback.overlayWidthDp).coerceIn(220, 480),
                overlayHeightDp = obj.optInt("overlayHeightDp", fallback.overlayHeightDp).coerceIn(130, 460),
                overlayX = obj.optInt("overlayX", fallback.overlayX),
                overlayY = obj.optInt("overlayY", fallback.overlayY)
            )
        }
    }
}

class SnipPreferences private constructor(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SnipPrefsState> = _state.asStateFlow()

    private fun load(): SnipPrefsState {
        val sideName = prefs.getString(KEY_SIDE, HandleSide.RIGHT.name)
        val side = runCatching { HandleSide.valueOf(sideName ?: HandleSide.RIGHT.name) }
            .getOrDefault(HandleSide.RIGHT)
        val legacyWidth = prefs.getInt(KEY_WIDTH_DP, 18)
        return SnipPrefsState(
            handleSide = side,
            visualWidthDp = prefs.getInt(KEY_VISUAL_WIDTH_DP, 5.coerceAtMost(legacyWidth)).coerceIn(1, 48),
            triggerWidthDp = prefs.getInt(KEY_TRIGGER_WIDTH_DP, legacyWidth.coerceAtLeast(18)).coerceIn(1, 48),
            handleHeightDp = prefs.getInt(KEY_HEIGHT_DP, 110).coerceIn(1, 280),
            handleOpacityPct = prefs.getInt(KEY_OPACITY_PCT, 75).coerceIn(10, 100),
            handlePosYPct = prefs.getInt(KEY_POS_Y_PCT, 45).coerceIn(5, 90),
            triggerColorArgb = prefs.getInt(KEY_TRIGGER_COLOR, SnipPrefsState.DEFAULT_TRIGGER_COLOR),
            cursorOffsetXDp = prefs.getInt(KEY_CURSOR_OX, 0).coerceIn(-120, 120),
            cursorOffsetYDp = prefs.getInt(KEY_CURSOR_OY, 0).coerceIn(-120, 120),
            cursorSpeedPct = prefs.getInt(KEY_CURSOR_SPEED, 100).coerceIn(25, 300),
            ocrHoldMs = prefs.getInt(KEY_OCR_HOLD_MS, 650).coerceIn(300, 1600),
            textSizeSp = prefs.getFloat(KEY_TEXT_SIZE_SP, 14f).coerceIn(10f, 30f),
            autoUnloadOcr = prefs.getBoolean(KEY_AUTO_UNLOAD, true),
            closeOnCopyShare = prefs.getBoolean(KEY_CLOSE_ON_COPY_SHARE, false),
            lastCapturedText = prefs.getString(KEY_LAST_TEXT, "") ?: "",
            overlayWidthDp = prefs.getInt(KEY_OV_WIDTH_DP, 310).coerceIn(220, 480),
            overlayHeightDp = prefs.getInt(KEY_OV_HEIGHT_DP, 200).coerceIn(130, 460),
            overlayX = prefs.getInt(KEY_OV_X, 24),
            overlayY = prefs.getInt(KEY_OV_Y, 180)
        )
    }

    fun exportJson(): String = _state.value.toJson()

    fun importJson(raw: String): Boolean {
        return try {
            val restored = SnipPrefsState.fromJson(raw, _state.value)
            update { restored }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun update(transform: (SnipPrefsState) -> SnipPrefsState) {
        val next = transform(_state.value)
        _state.value = next
        prefs.edit()
            .putString(KEY_SIDE, next.handleSide.name)
            .putInt(KEY_VISUAL_WIDTH_DP, next.visualWidthDp)
            .putInt(KEY_TRIGGER_WIDTH_DP, next.triggerWidthDp)
            .putInt(KEY_HEIGHT_DP, next.handleHeightDp)
            .putInt(KEY_OPACITY_PCT, next.handleOpacityPct)
            .putInt(KEY_POS_Y_PCT, next.handlePosYPct)
            .putInt(KEY_TRIGGER_COLOR, next.triggerColorArgb)
            .putInt(KEY_CURSOR_OX, next.cursorOffsetXDp)
            .putInt(KEY_CURSOR_OY, next.cursorOffsetYDp)
            .putInt(KEY_CURSOR_SPEED, next.cursorSpeedPct)
            .putInt(KEY_OCR_HOLD_MS, next.ocrHoldMs)
            .putFloat(KEY_TEXT_SIZE_SP, next.textSizeSp)
            .putBoolean(KEY_AUTO_UNLOAD, next.autoUnloadOcr)
            .putBoolean(KEY_CLOSE_ON_COPY_SHARE, next.closeOnCopyShare)
            .putString(KEY_LAST_TEXT, next.lastCapturedText)
            .putInt(KEY_OV_WIDTH_DP, next.overlayWidthDp)
            .putInt(KEY_OV_HEIGHT_DP, next.overlayHeightDp)
            .putInt(KEY_OV_X, next.overlayX)
            .putInt(KEY_OV_Y, next.overlayY)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "sniptext_prefs"
        private const val KEY_SIDE = "side"
        private const val KEY_WIDTH_DP = "width_dp"
        private const val KEY_VISUAL_WIDTH_DP = "visual_width_dp"
        private const val KEY_TRIGGER_WIDTH_DP = "trigger_width_dp"
        private const val KEY_HEIGHT_DP = "height_dp"
        private const val KEY_OPACITY_PCT = "opacity_pct"
        private const val KEY_POS_Y_PCT = "pos_y_pct"
        private const val KEY_TRIGGER_COLOR = "trigger_color"
        private const val KEY_CURSOR_OX = "cursor_ox_dp"
        private const val KEY_CURSOR_OY = "cursor_oy_dp"
        private const val KEY_CURSOR_SPEED = "cursor_speed_pct"
        private const val KEY_OCR_HOLD_MS = "ocr_hold_ms"
        private const val KEY_TEXT_SIZE_SP = "text_size_sp"
        private const val KEY_AUTO_UNLOAD = "auto_unload"
        private const val KEY_CLOSE_ON_COPY_SHARE = "close_on_copy_share"
        private const val KEY_LAST_TEXT = "last_text"
        private const val KEY_OV_WIDTH_DP = "ov_width_dp"
        private const val KEY_OV_HEIGHT_DP = "ov_height_dp"
        private const val KEY_OV_X = "ov_x"
        private const val KEY_OV_Y = "ov_y"

        @Volatile
        private var instance: SnipPreferences? = null

        fun get(context: Context): SnipPreferences {
            return instance ?: synchronized(this) {
                instance ?: SnipPreferences(context.applicationContext).also { instance = it }
            }
        }
    }
}
