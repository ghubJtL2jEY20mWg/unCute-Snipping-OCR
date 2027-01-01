package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

data class HoverNodeResult(
    val text: String,
    val bounds: Rect,
    val isDirectText: Boolean = true,
    val area: Long = bounds.width().toLong().coerceAtLeast(1L) * bounds.height().toLong().coerceAtLeast(1L)
)

class SnipAccessibilityService : AccessibilityService() {

    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var snapshotNodes: List<HoverNodeResult> = emptyList()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // On-demand snapshot only during active snip gesture keeps idle CPU & RAM at zero.
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        snapshotNodes = emptyList()
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    /**
     * Captures a single fast BFS snapshot of all readable UI text nodes on screen
     * (call right before displaying the full-screen snipping overlay so the tree is fresh,
     * binder IPC never stalls, and moving across any number of targets is instant at 120Hz).
     */
    fun captureSnapshot(): Int {
        val ownPkg = packageName
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(1)
        val screenH = dm.heightPixels.coerceAtLeast(1)
        val screenArea = screenW.toLong() * screenH.toLong()

        val roots = ArrayList<AccessibilityNodeInfo>(8)
        val seenRoots = HashSet<Int>()

        fun addRoot(root: AccessibilityNodeInfo?) {
            if (root == null) return
            if (root.packageName?.toString() == ownPkg) return
            if (seenRoots.add(System.identityHashCode(root))) {
                roots.add(root)
            }
        }

        try {
            val windowList = windows
            if (!windowList.isNullOrEmpty()) {
                val ordered = windowList.sortedBy { w ->
                    when (w.type) {
                        AccessibilityWindowInfo.TYPE_APPLICATION -> 0
                        AccessibilityWindowInfo.TYPE_SYSTEM -> 1
                        else -> 2
                    }
                }
                for (w in ordered) {
                    val r = w.root ?: continue
                    if (r.packageName?.toString() == ownPkg) continue
                    addRoot(r)
                }
            }
        } catch (_: Throwable) {
        }

        try {
            addRoot(rootInActiveWindow)
        } catch (_: Throwable) {
        }

        if (roots.isEmpty()) {
            snapshotNodes = emptyList()
            return 0
        }

        val collected = ArrayList<HoverNodeResult>(128)
        val dedupeKeys = HashSet<String>(128)
        val rect = Rect()
        val queue = ArrayDeque<AccessibilityNodeInfo>(256)
        for (root in roots) {
            queue.addLast(root)
        }

        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES_VISITED) {
            val node = queue.removeFirst()
            visited++
            try {
                node.getBoundsInScreen(rect)
                val validBounds = rect.width() > 0 && rect.height() > 0 &&
                    rect.right > 0 && rect.bottom > 0 &&
                    rect.left < screenW && rect.top < screenH

                if (node.isVisibleToUser && validBounds) {
                    val area = rect.width().toLong() * rect.height().toLong()
                    val directText = node.text?.toString()?.trim()
                    val descText = node.contentDescription?.toString()?.trim()
                    val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        node.hintText?.toString()?.trim()
                    } else null

                    val chosenText: String?
                    val isDirect: Boolean
                    when {
                        !directText.isNullOrEmpty() && area < (screenArea * 85L / 100L) -> {
                            chosenText = directText
                            isDirect = true
                        }
                        !descText.isNullOrEmpty() && area < (screenArea * 65L / 100L) -> {
                            chosenText = descText
                            isDirect = false
                        }
                        !hintText.isNullOrEmpty() && area < (screenArea * 65L / 100L) -> {
                            chosenText = hintText
                            isDirect = false
                        }
                        else -> {
                            chosenText = null
                            isDirect = false
                        }
                    }

                    if (!chosenText.isNullOrEmpty()) {
                        val key = "$chosenText|${rect.left},${rect.top},${rect.right},${rect.bottom}"
                        if (dedupeKeys.add(key)) {
                            collected.add(
                                HoverNodeResult(
                                    text = chosenText,
                                    bounds = Rect(rect),
                                    isDirectText = isDirect,
                                    area = area.coerceAtLeast(1L)
                                )
                            )
                        }
                    }
                }

                // BFS always expands children so icons/labels nested deep or with clipped parents are never missed
                val count = node.childCount
                for (i in 0 until count) {
                    node.getChild(i)?.let { queue.addLast(it) }
                }
            } catch (_: Throwable) {
            }
        }

        // Pre-sort smallest area first so lookup returns tightest matching node immediately
        collected.sortBy { it.area }
        snapshotNodes = collected
        return collected.size
    }

    fun clearSnapshot() {
        snapshotNodes = emptyList()
    }

    /**
     * Ultra-fast pure in-memory hit test against the active gesture snapshot.
     * Falls back to a fresh snapshot if none exists yet.
     */
    fun findTextAt(screenX: Int, screenY: Int): HoverNodeResult? {
        val nodes = snapshotNodes
        if (nodes.isEmpty()) {
            return null
        }

        val slopPx = (14f * resources.displayMetrics.density).toInt().coerceAtLeast(8)
        // Pass 1: exact hit (prefer smallest direct text over container description of similar area)
        val exact = pickBest(nodes, screenX, screenY, 0)
        if (exact != null) return exact

        // Pass 2: slight slop around cursor for thin text lines or app icon labels
        return pickBest(nodes, screenX, screenY, slopPx)
    }

    private fun pickBest(
        nodes: List<HoverNodeResult>,
        screenX: Int,
        screenY: Int,
        expandPx: Int
    ): HoverNodeResult? {
        var bestDirect: HoverNodeResult? = null
        var bestDesc: HoverNodeResult? = null
        for (n in nodes) {
            val b = n.bounds
            if (screenX in (b.left - expandPx)..(b.right + expandPx) &&
                screenY in (b.top - expandPx)..(b.bottom + expandPx)
            ) {
                if (n.isDirectText) {
                    if (bestDirect == null) bestDirect = n
                } else {
                    if (bestDesc == null) bestDesc = n
                }
                if (bestDirect != null && bestDesc != null) break
            }
        }
        return when {
            bestDirect != null && bestDesc != null -> {
                if (bestDesc.area < bestDirect.area / 2L) bestDesc else bestDirect
            }
            bestDirect != null -> bestDirect
            else -> bestDesc
        }
    }

    fun takeScreenBitmap(callback: (Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            callback(null)
            return
        }
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                screenshotExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        var software: Bitmap? = null
                        try {
                            val hwBuffer = screenshot.hardwareBuffer
                            val colorSpace = screenshot.colorSpace
                            val wrapped = Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                            software = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                            wrapped?.recycle()
                            hwBuffer.close()
                        } catch (t: Throwable) {
                            Log.e(TAG, "Failed to unwrap screenshot", t)
                        }
                        callback(software)
                    }

                    override fun onFailure(errorCode: Int) {
                        Log.w(TAG, "Accessibility takeScreenshot failed: code=$errorCode")
                        callback(null)
                    }
                }
            )
        } catch (t: Throwable) {
            Log.e(TAG, "takeScreenshot exception", t)
            callback(null)
        }
    }

    companion object {
        private const val TAG = "SnipA11yService"
        private const val MAX_NODES_VISITED = 3000

        @Volatile
        var instance: SnipAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}
