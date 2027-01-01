package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.accessibility.SnipAccessibilityService
import com.example.capture.ScreenCaptureManager
import com.example.core.HandleSide
import com.example.core.QuickActions
import com.example.core.SnipPreferences
import com.example.core.SnipPrefsState
import com.example.ocr.OfflineOcrEngine
import com.example.overlay.OverlayService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val prefs: SnipPrefsState = SnipPrefsState(),
    val hasOverlayPermission: Boolean = false,
    val isAccessibilityConnected: Boolean = false,
    val isMediaProjectionActive: Boolean = false,
    val isServiceRunning: Boolean = false,
    val isOcrRunning: Boolean = false,
    val ocrLoadedInRam: Boolean = false,
    val editorText: String = "",
    val isEditMode: Boolean = false,
    val statusBadge: String = "Offline"
) {
    val hasSilentCapture: Boolean
        get() = (isAccessibilityConnected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ||
            isMediaProjectionActive
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val prefsStore = SnipPreferences.get(application)
    private val ocrEngine = OfflineOcrEngine.get(application)

    private val _uiState = MutableStateFlow(
        MainUiState(
            prefs = prefsStore.state.value,
            hasOverlayPermission = Settings.canDrawOverlays(application),
            isAccessibilityConnected = SnipAccessibilityService.isConnected.value,
            isMediaProjectionActive = ScreenCaptureManager.isActive.value,
            isServiceRunning = OverlayService.isRunning.value,
            ocrLoadedInRam = ocrEngine.isLoaded(),
            editorText = prefsStore.state.value.lastCapturedText
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                prefsStore.state,
                SnipAccessibilityService.isConnected,
                ScreenCaptureManager.isActive,
                OverlayService.isRunning
            ) { prefs, a11y, proj, running ->
                Quad(prefs, a11y, proj, running)
            }.collect { (prefs, a11y, proj, running) ->
                val current = _uiState.value
                _uiState.value = current.copy(
                    prefs = prefs,
                    isAccessibilityConnected = a11y,
                    isMediaProjectionActive = proj,
                    isServiceRunning = running,
                    hasOverlayPermission = Settings.canDrawOverlays(app),
                    ocrLoadedInRam = ocrEngine.isLoaded(),
                    editorText = if (current.editorText.isEmpty() && prefs.lastCapturedText.isNotEmpty() && !current.isEditMode) {
                        prefs.lastCapturedText
                    } else {
                        current.editorText
                    }
                )
            }
        }
    }

    fun refreshPermissions() {
        _uiState.value = _uiState.value.copy(
            hasOverlayPermission = Settings.canDrawOverlays(app),
            isAccessibilityConnected = SnipAccessibilityService.isConnected.value,
            isMediaProjectionActive = ScreenCaptureManager.isActive.value,
            isServiceRunning = OverlayService.isRunning.value,
            ocrLoadedInRam = ocrEngine.isLoaded()
        )
    }

    fun setHandleSide(side: HandleSide) {
        prefsStore.update { it.copy(handleSide = side) }
    }

    fun setVisualWidth(dp: Int) {
        prefsStore.update { it.copy(visualWidthDp = dp.coerceIn(1, 48)) }
    }

    fun setTriggerWidth(dp: Int) {
        prefsStore.update { it.copy(triggerWidthDp = dp.coerceIn(1, 48)) }
    }

    fun setHandleHeight(dp: Int) {
        prefsStore.update { it.copy(handleHeightDp = dp.coerceIn(1, 280)) }
    }

    fun setHandleOpacity(pct: Int) {
        prefsStore.update { it.copy(handleOpacityPct = pct.coerceIn(15, 100)) }
    }

    fun setHandlePosY(pct: Int) {
        prefsStore.update { it.copy(handlePosYPct = pct.coerceIn(5, 90)) }
    }

    fun setTriggerColor(argb: Int) {
        prefsStore.update { it.copy(triggerColorArgb = argb) }
    }

    fun setCursorOffsetX(dp: Int) {
        prefsStore.update { it.copy(cursorOffsetXDp = dp.coerceIn(-120, 120)) }
    }

    fun setCursorOffsetY(dp: Int) {
        prefsStore.update { it.copy(cursorOffsetYDp = dp.coerceIn(-120, 120)) }
    }

    fun setCursorSpeed(pct: Int) {
        prefsStore.update { it.copy(cursorSpeedPct = pct.coerceIn(25, 300)) }
    }

    fun setOcrHoldMs(ms: Int) {
        prefsStore.update { it.copy(ocrHoldMs = ms.coerceIn(300, 1600)) }
    }

    fun setTextSize(sp: Float) {
        prefsStore.update { it.copy(textSizeSp = sp.coerceIn(10f, 30f)) }
    }

    fun setAutoUnload(enabled: Boolean) {
        prefsStore.update { it.copy(autoUnloadOcr = enabled) }
    }

    fun setCloseOnCopyShare(enabled: Boolean) {
        prefsStore.update { it.copy(closeOnCopyShare = enabled) }
    }

    fun updateEditorText(value: String) {
        _uiState.value = _uiState.value.copy(editorText = value)
        prefsStore.update { it.copy(lastCapturedText = value) }
    }

    fun toggleEditMode() {
        _uiState.value = _uiState.value.copy(isEditMode = !_uiState.value.isEditMode)
    }

    fun clearText() {
        _uiState.value = _uiState.value.copy(editorText = "", statusBadge = "Offline")
        prefsStore.update { it.copy(lastCapturedText = "") }
    }

    fun releaseOcrMemory() {
        ocrEngine.release()
        _uiState.value = _uiState.value.copy(ocrLoadedInRam = false)
        QuickActions.showBriefToast(app, app.getString(R.string.toast_ram_freed))
    }

    fun exportSettingsToUri(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = prefsStore.exportJson()
                    app.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("Cannot open output stream")
                }.isSuccess
            }
            QuickActions.showBriefToast(app, if (ok) "Saved JSON" else "Save failed")
        }
    }

    fun importSettingsFromUri(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val text = app.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: return@runCatching false
                    prefsStore.importJson(text)
                }.getOrDefault(false)
            }
            QuickActions.showBriefToast(app, if (ok) "Restored" else "Invalid JSON")
        }
    }

    fun runOcrOnImageUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isOcrRunning = true, statusBadge = "OCR…")
            val bitmap = withContext(Dispatchers.IO) {
                decodeBoundedBitmap(uri)
            }
            if (bitmap == null) {
                _uiState.value = _uiState.value.copy(isOcrRunning = false, statusBadge = "Load error")
                QuickActions.showBriefToast(app, app.getString(R.string.toast_ocr_failed))
                return@launch
            }
            executeOcr(bitmap, "Image OCR")
        }
    }

    fun runSampleOcr() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isOcrRunning = true, statusBadge = "OCR…")
            val sample = withContext(Dispatchers.Default) {
                renderSampleCardBitmap(app.getString(R.string.sandbox_sample))
            }
            executeOcr(sample, "Sample OCR")
        }
    }

    private suspend fun executeOcr(bitmap: Bitmap, label: String) {
        val result = ocrEngine.recognize(bitmap, autoUnload = prefsStore.state.value.autoUnloadOcr)
        if (!bitmap.isRecycled) bitmap.recycle()

        result.onSuccess { text ->
            val cleaned = text.trim()
            _uiState.value = _uiState.value.copy(
                isOcrRunning = false,
                editorText = cleaned,
                ocrLoadedInRam = ocrEngine.isLoaded(),
                statusBadge = if (cleaned.isEmpty()) "No text" else label
            )
            if (cleaned.isNotEmpty()) {
                prefsStore.update { it.copy(lastCapturedText = cleaned) }
            }
        }.onFailure {
            _uiState.value = _uiState.value.copy(
                isOcrRunning = false,
                ocrLoadedInRam = ocrEngine.isLoaded(),
                statusBadge = "OCR error"
            )
            QuickActions.showBriefToast(app, app.getString(R.string.toast_ocr_failed))
        }
    }

    private fun decodeBoundedBitmap(uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            app.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            app.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun renderSampleCardBitmap(line: String): Bitmap {
        val bmp = Bitmap.createBitmap(860, 180, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("SnipText Offline OCR", 32f, 68f, paint)
        paint.textSize = 30f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        canvas.drawText(line, 32f, 128f, paint)
        return bmp
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
