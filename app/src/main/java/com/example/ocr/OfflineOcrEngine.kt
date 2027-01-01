package com.example.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Single-process, low-RAM offline FOSS OCR engine powered by Tesseract 5 (tesseract4android).
 * Lazily extracts eng.traineddata once into app-specific filesDir and can auto-free native memory
 * after idle to keep background RAM usage minimal.
 */
class OfflineOcrEngine private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tessApi: TessBaseAPI? = null
    private var isInitialized = false
    private val idleReleaseRunnable = Runnable {
        releaseAsync()
    }

    private val tessRootDir: File
        get() = File(appContext.filesDir, "tesseract")

    private val trainedDataFile: File
        get() = File(File(tessRootDir, "tessdata"), "eng.traineddata")

    suspend fun recognize(
        source: Bitmap,
        autoUnload: Boolean = true
    ): Result<String> = withContext(Dispatchers.Default) {
        mutex.withLock {
            mainHandler.removeCallbacks(idleReleaseRunnable)
            var prepared: Bitmap? = null
            try {
                ensureInitialized()
                val api = tessApi ?: return@withLock Result.failure(IllegalStateException("OCR init failed"))
                prepared = preprocess(source)
                api.setImage(prepared)
                val raw = api.utF8Text ?: ""
                api.clear()
                val cleaned = raw
                    .lines()
                    .map { it.trimEnd() }
                    .joinToString("\n")
                    .replace(Regex("\n{3,}"), "\n\n")
                    .trim()
                if (autoUnload) {
                    mainHandler.postDelayed(idleReleaseRunnable, IDLE_RELEASE_MS)
                }
                Result.success(cleaned)
            } catch (t: Throwable) {
                Log.e(TAG, "Offline OCR error", t)
                Result.failure(t)
            } finally {
                if (prepared != null && prepared !== source && !prepared.isRecycled) {
                    prepared.recycle()
                }
            }
        }
    }

    fun release() {
        mainHandler.removeCallbacks(idleReleaseRunnable)
        synchronized(this) {
            try {
                tessApi?.recycle()
            } catch (_: Throwable) {
            } finally {
                tessApi = null
                isInitialized = false
            }
        }
    }

    fun isLoaded(): Boolean = isInitialized && tessApi != null

    private fun releaseAsync() {
        Thread({
            if (mutex.tryLock()) {
                try {
                    release()
                } finally {
                    mutex.unlock()
                }
            }
        }, "SnipText-OcrRelease").start()
    }

    private fun ensureInitialized() {
        if (isInitialized && tessApi != null) return
        ensureTrainedDataExtracted()
        val api = TessBaseAPI()
        val ok = api.init(tessRootDir.absolutePath, "eng", TessBaseAPI.OEM_LSTM_ONLY)
        if (!ok) {
            api.recycle()
            throw IllegalStateException("Tesseract init failed")
        }
        api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
        api.setVariable("preserve_interword_spaces", "1")
        tessApi = api
        isInitialized = true
    }

    private fun ensureTrainedDataExtracted() {
        val target = trainedDataFile
        if (target.exists() && target.length() > 1_000_000L) return
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "eng.traineddata.tmp")
        appContext.assets.open("tessdata/eng.traineddata").use { input ->
            FileOutputStream(tmp).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
                output.flush()
            }
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            throw IllegalStateException("Failed to install eng.traineddata")
        }
    }

    /**
     * Upscale very small crops and convert to high-contrast grayscale ARGB_8888
     * so Tesseract LSTM gets sharp glyphs with minimal RAM overhead.
     */
    private fun preprocess(src: Bitmap): Bitmap {
        val minDim = minOf(src.width, src.height)
        val scale = when {
            minDim <= 0 -> 1f
            minDim < 50 -> 2.5f
            minDim < 110 -> 1.8f
            maxOf(src.width, src.height) > 2000 -> 1800f / maxOf(src.width, src.height)
            else -> 1f
        }
        val outW = (src.width * scale).toInt().coerceAtLeast(1)
        val outH = (src.height * scale).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // Gentle grayscale + mild contrast boost works well on both light & dark UI screenshots
        val gray = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.25f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        gray.postConcat(contrastMatrix)
        paint.colorFilter = ColorMatrixColorFilter(gray)
        val dstRect = android.graphics.Rect(0, 0, outW, outH)
        canvas.drawBitmap(src, null, dstRect, paint)
        return out
    }

    companion object {
        private const val TAG = "OfflineOcrEngine"
        private const val IDLE_RELEASE_MS = 20_000L

        @Volatile
        private var instance: OfflineOcrEngine? = null

        fun get(context: Context): OfflineOcrEngine {
            return instance ?: synchronized(this) {
                instance ?: OfflineOcrEngine(context.applicationContext).also { instance = it }
            }
        }
    }
}
